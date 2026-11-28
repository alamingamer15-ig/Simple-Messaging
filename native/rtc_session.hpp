#pragma once

#include <cstdint>
#include <string>

namespace simple_messaging::rtc {

using SessionHandle = std::uint64_t;

SessionHandle create_session(bool host);
bool register_peer(SessionHandle handle, const std::string& peer_id);
void remove_peer(SessionHandle handle, const std::string& peer_id);
bool accept_signal(SessionHandle handle, const std::string& peer_id,
                   const std::string& type, const std::string& payload);
bool should_relay(SessionHandle handle, const std::string& from_id,
                  const std::string& to_id);
void set_muted(SessionHandle handle, bool muted);
bool is_muted(SessionHandle handle);
void close_session(SessionHandle handle);

} // namespace simple_messaging::rtc
