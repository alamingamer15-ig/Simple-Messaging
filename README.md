# P2P Voice Chat (Android SDK 24–35)

Minimal microphone-only voice chat app for Android (`minSdk = 24`, `targetSdk = 35`, `compileSdk = 35`).

## Features
- **Name required** before creating or joining a room.
- **No password** to join rooms.
- **Direct IP-to-IP** signaling + **WebRTC** audio over UDP (no central server, no text chat, no video).
- **UPnP port mapping** automatically runs when pressing **Create Room** (zero external UPnP dependencies).
- **Notification-bar join prompt** with **Allow / Deny** buttons for the host (no `SYSTEM_ALERT_WINDOW` overlays).
- **Audio mode**: Sets `AudioManager.MODE_IN_COMMUNICATION` on host/join and restores on leave.
- **Call controls** (**Mute**, **Unmute**, **Leave**) inside both the app and the persistent foreground notification.
- **Clean shutdown**: Pressing **Leave** closes/disposes the WebRTC `PeerConnection`, closes sockets, removes UPnP mappings, and stops the foreground service.

## How to Open & Build
1. Unzip and open the folder in **Android Studio** (Ladybug / 2024.2+ recommended for AGP 8.7.3 & API 35).
2. Let Android Studio sync Gradle and download `io.github.webrtc-sdk:android:150.7871.10`.
3. Run on two Android devices (API 24–35).

## Important Network Note
- Signaling runs on TCP port `50000` (configurable on the Lobby screen), mapped via UPnP on Create.
- UPnP also attempts to map UDP port `50001`. Note that stock prebuilt `libwebrtc` Android picks an ephemeral local UDP port for ICE host candidates inside the app unless compiled from source with a fixed port range. On the same LAN, direct UDP host candidates connect automatically. Over the public internet behind symmetric NAT/CGNAT, you may need router port forwarding or a STUN/TURN server.
