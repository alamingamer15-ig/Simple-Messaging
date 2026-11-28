# Simple Messaging

Native Android IP-to-IP messaging and voice-chat application.

## Implemented milestone
- Java Android application with XML layouts
- C++17 JNI library for endpoint validation and the future media layer
- Minimum Android API 24; arm64-v8a only
- Scrollable classic UI designed to tolerate portrait and landscape
- Required age self-confirmation switch on both Join and Create
- Direct TCP room signaling with UTF-8 JSON-line packets
- Host-controlled join approval and rejection
- Eight-participant limit including the host
- Duplicate participant-name rejection (case-insensitive)
- Live participant list and host-disconnect room closure
- TCP signaling message relay hooks reserved for WebRTC SDP/ICE payloads

## Current limitations
TCP room creation, joining, host approval, participant updates, and disconnect handling are implemented. This is **not yet the complete messaging app**:
- WebRTC is not integrated; there is no SDP/ICE negotiation UI or peer-connection lifecycle yet
- The TCP signal relay API is present, but no WebRTC code currently calls it
- Chat messages are still local previews; they are not broadcast to other participants
- Microphone capture, remote audio, and actual mute-track control are not connected
- The floating microphone overlay remains scaffolding and is not started by room creation
- Reconnection after network loss is not implemented

## TCP signaling protocol
The host listens on the port entered in Create. Clients connect directly to the host IP and port entered in Join. No central server, STUN, or TURN service is used by this TCP layer; the host must be reachable over the network and the user is responsible for their firewall/router configuration.

The transport uses one UTF-8 JSON object per line:
- `join_request`: client sends its requested display name
- `join_result`: host approves or declines the request
- `error`: host reports a full room, duplicate name, or invalid request
- `room_state`: host broadcasts the current participant names
- `signal`: opaque JSON payload relayed through the host for later SDP/ICE signaling
- `leave`: client leaves the room
- `ping` / `pong`: reserved keepalive packet types

The host is authoritative. It counts itself toward the eight-person limit, approves every new participant, and closes all client connections when it leaves. Names are limited to 32 characters and are unique without regard to case. Signaling packets are capped at 64 KiB.

## Build
Open in Android Studio with Android SDK 35, Android NDK, CMake 3.22.1, and JDK 17. Build the app module for arm64-v8a. GitHub Actions builds a debug APK for arm64-v8a on pushes to `main` and manual workflow dispatches.

## Project decisions
- Maximum 8 participants including host
- Host approves or rejects join requests
- Host departure closes the room
- Manually entered host IP and port
- WebRTC DataChannels for text and WebRTC audio for voice (integration pending)
- Microphone open by default, with local mute/unmute (media integration pending)
- No chat controls in floating overlay
- Draggable overlay constrained to the display
- Chat remains inside the main app

## License
No license has been selected. All rights are reserved unless a license file is added.
