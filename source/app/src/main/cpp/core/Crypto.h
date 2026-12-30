#pragma once

#include <cstddef>
#include <cstdint>
#include <string>
#include <string_view>

namespace amc::crypto {

std::string sha1Hex(const uint8_t* data, size_t len);
std::string sha1FileHex(const std::string& path);
std::string sha256Hex(const uint8_t* data, size_t len);
std::string sha256FileHex(const std::string& path);

}
