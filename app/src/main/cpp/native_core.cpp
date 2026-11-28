#include <jni.h>
#include <atomic>
#include <mutex>
#include <string>
#include <unordered_map>
#include <unordered_set>
#include <utility>

namespace {
struct RtcSession {
    bool host = false;
    bool muted = false;
    bool closed = false;
    std::unordered_set<std::string> peers;
};
std::mutex g_mutex;
std::unordered_map<jlong, RtcSession> g_sessions;
std::atomic<jlong> g_next_handle{1};

std::string from_java(JNIEnv* env, jstring value) {
    if (!value) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}
}

static bool valid_port(jint p) { return p >= 1 && p <= 65535; }

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_alamingamer15ig_simplemessaging_MainActivity_nativeValidateEndpoint(
        JNIEnv* env, jobject, jstring ip, jint port) {
    if (!ip || !valid_port(port)) return JNI_FALSE;
    const std::string value = from_java(env, ip);
    return (!value.empty() && value.find_first_of(" \t\r\n") == std::string::npos)
            ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jlong JNICALL
Java_io_github_alamingamer15ig_simplemessaging_WebRtcRoom_nativeCreateSession(
        JNIEnv*, jobject, jboolean host) {
    const jlong handle = g_next_handle.fetch_add(1);
    std::lock_guard<std::mutex> lock(g_mutex);
    RtcSession session;
    session.host = host == JNI_TRUE;
    g_sessions.emplace(handle, std::move(session));
    return handle;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_alamingamer15ig_simplemessaging_WebRtcRoom_nativeRegisterPeer(
        JNIEnv* env, jobject, jlong handle, jstring peer_id) {
    const std::string peer = from_java(env, peer_id);
    if (peer.empty()) return JNI_FALSE;
    std::lock_guard<std::mutex> lock(g_mutex);
    auto it = g_sessions.find(handle);
    if (it == g_sessions.end() || it->second.closed) return JNI_FALSE;
    if (!it->second.host && peer != "host") return JNI_FALSE;
    it->second.peers.insert(peer);
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_alamingamer15ig_simplemessaging_WebRtcRoom_nativeRemovePeer(
        JNIEnv* env, jobject, jlong handle, jstring peer_id) {
    const std::string peer = from_java(env, peer_id);
    std::lock_guard<std::mutex> lock(g_mutex);
    auto it = g_sessions.find(handle);
    if (it != g_sessions.end()) it->second.peers.erase(peer);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_alamingamer15ig_simplemessaging_WebRtcRoom_nativeAcceptSignal(
        JNIEnv* env, jobject, jlong handle, jstring peer_id, jstring type_value,
        jstring payload_value) {
    const std::string peer = from_java(env, peer_id);
    const std::string type = from_java(env, type_value);
    const std::string payload = from_java(env, payload_value);
    if (peer.empty() || payload.empty()) return JNI_FALSE;
    if (type != "offer" && type != "answer" && type != "ice") return JNI_FALSE;
    if (type == "ice" && payload.find("\"candidate\"") == std::string::npos)
        return JNI_FALSE;
    if (type != "ice" && payload.find("\"sdp\"") == std::string::npos)
        return JNI_FALSE;

    std::lock_guard<std::mutex> lock(g_mutex);
    auto it = g_sessions.find(handle);
    if (it == g_sessions.end() || it->second.closed) return JNI_FALSE;
    RtcSession& session = it->second;
    if (session.host && (type == "offer" || type == "ice")) session.peers.insert(peer);
    const bool known = session.peers.find(peer) != session.peers.end();
    const bool clientHostAlias = !session.host && session.peers.find("host") != session.peers.end();
    return (known || clientHostAlias) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_alamingamer15ig_simplemessaging_WebRtcRoom_nativeShouldRelay(
        JNIEnv* env, jobject, jlong handle, jstring from_id, jstring to_id) {
    const std::string from = from_java(env, from_id);
    const std::string to = from_java(env, to_id);
    std::lock_guard<std::mutex> lock(g_mutex);
    auto it = g_sessions.find(handle);
    if (it == g_sessions.end() || it->second.closed || !it->second.host)
        return JNI_FALSE;
    const auto& peers = it->second.peers;
    return (!from.empty() && !to.empty() && from != to &&
            peers.count(from) && peers.count(to)) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_alamingamer15ig_simplemessaging_WebRtcRoom_nativeSetRtcMuted(
        JNIEnv*, jobject, jlong handle, jboolean muted) {
    std::lock_guard<std::mutex> lock(g_mutex);
    auto it = g_sessions.find(handle);
    if (it != g_sessions.end()) it->second.muted = muted == JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_alamingamer15ig_simplemessaging_WebRtcRoom_nativeCloseSession(
        JNIEnv*, jobject, jlong handle) {
    std::lock_guard<std::mutex> lock(g_mutex);
    auto it = g_sessions.find(handle);
    if (it != g_sessions.end()) {
        it->second.closed = true;
        it->second.peers.clear();
        g_sessions.erase(it);
    }
}
