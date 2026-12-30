#pragma once

#include <cstdint>
#include <optional>
#include <string>
#include <string_view>
#include <vector>

namespace amc::fs {

std::string joinPath(std::string_view a, std::string_view b);
std::string sanitizeName(std::string_view name);
bool exists(const std::string& path);
bool isDirectory(const std::string& path);
bool ensureDir(const std::string& path);
bool removeRecursive(const std::string& path);
bool copyRecursive(const std::string& src, const std::string& dst);
bool renamePath(const std::string& from, const std::string& to);
int64_t fileSize(const std::string& path);
std::optional<std::string> readTextFile(const std::string& path);
std::optional<std::vector<uint8_t>> readBinaryFile(const std::string& path);
bool writeAtomic(const std::string& path, std::string_view content);
bool writeBinaryAtomic(const std::string& path, const uint8_t* data, size_t len);
std::vector<std::string> listDirNames(const std::string& path);

}
