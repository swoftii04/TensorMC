#include "core/TarXzArchive.h"
#include "core/FileSystem.h"

#include <algorithm>
#include <cstdint>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <functional>
#include <sys/stat.h>
#include <unistd.h>
#include <vector>
#include <xz.h>

namespace amc {

namespace {

constexpr size_t kTarBlock = 512;

bool isSafeRelPath(const std::string& raw, std::string& normalized) {
    normalized.clear();
    size_t start = 0;
    while (start < raw.size() && (raw[start] == '/' || (raw[start] == '.' && start + 1 < raw.size() && raw[start + 1] == '/'))) {
        if (raw[start] == '.') start += 2;
        else ++start;
    }
    std::string sub = raw.substr(start);
    while (!sub.empty() && sub.back() == '/') sub.pop_back();
    if (sub.empty() || sub == ".") return false;
    if (sub.find("..") != std::string::npos) return false;
    normalized = std::move(sub);
    return true;
}

uint64_t parseOctal(const uint8_t* field, size_t len) {
    if (len > 0 && (field[0] & 0x80) != 0) {
        uint64_t val = 0;
        for (size_t i = 1; i < len; ++i) {
            val = (val << 8) | field[i];
        }
        return val;
    }
    uint64_t val = 0;
    size_t i = 0;
    while (i < len && (field[i] == ' ' || field[i] == '\0')) ++i;
    for (; i < len; ++i) {
        if (field[i] < '0' || field[i] > '7') break;
        val = (val << 3) | static_cast<uint64_t>(field[i] - '0');
    }
    return val;
}

std::string readCString(const uint8_t* field, size_t maxLen) {
    size_t len = 0;
    while (len < maxLen && field[len] != '\0') ++len;
    return std::string(reinterpret_cast<const char*>(field), len);
}

bool isZeroBlock(const uint8_t* blk) {
    for (size_t i = 0; i < kTarBlock; ++i) {
        if (blk[i] != 0) return false;
    }
    return true;
}

void parsePaxRecords(const std::string& payload, std::string& paxPath, std::string& paxLinkPath, int64_t& paxSize) {
    size_t pos = 0;
    while (pos < payload.size()) {
        size_t sp = payload.find(' ', pos);
        if (sp == std::string::npos) break;
        size_t recLen = static_cast<size_t>(std::strtoull(payload.substr(pos, sp - pos).c_str(), nullptr, 10));
        if (recLen == 0 || pos + recLen > payload.size()) break;
        std::string rec = payload.substr(sp + 1, pos + recLen - (sp + 1));
        if (!rec.empty() && rec.back() == '\n') rec.pop_back();
        size_t eq = rec.find('=');
        if (eq != std::string::npos) {
            std::string key = rec.substr(0, eq);
            std::string val = rec.substr(eq + 1);
            if (key == "path") paxPath = std::move(val);
            else if (key == "linkpath") paxLinkPath = std::move(val);
            else if (key == "size") paxSize = std::strtoll(val.c_str(), nullptr, 10);
        }
        pos += recLen;
    }
}

class TarStreamExtractor {
public:
    explicit TarStreamExtractor(std::string destDir) : destDir_(std::move(destDir)) {
        fs::ensureDir(destDir_);
    }

    bool feed(const uint8_t* data, size_t len, std::string* error) {
        size_t offset = 0;
        while (offset < len && !finished_) {
            if (mode_ == Mode::Header) {
                size_t need = kTarBlock - headerPos_;
                size_t take = std::min(need, len - offset);
                std::memcpy(headerBuf_ + headerPos_, data + offset, take);
                headerPos_ += take;
                offset += take;
                if (headerPos_ == kTarBlock) {
                    headerPos_ = 0;
                    if (!processHeader(error)) return false;
                }
            } else if (mode_ == Mode::FileData) {
                size_t take = static_cast<size_t>(std::min<uint64_t>(remainingData_, len - offset));
                if (curFile_.is_open()) {
                    curFile_.write(reinterpret_cast<const char*>(data + offset), static_cast<std::streamsize>(take));
                    if (!curFile_.good()) {
                        if (error) *error = "write failed: " + curPath_;
                        return false;
                    }
                } else if (captureMeta_) {
                    metaBuf_.append(reinterpret_cast<const char*>(data + offset), take);
                }
                remainingData_ -= take;
                offset += take;
                if (remainingData_ == 0) {
                    finishEntryData();
                    mode_ = (remainingPad_ > 0) ? Mode::Padding : Mode::Header;
                }
            } else if (mode_ == Mode::Padding) {
                size_t take = static_cast<size_t>(std::min<uint64_t>(remainingPad_, len - offset));
                remainingPad_ -= take;
                offset += take;
                if (remainingPad_ == 0) mode_ = Mode::Header;
            }
        }
        return true;
    }

    bool finalize(std::string* error) {
        if (curFile_.is_open()) curFile_.close();
        if (mode_ == Mode::FileData && remainingData_ > 0) {
            if (error) *error = "truncated tar stream";
            return false;
        }
        return true;
    }

private:
    enum class Mode { Header, FileData, Padding };

    bool processHeader(std::string* error) {
        if (isZeroBlock(headerBuf_)) {
            if (++zeroBlocks_ >= 2) finished_ = true;
            return true;
        }
        zeroBlocks_ = 0;

        char typeFlag = static_cast<char>(headerBuf_[156]);
        uint64_t size = parseOctal(headerBuf_ + 124, 12);
        uint32_t perm = static_cast<uint32_t>(parseOctal(headerBuf_ + 100, 8)) & 07777u;

        std::string name = readCString(headerBuf_, 100);
        std::string prefix = readCString(headerBuf_ + 345, 155);
        if (!prefix.empty()) name = prefix + "/" + name;
        std::string linkName = readCString(headerBuf_ + 157, 100);

        if (typeFlag == 'L' || typeFlag == 'K' || typeFlag == 'x' || typeFlag == 'g') {
            captureMeta_ = true;
            metaType_ = typeFlag;
            metaBuf_.clear();
            remainingData_ = size;
            remainingPad_ = (kTarBlock - (size % kTarBlock)) % kTarBlock;
            mode_ = (size > 0) ? Mode::FileData : Mode::Header;
            return true;
        }

        if (!nextLongName_.empty()) {
            name = std::move(nextLongName_);
            nextLongName_.clear();
        }
        if (!nextLongLink_.empty()) {
            linkName = std::move(nextLongLink_);
            nextLongLink_.clear();
        }
        if (nextPaxSize_ >= 0) {
            size = static_cast<uint64_t>(nextPaxSize_);
            nextPaxSize_ = -1;
        }

        captureMeta_ = false;
        remainingData_ = size;
        remainingPad_ = (kTarBlock - (size % kTarBlock)) % kTarBlock;

        std::string safeRel;
        if (!isSafeRelPath(name, safeRel)) {
            mode_ = (size > 0) ? Mode::FileData : (remainingPad_ > 0 ? Mode::Padding : Mode::Header);
            return true;
        }

        std::string fullPath = fs::joinPath(destDir_, safeRel);
        std::filesystem::path fsPath(fullPath);

        if (typeFlag == '5') {
            fs::ensureDir(fullPath);
            chmod(fullPath.c_str(), perm ? (perm | 0700u) : 0755u);
            mode_ = (size > 0) ? Mode::FileData : (remainingPad_ > 0 ? Mode::Padding : Mode::Header);
            return true;
        }

        if (fsPath.has_parent_path()) fs::ensureDir(fsPath.parent_path().string());

        if (typeFlag == '2') {
            unlink(fullPath.c_str());
            if (symlink(linkName.c_str(), fullPath.c_str()) != 0) {
                std::string safeTarget;
                if (isSafeRelPath(linkName, safeTarget)) {
                    std::string targetAbs = fs::joinPath(destDir_, safeTarget);
                    if (fs::exists(targetAbs)) {
                        if (auto bytes = fs::readBinaryFile(targetAbs)) {
                            fs::writeBinaryAtomic(fullPath, bytes->data(), bytes->size());
                            chmod(fullPath.c_str(), 0755);
                        }
                    }
                }
            }
            mode_ = (size > 0) ? Mode::FileData : (remainingPad_ > 0 ? Mode::Padding : Mode::Header);
            return true;
        }

        if (typeFlag == '1') {
            std::string safeTarget;
            if (isSafeRelPath(linkName, safeTarget)) {
                std::string targetAbs = fs::joinPath(destDir_, safeTarget);
                unlink(fullPath.c_str());
                if (link(targetAbs.c_str(), fullPath.c_str()) != 0 && fs::exists(targetAbs)) {
                    if (auto bytes = fs::readBinaryFile(targetAbs)) {
                        fs::writeBinaryAtomic(fullPath, bytes->data(), bytes->size());
                        chmod(fullPath.c_str(), 0755);
                    }
                }
            }
            mode_ = (size > 0) ? Mode::FileData : (remainingPad_ > 0 ? Mode::Padding : Mode::Header);
            return true;
        }

        if (typeFlag == '0' || typeFlag == '\0') {
            unlink(fullPath.c_str());
            curPath_ = fullPath;
            curPerm_ = perm;
            curFile_.open(fullPath, std::ios::out | std::ios::binary | std::ios::trunc);
            if (!curFile_) {
                if (error) *error = "cannot create file: " + fullPath;
                return false;
            }
            if (size == 0) {
                finishEntryData();
                mode_ = Mode::Header;
            } else {
                mode_ = Mode::FileData;
            }
            return true;
        }

        mode_ = (size > 0) ? Mode::FileData : (remainingPad_ > 0 ? Mode::Padding : Mode::Header);
        return true;
    }

    void finishEntryData() {
        if (curFile_.is_open()) {
            curFile_.flush();
            curFile_.close();
            bool isSharedOrBin = (curPath_.find(".so") != std::string::npos) ||
                                 (curPath_.find("/bin/") != std::string::npos);
            mode_t finalMode = curPerm_ ? static_cast<mode_t>(curPerm_) : 0644;
            if (isSharedOrBin) finalMode |= 0755;
            chmod(curPath_.c_str(), finalMode);
            curPath_.clear();
        } else if (captureMeta_) {
            while (!metaBuf_.empty() && metaBuf_.back() == '\0') metaBuf_.pop_back();
            if (metaType_ == 'L') {
                nextLongName_ = metaBuf_;
            } else if (metaType_ == 'K') {
                nextLongLink_ = metaBuf_;
            } else if (metaType_ == 'x') {
                parsePaxRecords(metaBuf_, nextLongName_, nextLongLink_, nextPaxSize_);
            }
            metaBuf_.clear();
            captureMeta_ = false;
        }
    }

    std::string destDir_;
    Mode mode_ = Mode::Header;
    uint8_t headerBuf_[kTarBlock]{};
    size_t headerPos_ = 0;
    uint64_t remainingData_ = 0;
    uint64_t remainingPad_ = 0;
    int zeroBlocks_ = 0;
    bool finished_ = false;

    std::ofstream curFile_;
    std::string curPath_;
    uint32_t curPerm_ = 0644;

    bool captureMeta_ = false;
    char metaType_ = 0;
    std::string metaBuf_;
    std::string nextLongName_;
    std::string nextLongLink_;
    int64_t nextPaxSize_ = -1;
};

}

bool TarXzArchive::extractTar(const std::string& tarPath, const std::string& destDir, std::string* error) {
    std::ifstream in(tarPath, std::ios::in | std::ios::binary);
    if (!in) {
        if (error) *error = "cannot open tar archive: " + tarPath;
        return false;
    }
    TarStreamExtractor extractor(destDir);
    std::vector<uint8_t> buf(65536);
    while (in.good()) {
        in.read(reinterpret_cast<char*>(buf.data()), static_cast<std::streamsize>(buf.size()));
        auto n = in.gcount();
        if (n > 0 && !extractor.feed(buf.data(), static_cast<size_t>(n), error)) {
            return false;
        }
    }
    return extractor.finalize(error);
}

bool TarXzArchive::extractTarXz(const std::string& xzPath, const std::string& destDir, std::string* error) {
    static const bool crcInitialized = []() {
        xz_crc32_init();
        xz_crc64_init();
        return true;
    }();
    (void)crcInitialized;

    std::ifstream in(xzPath, std::ios::in | std::ios::binary);
    if (!in) {
        if (error) *error = "cannot open tar.xz archive: " + xzPath;
        return false;
    }

    xz_dec* dec = xz_dec_init(XZ_DYNALLOC, 64u * 1024u * 1024u);
    if (!dec) {
        if (error) *error = "xz_dec_init failed";
        return false;
    }

    TarStreamExtractor extractor(destDir);
    std::vector<uint8_t> inBuf(65536);
    std::vector<uint8_t> outBuf(131072);

    xz_buf b{};
    b.in = inBuf.data();
    b.in_pos = 0;
    b.in_size = 0;
    b.out = outBuf.data();
    b.out_pos = 0;
    b.out_size = outBuf.size();

    bool ok = true;
    while (true) {
        if (b.in_pos == b.in_size) {
            in.read(reinterpret_cast<char*>(inBuf.data()), static_cast<std::streamsize>(inBuf.size()));
            b.in_size = static_cast<size_t>(in.gcount());
            b.in_pos = 0;
        }
        xz_ret ret = xz_dec_run(dec, &b);
        if (b.out_pos > 0) {
            if (!extractor.feed(outBuf.data(), b.out_pos, error)) {
                ok = false;
                break;
            }
            b.out_pos = 0;
        }
        if (ret == XZ_OK) continue;
        if (ret == XZ_UNSUPPORTED_CHECK) continue;
        if (ret == XZ_STREAM_END) {
            if (b.in_pos == b.in_size && in.peek() == std::ifstream::traits_type::eof()) {
                break;
            }
            xz_dec_reset(dec);
            continue;
        }
        if (error) *error = "xz decompression failed (code " + std::to_string(static_cast<int>(ret)) + ")";
        ok = false;
        break;
    }

    xz_dec_end(dec);
    if (!ok) return false;
    return extractor.finalize(error);
}

}
