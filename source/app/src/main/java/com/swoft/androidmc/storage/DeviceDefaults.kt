package com.swoft.androidmc.storage

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.swoft.androidmc.BuildConfig
import java.util.Locale
import kotlin.math.ceil

data class SpoofDeviceConfig(
    val model: String,
    val ramGb: Int
)

data class SpoofDevicePreset(
    val id: String,
    val model: String,
    val ramGb: Int,
    val chip: String
)

object DeviceDefaults {
    const val DEFAULT_JVM_ARGS = "-XX:+UseG1GC -XX:+UnlockExperimentalVMOptions"
    private const val PREFS_NAME = "tensormc_dev_spoof"
    private const val KEY_ENABLED = "spoof_enabled"
    private const val KEY_MODEL = "spoof_model"
    private const val KEY_RAM_GB = "spoof_ram_gb"

    val isDevBuild: Boolean
        get() = BuildConfig.DEBUG || BuildConfig.APPLICATION_ID.endsWith(".devel")

    val PIXEL_PRESETS: List<SpoofDevicePreset> = listOf(
        SpoofDevicePreset("pixel_11_pro_xl", "Pixel 11 Pro XL", 12, "Tensor G6"),
        SpoofDevicePreset("pixel_11_pro_fold", "Pixel 11 Pro Fold", 12, "Tensor G6"),
        SpoofDevicePreset("pixel_11_pro", "Pixel 11 Pro", 12, "Tensor G6"),
        SpoofDevicePreset("pixel_11", "Pixel 11", 12, "Tensor G6"),
        SpoofDevicePreset("pixel_10_pro_xl", "Pixel 10 Pro XL", 16, "Tensor G5"),
        SpoofDevicePreset("pixel_10_pro_fold", "Pixel 10 Pro Fold", 16, "Tensor G5"),
        SpoofDevicePreset("pixel_10_pro", "Pixel 10 Pro", 16, "Tensor G5"),
        SpoofDevicePreset("pixel_10", "Pixel 10", 12, "Tensor G5"),
        SpoofDevicePreset("pixel_10a", "Pixel 10a", 8, "Tensor G5"),
        SpoofDevicePreset("pixel_9_pro_xl", "Pixel 9 Pro XL", 16, "Tensor G4"),
        SpoofDevicePreset("pixel_9_pro_fold", "Pixel 9 Pro Fold", 16, "Tensor G4"),
        SpoofDevicePreset("pixel_9_pro", "Pixel 9 Pro", 16, "Tensor G4"),
        SpoofDevicePreset("pixel_9", "Pixel 9", 12, "Tensor G4"),
        SpoofDevicePreset("pixel_9a", "Pixel 9a", 8, "Tensor G4"),
        SpoofDevicePreset("pixel_8_pro", "Pixel 8 Pro", 12, "Tensor G3"),
        SpoofDevicePreset("pixel_8", "Pixel 8", 8, "Tensor G3"),
        SpoofDevicePreset("pixel_8a", "Pixel 8a", 8, "Tensor G3"),
        SpoofDevicePreset("pixel_7_pro", "Pixel 7 Pro", 12, "Tensor G2"),
        SpoofDevicePreset("pixel_7", "Pixel 7", 8, "Tensor G2"),
        SpoofDevicePreset("pixel_7a", "Pixel 7a", 8, "Tensor G2"),
        SpoofDevicePreset("pixel_fold", "Pixel Fold", 12, "Tensor G2"),
        SpoofDevicePreset("pixel_tablet", "Pixel Tablet", 8, "Tensor G2"),
        SpoofDevicePreset("pixel_6_pro", "Pixel 6 Pro", 12, "Tensor G1"),
        SpoofDevicePreset("pixel_6", "Pixel 6", 8, "Tensor G1"),
        SpoofDevicePreset("pixel_6a", "Pixel 6a", 6, "Tensor G1")
    )

    fun hasPixelGlow(rawModel: String): Boolean {
        return rawModel.lowercase(Locale.US).contains("pixel 11 pro")
    }

    fun getSpoofConfig(context: Context): SpoofDeviceConfig? {
        if (!isDevBuild) return null
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_ENABLED, false)) return null
        val model = prefs.getString(KEY_MODEL, "").orEmpty().trim()
        val ramGb = prefs.getInt(KEY_RAM_GB, 0)
        if (model.isBlank() && ramGb <= 0) return null
        return SpoofDeviceConfig(model = model, ramGb = ramGb)
    }

    fun setSpoofConfig(context: Context, model: String, ramGb: Int) {
        if (!isDevBuild) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_ENABLED, true)
            .putString(KEY_MODEL, model.trim())
            .putInt(KEY_RAM_GB, ramGb.coerceAtLeast(0))
            .apply()
    }

    fun clearSpoofConfig(context: Context) {
        if (!isDevBuild) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().apply()
    }

    fun totalDeviceRamBytes(context: Context): Long {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 0L
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        return mi.totalMem
    }

    fun effectiveDeviceModel(context: Context): String {
        val spoof = getSpoofConfig(context)
        if (spoof != null && spoof.model.isNotBlank()) return spoof.model
        return Build.MODEL.orEmpty().ifBlank { "Android device" }
    }

    fun effectiveRamBytes(context: Context): Long {
        val spoof = getSpoofConfig(context)
        if (spoof != null && spoof.ramGb > 0) {
            return spoof.ramGb.toLong() * 1024L * 1024L * 1024L
        }
        return totalDeviceRamBytes(context)
    }

    fun formatPhysicalRamGb(context: Context): String {
        val spoof = getSpoofConfig(context)
        if (spoof != null && spoof.ramGb > 0) return "${spoof.ramGb} GB"
        val bytes = totalDeviceRamBytes(context)
        if (bytes <= 0L) return ""
        val rawGiB = bytes / (1024.0 * 1024.0 * 1024.0)
        val tiers = intArrayOf(1, 2, 3, 4, 6, 8, 12, 16, 24, 32, 48, 64)
        val gb = tiers.firstOrNull { rawGiB <= it + 0.05 } ?: ceil(rawGiB).toInt()
        return "$gb GB"
    }

    fun recommendedRamMbFor(rawModel: String, totalGb: Double): Pair<Int, Int> {
        val model = rawModel.lowercase(Locale.US).trim()
        val maxMb = when {
            model.contains("pixel 11 pro") || model.contains("pixel 10 pro") || model.contains("pixel 9 pro") -> 4096
            model.contains("pixel 11") || model.contains("pixel 10") || model.contains("pixel 9") ||
                model.contains("pixel 8 pro") || model.contains("pixel 7 pro") -> {
                if (totalGb >= 10.5) 4096 else 2048
            }
            model.contains("pixel 6a") || model.contains("pixel 5a") || model.contains("pixel 4a") -> 1024
            model.contains("pixel 8") || model.contains("pixel 7") ||
                model.contains("pixel 6 pro") || model.contains("pixel 6") -> 2048
            totalGb >= 10.5 -> 4096
            totalGb >= 6.8 -> 2048
            else -> 1024
        }
        return 512 to maxMb
    }

    fun recommendedRamMb(context: Context): Pair<Int, Int> {
        val model = effectiveDeviceModel(context)
        val totalGb = effectiveRamBytes(context) / (1024.0 * 1024.0 * 1024.0)
        return recommendedRamMbFor(model, totalGb)
    }
}
