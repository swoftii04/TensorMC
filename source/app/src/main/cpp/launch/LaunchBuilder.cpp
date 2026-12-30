#include "launch/LaunchBuilder.h"
#include "core/FileSystem.h"
#include "core/Version.h"
#include "core/ZipArchive.h"
#include "launch/EmbeddedJreRuntime.h"

#include <cctype>
#include <filesystem>
#include <set>
#include <sys/stat.h>
#include <unistd.h>

namespace amc {

namespace {

std::vector<std::string> splitShellArgs(const std::string& input) {
    std::vector<std::string> args;
    std::string cur;
    bool inSingle = false;
    bool inDouble = false;
    for (size_t i = 0; i < input.size(); ++i) {
        char c = input[i];
        if (c == '\'' && !inDouble) {
            inSingle = !inSingle;
        } else if (c == '"' && !inSingle) {
            inDouble = !inDouble;
        } else if (std::isspace(static_cast<unsigned char>(c)) && !inSingle && !inDouble) {
            if (!cur.empty()) {
                args.push_back(std::move(cur));
                cur.clear();
            }
        } else {
            cur.push_back(c);
        }
    }
    if (!cur.empty()) args.push_back(std::move(cur));
    return args;
}

std::string replaceTokens(const std::string& input, const std::map<std::string, std::string>& tokens) {
    std::string out;
    size_t pos = 0;
    while (pos < input.size()) {
        size_t start = input.find("${", pos);
        if (start == std::string::npos) {
            out.append(input, pos, std::string::npos);
            break;
        }
        out.append(input, pos, start - pos);
        size_t end = input.find('}', start + 2);
        if (end == std::string::npos) {
            out.append(input, start, std::string::npos);
            break;
        }
        std::string key = input.substr(start + 2, end - start - 2);
        auto it = tokens.find(key);
        if (it != tokens.end()) out += it->second;
        pos = end + 1;
    }
    return out;
}

int parseJavaMajorVersion(const std::string& ver) {
    if (ver.empty()) return 0;
    size_t i = 0;
    while (i < ver.size() && !std::isdigit(static_cast<unsigned char>(ver[i]))) ++i;
    if (i >= ver.size()) return 0;
    int first = 0;
    while (i < ver.size() && std::isdigit(static_cast<unsigned char>(ver[i]))) {
        first = first * 10 + (ver[i] - '0');
        ++i;
    }
    if (first == 1 && i < ver.size() && ver[i] == '.') {
        ++i;
        int second = 0;
        while (i < ver.size() && std::isdigit(static_cast<unsigned char>(ver[i]))) {
            second = second * 10 + (ver[i] - '0');
            ++i;
        }
        return second > 0 ? second : 8;
    }
    return first;
}

int requiredJreSlot(int recommendedMajor) {
    if (recommendedMajor <= 8) return 8;
    if (recommendedMajor <= 17) return 17;
    if (recommendedMajor <= 21) return 21;
    return 25;
}

std::string resolveJreDirectory(
    const Instance& instance,
    const IniFile& globalSettings,
    const std::string& rtRoot,
    int recommendedJavaMajor) {
    if (!instance.jrePath().empty()) {
        return instance.jrePath();
    }

    int targetSlot = requiredJreSlot(recommendedJavaMajor);
    std::string slotPath = fs::joinPath(rtRoot, "jre-" + std::to_string(targetSlot));
    if (EmbeddedJreRunner::inspectJre(slotPath).valid) {
        return slotPath;
    }

    std::string fallbackDefault = fs::joinPath(rtRoot, "jre-arm64");
    std::string globalJre = globalSettings.getString("DefaultJrePath", fallbackDefault);
    auto globalInfo = EmbeddedJreRunner::inspectJre(globalJre);
    if (globalInfo.valid) {
        int installedMajor = parseJavaMajorVersion(globalInfo.javaVersion);
        if (targetSlot == 8 && installedMajor == 8) return globalJre;
        if (targetSlot >= 17 && installedMajor == targetSlot) return globalJre;
    }

    if (targetSlot >= 17) {
        for (int candidate : {17, 21, 25}) {
            if (candidate < targetSlot) continue;
            std::string p = fs::joinPath(rtRoot, "jre-" + std::to_string(candidate));
            if (EmbeddedJreRunner::inspectJre(p).valid) return p;
        }
        if (globalInfo.valid) {
            int installedMajor = parseJavaMajorVersion(globalInfo.javaVersion);
            if (installedMajor >= targetSlot) return globalJre;
        }
    }

    return slotPath;
}

std::string resolveEffectiveRenderer(const std::string& requested, int recommendedJavaMajor) {
    if (requested == "gl4es") return "gl4es";
    if (requested == "mobileglues") return "mobileglues";
    return (recommendedJavaMajor <= 8) ? "gl4es" : "mobileglues";
}

}

JsonValue LaunchPlan::toJson() const {
    JsonValue obj = JsonValue::object();
    obj["instanceId"] = instanceId;
    obj["instanceName"] = instanceName;
    obj["gameDir"] = gameDir;
    obj["nativesDir"] = nativesDir;
    obj["assetsDir"] = assetsDir;
    obj["jreDir"] = jreDir;
    obj["renderer"] = renderer;
    obj["mainClass"] = mainClass;
    obj["recommendedJavaMajor"] = recommendedJavaMajor;

    auto toArr = [](const std::vector<std::string>& vec) {
        JsonValue a = JsonValue::array();
        for (const auto& s : vec) a.push(s);
        return a;
    };
    obj["jvmArgs"] = toArr(jvmArgs);
    obj["classpath"] = toArr(classpath);
    obj["gameArgs"] = toArr(gameArgs);
    obj["nativeJars"] = toArr(nativeJars);

    JsonValue dls = JsonValue::array();
    for (const auto& d : requiredDownloads) {
        JsonValue item = JsonValue::object();
        item["relativePath"] = d.relativePath;
        item["url"] = d.url;
        item["sha1"] = d.sha1;
        item["size"] = d.size;
        item["isNative"] = d.isNative;
        dls.push(std::move(item));
    }
    obj["requiredDownloads"] = std::move(dls);

    if (assetIndex) {
        JsonValue ai = JsonValue::object();
        ai["id"] = assetIndex->id;
        ai["url"] = assetIndex->url;
        ai["sha1"] = assetIndex->sha1;
        ai["size"] = assetIndex->size;
        ai["totalSize"] = assetIndex->totalSize;
        obj["assetIndex"] = std::move(ai);
    }

    JsonValue envObj = JsonValue::object();
    for (const auto& [k, v] : environment) envObj[k] = v;
    obj["environment"] = std::move(envObj);
    return obj;
}

LaunchPlan LaunchBuilder::build(
    const Instance& instance,
    const IniFile& globalSettings,
    const std::string& dataRoot,
    const std::string& runtimeRoot,
    const std::string& nativeLibDir,
    const AccountRecord* account,
    const std::string& quickPlayServer,
    const std::string& quickPlayWorld,
    int surfaceWidth,
    int surfaceHeight) {
    LaunchPlan plan;
    plan.instanceId = instance.id();
    plan.instanceName = instance.name();
    plan.gameDir = instance.gameRoot();
    plan.nativesDir = runtimeRoot.empty()
        ? instance.nativesDir()
        : fs::joinPath(fs::joinPath(runtimeRoot, "natives"), instance.id());
    plan.assetsDir = fs::joinPath(dataRoot, "assets");
    std::string libsDir = fs::joinPath(dataRoot, "libraries");
    std::string metaDir = fs::joinPath(dataRoot, "meta");

    ResolvedProfile resolved = instance.packProfile().resolve(instance.rootDir(), metaDir);
    plan.mainClass = resolved.mainClass.empty() ? "net.minecraft.client.main.Main" : resolved.mainClass;

    bool isLwjgl2 = false;
    bool isLwjgl34 = false;
    bool usesSdl3 = false;
    for (const auto& lib : resolved.libraries) {
        if (lib.name.groupId() == "org.lwjgl.lwjgl") {
            isLwjgl2 = true;
        } else if (lib.name.groupId() == "org.lwjgl") {
            if (Version(lib.name.version()) >= Version("3.4.0")) isLwjgl34 = true;
            if (lib.name.artifactId() == "lwjgl-sdl") usesSdl3 = true;
        }
    }

    int effectiveJavaMajor = isLwjgl2 ? 8 : resolved.recommendedJavaMajor;
    plan.recommendedJavaMajor = effectiveJavaMajor;
    plan.assetIndex = resolved.assetIndex;

    std::string rtRoot = runtimeRoot.empty() ? fs::joinPath(dataRoot, "runtimes") : runtimeRoot;
    plan.jreDir = resolveJreDirectory(instance, globalSettings, rtRoot, effectiveJavaMajor);

    std::string requestedRenderer = instance.renderer().empty()
        ? globalSettings.getString("Renderer", "auto")
        : instance.renderer();
    plan.renderer = resolveEffectiveRenderer(requestedRenderer, effectiveJavaMajor);

    bool needsCacioAwt = isLwjgl2 &&
        (plan.mainClass == "net.minecraft.launchwrapper.Launch" ||
         (resolved.assetIndex && resolved.assetIndex->id == "pre-1.6"));

    const Version targetLwjgl("3.3.3");
    std::set<std::string> seenClasspath;
    std::set<std::string> seenDownloads;

    if (isLwjgl2) {
        std::string lwjgl2Dir = fs::joinPath(rtRoot, "lwjgl2");
        for (const char* jarName : {"lwjgl.jar", "lwjgl-glfw.jar", "lwjgl-opengl.jar", "lwjgl-openal.jar", "lwjgl-lwjglx.jar"}) {
            std::string jarPath = fs::joinPath(lwjgl2Dir, jarName);
            if (seenClasspath.insert(jarPath).second) {
                plan.classpath.push_back(jarPath);
            }
        }
    }

    for (const auto& origLib : resolved.libraries) {
        if (isLwjgl2 && origLib.name.groupId() == "org.lwjgl.lwjgl") {
            continue;
        }
        Library lib = origLib;
        if (!isLwjgl34 &&
            lib.name.groupId() == "org.lwjgl" &&
            lib.name.classifier().empty() &&
            Version(lib.name.version()) < targetLwjgl) {
            lib.name = GradleSpecifier("org.lwjgl:" + lib.name.artifactId() + ":3.3.3");
            lib.artifact.reset();
            lib.repositoryUrl.clear();
        }
        std::string suffix = lib.storageSuffix();
        if (suffix.empty()) continue;
        std::string fullPath = fs::joinPath(libsDir, suffix);
        if (seenClasspath.insert(fullPath).second) {
            plan.classpath.push_back(fullPath);
        }
        if (auto dl = lib.resolveDownload()) {
            if (seenDownloads.insert(dl->relativePath).second) {
                plan.requiredDownloads.push_back(std::move(*dl));
            }
        }
    }

    if (resolved.mainJar) {
        std::string suffix = resolved.mainJar->storageSuffix();
        if (!suffix.empty()) {
            std::string jarPath = fs::joinPath(libsDir, suffix);
            plan.classpath.push_back(jarPath);
            if (auto dl = resolved.mainJar->resolveDownload()) {
                plan.requiredDownloads.push_back(std::move(*dl));
            }
        }
    }

    for (const auto& nlib : resolved.nativeLibraries) {
        std::string suffix = nlib.storageSuffix();
        if (suffix.empty()) continue;
        plan.nativeJars.push_back(fs::joinPath(libsDir, suffix));
        if (auto dl = nlib.resolveDownload()) {
            plan.requiredDownloads.push_back(std::move(*dl));
        }
    }

    int minMem = instance.overrideMemory()
        ? instance.minMemAllocMb()
        : static_cast<int>(globalSettings.getInt("MinMemAlloc", 512));
    int maxMem = instance.overrideMemory()
        ? instance.maxMemAllocMb()
        : static_cast<int>(globalSettings.getInt("MaxMemAlloc", 2048));
    if (minMem < 256) minMem = 256;
    if (maxMem < 512) maxMem = 512;
    if (minMem > maxMem) minMem = maxMem;

    std::string libSearchPath = nativeLibDir.empty()
        ? plan.nativesDir
        : (nativeLibDir + ":" + plan.nativesDir);
    if (isLwjgl34) {
        std::string lwjgl34Dir = fs::joinPath(rtRoot, "lwjgl34");
        if (fs::isDirectory(lwjgl34Dir)) {
            libSearchPath = lwjgl34Dir + ":" + libSearchPath;
            plan.environment["ANDROIDMC_LWJGL34_DIR"] = lwjgl34Dir;
        }
    }
    std::string tmpDir = fs::joinPath(plan.gameDir, "tmp");
    plan.jvmArgs.push_back("-Xms" + std::to_string(minMem) + "m");
    plan.jvmArgs.push_back("-Xmx" + std::to_string(maxMem) + "m");
    plan.jvmArgs.push_back("-Djava.home=" + plan.jreDir);
    plan.jvmArgs.push_back("-Djava.io.tmpdir=" + tmpDir);
    plan.jvmArgs.push_back("-Djna.tmpdir=" + tmpDir);
    plan.jvmArgs.push_back("-Dio.netty.native.workdir=" + tmpDir);
    plan.jvmArgs.push_back("-Djava.library.path=" + libSearchPath);
    plan.jvmArgs.push_back("-Dorg.lwjgl.librarypath=" + libSearchPath);
    plan.jvmArgs.push_back("-Dorg.lwjgl.system.SharedLibraryExtractPath=" + plan.nativesDir);
    if (!nativeLibDir.empty()) {
        if (effectiveJavaMajor >= 17) {
            plan.jvmArgs.push_back("-Djna.boot.library.path=" + nativeLibDir);
            plan.jvmArgs.push_back("-Djna.nosys=false");
        } else {
            plan.jvmArgs.push_back("-Djna.nosys=true");
        }
        plan.environment["ANDROIDMC_NATIVE_LIB_DIR"] = nativeLibDir;
    }
    plan.jvmArgs.push_back("-Dorg.lwjgl.system.allocator=system");
    plan.jvmArgs.push_back("-Duser.home=" + plan.gameDir);
    plan.jvmArgs.push_back("-Duser.language=en");
    std::string cacioDir = fs::joinPath(rtRoot, "cacio");
    if (needsCacioAwt) {
        int awtW = surfaceWidth > 0 ? surfaceWidth : 1280;
        int awtH = surfaceHeight > 0 ? surfaceHeight : 720;
        plan.jvmArgs.push_back("-Djava.awt.headless=false");
        plan.jvmArgs.push_back("-Dcacio.managed.screensize=" + std::to_string(awtW) + "x" + std::to_string(awtH));
        plan.jvmArgs.push_back("-Dcacio.font.fontmanager=sun.awt.X11FontManager");
        plan.jvmArgs.push_back("-Dcacio.font.fontscaler=sun.font.FreetypeFontScaler");
        plan.jvmArgs.push_back("-Dswing.defaultlaf=javax.swing.plaf.metal.MetalLookAndFeel");
        plan.jvmArgs.push_back("-Dawt.toolkit=net.java.openjdk.cacio.ctc.CTCToolkit");
        plan.jvmArgs.push_back("-Djava.awt.graphicsenv=net.java.openjdk.cacio.ctc.CTCGraphicsEnvironment");
        plan.jvmArgs.push_back(
            "-Xbootclasspath/p:" +
            fs::joinPath(cacioDir, "cacio-shared.jar") + ":" +
            fs::joinPath(cacioDir, "cacio-androidnw.jar") + ":" +
            fs::joinPath(cacioDir, "ResConfHack.jar"));
        if (!nativeLibDir.empty()) {
            plan.environment["POJAV_NATIVEDIR"] = nativeLibDir;
        }
        plan.environment["AWTSTUB_WIDTH"] = std::to_string(awtW);
        plan.environment["AWTSTUB_HEIGHT"] = std::to_string(awtH);
    } else {
        plan.jvmArgs.push_back("-Djava.awt.headless=true");
        if (effectiveJavaMajor <= 8) {
            std::string resConf = fs::joinPath(cacioDir, "ResConfHack.jar");
            if (fs::exists(resConf)) {
                plan.jvmArgs.push_back("-Xbootclasspath/p:" + resConf);
            }
        }
    }
    if (isLwjgl2) {
        plan.environment["ANDROIDMC_LWJGL2"] = "1";
    }
    if (usesSdl3) {
        plan.environment["ANDROIDMC_USE_SDL3"] = "1";
    }
    if (isLwjgl34) {
        plan.jvmArgs.push_back("-Xss4m");
        plan.jvmArgs.push_back("-Dorg.lwjgl.opengl.contextAPI=EGL");
        plan.jvmArgs.push_back(std::string("-Dorg.lwjgl.egl.libname=") +
            (plan.renderer == "gl4es" ? "libgl4es_114.so" : "libmobileglues.so"));
        std::string vkLib = nativeLibDir.empty()
            ? std::string("libvulkan.so")
            : fs::joinPath(nativeLibDir, "libvulkan_shim.so");
        plan.jvmArgs.push_back("-Dorg.lwjgl.vulkan.libname=" + vkLib);
        plan.jvmArgs.push_back("-Dorg.lwjgl.shaderc.spirv_tools.libname=spirv_tools_shim");
        plan.environment["ANDROIDMC_VK_CACHE_DIR"] = fs::joinPath(fs::joinPath(dataRoot, "cache"), "vulkan");
    }
    plan.jvmArgs.push_back("-Dorg.lwjgl.util.NoChecks=true");
    plan.jvmArgs.push_back("-Dorg.lwjgl.util.Debug=false");
    plan.jvmArgs.push_back("-Dminecraft.launcher.brand=AndroidMC");
    plan.jvmArgs.push_back("-Dminecraft.launcher.version=1.0.0");

    bool hasUnlockDiagnostic = false;
    for (size_t i = 0; i < resolved.jvmArguments.size(); ++i) {
        const auto& arg = resolved.jvmArguments[i];
        if (arg.rfind("-DFabricMcEmu=", 0) == 0) {
            plan.jvmArgs.push_back(arg);
        } else if (arg == "-XX:+UnlockDiagnosticVMOptions") {
            if (!hasUnlockDiagnostic) {
                plan.jvmArgs.push_back(arg);
                hasUnlockDiagnostic = true;
            }
        } else if (arg == "-XX:-UseBASE64Intrinsics") {
            if (!hasUnlockDiagnostic) {
                plan.jvmArgs.push_back("-XX:+UnlockDiagnosticVMOptions");
                hasUnlockDiagnostic = true;
            }
            plan.jvmArgs.push_back(arg);
        } else if (effectiveJavaMajor >= 21) {
            if (arg == "--sun-misc-unsafe-memory-access=allow" ||
                arg == "--enable-native-access=ALL-UNNAMED" ||
                arg.rfind("-XX:StackShadowPages=", 0) == 0) {
                plan.jvmArgs.push_back(arg);
            } else if ((arg == "--add-exports" || arg == "--add-opens") &&
                       i + 1 < resolved.jvmArguments.size()) {
                plan.jvmArgs.push_back(arg + "=" + resolved.jvmArguments[i + 1]);
                ++i;
            } else if (arg.rfind("--add-exports=", 0) == 0 ||
                       arg.rfind("--add-opens=", 0) == 0) {
                plan.jvmArgs.push_back(arg);
            }
        }
    }

    if (plan.renderer == "gl4es") {
        plan.jvmArgs.push_back("-Dorg.lwjgl.opengl.libname=libgl4es_114.so");
        plan.environment["ANDROIDMC_GL_LIB"] = "libgl4es_114.so";
    } else {
        plan.jvmArgs.push_back("-Dorg.lwjgl.opengl.libname=libmobileglues.so");
        plan.environment["ANDROIDMC_GL_LIB"] = "libmobileglues.so";
    }

    std::string customJvm = instance.overrideJavaArgs()
        ? instance.jvmArgs()
        : globalSettings.getString("JvmArgs", "");
    auto customTokens = splitShellArgs(customJvm);
    auto hasPrefix = [&](const char* prefix) {
        for (const auto& tok : customTokens) {
            if (tok.rfind(prefix, 0) == 0) return true;
        }
        return false;
    };
    bool hasCustomGc = false;
    for (const auto& tok : customTokens) {
        if (tok.rfind("-XX:+Use", 0) == 0 && tok.size() > 2 && tok.compare(tok.size() - 2, 2, "GC") == 0) {
            hasCustomGc = true;
            break;
        }
    }
    plan.jvmArgs.push_back("-XX:+UnlockExperimentalVMOptions");
    if (!hasCustomGc) {
        plan.jvmArgs.push_back("-XX:+UseG1GC");
        if (!hasPrefix("-XX:+UseStringDeduplication")) plan.jvmArgs.push_back("-XX:+UseStringDeduplication");
        long cpuCount = sysconf(_SC_NPROCESSORS_ONLN);
        if (cpuCount >= 6) {
            if (!hasPrefix("-XX:ParallelGCThreads=")) plan.jvmArgs.push_back("-XX:ParallelGCThreads=4");
            if (!hasPrefix("-XX:ConcGCThreads=")) plan.jvmArgs.push_back("-XX:ConcGCThreads=2");
        }
    }
    if (!hasPrefix("-XX:+DisableExplicitGC")) plan.jvmArgs.push_back("-XX:+DisableExplicitGC");
    if (!hasPrefix("-XX:+PerfDisableSharedMem")) plan.jvmArgs.push_back("-XX:+PerfDisableSharedMem");
    if (!hasPrefix("-XX:+ParallelRefProcEnabled")) plan.jvmArgs.push_back("-XX:+ParallelRefProcEnabled");
    if (!hasPrefix("-XX:MaxGCPauseMillis=")) plan.jvmArgs.push_back("-XX:MaxGCPauseMillis=20");
    if (!hasPrefix("-XX:G1NewSizePercent=")) plan.jvmArgs.push_back("-XX:G1NewSizePercent=20");
    if (!hasPrefix("-XX:G1MaxNewSizePercent=")) plan.jvmArgs.push_back("-XX:G1MaxNewSizePercent=40");
    if (!hasPrefix("-XX:G1ReservePercent=")) plan.jvmArgs.push_back("-XX:G1ReservePercent=15");
    if (!hasPrefix("-XX:G1HeapRegionSize=")) {
        plan.jvmArgs.push_back(
            maxMem >= 8192 ? "-XX:G1HeapRegionSize=16M"
                           : (maxMem >= 2048 ? "-XX:G1HeapRegionSize=8M" : "-XX:G1HeapRegionSize=4M"));
    }
    if (!hasPrefix("-XX:G1HeapWastePercent=")) plan.jvmArgs.push_back("-XX:G1HeapWastePercent=5");
    if (!hasPrefix("-XX:G1MixedGCCountTarget=")) plan.jvmArgs.push_back("-XX:G1MixedGCCountTarget=4");
    if (!hasPrefix("-XX:InitiatingHeapOccupancyPercent=")) plan.jvmArgs.push_back("-XX:InitiatingHeapOccupancyPercent=25");
    if (!hasPrefix("-XX:G1RSetUpdatingPauseTimePercent=")) plan.jvmArgs.push_back("-XX:G1RSetUpdatingPauseTimePercent=5");
    if (!hasPrefix("-XX:SoftRefLRUPolicyMSPerMB=")) plan.jvmArgs.push_back("-XX:SoftRefLRUPolicyMSPerMB=50");
    if (!hasPrefix("-XX:SurvivorRatio=")) plan.jvmArgs.push_back("-XX:SurvivorRatio=32");
    if (!hasPrefix("-XX:MaxTenuringThreshold=")) plan.jvmArgs.push_back("-XX:MaxTenuringThreshold=1");
    for (auto& a : customTokens) {
        if (a.rfind("-Xms", 0) == 0 || a.rfind("-Xmx", 0) == 0 || a == "-XX:+UnlockExperimentalVMOptions") continue;
        plan.jvmArgs.push_back(std::move(a));
    }

    std::map<std::string, std::string> tokens;
    tokens["profile_name"] = instance.name();
    tokens["version_name"] = resolved.minecraftVersion;
    tokens["version_type"] = resolved.minecraftVersionType;
    tokens["game_directory"] = plan.gameDir;
    tokens["assets_root"] = plan.assetsDir;
    std::string assetIndexId = resolved.assetIndex ? resolved.assetIndex->id : resolved.minecraftVersion;
    tokens["game_assets"] = fs::joinPath(fs::joinPath(plan.assetsDir, "virtual"), assetIndexId);
    tokens["assets_index_name"] = assetIndexId;
    tokens["user_properties"] = "{}";
    tokens["auth_xuid"] = "0";
    tokens["clientid"] = "TensorMC";

    if (account) {
        tokens["auth_player_name"] = account->profile.name.empty() ? "Player" : account->profile.name;
        tokens["auth_uuid"] = account->profile.id.empty() ? "00000000000000000000000000000000" : account->profile.id;
        tokens["auth_access_token"] = account->yggdrasilToken.token.empty() ? "0" : account->yggdrasilToken.token;
        tokens["auth_session"] = tokens["auth_access_token"];
        tokens["user_type"] = (account->type == "MSA") ? "msa" : "legacy";
        auto xuidIt = account->xboxApiToken.extra.find("xuid");
        if (xuidIt != account->xboxApiToken.extra.end() && !xuidIt->second.empty()) {
            tokens["auth_xuid"] = xuidIt->second;
        }
        AccountStore helper;
        plan.censorMap = helper.buildCensorMap(account);
    } else {
        tokens["auth_player_name"] = "Player";
        tokens["auth_uuid"] = "00000000000000000000000000000000";
        tokens["auth_access_token"] = "0";
        tokens["auth_session"] = "0";
        tokens["user_type"] = "legacy";
    }

    std::string argPattern = resolved.minecraftArguments.empty()
        ? "--username ${auth_player_name} --version ${version_name} --gameDir ${game_directory} --assetsDir ${assets_root} --assetIndex ${assets_index_name} --uuid ${auth_uuid} --accessToken ${auth_access_token} --userType ${user_type} --versionType ${version_type}"
        : resolved.minecraftArguments;

    for (const auto& tw : resolved.tweakers) {
        argPattern += " --tweakClass " + tw;
    }
    if (!quickPlayServer.empty()) {
        argPattern += " --quickPlayMultiplayer " + quickPlayServer;
    }
    if (!quickPlayWorld.empty()) {
        argPattern += " --quickPlaySingleplayer \"" + quickPlayWorld + "\"";
    }
    if ((plan.mainClass == "net.minecraft.client.main.Main" ||
         plan.mainClass == "net.fabricmc.loader.impl.launch.knot.KnotClient") &&
        surfaceWidth > 0 && surfaceHeight > 0 &&
        argPattern.find("--width") == std::string::npos) {
        argPattern += " --width " + std::to_string(surfaceWidth) + " --height " + std::to_string(surfaceHeight);
    }
    if (usesSdl3 && isLwjgl34 &&
        plan.renderer != "gl4es" &&
        argPattern.find("--graphicsBackend") == std::string::npos) {
        argPattern += " --graphicsBackend VULKAN";
    }

    for (auto& part : splitShellArgs(argPattern)) {
        plan.gameArgs.push_back(replaceTokens(part, tokens));
    }

    plan.environment["INST_NAME"] = instance.name();
    plan.environment["INST_ID"] = instance.id();
    plan.environment["INST_DIR"] = instance.rootDir();
    plan.environment["INST_MC_DIR"] = plan.gameDir;
    plan.environment["ANDROIDMC_RENDERER"] = plan.renderer;
    plan.environment["ANDROIDMC_ABI"] = "arm64-v8a";
    plan.environment["HOME"] = plan.gameDir;
    plan.environment["TMPDIR"] = tmpDir;
    std::string framePacing = globalSettings.getString("FramePacing", "");
    if (framePacing.empty()) {
        framePacing = (globalSettings.getString("UncappedFps", "0") == "1") ? "uncapped" : "display";
    }
    if (framePacing == "uncapped") {
        plan.environment["ANDROIDMC_UNCAPPED_FPS"] = "1";
    } else if (framePacing == "60") {
        plan.environment["ANDROIDMC_FPS_CAP"] = "60";
        plan.environment["ANDROIDMC_TARGET_HZ"] = "60";
    }
    if (plan.renderer == "gl4es") {
        plan.environment["LIBGL_ES"] = "2";
        plan.environment["LIBGL_GL"] = "21";
        plan.environment["LIBGL_MIPMAP"] = "3";
        plan.environment["LIBGL_NOERROR"] = "1";
        plan.environment["LIBGL_SILENTSTUB"] = "1";
        plan.environment["LIBGL_NOBANNER"] = "1";
        plan.environment["LIBGL_BATCH"] = "0";
        plan.environment["LIBGL_NPOT"] = "2";
        plan.environment["LIBGL_NOPSA"] = "1";
        plan.environment["LIBGL_VERTEXFOG"] = "1";
        plan.environment["LIBGL_NOHIGHP"] = "1";
        plan.environment["LIBGL_RECYCLEFBO"] = "1";
    } else {
        plan.environment["ANGLE_DEFAULT_PLATFORM"] = "vulkan";
        plan.environment["ANDROIDMC_VERSION_CODE"] = "100";
        plan.environment["MG_DIR_PATH"] = fs::joinPath(fs::joinPath(dataRoot, "cache"), "mg");
    }

    return plan;
}

std::string LaunchBuilder::censorLine(std::string line, const std::map<std::string, std::string>& censorMap) {
    for (const auto& [secret, replacement] : censorMap) {
        if (secret.size() < 4) continue;
        size_t pos = 0;
        while ((pos = line.find(secret, pos)) != std::string::npos) {
            line.replace(pos, secret.size(), replacement);
            pos += replacement.size();
        }
    }
    return line;
}

bool LaunchBuilder::extractNativeJars(const LaunchPlan& plan) {
    if (!fs::ensureDir(plan.nativesDir)) return false;
    std::string stamp;
    for (const auto& jarPath : plan.nativeJars) {
        struct stat st{};
        if (stat(jarPath.c_str(), &st) == 0) {
            stamp += jarPath;
            stamp.push_back('|');
            stamp += std::to_string(static_cast<long long>(st.st_size));
            stamp.push_back('|');
            stamp += std::to_string(static_cast<long long>(st.st_mtime));
            stamp.push_back('\n');
        }
    }
    std::string stampPath = fs::joinPath(plan.nativesDir, ".natives_stamp");
    if (!stamp.empty()) {
        auto existing = fs::readTextFile(stampPath);
        if (existing && *existing == stamp) return true;
    }
    static const std::vector<std::string> kExcludes = {"META-INF/"};
    for (const auto& jarPath : plan.nativeJars) {
        if (!fs::exists(jarPath)) continue;
        ZipArchive zip;
        if (!zip.open(jarPath)) continue;
        zip.extractAll(plan.nativesDir, kExcludes);
    }
    std::error_code ec;
    for (const auto& entry : std::filesystem::recursive_directory_iterator(plan.nativesDir, ec)) {
        if (entry.is_regular_file(ec)) {
            chmod(entry.path().c_str(), 0755);
        }
    }
    if (!stamp.empty()) {
        fs::writeAtomic(stampPath, stamp);
    }
    return true;
}

}
