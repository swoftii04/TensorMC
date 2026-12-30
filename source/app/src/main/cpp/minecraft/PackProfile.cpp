#include "minecraft/PackProfile.h"
#include "core/FileSystem.h"

#include <algorithm>
#include <unordered_map>

namespace amc {

namespace {

JsonValue serializeRequires(const std::vector<MetaRequirement>& reqs) {
    JsonValue arr = JsonValue::array();
    for (const auto& r : reqs) {
        JsonValue obj = JsonValue::object();
        obj["uid"] = r.uid;
        if (!r.equalsVersion.empty()) obj["equals"] = r.equalsVersion;
        if (!r.suggests.empty()) obj["suggests"] = r.suggests;
        arr.push(std::move(obj));
    }
    return arr;
}

std::vector<MetaRequirement> deserializeRequires(const JsonValue& arr) {
    std::vector<MetaRequirement> out;
    if (!arr.isArray()) return out;
    for (const auto& item : arr.asArray()) {
        if (!item.isObject()) continue;
        MetaRequirement r;
        r.uid = item.at("uid").asString();
        r.equalsVersion = item.at("equals").asString();
        r.suggests = item.at("suggests").asString();
        if (!r.uid.empty()) out.push_back(std::move(r));
    }
    return out;
}

}

JsonValue PackComponent::toJson() const {
    JsonValue obj = JsonValue::object();
    obj["uid"] = uid;
    if (!version.empty()) obj["version"] = version;
    if (dependencyOnly) obj["dependencyOnly"] = true;
    if (important) obj["important"] = true;
    if (disabled) obj["disabled"] = true;
    if (!cachedVersion.empty()) obj["cachedVersion"] = cachedVersion;
    if (!cachedName.empty()) obj["cachedName"] = cachedName;
    if (!cachedRequires.empty()) obj["cachedRequires"] = serializeRequires(cachedRequires);
    if (!cachedConflicts.empty()) obj["cachedConflicts"] = serializeRequires(cachedConflicts);
    if (cachedVolatile) obj["cachedVolatile"] = true;
    return obj;
}

PackComponent PackComponent::fromJson(const JsonValue& obj) {
    PackComponent c;
    c.uid = obj.at("uid").asString();
    c.version = obj.at("version").asString();
    c.dependencyOnly = obj.at("dependencyOnly").asBool(false);
    c.important = obj.at("important").asBool(false);
    c.disabled = obj.at("disabled").asBool(false);
    c.cachedVersion = obj.at("cachedVersion").asString();
    c.cachedName = obj.at("cachedName").asString();
    c.cachedVolatile = obj.at("cachedVolatile").asBool(obj.at("volatile").asBool(false));
    c.cachedRequires = deserializeRequires(obj.at("cachedRequires"));
    c.cachedConflicts = deserializeRequires(obj.at("cachedConflicts"));
    return c;
}

bool PackProfile::load(const std::string& instanceDir) {
    components_.clear();
    std::string path = fs::joinPath(instanceDir, "androidmc-pack.json");
    std::string migratedFrom;
    if (!fs::exists(path)) {
        for (const auto& entry : fs::listDirNames(instanceDir)) {
            if (entry.size() > 10 && entry.compare(entry.size() - 10, 10, "-pack.json") == 0) {
                migratedFrom = fs::joinPath(instanceDir, entry);
                path = migratedFrom;
                break;
            }
        }
    }
    auto doc = JsonValue::parseFile(path);
    if (!doc || !doc->isObject()) return false;
    if (doc->at("formatVersion").asInt(-1) != kFormatVersion) return false;
    const auto& arr = doc->at("components");
    if (!arr.isArray()) return false;
    for (const auto& item : arr.asArray()) {
        if (!item.isObject()) continue;
        PackComponent comp = PackComponent::fromJson(item);
        if (comp.uid == "net.minecraft" || comp.uid == "net.fabricmc.fabric-loader") {
            components_.push_back(std::move(comp));
        }
    }
    if (!migratedFrom.empty() && !components_.empty()) {
        if (save(instanceDir)) {
            fs::removeRecursive(migratedFrom);
        }
    }
    return true;
}

bool PackProfile::save(const std::string& instanceDir) const {
    JsonValue root = JsonValue::object();
    root["formatVersion"] = kFormatVersion;
    JsonValue arr = JsonValue::array();
    for (const auto& c : components_) arr.push(c.toJson());
    root["components"] = std::move(arr);
    return JsonValue::writeFile(fs::joinPath(instanceDir, "androidmc-pack.json"), root, true);
}

void PackProfile::setComponent(PackComponent comp) {
    for (auto& c : components_) {
        if (c.uid == comp.uid) {
            c = std::move(comp);
            return;
        }
    }
    components_.push_back(std::move(comp));
}

bool PackProfile::removeComponent(const std::string& uid) {
    auto it = std::remove_if(components_.begin(), components_.end(), [&](const PackComponent& c) {
        return c.uid == uid;
    });
    if (it == components_.end()) return false;
    components_.erase(it, components_.end());
    return true;
}

std::string PackProfile::getComponentVersion(const std::string& uid) const {
    for (const auto& c : components_) {
        if (c.uid == uid) return c.version.empty() ? c.cachedVersion : c.version;
    }
    return {};
}

ResolvedProfile PackProfile::resolve(const std::string& instanceDir, const std::string& metaDir) const {
    ResolvedProfile out;
    std::unordered_map<std::string, size_t> libIndex;

    auto addOrReplaceLib = [&](const Library& lib, std::vector<Library>& target) {
        if (!lib.isActive()) return;
        std::string key = lib.name.artifactPrefix() + ":" + lib.name.classifier();
        auto it = libIndex.find(key);
        if (it != libIndex.end() && it->second < target.size()) {
            target[it->second] = lib;
        } else {
            libIndex[key] = target.size();
            target.push_back(lib);
        }
    };

    std::vector<const PackComponent*> ordered;
    ordered.reserve(components_.size());
    for (const auto& comp : components_) {
        if (!comp.disabled && comp.uid == "net.minecraft") ordered.push_back(&comp);
    }
    for (const auto& comp : components_) {
        if (!comp.disabled && comp.uid == "net.fabricmc.fabric-loader") ordered.push_back(&comp);
    }

    for (const PackComponent* compPtr : ordered) {
        const auto& comp = *compPtr;
        bool isBaseMinecraft = (comp.uid == "net.minecraft");
        std::string ver = comp.version.empty() ? comp.cachedVersion : comp.version;
        if (isBaseMinecraft && !ver.empty()) {
            out.minecraftVersion = ver;
        }

        std::string patchPath = fs::joinPath(fs::joinPath(instanceDir, "patches"), comp.uid + ".json");
        std::string metaPath = fs::joinPath(fs::joinPath(metaDir, comp.uid), ver + ".json");
        std::optional<VersionFile> vf;
        if (fs::exists(patchPath)) {
            vf = VersionFile::fromFile(patchPath);
        } else if (!ver.empty() && fs::exists(metaPath)) {
            vf = VersionFile::fromFile(metaPath);
        }
        if (!vf) continue;

        if (!vf->mainClass.empty()) out.mainClass = vf->mainClass;
        if (!vf->minecraftArguments.empty()) out.minecraftArguments = vf->minecraftArguments;
        if (!vf->type.empty()) out.minecraftVersionType = vf->type;
        if (isBaseMinecraft || out.recommendedJavaMajor == 0) {
            out.recommendedJavaMajor = vf->compatibleJavaMajor;
        }
        if (vf->mainJar) out.mainJar = vf->mainJar;
        if (vf->assetIndex) out.assetIndex = vf->assetIndex;

        for (const auto& arg : vf->jvmArguments) out.jvmArguments.push_back(arg);
        for (const auto& tw : vf->addTweakers) out.tweakers.push_back(tw);
        for (const auto& tr : vf->traits) out.traits.insert(tr);

        for (const auto& lib : vf->libraries) {
            if (!lib.isActive()) continue;
            if (lib.isNative()) {
                out.nativeLibraries.push_back(lib);
            } else {
                addOrReplaceLib(lib, out.libraries);
            }
        }
    }

    if (out.minecraftVersionType.empty()) out.minecraftVersionType = "release";
    return out;
}

}
