package com.swoft.androidmc.ui

import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.swoft.androidmc.BuildConfig
import com.swoft.androidmc.FeatureFlags
import com.swoft.androidmc.R
import com.swoft.androidmc.nativebridge.AccountModel
import com.swoft.androidmc.nativebridge.JreInspectionModel
import com.swoft.androidmc.storage.DeviceDefaults
import kotlin.math.roundToInt

private data class ContributionEntry(
    val name: String,
    val author: String,
    val license: String,
    val role: String
)

private data class ContributionSection(
    val title: String,
    val entries: List<ContributionEntry>
)

private val CONTRIBUTION_SECTIONS = buildList {
    add(
        ContributionSection(
            title = "Proprietary & Platform Sources",
            entries = listOf(
                ContributionEntry(
                    name = "Minecraft: Java Edition",
                    author = "Mojang Studios / Microsoft",
                    license = "Proprietary",
                    role = "Official client binaries, version metadata (piston-meta.mojang.com), libraries (libraries.minecraft.net), game assets (resources.download.minecraft.net), and public profile/skin APIs (api.mojang.com, api.minecraftservices.com, sessionserver.mojang.com)."
                ),
                ContributionEntry(
                    name = "Android SDK, NDK, AndroidX & Jetpack Compose",
                    author = "Google / Android Open Source Project",
                    license = "Apache-2.0 / Android SDK License",
                    role = "Android platform APIs (including ADPF performance hints and GameManager), AndroidX Core/Lifecycle/Activity Compose, Jetpack Compose, Material Design 3, and ARM64 NDK C++ runtime (libc++_shared)."
                ),
                ContributionEntry(
                    name = "Vulkan API & Device GPU Drivers",
                    author = "Khronos Group / Imagination Technologies & Hardware Vendors",
                    license = "Apache-2.0 / Vendor Proprietary",
                    role = "Vulkan API specification and on-device GPU graphics drivers (PowerVR / Mali / Adreno) accessed via libvulkan_shim.so."
                )
            )
        )
    )
    add(
        ContributionSection(
            title = "Launcher & Runtime Projects",
            entries = buildList {
                add(
                    ContributionEntry(
                        name = "MultiMC",
                        author = "MultiMC Contributors",
                        license = "Apache-2.0",
                        role = "Instance layout, pack component profile format, and launcher architecture reference."
                    )
                )
                add(
                    ContributionEntry(
                        name = "PojavLauncher (Archived Upstream)",
                        author = "PojavLauncherTeam",
                        license = "LGPL-3.0",
                        role = "Historical upstream reference for Android JVM execution patterns, LWJGL 2-to-3 bridge (lwjgl-lwjglx), Caciocavallo integration (cacio-androidnw.jar, ResConfHack.jar), and ARM64 packaging."
                    )
                )
                add(
                    ContributionEntry(
                        name = "EclipseJRE & OpenJDK",
                        author = "SouhardyaMaybe / OpenJDK Community",
                        license = "GPL-2.0 with Classpath Exception",
                        role = "Android arm64-v8a HotSpot JRE archives (Java 8, 17, 21, and 25) downloaded from github.com/SouhardyaMaybe/EclipseJRE."
                    )
                )
                add(
                    ContributionEntry(
                        name = "Caciocavallo",
                        author = "OpenJDK / Roman Kennke & Mario Torre",
                        license = "GPL-2.0 with Classpath Exception",
                        role = "Portable AWT peer toolkit (cacio-shared.jar, cacio-androidnw.jar) enabling pre-1.6 Minecraft releases (1.0 – 1.5.2) on Android."
                    )
                )
                add(
                    ContributionEntry(
                        name = "Fabric Loader & Meta API",
                        author = "FabricMC",
                        license = "Apache-2.0",
                        role = "Experimental mod loader metadata (meta.fabricmc.net/v2) and runtime for supported Minecraft versions (1.14+)."
                    )
                )
                if (FeatureFlags.MODPACKS_ENABLED) {
                    add(
                        ContributionEntry(
                            name = "Modrinth API",
                            author = "Rinth / Modrinth",
                            license = "Modrinth Terms / MIT",
                            role = "Modpack search, version lookup, and .mrpack downloads (api.modrinth.com/v2)."
                        )
                    )
                }
            }
        )
    )
    add(
        ContributionSection(
            title = "Graphics, Shader & Audio Libraries",
            entries = listOf(
                ContributionEntry(
                    name = "MobileGlues (Modified Fork)",
                    author = "MobileGL-Dev / Swung0x48 & Contributors",
                    license = "LGPL-2.1",
                    role = "Forked and 16 KB-built OpenGL 4.0-on-GLES translation layer (libmobileglues.so) for Minecraft 1.17+, with TensorMC compiler flag and glGetError optimizations (github.com/MobileGL-Dev/MobileGlues, base e341beb)."
                ),
                ContributionEntry(
                    name = "GL4ES (Modified Fork)",
                    author = "ptitSeb & Contributors",
                    license = "MIT",
                    role = "Forked and 16 KB-built OpenGL 2.1-to-GLES 2.0 translation library (libgl4es_114.so) for legacy Minecraft 1.0 – 1.16.5, with LIBGL_RECYCLEFBO crash fixes (github.com/ptitSeb/gl4es, base afa2a34)."
                ),
                ContributionEntry(
                    name = "LWJGL 3",
                    author = "Lightweight Java Game Library Contributors",
                    license = "BSD-3-Clause",
                    role = "Prebuilt native bindings for OpenGL, STB, TinyFD, and VMA (LWJGL 3.3.3 & 3.4.x) bundled for Minecraft."
                ),
                ContributionEntry(
                    name = "GLFW & SDL3 APIs",
                    author = "GLFW Contributors / Simple DirectMedia Layer Team",
                    license = "Zlib",
                    role = "Windowing, surface, clipboard, and input API specifications implemented by TensorMC's in-tree Android bridges (libglfw.so, libSDL3.so)."
                ),
                ContributionEntry(
                    name = "OpenAL Soft",
                    author = "Chris Robinson & Contributors",
                    license = "LGPL-2.0+",
                    role = "Cross-platform 3D positional audio engine (libopenal.so)."
                ),
                ContributionEntry(
                    name = "Shaderc & SPIRV-Tools",
                    author = "Google / Khronos Group",
                    license = "Apache-2.0",
                    role = "GLSL-to-SPIR-V shader compilation (libshaderc.so) paired with TensorMC's in-tree libspirv_tools_shim.so."
                ),
                ContributionEntry(
                    name = "SPIRV-Cross",
                    author = "Khronos Group",
                    license = "Apache-2.0 / MIT",
                    role = "SPIR-V shader reflection and cross-compilation (libspirv-cross.so)."
                ),
                ContributionEntry(
                    name = "FreeType",
                    author = "The FreeType Project",
                    license = "FreeType License (FTL) / GPL-2.0",
                    role = "TrueType and OpenType font rendering library (libfreetype.so)."
                )
            )
        )
    )
    add(
        ContributionSection(
            title = "Core, Compression & App Libraries",
            entries = listOf(
                ContributionEntry(
                    name = "Java Native Access (JNA)",
                    author = "JNA Contributors",
                    license = "Apache-2.0 / LGPL-2.1+",
                    role = "Native library dispatch bridge (libjnidispatch.so)."
                ),
                ContributionEntry(
                    name = "XZ Embedded",
                    author = "Lasse Collin & Igor Pavlov",
                    license = "0BSD (Public Domain)",
                    role = "Vendored .tar.xz decompression for Android JRE archives (app/src/main/cpp/third_party/xz-embedded)."
                ),
                ContributionEntry(
                    name = "zlib",
                    author = "Jean-loup Gailly & Mark Adler",
                    license = "Zlib",
                    role = "System ZIP and DEFLATE archive compression/decompression."
                ),
                ContributionEntry(
                    name = "Kotlin & kotlinx.coroutines",
                    author = "JetBrains",
                    license = "Apache-2.0",
                    role = "Application programming language and structured concurrency (1.9.0)."
                ),
                ContributionEntry(
                    name = "OkHttp",
                    author = "Square",
                    license = "Apache-2.0",
                    role = "HTTP/2 client (4.12.0) for metadata, assets, skins, Fabric profiles, and JRE downloads."
                )
            )
        )
    )
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp)
        )
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            content()
        }
    }
}

@Composable
private fun PixelCategoryRow(
    icon: ImageVector,
    containerColor: Color,
    iconTint: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(containerColor)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(22.dp)
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun InfoDetailRow(
    label: String,
    value: String,
    monospace: Boolean = false
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            fontWeight = FontWeight.Medium
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    dataRootPath: String,
    instancesDirPath: String,
    isCustomInstancesDir: Boolean,
    globalSettings: Map<String, String>,
    jreInspection: JreInspectionModel,
    jreSlots: Map<Int, JreInspectionModel>,
    storageBreakdown: StorageBreakdown,
    activeCategory: String?,
    onSelectCategory: (String?) -> Unit,
    activeAccount: AccountModel? = null,
    skinVersion: Long = 0L,
    renderSkinAvatar: (String) -> Bitmap? = { null },
    accountSettingsContent: @Composable () -> Unit = {},
    onSave: (Int, Int, String, String, String, Int, Int, String) -> Unit,
    onDownloadAndroidJre: (Int) -> Unit,
    onImportJreRequest: () -> Unit,
    onPickInstancesDirRequest: () -> Unit,
    onResetInstancesDir: () -> Unit,
    showConsoleTab: Boolean = true,
    onToggleShowConsoleTab: (Boolean) -> Unit = {},
    onReplayInitialSetup: () -> Unit = {}
) {
    val context = LocalContext.current
    var spoofRevision by remember { mutableIntStateOf(0) }
    val spoofConfig = remember(spoofRevision) { DeviceDefaults.getSpoofConfig(context) }
    val (recMinMem, recMaxMem) = remember(spoofRevision) { DeviceDefaults.recommendedRamMb(context) }

    var minMem by remember(globalSettings) {
        mutableIntStateOf(globalSettings["MinMemAlloc"]?.toIntOrNull() ?: recMinMem)
    }
    var maxMem by remember(globalSettings) {
        mutableIntStateOf(globalSettings["MaxMemAlloc"]?.toIntOrNull() ?: recMaxMem)
    }
    var jvmArgs by remember(globalSettings) {
        mutableStateOf(globalSettings["JvmArgs"].orEmpty())
    }
    var renderer by remember(globalSettings) {
        val raw = globalSettings["Renderer"].orEmpty()
        val normalized = when (raw) {
            "mobileglues", "gl4es", "auto" -> raw
            else -> "auto"
        }
        mutableStateOf(normalized)
    }
    var jrePath by remember(globalSettings) {
        mutableStateOf(globalSettings["DefaultJrePath"].orEmpty())
    }
    var resolutionScale by remember(globalSettings) {
        val raw = globalSettings["ResolutionScale"]?.toIntOrNull() ?: 100
        mutableIntStateOf(
            when {
                raw <= 62 -> 50
                raw <= 87 -> 75
                else -> 100
            }
        )
    }
    var hudOpacity by remember(globalSettings) {
        mutableIntStateOf((globalSettings["HudOpacity"]?.toIntOrNull() ?: 100).coerceIn(30, 100))
    }
    var framePacing by remember(globalSettings) {
        val raw = globalSettings["FramePacing"].orEmpty()
        mutableStateOf(
            when (raw) {
                "display", "60", "uncapped" -> raw
                else -> if (globalSettings["UncappedFps"] == "1") "uncapped" else "display"
            }
        )
    }

    var graphicsBackendUnlocked by remember { mutableStateOf(false) }
    var jvmArgsUnlocked by remember { mutableStateOf(false) }
    var showJvmWarning by remember { mutableStateOf(false) }
    var showContributions by remember { mutableStateOf(false) }

    val deviceModel = remember(spoofRevision) { DeviceDefaults.effectiveDeviceModel(context) }
    val deviceRam = remember(spoofRevision) { DeviceDefaults.formatPhysicalRamGb(context) }
    val androidVersionLabel = remember {
        "Android ${Build.VERSION.RELEASE.orEmpty()}"
    }
    var customSpoofModel by remember(spoofRevision) {
        mutableStateOf(spoofConfig?.model ?: "")
    }
    var customSpoofRamGb by remember(spoofRevision) {
        mutableIntStateOf(spoofConfig?.ramGb?.takeIf { it > 0 } ?: 8)
    }

    BackHandler(enabled = activeCategory != null) {
        onSelectCategory(null)
    }

    val scaleStep = when (resolutionScale) {
        50 -> 0
        75 -> 1
        else -> 2
    }
    val scaleLabel = when (resolutionScale) {
        50 -> "50% (Battery)"
        75 -> "75% (Balanced)"
        else -> "100% (Performance)"
    }
    val pacingLabel = when (framePacing) {
        "60" -> "60 FPS"
        "uncapped" -> "Uncapped"
        else -> "Display Hz"
    }
    val backendLabel = when (renderer) {
        "mobileglues" -> "MobileGlues"
        "gl4es" -> "GL4ES"
        else -> "Auto"
    }

    fun persist(
        newMin: Int = minMem,
        newMax: Int = maxMem,
        newArgs: String = jvmArgs,
        newRenderer: String = renderer,
        newJre: String = jrePath.trim(),
        newScale: Int = resolutionScale,
        newOpacity: Int = hudOpacity,
        newFramePacing: String = framePacing
    ) {
        onSave(newMin, newMax, newArgs, newRenderer, newJre, newScale, newOpacity, newFramePacing)
    }

    AnimatedContent(
        targetState = activeCategory,
        transitionSpec = { fadeIn(tween(170)) togetherWith fadeOut(tween(110)) },
        label = "settings_category"
    ) { category ->
        when (category) {
            null -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectCategory("account") }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                ProfileAvatar(
                                    account = activeAccount,
                                    skinVersion = skinVersion,
                                    renderSkinAvatar = renderSkinAvatar,
                                    size = 44.dp,
                                    showRing = activeAccount != null
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = activeAccount?.profileName?.takeIf { it.isNotBlank() }
                                            ?: "Account Settings",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (activeAccount != null) {
                                            "Account Settings, Profile & skin"
                                        } else {
                                            "Sign in or add a profile"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    item {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                PixelCategoryRow(
                                    icon = AppIcons.Tune,
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    title = "Display & performance",
                                    subtitle = "$resolutionScale% resolution, $pacingLabel, $hudOpacity% HUD",
                                    onClick = { onSelectCategory("display") }
                                )
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                    modifier = Modifier.padding(start = 76.dp, end = 16.dp)
                                )
                                PixelCategoryRow(
                                    icon = AppIcons.Memory,
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    title = "Memory & storage",
                                    subtitle = "$minMem – $maxMem MB RAM, ${formatByteSize(storageBreakdown.totalBytes)} used",
                                    onClick = { onSelectCategory("memory") }
                                )
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                    modifier = Modifier.padding(start = 76.dp, end = 16.dp)
                                )
                                PixelCategoryRow(
                                    icon = AppIcons.Terminal,
                                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                    iconTint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    title = "Java runtimes",
                                    subtitle = if (jreSlots.isNotEmpty()) {
                                        "${jreSlots.size} installed, Auto-selected per version"
                                    } else {
                                        "Downloads automatically on launch"
                                    },
                                    onClick = { onSelectCategory("java") }
                                )
                            }
                        }
                    }

                    item {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                PixelCategoryRow(
                                    icon = Icons.Default.Settings,
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    title = "Advanced",
                                    subtitle = "$backendLabel backend, JVM args, Console",
                                    onClick = { onSelectCategory("advanced") }
                                )
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                    modifier = Modifier.padding(start = 76.dp, end = 16.dp)
                                )
                                PixelCategoryRow(
                                    icon = AppIcons.Smartphone,
                                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f),
                                    iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    title = "Device info & about",
                                    subtitle = listOfNotNull(
                                        deviceModel,
                                        deviceRam.ifBlank { null }?.let { "$it RAM" },
                                        "v${BuildConfig.VERSION_NAME}"
                                    ).joinToString(", "),
                                    onClick = { onSelectCategory("device") }
                                )
                            }
                        }
                    }

                    if (DeviceDefaults.isDevBuild) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                PixelCategoryRow(
                                    icon = Icons.Default.Build,
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    iconTint = MaterialTheme.colorScheme.onErrorContainer,
                                    title = "Developer Options",
                                    subtitle = if (spoofConfig != null) {
                                        val parts = listOfNotNull(
                                            spoofConfig.model.ifBlank { null },
                                            spoofConfig.ramGb.takeIf { it > 0 }?.let { "$it GB" }
                                        ).joinToString(", ")
                                        "Spoofing: $parts"
                                    } else {
                                        "Spoof device, Replay setup"
                                    },
                                    onClick = { onSelectCategory("developer") }
                                )
                            }
                        }
                    }

                    item { Spacer(modifier = Modifier.padding(bottom = 8.dp)) }
                }
            }

            "account" -> {
                accountSettingsContent()
            }

            "display" -> {
                val phoneSmoking = resolutionScale == 100 && framePacing == "uncapped"
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    item {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Skin3DSetupMascot(
                                skinResId = R.drawable.setup_mascot_skin,
                                slim = activeAccount?.skinVariant.equals("SLIM", ignoreCase = true),
                                mode = SkinMascotMode.SIT_PHONE,
                                jumpTrigger = 0,
                                phoneSmoking = phoneSmoking,
                                deviceModel = deviceModel,
                                skinPath = activeAccount?.skinUrl.orEmpty(),
                                skinVersion = skinVersion,
                                modifier = Modifier
                                    .width(168.dp)
                                    .height(186.dp)
                            )
                        }
                    }

                    item {
                        SettingsSection(title = "Rendering") {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "Resolution scale: $scaleLabel",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Slider(
                                        value = scaleStep.toFloat(),
                                        onValueChange = { v ->
                                            resolutionScale = when (v.roundToInt()) {
                                                0 -> 50
                                                1 -> 75
                                                else -> 100
                                            }
                                        },
                                        onValueChangeFinished = { persist(newScale = resolutionScale) },
                                        valueRange = 0f..2f,
                                        steps = 1
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        listOf(50 to "50%", 75 to "75%", 100 to "100%").forEach { (pct, label) ->
                                            val selected = resolutionScale == pct
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                                color = if (selected) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.clickable {
                                                    resolutionScale = pct
                                                    persist(newScale = pct)
                                                }
                                            )
                                        }
                                    }
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "Frame pacing",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf(
                                            "display" to "Display Hz",
                                            "60" to "60 FPS",
                                            "uncapped" to "Uncapped"
                                        ).forEach { (id, label) ->
                                            val selected = framePacing == id
                                            FilterChip(
                                                selected = selected,
                                                onClick = {
                                                    framePacing = id
                                                    persist(newFramePacing = id)
                                                },
                                                label = { Text(label) },
                                                leadingIcon = if (selected) {
                                                    { Icon(Icons.Default.Check, contentDescription = null) }
                                                } else null
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        SettingsSection(title = "Interface") {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "Touch controls opacity: ${hudOpacity}%",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Slider(
                                        value = hudOpacity.toFloat(),
                                        onValueChange = { v ->
                                            hudOpacity = ((v / 5f).roundToInt() * 5).coerceIn(30, 100)
                                        },
                                        onValueChangeFinished = { persist(newOpacity = hudOpacity) },
                                        valueRange = 30f..100f
                                    )
                                }
                            }
                        }
                    }

                    item { Spacer(modifier = Modifier.padding(bottom = 8.dp)) }
                }
            }

            "memory" -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    item {
                        SettingsSection(title = "Memory allocation") {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Minimum RAM: ${minMem} MB",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Slider(
                                    value = minMem.toFloat(),
                                    onValueChange = {
                                        minMem = (it / 256f).roundToInt() * 256
                                        if (minMem > maxMem) maxMem = minMem
                                    },
                                    onValueChangeFinished = { persist() },
                                    valueRange = 256f..4096f
                                )
                                Text(
                                    text = "Maximum RAM: ${maxMem} MB",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Slider(
                                    value = maxMem.toFloat(),
                                    onValueChange = {
                                        maxMem = (it / 256f).roundToInt() * 256
                                        if (maxMem < minMem) minMem = maxMem
                                    },
                                    onValueChangeFinished = { persist() },
                                    valueRange = 512f..8192f
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Recommended for $deviceModel: $recMinMem – $recMaxMem MB",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                                    )
                                    TextButton(
                                        onClick = {
                                            minMem = recMinMem
                                            maxMem = recMaxMem
                                            persist(newMin = recMinMem, newMax = recMaxMem)
                                        }
                                    ) {
                                        Text("Reset")
                                    }
                                }
                            }
                        }
                    }

                    item {
                        SettingsSection(title = "Instances folder") {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = if (isCustomInstancesDir) "Custom location" else "Default app storage",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = instancesDirPath.ifBlank { dataRootPath },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Choose any folder on your device to store Minecraft instances, worlds, and mods.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilledTonalButton(
                                        onClick = onPickInstancesDirRequest,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(AppIcons.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Choose folder")
                                    }
                                    if (isCustomInstancesDir) {
                                        OutlinedButton(onClick = onResetInstancesDir) {
                                            Text("Reset")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        SettingsSection(title = "Storage") {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                val totalDev = storageBreakdown.deviceTotalBytes
                                val availDev = storageBreakdown.deviceAvailableBytes
                                val appUsed = storageBreakdown.totalBytes
                                val usedFraction = if (totalDev > 0L) {
                                    ((totalDev - availDev).coerceAtLeast(0L).toFloat() / totalDev.toFloat()).coerceIn(0f, 1f)
                                } else 0f
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Bottom
                                ) {
                                    Column {
                                        Text(
                                            text = "Used by TensorMC",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = formatByteSize(appUsed),
                                            style = MaterialTheme.typography.headlineSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    if (totalDev > 0L) {
                                        Text(
                                            text = "${formatByteSize(availDev)} free of ${formatByteSize(totalDev)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (totalDev > 0L) {
                                    LinearProgressIndicator(
                                        progress = { usedFraction },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(8.dp)
                                            .clip(CircleShape)
                                    )
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                                Text(
                                    text = "Instances: ${formatByteSize(storageBreakdown.instancesBytes)}, Shared: ${formatByteSize(storageBreakdown.sharedBytes)}, Java: ${formatByteSize(storageBreakdown.jresBytes)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (totalDev > 0L) {
                                    Text(
                                        text = "Available on device: ${formatByteSize(availDev)}, Total device storage: ${formatByteSize(totalDev)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    item { Spacer(modifier = Modifier.padding(bottom = 8.dp)) }
                }
            }

            "java" -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    item {
                        SettingsSection(title = "Installed runtimes") {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = if (jreSlots.isNotEmpty()) {
                                        "Auto-selected per Minecraft version (${jreSlots.size} installed)"
                                    } else {
                                        jreInspection.error.ifBlank { "Downloads automatically on launch" }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                val slotSpecs = listOf(
                                    Triple(25, "JRE 25", "MC 26.1 – 26.4+"),
                                    Triple(21, "JRE 21", "MC 1.20.5 – 1.21.11"),
                                    Triple(17, "JRE 17", "MC 1.17 – 1.20.4"),
                                    Triple(8, "JRE 8", "Legacy MC 1.0 – 1.16.5")
                                )
                                slotSpecs.forEach { (major, title, range) ->
                                    val info = jreSlots[major]
                                    val installed = info?.valid == true
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                                if (installed) {
                                                    Icon(
                                                        Icons.Default.CheckCircle,
                                                        contentDescription = "Installed",
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }
                                            Text(
                                                text = if (installed) {
                                                    "$range, v${info?.javaVersion.orEmpty().ifBlank { major.toString() }}"
                                                } else {
                                                    "$range, Not installed"
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (installed) {
                                            OutlinedButton(onClick = { onDownloadAndroidJre(major) }) {
                                                Text("Reinstall")
                                            }
                                        } else {
                                            Button(onClick = { onDownloadAndroidJre(major) }) {
                                                Icon(AppIcons.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Install")
                                            }
                                        }
                                    }
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                TextButton(
                                    onClick = onImportJreRequest,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(AppIcons.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Import local JRE (.tar.xz / .zip / .apk)")
                                }
                            }
                        }
                    }

                    item {
                        SettingsSection(title = "Fallback Java directory") {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = jrePath,
                                    onValueChange = { jrePath = it },
                                    label = { Text("Fallback Java directory") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                FilledTonalButton(
                                    onClick = { persist() },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(AppIcons.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Save Java directory")
                                }
                            }
                        }
                    }

                    item { Spacer(modifier = Modifier.padding(bottom = 8.dp)) }
                }
            }

            "advanced" -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    item {
                        SettingsSection(title = "Graphics backend") {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                        Text(
                                            text = "Unlock manual override",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = "Auto is recommended. Enable to switch backends manually.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = graphicsBackendUnlocked,
                                        onCheckedChange = { graphicsBackendUnlocked = it }
                                    )
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(
                                        "auto" to "Auto",
                                        "mobileglues" to "MobileGlues",
                                        "gl4es" to "GL4ES"
                                    ).forEach { (id, label) ->
                                        val selected = renderer == id
                                        FilterChip(
                                            selected = selected,
                                            enabled = graphicsBackendUnlocked,
                                            onClick = {
                                                renderer = id
                                                persist(newRenderer = id)
                                            },
                                            label = { Text(label) },
                                            leadingIcon = if (selected) {
                                                { Icon(Icons.Default.Check, contentDescription = null) }
                                            } else null
                                        )
                                    }
                                }
                                Text(
                                    text = "Auto uses MobileGlues for 1.17+ and GL4ES for 1.16.5 and older.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    item {
                        SettingsSection(title = "Global JVM arguments") {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = jvmArgs,
                                    onValueChange = { if (jvmArgsUnlocked) jvmArgs = it },
                                    readOnly = !jvmArgsUnlocked,
                                    enabled = jvmArgsUnlocked,
                                    label = { Text("Global JVM arguments") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (!jvmArgsUnlocked) {
                                    Text(
                                        text = "JVM is locked",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    OutlinedButton(
                                        onClick = { showJvmWarning = true },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Edit JVM arguments")
                                    }
                                } else {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilledTonalButton(
                                            onClick = {
                                                persist()
                                                jvmArgsUnlocked = false
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(AppIcons.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Save")
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                jvmArgs = DeviceDefaults.DEFAULT_JVM_ARGS
                                            }
                                        ) {
                                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Default")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        SettingsSection(title = "Console") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                    Text(
                                        text = "Show Console tab",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = "Show or hide the Console tab in navigation",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = showConsoleTab,
                                    onCheckedChange = onToggleShowConsoleTab
                                )
                            }
                        }
                    }

                    item { Spacer(modifier = Modifier.padding(bottom = 8.dp)) }
                }
            }

            "device" -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(width = 104.dp, height = 148.dp)
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                ) {
                                    PixelPhone3DPreview(
                                        deviceModel = deviceModel,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = deviceModel,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = androidVersionLabel,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (deviceRam.isNotBlank()) {
                                        Text(
                                            text = "$deviceRam RAM",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "TensorMC v${BuildConfig.VERSION_NAME}",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }

                    item {
                        SettingsSection(title = "Storage") {
                            Column {
                                InfoDetailRow("Used by TensorMC", formatByteSize(storageBreakdown.totalBytes))
                                if (storageBreakdown.deviceTotalBytes > 0L) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                        modifier = Modifier.padding(horizontal = 16.dp)
                                    )
                                    InfoDetailRow(
                                        "Device storage",
                                        "${formatByteSize(storageBreakdown.deviceAvailableBytes)} available of ${formatByteSize(storageBreakdown.deviceTotalBytes)}"
                                    )
                                }
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                                InfoDetailRow("Instances folder", instancesDirPath.ifBlank { dataRootPath }, monospace = true)
                            }
                        }
                    }

                    item {
                        SettingsSection(title = "About") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showContributions = true }
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Icon(
                                    Icons.Default.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Contributions & licenses",
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = "Open-source credits & dependencies",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    item { Spacer(modifier = Modifier.padding(bottom = 8.dp)) }
                }
            }

            "developer" -> {
                if (DeviceDefaults.isDevBuild) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        item {
                            SettingsSection(title = "Initial setup") {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Launch the first-time welcome and setup flow without clearing app storage.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    FilledTonalButton(
                                        onClick = onReplayInitialSetup,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Open initial setup")
                                    }
                                }
                            }
                        }

                        item {
                            SettingsSection(title = "Active device") {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = if (spoofConfig != null) "Spoofing active" else "Using real device",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (spoofConfig != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = listOfNotNull(
                                            deviceModel,
                                            deviceRam.ifBlank { null }?.let { "$it RAM" }
                                        ).joinToString(", "),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Recommended RAM defaults: $recMinMem – $recMaxMem MB",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilledTonalButton(
                                            onClick = {
                                                minMem = recMinMem
                                                maxMem = recMaxMem
                                                persist(newMin = recMinMem, newMax = recMaxMem)
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("Apply RAM defaults")
                                        }
                                        if (spoofConfig != null) {
                                            OutlinedButton(
                                                onClick = {
                                                    DeviceDefaults.clearSpoofConfig(context)
                                                    spoofRevision += 1
                                                }
                                            ) {
                                                Text("Reset")
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            SettingsSection(title = "Pixel presets") {
                                Column {
                                    DeviceDefaults.PIXEL_PRESETS.forEachIndexed { index, preset ->
                                        val isSelected = spoofConfig != null &&
                                            spoofConfig.model.equals(preset.model, ignoreCase = true) &&
                                            spoofConfig.ramGb == preset.ramGb
                                        val (pMin, pMax) = DeviceDefaults.recommendedRamMbFor(
                                            preset.model,
                                            preset.ramGb.toDouble()
                                        )
                                        if (index > 0) {
                                            HorizontalDivider(
                                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                                modifier = Modifier.padding(horizontal = 16.dp)
                                            )
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    DeviceDefaults.setSpoofConfig(context, preset.model, preset.ramGb)
                                                    spoofRevision += 1
                                                }
                                                .padding(horizontal = 16.dp, vertical = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = preset.model,
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    text = buildString {
                                                        append("${preset.chip}, ${preset.ramGb} GB RAM")
                                                        if (DeviceDefaults.hasPixelGlow(preset.model)) {
                                                            append(", Pixel Glow")
                                                        }
                                                        append(", Defaults: $pMin – $pMax MB")
                                                    },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            if (isSelected) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = "Selected",
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            SettingsSection(title = "Custom device") {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedTextField(
                                        value = customSpoofModel,
                                        onValueChange = { customSpoofModel = it },
                                        label = { Text("Device model") },
                                        placeholder = { Text("e.g. Pixel 9a") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text(
                                        text = "RAM amount",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf(4, 6, 8, 12, 16, 24).forEach { gb ->
                                            val selected = customSpoofRamGb == gb
                                            FilterChip(
                                                selected = selected,
                                                onClick = { customSpoofRamGb = gb },
                                                label = { Text("$gb GB") },
                                                leadingIcon = if (selected) {
                                                    { Icon(Icons.Default.Check, contentDescription = null) }
                                                } else null
                                            )
                                        }
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            DeviceDefaults.setSpoofConfig(
                                                context,
                                                customSpoofModel.trim().ifBlank { Build.MODEL.orEmpty() },
                                                customSpoofRamGb
                                            )
                                            spoofRevision += 1
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Apply custom spoof")
                                    }
                                }
                            }
                        }

                        item { Spacer(modifier = Modifier.padding(bottom = 8.dp)) }
                    }
                }
            }
        }
    }

    if (showJvmWarning) {
        AlertDialog(
            onDismissRequest = { showJvmWarning = false },
            icon = {
                Icon(
                    Icons.Default.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text("Change JVM arguments?") },
            text = {
                Text("Changing global JVM arguments can cause Minecraft to crash or fail to launch if an invalid flag is entered. Only edit these if you know what you are changing.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showJvmWarning = false
                        jvmArgsUnlocked = true
                    }
                ) {
                    Text("Unlock")
                }
            },
            dismissButton = {
                TextButton(onClick = { showJvmWarning = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showContributions) {
        ContributionsDialog(onDismiss = { showContributions = false })
    }
}

@Composable
private fun ContributionsDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Contributions & Licenses")
                Text(
                    text = "TensorMC v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Text(
                        text = "TensorMC is built on the following open-source projects, libraries, and official platform resources.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                CONTRIBUTION_SECTIONS.forEachIndexed { sectionIndex, section ->
                    item(key = "header_${section.title}") {
                        if (sectionIndex > 0) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        }
                        Text(
                            text = section.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    items(section.entries, key = { "${section.title}_${it.name}" }) { entry ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = entry.name,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${entry.author}, ${entry.license}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = entry.role,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                item {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text(
                        text = "Patches for modified LGPL-2.1 and MIT dependencies (MobileGlues, GL4ES) are maintained in the project's ports/ directory.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}
