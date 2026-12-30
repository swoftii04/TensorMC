package com.swoft.androidmc.storage

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.swoft.androidmc.BuildConfig
import java.io.File
import java.io.FileOutputStream

class AppStorage(private val context: Context) {
    val dataRoot: File by lazy {
        val external = context.getExternalFilesDir(null)
        (external ?: context.filesDir).apply { mkdirs() }
    }

    @Volatile
    var instancesDirOverride: File? = null

    val instancesDir: File
        get() = instancesDirOverride ?: File(dataRoot, "instances")
    val librariesDir: File get() = File(dataRoot, "libraries")
    val assetsDir: File get() = File(dataRoot, "assets")
    val metaDir: File get() = File(dataRoot, "meta")
    val skinsDir: File get() = File(dataRoot, "skins")
    val runtimesDir: File get() = File(context.filesDir, "runtimes")
    val defaultJreDir: File get() = File(runtimesDir, "jre-arm64")
    val cacheImportsDir: File get() = File(context.cacheDir, "imports")

    fun jreDirForMajor(major: Int): File = File(runtimesDir, "jre-$major")

    fun ensureBaseLayout() {
        listOf(
            dataRoot,
            instancesDir,
            librariesDir,
            assetsDir,
            File(assetsDir, "indexes"),
            File(assetsDir, "objects"),
            metaDir,
            skinsDir,
            runtimesDir,
            cacheImportsDir
        ).forEach { it.mkdirs() }
        extractBundledRuntimeAssets()
    }

    private fun extractBundledRuntimeAssets() {
        val stamp = "${BuildConfig.VERSION_NAME}-${BuildConfig.VERSION_CODE}-r3"
        val stampFile = File(runtimesDir, ".runtime_assets_stamp")
        if (stampFile.exists() && runCatching { stampFile.readText().trim() == stamp }.getOrDefault(false)) {
            if (File(runtimesDir, "lwjgl2/lwjgl-lwjglx.jar").exists() &&
                File(runtimesDir, "cacio/cacio-androidnw.jar").exists() &&
                File(runtimesDir, "lwjgl34/liblwjgl.so").exists()
            ) {
                return
            }
        }
        copyAssetTree("runtime", runtimesDir)
        runCatching { stampFile.writeText(stamp) }
    }

    private fun copyAssetTree(assetPath: String, destDir: File) {
        val children = runCatching { context.assets.list(assetPath) }.getOrNull() ?: return
        if (children.isEmpty()) return
        destDir.mkdirs()
        for (name in children) {
            val childAsset = "$assetPath/$name"
            val sub = runCatching { context.assets.list(childAsset) }.getOrNull()
            if (sub != null && sub.isNotEmpty()) {
                copyAssetTree(childAsset, File(destDir, name))
            } else {
                val target = File(destDir, name)
                val tmp = File(destDir, "$name.${System.nanoTime()}.tmp")
                try {
                    context.assets.open(childAsset).use { input ->
                        FileOutputStream(tmp).use { output ->
                            input.copyTo(output, bufferSize = 65536)
                        }
                    }
                    if (target.exists() && !tmp.renameTo(target)) {
                        target.delete()
                        tmp.renameTo(target)
                    } else if (!target.exists()) {
                        tmp.renameTo(target)
                    }
                    if (name.endsWith(".so")) {
                        target.setExecutable(true, false)
                    }
                } catch (_: Throwable) {
                    if (tmp.exists()) tmp.delete()
                }
            }
        }
    }

    fun copyUriToFile(uri: Uri, targetFile: File): Boolean {
        targetFile.parentFile?.mkdirs()
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output, bufferSize = 65536)
                }
            } ?: return false
            true
        }.getOrDefault(false)
    }

    fun queryDisplayName(uri: Uri, fallback: String): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = c.getString(idx)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
        return fallback
    }
}
