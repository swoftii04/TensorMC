#include "instance/Instance.h"
#include "core/FileSystem.h"

namespace amc {

Instance::Instance(std::string id, std::string rootDir)
    : id_(std::move(id)), rootDir_(std::move(rootDir)) {}

bool Instance::load() {
    std::string cfgPath = fs::joinPath(rootDir_, "instance.cfg");
    if (!fs::exists(cfgPath)) return false;
    if (!cfg_.loadFile(cfgPath)) return false;
    profile_.load(rootDir_);
    return true;
}

bool Instance::save() const {
    if (!fs::ensureDir(rootDir_)) return false;
    if (!cfg_.saveFile(fs::joinPath(rootDir_, "instance.cfg"))) return false;
    if (!profile_.save(rootDir_)) return false;
    return true;
}

std::string Instance::gameRoot() const {
    std::string plain = fs::joinPath(rootDir_, "minecraft");
    std::string dotted = fs::joinPath(rootDir_, ".minecraft");
    if (fs::exists(plain) && !fs::exists(dotted)) return plain;
    return dotted;
}

std::string Instance::nativesDir() const { return fs::joinPath(rootDir_, "natives"); }
std::string Instance::savesDir() const { return fs::joinPath(gameRoot(), "saves"); }
std::string Instance::resourcePacksDir() const { return fs::joinPath(gameRoot(), "resourcepacks"); }
std::string Instance::shaderPacksDir() const { return fs::joinPath(gameRoot(), "shaderpacks"); }
std::string Instance::configDir() const { return fs::joinPath(gameRoot(), "config"); }

std::string Instance::name() const { return cfg_.getString("name", id_); }
void Instance::setName(std::string v) { cfg_.setString("name", std::move(v)); }

std::string Instance::iconKey() const { return cfg_.getString("iconKey", "default"); }
void Instance::setIconKey(std::string v) { cfg_.setString("iconKey", std::move(v)); }

std::string Instance::notes() const { return cfg_.getString("notes", ""); }
void Instance::setNotes(std::string v) { cfg_.setString("notes", std::move(v)); }

int64_t Instance::lastLaunchTime() const { return cfg_.getInt("lastLaunchTime", 0); }
void Instance::setLastLaunchTime(int64_t epochMs) { cfg_.setInt("lastLaunchTime", epochMs); }

int64_t Instance::totalTimePlayed() const { return cfg_.getInt("totalTimePlayed", 0); }
void Instance::addTimePlayed(int64_t seconds) {
    if (seconds > 0) cfg_.setInt("totalTimePlayed", totalTimePlayed() + seconds);
}

bool Instance::overrideMemory() const { return cfg_.getBool("OverrideMemory", false); }
void Instance::setOverrideMemory(bool v) { cfg_.setBool("OverrideMemory", v); }

int Instance::minMemAllocMb() const { return static_cast<int>(cfg_.getInt("MinMemAlloc", 512)); }
void Instance::setMinMemAllocMb(int mb) { cfg_.setInt("MinMemAlloc", mb); }

int Instance::maxMemAllocMb() const { return static_cast<int>(cfg_.getInt("MaxMemAlloc", 2048)); }
void Instance::setMaxMemAllocMb(int mb) { cfg_.setInt("MaxMemAlloc", mb); }

bool Instance::overrideJavaArgs() const { return cfg_.getBool("OverrideJavaArgs", false); }
void Instance::setOverrideJavaArgs(bool v) { cfg_.setBool("OverrideJavaArgs", v); }

std::string Instance::jvmArgs() const { return cfg_.getString("JvmArgs", ""); }
void Instance::setJvmArgs(std::string v) { cfg_.setString("JvmArgs", std::move(v)); }

std::string Instance::renderer() const { return cfg_.getString("Renderer", ""); }
void Instance::setRenderer(std::string v) { cfg_.setString("Renderer", std::move(v)); }

std::string Instance::jrePath() const { return cfg_.getString("JrePath", ""); }
void Instance::setJrePath(std::string v) { cfg_.setString("JrePath", std::move(v)); }

std::string Instance::minecraftVersion() const {
    std::string v = profile_.getComponentVersion("net.minecraft");
    if (!v.empty()) return v;
    v = cfg_.getString("MinecraftVersion", "");
    if (!v.empty()) return v;
    return cfg_.getString("IntendedVersion", "");
}

JsonValue Instance::toSummaryJson() const {
    JsonValue obj = JsonValue::object();
    obj["id"] = id_;
    obj["name"] = name();
    obj["group"] = group_;
    obj["iconKey"] = iconKey();
    obj["notes"] = notes();
    obj["rootDir"] = rootDir_;
    obj["gameRoot"] = gameRoot();
    obj["minecraftVersion"] = minecraftVersion();
    obj["lastLaunchTime"] = lastLaunchTime();
    obj["totalTimePlayed"] = totalTimePlayed();
    obj["overrideMemory"] = overrideMemory();
    obj["minMemAlloc"] = minMemAllocMb();
    obj["maxMemAlloc"] = maxMemAllocMb();
    obj["overrideJavaArgs"] = overrideJavaArgs();
    obj["jvmArgs"] = jvmArgs();
    obj["renderer"] = renderer();
    obj["jrePath"] = jrePath();
    JsonValue comps = JsonValue::array();
    for (const auto& c : profile_.components()) comps.push(c.toJson());
    obj["components"] = std::move(comps);
    return obj;
}

}
