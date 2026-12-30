package com.swoft.androidmc.net

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class FabricLoaderEntry(
    val version: String,
    val stable: Boolean
)

class FabricMetaService {
    companion object {
        private const val FABRIC_META_BASE = "https://meta.fabricmc.net/v2"
        const val LOADER_UID = "net.fabricmc.fabric-loader"
    }

    suspend fun fetchSupportedGameVersions(): Set<String> = withContext(Dispatchers.IO) {
        val body = fetchUrl("$FABRIC_META_BASE/versions/game") ?: return@withContext emptySet()
        runCatching {
            val arr = JSONArray(body)
            val set = HashSet<String>(arr.length())
            for (i in 0 until arr.length()) {
                val ver = arr.optJSONObject(i)?.optString("version").orEmpty()
                if (ver.isNotBlank()) set.add(ver)
            }
            set
        }.getOrDefault(emptySet())
    }

    suspend fun fetchLoaderVersions(mcVersion: String): Result<List<FabricLoaderEntry>> =
        withContext(Dispatchers.IO) {
            if (mcVersion.isBlank()) return@withContext Result.success(emptyList())
            val encodedMc = Uri.encode(mcVersion)
            val url = "$FABRIC_META_BASE/versions/loader/$encodedMc"
            val body = fetchUrl(url)
                ?: return@withContext Result.failure(IllegalStateException("Unable to reach Fabric metadata service"))
            val arr = runCatching { JSONArray(body) }.getOrElse {
                return@withContext Result.failure(IllegalStateException("Invalid Fabric loader metadata response"))
            }
            val stable = ArrayList<FabricLoaderEntry>()
            val unstable = ArrayList<FabricLoaderEntry>()
            for (i in 0 until arr.length()) {
                val loaderObj = arr.optJSONObject(i)?.optJSONObject("loader") ?: continue
                val ver = loaderObj.optString("version")
                if (ver.isBlank()) continue
                val isStable = loaderObj.optBoolean("stable", false)
                val entry = FabricLoaderEntry(version = ver, stable = isStable)
                if (isStable) stable.add(entry) else unstable.add(entry)
            }
            Result.success(stable + unstable)
        }

    suspend fun ensureLoaderProfile(
        instanceRootDir: String,
        mcVersion: String,
        loaderVersion: String
    ): Result<File> = withContext(Dispatchers.IO) {
        if (instanceRootDir.isBlank() || mcVersion.isBlank() || loaderVersion.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Missing Fabric loader parameters"))
        }
        val target = File(File(instanceRootDir, "patches"), "$LOADER_UID.json")
        if (isValidProfileFile(target, mcVersion, loaderVersion)) {
            return@withContext Result.success(target)
        }
        val url = "$FABRIC_META_BASE/versions/loader/${Uri.encode(mcVersion)}/${Uri.encode(loaderVersion)}/profile/json"
        val body = fetchUrl(url)
            ?: return@withContext Result.failure(
                IllegalStateException("Failed to fetch Fabric $loaderVersion profile for MC $mcVersion")
            )
        val parsed = runCatching { JSONObject(body) }.getOrNull()
        if (parsed == null || parsed.optString("mainClass").isBlank() || !parsed.has("libraries")) {
            return@withContext Result.failure(
                IllegalStateException("Invalid Fabric profile JSON for MC $mcVersion")
            )
        }
        writeTextAtomic(target, body)
        Result.success(target)
    }

    fun removeLoaderProfile(instanceRootDir: String) {
        if (instanceRootDir.isBlank()) return
        val target = File(File(instanceRootDir, "patches"), "$LOADER_UID.json")
        if (target.exists()) target.delete()
    }

    fun hasValidProfile(instanceRootDir: String, mcVersion: String, loaderVersion: String): Boolean {
        val target = File(File(instanceRootDir, "patches"), "$LOADER_UID.json")
        return isValidProfileFile(target, mcVersion, loaderVersion)
    }

    private fun isValidProfileFile(file: File, mcVersion: String, loaderVersion: String): Boolean {
        if (!file.isFile || file.length() <= 0L) return false
        return runCatching {
            val obj = JSONObject(file.readText())
            obj.optString("inheritsFrom") == mcVersion &&
                obj.optString("id") == "fabric-loader-$loaderVersion-$mcVersion" &&
                obj.optString("mainClass").isNotBlank() &&
                obj.optJSONArray("libraries") != null
        }.getOrDefault(false)
    }

    private fun writeTextAtomic(target: File, content: String) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.${System.nanoTime()}.tmp")
        try {
            tmp.writeText(content)
            if (target.exists() && !tmp.renameTo(target)) {
                target.delete()
                if (!tmp.renameTo(target)) {
                    target.writeText(content)
                }
            } else if (!target.exists() && !tmp.renameTo(target)) {
                target.writeText(content)
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    private fun fetchUrl(url: String): String? {
        val req = Request.Builder().url(url).get().build()
        return runCatching {
            HttpClient.client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        }.getOrNull()
    }
}
