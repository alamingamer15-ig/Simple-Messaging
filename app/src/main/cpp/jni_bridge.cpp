#include <jni.h>

#include "rtc_session.hpp"
#include "upnp_igd.hpp"
#include "logger.hpp"

#include <string>

namespace {

std::string from_java(JNIEnv* env, jstring value) {
    if (!value) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

} // namespace

extern "C" JNIEXPORT void JNICALL
Java_io_github_alamingamer15ig_simplemessaging_MainActivity_nativeSetLogPath(
        JNIEnv* env, jobject, jstring path) {
    simple_messaging::logging::set_file_path(from_java(env, path));
    simple_messaging::logging::write("INFO", "NATIVE", "Native logger initialized");
}

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_alamingamer15ig_simplemessaging_MainActivity_nativeValidateEndpoint(
        JNIEnv* env, jobject, jstring ip, jint port) {
    if (!ip || port < 1 || port > 65535) return JNI_FALSE;
    const std::string value = from_java(env, ip);
    return (!value.empty() && value.find_first_of(" \t\r\n") == std::string::npos)
            ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jlong JNICALL
Java_io_github_alamingamer15ig_simplemessaging_WebRtcRoom_nativeCreateSession(
        JNIEnv*, jobject, jboolean host) {
    return static_cast<jlong>(
            simple_messaging::rtc::create_session(host == JNI_TRUE));
}

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_alamingamer15ig_simplemessaging_WebRtcRoom_nativeRegisterPeer(
        JNIEnv* env, jobject, jlong handle, jstring peer_id) {
    return simple_messaging::rtc::register_peer(
            static_cast<simple_messaging::rtc::SessionHandle>(handle),
            from_java(env, peer_id)) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_alamingamer15ig_simplemessaging_WebRtcRoom_nativeRemovePeer(
        JNIEnv* env, jobject, jlong handle, jstring peer_id) {
    simple_messaging::rtc::remove_peer(
            static_cast<simple_messaging::rtc::SessionHandle>(handle),
            from_java(env, peer_id));
}

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_alamingamer15ig_simplemessaging_WebRtcRoom_nativeAcceptSignal(
        JNIEnv* env, jobject, jlong handle, jstring peer_id, jstring type, jstring payload) {
    return simple_messaging::rtc::accept_signal(
            static_cast<simple_messaging::rtc::SessionHandle>(handle),
            from_java(env, peer_id), from_java(env, type), from_java(env, payload))
            ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_alamingamer15ig_simplemessaging_WebRtcRoom_nativeShouldRelay(
        JNIEnv* env, jobject, jlong handle, jstring from_id, jstring to_id) {
    return simple_messaging::rtc::should_relay(
            static_cast<simple_messaging::rtc::SessionHandle>(handle),
            from_java(env, from_id), from_java(env, to_id)) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_alamingamer15ig_simplemessaging_WebRtcRoom_nativeSetRtcMuted(
        JNIEnv*, jobject, jlong handle, jboolean muted) {
    simple_messaging::rtc::set_muted(
            static_cast<simple_messaging::rtc::SessionHandle>(handle), muted == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_alamingamer15ig_simplemessaging_WebRtcRoom_nativeCloseSession(
        JNIEnv*, jobject, jlong handle) {
    simple_messaging::rtc::close_session(
            static_cast<simple_messaging::rtc::SessionHandle>(handle));
}

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_alamingamer15ig_simplemessaging_MainActivity_nativeUpnpMapTcp(
        JNIEnv*, jobject, jint port) {
    if (port < 1 || port > 65535) return JNI_FALSE;
    const bool ok = simple_messaging::upnp::map_tcp_port(static_cast<std::uint16_t>(port));
    simple_messaging::logging::write(ok ? "INFO" : "WARN", "UPNP", ok ? "TCP port mapping succeeded" : "TCP port mapping failed");
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_alamingamer15ig_simplemessaging_MainActivity_nativeUpnpUnmapTcp(
        JNIEnv*, jobject, jint port) {
    if (port >= 1 && port <= 65535)
        simple_messaging::upnp::unmap_tcp_port(static_cast<std::uint16_t>(port));
}

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_alamingamer15ig_simplemessaging_MainActivity_nativeUpnpMapUdpRange(
        JNIEnv*, jobject, jint first, jint last) {
    if (first < 1 || first > 65535 || last < first || last > 65535) return JNI_FALSE;
    const bool ok = simple_messaging::upnp::map_udp_range(
            static_cast<std::uint16_t>(first), static_cast<std::uint16_t>(last));
    simple_messaging::logging::write(ok ? "INFO" : "WARN", "UPNP", ok ? "UDP port range mapping succeeded" : "UDP port range mapping failed");
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_alamingamer15ig_simplemessaging_MainActivity_nativeUpnpUnmapUdpRange(
        JNIEnv*, jobject, jint first, jint last) {
    if (first >= 1 && first <= 65535 && last >= first && last <= 65535)
        simple_messaging::upnp::unmap_udp_range(
                static_cast<std::uint16_t>(first), static_cast<std::uint16_t>(last));
}
