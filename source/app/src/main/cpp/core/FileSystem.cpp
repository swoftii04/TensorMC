#include "core/FileSystem.h"

#include <atomic>
#include <cctype>
#include <filesystem>
#include <fstream>
#include <system_error>
#include <unistd.h>

namespace amc::fs {

namespace stdfs = std::filesystem;

std::string joinPath(std::string_view a, std::string_view b) {
    if (a.empty()) return std::string(b);
    if (b.empty()) return std::string(a);
    std::string out(a);
    while (!out.empty() && out.back() == '/') out.pop_back();
    while (!b.empty() && b.front() == '/') b.remove_prefix(1);
    out.push_back('/');
    out.append(b);
    return out;
}

std::string sanitizeName(std::string_view name) {
    std::string out;
    out.reserve(name.size());
    for (unsigned char c : name) {
        if (std::isalnum(c) || c == '-' || c == '_' || c == '.' || c == ' ') {
            out.push_back(static_cast<char>(c));
        } else {
            out.push_back('_');
        }
    }
    while (!out.empty() && (out.front() == ' ' || out.front() == '.')) out.erase(out.begin());
    while (!out.empty() && (out.back() == ' ' || out.back() == '.')) out.pop_back();
    return out.empty() ? "instance" : out;
}

bool exists(const std::string& path) {
    std::error_code ec;
    return stdfs::exists(path, ec);
}

bool isDirectory(const std::string& path) {
    std::error_code ec;
    return stdfs::is_directory(path, ec);
}

bool ensureDir(const std::string& path) {
    if (path.empty()) return false;
    std::error_code ec;
    if (stdfs::is_directory(path, ec)) return true;
    return stdfs::create_directories(path, ec);
}

bool removeRecursive(const std::string& path) {
    std::error_code ec;
    stdfs::remove_all(path, ec);
    return !ec;
}

bool copyRecursive(const std::string& src, const std::string& dst) {
    std::error_code ec;
    ensureDir(dst);
    stdfs::copy(src, dst, stdfs::copy_options::recursive | stdfs::copy_options::overwrite_existing, ec);
    return !ec;
}

bool renamePath(const std::string& from, const std::string& to) {
    std::error_code ec;
    stdfs::rename(from, to, ec);
    return !ec;
}

int64_t fileSize(const std::string& path) {
    std::error_code ec;
    auto sz = stdfs::file_size(path, ec);
    return ec ? -1 : static_cast<int64_t>(sz);
}

std::optional<std::string> readTextFile(const std::string& path) {
    std::ifstream in(path, std::ios::in | std::ios::binary);
    if (!in) return std::nullopt;
    std::string data((std::istreambuf_iterator<char>(in)), std::istreambuf_iterator<char>());
    return data;
}

std::optional<std::vector<uint8_t>> readBinaryFile(const std::string& path) {
    std::ifstream in(path, std::ios::in | std::ios::binary | std::ios::ate);
    if (!in) return std::nullopt;
    auto sz = in.tellg();
    if (sz < 0) return std::nullopt;
    in.seekg(0, std::ios::beg);
    std::vector<uint8_t> buf(static_cast<size_t>(sz));
    if (sz > 0 && !in.read(reinterpret_cast<char*>(buf.data()), sz)) return std::nullopt;
    return buf;
}

bool writeBinaryAtomic(const std::string& path, const uint8_t* data, size_t len) {
    static std::atomic<uint64_t> seq{0};
    stdfs::path target(path);
    if (target.has_parent_path()) {
        ensureDir(target.parent_path().string());
    }
    uint64_t id = seq.fetch_add(1, std::memory_order_relaxed);
    std::string tmpPath = path + "." + std::to_string(static_cast<long>(getpid())) + "." + std::to_string(id) + ".tmp";
    {
        std::ofstream out(tmpPath, std::ios::out | std::ios::binary | std::ios::trunc);
        if (!out) return false;
        if (len > 0) out.write(reinterpret_cast<const char*>(data), static_cast<std::streamsize>(len));
        out.flush();
        if (!out.good()) {
            out.close();
            std::error_code rmEc;
            stdfs::remove(tmpPath, rmEc);
            return false;
        }
    }
    std::error_code ec;
    stdfs::rename(tmpPath, target, ec);
    if (ec) {
        std::error_code rmTargetEc;
        stdfs::remove(target, rmTargetEc);
        ec.clear();
        stdfs::rename(tmpPath, target, ec);
    }
    if (ec) {
        std::error_code rmEc;
        stdfs::remove(tmpPath, rmEc);
        return false;
    }
    return true;
}

bool writeAtomic(const std::string& path, std::string_view content) {
    return writeBinaryAtomic(path, reinterpret_cast<const uint8_t*>(content.data()), content.size());
}

std::vector<std::string> listDirNames(const std::string& path) {
    std::vector<std::string> out;
    std::error_code ec;
    if (!stdfs::is_directory(path, ec)) return out;
    for (const auto& entry : stdfs::directory_iterator(path, ec)) {
        out.push_back(entry.path().filename().string());
    }
    return out;
}

}
