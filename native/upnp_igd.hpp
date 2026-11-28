#pragma once

#include <cstdint>

namespace simple_messaging::upnp {

// Returns true only when an IGD accepted the TCP mapping.
// Discovery and SOAP requests are blocking; call from a worker thread.
bool map_tcp_port(std::uint16_t port);
void unmap_tcp_port(std::uint16_t port);

} // namespace simple_messaging::upnp
