#pragma once

#include "core/Json.h"
#include "minecraft/GradleSpecifier.h"
#include "minecraft/OpSys.h"
#include "minecraft/Rule.h"

#include <cstdint>
#include <map>
#include <optional>
#include <string>
#include <vector>

namespace amc {

struct DownloadInfo {
    std::string path;
    std::string url;
    std::string sha1;
    int64_t size = -1;
};

struct AssetIndexInfo : public DownloadInfo {
    std::string id;
    int64_t totalSize = 0;
};

struct LibraryDownloadSpec {
    std::string relativePath;
    std::string url;
    std::string sha1;
    int64_t size = -1;
    bool isNative = false;
};

struct Library {
    GradleSpecifier name;
    std::string repositoryUrl;
    std::vector<Rule> rules;
    std::vector<std::string> extractExcludes;
    std::map<OpSys, std::string> nativeClassifiers;
    std::optional<DownloadInfo> artifact;
    std::map<std::string, DownloadInfo> classifierDownloads;

    bool isNative() const { return !nativeClassifiers.empty(); }
    bool isActive() const;
    std::string storageSuffix() const;
    std::optional<LibraryDownloadSpec> resolveDownload() const;

    static Library fromJson(const JsonValue& obj);
    JsonValue toJson() const;
};

}
