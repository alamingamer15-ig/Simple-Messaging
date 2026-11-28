#include "upnp_igd.hpp"

#include <arpa/inet.h>
#include <netdb.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <unistd.h>

#include <array>
#include <cstring>
#include <string>
#include <vector>

namespace simple_messaging::upnp {
namespace {

struct Url { std::string host, path; int port = 80; };

bool parse_url(const std::string& value, Url& out) {
    const auto scheme = value.find("://");
    if (scheme == std::string::npos || value.substr(0, scheme) != "http") return false;
    const auto start = scheme + 3;
    const auto slash = value.find('/', start);
    std::string authority = value.substr(start, slash == std::string::npos ? std::string::npos : slash - start);
    out.path = slash == std::string::npos ? "/" : value.substr(slash);
    const auto colon = authority.rfind(':');
    if (colon != std::string::npos) {
        out.host = authority.substr(0, colon);
        try { out.port = std::stoi(authority.substr(colon + 1)); } catch (...) { return false; }
    } else out.host = authority;
    return !out.host.empty() && out.port > 0 && out.port <= 65535;
}

std::string http_request(const Url& url, const std::string& request) {
    addrinfo hints{}; hints.ai_family = AF_INET; hints.ai_socktype = SOCK_STREAM;
    addrinfo* addresses = nullptr;
    const std::string service = std::to_string(url.port);
    if (getaddrinfo(url.host.c_str(), service.c_str(), &hints, &addresses) != 0) return {};
    int fd = -1;
    for (auto* a = addresses; a; a = a->ai_next) {
        fd = socket(a->ai_family, a->ai_socktype, a->ai_protocol);
        if (fd >= 0 && connect(fd, a->ai_addr, a->ai_addrlen) == 0) break;
        if (fd >= 0) close(fd);
        fd = -1;
    }
    freeaddrinfo(addresses);
    if (fd < 0) return {};
    timeval timeout{3, 0};
    setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &timeout, sizeof(timeout));
    setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &timeout, sizeof(timeout));
    std::size_t sent = 0;
    while (sent < request.size()) {
        const auto n = send(fd, request.data() + sent, request.size() - sent, 0);
        if (n <= 0) { close(fd); return {}; }
        sent += static_cast<std::size_t>(n);
    }
    std::string response;
    std::array<char, 4096> buffer{};
    for (;;) {
        const auto n = recv(fd, buffer.data(), buffer.size(), 0);
        if (n <= 0) break;
        response.append(buffer.data(), static_cast<std::size_t>(n));
        if (response.size() > 1024 * 1024) break;
    }
    close(fd);
    return response;
}

std::string xml_value(const std::string& xml, const std::string& tag) {
    const auto open = xml.find("<" + tag + ">");
    if (open == std::string::npos) return {};
    const auto start = open + tag.size() + 2;
    const auto end = xml.find("</" + tag + ">", start);
    return end == std::string::npos ? std::string{} : xml.substr(start, end - start);
}

std::string local_ipv4() {
    int fd = socket(AF_INET, SOCK_DGRAM, 0);
    if (fd < 0) return {};
    sockaddr_in remote{}; remote.sin_family = AF_INET; remote.sin_port = htons(9);
    inet_pton(AF_INET, "192.0.2.1", &remote.sin_addr);
    if (connect(fd, reinterpret_cast<sockaddr*>(&remote), sizeof(remote)) != 0) { close(fd); return {}; }
    sockaddr_in local{}; socklen_t len = sizeof(local);
    const bool ok = getsockname(fd, reinterpret_cast<sockaddr*>(&local), &len) == 0;
    close(fd);
    if (!ok) return {};
    std::array<char, INET_ADDRSTRLEN> text{};
    return inet_ntop(AF_INET, &local.sin_addr, text.data(), text.size()) ? text.data() : "";
}

bool discover(Url& control, std::string& service_type) {
    int fd = socket(AF_INET, SOCK_DGRAM, 0);
    if (fd < 0) return false;
    timeval timeout{2, 0};
    setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &timeout, sizeof(timeout));
    sockaddr_in target{}; target.sin_family = AF_INET; target.sin_port = htons(1900);
    inet_pton(AF_INET, "239.255.255.250", &target.sin_addr);
    const char* targets[] = {
        "urn:schemas-upnp-org:device:InternetGatewayDevice:1",
        "urn:schemas-upnp-org:service:WANIPConnection:1",
        "urn:schemas-upnp-org:service:WANPPPConnection:1"
    };
    std::string location;
    for (const char* st : targets) {
        const std::string query = std::string("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: ") + st + "\r\n\r\n";
        sendto(fd, query.data(), query.size(), 0, reinterpret_cast<sockaddr*>(&target), sizeof(target));
        std::array<char, 4096> response{};
        const auto n = recv(fd, response.data(), response.size(), 0);
        if (n > 0) {
            std::string packet(response.data(), static_cast<std::size_t>(n));
            auto pos = packet.find("LOCATION:");
            if (pos == std::string::npos) pos = packet.find("Location:");
            if (pos != std::string::npos) {
                pos = packet.find(':', pos) + 1;
                while (pos < packet.size() && packet[pos] == ' ') ++pos;
                auto end = packet.find_first_of("\r\n", pos);
                location = packet.substr(pos, end - pos);
                break;
            }
        }
    }
    close(fd);
    if (location.empty()) return false;
    Url description_url;
    if (!parse_url(location, description_url)) return false;
    const std::string response = http_request(description_url,
        "GET " + description_url.path + " HTTP/1.1\r\nHost: " + description_url.host +
        "\r\nConnection: close\r\n\r\n");
    const auto split = response.find("\r\n\r\n");
    if (split == std::string::npos || response.find(" 200 ") == std::string::npos) return false;
    const std::string xml = response.substr(split + 4);
    const char* services[] = {"WANIPConnection:2", "WANIPConnection:1", "WANPPPConnection:1"};
    for (const char* wanted : services) {
        const auto service_pos = xml.find(wanted);
        if (service_pos == std::string::npos) continue;
        const auto begin = xml.rfind("<service>", service_pos);
        const auto end = xml.find("</service>", service_pos);
        if (begin == std::string::npos || end == std::string::npos) continue;
        const std::string service = xml.substr(begin, end - begin);
        service_type = xml_value(service, "serviceType");
        std::string path = xml_value(service, "controlURL");
        if (path.empty() || service_type.empty()) continue;
        if (path.front() != '/') {
            const auto last = description_url.path.rfind('/');
            path = description_url.path.substr(0, last == std::string::npos ? 0 : last + 1) + path;
        }
        control = description_url; control.path = path;
        return true;
    }
    return false;
}

bool soap(const Url& control, const std::string& service, const std::string& action,
          const std::string& arguments) {
    const std::string body = "<?xml version=\"1.0\"?>"
        "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">"
        "<s:Body><u:" + action + " xmlns:u=\"" + service + "\">" + arguments +
        "</u:" + action + "></s:Body></s:Envelope>";
    const std::string request = "POST " + control.path + " HTTP/1.1\r\nHost: " + control.host +
        ":" + std::to_string(control.port) + "\r\nContent-Type: text/xml; charset=\"utf-8\"\r\nSOAPAction: \"" +
        service + "#" + action + "\"\r\nContent-Length: " + std::to_string(body.size()) +
        "\r\nConnection: close\r\n\r\n" + body;
    const std::string response = http_request(control, request);
    return response.find(" 200 ") != std::string::npos;
}

} // namespace

namespace {
bool add_mapping(const Url& control, const std::string& service,
                 const std::string& local, std::uint16_t port,
                 const char* protocol, const char* description) {
    const std::string p = std::to_string(port);
    const std::string args =
        "<NewRemoteHost></NewRemoteHost><NewExternalPort>" + p + "</NewExternalPort>"
        "<NewProtocol>" + protocol + "</NewProtocol><NewInternalPort>" + p + "</NewInternalPort>"
        "<NewInternalClient>" + local + "</NewInternalClient><NewEnabled>1</NewEnabled>"
        "<NewPortMappingDescription>" + description + "</NewPortMappingDescription>"
        "<NewLeaseDuration>0</NewLeaseDuration>";
    return soap(control, service, "AddPortMapping", args);
}
void delete_mapping(const Url& control, const std::string& service,
                    std::uint16_t port, const char* protocol) {
    const std::string p = std::to_string(port);
    soap(control, service, "DeletePortMapping",
         "<NewRemoteHost></NewRemoteHost><NewExternalPort>" + p +
         "</NewExternalPort><NewProtocol>" + protocol + "</NewProtocol>");
}
} // namespace

bool map_tcp_port(std::uint16_t port) {
    if (port == 0) return false;
    Url control; std::string service;
    if (!discover(control, service)) return false;
    const std::string local = local_ipv4();
    return !local.empty() && add_mapping(control, service, local, port, "TCP",
                                         "Simple Messaging signaling");
}

void unmap_tcp_port(std::uint16_t port) {
    if (port == 0) return;
    Url control; std::string service;
    if (discover(control, service)) delete_mapping(control, service, port, "TCP");
}

bool map_udp_range(std::uint16_t first, std::uint16_t last) {
    if (first == 0 || last < first || static_cast<unsigned>(last) - first > 64) return false;
    Url control; std::string service;
    if (!discover(control, service)) return false;
    const std::string local = local_ipv4();
    if (local.empty()) return false;
    std::uint16_t current = first;
    for (; current <= last; ++current) {
        if (!add_mapping(control, service, local, current, "UDP",
                         "Simple Messaging WebRTC media")) {
            for (std::uint16_t rollback = first; rollback < current; ++rollback)
                delete_mapping(control, service, rollback, "UDP");
            return false;
        }
    }
    return true;
}

void unmap_udp_range(std::uint16_t first, std::uint16_t last) {
    if (first == 0 || last < first || static_cast<unsigned>(last) - first > 64) return;
    Url control; std::string service;
    if (!discover(control, service)) return;
    for (std::uint16_t port = first; port <= last; ++port)
        delete_mapping(control, service, port, "UDP");
}

} // namespace simple_messaging::upnp
