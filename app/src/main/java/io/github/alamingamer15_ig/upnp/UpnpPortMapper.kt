package io.github.alamingamer15_ig.upnp

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.URL

data class UpnpResult(
    val success: Boolean,
    val externalIp: String? = null,
    val message: String
)

/**
 * Minimal zero-dependency UPnP IGD port mapper (SSDP + SOAP).
 * Avoids legacy Cling/jUPnP dependency issues on modern Android/Gradle.
 */
class UpnpPortMapper(private val context: Context) {

    private var controlUrl: String? = null
    private var serviceType: String? = null
    private val activeMappings = mutableListOf<Pair<Int, String>>()

    suspend fun mapPorts(
        tcpSignalingPort: Int,
        udpWebRtcPort: Int
    ): UpnpResult = withContext(Dispatchers.IO) {
        val localIp = getLocalIpv4Address()
            ?: return@withContext UpnpResult(false, message = "No local IPv4 address found")

        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = wifiManager?.createMulticastLock("P2PVoiceChatUPnP")?.apply {
            setReferenceCounted(false)
            acquire()
        }

        try {
            val location = discoverIgdLocation()
                ?: return@withContext UpnpResult(
                    false,
                    message = "UPnP router not found on local network"
                )

            val service = fetchControlService(location)
                ?: return@withContext UpnpResult(
                    false,
                    message = "UPnP WANIPConnection service unavailable"
                )

            controlUrl = service.first
            serviceType = service.second

            val tcpOk = addPortMapping(tcpSignalingPort, "TCP", localIp, "P2PVoiceChat-Signaling")
            if (tcpOk) activeMappings.add(tcpSignalingPort to "TCP")

            val udpOk = addPortMapping(udpWebRtcPort, "UDP", localIp, "P2PVoiceChat-WebRTC")
            if (udpOk) activeMappings.add(udpWebRtcPort to "UDP")

            val externalIp = getExternalIpAddress()

            val msg = when {
                tcpOk && udpOk -> "Mapped TCP $tcpSignalingPort & UDP $udpWebRtcPort"
                tcpOk -> "Mapped TCP $tcpSignalingPort (UDP $udpWebRtcPort failed)"
                udpOk -> "Mapped UDP $udpWebRtcPort (TCP $tcpSignalingPort failed)"
                else -> "UPnP router rejected port mappings"
            }

            UpnpResult(success = tcpOk || udpOk, externalIp = externalIp, message = msg)
        } catch (e: Exception) {
            UpnpResult(false, message = "UPnP error: ${e.localizedMessage ?: "unknown"}")
        } finally {
            if (multicastLock?.isHeld == true) {
                multicastLock.release()
            }
        }
    }

    suspend fun removeMappings() = withContext(Dispatchers.IO) {
        val url = controlUrl ?: return@withContext
        val svc = serviceType ?: return@withContext
        val toRemove = activeMappings.toList()
        activeMappings.clear()
        for ((port, proto) in toRemove) {
            runCatching { deletePortMapping(url, svc, port, proto) }
        }
    }

    private fun discoverIgdLocation(): String? {
        val searchTargets = listOf(
            "urn:schemas-upnp-org:device:InternetGatewayDevice:1",
            "urn:schemas-upnp-org:service:WANIPConnection:1",
            "urn:schemas-upnp-org:service:WANPPPConnection:1"
        )

        DatagramSocket().use { socket ->
            socket.soTimeout = 2500
            val multicastAddr = InetAddress.getByName("239.255.255.250")

            for (st in searchTargets) {
                val query = buildString {
                    append("M-SEARCH * HTTP/1.1\r\n")
                    append("HOST: 239.255.255.250:1900\r\n")
                    append("MAN: \"ssdp:discover\"\r\n")
                    append("MX: 2\r\n")
                    append("ST: $st\r\n")
                    append("\r\n")
                }
                val bytes = query.toByteArray(Charsets.UTF_8)
                val packet = DatagramPacket(bytes, bytes.size, multicastAddr, 1900)
                socket.send(packet)

                val buf = ByteArray(2048)
                val response = DatagramPacket(buf, buf.size)
                runCatching {
                    socket.receive(response)
                    val text = String(response.data, 0, response.length, Charsets.UTF_8)
                    val locationLine = text.lines()
                        .firstOrNull { it.trim().lowercase().startsWith("location:") }
                    if (locationLine != null) {
                        return locationLine.substringAfter(":").trim()
                    }
                }
            }
        }
        return null
    }

    private fun fetchControlService(descriptionUrl: String): Pair<String, String>? {
        val conn = (URL(descriptionUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 3000
            readTimeout = 3000
            requestMethod = "GET"
        }
        val xml = try {
            conn.inputStream.bufferedReader().use(BufferedReader::readText)
        } finally {
            conn.disconnect()
        }

        val candidates = listOf(
            "urn:schemas-upnp-org:service:WANIPConnection:1",
            "urn:schemas-upnp-org:service:WANIPConnection:2",
            "urn:schemas-upnp-org:service:WANPPPConnection:1"
        )

        val baseUrl = URL(descriptionUrl)
        for (target in candidates) {
            val regex = Regex(
                "<service>.*?<serviceType>\\s*${Regex.escape(target)}\\s*</serviceType>.*?<controlURL>\\s*(.*?)\\s*</controlURL>.*?</service>",
                setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
            )
            val match = regex.find(xml)
            if (match != null) {
                val rawControl = match.groupValues[1].trim()
                val resolved = URL(baseUrl, rawControl).toString()
                return resolved to target
            }
        }
        return null
    }

    private fun addPortMapping(
        port: Int,
        protocol: String,
        internalClient: String,
        description: String
    ): Boolean {
        val url = controlUrl ?: return false
        val svc = serviceType ?: return false
        val body = """
            <?xml version="1.0"?>
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
              <s:Body>
                <u:AddPortMapping xmlns:u="$svc">
                  <NewRemoteHost></NewRemoteHost>
                  <NewExternalPort>$port</NewExternalPort>
                  <NewProtocol>$protocol</NewProtocol>
                  <NewInternalPort>$port</NewInternalPort>
                  <NewInternalClient>$internalClient</NewInternalClient>
                  <NewEnabled>1</NewEnabled>
                  <NewPortMappingDescription>$description</NewPortMappingDescription>
                  <NewLeaseDuration>3600</NewLeaseDuration>
                </u:AddPortMapping>
              </s:Body>
            </s:Envelope>
        """.trimIndent()
        return sendSoap(url, "$svc#AddPortMapping", body).first
    }

    private fun deletePortMapping(
        url: String,
        svc: String,
        port: Int,
        protocol: String
    ): Boolean {
        val body = """
            <?xml version="1.0"?>
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
              <s:Body>
                <u:DeletePortMapping xmlns:u="$svc">
                  <NewRemoteHost></NewRemoteHost>
                  <NewExternalPort>$port</NewExternalPort>
                  <NewProtocol>$protocol</NewProtocol>
                </u:DeletePortMapping>
              </s:Body>
            </s:Envelope>
        """.trimIndent()
        return sendSoap(url, "$svc#DeletePortMapping", body).first
    }

    private fun getExternalIpAddress(): String? {
        val url = controlUrl ?: return null
        val svc = serviceType ?: return null
        val body = """
            <?xml version="1.0"?>
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
              <s:Body>
                <u:GetExternalIPAddress xmlns:u="$svc"></u:GetExternalIPAddress>
              </s:Body>
            </s:Envelope>
        """.trimIndent()
        val (ok, response) = sendSoap(url, "$svc#GetExternalIPAddress", body)
        if (!ok || response == null) return null
        val match = Regex("<NewExternalIPAddress>(.*?)</NewExternalIPAddress>").find(response)
        return match?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun sendSoap(url: String, soapAction: String, xmlBody: String): Pair<Boolean, String?> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 3000
            readTimeout = 3000
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
            setRequestProperty("SOAPAction", "\"$soapAction\"")
        }
        return try {
            val payload = xmlBody.toByteArray(Charsets.UTF_8)
            conn.outputStream.use { it.write(payload) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use(BufferedReader::readText)
            (code in 200..299) to text
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        fun getLocalIpv4Address(): String? {
            return runCatching {
                NetworkInterface.getNetworkInterfaces()?.toList()
                    ?.filter { it.isUp && !it.isLoopback }
                    ?.flatMap { it.inetAddresses.toList() }
                    ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                    ?.hostAddress
            }.getOrNull()
        }
    }
}
