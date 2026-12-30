package com.swoft.androidmc.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swoft.androidmc.BuildConfig
import com.swoft.androidmc.nativebridge.AccountModel
import java.io.File

@Composable
internal fun ProfileAvatar(
    account: AccountModel?,
    skinVersion: Long,
    renderSkinAvatar: (String) -> Bitmap?,
    size: Dp,
    showRing: Boolean = false,
    modifier: Modifier = Modifier
) {
    val skinPath = account?.skinUrl.orEmpty()
    val avatarBitmap = remember(skinPath, skinVersion, account != null) {
        if (account != null) renderSkinAvatar(skinPath) else null
    }
    val initial = account?.profileName?.trim()?.firstOrNull()?.uppercaseChar()?.toString()

    val ringModifier = if (showRing) {
        Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
    } else {
        Modifier
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .then(ringModifier)
            .padding(if (showRing) 2.dp else 0.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer)
    ) {
        when {
            avatarBitmap != null -> {
                Image(
                    bitmap = avatarBitmap.asImageBitmap(),
                    contentDescription = account?.profileName ?: "Profile",
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.None,
                    modifier = Modifier.fillMaxSize()
                )
            }
            initial != null -> {
                val fontSize = (size.value * 0.42f).coerceIn(12f, 28f).sp
                Text(
                    text = initial,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.Medium,
                    fontSize = fontSize
                )
            }
            else -> {
                Icon(
                    imageVector = Icons.Default.AccountCircle,
                    contentDescription = "Account",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(size * 0.72f)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AndroidMcApp(vm: AndroidMcViewModel = viewModel()) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by vm.state.collectAsState()
    var showStartupSplash by rememberSaveable { mutableStateOf(state.setupCompleted) }
    if (!state.setupCompleted) {
        val isDevBuild = BuildConfig.DEBUG || BuildConfig.APPLICATION_ID.endsWith(".devel")
        val setupActiveAccount = state.accounts.firstOrNull { it.active } ?: state.accounts.firstOrNull()
        val hasVerifiedMsa = state.accounts.any {
            it.type == "MSA" && it.ownsMinecraft && it.canPlayMinecraft && it.profileId.isNotBlank()
        }
        FirstTimeSetupScreen(
            isDevBuild = isDevBuild,
            activeAccount = setupActiveAccount,
            skinVersion = state.skinVersion,
            mcVersions = state.mcVersions,
            fabricSupportedVersions = state.fabricSupportedVersions,
            instances = state.instances,
            globalSettings = state.globalSettings,
            isBusy = state.isBusy,
            microsoftSignInContent = if (isDevBuild) null else { onContinue ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = if (hasVerifiedMsa) {
                            "Minecraft: Java Edition ownership verified."
                        } else {
                            "Sign in with a Microsoft account that owns Minecraft: Java Edition to continue. Ownership is verified directly with Xbox Live and Mojang services."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val prompt = state.deviceCodePrompt
                    if (hasVerifiedMsa) {
                        Button(
                            onClick = onContinue,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Continue")
                        }
                    } else if (prompt != null) {
                        SelectionContainer {
                            Text(
                                text = prompt.userCode,
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = prompt.verificationUri,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Microsoft code", prompt.userCode))
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Copy code")
                            }
                            Button(
                                onClick = {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(prompt.verificationUri))
                                    runCatching { context.startActivity(intent) }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Open link")
                            }
                        }
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        OutlinedButton(
                            onClick = { vm.cancelMicrosoftLogin() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Cancel sign-in")
                        }
                    } else if (state.isSigningIn) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        OutlinedButton(
                            onClick = { vm.cancelMicrosoftLogin() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Cancel sign-in")
                        }
                    } else {
                        Button(
                            onClick = { vm.startMicrosoftLogin() },
                            enabled = !state.isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Sign in with Microsoft")
                        }
                    }
                    if (state.authStatus.isNotBlank()) {
                        Text(
                            text = state.authStatus,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            onCreateInstance = { name, version, useFabric, onDone ->
                vm.createInstance(name, version, "", useFabric, onDone)
            },
            onSavePerformance = { minMem, maxMem, resScale, framePacing ->
                vm.saveSetupPerformanceSettings(minMem, maxMem, resScale, framePacing)
            },
            onFinish = {
                vm.completeFirstTimeSetup()
            }
        )
        return
    }
    var activeTab by remember { mutableStateOf("instances") }
    var settingsCategory by remember { mutableStateOf<String?>(null) }
    var showAllFilesPrompt by remember { mutableStateOf(false) }
    var showAccountDialog by remember { mutableStateOf(false) }
    var showProfileManager by remember { mutableStateOf(false) }
    var showQuickAddAccount by remember { mutableStateOf(false) }
    val snackbarHost = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val configuration = LocalConfiguration.current
    val isDesktopWide = configuration.screenWidthDp >= 600

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                vm.refreshAll()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val importJreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) vm.importJreArchive(uri)
    }

    val importSkinLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) vm.importActiveSkin(uri)
    }

    var pendingExportWorld by remember { mutableStateOf<Pair<com.swoft.androidmc.nativebridge.InstanceModel, String>?>(null) }

    val importWorldLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val inst = state.instances.firstOrNull { it.id == state.selectedInstanceId }
        if (uri != null && inst != null) vm.importWorldFromUri(inst, uri)
    }

    val exportWorldLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        val target = pendingExportWorld
        pendingExportWorld = null
        if (uri != null && target != null) {
            vm.exportWorldToUri(target.first, target.second, uri)
        }
    }

    val importPackLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val inst = state.instances.firstOrNull { it.id == state.selectedInstanceId }
        if (uri != null && inst != null) vm.importResourcePackFromUri(inst, uri)
    }

    val importModsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        val inst = state.instances.firstOrNull { it.id == state.selectedInstanceId }
        if (uris.isNotEmpty() && inst != null) vm.importModsFromUris(inst, uris)
    }

    val importMrpackLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) vm.importMrpackFromUri(uri)
    }

    val pickInstancesDirLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val resolved = vm.resolveTreeUriToPath(uri)
            if (resolved.isNullOrBlank()) {
                vm.showStatus("Unable to use that folder. Try choosing a folder in internal storage.")
            } else {
                vm.setCustomInstancesDir(resolved)
            }
        }
    }

    LaunchedEffect(state.statusMessage) {
        if (state.statusMessage.isNotBlank()) {
            snackbarHost.showSnackbar(state.statusMessage)
            vm.clearStatus()
        }
    }

    val showConsoleTab = state.controlsConfig.showConsoleTab
    LaunchedEffect(showConsoleTab) {
        if (!showConsoleTab && activeTab == "console") {
            activeTab = "instances"
        }
    }

    val selectedInstance = state.instances.firstOrNull { it.id == state.selectedInstanceId }
    val activeAccount = state.accounts.firstOrNull { it.active } ?: state.accounts.firstOrNull()
    val inInstanceDetail = !showProfileManager && activeTab == "instances" && selectedInstance != null

    if (showProfileManager) {
        BackHandler { showProfileManager = false }
    } else if (inInstanceDetail) {
        BackHandler { vm.selectInstance(null) }
    }

    val inSettingsSubPage = !showProfileManager && activeTab == "settings" && settingsCategory != null
    val settingsCategoryTitle = when (settingsCategory) {
        "account" -> "Account Settings"
        "display" -> "Display & performance"
        "memory" -> "Memory & storage"
        "java" -> "Java runtimes"
        "advanced" -> "Advanced"
        "device" -> "Device info & about"
        "developer" -> "Developer Options"
        else -> "Settings"
    }

    val topBarTitle = when {
        showProfileManager -> "Profile & skin"
        activeTab == "controls" -> "Controls"
        activeTab == "console" -> "Console"
        activeTab == "settings" -> settingsCategoryTitle
        else -> "TensorMC"
    }

    val frameColor = if (isDesktopWide) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surface
    val cardBorder = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f))

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = frameColor,
        topBar = {
            if (!inInstanceDetail) {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = topBarTitle,
                            style = MaterialTheme.typography.titleLarge,
                            letterSpacing = if (topBarTitle == "TensorMC") (-0.4).sp else (-0.2).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        if (showProfileManager) {
                            IconButton(onClick = { showProfileManager = false }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        } else if (inSettingsSubPage) {
                            IconButton(onClick = { settingsCategory = null }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        }
                    },
                    actions = {
                        if (!showProfileManager && activeTab != "settings") {
                            IconButton(
                                onClick = { showAccountDialog = true },
                                modifier = Modifier.padding(end = 8.dp)
                            ) {
                                ProfileAvatar(
                                    account = activeAccount,
                                    skinVersion = state.skinVersion,
                                    renderSkinAvatar = { path -> vm.renderSkinAvatar(path, 96) },
                                    size = 34.dp,
                                    showRing = true
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = frameColor,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    scrollBehavior = scrollBehavior
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHost) },
        bottomBar = {
            if (!isDesktopWide && !inInstanceDetail && !showProfileManager) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    tonalElevation = 0.dp
                ) {
                    NavigationBarItem(
                        selected = activeTab == "instances",
                        onClick = { activeTab = "instances" },
                        icon = { Icon(AppIcons.Apps, contentDescription = null) },
                        label = { Text("Instances") }
                    )
                    NavigationBarItem(
                        selected = activeTab == "controls",
                        onClick = { activeTab = "controls" },
                        icon = { Icon(AppIcons.Gamepad, contentDescription = null) },
                        label = { Text("Controls") }
                    )
                    if (showConsoleTab) {
                        NavigationBarItem(
                            selected = activeTab == "console",
                            onClick = { activeTab = "console" },
                            icon = { Icon(AppIcons.Terminal, contentDescription = null) },
                            label = { Text("Console") }
                        )
                    }
                    NavigationBarItem(
                        selected = activeTab == "settings",
                        onClick = { activeTab = "settings" },
                        icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                        label = { Text("Settings") }
                    )
                }
            }
        }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (isDesktopWide && !inInstanceDetail && !showProfileManager) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxHeight()
                ) {
                    Spacer(modifier = Modifier.height(12.dp))
                    NavigationRailItem(
                        selected = activeTab == "instances",
                        onClick = { activeTab = "instances" },
                        icon = { Icon(AppIcons.Apps, contentDescription = null) },
                        label = { Text("Instances") }
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    NavigationRailItem(
                        selected = activeTab == "controls",
                        onClick = { activeTab = "controls" },
                        icon = { Icon(AppIcons.Gamepad, contentDescription = null) },
                        label = { Text("Controls") }
                    )
                    if (showConsoleTab) {
                        Spacer(modifier = Modifier.height(12.dp))
                        NavigationRailItem(
                            selected = activeTab == "console",
                            onClick = { activeTab = "console" },
                            icon = { Icon(AppIcons.Terminal, contentDescription = null) },
                            label = { Text("Console") }
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    NavigationRailItem(
                        selected = activeTab == "settings",
                        onClick = { activeTab = "settings" },
                        icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                        label = { Text("Settings") }
                    )
                }
            }
            val paneModifier = if (isDesktopWide) {
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(
                        start = if (!inInstanceDetail && !showProfileManager) 0.dp else 16.dp,
                        end = 16.dp,
                        top = if (inInstanceDetail) 12.dp else 0.dp,
                        bottom = 16.dp
                    )
            } else {
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
            }
            Surface(
                shape = if (isDesktopWide) RoundedCornerShape(24.dp) else RoundedCornerShape(0.dp),
                color = MaterialTheme.colorScheme.surface,
                border = if (isDesktopWide) cardBorder else null,
                modifier = paneModifier
            ) {
                Box(
                    contentAlignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize()
                ) {
                    val useFullPane = activeTab == "instances" && !inInstanceDetail && !showProfileManager
                    val innerModifier = if (useFullPane) {
                        Modifier.fillMaxSize()
                    } else {
                        Modifier
                            .widthIn(max = 880.dp)
                            .fillMaxWidth()
                            .fillMaxHeight()
                    }
                    Box(modifier = innerModifier) {
                if (showProfileManager) {
                    AccountsScreen(
                        accounts = state.accounts,
                        deviceCodePrompt = state.deviceCodePrompt,
                        isSigningIn = state.isSigningIn,
                        authStatus = state.authStatus,
                        skinVersion = state.skinVersion,
                        isBusy = state.isBusy,
                        renderSkinPreview = { path, slim -> vm.renderSkinPreview(path, slim) },
                        renderSkinAvatar = { path -> vm.renderSkinAvatar(path, 96) },
                        onStartMicrosoftLogin = { vm.startMicrosoftLogin() },
                        onCancelMicrosoftLogin = { vm.cancelMicrosoftLogin() },
                        onRefreshMicrosoftAccount = { vm.refreshMicrosoftAccount(it) },
                        onAddOfflineAccount = { vm.addOfflineAccount(it) },
                        onSetActive = { vm.setActiveAccount(it) },
                        onRemove = { vm.removeAccount(it) },
                        onImportSkinPng = { importSkinLauncher.launch(arrayOf("image/png", "image/*")) },
                        onFetchSkinUsername = { vm.fetchActiveSkinByUsername(it) },
                        onSetSkinVariant = { vm.setActiveSkinVariant(it) },
                        onResetSkin = { vm.resetActiveSkin() }
                    )
                } else {
                    when (activeTab) {
                        "instances" -> {
                            if (selectedInstance != null) {
                                InstanceDetailScreen(
                                    instance = selectedInstance,
                                    globalSettings = state.globalSettings,
                                    fabricSupported = isFabricSupportedVersion(
                                        selectedInstance.minecraftVersion,
                                        state.fabricSupportedVersions
                                    ),
                                    contentVersion = state.contentVersion,
                                    isBusy = state.isBusy,
                                    loadWorlds = { vm.listWorlds(it) },
                                    loadMods = { vm.listMods(it) },
                                    loadResourcePacks = { vm.listResourcePacks(it) },
                                    loadScreenshots = { vm.listScreenshots(it) },
                                    loadFabricVersions = { vm.loadFabricVersions(it) },
                                    onInstallFabric = { vm.installFabric(selectedInstance, it) },
                                    onRemoveFabric = { vm.removeFabric(selectedInstance) },
                                    onImportMods = {
                                        importModsLauncher.launch(
                                            arrayOf("application/java-archive", "application/zip", "application/octet-stream", "*/*")
                                        )
                                    },
                                    onToggleMod = { vm.toggleModEnabled(selectedInstance, it) },
                                    onDeleteMod = { vm.deleteMod(selectedInstance, it) },
                                    onImportWorld = { importWorldLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                                    onExportWorld = { worldName ->
                                        pendingExportWorld = selectedInstance to worldName
                                        exportWorldLauncher.launch("$worldName.zip")
                                    },
                                    onDeleteWorld = { vm.deleteWorld(selectedInstance, it) },
                                    onImportResourcePack = { importPackLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                                    onDeleteResourcePack = { vm.deleteResourcePack(selectedInstance, it) },
                                    onSaveScreenshotToGallery = { path, name -> vm.saveScreenshotToGallery(path, name) },
                                    onDeleteScreenshot = { vm.deleteScreenshot(it) },
                                    onBack = { vm.selectInstance(null) },
                                    onSave = { id, n, g, notes, icon, oMem, minM, maxM, oArgs, args, ren, jre ->
                                        vm.updateInstance(id, n, g, notes, icon, oMem, minM, maxM, oArgs, args, ren, jre)
                                    },
                                    onSaveAndLaunch = { id, n, g, notes, icon, oMem, minM, maxM, oArgs, args, ren, jre ->
                                        vm.saveAndLaunchInstance(id, n, g, notes, icon, oMem, minM, maxM, oArgs, args, ren, jre)
                                    }
                                )
                            } else {
                                InstancesScreen(
                                    instances = state.instances,
                                    instanceSizes = state.instanceSizes,
                                    mcVersions = state.mcVersions,
                                    fabricSupportedVersions = state.fabricSupportedVersions,
                                    downloadProgress = state.downloadProgress,
                                    searchModpacks = { q, mc -> vm.searchModrinthModpacks(q, mc) },
                                    loadModpackVersions = { pid -> vm.loadModrinthPackVersions(pid) },
                                    onInstallModpack = { name, ver -> vm.installModrinthModpack(name, ver) },
                                    onSelectInstance = { vm.selectInstance(it.id) },
                                    onLaunchInstance = { vm.prepareAndLaunchInstance(it) },
                                    onCancelDownload = { vm.cancelActiveDownload() },
                                    onCreateInstance = { n, v, g, fabric -> vm.createInstance(n, v, g, fabric) },
                                    onImportMrpack = {
                                        importMrpackLauncher.launch(
                                            arrayOf("application/x-modrinth-modpack+zip", "application/zip", "application/octet-stream", "*/*")
                                        )
                                    },
                                    onDuplicateInstance = { vm.duplicateInstance(it.id, "${it.name} Copy") },
                                    onDeleteInstance = { vm.deleteInstance(it.id) },
                                    isDesktopWide = isDesktopWide
                                )
                            }
                        }
                        "console" -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                state.downloadProgress?.let { prog ->
                                    Surface(
                                        shape = RoundedCornerShape(24.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(16.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "${prog.completed}/${prog.total}: ${prog.label}",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                                )
                                                Button(
                                                    onClick = { vm.cancelActiveDownload() },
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
                                            val frac = if (prog.total > 0) prog.completed.toFloat() / prog.total.toFloat() else 0f
                                            LinearProgressIndicator(
                                                progress = { frac },
                                                modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                                            )
                                        }
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    FilledTonalButton(
                                        onClick = { vm.loadLatestInstanceLog(state.selectedInstanceId) },
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                    ) {
                                        Text("Load")
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            val crash = vm.readLatestCrashReport(state.selectedInstanceId)
                                            if (crash != null) {
                                                val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                cb.setPrimaryClip(ClipData.newPlainText("TensorMC Crash", crash))
                                                vm.showStatus("Copied crash report")
                                            } else {
                                                vm.showStatus("No crash report found")
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                    ) {
                                        Icon(AppIcons.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Crash")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val text = state.consoleLogs.joinToString("\n")
                                            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cb.setPrimaryClip(ClipData.newPlainText("TensorMC Console", text))
                                            vm.showStatus("Copied ${state.consoleLogs.size} log line(s)")
                                        },
                                        enabled = state.consoleLogs.isNotEmpty(),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                    ) {
                                        Text("Copy")
                                    }
                                    Spacer(modifier = Modifier.weight(1f))
                                    IconButton(
                                        onClick = { vm.clearConsoleLogs() },
                                        enabled = state.consoleLogs.isNotEmpty()
                                    ) {
                                        Icon(AppIcons.DeleteSweep, contentDescription = "Clear logs")
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(24.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    border = cardBorder,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f)
                                        .padding(bottom = 8.dp)
                                ) {
                                    if (state.consoleLogs.isEmpty()) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.fillMaxSize().padding(24.dp)
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier
                                                        .size(56.dp)
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                                ) {
                                                    Icon(
                                                        AppIcons.Terminal,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(28.dp)
                                                    )
                                                }
                                                Text(
                                                    text = "No logs yet",
                                                    style = MaterialTheme.typography.titleMedium
                                                )
                                                Text(
                                                    text = "Launch an instance or tap Load to view the latest log.",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    } else {
                                        SelectionContainer {
                                            LazyColumn(
                                                modifier = Modifier.fillMaxSize(),
                                                contentPadding = PaddingValues(16.dp),
                                                verticalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                items(state.consoleLogs) { line ->
                                                    Text(
                                                        text = line,
                                                        fontFamily = FontFamily.Monospace,
                                                        fontSize = 11.5.sp,
                                                        lineHeight = 15.sp,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        "controls" -> ControlsScreen(
                            config = state.controlsConfig,
                            onSetGamepadBinding = { input, action -> vm.setGamepadBinding(input, action) },
                            onResetGamepadBindings = { vm.resetGamepadBindings() },
                            onUpdateTouchLayout = { layout, custom -> vm.updateTouchLayout(layout, custom) },
                            onResetTouchLayout = { vm.resetTouchLayout() }
                        )
                        "settings" -> SettingsScreen(
                            dataRootPath = vm.dataRootPath,
                            instancesDirPath = state.instancesDirPath.ifBlank { vm.defaultInstancesDirPath },
                            isCustomInstancesDir = state.isCustomInstancesDir,
                            globalSettings = state.globalSettings,
                            jreInspection = state.jreInspection,
                            jreSlots = state.jreSlots,
                            storageBreakdown = state.storageBreakdown,
                            activeCategory = settingsCategory,
                            onSelectCategory = { settingsCategory = it },
                            activeAccount = activeAccount,
                            skinVersion = state.skinVersion,
                            renderSkinAvatar = { path -> vm.renderSkinAvatar(path, 128) },
                            accountSettingsContent = {
                                AccountsScreen(
                                    accounts = state.accounts,
                                    deviceCodePrompt = state.deviceCodePrompt,
                                    isSigningIn = state.isSigningIn,
                                    authStatus = state.authStatus,
                                    skinVersion = state.skinVersion,
                                    isBusy = state.isBusy,
                                    renderSkinPreview = { path, slim -> vm.renderSkinPreview(path, slim) },
                                    renderSkinAvatar = { path -> vm.renderSkinAvatar(path, 96) },
                                    onStartMicrosoftLogin = { vm.startMicrosoftLogin() },
                                    onCancelMicrosoftLogin = { vm.cancelMicrosoftLogin() },
                                    onRefreshMicrosoftAccount = { vm.refreshMicrosoftAccount(it) },
                                    onAddOfflineAccount = { vm.addOfflineAccount(it) },
                                    onSetActive = { vm.setActiveAccount(it) },
                                    onRemove = { vm.removeAccount(it) },
                                    onImportSkinPng = { importSkinLauncher.launch(arrayOf("image/png", "image/*")) },
                                    onFetchSkinUsername = { vm.fetchActiveSkinByUsername(it) },
                                    onSetSkinVariant = { vm.setActiveSkinVariant(it) },
                                    onResetSkin = { vm.resetActiveSkin() }
                                )
                            },
                            onSave = { minM, maxM, args, ren, jre, resScale, hudOp, pacing ->
                                vm.saveGlobalSettings(minM, maxM, args, ren, jre, resScale, hudOp, pacing)
                            },
                            onDownloadAndroidJre = { major -> vm.downloadOfficialJre(major) },
                            onImportJreRequest = { importJreLauncher.launch(arrayOf("*/*")) },
                            onPickInstancesDirRequest = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
                                    showAllFilesPrompt = true
                                } else {
                                    pickInstancesDirLauncher.launch(null)
                                }
                            },
                            onResetInstancesDir = { vm.setCustomInstancesDir("") },
                            showConsoleTab = showConsoleTab,
                            onToggleShowConsoleTab = { vm.setShowConsoleTab(it) },
                            onReplayInitialSetup = {
                                settingsCategory = null
                                vm.replayFirstTimeSetup()
                            }
                        )
                    }
                }
                    }
                }
            }
        }
    }

    if (showAllFilesPrompt) {
        AlertDialog(
            onDismissRequest = { showAllFilesPrompt = false },
            title = { Text("All files access required") },
            text = {
                Text("Minecraft's Java runtime needs direct folder access to save instances, worlds, and mods outside TensorMC's app storage. Enable All files access, then come back and pick your folder.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showAllFilesPrompt = false
                        val intent = Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:${context.packageName}")
                        )
                        runCatching { context.startActivity(intent) }.onFailure {
                            runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                        }
                    }
                ) {
                    Text("Open settings")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAllFilesPrompt = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showAccountDialog) {
        GoogleAccountSwitcherDialog(
            accounts = state.accounts,
            activeAccount = activeAccount,
            skinVersion = state.skinVersion,
            isDesktopWide = isDesktopWide,
            renderSkinAvatar = { path -> vm.renderSkinAvatar(path, 128) },
            onSwitchAccount = { idKey ->
                vm.setActiveAccount(idKey)
                showAccountDialog = false
            },
            onManageProfiles = {
                showAccountDialog = false
                showProfileManager = true
            },
            onSignInMicrosoft = {
                showAccountDialog = false
                showProfileManager = true
                vm.startMicrosoftLogin()
            },
            onAddProfile = {
                showAccountDialog = false
                showQuickAddAccount = true
            },
            onOpenSettings = {
                showAccountDialog = false
                showProfileManager = false
                activeTab = "settings"
            },
            onDismiss = { showAccountDialog = false }
        )
    }

    if (showQuickAddAccount) {
        var newName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showQuickAddAccount = false },
            title = { Text("Add offline profile") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Player name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.addOfflineAccount(newName)
                        showQuickAddAccount = false
                    }
                ) { Text("Add") }
            },
            dismissButton = {
                TextButton(onClick = { showQuickAddAccount = false }) { Text("Cancel") }
            }
        )
    }

    LaunchedEffect(showStartupSplash, state.initialLoadComplete) {
        if (showStartupSplash && state.initialLoadComplete) {
            kotlinx.coroutines.delay(1450L)
            showStartupSplash = false
        }
    }

    AnimatedVisibility(
        visible = showStartupSplash,
        exit = fadeOut(animationSpec = tween(durationMillis = 320))
    ) {
        val welcomeName = activeAccount?.profileName?.trim().orEmpty()
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 32.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(120.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.fillMaxSize(),
                        strokeWidth = 4.dp,
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        strokeCap = StrokeCap.Round
                    )
                    ProfileAvatar(
                        account = activeAccount,
                        skinVersion = state.skinVersion,
                        renderSkinAvatar = { path -> vm.renderSkinAvatar(path, 192) },
                        size = 94.dp,
                        showRing = false
                    )
                }
                Spacer(modifier = Modifier.height(22.dp))
                Text(
                    text = if (welcomeName.isNotBlank()) "Welcome back $welcomeName!" else "Welcome back!",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun GoogleAccountSwitcherDialog(
    accounts: List<AccountModel>,
    activeAccount: AccountModel?,
    skinVersion: Long,
    isDesktopWide: Boolean,
    renderSkinAvatar: (String) -> Bitmap?,
    onSwitchAccount: (String) -> Unit,
    onManageProfiles: () -> Unit,
    onSignInMicrosoft: () -> Unit,
    onAddProfile: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val activeKey = activeAccount?.let { it.profileId.ifBlank { it.profileName } }
    val otherAccounts = accounts.filter { it.profileId.ifBlank { it.profileName } != activeKey }
    val hasVerifiedMsa = accounts.any {
        it.type == "MSA" && it.ownsMinecraft && it.canPlayMinecraft && it.profileId.isNotBlank()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            contentAlignment = if (isDesktopWide) Alignment.TopEnd else Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .padding(
                    start = 24.dp,
                    end = if (isDesktopWide) 20.dp else 24.dp,
                    top = if (isDesktopWide) 60.dp else 24.dp,
                    bottom = 24.dp
                )
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 6.dp,
                shadowElevation = if (isDesktopWide) 12.dp else 4.dp,
                modifier = Modifier
                    .widthIn(max = 360.dp)
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
            ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "TensorMC",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = (-0.2).sp,
                        modifier = Modifier.align(Alignment.Center)
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.align(Alignment.CenterEnd).size(36.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (activeAccount != null) {
                            val hasCustomSkin = activeAccount.skinUrl.isNotBlank() && File(activeAccount.skinUrl).isFile
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                ProfileAvatar(
                                    account = activeAccount,
                                    skinVersion = skinVersion,
                                    renderSkinAvatar = renderSkinAvatar,
                                    size = 56.dp,
                                    showRing = true
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = activeAccount.profileName.ifBlank { "Player" },
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val acctType = if (activeAccount.type == "MSA") {
                                        if (activeAccount.ownsMinecraft && activeAccount.canPlayMinecraft) "Microsoft, Verified" else "Microsoft"
                                    } else {
                                        "Offline profile"
                                    }
                                    Text(
                                        text = if (hasCustomSkin) "$acctType, Custom skin" else "$acctType, Default skin",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Active",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            OutlinedButton(
                                onClick = onManageProfiles,
                                shape = CircleShape,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Manage profile & skin")
                            }
                        } else {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                            ) {
                                ProfileAvatar(
                                    account = null,
                                    skinVersion = skinVersion,
                                    renderSkinAvatar = renderSkinAvatar,
                                    size = 56.dp
                                )
                                Text(
                                    text = "Not signed in",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Sign in with a Microsoft account that owns Minecraft: Java Edition.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Button(
                                    onClick = onSignInMicrosoft,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Sign in with Microsoft")
                                }
                            }
                        }

                        if (otherAccounts.isNotEmpty()) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                otherAccounts.take(4).forEach { acc ->
                                    val idKey = acc.profileId.ifBlank { acc.profileName }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(16.dp))
                                            .clickable { onSwitchAccount(idKey) }
                                            .padding(horizontal = 6.dp, vertical = 8.dp)
                                    ) {
                                        ProfileAvatar(
                                            account = acc,
                                            skinVersion = skinVersion,
                                            renderSkinAvatar = renderSkinAvatar,
                                            size = 36.dp
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = acc.profileName.ifBlank { "Player" },
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = if (acc.type == "MSA") "Microsoft account" else "Offline profile",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (hasVerifiedMsa) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable { onAddProfile() }
                                    .padding(horizontal = 6.dp, vertical = 10.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Text(
                                    text = "Add offline profile",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Settings")
                    }
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            }
        }
    }
}
