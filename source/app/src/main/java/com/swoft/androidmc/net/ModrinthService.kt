package com.swoft.androidmc.net

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

data class ModrinthPackResult(
    val projectId: String,
    val title: String,
    val description: String,
    val author: String,
    val downloads: Long,
    val latestGameVersion: String
)

data class ModrinthPackVersion(
    val id: String,
    val name: String,
    val versionNumber: String,
    val versionType: String,
    val gameVersions: List<String>,
    val fileName: String,
    val downloadUrl: String,
    val fileSize: Long
)

class ModrinthService {
    companion object {
        private const val API_BASE = "https://api.modrinth.com/v2"
    }

    suspend fun searchFabricModpacks(
        query: String,
        mcVersion: String = ""
    ): Result<List<ModrinthPackResult>> = withContext(Dispatchers.IO) {
        val facets = JSONArray().apply {
            put(JSONArray().put("project_type:modpack"))
            put(JSONArray().put("categories:fabric"))
            if (mcVersion.isNotBlank()) {
                put(JSONArray().put("versions:$mcVersion"))
            }
        }
        val sb = StringBuilder("$API_BASE/search?limit=25&index=downloads&facets=")
        sb.append(Uri.encode(facets.toString()))
        if (query.isNotBlank()) {
            sb.append("&query=").append(Uri.encode(query.trim()))
        }
        val body = fetchString(sb.toString())
            ?: return@withContext Result.failure(IllegalStateException("Unable to reach Modrinth"))
        runCatching {
            val root = JSONObject(body)
            val hits = root.optJSONArray("hits") ?: JSONArray()
            val out = ArrayList<ModrinthPackResult>(hits.length())
            for (i in 0 until hits.length()) {
                val h = hits.optJSONObject(i) ?: continue
                val pid = h.optString("project_id")
                val title = h.optString("title")
                if (pid.isBlank() || title.isBlank()) continue
                val vers = h.optJSONArray("versions")
                val latestVer = if (vers != null && vers.length() > 0) vers.optString(vers.length() - 1) else ""
                out.add(
                    ModrinthPackResult(
                        projectId = pid,
                        title = title,
                        description = h.optString("description"),
                        author = h.optString("author"),
                        downloads = h.optLong("downloads", 0L),
                        latestGameVersion = latestVer
                    )
                )
            }
            out
        }
    }

    suspend fun fetchModpackVersions(projectId: String): Result<List<ModrinthPackVersion>> =
        withContext(Dispatchers.IO) {
            if (projectId.isBlank()) return@withContext Result.success(emptyList())
            val loaders = Uri.encode(JSONArray().put("fabric").toString())
            val url = "$API_BASE/project/${Uri.encode(projectId)}/version?loaders=$loaders"
            val body = fetchString(url)
                ?: return@withContext Result.failure(IllegalStateException("Unable to fetch modpack versions"))
            runCatching {
                val arr = JSONArray(body)
                val out = ArrayList<ModrinthPackVersion>(arr.length())
                for (i in 0 until arr.length()) {
                    val v = arr.optJSONObject(i) ?: continue
                    val files = v.optJSONArray("files") ?: continue
                    var chosen: JSONObject? = null
                    for (j in 0 until files.length()) {
                        val f = files.optJSONObject(j) ?: continue
                        val fname = f.optString("filename")
                        if (!fname.endsWith(".mrpack", ignoreCase = true)) continue
                        if (chosen == null || f.optBoolean("primary", false)) {
                            chosen = f
                            if (f.optBoolean("primary", false)) break
                        }
                    }
                    if (chosen == null) continue
                    val dlUrl = chosen.optString("url")
                    if (dlUrl.isBlank()) continue
                    val gameVersArr = v.optJSONArray("game_versions")
                    val gameVers = if (gameVersArr != null) {
                        List(gameVersArr.length()) { idx -> gameVersArr.optString(idx) }.filter { it.isNotBlank() }
                    } else emptyList()
                    out.add(
                        ModrinthPackVersion(
                            id = v.optString("id"),
                            name = v.optString("name").ifBlank { v.optString("version_number") },
                            versionNumber = v.optString("version_number"),
                            versionType = v.optString("version_type", "release"),
                            gameVersions = gameVers,
                            fileName = chosen.optString("filename"),
                            downloadUrl = dlUrl,
                            fileSize = chosen.optLong("size", -1L)
                        )
                    )
                }
                out
            }
        }

    suspend fun downloadFile(url: String, destFile: File): Result<File> = withContext(Dispatchers.IO) {
        destFile.parentFile?.mkdirs()
        runCatching {
            val req = Request.Builder().url(url).get().build()
            HttpClient.client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Download failed (HTTP ${resp.code})")
                }
                val body = resp.body ?: throw IllegalStateException("Empty download response")
                body.byteStream().use { input ->
                    FileOutputStream(destFile).use { output ->
                        input.copyTo(output, bufferSize = 65536)
                    }
                }
            }
            destFile
        }
    }

    private fun fetchString(url: String): String? {
        val req = Request.Builder().url(url).get().build()
        return runCatching {
            HttpClient.client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        }.getOrNull()
    }
}
