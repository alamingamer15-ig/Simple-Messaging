#include "rtc_session.hpp"

#include <atomic>
#include <mutex>
#include <unordered_map>
#include <unordered_set>

namespace simple_messaging::rtc {
namespace {

struct Session {
    explicit Session(bool is_host) : host(is_host) {}
    bool host = false;
    bool muted = false;
    std::unordered_set<std::string> peers;
};

std::mutex sessions_mutex;
std::unordered_map<SessionHandle, Session> sessions;
std::atomic<SessionHandle> next_handle{1};

bool valid_signal(const std::string& type, const std::string& payload) {
    if (payload.empty()) return false;
    if (type == "offer" || type == "answer") {
        const auto key = payload.find("\"sdp\"");
        const auto value = key == std::string::npos ? key : payload.find(':', key);
        return value != std::string::npos &&
               payload.find_first_not_of(" \t\r\n\"", value + 1) != std::string::npos;
    }
    if (type == "ice") {
        const auto key = payload.find("\"candidate\"");
        const auto value = key == std::string::npos ? key : payload.find(':', key);
        return value != std::string::npos &&
               payload.find_first_not_of(" \t\r\n\"", value + 1) != std::string::npos;
    }
    return false;
}

} // namespace

SessionHandle create_session(bool host) {
    const auto handle = next_handle.fetch_add(1);
    std::lock_guard<std::mutex> lock(sessions_mutex);
    sessions.emplace(handle, Session(host));
    return handle;
}

bool register_peer(SessionHandle handle, const std::string& peer_id) {
    if (peer_id.empty()) return false;
    std::lock_guard<std::mutex> lock(sessions_mutex);
    auto it = sessions.find(handle);
    if (it == sessions.end()) return false;
    if (!it->second.host && peer_id != "host") return false;
    return it->second.peers.insert(peer_id).second;
}

void remove_peer(SessionHandle handle, const std::string& peer_id) {
    std::lock_guard<std::mutex> lock(sessions_mutex);
    auto it = sessions.find(handle);
    if (it != sessions.end()) it->second.peers.erase(peer_id);
}

bool accept_signal(SessionHandle handle, const std::string& peer_id,
                   const std::string& type, const std::string& payload) {
    if (peer_id.empty() || !valid_signal(type, payload)) return false;
    std::lock_guard<std::mutex> lock(sessions_mutex);
    auto it = sessions.find(handle);
    if (it == sessions.end()) return false;

    Session& session = it->second;
    if (session.host && type == "offer") session.peers.insert(peer_id);
    return session.peers.find(peer_id) != session.peers.end();
}

bool should_relay(SessionHandle handle, const std::string& from_id,
                  const std::string& to_id) {
    if (from_id.empty() || to_id.empty() || from_id == to_id) return false;
    std::lock_guard<std::mutex> lock(sessions_mutex);
    auto it = sessions.find(handle);
    if (it == sessions.end() || !it->second.host) return false;
    const auto& peers = it->second.peers;
    return peers.count(from_id) != 0 && peers.count(to_id) != 0;
}

void set_muted(SessionHandle handle, bool muted) {
    std::lock_guard<std::mutex> lock(sessions_mutex);
    auto it = sessions.find(handle);
    if (it != sessions.end()) it->second.muted = muted;
}

bool is_muted(SessionHandle handle) {
    std::lock_guard<std::mutex> lock(sessions_mutex);
    auto it = sessions.find(handle);
    return it == sessions.end() || it->second.muted;
}

void close_session(SessionHandle handle) {
    std::lock_guard<std::mutex> lock(sessions_mutex);
    sessions.erase(handle);
}

} // namespace simple_messaging::rtc
