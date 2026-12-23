# P2P Voice Chat (Lightweight Android SDK 24–35)

Package: `io.github.alamingamer15_ig`

## Lightweight Architecture
Only **2 dependencies** total:
- `androidx.core:core-ktx:1.15.0` (API 24–35 `ServiceCompat`, `NotificationCompat`, `WindowInsetsCompat`)
- `io.github.webrtc-sdk:android:150.7871.10` (WebRTC audio)

Removed all heavy libraries: no Jetpack Compose, no Material 3, no `material-icons-extended`, no AppCompat, no Coroutines, no Lifecycle KTX.
Release builds enable R8 (`isMinifyEnabled = true`), `isShrinkResources = true`, and ARM ABI filtering (`arm64-v8a`, `armeabi-v7a`).

## Features
- **Studio mic (`🎙️`) launcher icon** (adaptive XML for API 26+ and PNG fallbacks for API 24–25)
- **Name required** before creating or joining a room
- **No password** to join rooms
- **Direct IP-to-IP** signaling + **WebRTC** audio over UDP (microphone only, no chat, no video)
- **UPnP port mapping** automatically runs on **Create Room**
- **Notification-bar Join Request prompt** with **Allow / Deny** buttons (plus inline card in app — zero UI overlays)
- **`AudioManager.MODE_IN_COMMUNICATION`** set on host/join and restored on leave
- **Mute / Unmute / Leave** inside both the app and the persistent foreground notification
- **Clean shutdown** on Leave: closes/disposes `PeerConnection`, signaling, UPnP lease, and foreground service

## Build Commands (in Android Studio or machine with Android SDK + Gradle)
```bash
gradle assembleDebug
gradle assembleRelease
```
