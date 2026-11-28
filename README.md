# Simple Messaging

Native Android IP-to-IP messaging and voice-chat application.

## Implemented milestone
- Java Android application with XML layouts
- Standalone C++17 RTC core in `native/` (no JNI headers or Android dependencies)
- Thin JNI adapter in `app/src/main/cpp/` connecting Java to the standalone native core
- Minimum Android API 24; arm64-v8a and armeabi-v7a (32-bit ARM) support
- Scrollable classic UI designed to tolerate portrait and landscape
- Required age self-confirmation switch on both Join and Create
- Direct TCP room signaling with UTF-8 JSON-line packets
- UPnP IGD discovery and automatic TCP mapping for the host's signaling port; mapping is removed when the host leaves
- Host-controlled join approval and rejection
- Eight-participant limit including the host
- Duplicate participant-name rejection (case-insensitive)
- Live participant list and host-disconnect room closure
- WebRTC audio tracks on host-client peer connections (Google WebRTC peer engine via its Android Java API)
- C++17 RTC session controller under `native/`: peer registration, signaling payload validation, relay authorization, session teardown, and mute-state tracking
- JNI-only adapter under `app/src/main/cpp/jni_bridge.cpp`; CMake compiles the root `native/` sources into the Android shared library
- WebRTC DataChannel text transport relayed through the host
- SDP offer/answer and trickled ICE candidate exchange over the existing TCP signaling channel
- Shared microphone mute state synchronizes the in-app button, floating overlay, notification action, and local WebRTC audio track
- Foreground call service starts with an active room; optional overlay permission enables the draggable floating mute button
- Notification and floating overlay controls can mute/unmute or end the active room

## Current limitations
TCP room creation, joining, host approval, participant updates, and disconnect handling are implemented. This is **not yet the complete messaging app**:
- Voice and chat have a first-pass WebRTC implementation, but have not yet been tested between physical devices
- The native C++ layer controls RTC session state and validates/routes signaling decisions; the actual `PeerConnection`, audio source/track, and DataChannel objects are currently provided by the WebRTC Android SDK's Java API. This is not yet a direct `webrtc::PeerConnection` C++ engine integration
- Current topology is host-star: each client has a peer connection to the host. The host can hear each client and each client can hear the host, but client-to-client audio mixing/forwarding is not implemented
- The host relays chat DataChannel messages between connected participants
- UPnP maps the TCP signaling port and the configured WebRTC UDP port range (40000–40031); WebRTC ICE allocation is constrained to that range
- No STUN or TURN servers are configured. CGNAT is explicitly unsupported. UPnP helps only when the router exposes a compatible IGD interface and the ISP provides a reachable public IPv4 address; otherwise the user must manually forward the required ports. If the network uses CGNAT, internet hosting is unsupported
- The foreground service and overlay share mute state with the activity while the app process remains alive; this still needs physical-device testing across backgrounding and process recreation
- Reconnection after network loss is not implemented

## TCP signaling protocol
The host listens on the port entered in Create. Clients connect directly to the host IP and port entered in Join. No central server, STUN, or TURN service is used by this TCP layer; the host must be reachable over the network and the user is responsible for their firewall/router configuration.

The TCP signaling transport is currently plain TCP (not TLS) and uses one UTF-8 JSON object per line:
- `join_request`: client sends its requested display name
- `join_result`: host approves or declines the request
- `error`: host reports a full room, duplicate name, or invalid request
- `room_state`: host broadcasts the current participant names
- `signal`: WebRTC SDP and ICE JSON payloads relayed by the host
- `leave`: client leaves the room
- `ping` / `pong`: reserved keepalive packet types

The host is authoritative. It counts itself toward the eight-person limit, approves every new participant, and closes all client connections when it leaves. Names are limited to 32 characters and are unique without regard to case. Signaling packets are capped at 64 KiB.

## Build
Open in Android Studio with Android SDK 35, Android NDK, CMake 3.22.1, and JDK 17. Build the app module for arm64-v8a and armeabi-v7a. GitHub Actions builds a debug APK containing both supported ARM ABIs on pushes to `main` and manual workflow dispatches.

## Project decisions
- Maximum 8 participants including host
- Host approves or rejects join requests
- Host departure closes the room
- Manually entered host IP and port
- WebRTC DataChannels for text and WebRTC audio for voice (integration pending)
- Microphone open by default, with synchronized local mute/unmute
- No chat controls in floating overlay
- Draggable overlay constrained to the display
- Chat remains inside the main app

## License
No license has been selected. All rights are reserved unless a license file is added.


## Diagnostic logs

The app writes diagnostic logs to the app-specific external files directory:

`/storage/emulated/0/Android/data/io.github.alamingamer15ig.simplemessaging/files/logs.txt`

The logger appends timestamped Java and native C++ events, including room lifecycle, TCP signaling, WebRTC state/errors, and UPnP mapping results. At approximately 1 MiB, the current log rotates to `logs.previous.txt`. It does not record chat message contents or microphone audio. Android may remove this app-specific directory when the app is uninstalled.
