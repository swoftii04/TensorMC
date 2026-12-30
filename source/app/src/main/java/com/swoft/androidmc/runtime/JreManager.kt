package com.swoft.androidmc.runtime

import android.net.Uri
import com.swoft.androidmc.nativebridge.JreInspectionModel
import com.swoft.androidmc.nativebridge.NativeCore
import com.swoft.androidmc.net.HttpClient
import com.swoft.androidmc.storage.AppStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

class JreManager(private val storage: AppStorage) {
    @Volatile
    private var activeCall: Call? = null

    companion object {
        const val OFFICIAL_ANDROID_JRE8_16K_URL =
            "https://github.com/SouhardyaMaybe/EclipseJRE/releases/download/jres-v1.0.0/jre8-arm64-20261009-release.tar.xz"
        const val OFFICIAL_ANDROID_JRE17_16K_URL =
            "https://github.com/SouhardyaMaybe/EclipseJRE/releases/download/jres-v1.0.0/jre17-arm64-20261009-release.tar.xz"
        const val OFFICIAL_ANDROID_JRE21_16K_URL =
            "https://github.com/SouhardyaMaybe/EclipseJRE/releases/download/jres-v1.0.0/jre21-arm64-20261009-release.tar.xz"
        const val OFFICIAL_ANDROID_JRE25_16K_URL =
            "https://github.com/SouhardyaMaybe/EclipseJRE/releases/download/jres-v1.0.0/jre25-arm64-20261009-release.tar.xz"

        val SUPPORTED_SLOTS = listOf(25, 21, 17, 8)

        fun requiredSlotFor(recommendedJavaMajor: Int): Int = when {
            recommendedJavaMajor <= 8 -> 8
            recommendedJavaMajor <= 17 -> 17
            recommendedJavaMajor <= 21 -> 21
            else -> 25
        }

        fun urlForMajor(major: Int): String = when (requiredSlotFor(major)) {
            8 -> OFFICIAL_ANDROID_JRE8_16K_URL
            17 -> OFFICIAL_ANDROID_JRE17_16K_URL
            21 -> OFFICIAL_ANDROID_JRE21_16K_URL
            else -> OFFICIAL_ANDROID_JRE25_16K_URL
        }

        fun parseJavaMajor(version: String): Int {
            val trimmed = version.trim()
            if (trimmed.isEmpty()) return 0
            val parts = trimmed.split('.', '-', '_')
            val first = parts.firstOrNull()?.toIntOrNull() ?: return 0
            return if (first == 1 && parts.size > 1) parts[1].toIntOrNull() ?: 8 else first
        }
    }

    fun cancelDownload() {
        runCatching { activeCall?.cancel() }
        activeCall = null
    }

    fun inspect(jrePath: String = storage.defaultJreDir.absolutePath): JreInspectionModel {
        return NativeCore.inspectJre(jrePath)
    }

    fun inspectInstalledSlots(defaultJrePath: String): Map<Int, JreInspectionModel> {
        val map = LinkedHashMap<Int, JreInspectionModel>()
        for (slot in SUPPORTED_SLOTS) {
            val dir = storage.jreDirForMajor(slot)
            val info = NativeCore.inspectJre(dir.absolutePath)
            if (info.valid) {
                map[slot] = info
            }
        }
        val legacyDefault = NativeCore.inspectJre(defaultJrePath)
        if (legacyDefault.valid) {
            val major = requiredSlotFor(parseJavaMajor(legacyDefault.javaVersion))
            if (!map.containsKey(major)) {
                map[major] = legacyDefault
            }
        }
        return map
    }

    suspend fun downloadAndroidJre(major: Int, onStatus: (String) -> Unit): Result<JreInspectionModel> =
        withContext(Dispatchers.IO) {
            val slot = requiredSlotFor(major)
            val url = urlForMajor(slot)
            val tmpFile = File(storage.cacheImportsDir, "jre${slot}-arm64-16k.tar.xz")
            tmpFile.parentFile?.mkdirs()
            val call = HttpClient.client.newCall(Request.Builder().url(url).get().build())
            activeCall = call
            val jobHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
                if (cause != null) runCatching { call.cancel() }
            }
            try {
                onStatus("Downloading Android ARM64 JRE $slot (16KB)...")
                val dlOk = call.execute().use { resp ->
                    if (!resp.isSuccessful) return@use false
                    val body = resp.body ?: return@use false
                    body.byteStream().use { input ->
                        FileOutputStream(tmpFile).use { output ->
                            val buf = ByteArray(65536)
                            var readBytes: Int
                            while (input.read(buf).also { readBytes = it } >= 0) {
                                currentCoroutineContext().ensureActive()
                                output.write(buf, 0, readBytes)
                            }
                        }
                    }
                    true
                }

                if (!dlOk) {
                    return@withContext Result.failure(IllegalStateException("Failed to download Android JRE $slot"))
                }

                currentCoroutineContext().ensureActive()
                onStatus("Extracting Android ARM64 JRE $slot...")
                installFromArchiveFile(tmpFile, slot)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Result.failure(t)
            } finally {
                jobHandle.dispose()
                if (activeCall == call) activeCall = null
                tmpFile.delete()
            }
        }

    suspend fun importJreArchive(uri: Uri): Result<JreInspectionModel> = withContext(Dispatchers.IO) {
        val displayName = storage.queryDisplayName(uri, "jre_import.tar.xz")
        val tmpFile = File(storage.cacheImportsDir, displayName)
        if (!storage.copyUriToFile(uri, tmpFile)) {
            return@withContext Result.failure(IllegalStateException("Unable to read selected JRE archive"))
        }
        val res = installFromArchiveFile(tmpFile, null)
        tmpFile.delete()
        res
    }

    private fun installFromArchiveFile(archiveFile: File, explicitSlot: Int?): Result<JreInspectionModel> {
        val stagingDir = File(storage.runtimesDir, "jre-staging-${System.nanoTime()}")
        stagingDir.deleteRecursively()
        stagingDir.mkdirs()

        val extractError = extractBySignature(archiveFile, stagingDir)
        if (extractError != null) {
            stagingDir.deleteRecursively()
            return Result.failure(IllegalStateException(extractError))
        }

        unpackNestedArchives(stagingDir)

        val effectiveStaging = resolveJreRoot(stagingDir)
        val inspection = NativeCore.inspectJre(effectiveStaging.absolutePath)
        if (!inspection.valid) {
            stagingDir.deleteRecursively()
            return Result.failure(IllegalStateException(inspection.error))
        }

        val detectedMajor = parseJavaMajor(inspection.javaVersion)
        val targetSlot = explicitSlot ?: if (detectedMajor > 0) requiredSlotFor(detectedMajor) else 0
        val finalDir = if (targetSlot > 0) storage.jreDirForMajor(targetSlot) else storage.defaultJreDir
        finalDir.deleteRecursively()
        finalDir.parentFile?.mkdirs()

        val moved = effectiveStaging.renameTo(finalDir)
        if (!moved) {
            effectiveStaging.copyRecursively(finalDir, overwrite = true)
        }
        stagingDir.deleteRecursively()

        val finalInspection = NativeCore.inspectJre(finalDir.absolutePath)
        if (!finalInspection.valid) {
            return Result.failure(IllegalStateException(finalInspection.error))
        }

        val curSettings = NativeCore.getGlobalSettings()
        val curDefault = curSettings["DefaultJrePath"].orEmpty()
        if (curDefault.isBlank() || !NativeCore.inspectJre(curDefault).valid || targetSlot == 21) {
            NativeCore.saveGlobalSettings(mapOf("DefaultJrePath" to finalDir.absolutePath))
        }
        return Result.success(finalInspection)
    }

    private fun extractBySignature(archive: File, destDir: File): String? {
        val header = ByteArray(6)
        val read = runCatching {
            FileInputStream(archive).use { it.read(header) }
        }.getOrDefault(0)

        val isXz = read >= 6 &&
            header[0] == 0xFD.toByte() &&
            header[1] == 0x37.toByte() &&
            header[2] == 0x7A.toByte() &&
            header[3] == 0x58.toByte() &&
            header[4] == 0x5A.toByte() &&
            header[5] == 0x00.toByte()

        val isZip = read >= 4 &&
            header[0] == 0x50.toByte() &&
            header[1] == 0x4B.toByte() &&
            header[2] == 0x03.toByte() &&
            header[3] == 0x04.toByte()

        return when {
            isXz -> NativeCore.extractTarXz(archive.absolutePath, destDir.absolutePath).ifBlank { null }
            isZip -> extractZipOrSplitBundle(archive, destDir)
            else -> NativeCore.extractTar(archive.absolutePath, destDir.absolutePath).ifBlank { null }
        }
    }

    private fun extractZipOrSplitBundle(archive: File, destDir: File): String? {
        val extractedSplit = runCatching {
            java.util.zip.ZipFile(archive).use { zf ->
                val prefixes = listOf(
                    "assets/components/jre-21/",
                    "assets/components/jre-new/",
                    "assets/components/jre/",
                    ""
                )
                for (prefix in prefixes) {
                    val uni = zf.getEntry("${prefix}universal.tar.xz")
                    val bin = zf.getEntry("${prefix}bin-arm64.tar.xz")
                        ?: zf.getEntry("${prefix}bin-aarch64.tar.xz")
                    if (uni != null && bin != null) {
                        val uniTmp = File(storage.cacheImportsDir, "universal.tar.xz")
                        val binTmp = File(storage.cacheImportsDir, "bin-arm64.tar.xz")
                        zf.getInputStream(uni).use { input -> FileOutputStream(uniTmp).use { input.copyTo(it) } }
                        zf.getInputStream(bin).use { input -> FileOutputStream(binTmp).use { input.copyTo(it) } }
                        val err1 = NativeCore.extractTarXz(uniTmp.absolutePath, destDir.absolutePath)
                        val err2 = NativeCore.extractTarXz(binTmp.absolutePath, destDir.absolutePath)
                        uniTmp.delete()
                        binTmp.delete()
                        if (err1.isNotBlank()) return@runCatching err1
                        if (err2.isNotBlank()) return@runCatching err2
                        return@runCatching "OK"
                    }
                }
                null
            }
        }.getOrNull()

        if (extractedSplit == "OK") return null
        if (extractedSplit != null) return extractedSplit
        return if (NativeCore.extractZip(archive.absolutePath, destDir.absolutePath)) null else "Failed to extract ZIP archive"
    }

    private fun unpackNestedArchives(dir: File) {
        val searchDirs = listOf(
            dir,
            File(dir, "assets/components/jre-21"),
            File(dir, "assets/components/jre-new"),
            File(dir, "assets/components/jre")
        )
        for (src in searchDirs) {
            if (!src.isDirectory) continue
            val universal = File(src, "universal.tar.xz")
            val binArm64 = listOf("bin-arm64.tar.xz", "bin-aarch64.tar.xz")
                .map { File(src, it) }
                .firstOrNull { it.exists() && it.isFile }
            if (universal.exists() && binArm64 != null) {
                NativeCore.extractTarXz(universal.absolutePath, dir.absolutePath)
                NativeCore.extractTarXz(binArm64.absolutePath, dir.absolutePath)
                universal.delete()
                binArm64.delete()
                return
            }
        }
    }

    private fun resolveJreRoot(baseDir: File): File {
        if (NativeCore.inspectJre(baseDir.absolutePath).valid) return baseDir
        val children = baseDir.listFiles()?.filter { it.isDirectory }.orEmpty()
        for (child in children) {
            if (NativeCore.inspectJre(child.absolutePath).valid) return child
        }
        return baseDir
    }
}
