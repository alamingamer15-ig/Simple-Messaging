#pragma once

#include <string>

namespace simple_messaging::logging {
void set_file_path(const std::string& path);
void write(const char* level, const char* component, const std::string& message);
}
