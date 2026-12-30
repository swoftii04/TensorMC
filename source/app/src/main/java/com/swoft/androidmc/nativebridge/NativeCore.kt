package com.swoft.androidmc.nativebridge

import android.view.Surface
import org.json.JSONArray
import org.json.JSONObject

fun interface LaunchLogCallback {
    fun onLogLine(level: String, message: String)
}

interface ClipboardBridge {
    fun getClipboardText(): String
    fun setClipboardText(text: String)
}

data class PackComponentModel(
    val uid: String,
    val version: String,
    val cachedName: String,
    val important: Boolean,
    val disabled: Boolean
)

data class InstanceModel(
    val id: String,
    val name: String,
    val group: String,
    val iconKey: String,
    val notes: String,
    val rootDir: String,
    val gameRoot: String,
    val minecraftVersion: String,
    val lastLaunchTime: Long,
    val totalTimePlayed: Long,
    val overrideMemory: Boolean,
    val minMemAlloc: Int,
    val maxMemAlloc: Int,
    val overrideJavaArgs: Boolean,
    val jvmArgs: String,
    val renderer: String,
    val jrePath: String,
    val components: List<PackComponentModel>
) {
    val fabricLoaderVersion: String
        get() = components.firstOrNull { it.uid == "net.fabricmc.fabric-loader" && !it.disabled }?.version.orEmpty()
    val isFabric: Boolean
        get() = fabricLoaderVersion.isNotBlank()
}

data class AccountModel(
    val type: String,
    val active: Boolean,
    val profileId: String,
    val profileName: String,
    val skinUrl: String,
    val skinVariant: String,
    val ownsMinecraft: Boolean,
    val canPlayMinecraft: Boolean,
    val yggExp: Long,
    val hasRefreshToken: Boolean
)

data class DownloadSpecModel(
    val relativePath: String,
    val url: String,
    val sha1: String,
    val size: Long,
    val isNative: Boolean
)

data class AssetIndexModel(
    val id: String,
    val url: String,
    val sha1: String,
    val size: Long,
    val totalSize: Long
)

data class LaunchPlanModel(
    val instanceId: String,
    val instanceName: String,
    val gameDir: String,
    val nativesDir: String,
    val assetsDir: String,
    val jreDir: String,
    val renderer: String,
    val mainClass: String,
    val recommendedJavaMajor: Int,
    val jvmArgs: List<String>,
    val classpath: List<String>,
    val gameArgs: List<String>,
    val requiredDownloads: List<DownloadSpecModel>,
    val assetIndex: AssetIndexModel?
)

data class JreInspectionModel(
    val valid: Boolean,
    val libJvmPath: String,
    val libJliPath: String,
    val javaVersion: String,
    val launchMode: String,
    val arch: String,
    val error: String
)

object NativeCore {
    init {
        System.loadLibrary("androidmc_core")
    }

    private external fun nativeInit(
        dataRoot: String,
        runtimeRoot: String,
        nativeLibDir: String,
        defaultMinMem: Int,
        defaultMaxMem: Int
    )
    private external fun nativeSetInstancesDir(instancesDir: String): Boolean
    private external fun nativeGetInstancesDir(): String
    private external fun nativeListInstances(): String
    private external fun nativeCreateInstance(
        name: String,
        mcVersion: String,
        group: String,
        iconKey: String
    ): String

    private external fun nativeUpdateInstance(
        id: String,
        name: String,
        group: String,
        notes: String,
        iconKey: String,
        overrideMem: Boolean,
        minMem: Int,
        maxMem: Int,
        overrideArgs: Boolean,
        jvmArgs: String,
        renderer: String,
        jrePath: String
    ): Boolean

    private external fun nativeDuplicateInstance(id: String, newName: String): Boolean
    private external fun nativeDeleteInstance(id: String): Boolean
    private external fun nativeSetFabricLoader(id: String, loaderVersion: String): Boolean
    private external fun nativeRemoveFabricLoader(id: String): Boolean
    private external fun nativeGetGlobalSettings(): String
    private external fun nativeSaveGlobalSettings(json: String): Boolean
    private external fun nativeListAccounts(): String
    private external fun nativeUpsertAccountV3(accountJson: String): Boolean
    private external fun nativeSetActiveAccount(profileId: String): Boolean
    private external fun nativeRemoveAccount(profileId: String): Boolean
    private external fun nativeGetAccountRefreshToken(profileId: String): String
    private external fun nativeBuildLaunchPlan(
        instanceId: String,
        quickPlayServer: String,
        quickPlayWorld: String
    ): String

    private external fun nativeInspectJre(jreDir: String): String
    private external fun nativeSetLogCallback(callback: LaunchLogCallback?)
    private external fun nativeSetClipboardBridge(bridge: ClipboardBridge?)
    private external fun nativeStartInstance(
        instanceId: String,
        surface: Surface?,
        quickPlayServer: String,
        quickPlayWorld: String,
        surfaceWidth: Int,
        surfaceHeight: Int
    ): Boolean

    private external fun nativeUpdateSurface(surface: Surface?)
    private external fun nativeSetWindowFocus(focused: Boolean)
    private external fun nativeResizeSurface(width: Int, height: Int)
    private external fun nativeSetDisplayRefreshRate(hz: Int)
    private external fun nativeStopInstance()
    private external fun nativeSendCursorNorm(nx: Double, ny: Double)
    private external fun nativeSendCursorDelta(dx: Double, dy: Double)
    private external fun nativeSendCursorPos(x: Double, y: Double)
    private external fun nativeSendMouseButton(button: Int, action: Int, mods: Int)
    private external fun nativeSendScroll(xoff: Double, yoff: Double)
    private external fun nativeSendKey(key: Int, scancode: Int, action: Int, mods: Int)
    private external fun nativeSendChar(codepoint: Int)
    private external fun nativeIsCursorGrabbed(): Boolean
    private external fun nativeIsRunning(): Boolean
    private external fun nativeSha1File(path: String): String
    private external fun nativeSha256File(path: String): String
    private external fun nativeExtractZip(zipPath: String, destDir: String): Boolean
    private external fun nativeExtractTarXz(xzPath: String, destDir: String): String
    private external fun nativeExtractTar(tarPath: String, destDir: String): String

    fun init(
        dataRoot: String,
        runtimeRoot: String,
        nativeLibDir: String,
        defaultMinMem: Int = 512,
        defaultMaxMem: Int = 2048
    ) = nativeInit(dataRoot, runtimeRoot, nativeLibDir, defaultMinMem, defaultMaxMem)

    fun setInstancesDir(instancesDir: String): Boolean = nativeSetInstancesDir(instancesDir)
    fun getInstancesDir(): String = nativeGetInstancesDir()

    fun listInstances(): List<InstanceModel> {
        val raw = nativeListInstances()
        if (raw.isBlank()) return emptyList()
        val arr = JSONArray(raw)
        return List(arr.length()) { parseInstance(arr.getJSONObject(it)) }
    }

    fun createInstance(
        name: String,
        mcVersion: String,
        group: String = "",
        iconKey: String = "default"
    ): InstanceModel? {
        val raw = nativeCreateInstance(name, mcVersion, group, iconKey)
        return if (raw.isBlank()) null else parseInstance(JSONObject(raw))
    }

    fun updateInstance(
        id: String,
        name: String,
        group: String,
        notes: String,
        iconKey: String,
        overrideMem: Boolean,
        minMem: Int,
        maxMem: Int,
        overrideArgs: Boolean,
        jvmArgs: String,
        renderer: String,
        jrePath: String
    ): Boolean = nativeUpdateInstance(
        id, name, group, notes, iconKey,
        overrideMem, minMem, maxMem,
        overrideArgs, jvmArgs, renderer, jrePath
    )

    fun duplicateInstance(id: String, newName: String): Boolean = nativeDuplicateInstance(id, newName)
    fun deleteInstance(id: String): Boolean = nativeDeleteInstance(id)
    fun setFabricLoader(id: String, loaderVersion: String): Boolean = nativeSetFabricLoader(id, loaderVersion)
    fun removeFabricLoader(id: String): Boolean = nativeRemoveFabricLoader(id)

    fun getGlobalSettings(): Map<String, String> {
        val obj = JSONObject(nativeGetGlobalSettings())
        val map = LinkedHashMap<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            map[k] = obj.optString(k)
        }
        return map
    }

    fun saveGlobalSettings(values: Map<String, Any>): Boolean {
        val obj = JSONObject()
        values.forEach { (k, v) -> obj.put(k, v) }
        return nativeSaveGlobalSettings(obj.toString())
    }

    fun listAccounts(): List<AccountModel> {
        val arr = JSONArray(nativeListAccounts())
        return List(arr.length()) { idx ->
            val o = arr.getJSONObject(idx)
            AccountModel(
                type = o.optString("type"),
                active = o.optBoolean("active"),
                profileId = o.optString("profileId"),
                profileName = o.optString("profileName"),
                skinUrl = o.optString("skinUrl"),
                skinVariant = o.optString("skinVariant", "CLASSIC").ifBlank { "CLASSIC" },
                ownsMinecraft = o.optBoolean("ownsMinecraft"),
                canPlayMinecraft = o.optBoolean("canPlayMinecraft"),
                yggExp = o.optLong("yggExp"),
                hasRefreshToken = o.optBoolean("hasRefreshToken")
            )
        }
    }

    fun upsertAccountV3(accountJson: JSONObject): Boolean = nativeUpsertAccountV3(accountJson.toString())
    fun setActiveAccount(profileId: String): Boolean = nativeSetActiveAccount(profileId)
    fun removeAccount(profileId: String): Boolean = nativeRemoveAccount(profileId)
    fun getAccountRefreshToken(profileId: String): String = nativeGetAccountRefreshToken(profileId)

    fun buildLaunchPlan(
        instanceId: String,
        quickPlayServer: String = "",
        quickPlayWorld: String = ""
    ): LaunchPlanModel? {
        val raw = nativeBuildLaunchPlan(instanceId, quickPlayServer, quickPlayWorld)
        if (raw.isBlank()) return null
        val o = JSONObject(raw)
        fun strList(key: String): List<String> {
            val a = o.optJSONArray(key) ?: return emptyList()
            return List(a.length()) { a.optString(it) }
        }
        val dlsArr = o.optJSONArray("requiredDownloads")
        val dls = if (dlsArr != null) {
            List(dlsArr.length()) { i ->
                val d = dlsArr.getJSONObject(i)
                DownloadSpecModel(
                    relativePath = d.optString("relativePath"),
                    url = d.optString("url"),
                    sha1 = d.optString("sha1"),
                    size = d.optLong("size", -1),
                    isNative = d.optBoolean("isNative")
                )
            }
        } else emptyList()
        val aiObj = o.optJSONObject("assetIndex")
        val ai = aiObj?.let {
            AssetIndexModel(
                id = it.optString("id"),
                url = it.optString("url"),
                sha1 = it.optString("sha1"),
                size = it.optLong("size", -1),
                totalSize = it.optLong("totalSize", 0)
            )
        }
        return LaunchPlanModel(
            instanceId = o.optString("instanceId"),
            instanceName = o.optString("instanceName"),
            gameDir = o.optString("gameDir"),
            nativesDir = o.optString("nativesDir"),
            assetsDir = o.optString("assetsDir"),
            jreDir = o.optString("jreDir"),
            renderer = o.optString("renderer"),
            mainClass = o.optString("mainClass"),
            recommendedJavaMajor = o.optInt("recommendedJavaMajor", 17),
            jvmArgs = strList("jvmArgs"),
            classpath = strList("classpath"),
            gameArgs = strList("gameArgs"),
            requiredDownloads = dls,
            assetIndex = ai
        )
    }

    fun inspectJre(jreDir: String): JreInspectionModel {
        val o = JSONObject(nativeInspectJre(jreDir))
        return JreInspectionModel(
            valid = o.optBoolean("valid"),
            libJvmPath = o.optString("libJvmPath"),
            libJliPath = o.optString("libJliPath"),
            javaVersion = o.optString("javaVersion"),
            launchMode = o.optString("launchMode"),
            arch = o.optString("arch"),
            error = o.optString("error")
        )
    }

    fun setLogCallback(callback: LaunchLogCallback?) = nativeSetLogCallback(callback)
    fun setClipboardBridge(bridge: ClipboardBridge?) = nativeSetClipboardBridge(bridge)

    fun startInstance(
        instanceId: String,
        surface: Surface?,
        quickPlayServer: String = "",
        quickPlayWorld: String = "",
        surfaceWidth: Int = 0,
        surfaceHeight: Int = 0
    ): Boolean = nativeStartInstance(
        instanceId, surface, quickPlayServer, quickPlayWorld, surfaceWidth, surfaceHeight
    )

    fun updateSurface(surface: Surface?) = nativeUpdateSurface(surface)
    fun setWindowFocus(focused: Boolean) = nativeSetWindowFocus(focused)
    fun resizeSurface(width: Int, height: Int) = nativeResizeSurface(width, height)
    fun setDisplayRefreshRate(hz: Int) = nativeSetDisplayRefreshRate(hz)
    fun stopInstance() = nativeStopInstance()
    fun sendCursorNorm(nx: Double, ny: Double) = nativeSendCursorNorm(nx, ny)
    fun sendCursorDelta(dx: Double, dy: Double) = nativeSendCursorDelta(dx, dy)
    fun sendCursorPos(x: Double, y: Double) = nativeSendCursorPos(x, y)
    fun sendMouseButton(button: Int, action: Int, mods: Int = 0) = nativeSendMouseButton(button, action, mods)
    fun sendScroll(xoff: Double, yoff: Double) = nativeSendScroll(xoff, yoff)
    fun sendKey(key: Int, scancode: Int = 0, action: Int, mods: Int = 0) = nativeSendKey(key, scancode, action, mods)
    fun sendChar(codepoint: Int) = nativeSendChar(codepoint)
    fun isCursorGrabbed(): Boolean = nativeIsCursorGrabbed()
    fun isRunning(): Boolean = nativeIsRunning()
    fun sha1File(path: String): String = nativeSha1File(path)
    fun sha256File(path: String): String = nativeSha256File(path)
    fun extractZip(zipPath: String, destDir: String): Boolean = nativeExtractZip(zipPath, destDir)
    fun extractTarXz(xzPath: String, destDir: String): String = nativeExtractTarXz(xzPath, destDir)
    fun extractTar(tarPath: String, destDir: String): String = nativeExtractTar(tarPath, destDir)

    private fun parseInstance(o: JSONObject): InstanceModel {
        val compArr = o.optJSONArray("components")
        val comps = if (compArr != null) {
            List(compArr.length()) { i ->
                val c = compArr.getJSONObject(i)
                PackComponentModel(
                    uid = c.optString("uid"),
                    version = c.optString("version"),
                    cachedName = c.optString("cachedName", c.optString("uid")),
                    important = c.optBoolean("important"),
                    disabled = c.optBoolean("disabled")
                )
            }
        } else emptyList()
        return InstanceModel(
            id = o.optString("id"),
            name = o.optString("name"),
            group = o.optString("group"),
            iconKey = o.optString("iconKey", "default"),
            notes = o.optString("notes"),
            rootDir = o.optString("rootDir"),
            gameRoot = o.optString("gameRoot"),
            minecraftVersion = o.optString("minecraftVersion"),
            lastLaunchTime = o.optLong("lastLaunchTime"),
            totalTimePlayed = o.optLong("totalTimePlayed"),
            overrideMemory = o.optBoolean("overrideMemory"),
            minMemAlloc = o.optInt("minMemAlloc", 512),
            maxMemAlloc = o.optInt("maxMemAlloc", 2048),
            overrideJavaArgs = o.optBoolean("overrideJavaArgs"),
            jvmArgs = o.optString("jvmArgs"),
            renderer = o.optString("renderer", "angle_vulkan"),
            jrePath = o.optString("jrePath"),
            components = comps
        )
    }
}
