#include "rtc_session.hpp"

#include <cassert>
#include <iostream>

using namespace simple_messaging::rtc;

int main() {
    const auto host = create_session(true);
    assert(host != 0);
    assert(register_peer(host, "alice"));
    assert(!register_peer(host, "alice")); // duplicate IDs are rejected
    assert(register_peer(host, "bob"));
    assert(!register_peer(host, ""));

    assert(accept_signal(host, "alice", "ice", R"({"candidate":"candidate:1"})"));\n    assert(accept_signal(host, "alice", "offer", R"({"type":"offer","sdp":"v=0"})"));
    assert(!accept_signal(host, "mallory", "answer", R"({"sdp":"v=0"})"));
    assert(!accept_signal(host, "alice", "offer", R"({"type":"offer"})"));
    assert(!accept_signal(host, "alice", "ice", R"({"candidate":""})"));
    assert(!accept_signal(host, "alice", "unknown", R"({"sdp":"v=0"})"));

    assert(should_relay(host, "alice", "bob"));
    assert(!should_relay(host, "alice", "alice"));
    assert(!should_relay(host, "alice", "mallory"));

    assert(!is_muted(host));
    set_muted(host, true);
    assert(is_muted(host));
    set_muted(host, false);
    assert(!is_muted(host));

    remove_peer(host, "bob");
    assert(!should_relay(host, "alice", "bob"));
    close_session(host);
    assert(!register_peer(host, "charlie"));
    assert(!should_relay(host, "alice", "charlie"));
    assert(is_muted(host)); // unknown/closed handles fail safe as muted

    const auto client = create_session(false);
    assert(register_peer(client, "host"));
    assert(!register_peer(client, "other"));
    assert(accept_signal(client, "host", "answer", R"({"type":"answer","sdp":"v=0"})"));
    assert(!accept_signal(client, "other", "answer", R"({"sdp":"v=0"})"));
    close_session(client);

    std::cout << "RTC session tests passed\n";
    return 0;
}
