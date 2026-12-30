#include "core/ZipArchive.h"
#include "core/FileSystem.h"

#include <algorithm>
#include <cstring>
#include <fstream>
#include <zlib.h>

namespace amc {

namespace {

uint16_t rd16(const uint8_t* p) {
    return static_cast<uint16_t>(p[0]) | (static_cast<uint16_t>(p[1]) << 8);
}

uint32_t rd32(const uint8_t* p) {
    return static_cast<uint32_t>(p[0]) |
           (static_cast<uint32_t>(p[1]) << 8) |
           (static_cast<uint32_t>(p[2]) << 16) |
           (static_cast<uint32_t>(p[3]) << 24);
}

bool isSafeRelPath(std::string_view p) {
    if (p.empty() || p.front() == '/' || p.front() == '\\') return false;
    if (p.find("..") != std::string_view::npos) return false;
    return true;
}

}

bool ZipArchive::open(const std::string& path) {
    entries_.clear();
    path_ = path;

    std::ifstream in(path, std::ios::in | std::ios::binary | std::ios::ate);
    if (!in) return false;
    auto fileSize = in.tellg();
    if (fileSize < 22) return false;

    const size_t searchSize = static_cast<size_t>(std::min<int64_t>(fileSize, 65557));
    std::vector<uint8_t> tail(searchSize);
    in.seekg(fileSize - static_cast<std::streamoff>(searchSize), std::ios::beg);
    if (!in.read(reinterpret_cast<char*>(tail.data()), static_cast<std::streamsize>(searchSize))) return false;

    int64_t eocdIdx = -1;
    for (int64_t i = static_cast<int64_t>(searchSize) - 22; i >= 0; --i) {
        if (rd32(tail.data() + i) == 0x06054b50u) {
            eocdIdx = i;
            break;
        }
    }
    if (eocdIdx < 0) return false;

    const uint8_t* eocd = tail.data() + eocdIdx;
    uint16_t totalEntries = rd16(eocd + 10);
    uint32_t cdSize = rd32(eocd + 12);
    uint32_t cdOffset = rd32(eocd + 16);
    if (static_cast<int64_t>(cdOffset) + static_cast<int64_t>(cdSize) > fileSize) return false;

    std::vector<uint8_t> cd(cdSize);
    in.seekg(static_cast<std::streamoff>(cdOffset), std::ios::beg);
    if (!in.read(reinterpret_cast<char*>(cd.data()), static_cast<std::streamsize>(cdSize))) return false;

    size_t pos = 0;
    entries_.reserve(totalEntries);
    for (uint16_t i = 0; i < totalEntries && pos + 46 <= cd.size(); ++i) {
        if (rd32(cd.data() + pos) != 0x02014b50u) break;
        ZipEntry e;
        e.method = rd16(cd.data() + pos + 10);
        e.compressedSize = rd32(cd.data() + pos + 20);
        e.uncompressedSize = rd32(cd.data() + pos + 24);
        uint16_t nameLen = rd16(cd.data() + pos + 28);
        uint16_t extraLen = rd16(cd.data() + pos + 30);
        uint16_t commentLen = rd16(cd.data() + pos + 32);
        e.localHeaderOffset = rd32(cd.data() + pos + 42);
        if (pos + 46 + nameLen > cd.size()) break;
        e.name.assign(reinterpret_cast<const char*>(cd.data() + pos + 46), nameLen);
        entries_.push_back(std::move(e));
        pos += 46 + nameLen + extraLen + commentLen;
    }
    return !entries_.empty();
}

bool ZipArchive::hasEntry(std::string_view name) const {
    for (const auto& e : entries_) {
        if (e.name == name) return true;
    }
    return false;
}

std::optional<std::vector<uint8_t>> ZipArchive::readEntry(std::string_view name) const {
    const ZipEntry* target = nullptr;
    for (const auto& e : entries_) {
        if (e.name == name) {
            target = &e;
            break;
        }
    }
    if (!target) return std::nullopt;

    std::ifstream in(path_, std::ios::in | std::ios::binary);
    if (!in) return std::nullopt;
    in.seekg(static_cast<std::streamoff>(target->localHeaderOffset), std::ios::beg);
    uint8_t lh[30];
    if (!in.read(reinterpret_cast<char*>(lh), sizeof(lh))) return std::nullopt;
    if (rd32(lh) != 0x04034b50u) return std::nullopt;
    uint16_t nameLen = rd16(lh + 26);
    uint16_t extraLen = rd16(lh + 28);
    in.seekg(static_cast<std::streamoff>(nameLen + extraLen), std::ios::cur);

    std::vector<uint8_t> comp(target->compressedSize);
    if (target->compressedSize > 0 &&
        !in.read(reinterpret_cast<char*>(comp.data()), static_cast<std::streamsize>(target->compressedSize))) {
        return std::nullopt;
    }

    if (target->method == 0) {
        return comp;
    }
    if (target->method == 8) {
        std::vector<uint8_t> out(target->uncompressedSize);
        z_stream zs{};
        zs.next_in = comp.data();
        zs.avail_in = static_cast<uInt>(comp.size());
        zs.next_out = out.data();
        zs.avail_out = static_cast<uInt>(out.size());
        if (inflateInit2(&zs, -MAX_WBITS) != Z_OK) return std::nullopt;
        int ret = inflate(&zs, Z_FINISH);
        inflateEnd(&zs);
        if (ret != Z_STREAM_END && ret != Z_OK) return std::nullopt;
        out.resize(zs.total_out);
        return out;
    }
    return std::nullopt;
}

std::optional<std::string> ZipArchive::readEntryText(std::string_view name) const {
    auto bytes = readEntry(name);
    if (!bytes) return std::nullopt;
    return std::string(reinterpret_cast<const char*>(bytes->data()), bytes->size());
}

bool ZipArchive::extractAll(const std::string& destDir, const std::vector<std::string>& excludePrefixes) const {
    if (!fs::ensureDir(destDir)) return false;
    for (const auto& e : entries_) {
        if (!isSafeRelPath(e.name)) continue;
        bool excluded = false;
        for (const auto& pre : excludePrefixes) {
            if (e.name.rfind(pre, 0) == 0) {
                excluded = true;
                break;
            }
        }
        if (excluded) continue;
        std::string dstPath = fs::joinPath(destDir, e.name);
        if (!e.name.empty() && e.name.back() == '/') {
            fs::ensureDir(dstPath);
            continue;
        }
        auto data = readEntry(e.name);
        if (!data) return false;
        if (!fs::writeBinaryAtomic(dstPath, data->data(), data->size())) return false;
    }
    return true;
}

}
