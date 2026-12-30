#pragma once

#include "auth/AccountStore.h"
#include "core/IniFile.h"
#include "core/Json.h"
#include "instance/Instance.h"
#include "minecraft/Library.h"

#include <map>
#include <string>
#include <vector>

namespace amc {

struct LaunchPlan {
    std::string instanceId;
    std::string instanceName;
    std::string gameDir;
    std::string nativesDir;
    std::string assetsDir;
    std::string jreDir;
    std::string renderer;
    std::string mainClass;
    int recommendedJavaMajor = 17;
    std::vector<std::string> jvmArgs;
    std::vector<std::string> classpath;
    std::vector<std::string> gameArgs;
    std::vector<std::string> nativeJars;
    std::vector<LibraryDownloadSpec> requiredDownloads;
    std::optional<AssetIndexInfo> assetIndex;
    std::map<std::string, std::string> environment;
    std::map<std::string, std::string> censorMap;

    JsonValue toJson() const;
};

class LaunchBuilder {
public:
    static LaunchPlan build(
        const Instance& instance,
        const IniFile& globalSettings,
        const std::string& dataRoot,
        const std::string& runtimeRoot,
        const std::string& nativeLibDir,
        const AccountRecord* account,
        const std::string& quickPlayServer = {},
        const std::string& quickPlayWorld = {},
        int surfaceWidth = 0,
        int surfaceHeight = 0);

    static std::string censorLine(std::string line, const std::map<std::string, std::string>& censorMap);
    static bool extractNativeJars(const LaunchPlan& plan);
};

}
