package com.swoft.androidmc.net

import com.swoft.androidmc.storage.AppStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File

data class MetaVersionEntry(
    val version: String,
    val type: String,
    val releaseTime: String,
    val url: String,
    val recommended: Boolean
)

class MetaService(private val storage: AppStorage) {
    companion object {
        private const val MOJANG_MANIFEST_URL =
            "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
    }

    suspend fun fetchMinecraftVersions(forceRefresh: Boolean = false): List<MetaVersionEntry> =
        withContext(Dispatchers.IO) {
            val cacheFile = File(storage.metaDir, "version_manifest_v2.json")
            val text = if (!forceRefresh && cacheFile.exists() &&
                System.currentTimeMillis() - cacheFile.lastModified() < 3_600_000L
            ) {
                cacheFile.readText()
            } else {
                val fetched = fetchUrl(MOJANG_MANIFEST_URL)
                if (fetched != null) {
                    writeTextAtomic(cacheFile, fetched)
                    fetched
                } else if (cacheFile.exists()) {
                    cacheFile.readText()
                } else {
                    return@withContext emptyList()
                }
            }
            parseManifest(text)
        }

    suspend fun ensureMinecraftVersionFile(version: String): File? = withContext(Dispatchers.IO) {
        if (version.isBlank()) return@withContext null
        val target = File(File(storage.metaDir, "net.minecraft"), "$version.json")
        if (target.exists() && target.length() > 0L && isOfficialMojangJson(target)) {
            return@withContext target
        }

        var entry = fetchMinecraftVersions(false).firstOrNull { it.version == version }
        if (entry == null) {
            entry = fetchMinecraftVersions(true).firstOrNull { it.version == version }
        }
        val url = entry?.url.orEmpty()
        if (url.isBlank()) {
            return@withContext if (target.exists() && target.length() > 0L) target else null
        }

        val fetched = fetchUrl(url)
        if (fetched.isNullOrBlank()) {
            return@withContext if (target.exists() && target.length() > 0L) target else null
        }
        writeTextAtomic(target, fetched)
        target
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

    private fun isOfficialMojangJson(file: File): Boolean {
        return runCatching {
            val obj = JSONObject(file.readText())
            obj.has("downloads") && obj.has("libraries")
        }.getOrDefault(false)
    }

    private fun fetchUrl(url: String): String? {
        val req = Request.Builder().url(url).get().build()
        return runCatching {
            HttpClient.client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        }.getOrNull()
    }

    private fun parseManifest(jsonText: String): List<MetaVersionEntry> {
        val root = runCatching { JSONObject(jsonText) }.getOrNull() ?: return emptyList()
        val latestRelease = root.optJSONObject("latest")?.optString("release").orEmpty()
        val arr = root.optJSONArray("versions") ?: return emptyList()
        val out = ArrayList<MetaVersionEntry>(arr.length())
        for (i in 0 until arr.length()) {
            val v = arr.getJSONObject(i)
            val id = v.optString("id")
            if (id.isBlank()) continue
            out.add(
                MetaVersionEntry(
                    version = id,
                    type = v.optString("type", "release"),
                    releaseTime = v.optString("releaseTime"),
                    url = v.optString("url"),
                    recommended = id == latestRelease
                )
            )
        }
        return out
    }
}
