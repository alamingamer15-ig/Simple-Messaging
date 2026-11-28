#include "rtc_session.hpp"
#include "logger.hpp"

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

bool has_nonempty_string_field(const std::string& json, const char* field) {
    const std::string key = std::string("\"") + field + "\"";
    std::size_t pos = json.find(key);
    if (pos == std::string::npos) return false;
    pos += key.size();

    while (pos < json.size() && (json[pos] == ' ' || json[pos] == '\t' ||
           json[pos] == '\r' || json[pos] == '\n')) ++pos;
    if (pos >= json.size() || json[pos++] != ':') return false;

    while (pos < json.size() && (json[pos] == ' ' || json[pos] == '\t' ||
           json[pos] == '\r' || json[pos] == '\n')) ++pos;
    if (pos >= json.size() || json[pos++] != '"') return false;

    const std::size_t value_start = pos;
    while (pos < json.size()) {
        if (json[pos] == '\\') {
            if (pos + 1 >= json.size()) return false;
            pos += 2;
            continue;
        }
        if (json[pos] == '"') return pos > value_start;
        ++pos;
    }
    return false;
}

bool valid_signal(const std::string& type, const std::string& payload) {
    if (type == "offer" || type == "answer")
        return has_nonempty_string_field(payload, "sdp");
    if (type == "ice")
        return has_nonempty_string_field(payload, "candidate");
    return false;
}

} // namespace

SessionHandle create_session(bool host) {
    const auto handle = next_handle.fetch_add(1);
    std::lock_guard<std::mutex> lock(sessions_mutex);
    sessions.emplace(handle, Session(host));
    logging::write("INFO", "RTC", host ? "Native host session created" : "Native client session created");
    return handle;
}

bool register_peer(SessionHandle handle, const std::string& peer_id) {
    if (peer_id.empty()) return false;
    std::lock_guard<std::mutex> lock(sessions_mutex);
    auto it = sessions.find(handle);
    if (it == sessions.end()) return false;
    if (!it->second.host && peer_id != "host") return false;
    const bool inserted = it->second.peers.insert(peer_id).second;
    logging::write(inserted ? "INFO" : "WARN", "RTC", inserted ? "Peer registered" : "Duplicate peer registration");
    return inserted;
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
    if (session.host && (type == "offer" || type == "ice")) session.peers.insert(peer_id);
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
    logging::write("INFO", "RTC", "Native RTC session closed");
}

} // namespace simple_messaging::rtc
