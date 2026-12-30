package com.swoft.androidmc.net

import com.swoft.androidmc.nativebridge.LaunchPlanModel
import com.swoft.androidmc.nativebridge.NativeCore
import com.swoft.androidmc.storage.AppStorage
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class DownloadProgress(
    val completed: Int,
    val total: Int,
    val label: String
)

class AssetDownloader(private val storage: AppStorage) {
    private val resourceBaseUrl = "https://resources.download.minecraft.net/"
    private val activeCalls: MutableSet<Call> = Collections.newSetFromMap(ConcurrentHashMap())

    fun cancelAll() {
        val snapshot = activeCalls.toList()
        snapshot.forEach { runCatching { it.cancel() } }
    }

    suspend fun downloadMissingFiles(
        plan: LaunchPlanModel,
        onProgress: (DownloadProgress) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val jobHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause != null) cancelAll()
        }
        try {
            val queue = ConcurrentLinkedQueue<Triple<String, File, String>>()
            val queuedPaths = HashSet<String>()
            var total = 0

            onProgress(DownloadProgress(0, 1, "Checking ${plan.requiredDownloads.size} libraries..."))
            for (dl in plan.requiredDownloads) {
                currentCoroutineContext().ensureActive()
                if (dl.url.isBlank() || dl.relativePath.isBlank()) continue
                val dst = File(storage.librariesDir, dl.relativePath)
                val key = dst.absolutePath
                val present = if (dl.size > 0L) {
                    dst.exists() && dst.length() == dl.size
                } else {
                    verifyExisting(dst, dl.sha1)
                }
                if (queuedPaths.add(key) && !present) {
                    queue.add(Triple(dl.url, dst, dl.sha1))
                    total++
                }
            }

            val assetIndex = plan.assetIndex
            var parsedAssetIndex: JSONObject? = null
            if (assetIndex != null && assetIndex.id.isNotBlank() && assetIndex.url.isNotBlank()) {
                currentCoroutineContext().ensureActive()
                val indexFile = File(File(storage.assetsDir, "indexes"), "${assetIndex.id}.json")
                val indexPresent = if (assetIndex.size > 0L) {
                    indexFile.exists() && indexFile.length() == assetIndex.size
                } else {
                    verifyExisting(indexFile, assetIndex.sha1)
                }
                if (!indexPresent) {
                    onProgress(DownloadProgress(0, 1, "Fetching asset index ${assetIndex.id}..."))
                    if (!downloadFile(assetIndex.url, indexFile, assetIndex.sha1)) {
                        currentCoroutineContext().ensureActive()
                        return@withContext Result.failure(
                            IllegalStateException("Failed to fetch asset index ${assetIndex.id}")
                        )
                    }
                }
                val indexRoot = runCatching { JSONObject(indexFile.readText()) }.getOrNull()
                parsedAssetIndex = indexRoot
                val objects = indexRoot?.optJSONObject("objects")
                if (objects != null) {
                    onProgress(DownloadProgress(0, 1, "Checking ${objects.length()} game assets..."))
                    val keys = objects.keys()
                    while (keys.hasNext()) {
                        currentCoroutineContext().ensureActive()
                        val obj = objects.optJSONObject(keys.next()) ?: continue
                        val hash = obj.optString("hash")
                        val expectedSize = obj.optLong("size", -1L)
                        if (hash.length >= 2) {
                            val prefix = hash.substring(0, 2)
                            val dst = File(File(File(storage.assetsDir, "objects"), prefix), hash)
                            val key = dst.absolutePath
                            val present = dst.exists() &&
                                (if (expectedSize >= 0L) dst.length() == expectedSize else dst.length() > 0L)
                            if (queuedPaths.add(key) && !present) {
                                queue.add(Triple("$resourceBaseUrl$prefix/$hash", dst, hash))
                                total++
                            }
                        }
                    }
                }
            }

            if (total == 0) {
                if (assetIndex != null && parsedAssetIndex != null) {
                    materializeLegacyAssets(assetIndex.id, parsedAssetIndex, plan.gameDir, onProgress)
                }
                onProgress(DownloadProgress(1, 1, "All files verified"))
                return@withContext Result.success(Unit)
            }

            val done = AtomicInteger(0)
            val failures = AtomicInteger(0)
            val lastEmitMs = AtomicLong(0L)
            onProgress(DownloadProgress(0, total, "Downloading $total files..."))

            val workers = minOf(12, total)
            coroutineScope {
                repeat(workers) {
                    launch(Dispatchers.IO) {
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val item = queue.poll() ?: break
                            val (url, dst, sha1) = item
                            if (!downloadFile(url, dst, sha1)) {
                                currentCoroutineContext().ensureActive()
                                failures.incrementAndGet()
                            }
                            val cur = done.incrementAndGet()
                            val now = System.currentTimeMillis()
                            val prev = lastEmitMs.get()
                            if (cur == total || (now - prev >= 150L && lastEmitMs.compareAndSet(prev, now))) {
                                onProgress(DownloadProgress(cur, total, dst.name))
                            }
                        }
                    }
                }
            }

            currentCoroutineContext().ensureActive()
            if (failures.get() > 0) {
                Result.failure(IllegalStateException("${failures.get()} of $total file(s) failed to download"))
            } else {
                if (assetIndex != null && parsedAssetIndex != null) {
                    materializeLegacyAssets(assetIndex.id, parsedAssetIndex, plan.gameDir, onProgress)
                }
                Result.success(Unit)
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

    private suspend fun materializeLegacyAssets(
        indexId: String,
        indexRoot: JSONObject,
        gameDir: String,
        onProgress: (DownloadProgress) -> Unit
    ) {
        val isVirtual = indexRoot.optBoolean("virtual", false)
        val mapToResources = indexRoot.optBoolean("map_to_resources", false)
        if (!isVirtual && !mapToResources) return
        val objects = indexRoot.optJSONObject("objects") ?: return

        val virtualRoot = File(File(storage.assetsDir, "virtual"), indexId)
        val resourcesRoot = if (mapToResources && gameDir.isNotBlank()) File(gameDir, "resources") else null
        val total = objects.length()
        if (total == 0) return

        val stampValue = "$indexId:$total"
        val virtualStamp = File(virtualRoot, ".legacy_stamp")
        val resourcesStamp = resourcesRoot?.let { File(it, ".legacy_stamp") }
        val virtualReady = virtualStamp.exists() && runCatching { virtualStamp.readText().trim() == stampValue }.getOrDefault(false)
        val resourcesReady = resourcesStamp == null ||
            (resourcesStamp.exists() && runCatching { resourcesStamp.readText().trim() == stampValue }.getOrDefault(false))
        if (virtualReady && resourcesReady) return

        onProgress(DownloadProgress(0, total, "Preparing legacy assets..."))
        var done = 0
        val keys = objects.keys()
        while (keys.hasNext()) {
            currentCoroutineContext().ensureActive()
            val relKey = keys.next()
            val obj = objects.optJSONObject(relKey) ?: continue
            val hash = obj.optString("hash")
            if (hash.length < 2) continue
            val src = File(File(File(storage.assetsDir, "objects"), hash.substring(0, 2)), hash)
            if (!src.exists()) continue

            if (!virtualReady) copyIfChanged(src, File(virtualRoot, relKey))
            if (resourcesRoot != null && !resourcesReady) {
                copyIfChanged(src, File(resourcesRoot, relKey))
            }
            done++
            if (done == total || done % 100 == 0) {
                onProgress(DownloadProgress(done, total, "Legacy assets ($done/$total)"))
            }
        }
        if (!virtualReady) {
            virtualRoot.mkdirs()
            runCatching { virtualStamp.writeText(stampValue) }
        }
        if (resourcesStamp != null && !resourcesReady) {
            resourcesRoot.mkdirs()
            runCatching { resourcesStamp.writeText(stampValue) }
        }
    }

    private fun copyIfChanged(src: File, dst: File) {
        if (dst.exists() && dst.length() == src.length()) return
        dst.parentFile?.mkdirs()
        runCatching { src.copyTo(dst, overwrite = true) }
    }

    private fun verifyExisting(file: File, expectedSha1: String): Boolean {
        if (!file.exists()) return false
        if (expectedSha1.isBlank()) return file.length() > 0L
        return NativeCore.sha1File(file.absolutePath).equals(expectedSha1, ignoreCase = true)
    }

    private suspend fun downloadFile(url: String, dst: File, expectedSha1: String): Boolean {
        dst.parentFile?.mkdirs()
        for (attempt in 0 until 3) {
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
                    else if (expectedSha1.isNotBlank() &&
                        !NativeCore.sha1File(tmp.absolutePath).equals(expectedSha1, ignoreCase = true)
                    ) {
                        false
                    } else if (tmp.renameTo(dst)) {
                        true
                    } else if (dst.exists() && verifyExisting(dst, expectedSha1)) {
                        true
                    } else {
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
            if (attempt < 2) delay(250L * (attempt + 1))
        }
        return false
    }
}
