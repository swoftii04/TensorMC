package com.swoft.androidmc.net

import com.swoft.androidmc.nativebridge.NativeCore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipFile

data class MrpackFileEntry(
    val relativePath: String,
    val urls: List<String>,
    val sha1: String,
    val size: Long
)

data class MrpackManifest(
    val name: String,
    val versionId: String,
    val mcVersion: String,
    val fabricLoaderVersion: String,
    val files: List<MrpackFileEntry>
)

data class MrpackImportResult(
    val downloadedCount: Int,
    val disabledIncompatible: List<String>,
    val overrideCount: Int
)

class MrpackImporter {
    private val activeCalls: MutableSet<Call> = Collections.newSetFromMap(ConcurrentHashMap())

    fun cancelAll() {
        val snapshot = activeCalls.toList()
        snapshot.forEach { runCatching { it.cancel() } }
    }

    fun parseManifest(mrpackFile: File): Result<MrpackManifest> = runCatching {
        ZipFile(mrpackFile).use { zf ->
            val entry = zf.getEntry("modrinth.index.json")
                ?: throw IllegalArgumentException("Invalid .mrpack: missing modrinth.index.json")
            val text = zf.getInputStream(entry).bufferedReader().use { it.readText() }
            val root = JSONObject(text)
            val deps = root.optJSONObject("dependencies")
                ?: throw IllegalArgumentException("Invalid .mrpack: missing dependencies")
            val mcVersion = deps.optString("minecraft")
            if (mcVersion.isBlank()) {
                throw IllegalArgumentException("Invalid .mrpack: missing Minecraft version")
            }
            val fabricVer = deps.optString("fabric-loader")
            if (fabricVer.isBlank()) {
                val other = when {
                    deps.has("neoforge") -> "NeoForge"
                    deps.has("forge") -> "Forge"
                    deps.has("quilt-loader") -> "Quilt"
                    else -> "unsupported"
                }
                throw IllegalStateException("Only Fabric .mrpack packs are supported (found $other)")
            }

            val filesArr = root.optJSONArray("files")
            val entries = ArrayList<MrpackFileEntry>()
            if (filesArr != null) {
                for (i in 0 until filesArr.length()) {
                    val obj = filesArr.optJSONObject(i) ?: continue
                    val env = obj.optJSONObject("env")
                    if (env != null && env.optString("client").equals("unsupported", ignoreCase = true)) {
                        continue
                    }
                    val rel = obj.optString("path").replace('\\', '/').trimStart('/')
                    if (rel.isBlank() || rel.contains("..")) continue
                    val dlArr = obj.optJSONArray("downloads") ?: continue
                    val urls = ArrayList<String>(dlArr.length())
                    for (j in 0 until dlArr.length()) {
                        val u = dlArr.optString(j)
                        if (u.startsWith("https://") || u.startsWith("http://")) urls.add(u)
                    }
                    if (urls.isEmpty()) continue
                    val sha1 = obj.optJSONObject("hashes")?.optString("sha1").orEmpty()
                    val size = obj.optLong("fileSize", -1L)
                    entries.add(MrpackFileEntry(rel, urls, sha1, size))
                }
            }
            val rawName = root.optString("name").ifBlank { mrpackFile.nameWithoutExtension }
            val versionId = root.optString("versionId")
            MrpackManifest(
                name = rawName,
                versionId = versionId,
                mcVersion = mcVersion,
                fabricLoaderVersion = fabricVer,
                files = entries
            )
        }
    }

    fun extractOverrides(mrpackFile: File, gameRoot: File): Int {
        gameRoot.mkdirs()
        val rootCanon = runCatching { gameRoot.canonicalPath }.getOrDefault(gameRoot.absolutePath) + File.separator
        var extracted = 0
        val prefixes = listOf("overrides/", "client-overrides/")
        ZipFile(mrpackFile).use { zf ->
            val entries = zf.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val norm = entry.name.replace('\\', '/').trimStart('/')
                val prefix = prefixes.firstOrNull { norm.startsWith(it) } ?: continue
                val rel = norm.removePrefix(prefix)
                if (rel.isBlank()) continue
                val outFile = File(gameRoot, rel)
                val outCanon = runCatching { outFile.canonicalPath }.getOrDefault(outFile.absolutePath)
                if (!outCanon.startsWith(rootCanon)) continue
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    zf.getInputStream(entry).use { zin ->
                        FileOutputStream(outFile).use { fos -> zin.copyTo(fos) }
                    }
                    extracted++
                }
            }
        }
        return extracted
    }

    suspend fun downloadFiles(
        manifest: MrpackManifest,
        gameRoot: File,
        overrideCount: Int,
        onProgress: (DownloadProgress) -> Unit
    ): Result<MrpackImportResult> = withContext(Dispatchers.IO) {
        val jobHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause != null) cancelAll()
        }
        try {
            val rootCanon = runCatching { gameRoot.canonicalPath }.getOrDefault(gameRoot.absolutePath) + File.separator
            val queue = ConcurrentLinkedQueue<Pair<MrpackFileEntry, File>>()
            val disabledList = Collections.synchronizedList(ArrayList<String>())

            for (entry in manifest.files) {
                val incompatible = isIncompatibleAndroidMod(entry.relativePath)
                val dstRel = if (incompatible) "${entry.relativePath}.disabled" else entry.relativePath
                val dst = File(gameRoot, dstRel)
                val dstCanon = runCatching { dst.canonicalPath }.getOrDefault(dst.absolutePath)
                if (!dstCanon.startsWith(rootCanon)) continue
                if (incompatible) {
                    disabledList.add(dst.name.removeSuffix(".disabled"))
                }
                queue.add(entry to dst)
            }

            val total = queue.size
            if (total == 0) {
                return@withContext Result.success(
                    MrpackImportResult(0, disabledList.toList(), overrideCount)
                )
            }

            val done = AtomicInteger(0)
            val failures = AtomicInteger(0)
            val failedNames = Collections.synchronizedList(ArrayList<String>())
            val lastEmitMs = AtomicLong(0L)
            onProgress(DownloadProgress(0, total, "Downloading $total modpack files..."))

            val workers = minOf(8, total)
            coroutineScope {
                repeat(workers) {
                    launch(Dispatchers.IO) {
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val item = queue.poll() ?: break
                            val (entry, dst) = item
                            if (!downloadEntry(entry, dst)) {
                                currentCoroutineContext().ensureActive()
                                failures.incrementAndGet()
                                if (failedNames.size < 5) failedNames.add(dst.name)
                            }
                            val cur = done.incrementAndGet()
                            val now = System.currentTimeMillis()
                            val prev = lastEmitMs.get()
                            if (cur == total || (now - prev >= 120L && lastEmitMs.compareAndSet(prev, now))) {
                                onProgress(DownloadProgress(cur, total, dst.name))
                            }
                        }
                    }
                }
            }

            currentCoroutineContext().ensureActive()
            if (failures.get() > 0) {
                val sample = if (failedNames.isNotEmpty()) ": ${failedNames.joinToString(", ")}" else ""
                Result.failure(
                    IllegalStateException("${failures.get()} of $total modpack file(s) failed to download$sample")
                )
            } else {
                Result.success(MrpackImportResult(total, disabledList.toList(), overrideCount))
            }
        } catch (ce: CancellationException) {
            cancelAll()
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            jobHandle.dispose()
        }
    }

    private fun isIncompatibleAndroidMod(relativePath: String): Boolean {
        val lower = relativePath.lowercase(Locale.US)
        if (!lower.startsWith("mods/") || !lower.endsWith(".jar")) return false
        val name = lower.removePrefix("mods/")
        if (name.contains('/')) return false
        return name.startsWith("crashassistant") ||
            name.startsWith("ixeris") ||
            name.startsWith("controlify") ||
            name.startsWith("iris-") ||
            name.startsWith("iris_") ||
            name == "iris.jar"
    }

    private suspend fun downloadEntry(entry: MrpackFileEntry, dst: File): Boolean {
        if (dst.isFile && verifyFile(dst, entry.sha1, entry.size)) return true
        dst.parentFile?.mkdirs()
        for (url in entry.urls) {
            for (attempt in 0 until 2) {
                currentCoroutineContext().ensureActive()
                val tmp = File(dst.parentFile, "${dst.name}.${Thread.currentThread().id}.${System.nanoTime()}.part")
                val call = HttpClient.client.newCall(Request.Builder().url(url).get().build())
                activeCalls.add(call)
                val ok = try {
                    call.execute().use { resp ->
                        if (!resp.isSuccessful) return@use false
                        val body = resp.body ?: return@use false
                        body.byteStream().use { input ->
                            FileOutputStream(tmp).use { output ->
                                input.copyTo(output, bufferSize = 65536)
                            }
                        }
                        true
                    }.let { fetched ->
                        if (!fetched) false
                        else if (!verifyFile(tmp, entry.sha1, entry.size)) false
                        else if (tmp.renameTo(dst)) true
                        else {
                            dst.delete()
                            tmp.renameTo(dst)
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    false
                } finally {
                    activeCalls.remove(call)
                    if (tmp.exists()) tmp.delete()
                }
                if (ok) return true
                currentCoroutineContext().ensureActive()
                if (attempt == 0) delay(250L)
            }
        }
        return false
    }

    private fun verifyFile(file: File, expectedSha1: String, expectedSize: Long): Boolean {
        if (!file.exists() || file.length() <= 0L) return false
        if (expectedSha1.isNotBlank()) {
            return NativeCore.sha1File(file.absolutePath).equals(expectedSha1, ignoreCase = true)
        }
        if (expectedSize > 0L && file.length() != expectedSize) return false
        return true
    }
}
