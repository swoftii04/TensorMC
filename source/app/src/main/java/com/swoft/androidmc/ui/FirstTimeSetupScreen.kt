package com.swoft.androidmc.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.swoft.androidmc.R
import com.swoft.androidmc.nativebridge.AccountModel
import com.swoft.androidmc.nativebridge.InstanceModel
import com.swoft.androidmc.net.MetaVersionEntry
import com.swoft.androidmc.storage.DeviceDefaults
import kotlin.math.roundToInt

private const val STEP_DISCLAIMER = 0
private const val STEP_MICROSOFT = 1
private const val STEP_VERSION = 2
private const val STEP_PERFORMANCE = 3

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FirstTimeSetupScreen(
    isDevBuild: Boolean,
    activeAccount: AccountModel? = null,
    skinVersion: Long = 0L,
    mcVersions: List<MetaVersionEntry>,
    fabricSupportedVersions: Set<String>,
    instances: List<InstanceModel>,
    globalSettings: Map<String, String>,
    isBusy: Boolean,
    microsoftSignInContent: (@Composable (onContinue: () -> Unit) -> Unit)? = null,
    onCreateInstance: (name: String, mcVersion: String, useFabric: Boolean, onComplete: (Boolean, String) -> Unit) -> Unit,
    onSavePerformance: (minMem: Int, maxMem: Int, resolutionScale: Int, framePacing: String) -> Unit,
    onFinish: () -> Unit
) {
    val orderedSteps = remember(isDevBuild, microsoftSignInContent) {
        if (isDevBuild || microsoftSignInContent == null) listOf(STEP_DISCLAIMER, STEP_VERSION, STEP_PERFORMANCE)
        else listOf(STEP_DISCLAIMER, STEP_MICROSOFT, STEP_VERSION, STEP_PERFORMANCE)
    }

    var stepIndex by rememberSaveable { mutableIntStateOf(0) }
    var disclaimerSubStep by rememberSaveable { mutableIntStateOf(0) }
    var piracyAcknowledged by rememberSaveable { mutableStateOf(false) }
    var jumpTrigger by remember { mutableIntStateOf(0) }

    var showSnapshots by rememberSaveable { mutableStateOf(false) }
    var showLegacy by rememberSaveable { mutableStateOf(false) }
    var showVersionPicker by remember { mutableStateOf(false) }
    var instanceName by rememberSaveable { mutableStateOf("") }
    var useFabric by rememberSaveable { mutableStateOf(false) }
    var installError by remember { mutableStateOf("") }
    var installing by remember { mutableStateOf(false) }

    val availableVersions = remember(mcVersions, showSnapshots, showLegacy) {
        val filtered = mcVersions.filter {
            (it.type == "release" || (showSnapshots && it.type == "snapshot")) &&
                (showLegacy || !isSetupLegacyVersion(it.version))
        }
        filtered.ifEmpty {
            val base = if (showLegacy) {
                listOf("26.4.1", "1.21.11", "1.21.4", "1.21.1", "1.20.4", "1.20.1", "1.19.4", "1.18.2", "1.17.1", "1.16.5", "1.12.2", "1.8.9", "1.7.10")
            } else {
                listOf("26.4.1", "1.21.11", "1.21.4", "1.21.1", "1.20.4", "1.20.1", "1.19.4", "1.18.2", "1.17.1")
            }
            base.map {
                MetaVersionEntry(version = it, type = "release", releaseTime = "", url = "", recommended = it == "26.4.1")
            }
        }
    }
    val defaultVersion = remember(availableVersions) {
        availableVersions.firstOrNull { it.version == "1.21.11" }?.version
            ?: availableVersions.firstOrNull { it.recommended }?.version
            ?: availableVersions.firstOrNull { it.version.startsWith("1.21") }?.version
            ?: availableVersions.first().version
    }
    var selectedVersion by rememberSaveable { mutableStateOf("") }
    val activeVersion = selectedVersion.takeIf { v -> availableVersions.any { it.version == v } } ?: defaultVersion
    val fabricSupported = remember(activeVersion, fabricSupportedVersions) {
        isFabricSupportedVersion(activeVersion, fabricSupportedVersions)
    }
    LaunchedEffect(fabricSupported) {
        if (!fabricSupported) useFabric = false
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
    var framePacing by remember(globalSettings) {
        val raw = globalSettings["FramePacing"].orEmpty()
        mutableStateOf(
            when (raw) {
                "display", "60", "uncapped" -> raw
                else -> if (globalSettings["UncappedFps"] == "1") "uncapped" else "display"
            }
        )
    }
    val context = LocalContext.current
    var spoofRevision by remember { mutableIntStateOf(0) }
    var showSpoofDialog by remember { mutableStateOf(false) }
    val spoofConfig = remember(spoofRevision) { DeviceDefaults.getSpoofConfig(context) }
    val deviceModel = remember(spoofRevision) { DeviceDefaults.effectiveDeviceModel(context) }
    val (recMinMem, recMaxMem) = remember(spoofRevision) { DeviceDefaults.recommendedRamMb(context) }
    var minMem by remember(globalSettings) {
        mutableIntStateOf((globalSettings["MinMemAlloc"]?.toIntOrNull() ?: recMinMem).coerceIn(256, 4096))
    }
    var maxMem by remember(globalSettings) {
        mutableIntStateOf((globalSettings["MaxMemAlloc"]?.toIntOrNull() ?: recMaxMem).coerceIn(512, 8192))
    }

    val totalDeviceRamText = remember(spoofRevision) { DeviceDefaults.formatPhysicalRamGb(context) }

    val currentStep = orderedSteps.getOrElse(stepIndex) { STEP_DISCLAIMER }

    fun goNext() {
        if (stepIndex < orderedSteps.lastIndex) {
            jumpTrigger += 1
            stepIndex += 1
        }
    }

    fun goBack() {
        if (currentStep == STEP_DISCLAIMER && disclaimerSubStep > 0) {
            disclaimerSubStep -= 1
        } else if (stepIndex > 0) {
            stepIndex -= 1
        }
    }

    BackHandler(enabled = !installing && (stepIndex > 0 || disclaimerSubStep > 0)) {
        goBack()
    }

    val totalDots = 3 + (orderedSteps.size - 1)
    val activeDotIndex = if (currentStep == STEP_DISCLAIMER) {
        disclaimerSubStep
    } else {
        2 + stepIndex
    }
    val mascotMode = when {
        currentStep == STEP_DISCLAIMER && disclaimerSubStep == 0 -> SkinMascotMode.JUMP
        currentStep == STEP_DISCLAIMER && disclaimerSubStep == 2 -> {
            if (piracyAcknowledged) SkinMascotMode.DANCE else SkinMascotMode.CALM
        }
        currentStep == STEP_VERSION || currentStep == STEP_PERFORMANCE -> SkinMascotMode.SIT_PHONE
        else -> SkinMascotMode.DANCE
    }
    val phoneSmoking = currentStep == STEP_PERFORMANCE && resolutionScale == 100 && framePacing == "uncapped"

    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxSize()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(bottom = 36.dp)
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Skin3DSetupMascot(
                    skinResId = R.drawable.setup_mascot_skin,
                    slim = activeAccount?.skinVariant.equals("SLIM", ignoreCase = true),
                    mode = mascotMode,
                    jumpTrigger = jumpTrigger,
                    phoneSmoking = phoneSmoking,
                    deviceModel = deviceModel,
                    skinPath = activeAccount?.skinUrl.orEmpty(),
                    skinVersion = skinVersion,
                    modifier = Modifier
                        .width(168.dp)
                        .height(196.dp)
                )

                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    AnimatedContent(
                        targetState = currentStep to disclaimerSubStep,
                        transitionSpec = {
                            fadeIn(animationSpec = tween(durationMillis = 180, delayMillis = 90)) togetherWith
                                fadeOut(animationSpec = tween(durationMillis = 110))
                        },
                        label = "setup_step"
                    ) { (step, sub) ->
                        when (step) {
                            STEP_DISCLAIMER -> {
                                val titleText = when (sub) {
                                    0 -> "Welcome to TensorMC"
                                    1 -> "Under Development"
                                    else -> "Legal Notice"
                                }
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(24.dp)
                                ) {
                                    if (sub == 2) {
                                        Icon(
                                            imageVector = Icons.Default.Warning,
                                            contentDescription = "Disclaimer",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(40.dp)
                                        )
                                    }
                                    Text(
                                        text = titleText,
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    when (sub) {
                                        0 -> {
                                            Text(
                                                text = "TensorMC is a free product, and always will be free. If you bought this application, you have been scammed.",
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                textAlign = TextAlign.Center,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.End
                                            ) {
                                                Button(onClick = {
                                                    jumpTrigger += 1
                                                    disclaimerSubStep = 1
                                                }) {
                                                    Text("Okay")
                                                }
                                            }
                                        }
                                        1 -> {
                                            Text(
                                                text = "TensorMC is still in development, and some things might change. Please submit a feedback form if you encounter any issues / have a comment or concern.",
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                textAlign = TextAlign.Center,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                TextButton(onClick = { disclaimerSubStep = 0 }) {
                                                    Text("Back")
                                                }
                                                Button(onClick = {
                                                    jumpTrigger += 1
                                                    disclaimerSubStep = 2
                                                }) {
                                                    Text("Okay")
                                                }
                                            }
                                        }
                                        else -> {
                                            Text(
                                                text = "TensorMC does not enable, allow, or condone piracy of any sort. You must own Minecraft: Java Edition in order to use this application.",
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                textAlign = TextAlign.Center,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(16.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(16.dp))
                                                    .clickable {
                                                        val next = !piracyAcknowledged
                                                        piracyAcknowledged = next
                                                        if (next) jumpTrigger += 1
                                                    }
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                                ) {
                                                    Checkbox(
                                                        checked = piracyAcknowledged,
                                                        onCheckedChange = { next ->
                                                            piracyAcknowledged = next
                                                            if (next) jumpTrigger += 1
                                                        }
                                                    )
                                                    Text(
                                                        text = "I acknowledge that I own Minecraft: Java Edition.",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        modifier = Modifier.padding(end = 8.dp)
                                                    )
                                                }
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                TextButton(onClick = { disclaimerSubStep = 1 }) {
                                                    Text("Back")
                                                }
                                                Button(
                                                    onClick = { goNext() },
                                                    enabled = piracyAcknowledged
                                                ) {
                                                    Text("Okay")
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            STEP_MICROSOFT -> {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(16.dp),
                                    modifier = Modifier.padding(24.dp)
                                ) {
                                    Text(
                                        text = "Sign in with Microsoft",
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    if (microsoftSignInContent != null) {
                                        microsoftSignInContent { goNext() }
                                    } else {
                                        Text(
                                            text = "Sign in with the Microsoft account that owns Minecraft: Java Edition to play.",
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        TextButton(onClick = { goBack() }) {
                                            Text("Back")
                                        }
                                        if (microsoftSignInContent == null) {
                                            Button(onClick = { goNext() }) {
                                                Text("Continue")
                                            }
                                        }
                                    }
                                }
                            }

                            STEP_VERSION -> {
                                val isLegacySelected = isSetupLegacyVersion(activeVersion)
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(14.dp),
                                    modifier = Modifier.padding(24.dp)
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = "Install a Minecraft version",
                                            style = MaterialTheme.typography.headlineSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "Choose Vanilla or Fabric for your first instance. You can add more anytime.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    OutlinedCard(
                                        onClick = { if (!installing) showVersionPicker = true },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 12.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Minecraft Version",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Text(
                                                    text = activeVersion,
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                if (isLegacySelected) {
                                                    Text(
                                                        text = "Legacy version — lower performance, no Sodium support.",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                            Icon(Icons.Default.ArrowDropDown, contentDescription = "Select version")
                                        }
                                    }

                                    if (fabricSupported) {
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                text = "Loader",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                FilterChip(
                                                    selected = !useFabric,
                                                    onClick = { if (!installing) useFabric = false },
                                                    label = { Text("Vanilla") },
                                                    leadingIcon = if (!useFabric) {
                                                        { Icon(Icons.Default.Check, contentDescription = null) }
                                                    } else null
                                                )
                                                FilterChip(
                                                    selected = useFabric,
                                                    onClick = { if (!installing) useFabric = true },
                                                    label = { Text("Fabric") },
                                                    leadingIcon = if (useFabric) {
                                                        { Icon(Icons.Default.Check, contentDescription = null) }
                                                    } else null
                                                )
                                            }
                                            if (useFabric) {
                                                Text(
                                                    text = "Installs Fabric Loader. Mods are experimental and unsupported in v1.0.0.",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }

                                    OutlinedTextField(
                                        value = instanceName,
                                        onValueChange = { instanceName = it },
                                        enabled = !installing,
                                        label = { Text("Instance name (optional)") },
                                        placeholder = {
                                            Text(if (useFabric) "Fabric $activeVersion" else "Release $activeVersion")
                                        },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    if (installError.isNotBlank()) {
                                        Text(
                                            text = installError,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    } else if (instances.isNotEmpty()) {
                                        Text(
                                            text = "${instances.size} existing instance(s) detected. You can skip this step.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        TextButton(
                                            onClick = { goBack() },
                                            enabled = !installing
                                        ) {
                                            Text("Back")
                                        }
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            TextButton(
                                                onClick = { goNext() },
                                                enabled = !installing
                                            ) {
                                                Text("Skip")
                                            }
                                            Button(
                                                enabled = !installing && !isBusy,
                                                onClick = {
                                                    val finalName = instanceName.trim().ifBlank {
                                                        if (useFabric) "Fabric $activeVersion" else "Release $activeVersion"
                                                    }
                                                    installError = ""
                                                    installing = true
                                                    onCreateInstance(finalName, activeVersion, useFabric) { ok, message ->
                                                        installing = false
                                                        if (ok) {
                                                            goNext()
                                                        } else {
                                                            installError = message.ifBlank { "Unable to create instance." }
                                                        }
                                                    }
                                                }
                                            ) {
                                                if (installing) {
                                                    CircularProgressIndicator(
                                                        strokeWidth = 2.dp,
                                                        modifier = Modifier.size(16.dp),
                                                        color = MaterialTheme.colorScheme.onPrimary
                                                    )
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                }
                                                Text("Install")
                                            }
                                        }
                                    }
                                }
                            }

                            else -> {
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
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(16.dp),
                                    modifier = Modifier.padding(24.dp)
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = "Performance settings",
                                            style = MaterialTheme.typography.headlineSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "You can change these anytime in Settings.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = "Display resolution: $scaleLabel",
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
                                            valueRange = 0f..2f,
                                            steps = 1
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            listOf(
                                                50 to "50%",
                                                75 to "75%",
                                                100 to "100%"
                                            ).forEach { (pct, label) ->
                                                val selected = resolutionScale == pct
                                                Text(
                                                    text = label,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                                    color = if (selected) MaterialTheme.colorScheme.primary
                                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.clickable { resolutionScale = pct }
                                                )
                                            }
                                        }
                                    }

                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = "Frame pacing",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium
                                        )
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            listOf(
                                                "60" to "60 FPS",
                                                "display" to "Display Hz",
                                                "uncapped" to "Uncapped"
                                            ).forEach { (id, label) ->
                                                val selected = framePacing == id
                                                FilterChip(
                                                    selected = selected,
                                                    onClick = { framePacing = id },
                                                    label = { Text(label) },
                                                    leadingIcon = if (selected) {
                                                        { Icon(Icons.Default.Check, contentDescription = null) }
                                                    } else null
                                                )
                                            }
                                        }
                                    }

                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "RAM allocation",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium
                                            )
                                            if (totalDeviceRamText.isNotBlank()) {
                                                Text(
                                                    text = "Device: $totalDeviceRamText",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = "Minimum RAM: $minMem MB",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Slider(
                                            value = minMem.toFloat(),
                                            onValueChange = {
                                                minMem = (it / 256f).roundToInt() * 256
                                                if (minMem > maxMem) maxMem = minMem
                                            },
                                            valueRange = 256f..4096f
                                        )
                                        Text(
                                            text = "Maximum RAM: $maxMem MB",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Slider(
                                            value = maxMem.toFloat(),
                                            onValueChange = {
                                                maxMem = (it / 256f).roundToInt() * 256
                                                if (maxMem < minMem) minMem = maxMem
                                            },
                                            valueRange = 512f..8192f
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        TextButton(onClick = { goBack() }) {
                                            Text("Back")
                                        }
                                        Button(
                                            onClick = {
                                                onSavePerformance(minMem, maxMem, resolutionScale, framePacing)
                                                onFinish()
                                            }
                                        ) {
                                            Text("Finish setup")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (isDevBuild) {
                Surface(
                    shape = CircleShape,
                    color = if (spoofConfig != null) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .clip(CircleShape)
                        .clickable { showSpoofDialog = true }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Build,
                            contentDescription = "Spoof device",
                            tint = if (spoofConfig != null) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (spoofConfig != null) deviceModel else "Spoof device",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (spoofConfig != null) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp)
            ) {
                repeat(totalDots) { index ->
                    val selected = index == activeDotIndex
                    val width by animateDpAsState(
                        targetValue = if (selected) 24.dp else 8.dp,
                        label = "dot_w"
                    )
                    val color by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                        label = "dot_c"
                    )
                    Box(
                        modifier = Modifier
                            .height(8.dp)
                            .width(width)
                            .clip(CircleShape)
                            .background(color)
                    )
                }
            }
        }
    }

    if (showSpoofDialog && isDevBuild) {
        AlertDialog(
            onDismissRequest = { showSpoofDialog = false },
            title = { Text("Spoof device (Devel)") },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                ) {
                    item(key = "real_device") {
                        val isReal = spoofConfig == null
                        ListItem(
                            headlineContent = {
                                Text(
                                    text = "Use real device",
                                    fontWeight = if (isReal) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            supportingContent = { Text("Reset device model and RAM detection") },
                            trailingContent = if (isReal) {
                                { Icon(Icons.Default.Check, contentDescription = "Selected") }
                            } else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    DeviceDefaults.clearSpoofConfig(context)
                                    spoofRevision += 1
                                    val (rMin, rMax) = DeviceDefaults.recommendedRamMb(context)
                                    minMem = rMin
                                    maxMem = rMax
                                    showSpoofDialog = false
                                }
                        )
                        HorizontalDivider()
                    }
                    items(DeviceDefaults.PIXEL_PRESETS, key = { it.id }) { preset ->
                        val isSelected = spoofConfig != null &&
                            spoofConfig.model.equals(preset.model, ignoreCase = true) &&
                            spoofConfig.ramGb == preset.ramGb
                        val (pMin, pMax) = DeviceDefaults.recommendedRamMbFor(
                            preset.model,
                            preset.ramGb.toDouble()
                        )
                        val detail = buildString {
                            append("${preset.chip}, ${preset.ramGb} GB")
                            if (DeviceDefaults.hasPixelGlow(preset.model)) append(", Pixel Glow")
                            append(", $pMin–$pMax MB")
                        }
                        ListItem(
                            headlineContent = {
                                Text(
                                    text = preset.model,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            supportingContent = { Text(detail) },
                            trailingContent = if (isSelected) {
                                { Icon(Icons.Default.Check, contentDescription = "Selected") }
                            } else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    DeviceDefaults.setSpoofConfig(context, preset.model, preset.ramGb)
                                    spoofRevision += 1
                                    minMem = pMin
                                    maxMem = pMax
                                    showSpoofDialog = false
                                }
                        )
                        HorizontalDivider()
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSpoofDialog = false }) { Text("Close") }
            }
        )
    }

    if (showVersionPicker) {
        SetupVersionPickerDialog(
            versions = availableVersions,
            selectedVersion = activeVersion,
            showSnapshots = showSnapshots,
            showLegacy = showLegacy,
            onToggleSnapshots = { showSnapshots = it },
            onToggleLegacy = { showLegacy = it },
            onSelect = { ver ->
                selectedVersion = ver
                showVersionPicker = false
            },
            onDismiss = { showVersionPicker = false }
        )
    }
}

@Composable
private fun SetupVersionPickerDialog(
    versions: List<MetaVersionEntry>,
    selectedVersion: String,
    showSnapshots: Boolean,
    showLegacy: Boolean,
    onToggleSnapshots: (Boolean) -> Unit,
    onToggleLegacy: (Boolean) -> Unit,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(versions, query) {
        val q = query.trim()
        if (q.isEmpty()) versions else versions.filter { it.version.contains(q, ignoreCase = true) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select Minecraft Version") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search version (e.g. 1.21.11)") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Legacy (< 1.17)", style = MaterialTheme.typography.labelMedium)
                    Switch(checked = showLegacy, onCheckedChange = onToggleLegacy)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Snapshots (${filtered.size})", style = MaterialTheme.typography.labelMedium)
                    Switch(checked = showSnapshots, onCheckedChange = onToggleSnapshots)
                }
                HorizontalDivider()
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp)
                ) {
                    items(filtered, key = { it.version }) { entry ->
                        val isSelected = entry.version == selectedVersion
                        val recommended = entry.version == "1.21.11" || entry.recommended
                        val legacy = isSetupLegacyVersion(entry.version)
                        val subtitle = buildString {
                            append(entry.type.replaceFirstChar { it.uppercase() })
                            if (legacy) append(", Legacy")
                            if (entry.releaseTime.length >= 10) append(", ${entry.releaseTime.substring(0, 10)}")
                        }
                        ListItem(
                            headlineContent = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = entry.version,
                                        fontWeight = if (isSelected || recommended) FontWeight.Bold else FontWeight.Normal
                                    )
                                    if (recommended) {
                                        Text(
                                            text = "Recommended",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            },
                            supportingContent = {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            trailingContent = if (isSelected) {
                                { Icon(Icons.Default.Check, contentDescription = "Selected") }
                            } else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(entry.version) }
                        )
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

private fun isSetupLegacyVersion(version: String): Boolean {
    if (version.startsWith("26.")) return false
    val parts = version.split('.')
    val major = parts.getOrNull(0)?.toIntOrNull() ?: return true
    val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
    return major == 1 && minor < 17
}
