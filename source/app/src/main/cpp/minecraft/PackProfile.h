#pragma once

#include "core/Json.h"
#include "minecraft/VersionFile.h"

#include <string>
#include <vector>

namespace amc {

struct PackComponent {
    std::string uid;
    std::string version;
    std::string cachedName;
    std::string cachedVersion;
    bool important = false;
    bool dependencyOnly = false;
    bool disabled = false;
    bool cachedVolatile = false;
    std::vector<MetaRequirement> cachedRequires;
    std::vector<MetaRequirement> cachedConflicts;

    JsonValue toJson() const;
    static PackComponent fromJson(const JsonValue& obj);
};

struct ResolvedProfile {
    std::string minecraftVersion;
    std::string minecraftVersionType;
    std::string mainClass;
    std::string minecraftArguments;
    std::vector<std::string> jvmArguments;
    std::vector<std::string> tweakers;
    std::set<std::string> traits;
    std::vector<Library> libraries;
    std::vector<Library> nativeLibraries;
    std::optional<Library> mainJar;
    std::optional<AssetIndexInfo> assetIndex;
    int recommendedJavaMajor = 17;
};

class PackProfile {
public:
    static constexpr int kFormatVersion = 1;

    bool load(const std::string& instanceDir);
    bool save(const std::string& instanceDir) const;

    std::vector<PackComponent>& components() { return components_; }
    const std::vector<PackComponent>& components() const { return components_; }

    void setComponent(PackComponent comp);
    bool removeComponent(const std::string& uid);
    std::string getComponentVersion(const std::string& uid) const;

    ResolvedProfile resolve(const std::string& instanceDir, const std::string& metaDir) const;

private:
    std::vector<PackComponent> components_;
};

}
