#pragma once

#include "core/IniFile.h"
#include "instance/Instance.h"

#include <map>
#include <optional>
#include <string>
#include <vector>

namespace amc {

class InstanceManager {
public:
    void init(
        std::string dataRoot,
        std::string runtimeRoot,
        std::string nativeLibDir = {},
        int defaultMinMemMb = 512,
        int defaultMaxMemMb = 2048);
    bool reload();

    const std::string& dataRoot() const { return dataRoot_; }
    const std::string& runtimeRoot() const { return runtimeRoot_; }
    const std::string& nativeLibDir() const { return nativeLibDir_; }
    std::string instancesDir() const;
    bool setInstancesDir(const std::string& path);
    std::string librariesDir() const;
    std::string assetsDir() const;
    std::string metaDir() const;
    std::string runtimesDir() const;
    std::string execNativesDir(const std::string& instanceId) const;
    std::string configFilePath() const;

    const std::vector<Instance>& instances() const { return instances_; }
    const Instance* findById(const std::string& id) const;
    Instance* findById(const std::string& id);

    std::optional<Instance> createInstance(
        const std::string& name,
        const std::string& mcVersion,
        const std::string& group,
        const std::string& iconKey);

    bool updateInstance(
        const std::string& id,
        const std::string& name,
        const std::string& group,
        const std::string& notes,
        const std::string& iconKey,
        bool overrideMemory,
        int minMemMb,
        int maxMemMb,
        bool overrideJavaArgs,
        const std::string& jvmArgs,
        const std::string& renderer,
        const std::string& jrePath);

    bool duplicateInstance(const std::string& id, const std::string& newName);
    bool deleteInstance(const std::string& id);
    bool setFabricLoader(const std::string& id, const std::string& loaderVersion);
    bool removeFabricLoader(const std::string& id);

    IniFile loadGlobalSettings() const;
    bool saveGlobalSettings(const IniFile& settings) const;

    JsonValue listInstancesJson() const;

private:
    void loadGroups();
    bool saveGroups() const;
    std::string generateUniqueId(const std::string& baseName) const;

    std::string dataRoot_;
    std::string runtimeRoot_;
    std::string nativeLibDir_;
    std::string customInstancesDir_;
    std::vector<Instance> instances_;
    std::map<std::string, std::string> instanceToGroup_;
};

}
