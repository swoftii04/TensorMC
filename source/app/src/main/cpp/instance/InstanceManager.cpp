#include "instance/InstanceManager.h"
#include "core/FileSystem.h"
#include "core/Json.h"

#include <algorithm>
#include <cctype>
#include <set>

namespace amc {

namespace {

constexpr int kGroupFormatVersion = 1;

std::string toLowerAscii(std::string s) {
    std::transform(s.begin(), s.end(), s.begin(), [](unsigned char c) {
        return static_cast<char>(std::tolower(c));
    });
    return s;
}

}

void InstanceManager::init(
    std::string dataRoot,
    std::string runtimeRoot,
    std::string nativeLibDir,
    int defaultMinMemMb,
    int defaultMaxMemMb) {
    dataRoot_ = std::move(dataRoot);
    runtimeRoot_ = runtimeRoot.empty() ? fs::joinPath(dataRoot_, "runtimes") : std::move(runtimeRoot);
    nativeLibDir_ = std::move(nativeLibDir);
    customInstancesDir_.clear();
    fs::ensureDir(dataRoot_);
    fs::ensureDir(librariesDir());
    fs::ensureDir(assetsDir());
    fs::ensureDir(metaDir());
    fs::ensureDir(runtimesDir());
    if (!fs::exists(configFilePath())) {
        int minMem = std::clamp(defaultMinMemMb, 256, 4096);
        int maxMem = std::clamp(defaultMaxMemMb, std::max(512, minMem), 8192);
        IniFile def;
        def.setInt("MinMemAlloc", minMem);
        def.setInt("MaxMemAlloc", maxMem);
        def.setString("JvmArgs", "-XX:+UseG1GC -XX:+UnlockExperimentalVMOptions");
        def.setString("Renderer", "auto");
        def.setInt("ResolutionScale", 100);
        def.setString("DefaultJrePath", fs::joinPath(runtimesDir(), "jre-arm64"));
        def.setString("InstancesDir", "");
        def.setBool("CloseAfterLaunch", false);
        def.saveFile(configFilePath());
    } else {
        IniFile cfg = loadGlobalSettings();
        bool changed = false;
        std::string curJre = cfg.getString("DefaultJrePath", "");
        if (curJre.empty() || curJre.find("/storage/emulated/") == 0 || curJre.find("/sdcard/") == 0) {
            cfg.setString("DefaultJrePath", fs::joinPath(runtimesDir(), "jre-arm64"));
            changed = true;
        }
        std::string curRen = cfg.getString("Renderer", "");
        if (curRen.empty() || curRen == "angle_vulkan" || curRen == "zink_vulkan") {
            cfg.setString("Renderer", "auto");
            changed = true;
        }
        customInstancesDir_ = cfg.getString("InstancesDir", "");
        if (changed) saveGlobalSettings(cfg);
    }
    fs::ensureDir(instancesDir());
    reload();
}

std::string InstanceManager::instancesDir() const {
    if (!customInstancesDir_.empty()) return customInstancesDir_;
    return fs::joinPath(dataRoot_, "instances");
}

bool InstanceManager::setInstancesDir(const std::string& path) {
    std::string trimmed = path;
    while (!trimmed.empty() && std::isspace(static_cast<unsigned char>(trimmed.front()))) trimmed.erase(trimmed.begin());
    while (!trimmed.empty() && std::isspace(static_cast<unsigned char>(trimmed.back()))) trimmed.pop_back();
    if (!trimmed.empty()) {
        if (!fs::ensureDir(trimmed)) return false;
    }
    IniFile cfg = loadGlobalSettings();
    cfg.setString("InstancesDir", trimmed);
    if (!saveGlobalSettings(cfg)) return false;
    customInstancesDir_ = trimmed;
    fs::ensureDir(instancesDir());
    reload();
    return true;
}
std::string InstanceManager::librariesDir() const { return fs::joinPath(dataRoot_, "libraries"); }
std::string InstanceManager::assetsDir() const { return fs::joinPath(dataRoot_, "assets"); }
std::string InstanceManager::metaDir() const { return fs::joinPath(dataRoot_, "meta"); }
std::string InstanceManager::runtimesDir() const { return runtimeRoot_; }
std::string InstanceManager::execNativesDir(const std::string& instanceId) const {
    return fs::joinPath(fs::joinPath(runtimeRoot_, "natives"), instanceId);
}
std::string InstanceManager::configFilePath() const { return fs::joinPath(dataRoot_, "androidmc.cfg"); }

bool InstanceManager::reload() {
    IniFile cfg = loadGlobalSettings();
    customInstancesDir_ = cfg.getString("InstancesDir", "");
    instances_.clear();
    loadGroups();
    for (const auto& dirName : fs::listDirNames(instancesDir())) {
        std::string fullPath = fs::joinPath(instancesDir(), dirName);
        if (!fs::isDirectory(fullPath)) continue;
        Instance inst(dirName, fullPath);
        if (inst.load()) {
            auto it = instanceToGroup_.find(dirName);
            if (it != instanceToGroup_.end()) inst.setGroup(it->second);
            instances_.push_back(std::move(inst));
        }
    }
    std::sort(instances_.begin(), instances_.end(), [](const Instance& a, const Instance& b) {
        if (a.group() != b.group()) return a.group() < b.group();
        return a.name() < b.name();
    });
    return true;
}

const Instance* InstanceManager::findById(const std::string& id) const {
    for (const auto& inst : instances_) {
        if (inst.id() == id) return &inst;
    }
    return nullptr;
}

Instance* InstanceManager::findById(const std::string& id) {
    for (auto& inst : instances_) {
        if (inst.id() == id) return &inst;
    }
    return nullptr;
}

std::string InstanceManager::generateUniqueId(const std::string& baseName) const {
    fs::ensureDir(instancesDir());
    std::set<std::string> existingLower;
    for (const auto& entry : fs::listDirNames(instancesDir())) {
        existingLower.insert(toLowerAscii(entry));
    }
    std::string base = fs::sanitizeName(baseName);
    std::string candidate = base;
    int suffix = 1;
    while (existingLower.count(toLowerAscii(candidate)) > 0 ||
           fs::exists(fs::joinPath(instancesDir(), candidate))) {
        candidate = base + "_" + std::to_string(suffix++);
    }
    return candidate;
}

std::optional<Instance> InstanceManager::createInstance(
    const std::string& name,
    const std::string& mcVersion,
    const std::string& group,
    const std::string& iconKey) {
    fs::ensureDir(instancesDir());
    std::string id = generateUniqueId(name.empty() ? mcVersion : name);
    std::string rootDir = fs::joinPath(instancesDir(), id);
    if (!fs::ensureDir(rootDir)) return std::nullopt;

    Instance inst(id, rootDir);
    inst.config().setString("InstanceType", "Vanilla");
    inst.config().setString("MinecraftVersion", mcVersion);
    inst.setName(name.empty() ? mcVersion : name);
    inst.setIconKey(iconKey.empty() ? "default" : iconKey);
    inst.setGroup(group);

    PackComponent mc;
    mc.uid = "net.minecraft";
    mc.version = mcVersion;
    mc.cachedName = "Minecraft";
    mc.cachedVersion = mcVersion;
    mc.important = true;
    inst.packProfile().setComponent(std::move(mc));

    fs::ensureDir(inst.gameRoot());
    fs::ensureDir(inst.nativesDir());

    if (!inst.save()) {
        fs::removeRecursive(rootDir);
        return std::nullopt;
    }
    if (!group.empty()) {
        instanceToGroup_[id] = group;
        saveGroups();
    }
    reload();
    return inst;
}

bool InstanceManager::updateInstance(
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
    const std::string& jrePath) {
    Instance* inst = findById(id);
    if (!inst) return false;

    inst->setName(name);
    inst->setGroup(group);
    inst->setNotes(notes);
    inst->setIconKey(iconKey);
    inst->setOverrideMemory(overrideMemory);
    inst->setMinMemAllocMb(minMemMb);
    inst->setMaxMemAllocMb(maxMemMb);
    inst->setOverrideJavaArgs(overrideJavaArgs);
    inst->setJvmArgs(jvmArgs);
    inst->setRenderer(renderer);
    inst->setJrePath(jrePath);

    if (group.empty()) instanceToGroup_.erase(id);
    else instanceToGroup_[id] = group;

    bool ok = inst->save() && saveGroups();
    reload();
    return ok;
}

bool InstanceManager::duplicateInstance(const std::string& id, const std::string& newName) {
    const Instance* src = findById(id);
    if (!src) return false;
    std::string dstName = newName.empty() ? (src->name() + " Copy") : newName;
    std::string newId = generateUniqueId(dstName);
    std::string dstDir = fs::joinPath(instancesDir(), newId);
    if (!fs::copyRecursive(src->rootDir(), dstDir)) return false;
    Instance copy(newId, dstDir);
    if (!copy.load()) return false;
    copy.setName(dstName);
    copy.save();
    if (!src->group().empty()) {
        instanceToGroup_[newId] = src->group();
        saveGroups();
    }
    reload();
    return true;
}

bool InstanceManager::deleteInstance(const std::string& id) {
    const Instance* inst = findById(id);
    if (!inst) return false;
    bool ok = fs::removeRecursive(inst->rootDir());
    fs::removeRecursive(execNativesDir(id));
    instanceToGroup_.erase(id);
    saveGroups();
    reload();
    return ok;
}

bool InstanceManager::setFabricLoader(const std::string& id, const std::string& loaderVersion) {
    if (loaderVersion.empty()) return false;
    Instance* inst = findById(id);
    if (!inst) return false;
    PackComponent fabric;
    fabric.uid = "net.fabricmc.fabric-loader";
    fabric.version = loaderVersion;
    fabric.cachedName = "Fabric Loader";
    fabric.cachedVersion = loaderVersion;
    fabric.important = false;
    fabric.disabled = false;
    inst->packProfile().setComponent(std::move(fabric));
    inst->config().setString("InstanceType", "Fabric");
    bool ok = inst->save();
    reload();
    return ok;
}

bool InstanceManager::removeFabricLoader(const std::string& id) {
    Instance* inst = findById(id);
    if (!inst) return false;
    inst->packProfile().removeComponent("net.fabricmc.fabric-loader");
    std::string patchPath = fs::joinPath(fs::joinPath(inst->rootDir(), "patches"), "net.fabricmc.fabric-loader.json");
    if (fs::exists(patchPath)) fs::removeRecursive(patchPath);
    inst->config().setString("InstanceType", "Vanilla");
    bool ok = inst->save();
    reload();
    return ok;
}

IniFile InstanceManager::loadGlobalSettings() const {
    IniFile ini;
    ini.loadFile(configFilePath());
    return ini;
}

bool InstanceManager::saveGlobalSettings(const IniFile& settings) const {
    return settings.saveFile(configFilePath());
}

JsonValue InstanceManager::listInstancesJson() const {
    JsonValue arr = JsonValue::array();
    for (const auto& inst : instances_) arr.push(inst.toSummaryJson());
    return arr;
}

void InstanceManager::loadGroups() {
    instanceToGroup_.clear();
    std::string path = fs::joinPath(instancesDir(), "instgroups.json");
    auto doc = JsonValue::parseFile(path);
    if (!doc || !doc->isObject()) return;
    const auto& groups = doc->at("groups");
    if (!groups.isObject()) return;
    for (const auto& [groupName, groupVal] : groups.asObject()) {
        const auto& instArr = groupVal.at("instances");
        if (!instArr.isArray()) continue;
        for (const auto& idVal : instArr.asArray()) {
            if (idVal.isString()) instanceToGroup_[idVal.asString()] = groupName;
        }
    }
}

bool InstanceManager::saveGroups() const {
    std::map<std::string, std::vector<std::string>> grouped;
    for (const auto& [id, groupName] : instanceToGroup_) {
        if (!groupName.empty()) grouped[groupName].push_back(id);
    }
    JsonValue root = JsonValue::object();
    root["formatVersion"] = kGroupFormatVersion;
    JsonValue groupsObj = JsonValue::object();
    for (const auto& [groupName, ids] : grouped) {
        JsonValue g = JsonValue::object();
        g["hidden"] = false;
        JsonValue arr = JsonValue::array();
        for (const auto& id : ids) arr.push(id);
        g["instances"] = std::move(arr);
        groupsObj[groupName] = std::move(g);
    }
    root["groups"] = std::move(groupsObj);
    return JsonValue::writeFile(fs::joinPath(instancesDir(), "instgroups.json"), root, true);
}

}
