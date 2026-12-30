#pragma once

#include "core/Json.h"
#include "minecraft/Library.h"

#include <optional>
#include <set>
#include <string>
#include <vector>

namespace amc {

struct MetaRequirement {
    std::string uid;
    std::string equalsVersion;
    std::string suggests;
};

struct VersionFile {
    int order = 0;
    std::string uid;
    std::string name;
    std::string version;
    std::string type;
    std::string releaseTime;
    std::string mainClass;
    std::string minecraftArguments;
    std::vector<std::string> jvmArguments;
    std::vector<std::string> addTweakers;
    std::set<std::string> traits;
    std::vector<Library> libraries;
    std::vector<Library> mavenFiles;
    std::optional<Library> mainJar;
    std::optional<AssetIndexInfo> assetIndex;
    std::vector<MetaRequirement> requiresList;
    std::vector<MetaRequirement> conflictsList;
    bool isVolatile = false;
    int compatibleJavaMajor = 17;

    static std::optional<VersionFile> fromJson(const JsonValue& root, std::string* error = nullptr);
    static std::optional<VersionFile> fromFile(const std::string& path, std::string* error = nullptr);
};

}
