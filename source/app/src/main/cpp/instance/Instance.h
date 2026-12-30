#pragma once

#include "core/IniFile.h"
#include "core/Json.h"
#include "minecraft/PackProfile.h"

#include <cstdint>
#include <string>

namespace amc {

class Instance {
public:
    Instance() = default;
    Instance(std::string id, std::string rootDir);

    bool load();
    bool save() const;

    const std::string& id() const { return id_; }
    const std::string& rootDir() const { return rootDir_; }
    std::string gameRoot() const;
    std::string nativesDir() const;
    std::string savesDir() const;
    std::string resourcePacksDir() const;
    std::string shaderPacksDir() const;
    std::string configDir() const;

    std::string name() const;
    void setName(std::string v);

    std::string iconKey() const;
    void setIconKey(std::string v);

    std::string notes() const;
    void setNotes(std::string v);

    std::string group() const { return group_; }
    void setGroup(std::string g) { group_ = std::move(g); }

    int64_t lastLaunchTime() const;
    void setLastLaunchTime(int64_t epochMs);

    int64_t totalTimePlayed() const;
    void addTimePlayed(int64_t seconds);

    bool overrideMemory() const;
    void setOverrideMemory(bool v);
    int minMemAllocMb() const;
    void setMinMemAllocMb(int mb);
    int maxMemAllocMb() const;
    void setMaxMemAllocMb(int mb);

    bool overrideJavaArgs() const;
    void setOverrideJavaArgs(bool v);
    std::string jvmArgs() const;
    void setJvmArgs(std::string v);

    std::string renderer() const;
    void setRenderer(std::string v);

    std::string jrePath() const;
    void setJrePath(std::string v);

    std::string minecraftVersion() const;

    IniFile& config() { return cfg_; }
    const IniFile& config() const { return cfg_; }
    PackProfile& packProfile() { return profile_; }
    const PackProfile& packProfile() const { return profile_; }

    JsonValue toSummaryJson() const;

private:
    std::string id_;
    std::string rootDir_;
    std::string group_;
    IniFile cfg_;
    PackProfile profile_;
};

}
