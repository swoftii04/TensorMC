#include "minecraft/Library.h"

namespace amc {

namespace {

constexpr const char* kDefaultLibraryBase = "https://libraries.minecraft.net/";

std::string replaceArch64(std::string s) {
    size_t pos = 0;
    while ((pos = s.find("${arch}", pos)) != std::string::npos) {
        s.replace(pos, 7, "64");
        pos += 2;
    }
    return s;
}

DownloadInfo parseDownloadInfo(const JsonValue& obj) {
    DownloadInfo d;
    d.path = obj.at("path").asString();
    d.url = obj.at("url").asString();
    d.sha1 = obj.at("sha1").asString();
    d.size = obj.at("size").asInt(-1);
    return d;
}

}

bool Library::isActive() const {
    if (!evaluateRules(rules)) return false;
    if (isNative()) {
        auto it = nativeClassifiers.find(kCurrentSystem);
        if (it == nativeClassifiers.end()) return false;
        const auto& mapped = it->second;
        bool isArm64 = (mapped.find("arm64") != std::string::npos ||
                        mapped.find("aarch64") != std::string::npos);
        if (!isArm64) return false;
    }
    const auto& clf = name.classifier();
    if (!clf.empty() && clf.find("natives-") == 0) {
        bool isLinuxArm64 = (clf == "natives-linux-arm64" || clf == "natives-linux-aarch64");
        if (!isLinuxArm64) return false;
    }
    return true;
}

std::string Library::storageSuffix() const {
    if (isNative()) {
        auto it = nativeClassifiers.find(kCurrentSystem);
        if (it == nativeClassifiers.end()) return {};
        GradleSpecifier spec = name;
        spec.setClassifier(replaceArch64(it->second));
        return spec.toPath();
    }
    if (artifact && !artifact->path.empty()) return artifact->path;
    return name.toPath();
}

std::optional<LibraryDownloadSpec> Library::resolveDownload() const {
    if (!isActive()) return std::nullopt;

    if (isNative()) {
        auto it = nativeClassifiers.find(kCurrentSystem);
        if (it == nativeClassifiers.end()) return std::nullopt;
        std::string clf = replaceArch64(it->second);
        LibraryDownloadSpec spec;
        spec.isNative = true;
        auto dlIt = classifierDownloads.find(clf);
        if (dlIt != classifierDownloads.end()) {
            spec.relativePath = dlIt->second.path.empty() ? storageSuffix() : dlIt->second.path;
            spec.url = dlIt->second.url;
            spec.sha1 = dlIt->second.sha1;
            spec.size = dlIt->second.size;
            return spec;
        }
        spec.relativePath = storageSuffix();
        std::string base = repositoryUrl.empty() ? kDefaultLibraryBase : repositoryUrl;
        if (!base.empty() && base.back() != '/') base.push_back('/');
        spec.url = base + spec.relativePath;
        return spec;
    }

    LibraryDownloadSpec spec;
    spec.isNative = false;
    if (artifact) {
        spec.relativePath = artifact->path.empty() ? name.toPath() : artifact->path;
        spec.url = artifact->url;
        spec.sha1 = artifact->sha1;
        spec.size = artifact->size;
        return spec;
    }

    spec.relativePath = name.toPath();
    std::string base = repositoryUrl.empty() ? kDefaultLibraryBase : repositoryUrl;
    if (!base.empty() && base.back() != '/') base.push_back('/');
    spec.url = base + spec.relativePath;
    return spec;
}

Library Library::fromJson(const JsonValue& obj) {
    Library lib;
    lib.name = GradleSpecifier(obj.at("name").asString());
    lib.repositoryUrl = obj.at("url").asString();
    lib.rules = parseRules(obj);

    if (obj.contains("natives") && obj.at("natives").isObject()) {
        for (const auto& [k, v] : obj.at("natives").asObject()) {
            if (v.isString()) {
                lib.nativeClassifiers[opSysFromString(k)] = v.asString();
            }
        }
    }

    if (obj.contains("extract") && obj.at("extract").isObject()) {
        const auto& excl = obj.at("extract").at("exclude");
        if (excl.isArray()) {
            for (const auto& e : excl.asArray()) {
                if (e.isString()) lib.extractExcludes.push_back(e.asString());
            }
        }
    }

    if (obj.contains("downloads") && obj.at("downloads").isObject()) {
        const auto& dl = obj.at("downloads");
        if (dl.contains("artifact") && dl.at("artifact").isObject()) {
            lib.artifact = parseDownloadInfo(dl.at("artifact"));
        }
        if (dl.contains("classifiers") && dl.at("classifiers").isObject()) {
            for (const auto& [k, v] : dl.at("classifiers").asObject()) {
                if (v.isObject()) lib.classifierDownloads[k] = parseDownloadInfo(v);
            }
        }
    }
    if (!lib.artifact && !lib.isNative() && (obj.contains("sha1") || obj.contains("size"))) {
        DownloadInfo info;
        info.path = lib.name.toPath();
        std::string base = lib.repositoryUrl.empty() ? kDefaultLibraryBase : lib.repositoryUrl;
        if (!base.empty() && base.back() != '/') base.push_back('/');
        info.url = base + info.path;
        info.sha1 = obj.at("sha1").asString();
        info.size = obj.at("size").asInt(-1);
        lib.artifact = std::move(info);
    }
    return lib;
}

JsonValue Library::toJson() const {
    JsonValue obj = JsonValue::object();
    obj["name"] = name.serialize();
    if (!repositoryUrl.empty()) obj["url"] = repositoryUrl;
    if (!rules.empty()) {
        JsonValue arr = JsonValue::array();
        for (const auto& r : rules) arr.push(r.toJson());
        obj["rules"] = std::move(arr);
    }
    return obj;
}

}
