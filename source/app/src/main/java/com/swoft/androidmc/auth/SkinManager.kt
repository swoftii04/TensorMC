package com.swoft.androidmc.auth

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.util.Base64
import com.swoft.androidmc.R
import com.swoft.androidmc.nativebridge.AccountModel
import com.swoft.androidmc.nativebridge.InstanceModel
import com.swoft.androidmc.nativebridge.NativeCore
import com.swoft.androidmc.net.HttpClient
import com.swoft.androidmc.storage.AppStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SkinManager(
    private val storage: AppStorage,
    private val appContext: Context? = null
) {
    companion object {
        private const val SKIN_PACK_NAME = "AndroidMC_Skin.zip"
        private val MODERN_DEFAULT_SKINS = listOf(
            "alex", "ari", "efe", "kai", "makena", "noor", "steve", "sunny", "zuri"
        )
    }

    suspend fun importSkinFromUri(
        account: AccountModel,
        uri: Uri,
        variant: String = account.skinVariant.ifBlank { "CLASSIC" }
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val tmpFile = File(storage.cacheImportsDir, "skin_${System.nanoTime()}.png")
        try {
            if (!storage.copyUriToFile(uri, tmpFile)) {
                return@withContext Result.failure(IllegalStateException("Unable to read selected image"))
            }
            val rawBytes = tmpFile.readBytes()
            saveNormalizedSkin(account, rawBytes, normalizeVariant(variant))
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            tmpFile.delete()
        }
    }

    suspend fun fetchSkinByUsername(account: AccountModel, username: String): Result<String> =
        withContext(Dispatchers.IO) {
            val clean = username.trim()
            if (!clean.matches(Regex("^[A-Za-z0-9_]{1,16}$"))) {
                return@withContext Result.failure(IllegalArgumentException("Enter a valid Minecraft username"))
            }
            try {
                val uuidResp = fetchUuidJson(clean)
                    ?: return@withContext Result.failure(IllegalStateException("Player '$clean' not found"))
                val uuid = uuidResp.getOrElse {
                    return@withContext Result.failure(it)
                }

                val profileResp = fetchText("https://sessionserver.mojang.com/session/minecraft/profile/$uuid")
                    .getOrElse {
                        return@withContext Result.failure(IllegalStateException("Failed to fetch skin profile: ${it.message}"))
                    }
                val props = JSONObject(profileResp).optJSONArray("properties")
                    ?: return@withContext Result.failure(IllegalStateException("No skin texture found"))

                var texValue = ""
                for (i in 0 until props.length()) {
                    val p = props.optJSONObject(i) ?: continue
                    if (p.optString("name") == "textures") {
                        texValue = p.optString("value")
                        break
                    }
                }
                if (texValue.isBlank()) {
                    return@withContext Result.failure(IllegalStateException("No skin texture found"))
                }

                val decoded = String(Base64.decode(texValue, Base64.DEFAULT), Charsets.UTF_8)
                val skinObj = JSONObject(decoded).optJSONObject("textures")?.optJSONObject("SKIN")
                    ?: return@withContext Result.failure(IllegalStateException("Player uses default skin"))
                val rawSkinUrl = skinObj.optString("url")
                if (rawSkinUrl.isBlank()) {
                    return@withContext Result.failure(IllegalStateException("Skin URL missing"))
                }
                val skinUrl = upgradeToHttps(rawSkinUrl)
                val model = skinObj.optJSONObject("metadata")?.optString("model").orEmpty()
                val variant = if (model.equals("slim", ignoreCase = true)) "SLIM" else "CLASSIC"

                val pngBytes = fetchBytes(skinUrl)
                    .getOrElse {
                        return@withContext Result.failure(IllegalStateException("Failed to download skin PNG: ${it.message}"))
                    }
                val saved = saveNormalizedSkin(account, pngBytes, variant)
                if (saved.isFailure) {
                    return@withContext Result.failure(saved.exceptionOrNull() ?: IllegalStateException("Save failed"))
                }
                Result.success(variant)
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }

    fun setSkinVariant(account: AccountModel, variant: String): Boolean {
        return upsertAccountSkin(account, account.skinUrl, normalizeVariant(variant))
    }

    fun resetSkin(account: AccountModel): Boolean {
        val target = skinFileFor(account)
        if (target.exists()) target.delete()
        if (account.skinUrl.isNotBlank()) {
            val cur = File(account.skinUrl)
            if (cur.exists() && cur.parentFile?.canonicalPath == storage.skinsDir.canonicalPath) {
                cur.delete()
            }
        }
        return upsertAccountSkin(account, "", "CLASSIC")
    }

    fun deleteSkinForProfile(profileId: String) {
        if (profileId.isBlank()) return
        val file = File(storage.skinsDir, "${sanitizeKey(profileId)}.png")
        if (file.exists()) file.delete()
    }

    private fun loadDefaultSkinBytes(): ByteArray? {
        val ctx = appContext ?: return null
        return runCatching {
            ctx.resources.openRawResource(R.drawable.setup_mascot_skin).use { it.readBytes() }
        }.getOrNull()
    }

    private fun decodeSkinOrDefault(skinPath: String): Pair<Bitmap, Boolean>? {
        val opts = BitmapFactory.Options().apply { inScaled = false }
        val file = skinPath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.isFile }
        if (file != null) {
            val loaded = BitmapFactory.decodeFile(file.absolutePath, opts)
            if (loaded != null && loaded.width >= 64 && loaded.height >= 32) {
                return loaded to true
            }
            loaded?.recycle()
        }
        val res = appContext?.resources ?: return null
        val fallback = BitmapFactory.decodeResource(res, R.drawable.setup_mascot_skin, opts) ?: return null
        if (fallback.width >= 64 && fallback.height >= 32) {
            return fallback to false
        }
        fallback.recycle()
        return null
    }

    fun renderPreviewBitmap(skinPath: String, slim: Boolean): Bitmap? {
        val (src, isCustom) = decodeSkinOrDefault(skinPath) ?: return null
        val effectiveSlim = if (isCustom) slim else false
        try {
            if (src.width < 64 || src.height < 32) return null
            val unit = src.width / 64
            if (unit <= 0) return null
            val hasModernLayers = src.height >= src.width
            val scale = 8
            val out = Bitmap.createBitmap(16 * scale, 32 * scale, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint().apply {
                isFilterBitmap = false
                isAntiAlias = false
            }

            fun blit(sx: Int, sy: Int, sw: Int, sh: Int, dx: Int, dy: Int) {
                val srcRect = Rect(sx * unit, sy * unit, (sx + sw) * unit, (sy + sh) * unit)
                val dstRect = Rect(dx * scale, dy * scale, (dx + sw) * scale, (dy + sh) * scale)
                canvas.drawBitmap(src, srcRect, dstRect, paint)
            }

            val armW = if (effectiveSlim) 3 else 4
            blit(8, 8, 8, 8, 4, 0)
            blit(40, 8, 8, 8, 4, 0)

            blit(20, 20, 8, 12, 4, 8)
            if (hasModernLayers) blit(20, 36, 8, 12, 4, 8)

            blit(44, 20, armW, 12, 4 - armW, 8)
            if (hasModernLayers) blit(44, 36, armW, 12, 4 - armW, 8)

            if (hasModernLayers) {
                blit(36, 52, armW, 12, 12, 8)
                blit(52, 52, armW, 12, 12, 8)
            } else {
                blit(44, 20, armW, 12, 12, 8)
            }

            blit(4, 20, 4, 12, 4, 20)
            if (hasModernLayers) blit(4, 36, 4, 12, 4, 20)

            if (hasModernLayers) {
                blit(20, 52, 4, 12, 8, 20)
                blit(4, 52, 4, 12, 8, 20)
            } else {
                blit(4, 20, 4, 12, 8, 20)
            }

            return out
        } finally {
            src.recycle()
        }
    }

    fun renderHeadAvatarBitmap(skinPath: String, sizePx: Int = 96): Bitmap? {
        val (src, _) = decodeSkinOrDefault(skinPath) ?: return null
        try {
            if (src.width < 64 || src.height < 32) return null
            val unit = src.width / 64
            if (unit <= 0) return null
            val dim = sizePx.coerceAtLeast(32)
            val out = Bitmap.createBitmap(dim, dim, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint().apply {
                isFilterBitmap = false
                isAntiAlias = false
            }
            val dst = Rect(0, 0, dim, dim)
            canvas.drawBitmap(src, Rect(8 * unit, 8 * unit, 16 * unit, 16 * unit), dst, paint)
            canvas.drawBitmap(src, Rect(40 * unit, 8 * unit, 48 * unit, 16 * unit), dst, paint)
            return out
        } finally {
            src.recycle()
        }
    }

    fun syncSkinToInstance(account: AccountModel?, instance: InstanceModel) {
        val gameDir = File(instance.gameRoot)
        if (!gameDir.exists()) gameDir.mkdirs()
        val (major, minor, patch) = parseMcVersion(instance.minecraftVersion)
        val isPre16 = major == 1 && minor <= 5
        val skinFile = account?.skinUrl?.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.isFile }
        val skinBytes = skinFile?.readBytes() ?: loadDefaultSkinBytes()

        if (isPre16) {
            val packFile = File(File(gameDir, "texturepacks"), SKIN_PACK_NAME)
            if (skinBytes == null) {
                if (packFile.exists()) packFile.delete()
                updateLegacySkinOption(gameDir, null)
                return
            }
            val legacyBytes = buildLegacy64x32Png(skinBytes) ?: skinBytes
            packFile.parentFile?.mkdirs()
            writeZipAtomic(packFile) { zos ->
                putZipEntry(zos, "pack.txt", "AndroidMC Skin".toByteArray(Charsets.UTF_8))
                putZipEntry(zos, "mob/char.png", legacyBytes)
            }
            updateLegacySkinOption(gameDir, SKIN_PACK_NAME)
            return
        }

        val packFile = File(File(gameDir, "resourcepacks"), SKIN_PACK_NAME)
        val useFilePrefix = major >= 26 || minor >= 13
        val packId = if (useFilePrefix) "file/$SKIN_PACK_NAME" else SKIN_PACK_NAME
        if (skinBytes == null) {
            if (packFile.exists()) packFile.delete()
            updateResourcePackOption(gameDir, packId, enable = false, useFilePrefix = useFilePrefix)
            return
        }

        val modernBytes = skinBytes
        val useLegacyCrop = major == 1 && minor <= 7
        val entityBytes = if (useLegacyCrop) (buildLegacy64x32Png(modernBytes) ?: modernBytes) else modernBytes
        val useModernPlayerDir = major >= 26 || minor >= 20 || (major == 1 && minor == 19 && patch >= 3)
        val mcmeta = buildPackMcmeta(major, minor, patch).toByteArray(Charsets.UTF_8)

        packFile.parentFile?.mkdirs()
        writeZipAtomic(packFile) { zos ->
            putZipEntry(zos, "pack.mcmeta", mcmeta)
            putZipEntry(zos, "assets/minecraft/textures/entity/steve.png", entityBytes)
            if (!useLegacyCrop) {
                putZipEntry(zos, "assets/minecraft/textures/entity/alex.png", modernBytes)
            }
            if (useModernPlayerDir) {
                for (name in MODERN_DEFAULT_SKINS) {
                    putZipEntry(zos, "assets/minecraft/textures/entity/player/wide/$name.png", modernBytes)
                    putZipEntry(zos, "assets/minecraft/textures/entity/player/slim/$name.png", modernBytes)
                }
            }
        }
        updateResourcePackOption(gameDir, packId, enable = true, useFilePrefix = useFilePrefix)
    }

    private fun saveNormalizedSkin(account: AccountModel, rawBytes: ByteArray, variant: String): Result<Unit> {
        val opts = BitmapFactory.Options().apply { inScaled = false }
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts)
            ?: return Result.failure(IllegalArgumentException("Invalid PNG image"))
        try {
            val w = decoded.width
            val h = decoded.height
            val validSquare = w >= 64 && w == h && (w % 64 == 0)
            val validLegacy = w >= 64 && w == h * 2 && (w % 64 == 0)
            if (!validSquare && !validLegacy) {
                return Result.failure(IllegalArgumentException("Use a Minecraft skin PNG (64x64 or 64x32)"))
            }

            val finalBytes = if (validLegacy) {
                upgradeLegacySkinToSquare(decoded)
            } else {
                rawBytes
            }

            storage.skinsDir.mkdirs()
            val dst = skinFileFor(account)
            val tmp = File(storage.skinsDir, "${dst.name}.${System.nanoTime()}.tmp")
            try {
                FileOutputStream(tmp).use { it.write(finalBytes) }
                if (dst.exists() && !tmp.renameTo(dst)) {
                    dst.delete()
                    tmp.renameTo(dst)
                } else if (!dst.exists()) {
                    tmp.renameTo(dst)
                }
            } finally {
                if (tmp.exists()) tmp.delete()
            }

            if (!upsertAccountSkin(account, dst.absolutePath, variant)) {
                return Result.failure(IllegalStateException("Failed to save profile skin"))
            }
            return Result.success(Unit)
        } finally {
            decoded.recycle()
        }
    }

    private fun upgradeLegacySkinToSquare(legacy: Bitmap): ByteArray {
        val w = legacy.width
        val unit = w / 64
        val out = Bitmap.createBitmap(w, w, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(out)
            val paint = Paint().apply {
                isFilterBitmap = false
                isAntiAlias = false
            }
            canvas.drawBitmap(legacy, 0f, 0f, paint)
            canvas.drawBitmap(
                legacy,
                Rect(0, 16 * unit, 16 * unit, 32 * unit),
                Rect(16 * unit, 48 * unit, 32 * unit, 64 * unit),
                paint
            )
            canvas.drawBitmap(
                legacy,
                Rect(40 * unit, 16 * unit, 56 * unit, 32 * unit),
                Rect(32 * unit, 48 * unit, 48 * unit, 64 * unit),
                paint
            )
            val baos = ByteArrayOutputStream()
            out.compress(Bitmap.CompressFormat.PNG, 100, baos)
            return baos.toByteArray()
        } finally {
            out.recycle()
        }
    }

    private fun buildLegacy64x32Png(skinBytes: ByteArray): ByteArray? {
        val opts = BitmapFactory.Options().apply { inScaled = false }
        val src = BitmapFactory.decodeByteArray(skinBytes, 0, skinBytes.size, opts) ?: return null
        try {
            if (src.width == src.height * 2) return skinBytes
            val cropped = Bitmap.createBitmap(src, 0, 0, src.width, src.height / 2)
            try {
                val baos = ByteArrayOutputStream()
                cropped.compress(Bitmap.CompressFormat.PNG, 100, baos)
                return baos.toByteArray()
            } finally {
                cropped.recycle()
            }
        } finally {
            src.recycle()
        }
    }

    private fun buildPackMcmeta(major: Int, minor: Int, patch: Int): String {
        if (major >= 26 || (major == 1 && minor > 21) || (major == 1 && minor == 21 && patch >= 9)) {
            return """{"pack":{"description":"AndroidMC Skin","min_format":65,"max_format":999}}"""
        }
        if ((major == 1 && minor == 21) || (major == 1 && minor == 20 && patch >= 2)) {
            return """{"pack":{"pack_format":34,"supported_formats":[18,99],"description":"AndroidMC Skin"}}"""
        }
        val fmt = when {
            minor <= 8 -> 1
            minor <= 10 -> 2
            minor <= 12 -> 3
            minor <= 14 -> 4
            minor == 15 || (minor == 16 && patch <= 1) -> 5
            minor == 16 -> 6
            minor == 17 -> 7
            minor == 18 -> 8
            minor == 19 && patch <= 2 -> 9
            minor == 19 && patch == 3 -> 12
            minor == 19 -> 13
            else -> 15
        }
        return """{"pack":{"pack_format":$fmt,"description":"AndroidMC Skin"}}"""
    }

    private fun updateResourcePackOption(
        gameDir: File,
        packId: String,
        enable: Boolean,
        useFilePrefix: Boolean
    ) {
        val optionsFile = File(gameDir, "options.txt")
        val lines = if (optionsFile.isFile) {
            runCatching { optionsFile.readLines().toMutableList() }.getOrDefault(mutableListOf())
        } else {
            mutableListOf()
        }
        val idx = lines.indexOfFirst { it.startsWith("resourcePacks:") }
        val arr = if (idx >= 0) {
            val raw = lines[idx].substringAfter("resourcePacks:").trim()
            runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        } else {
            JSONArray()
        }

        val items = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val v = arr.optString(i)
            if (v.isNotBlank() && v != SKIN_PACK_NAME && v != "file/$SKIN_PACK_NAME") {
                items.add(v)
            }
        }
        if (enable) {
            if (useFilePrefix && items.none { it == "vanilla" }) {
                items.add(0, "vanilla")
            }
            items.add(packId)
        } else if (idx < 0) {
            return
        }

        val outArr = JSONArray()
        items.forEach { outArr.put(it) }
        val newLine = "resourcePacks:${outArr.toString().replace("\\/", "/")}"
        if (idx >= 0) {
            lines[idx] = newLine
        } else {
            lines.add(newLine)
        }
        runCatching { optionsFile.writeText(lines.joinToString("\n") + "\n") }
    }

    private fun updateLegacySkinOption(gameDir: File, packName: String?) {
        val optionsFile = File(gameDir, "options.txt")
        val lines = if (optionsFile.isFile) {
            runCatching { optionsFile.readLines().toMutableList() }.getOrDefault(mutableListOf())
        } else {
            mutableListOf()
        }
        val idx = lines.indexOfFirst { it.startsWith("skin:") }
        if (packName != null) {
            val newLine = "skin:$packName"
            if (idx >= 0) lines[idx] = newLine else lines.add(newLine)
            runCatching { optionsFile.writeText(lines.joinToString("\n") + "\n") }
        } else if (idx >= 0 && lines[idx].substringAfter("skin:").trim() == SKIN_PACK_NAME) {
            lines[idx] = "skin:Default"
            runCatching { optionsFile.writeText(lines.joinToString("\n") + "\n") }
        }
    }

    private fun writeZipAtomic(target: File, writer: (ZipOutputStream) -> Unit) {
        val tmp = File(target.parentFile, "${target.name}.${System.nanoTime()}.tmp")
        try {
            ZipOutputStream(FileOutputStream(tmp)).use(writer)
            if (target.exists() && !tmp.renameTo(target)) {
                target.delete()
                tmp.renameTo(target)
            } else if (!target.exists()) {
                tmp.renameTo(target)
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    private fun putZipEntry(zos: ZipOutputStream, name: String, data: ByteArray) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(data)
        zos.closeEntry()
    }

    private fun upsertAccountSkin(account: AccountModel, skinPath: String, variant: String): Boolean {
        val json = JSONObject().apply {
            put("type", account.type.ifBlank { "Offline" })
            put("active", account.active)
            put("profile", JSONObject().apply {
                put("id", account.profileId)
                put("name", account.profileName)
                put("skin", JSONObject().apply {
                    put("id", "")
                    put("url", skinPath)
                    put("variant", variant)
                })
                put("capes", JSONArray())
            })
            put("entitlement", JSONObject().apply {
                put("ownsMinecraft", account.ownsMinecraft)
                put("canPlayMinecraft", account.canPlayMinecraft)
            })
        }
        return NativeCore.upsertAccountV3(json)
    }

    private fun skinFileFor(account: AccountModel): File {
        val key = sanitizeKey(account.profileId.ifBlank { account.profileName.ifBlank { "player" } })
        return File(storage.skinsDir, "$key.png")
    }

    private fun sanitizeKey(raw: String): String {
        return raw.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "player" }
    }

    private fun normalizeVariant(variant: String): String {
        return if (variant.equals("SLIM", ignoreCase = true)) "SLIM" else "CLASSIC"
    }

    private fun parseMcVersion(ver: String): Triple<Int, Int, Int> {
        val nums = Regex("\\d+").findAll(ver).mapNotNull { it.value.toIntOrNull() }.toList()
        return Triple(nums.getOrElse(0) { 1 }, nums.getOrElse(1) { 0 }, nums.getOrElse(2) { 0 })
    }

    private fun upgradeToHttps(url: String): String {
        return url.replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "https://")
    }

    private fun fetchUuidJson(clean: String): Result<String>? {
        val urls = listOf(
            "https://api.mojang.com/users/profiles/minecraft/$clean",
            "https://api.minecraftservices.com/minecraft/profile/lookup/name/$clean"
        )
        var lastError: Throwable? = null
        var sawNotFound = false
        for (url in urls) {
            val resp = fetchText(url)
            if (resp.isSuccess) {
                val body = resp.getOrNull().orEmpty()
                if (body.isBlank()) {
                    sawNotFound = true
                    continue
                }
                val uuid = runCatching { JSONObject(body).optString("id") }.getOrDefault("")
                if (uuid.isNotBlank()) return Result.success(uuid)
                sawNotFound = true
            } else {
                val err = resp.exceptionOrNull()
                if (err is HttpNotFoundException) {
                    sawNotFound = true
                } else {
                    lastError = err
                }
            }
        }
        return if (lastError != null && !sawNotFound) Result.failure(lastError) else null
    }

    private class HttpNotFoundException(code: Int) : IllegalStateException("HTTP $code")

    private fun fetchText(url: String): Result<String> {
        val req = Request.Builder().url(upgradeToHttps(url)).get().build()
        return runCatching {
            HttpClient.client.newCall(req).execute().use { resp ->
                if (resp.code == 404 || resp.code == 204) throw HttpNotFoundException(resp.code)
                if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                resp.body?.string().orEmpty()
            }
        }
    }

    private fun fetchBytes(url: String): Result<ByteArray> {
        val req = Request.Builder().url(upgradeToHttps(url)).get().build()
        return runCatching {
            HttpClient.client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                val bytes = resp.body?.bytes()
                if (bytes == null || bytes.isEmpty()) throw IllegalStateException("Empty response")
                bytes
            }
        }
    }
}
