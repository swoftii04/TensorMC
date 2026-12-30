package com.swoft.androidmc.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.swoft.androidmc.FeatureFlags
import com.swoft.androidmc.nativebridge.InstanceModel
import com.swoft.androidmc.net.DownloadProgress
import com.swoft.androidmc.net.MetaVersionEntry
import com.swoft.androidmc.net.ModrinthPackResult
import com.swoft.androidmc.net.ModrinthPackVersion

@Composable
fun InstancesScreen(
    instances: List<InstanceModel>,
    instanceSizes: Map<String, Long>,
    mcVersions: List<MetaVersionEntry>,
    fabricSupportedVersions: Set<String>,
    downloadProgress: DownloadProgress?,
    searchModpacks: suspend (String, String) -> Result<List<ModrinthPackResult>>,
    loadModpackVersions: suspend (String) -> Result<List<ModrinthPackVersion>>,
    onInstallModpack: (String, ModrinthPackVersion) -> Unit,
    onSelectInstance: (InstanceModel) -> Unit,
    onLaunchInstance: (InstanceModel) -> Unit,
    onCancelDownload: () -> Unit,
    onCreateInstance: (String, String, String, Boolean) -> Unit,
    onImportMrpack: () -> Unit,
    onDuplicateInstance: (InstanceModel) -> Unit,
    onDeleteInstance: (InstanceModel) -> Unit,
    isDesktopWide: Boolean = false
) {
    var showCreate by remember { mutableStateOf(false) }
    var showModpacks by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<InstanceModel?>(null) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useGrid = isDesktopWide || maxWidth >= 680.dp
        val horizPad = if (isDesktopWide) 24.dp else 16.dp
        Column(modifier = Modifier.fillMaxSize()) {
            if (downloadProgress != null) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "Downloading ${downloadProgress.completed}/${downloadProgress.total}",
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Text(
                                    text = downloadProgress.label,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Button(
                                onClick = onCancelDownload,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error
                                )
                            ) {
                                Icon(Icons.Default.Close, contentDescription = null)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Stop")
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        val frac = if (downloadProgress.total > 0) {
                            downloadProgress.completed.toFloat() / downloadProgress.total.toFloat()
                        } else 0f
                        LinearProgressIndicator(
                            progress = { frac },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = horizPad,
                        end = horizPad,
                        top = if (isDesktopWide) 20.dp else 10.dp,
                        bottom = if (isDesktopWide) 14.dp else 8.dp
                    ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isDesktopWide) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Instances",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = if (instances.isEmpty()) "Ready to play" else "${instances.size} ${if (instances.size == 1) "instance" else "instances"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    Text(
                        text = if (instances.isEmpty()) "Instances" else "${instances.size} ${if (instances.size == 1) "instance" else "instances"}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (FeatureFlags.MODPACKS_ENABLED) {
                        TextButton(
                            onClick = onImportMrpack,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(AppIcons.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Import")
                        }
                        FilledTonalButton(
                            onClick = { showModpacks = true },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Icon(AppIcons.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Modpacks")
                        }
                    }
                    if (isDesktopWide) {
                        Button(
                            onClick = { showCreate = true },
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("New instance")
                        }
                    }
                }
            }

            if (instances.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        ) {
                            Icon(
                                AppIcons.Apps,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        Text("No instances yet", style = MaterialTheme.typography.titleLarge)
                        Text(
                            if (FeatureFlags.MODPACKS_ENABLED) {
                                "Tap + to create an instance, or browse Modpacks above."
                            } else {
                                "Tap + to create a Minecraft instance."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else if (useGrid) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 300.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = horizPad, end = horizPad, top = 4.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    gridItems(instances, key = { it.id }) { inst ->
                        InstanceCard(
                            instance = inst,
                            sizeBytes = instanceSizes[inst.id] ?: 0L,
                            onOpen = { onSelectInstance(inst) },
                            onLaunch = { onLaunchInstance(inst) },
                            onDuplicate = { onDuplicateInstance(inst) },
                            onDelete = { pendingDelete = inst }
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = horizPad, end = horizPad, top = 4.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(instances, key = { it.id }) { inst ->
                        InstanceCard(
                            instance = inst,
                            sizeBytes = instanceSizes[inst.id] ?: 0L,
                            onOpen = { onSelectInstance(inst) },
                            onLaunch = { onLaunchInstance(inst) },
                            onDuplicate = { onDuplicateInstance(inst) },
                            onDelete = { pendingDelete = inst }
                        )
                    }
                }
            }
        }

        if (!isDesktopWide) {
            FloatingActionButton(
                onClick = { showCreate = true },
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = "Create Instance")
            }
        }
    }

    if (showCreate) {
        CreateInstanceDialog(
            mcVersions = mcVersions,
            fabricSupportedVersions = fabricSupportedVersions,
            onDismiss = { showCreate = false },
            onConfirm = { name, ver, group, useFabric ->
                showCreate = false
                onCreateInstance(name, ver, group, useFabric)
            }
        )
    }

    if (FeatureFlags.MODPACKS_ENABLED && showModpacks) {
        ModpacksDialog(
            searchModpacks = searchModpacks,
            loadVersions = loadModpackVersions,
            onInstall = { name, ver ->
                showModpacks = false
                onInstallModpack(name, ver)
            },
            onDismiss = { showModpacks = false }
        )
    }

    pendingDelete?.let { inst ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete Instance") },
            text = {
                Text("Delete '${inst.name}' and all of its worlds, mods, and configs? This cannot be undone.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        onDeleteInstance(inst)
                    }
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun InstanceCard(
    instance: InstanceModel,
    sizeBytes: Long,
    onOpen: () -> Unit,
    onLaunch: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val versionText = instance.minecraftVersion.ifBlank { "?" }
    val loaderLabel = if (instance.isFabric) "Fabric" else "Vanilla"
    val metaLine = remember(versionText, instance.isFabric, instance.fabricLoaderVersion, sizeBytes, instance.group) {
        buildList {
            add("MC $versionText")
            if (instance.isFabric && instance.fabricLoaderVersion.isNotBlank()) add(instance.fabricLoaderVersion)
            if (instance.group.isNotBlank()) add(instance.group)
            add(formatByteSize(sizeBytes))
        }.joinToString(", ")
    }

    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
        tonalElevation = 0.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = instance.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (instance.isFabric) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = loaderLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (instance.isFabric) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton(onClick = onLaunch) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Launch")
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "More options")
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Manage") },
                            onClick = {
                                menuExpanded = false
                                onOpen()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Duplicate") },
                            onClick = {
                                menuExpanded = false
                                onDuplicate()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Delete") },
                            onClick = {
                                menuExpanded = false
                                onDelete()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateInstanceDialog(
    mcVersions: List<MetaVersionEntry>,
    fabricSupportedVersions: Set<String>,
    onDismiss: () -> Unit,
    onConfirm: (String, String, String, Boolean) -> Unit
) {
    var showSnapshots by remember { mutableStateOf(false) }
    var showLegacy by remember { mutableStateOf(false) }
    val availableVersions = remember(mcVersions, showSnapshots, showLegacy) {
        val filtered = mcVersions.filter {
            (it.type == "release" || (showSnapshots && it.type == "snapshot")) &&
                (showLegacy || !isLegacyMcVersion(it.version))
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

    var name by remember { mutableStateOf("") }
    var group by remember { mutableStateOf("") }
    var useFabric by remember { mutableStateOf(false) }
    val defaultVersion = remember(availableVersions) {
        availableVersions.firstOrNull { it.version == "1.21.11" }?.version
            ?: availableVersions.firstOrNull { it.recommended }?.version
            ?: availableVersions.firstOrNull { it.version.startsWith("1.21") }?.version
            ?: availableVersions.first().version
    }
    var selectedVersion by remember(defaultVersion) {
        mutableStateOf(defaultVersion)
    }
    var showVersionPicker by remember { mutableStateOf(false) }
    val fabricSupported = remember(selectedVersion, fabricSupportedVersions) {
        isFabricSupportedVersion(selectedVersion, fabricSupportedVersions)
    }
    val isLegacySelected = remember(selectedVersion) {
        isLegacyMcVersion(selectedVersion)
    }

    LaunchedEffect(availableVersions) {
        if (availableVersions.none { it.version == selectedVersion }) {
            selectedVersion = defaultVersion
        }
    }

    LaunchedEffect(fabricSupported) {
        if (!fabricSupported) useFabric = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (useFabric) "New Fabric Instance" else "New Instance") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Instance Name") },
                    placeholder = { Text(selectedVersion) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedCard(
                    onClick = { showVersionPicker = true },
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
                                text = selectedVersion,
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
                        Icon(Icons.Default.ArrowDropDown, contentDescription = "Select Version")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Legacy Versions (< 1.17)", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = showLegacy, onCheckedChange = { showLegacy = it })
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Show Snapshots", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = showSnapshots, onCheckedChange = { showSnapshots = it })
                }

                if (fabricSupported) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Mod Loader",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !useFabric,
                                onClick = { useFabric = false },
                                label = { Text("Vanilla") },
                                leadingIcon = if (!useFabric) {
                                    { Icon(Icons.Default.Check, contentDescription = null) }
                                } else null
                            )
                            FilterChip(
                                selected = useFabric,
                                onClick = { useFabric = true },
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
                    value = group,
                    onValueChange = { group = it },
                    label = { Text("Group (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(
                        name.ifBlank { selectedVersion },
                        selectedVersion,
                        group.trim(),
                        useFabric
                    )
                }
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )

    if (showVersionPicker) {
        VersionPickerDialog(
            versions = availableVersions,
            selectedVersion = selectedVersion,
            showSnapshots = showSnapshots,
            onToggleSnapshots = { showSnapshots = it },
            showLegacy = showLegacy,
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
private fun VersionPickerDialog(
    versions: List<MetaVersionEntry>,
    selectedVersion: String,
    showSnapshots: Boolean,
    onToggleSnapshots: (Boolean) -> Unit,
    showLegacy: Boolean,
    onToggleLegacy: (Boolean) -> Unit,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(versions, query) {
        val q = query.trim()
        if (q.isEmpty()) {
            val recommended = versions.filter { isRecommendedMcVersion(it) }
                .sortedBy { if (it.version == "1.21.11") 0 else 1 }
            val rest = versions.filterNot { isRecommendedMcVersion(it) }
            recommended + rest
        } else {
            versions.filter { it.version.contains(q, ignoreCase = true) || it.type.contains(q, ignoreCase = true) }
        }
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
                if (showLegacy) {
                    Text(
                        text = "Legacy versions run on GL4ES with lower performance and no Sodium support.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
                        .heightIn(max = 320.dp)
                ) {
                    items(filtered, key = { it.version }) { entry ->
                        val isSelected = entry.version == selectedVersion
                        val recommended = isRecommendedMcVersion(entry)
                        val legacy = isLegacyMcVersion(entry.version)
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

private fun isLegacyMcVersion(version: String): Boolean {
    if (version.startsWith("26.")) return false
    val parts = version.split('.')
    val major = parts.getOrNull(0)?.toIntOrNull() ?: return true
    val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
    return major == 1 && minor < 17
}

private fun isRecommendedMcVersion(entry: MetaVersionEntry): Boolean {
    return entry.version == "1.21.11" || entry.recommended
}
