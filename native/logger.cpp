#include "logger.hpp"

#include <fcntl.h>
#include <unistd.h>

#include <chrono>
#include <ctime>
#include <iomanip>
#include <mutex>
#include <sstream>
#include <string>

namespace simple_messaging::logging {
namespace {
std::mutex log_mutex;
std::string log_path;
}

void set_file_path(const std::string& path) {
    std::lock_guard<std::mutex> lock(log_mutex);
    log_path = path;
}

void write(const char* level, const char* component, const std::string& message) {
    std::lock_guard<std::mutex> lock(log_mutex);
    if (log_path.empty()) return;
    const auto now = std::chrono::system_clock::now();
    const std::time_t value = std::chrono::system_clock::to_time_t(now);
    std::tm local{};
    localtime_r(&value, &local);
    const auto millis = std::chrono::duration_cast<std::chrono::milliseconds>(
            now.time_since_epoch()).count() % 1000;
    std::ostringstream line;
    line << std::put_time(&local, "%Y-%m-%d %H:%M:%S") << '.'
         << std::setw(3) << std::setfill('0') << millis << ' '
         << (level ? level : "INFO") << ' '
         << (component ? component : "NATIVE") << ' '
         << message << '\n';
    const std::string text = line.str();
    const int fd = open(log_path.c_str(), O_WRONLY | O_CREAT | O_APPEND | O_CLOEXEC, 0600);
    if (fd < 0) return;
    std::size_t offset = 0;
    while (offset < text.size()) {
        const ssize_t count = ::write(fd, text.data() + offset, text.size() - offset);
        if (count <= 0) break;
        offset += static_cast<std::size_t>(count);
    }
    close(fd);
}
}
