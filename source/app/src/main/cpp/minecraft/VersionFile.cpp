#include "minecraft/VersionFile.h"

namespace amc {

namespace {

void parseRequiresArray(const JsonValue& root, const char* key, std::vector<MetaRequirement>& out) {
    if (!root.contains(key) || !root.at(key).isArray()) return;
    for (const auto& item : root.at(key).asArray()) {
        if (!item.isObject()) continue;
        MetaRequirement req;
        req.uid = item.at("uid").asString();
        req.equalsVersion = item.at("equals").asString();
        req.suggests = item.at("suggests").asString();
        if (!req.uid.empty()) out.push_back(std::move(req));
    }
}

void parseArgumentList(const JsonValue& arr, std::vector<std::string>& out) {
    if (!arr.isArray()) return;
    for (const auto& entry : arr.asArray()) {
        if (entry.isString()) {
            out.push_back(entry.asString());
        } else if (entry.isObject()) {
            auto rules = parseRules(entry);
            if (!evaluateRules(rules)) continue;
            const auto& val = entry.at("value");
            if (val.isString()) {
                out.push_back(val.asString());
            } else if (val.isArray()) {
                for (const auto& s : val.asArray()) {
                    if (s.isString()) out.push_back(s.asString());
                }
            }
        }
    }
}

}

std::optional<VersionFile> VersionFile::fromJson(const JsonValue& root, std::string* error) {
    if (!root.isObject()) {
        if (error) *error = "version file root is not an object";
        return std::nullopt;
    }

    VersionFile vf;
    vf.order = static_cast<int>(root.at("order").asInt(0));
    vf.name = root.at("name").asString();
    vf.uid = root.contains("uid") ? root.at("uid").asString()
           : root.contains("fileId") ? root.at("fileId").asString()
           : root.at("id").asString();
    vf.version = root.contains("version") ? root.at("version").asString() : root.at("id").asString();
    vf.type = root.at("type").asString();
    vf.releaseTime = root.at("releaseTime").asString();
    vf.mainClass = root.at("mainClass").asString();
    vf.isVolatile = root.at("volatile").asBool(false);

    if (root.contains("compatibleJavaMajors") && root.at("compatibleJavaMajors").isArray()) {
        const auto& majors = root.at("compatibleJavaMajors").asArray();
        if (!majors.empty()) {
            vf.compatibleJavaMajor = static_cast<int>(majors.front().asInt(17));
        }
    } else if (root.contains("javaVersion") && root.at("javaVersion").isObject()) {
        vf.compatibleJavaMajor = static_cast<int>(root.at("javaVersion").at("majorVersion").asInt(17));
    } else {
        vf.compatibleJavaMajor = 8;
    }

    if (root.contains("minecraftArguments") && root.at("minecraftArguments").isString()) {
        vf.minecraftArguments = root.at("minecraftArguments").asString();
    } else if (root.contains("arguments") && root.at("arguments").isObject()) {
        const auto& args = root.at("arguments");
        std::vector<std::string> gameArgs;
        parseArgumentList(args.at("game"), gameArgs);
        for (size_t i = 0; i < gameArgs.size(); ++i) {
            if (i > 0) vf.minecraftArguments.push_back(' ');
            vf.minecraftArguments += gameArgs[i];
        }
        parseArgumentList(args.at("jvm"), vf.jvmArguments);
    }

    if (root.contains("+tweakers") && root.at("+tweakers").isArray()) {
        for (const auto& t : root.at("+tweakers").asArray()) {
            if (t.isString()) vf.addTweakers.push_back(t.asString());
        }
    }

    if (root.contains("+traits") && root.at("+traits").isArray()) {
        for (const auto& t : root.at("+traits").asArray()) {
            if (t.isString()) vf.traits.insert(t.asString());
        }
    }

    auto readLibs = [&](const char* key, std::vector<Library>& dst) {
        if (!root.contains(key) || !root.at(key).isArray()) return;
        for (const auto& l : root.at(key).asArray()) {
            if (l.isObject()) dst.push_back(Library::fromJson(l));
        }
    };
    readLibs("libraries", vf.libraries);
    readLibs("+libraries", vf.libraries);
    readLibs("mavenFiles", vf.mavenFiles);

    if (root.contains("mainJar") && root.at("mainJar").isObject()) {
        vf.mainJar = Library::fromJson(root.at("mainJar"));
    } else if (root.contains("downloads") && root.at("downloads").isObject()) {
        const auto& dl = root.at("downloads");
        if (dl.contains("client") && dl.at("client").isObject()) {
            const auto& client = dl.at("client");
            Library mainLib;
            mainLib.name = GradleSpecifier("com.mojang:minecraft:" + vf.version + ":client");
            DownloadInfo info;
            info.url = client.at("url").asString();
            info.sha1 = client.at("sha1").asString();
            info.size = client.at("size").asInt(-1);
            info.path = mainLib.name.toPath();
            mainLib.artifact = info;
            vf.mainJar = std::move(mainLib);
        }
    }

    if (root.contains("assetIndex") && root.at("assetIndex").isObject()) {
        const auto& ai = root.at("assetIndex");
        AssetIndexInfo info;
        info.id = ai.at("id").asString();
        info.url = ai.at("url").asString();
        info.sha1 = ai.at("sha1").asString();
        info.size = ai.at("size").asInt(-1);
        info.totalSize = ai.at("totalSize").asInt(0);
        vf.assetIndex = std::move(info);
    } else if (root.contains("assets") && root.at("assets").isString()) {
        AssetIndexInfo info;
        info.id = root.at("assets").asString();
        vf.assetIndex = std::move(info);
    }

    parseRequiresArray(root, "requires", vf.requiresList);
    parseRequiresArray(root, "conflicts", vf.conflictsList);
    return vf;
}

std::optional<VersionFile> VersionFile::fromFile(const std::string& path, std::string* error) {
    auto doc = JsonValue::parseFile(path, error);
    if (!doc) return std::nullopt;
    return fromJson(*doc, error);
}

}
