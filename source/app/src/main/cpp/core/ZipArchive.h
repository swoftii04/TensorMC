#pragma once

#include <cstdint>
#include <optional>
#include <string>
#include <string_view>
#include <vector>

namespace amc {

struct ZipEntry {
    std::string name;
    uint16_t method = 0;
    uint32_t compressedSize = 0;
    uint32_t uncompressedSize = 0;
    uint32_t localHeaderOffset = 0;
};

class ZipArchive {
public:
    bool open(const std::string& path);
    bool isOpen() const { return !entries_.empty(); }
    const std::vector<ZipEntry>& entries() const { return entries_; }

    bool hasEntry(std::string_view name) const;
    std::optional<std::vector<uint8_t>> readEntry(std::string_view name) const;
    std::optional<std::string> readEntryText(std::string_view name) const;
    bool extractAll(const std::string& destDir, const std::vector<std::string>& excludePrefixes = {}) const;

private:
    std::string path_;
    std::vector<ZipEntry> entries_;
};

}
