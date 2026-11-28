# Simple Messaging

Native Android IP-to-IP messaging and voice-chat application.

## Initial milestone
- Java Android application with XML layouts
- C++17 JNI native library
- Minimum Android API 24; arm64-v8a only
- Scrollable classic UI designed to tolerate portrait and landscape
- Required age self-confirmation switch on both Join and Create
- Initial foreground call-service and draggable microphone-overlay scaffold
- Notification actions for mute/unmute and ending a call
- AudioManager communication-mode lifecycle scaffold

## Not implemented yet
Networking and media are not connected in this milestone. Join/Create validate fields and show a placeholder message. There is no working WebRTC session, TCP signaling, host admission flow, participant list, chat transport, microphone capture, or remote audio. The overlay service is scaffolding and is not started by a successful call flow.

## Build
Open in Android Studio with Android SDK 35, Android NDK, CMake 3.22.1, and JDK 17. Build the app module for arm64-v8a.

## Project decisions
- Maximum 8 participants including host
- Host approves or rejects join requests
- Host departure closes the room
- Manually entered host IP and port
- WebRTC DataChannels for text and WebRTC audio for voice (integration pending)
- Microphone open by default, with local mute/unmute
- No chat controls in floating overlay
- Draggable overlay constrained to the display
- Chat remains inside the main app

## License
No license has been selected. All rights are reserved unless a license file is added.
