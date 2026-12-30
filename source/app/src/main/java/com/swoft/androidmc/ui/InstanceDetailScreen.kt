package com.swoft.androidmc.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.swoft.androidmc.FeatureFlags
import com.swoft.androidmc.nativebridge.InstanceModel
import com.swoft.androidmc.net.FabricLoaderEntry
import com.swoft.androidmc.storage.DeviceDefaults
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InstanceDetailScreen(
    instance: InstanceModel,
    globalSettings: Map<String, String>,
    fabricSupported: Boolean,
    contentVersion: Long,
    isBusy: Boolean,
    loadWorlds: (InstanceModel) -> List<WorldEntry>,
    loadMods: (InstanceModel) -> List<ModEntry>,
    loadResourcePacks: (InstanceModel) -> List<ResourcePackEntry>,
    loadScreenshots: (InstanceModel) -> List<ScreenshotEntry>,
    loadFabricVersions: suspend (String) -> Result<List<FabricLoaderEntry>>,
    onInstallFabric: (String) -> Unit,
    onRemoveFabric: () -> Unit,
    onImportMods: () -> Unit,
    onToggleMod: (String) -> Unit,
    onDeleteMod: (String) -> Unit,
    onImportWorld: () -> Unit,
    onExportWorld: (String) -> Unit,
    onDeleteWorld: (String) -> Unit,
    onImportResourcePack: () -> Unit,
    onDeleteResourcePack: (String) -> Unit,
    onSaveScreenshotToGallery: (String, String) -> Unit,
    onDeleteScreenshot: (String) -> Unit,
    onBack: () -> Unit,
    onSave: (
        id: String,
        name: String,
        group: String,
        notes: String,
        iconKey: String,
        overrideMem: Boolean,
        minMem: Int,
        maxMem: Int,
        overrideArgs: Boolean,
        jvmArgs: String,
        renderer: String,
        jrePath: String
    ) -> Unit,
    onSaveAndLaunch: (
        id: String,
        name: String,
        group: String,
        notes: String,
        iconKey: String,
        overrideMem: Boolean,
        minMem: Int,
        maxMem: Int,
        overrideArgs: Boolean,
        jvmArgs: String,
        renderer: String,
        jrePath: String
    ) -> Unit
) {
    val detailContext = LocalContext.current
    val (recMinMem, recMaxMem) = remember { DeviceDefaults.recommendedRamMb(detailContext) }
    val globalMinMem = globalSettings["MinMemAlloc"]?.toIntOrNull() ?: recMinMem
    val globalMaxMem = globalSettings["MaxMemAlloc"]?.toIntOrNull() ?: recMaxMem
    var tabIndex by remember { mutableIntStateOf(0) }
    var name by remember(instance.id) { mutableStateOf(instance.name) }
    var group by remember(instance.id) { mutableStateOf(instance.group) }
    var notes by remember(instance.id) { mutableStateOf(instance.notes) }
    var overrideMem by remember(instance.id) { mutableStateOf(instance.overrideMemory) }
    var minMem by remember(instance.id) {
        mutableIntStateOf(if (instance.overrideMemory) instance.minMemAlloc else globalMinMem)
    }
    var maxMem by remember(instance.id) {
        mutableIntStateOf(if (instance.overrideMemory) instance.maxMemAlloc else globalMaxMem)
    }
    var overrideArgs by remember(instance.id) { mutableStateOf(instance.overrideJavaArgs) }
    var jvmArgs by remember(instance.id) { mutableStateOf(instance.jvmArgs) }
    var renderer by remember(instance.id) {
        val raw = instance.renderer
        mutableStateOf(
            when (raw) {
                "mobileglues", "gl4es", "auto" -> raw
                else -> "auto"
            }
        )
    }
    var jrePath by remember(instance.id) { mutableStateOf(instance.jrePath) }
    var worlds by remember(instance.id) { mutableStateOf<List<WorldEntry>>(emptyList()) }
    var mods by remember(instance.id) { mutableStateOf<List<ModEntry>>(emptyList()) }
    var resourcePacks by remember(instance.id) { mutableStateOf<List<ResourcePackEntry>>(emptyList()) }
    var screenshots by remember(instance.id) { mutableStateOf<List<ScreenshotEntry>>(emptyList()) }
    var pendingDeleteWorld by remember { mutableStateOf<String?>(null) }
    var showFabricPicker by remember { mutableStateOf(false) }
    var showAdvanced by remember(instance.id) {
        mutableStateOf(instance.overrideJavaArgs || instance.jrePath.isNotBlank() || instance.renderer != "auto")
    }

    LaunchedEffect(instance.id, contentVersion) {
        worlds = withContext(Dispatchers.IO) { loadWorlds(instance) }
        mods = withContext(Dispatchers.IO) { loadMods(instance) }
        resourcePacks = withContext(Dispatchers.IO) { loadResourcePacks(instance) }
        screenshots = withContext(Dispatchers.IO) { loadScreenshots(instance) }
    }

    fun persistCurrent() {
        onSave(
            instance.id,
            name.ifBlank { instance.name },
            group.trim(),
            notes,
            instance.iconKey,
            overrideMem,
            minMem,
            maxMem,
            overrideArgs,
            jvmArgs,
            renderer,
            jrePath.trim()
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Column {
                    Text(instance.name, style = MaterialTheme.typography.titleMedium)
                    val loaderLabel = if (instance.isFabric) "Fabric ${instance.fabricLoaderVersion}" else "Vanilla"
                    Text(
                        "Minecraft ${instance.minecraftVersion}, $loaderLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Button(
                onClick = {
                    onSaveAndLaunch(
                        instance.id,
                        name.ifBlank { instance.name },
                        group.trim(),
                        notes,
                        instance.iconKey,
                        overrideMem,
                        minMem,
                        maxMem,
                        overrideArgs,
                        jvmArgs,
                        renderer,
                        jrePath.trim()
                    )
                }
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Text("Play")
            }
        }

        val showModsTab = FeatureFlags.MOD_IMPORT_ENABLED || mods.isNotEmpty()
        val tabs = buildList {
            add("settings" to "Settings")
            if (showModsTab) add("mods" to "Mods")
            add("worlds" to "Worlds")
            add("packs" to "Packs")
            add("shots" to "Shots")
            add("version" to "Version")
        }
        val safeTabIndex = tabIndex.coerceIn(0, tabs.lastIndex)
        LaunchedEffect(tabs.size) {
            if (tabIndex >= tabs.size) tabIndex = 0
        }

        ScrollableTabRow(selectedTabIndex = safeTabIndex, edgePadding = 8.dp) {
            tabs.forEachIndexed { idx, (_, label) ->
                Tab(selected = safeTabIndex == idx, onClick = { tabIndex = idx }, text = { Text(label) })
            }
        }

        when (tabs[safeTabIndex].first) {
            "settings" -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text("Details", style = MaterialTheme.typography.titleSmall)
                                OutlinedTextField(
                                    value = name,
                                    onValueChange = { name = it },
                                    label = { Text("Name") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = group,
                                    onValueChange = { group = it },
                                    label = { Text("Group (optional)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = notes,
                                    onValueChange = { notes = it },
                                    label = { Text("Notes") },
                                    minLines = 2,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                    item {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Custom Memory", style = MaterialTheme.typography.titleSmall)
                                    Switch(
                                        checked = overrideMem,
                                        onCheckedChange = {
                                            overrideMem = it
                                            persistCurrent()
                                        }
                                    )
                                }
                                if (overrideMem) {
                                    Text("Min RAM: ${minMem} MB", style = MaterialTheme.typography.bodySmall)
                                    Slider(
                                        value = minMem.toFloat(),
                                        onValueChange = {
                                            minMem = (it / 256f).roundToInt() * 256
                                            if (minMem > maxMem) maxMem = minMem
                                        },
                                        onValueChangeFinished = { persistCurrent() },
                                        valueRange = 256f..4096f
                                    )
                                    Text("Max RAM: ${maxMem} MB", style = MaterialTheme.typography.bodySmall)
                                    Slider(
                                        value = maxMem.toFloat(),
                                        onValueChange = {
                                            maxMem = (it / 256f).roundToInt() * 256
                                            if (maxMem < minMem) minMem = maxMem
                                        },
                                        onValueChangeFinished = { persistCurrent() },
                                        valueRange = 512f..8192f
                                    )
                                } else {
                                    Text(
                                        "Using global setting (${globalMinMem} MB – ${globalMaxMem} MB)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    item {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showAdvanced = !showAdvanced },
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Advanced", style = MaterialTheme.typography.titleSmall)
                                    Icon(
                                        imageVector = if (showAdvanced) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                        contentDescription = null
                                    )
                                }
                                if (showAdvanced) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("Graphics Backend", style = MaterialTheme.typography.labelLarge)
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            listOf(
                                                "auto" to "Auto",
                                                "mobileglues" to "MobileGlues",
                                                "gl4es" to "GL4ES"
                                            ).forEach { (id, label) ->
                                                val selected = renderer == id
                                                FilterChip(
                                                    selected = selected,
                                                    onClick = {
                                                        renderer = id
                                                        persistCurrent()
                                                    },
                                                    label = { Text(label) },
                                                    leadingIcon = if (selected) {
                                                        { Icon(Icons.Default.Check, contentDescription = null) }
                                                    } else null
                                                )
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Custom JVM Arguments", style = MaterialTheme.typography.bodyMedium)
                                        Switch(checked = overrideArgs, onCheckedChange = { overrideArgs = it })
                                    }
                                    if (overrideArgs) {
                                        OutlinedTextField(
                                            value = jvmArgs,
                                            onValueChange = { jvmArgs = it },
                                            label = { Text("JVM Args") },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                    OutlinedTextField(
                                        value = jrePath,
                                        onValueChange = { jrePath = it },
                                        label = { Text("Custom Java Path (optional)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                    item {
                        Button(
                            onClick = { persistCurrent() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(AppIcons.Save, contentDescription = null)
                            Spacer(modifier = Modifier.padding(4.dp))
                            Text("Save Changes")
                        }
                    }
                }
            }
            "mods" -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (FeatureFlags.MOD_IMPORT_ENABLED) {
                        item {
                            Button(
                                onClick = onImportMods,
                                enabled = !isBusy,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(AppIcons.FileUpload, contentDescription = null)
                                Spacer(modifier = Modifier.padding(4.dp))
                                Text("Import Mods (.jar)")
                            }
                        }
                    } else {
                        item {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text("Mod importing disabled", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "In-app mod importing is disabled for v1.0.0. You can still toggle or remove existing mods.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    if (!instance.isFabric) {
                        item {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text("Mod loader not installed", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = if (fabricSupported) {
                                            "Install Fabric in the Version tab to load mods in this instance."
                                        } else {
                                            "Fabric is not available for Minecraft ${instance.minecraftVersion}."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    if (mods.isEmpty()) {
                        item {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text("No mods installed", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Tap Import Mods (.jar) above to select one or more Fabric mod files.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        items(mods, key = { it.fileName }) { mod ->
                            val displayName = mod.fileName.replace(Regex("\\.disabled$", RegexOption.IGNORE_CASE), "")
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(
                                            text = displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "${formatByteSize(mod.sizeBytes)}, ${if (mod.enabled) "Enabled" else "Disabled"}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Switch(
                                            checked = mod.enabled,
                                            onCheckedChange = { onToggleMod(mod.fileName) },
                                            enabled = !isBusy
                                        )
                                        IconButton(
                                            onClick = { onDeleteMod(mod.fileName) },
                                            enabled = !isBusy
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = "Delete Mod")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            "worlds" -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Button(
                            onClick = onImportWorld,
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(AppIcons.FileUpload, contentDescription = null)
                            Spacer(modifier = Modifier.padding(4.dp))
                            Text("Import World (.zip)")
                        }
                    }
                    if (worlds.isEmpty()) {
                        item {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text("No worlds yet", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Create a singleplayer world in-game or import a .zip world backup.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        items(worlds, key = { it.folderName }) { world ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(
                                            text = world.folderName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = formatByteSize(world.sizeBytes),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        OutlinedButton(
                                            onClick = { onExportWorld(world.folderName) },
                                            enabled = !isBusy
                                        ) {
                                            Icon(AppIcons.Save, contentDescription = null)
                                            Spacer(modifier = Modifier.padding(3.dp))
                                            Text("Export")
                                        }
                                        IconButton(
                                            onClick = { pendingDeleteWorld = world.folderName },
                                            enabled = !isBusy
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = "Delete World")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            "packs" -> {
                val legacyPacks = isLegacyTexturePackVersion(instance.minecraftVersion)
                val packLabel = if (legacyPacks) "Texture Pack" else "Resource Pack"
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Button(
                            onClick = onImportResourcePack,
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(AppIcons.FileUpload, contentDescription = null)
                            Spacer(modifier = Modifier.padding(4.dp))
                            Text("Import $packLabel (.zip)")
                        }
                    }
                    if (resourcePacks.isEmpty()) {
                        item {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text("No ${packLabel.lowercase()}s installed", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Import a vanilla .zip pack here, then enable it in Minecraft Options.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        items(resourcePacks, key = { it.fileName }) { pack ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(
                                            text = pack.fileName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = formatByteSize(pack.sizeBytes),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(
                                        onClick = { onDeleteResourcePack(pack.fileName) },
                                        enabled = !isBusy
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "Remove Pack")
                                    }
                                }
                            }
                        }
                    }
                }
            }
            "shots" -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (screenshots.isEmpty()) {
                        item {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text("No screenshots yet", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "In-game screenshots (F2) saved by Minecraft will appear here to export to Pictures/TensorMC.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        items(screenshots, key = { it.filePath }) { shot ->
                            val thumb = remember(shot.filePath, shot.lastModified) {
                                runCatching {
                                    val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                                    BitmapFactory.decodeFile(shot.filePath, opts)?.asImageBitmap()
                                }.getOrNull()
                            }
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (thumb != null) {
                                        Image(
                                            bitmap = thumb,
                                            contentDescription = shot.fileName,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(140.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Text(
                                                text = shot.fileName,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = formatByteSize(shot.sizeBytes),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            OutlinedButton(
                                                onClick = { onSaveScreenshotToGallery(shot.filePath, shot.fileName) },
                                                enabled = !isBusy
                                            ) {
                                                Icon(AppIcons.Save, contentDescription = null)
                                                Spacer(modifier = Modifier.padding(3.dp))
                                                Text("Gallery")
                                            }
                                            IconButton(
                                                onClick = { onDeleteScreenshot(shot.filePath) },
                                                enabled = !isBusy
                                            ) {
                                                Icon(Icons.Default.Delete, contentDescription = "Delete Screenshot")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            "version" -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Mod Loader", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = when {
                                        instance.isFabric -> "Fabric Loader ${instance.fabricLoaderVersion}"
                                        fabricSupported -> "Vanilla (no mod loader installed)"
                                        else -> "Vanilla — Fabric is not available for Minecraft ${instance.minecraftVersion}"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (fabricSupported || instance.isFabric) {
                                    Text(
                                        text = "Experimental — mods are unsupported in v1.0.0 and may be unstable.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (fabricSupported) {
                                            Button(
                                                onClick = { showFabricPicker = true },
                                                enabled = !isBusy
                                            ) {
                                                Text(if (instance.isFabric) "Change Fabric" else "Install Fabric")
                                            }
                                        }
                                        if (instance.isFabric) {
                                            OutlinedButton(
                                                onClick = onRemoveFabric,
                                                enabled = !isBusy
                                            ) {
                                                Text("Remove Fabric")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    items(instance.components, key = { it.uid }) { comp ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(comp.cachedName, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${comp.uid} — ${comp.version}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        HorizontalDivider()
                    }
                    item {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text("Game Directory", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    instance.gameRoot,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFabricPicker) {
        FabricLoaderPickerDialog(
            mcVersion = instance.minecraftVersion,
            currentVersion = instance.fabricLoaderVersion,
            loadFabricVersions = loadFabricVersions,
            onSelect = { ver ->
                showFabricPicker = false
                onInstallFabric(ver)
            },
            onDismiss = { showFabricPicker = false }
        )
    }

    pendingDeleteWorld?.let { worldName ->
        AlertDialog(
            onDismissRequest = { pendingDeleteWorld = null },
            title = { Text("Delete World") },
            text = { Text("Delete '$worldName'? This permanently removes the world folder from this instance.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteWorld = null
                        onDeleteWorld(worldName)
                    }
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteWorld = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun FabricLoaderPickerDialog(
    mcVersion: String,
    currentVersion: String,
    loadFabricVersions: suspend (String) -> Result<List<FabricLoaderEntry>>,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var loading by remember(mcVersion) { mutableStateOf(true) }
    var errorMsg by remember(mcVersion) { mutableStateOf<String?>(null) }
    var versions by remember(mcVersion) { mutableStateOf<List<FabricLoaderEntry>>(emptyList()) }

    LaunchedEffect(mcVersion) {
        loading = true
        errorMsg = null
        val res = loadFabricVersions(mcVersion)
        if (res.isSuccess) {
            versions = res.getOrDefault(emptyList())
        } else {
            errorMsg = res.exceptionOrNull()?.message ?: "Unable to fetch Fabric versions"
        }
        loading = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Fabric Loader (MC $mcVersion)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (loading) {
                    Text("Loading Fabric Loader versions...", style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else if (errorMsg != null) {
                    Text(
                        text = errorMsg.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else if (versions.isEmpty()) {
                    Text(
                        text = "No Fabric Loader builds are available for Minecraft $mcVersion.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                    ) {
                        items(versions, key = { it.version }) { entry ->
                            val isSelected = entry.version == currentVersion
                            ListItem(
                                headlineContent = {
                                    Text(
                                        text = entry.version,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                supportingContent = {
                                    Text(
                                        text = if (entry.stable) "Stable" else "Beta / Unstable",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                trailingContent = if (isSelected) {
                                    { Icon(Icons.Default.Check, contentDescription = "Installed") }
                                } else null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelect(entry.version) }
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
