package com.swoft.androidmc.ui

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.swoft.androidmc.AndroidMcApplication
import com.swoft.androidmc.auth.DeviceCodePrompt
import com.swoft.androidmc.auth.MicrosoftAuthManager
import com.swoft.androidmc.auth.OfflineAccountManager
import com.swoft.androidmc.auth.SkinManager
import com.swoft.androidmc.nativebridge.AccountModel
import com.swoft.androidmc.nativebridge.InstanceModel
import com.swoft.androidmc.nativebridge.JreInspectionModel
import com.swoft.androidmc.nativebridge.NativeCore
import com.swoft.androidmc.net.AssetDownloader
import com.swoft.androidmc.net.DownloadProgress
import com.swoft.androidmc.net.FabricLoaderEntry
import com.swoft.androidmc.net.FabricMetaService
import com.swoft.androidmc.net.MetaService
import com.swoft.androidmc.net.MetaVersionEntry
import com.swoft.androidmc.net.ModrinthPackResult
import com.swoft.androidmc.net.ModrinthPackVersion
import com.swoft.androidmc.net.ModrinthService
import com.swoft.androidmc.net.MrpackImporter
import com.swoft.androidmc.runtime.GameSurfaceActivity
import com.swoft.androidmc.runtime.JreManager
import com.swoft.androidmc.storage.ControlsConfig
import com.swoft.androidmc.storage.ControlsConfigStore
import com.swoft.androidmc.storage.GamepadAction
import com.swoft.androidmc.storage.GamepadInput
import com.swoft.androidmc.storage.TouchControlPlacement
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

data class StorageBreakdown(
    val instancesBytes: Long = 0L,
    val sharedBytes: Long = 0L,
    val jresBytes: Long = 0L,
    val deviceAvailableBytes: Long = 0L,
    val deviceTotalBytes: Long = 0L
) {
    val totalBytes: Long get() = instancesBytes + sharedBytes + jresBytes
}

data class WorldEntry(
    val folderName: String,
    val sizeBytes: Long,
    val lastModified: Long
)

data class ResourcePackEntry(
    val fileName: String,
    val sizeBytes: Long
)

data class ModEntry(
    val fileName: String,
    val sizeBytes: Long,
    val enabled: Boolean
)

data class ScreenshotEntry(
    val fileName: String,
    val filePath: String,
    val sizeBytes: Long,
    val lastModified: Long
)

internal fun formatByteSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}

internal fun isLegacyTexturePackVersion(mcVersion: String): Boolean {
    val parts = mcVersion.trim().split('.')
    val major = parts.getOrNull(0)?.toIntOrNull() ?: return false
    val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
    return major == 1 && minor <= 5
}

internal fun isFabricSupportedVersion(mcVersion: String, supportedSet: Set<String>): Boolean {
    if (mcVersion.isBlank()) return false
    if (supportedSet.isNotEmpty()) return mcVersion in supportedSet
    if (mcVersion.startsWith("26.")) return true
    val parts = mcVersion.split('.')
    val major = parts.getOrNull(0)?.toIntOrNull() ?: return false
    val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
    return major == 1 && minor >= 14
}

data class LauncherUiState(
    val instances: List<InstanceModel> = emptyList(),
    val instanceSizes: Map<String, Long> = emptyMap(),
    val storageBreakdown: StorageBreakdown = StorageBreakdown(),
    val selectedInstanceId: String? = null,
    val accounts: List<AccountModel> = emptyList(),
    val globalSettings: Map<String, String> = emptyMap(),
    val controlsConfig: ControlsConfig = ControlsConfig(),
    val jreInspection: JreInspectionModel = JreInspectionModel(false, "", "", "", "", "", ""),
    val jreSlots: Map<Int, JreInspectionModel> = emptyMap(),
    val mcVersions: List<MetaVersionEntry> = emptyList(),
    val fabricSupportedVersions: Set<String> = emptySet(),
    val downloadProgress: DownloadProgress? = null,
    val deviceCodePrompt: DeviceCodePrompt? = null,
    val isSigningIn: Boolean = false,
    val authStatus: String = "",
    val statusMessage: String = "",
    val consoleLogs: List<String> = emptyList(),
    val isBusy: Boolean = false,
    val skinVersion: Long = 0L,
    val contentVersion: Long = 0L,
    val setupCompleted: Boolean = true,
    val initialLoadComplete: Boolean = false,
    val instancesDirPath: String = "",
    val isCustomInstancesDir: Boolean = false
)

class AndroidMcViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as AndroidMcApplication
    private val storage = app.storage
    private val metaService = MetaService(storage)
    private val fabricMetaService = FabricMetaService()
    private val modrinthService = ModrinthService()
    private val mrpackImporter = MrpackImporter()
    private val downloader = AssetDownloader(storage)
    private val microsoftAuth = MicrosoftAuthManager()
    private val accountManager = OfflineAccountManager()
    private val skinManager = SkinManager(storage, application)
    private val jreManager = JreManager(storage)
    private val setupPrefs = application.getSharedPreferences("tensormc_setup", Context.MODE_PRIVATE)

    private val initialSetupCompleted = setupPrefs.getBoolean("completed", false)
    private val initialAccounts = runCatching { NativeCore.listAccounts() }.getOrDefault(emptyList())

    private val _state = MutableStateFlow(
        LauncherUiState(
            accounts = initialAccounts,
            setupCompleted = initialSetupCompleted
        )
    )
    val state: StateFlow<LauncherUiState> = _state.asStateFlow()
    private val launchInProgress = AtomicBoolean(false)
    @Volatile
    private var launchJob: Job? = null
    @Volatile
    private var authJob: Job? = null
    @Volatile
    private var lastLaunchedInstanceId: String? = null

    val dataRootPath: String get() = storage.dataRoot.absolutePath
    val defaultInstancesDirPath: String get() = File(storage.dataRoot, "instances").absolutePath

    init {
        refreshAll()
        loadMetaCatalogs()
    }

    fun refreshAll() {
        viewModelScope.launch(Dispatchers.IO) {
            val instances = NativeCore.listInstances()
            val accounts = NativeCore.listAccounts()
            val settings = NativeCore.getGlobalSettings()
            val controls = ControlsConfigStore.load(storage.dataRoot)
            val defaultJre = settings["DefaultJrePath"].orEmpty().ifBlank { storage.defaultJreDir.absolutePath }
            val jreSlots = jreManager.inspectInstalledSlots(defaultJre)
            val jreInfo = jreManager.inspect(defaultJre).takeIf { it.valid }
                ?: jreSlots[21]
                ?: jreSlots.values.firstOrNull()
                ?: jreManager.inspect(defaultJre)
            val selId = _state.value.selectedInstanceId?.takeIf { id -> instances.any { it.id == id } }
            val activeInstDir = NativeCore.getInstancesDir().ifBlank { defaultInstancesDirPath }
            val isCustomDir = activeInstDir != defaultInstancesDirPath
            storage.instancesDirOverride = if (isCustomDir) File(activeInstDir) else null
            val sizes = instances.associate { it.id to dirSizeBytes(File(it.rootDir)) }
            val (devAvail, devTotal) = runCatching {
                val stat = StatFs(storage.dataRoot.absolutePath)
                stat.availableBytes to stat.totalBytes
            }.getOrDefault(0L to 0L)
            val breakdown = StorageBreakdown(
                instancesBytes = sizes.values.sum(),
                sharedBytes = dirSizeBytes(storage.librariesDir) +
                    dirSizeBytes(storage.assetsDir) +
                    dirSizeBytes(storage.metaDir),
                jresBytes = dirSizeBytes(storage.runtimesDir),
                deviceAvailableBytes = devAvail,
                deviceTotalBytes = devTotal
            )
            _state.update {
                it.copy(
                    instances = instances,
                    instanceSizes = sizes,
                    storageBreakdown = breakdown,
                    selectedInstanceId = selId,
                    accounts = accounts,
                    globalSettings = settings,
                    controlsConfig = controls,
                    jreInspection = jreInfo,
                    jreSlots = jreSlots,
                    contentVersion = it.contentVersion + 1L,
                    initialLoadComplete = true,
                    instancesDirPath = activeInstDir,
                    isCustomInstancesDir = isCustomDir
                )
            }
        }
    }

    fun loadMetaCatalogs(force: Boolean = false) {
        viewModelScope.launch {
            val mc = metaService.fetchMinecraftVersions(force)
            val fabricSet = fabricMetaService.fetchSupportedGameVersions()
            _state.update {
                it.copy(
                    mcVersions = mc,
                    fabricSupportedVersions = if (fabricSet.isNotEmpty()) fabricSet else it.fabricSupportedVersions
                )
            }
        }
    }

    suspend fun searchModrinthModpacks(query: String, mcVersion: String = ""): Result<List<ModrinthPackResult>> {
        return modrinthService.searchFabricModpacks(query, mcVersion)
    }

    suspend fun loadModrinthPackVersions(projectId: String): Result<List<ModrinthPackVersion>> {
        return modrinthService.fetchModpackVersions(projectId)
    }

    fun installModrinthModpack(packName: String, version: ModrinthPackVersion) {
        if (!launchInProgress.compareAndSet(false, true)) {
            _state.update { it.copy(statusMessage = "Another install/launch is already in progress") }
            return
        }
        launchJob = viewModelScope.launch(Dispatchers.IO) {
            val tempPack = File(storage.cacheImportsDir, "mrpack_${System.currentTimeMillis()}.mrpack")
            try {
                storage.cacheImportsDir.mkdirs()
                _state.update {
                    it.copy(
                        isBusy = true,
                        downloadProgress = DownloadProgress(0, 1, "Downloading $packName ${version.versionNumber}..."),
                        statusMessage = "Downloading $packName..."
                    )
                }
                val dl = modrinthService.downloadFile(version.downloadUrl, tempPack)
                val file = dl.getOrElse { err ->
                    val msg = err.message ?: "Failed to download $packName"
                    appendLog("ERROR", msg)
                    _state.update { it.copy(isBusy = false, downloadProgress = null, statusMessage = msg) }
                    return@launch
                }
                importMrpackFileInternal(file)
            } catch (_: CancellationException) {
                _state.update { it.copy(isBusy = false, downloadProgress = null, statusMessage = "Modpack install cancelled") }
            } catch (t: Throwable) {
                val msg = "Modpack download failed: ${t.message ?: t::class.java.simpleName}"
                appendLog("ERROR", msg)
                _state.update { it.copy(isBusy = false, downloadProgress = null, statusMessage = msg) }
            } finally {
                if (tempPack.exists()) tempPack.delete()
                launchJob = null
                launchInProgress.set(false)
            }
        }
    }

    fun selectInstance(id: String?) {
        _state.update { it.copy(selectedInstanceId = id) }
    }

    fun createInstance(
        name: String,
        mcVersion: String,
        group: String,
        useFabric: Boolean = false,
        onComplete: ((Boolean, String) -> Unit)? = null
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(isBusy = true, statusMessage = "Creating instance $name...") }
            try {
                var selectedFabricVersion: String? = null
                if (useFabric) {
                    _state.update { it.copy(statusMessage = "Checking Fabric Loader for MC $mcVersion...") }
                    val versionsRes = fabricMetaService.fetchLoaderVersions(mcVersion)
                    val versions = versionsRes.getOrElse { err ->
                        val msg = err.message ?: "Unable to fetch Fabric versions for $mcVersion"
                        appendLog("ERROR", msg)
                        _state.update { it.copy(isBusy = false, statusMessage = msg) }
                        withContext(Dispatchers.Main) { onComplete?.invoke(false, msg) }
                        return@launch
                    }
                    selectedFabricVersion = versions.firstOrNull { it.stable }?.version
                        ?: versions.firstOrNull()?.version
                    if (selectedFabricVersion.isNullOrBlank()) {
                        val msg = "Fabric Loader is not available for Minecraft $mcVersion"
                        appendLog("ERROR", msg)
                        _state.update { it.copy(isBusy = false, statusMessage = msg) }
                        withContext(Dispatchers.Main) { onComplete?.invoke(false, msg) }
                        return@launch
                    }
                }

                metaService.ensureMinecraftVersionFile(mcVersion)
                val created = NativeCore.createInstance(name, mcVersion, group)
                if (created == null) {
                    val msg = "Failed to create instance '$name' ($mcVersion)"
                    appendLog("ERROR", msg)
                    _state.update { it.copy(isBusy = false, statusMessage = msg) }
                    withContext(Dispatchers.Main) { onComplete?.invoke(false, msg) }
                    return@launch
                }

                if (selectedFabricVersion != null) {
                    val profileRes = fabricMetaService.ensureLoaderProfile(
                        created.rootDir, mcVersion, selectedFabricVersion
                    )
                    if (profileRes.isFailure) {
                        NativeCore.deleteInstance(created.id)
                        File(created.rootDir).deleteRecursively()
                        val msg = profileRes.exceptionOrNull()?.message
                            ?: "Failed to fetch Fabric Loader profile"
                        appendLog("ERROR", msg)
                        _state.update { it.copy(isBusy = false, statusMessage = msg) }
                        withContext(Dispatchers.Main) { onComplete?.invoke(false, msg) }
                        return@launch
                    }
                    NativeCore.setFabricLoader(created.id, selectedFabricVersion)
                    appendLog(
                        "LAUNCHER",
                        "Created Fabric instance '${created.name}' (MC $mcVersion, Fabric $selectedFabricVersion)"
                    )
                    _state.update {
                        it.copy(
                            isBusy = false,
                            statusMessage = "Created '${created.name}' (Fabric $selectedFabricVersion)"
                        )
                    }
                } else {
                    appendLog("LAUNCHER", "Created instance '${created.name}' ($mcVersion)")
                    _state.update {
                        it.copy(isBusy = false, statusMessage = "Created '${created.name}'")
                    }
                }
                refreshAll()
                withContext(Dispatchers.Main) { onComplete?.invoke(true, "") }
            } catch (t: Throwable) {
                val msg = "${t::class.java.simpleName}: ${t.message ?: "creation failed"}"
                appendLog("ERROR", msg)
                _state.update { it.copy(isBusy = false, statusMessage = msg) }
                withContext(Dispatchers.Main) { onComplete?.invoke(false, msg) }
            }
        }
    }

    suspend fun loadFabricVersions(mcVersion: String): Result<List<FabricLoaderEntry>> {
        return fabricMetaService.fetchLoaderVersions(mcVersion)
    }

    fun installFabric(instance: InstanceModel, loaderVersion: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update {
                it.copy(
                    isBusy = true,
                    statusMessage = "Installing Fabric $loaderVersion on ${instance.name}..."
                )
            }
            val profileRes = fabricMetaService.ensureLoaderProfile(
                instance.rootDir, instance.minecraftVersion, loaderVersion
            )
            if (profileRes.isFailure) {
                val msg = profileRes.exceptionOrNull()?.message ?: "Failed to install Fabric $loaderVersion"
                appendLog("ERROR", msg)
                _state.update { it.copy(isBusy = false, statusMessage = msg) }
                return@launch
            }
            val ok = NativeCore.setFabricLoader(instance.id, loaderVersion)
            val msg = if (ok) {
                "Installed Fabric $loaderVersion on '${instance.name}'"
            } else {
                "Failed to save Fabric loader configuration"
            }
            appendLog(if (ok) "LAUNCHER" else "ERROR", msg)
            _state.update { it.copy(isBusy = false, statusMessage = msg) }
            refreshAll()
        }
    }

    fun importMrpackFromUri(sourceUri: Uri) {
        if (!launchInProgress.compareAndSet(false, true)) {
            _state.update { it.copy(statusMessage = "Another install/launch is already in progress") }
            return
        }
        launchJob = viewModelScope.launch(Dispatchers.IO) {
            val tempPack = File(storage.cacheImportsDir, "modpack_${System.currentTimeMillis()}.mrpack")
            try {
                storage.cacheImportsDir.mkdirs()
                _state.update { it.copy(isBusy = true, statusMessage = "Reading modpack archive...") }
                val input = app.contentResolver.openInputStream(sourceUri)
                    ?: throw IllegalStateException("Cannot open selected .mrpack file")
                input.use { src ->
                    FileOutputStream(tempPack).use { dst -> src.copyTo(dst) }
                }
                importMrpackFileInternal(tempPack)
            } catch (_: CancellationException) {
                _state.update { it.copy(isBusy = false, downloadProgress = null, statusMessage = "Modpack import cancelled") }
            } catch (t: Throwable) {
                val msg = "Modpack import failed: ${t.message ?: t::class.java.simpleName}"
                appendLog("ERROR", msg)
                _state.update { it.copy(isBusy = false, downloadProgress = null, statusMessage = msg) }
            } finally {
                if (tempPack.exists()) tempPack.delete()
                launchJob = null
                launchInProgress.set(false)
            }
        }
    }

    private suspend fun importMrpackFileInternal(tempPack: File) {
        var createdId: String? = null
        var createdRoot: String? = null
        try {
            val manifest = mrpackImporter.parseManifest(tempPack).getOrElse { err ->
                val msg = err.message ?: "Invalid .mrpack file"
                appendLog("ERROR", msg)
                _state.update { it.copy(isBusy = false, downloadProgress = null, statusMessage = msg) }
                return
            }

            val displayName = if (manifest.versionId.isNotBlank()) {
                "${manifest.name} ${manifest.versionId}"
            } else {
                manifest.name
            }
            appendLog(
                "LAUNCHER",
                "Importing modpack '$displayName' (MC ${manifest.mcVersion}, Fabric ${manifest.fabricLoaderVersion}, ${manifest.files.size} files)"
            )

            _state.update { it.copy(statusMessage = "Fetching metadata for MC ${manifest.mcVersion}...") }
            if (metaService.ensureMinecraftVersionFile(manifest.mcVersion) == null) {
                val msg = "Unable to fetch metadata for Minecraft ${manifest.mcVersion}"
                appendLog("ERROR", msg)
                _state.update { it.copy(isBusy = false, downloadProgress = null, statusMessage = msg) }
                return
            }

            val created = NativeCore.createInstance(displayName, manifest.mcVersion, "")
                ?: throw IllegalStateException("Failed to create instance '$displayName'")
            createdId = created.id
            createdRoot = created.rootDir

            val profileRes = fabricMetaService.ensureLoaderProfile(
                created.rootDir, manifest.mcVersion, manifest.fabricLoaderVersion
            )
            if (profileRes.isFailure) {
                throw IllegalStateException(
                    profileRes.exceptionOrNull()?.message
                        ?: "Failed to fetch Fabric Loader ${manifest.fabricLoaderVersion}"
                )
            }
            if (!NativeCore.setFabricLoader(created.id, manifest.fabricLoaderVersion)) {
                throw IllegalStateException("Failed to configure Fabric Loader on '${created.name}'")
            }

            _state.update { it.copy(statusMessage = "Applying modpack configs...") }
            val overrideCount = mrpackImporter.extractOverrides(tempPack, File(created.gameRoot))

            val dlRes = mrpackImporter.downloadFiles(
                manifest = manifest,
                gameRoot = File(created.gameRoot),
                overrideCount = overrideCount
            ) { progress ->
                _state.update { it.copy(downloadProgress = progress) }
            }
            _state.update { it.copy(downloadProgress = null) }

            val result = dlRes.getOrElse { err -> throw err }

            createdId = null
            createdRoot = null
            val disabledNote = if (result.disabledIncompatible.isNotEmpty()) {
                " (disabled for Android: ${result.disabledIncompatible.joinToString(", ")})"
            } else {
                ""
            }
            appendLog("LAUNCHER", "Imported '${created.name}' with ${result.downloadedCount} file(s)$disabledNote")
            _state.update {
                it.copy(
                    isBusy = false,
                    downloadProgress = null,
                    statusMessage = "Imported '${created.name}'",
                    contentVersion = it.contentVersion + 1L
                )
            }
            refreshAll()
        } catch (ce: CancellationException) {
            if (createdId != null) NativeCore.deleteInstance(createdId)
            if (createdRoot != null) File(createdRoot).deleteRecursively()
            _state.update { it.copy(isBusy = false, downloadProgress = null, statusMessage = "Modpack import cancelled") }
            refreshAll()
            throw ce
        } catch (t: Throwable) {
            if (createdId != null) NativeCore.deleteInstance(createdId)
            if (createdRoot != null) File(createdRoot).deleteRecursively()
            val msg = "Modpack import failed: ${t.message ?: t::class.java.simpleName}"
            appendLog("ERROR", msg)
            _state.update { it.copy(isBusy = false, downloadProgress = null, statusMessage = msg) }
            refreshAll()
        }
    }

    fun removeFabric(instance: InstanceModel) {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(isBusy = true, statusMessage = "Removing Fabric from ${instance.name}...") }
            fabricMetaService.removeLoaderProfile(instance.rootDir)
            val ok = NativeCore.removeFabricLoader(instance.id)
            val msg = if (ok) {
                "Reverted '${instance.name}' to Vanilla"
            } else {
                "Failed to remove Fabric from '${instance.name}'"
            }
            appendLog(if (ok) "LAUNCHER" else "ERROR", msg)
            _state.update { it.copy(isBusy = false, statusMessage = msg) }
            refreshAll()
        }
    }

    fun updateInstance(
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
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            NativeCore.updateInstance(
                id, name, group, notes, iconKey,
                overrideMem, minMem, maxMem,
                overrideArgs, jvmArgs, renderer, jrePath
            )
            refreshAll()
            _state.update { it.copy(statusMessage = "Instance saved") }
        }
    }

    fun saveAndLaunchInstance(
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
    ) {
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                NativeCore.updateInstance(
                    id, name, group, notes, iconKey,
                    overrideMem, minMem, maxMem,
                    overrideArgs, jvmArgs, renderer, jrePath
                )
                NativeCore.listInstances().firstOrNull { it.id == id }
            }
            refreshAll()
            if (updated != null) {
                prepareAndLaunchInstance(updated)
            }
        }
    }

    fun duplicateInstance(id: String, newName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            NativeCore.duplicateInstance(id, newName)
            refreshAll()
        }
    }

    fun deleteInstance(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val target = _state.value.instances.firstOrNull { it.id == id }
            val targetName = target?.name ?: id
            var freedBytes = 0L
            if (target != null) {
                freedBytes += dirSizeBytes(File(target.rootDir))
            }
            val execNatives = File(File(storage.runtimesDir, "natives"), id)
            freedBytes += dirSizeBytes(execNatives)

            NativeCore.deleteInstance(id)
            if (target != null) {
                File(target.rootDir).deleteRecursively()
            }
            if (execNatives.exists()) {
                execNatives.deleteRecursively()
            }
            if (_state.value.selectedInstanceId == id) {
                _state.update { it.copy(selectedInstanceId = null) }
            }

            freedBytes += pruneUnusedSharedFiles()
            val freedLabel = formatByteSize(freedBytes)
            val msg = "Deleted '$targetName' (freed $freedLabel)"
            appendLog("LAUNCHER", msg)
            _state.update { it.copy(statusMessage = msg) }
            refreshAll()
        }
    }

    private fun pruneUnusedSharedFiles(): Long {
        var freed = 0L
        val remaining = NativeCore.listInstances()
        val remainingIds = remaining.map { it.id }.toSet()

        val nativesRoot = File(storage.runtimesDir, "natives")
        nativesRoot.listFiles()?.forEach { child ->
            if (child.name !in remainingIds) {
                freed += dirSizeBytes(child)
                child.deleteRecursively()
            }
        }

        storage.cacheImportsDir.listFiles()?.forEach { child ->
            freed += dirSizeBytes(child)
            child.deleteRecursively()
        }

        val keepMcVersions = HashSet<String>()
        val keepLibPaths = HashSet<String>()
        val keepAssetIndexes = HashSet<String>()
        var canPruneShared = true

        for (inst in remaining) {
            keepMcVersions.add(inst.minecraftVersion)
            val plan = NativeCore.buildLaunchPlan(inst.id)
            if (plan == null) {
                canPruneShared = false
                break
            }
            val metaJson = File(File(storage.metaDir, "net.minecraft"), "${inst.minecraftVersion}.json")
            if (metaJson.isFile && plan.requiredDownloads.isEmpty() && plan.assetIndex == null) {
                canPruneShared = false
                break
            }
            plan.classpath.forEach { keepLibPaths.add(canonicalOrAbs(File(it))) }
            plan.requiredDownloads.forEach { dl ->
                if (dl.relativePath.isNotBlank()) {
                    keepLibPaths.add(canonicalOrAbs(File(storage.librariesDir, dl.relativePath)))
                }
            }
            plan.assetIndex?.id?.takeIf { it.isNotBlank() }?.let { keepAssetIndexes.add(it) }
        }

        if (!canPruneShared) return freed

        val keepHashes = HashSet<String>()
        val indexesDir = File(storage.assetsDir, "indexes")
        for (indexId in keepAssetIndexes) {
            val idxFile = File(indexesDir, "$indexId.json")
            if (!idxFile.isFile) continue
            val objects = runCatching { JSONObject(idxFile.readText()).optJSONObject("objects") }.getOrNull()
                ?: continue
            val keys = objects.keys()
            while (keys.hasNext()) {
                val hash = objects.optJSONObject(keys.next())?.optString("hash").orEmpty()
                if (hash.isNotBlank()) keepHashes.add(hash)
            }
        }

        freed += sweepFilesOutside(storage.librariesDir) { file ->
            canonicalOrAbs(file) in keepLibPaths
        }

        indexesDir.listFiles()?.forEach { file ->
            if (file.isFile && file.name.endsWith(".json")) {
                val id = file.name.removeSuffix(".json")
                if (id !in keepAssetIndexes) {
                    freed += file.length()
                    file.delete()
                }
            }
        }

        val virtualDir = File(storage.assetsDir, "virtual")
        virtualDir.listFiles()?.forEach { child ->
            if (child.name !in keepAssetIndexes) {
                freed += dirSizeBytes(child)
                child.deleteRecursively()
            }
        }

        val objectsDir = File(storage.assetsDir, "objects")
        freed += sweepFilesOutside(objectsDir) { file ->
            file.name in keepHashes
        }

        val mcMetaDir = File(storage.metaDir, "net.minecraft")
        mcMetaDir.listFiles()?.forEach { file ->
            if (file.isFile && file.name.endsWith(".json") && file.name != "index.json") {
                val ver = file.name.removeSuffix(".json")
                if (ver !in keepMcVersions) {
                    freed += file.length()
                    file.delete()
                }
            }
        }

        return freed
    }

    private fun sweepFilesOutside(root: File, keepPredicate: (File) -> Boolean): Long {
        if (!root.isDirectory) return 0L
        var freed = 0L
        fun walk(dir: File) {
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (child.isDirectory) {
                    walk(child)
                    if (child.listFiles().isNullOrEmpty()) {
                        child.delete()
                    }
                } else if (!keepPredicate(child)) {
                    val len = child.length()
                    if (child.delete()) freed += len
                }
            }
        }
        walk(root)
        return freed
    }

    private fun dirSizeBytes(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        var sum = 0L
        val stack = ArrayDeque<File>()
        stack.add(file)
        while (stack.isNotEmpty()) {
            val cur = stack.removeLast()
            val children = cur.listFiles() ?: continue
            for (c in children) {
                if (c.isDirectory) stack.add(c) else sum += c.length()
            }
        }
        return sum
    }

    private fun canonicalOrAbs(file: File): String {
        return runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
    }

    private fun packDirFor(instance: InstanceModel): File {
        val folder = if (isLegacyTexturePackVersion(instance.minecraftVersion)) "texturepacks" else "resourcepacks"
        return File(instance.gameRoot, folder)
    }

    private fun sanitizeFileName(raw: String, fallback: String): String {
        val cleaned = raw.trim().replace(Regex("[^A-Za-z0-9._\\- ()]"), "_").trim('.', ' ')
        return if (cleaned.isBlank()) fallback else cleaned
    }

    private fun resolveDisplayName(uri: Uri, fallback: String): String {
        var name: String? = null
        runCatching {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) name = cursor.getString(idx)
                }
            }
        }
        return name?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: fallback
    }

    fun listWorlds(instance: InstanceModel): List<WorldEntry> {
        val savesDir = File(instance.gameRoot, "saves")
        if (!savesDir.isDirectory) return emptyList()
        return savesDir.listFiles()
            ?.filter { it.isDirectory && File(it, "level.dat").isFile }
            ?.map { dir ->
                WorldEntry(
                    folderName = dir.name,
                    sizeBytes = dirSizeBytes(dir),
                    lastModified = File(dir, "level.dat").lastModified().coerceAtLeast(dir.lastModified())
                )
            }
            ?.sortedByDescending { it.lastModified }
            ?: emptyList()
    }

    fun exportWorldToUri(instance: InstanceModel, folderName: String, destUri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(isBusy = true, statusMessage = "Exporting '$folderName'...") }
            try {
                val savesDir = File(instance.gameRoot, "saves")
                val worldDir = File(savesDir, folderName)
                val savesCanon = canonicalOrAbs(savesDir)
                val worldCanon = canonicalOrAbs(worldDir)
                if (!worldDir.isDirectory || !worldCanon.startsWith(savesCanon + File.separator)) {
                    throw IllegalArgumentException("World not found")
                }
                val outStream = app.contentResolver.openOutputStream(destUri)
                    ?: throw IllegalStateException("Cannot write destination file")
                var totalPacked = 0L
                outStream.use { raw ->
                    ZipOutputStream(BufferedOutputStream(raw)).use { zos ->
                        val basePrefix = "${worldDir.name}/"
                        fun addTree(dir: File, relPrefix: String) {
                            val children = dir.listFiles() ?: return
                            for (child in children) {
                                if (child.name == "session.lock") continue
                                val entryName = relPrefix + child.name
                                if (child.isDirectory) {
                                    zos.putNextEntry(ZipEntry("$entryName/"))
                                    zos.closeEntry()
                                    addTree(child, "$entryName/")
                                } else {
                                    zos.putNextEntry(ZipEntry(entryName))
                                    child.inputStream().use { input ->
                                        totalPacked += input.copyTo(zos)
                                    }
                                    zos.closeEntry()
                                }
                            }
                        }
                        zos.putNextEntry(ZipEntry(basePrefix))
                        zos.closeEntry()
                        addTree(worldDir, basePrefix)
                    }
                }
                val msg = "Exported '$folderName' (${formatByteSize(totalPacked)})"
                appendLog("LAUNCHER", msg)
                _state.update { it.copy(isBusy = false, statusMessage = msg) }
            } catch (t: Throwable) {
                val msg = "World export failed: ${t.message ?: t::class.java.simpleName}"
                appendLog("ERROR", msg)
                _state.update { it.copy(isBusy = false, statusMessage = msg) }
            }
        }
    }

    fun importWorldFromUri(instance: InstanceModel, sourceUri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(isBusy = true, statusMessage = "Importing world...") }
            val tempZip = File(storage.cacheImportsDir, "world_${System.currentTimeMillis()}.zip")
            try {
                storage.cacheImportsDir.mkdirs()
                val input = app.contentResolver.openInputStream(sourceUri)
                    ?: throw IllegalStateException("Cannot open selected archive")
                input.use { src ->
                    FileOutputStream(tempZip).use { dst -> src.copyTo(dst) }
                }

                val savesDir = File(instance.gameRoot, "saves").apply { mkdirs() }
                val rawDisplay = resolveDisplayName(sourceUri, "ImportedWorld.zip")
                val fallbackName = sanitizeFileName(rawDisplay.removeSuffix(".zip").removeSuffix(".ZIP"), "ImportedWorld")

                var importedName = fallbackName
                ZipFile(tempZip).use { zf ->
                    val entries = zf.entries().toList()
                    val levelEntry = entries
                        .filter { !it.isDirectory }
                        .map { it.name.replace('\\', '/').trimStart('/') }
                        .filter { it == "level.dat" || it.endsWith("/level.dat") }
                        .minByOrNull { it.length }
                        ?: throw IllegalArgumentException("Not a valid Minecraft world (.zip missing level.dat)")

                    val stripPrefix = if (levelEntry == "level.dat") "" else levelEntry.removeSuffix("level.dat")
                    val candidateName = if (stripPrefix.isNotEmpty()) {
                        sanitizeFileName(stripPrefix.trimEnd('/').substringAfterLast('/'), fallbackName)
                    } else {
                        fallbackName
                    }

                    var targetDir = File(savesDir, candidateName)
                    var suffix = 2
                    while (targetDir.exists()) {
                        targetDir = File(savesDir, "$candidateName ($suffix)")
                        suffix++
                    }
                    targetDir.mkdirs()
                    importedName = targetDir.name
                    val targetCanon = canonicalOrAbs(targetDir) + File.separator

                    for (entry in entries) {
                        val norm = entry.name.replace('\\', '/').trimStart('/')
                        if (stripPrefix.isNotEmpty() && !norm.startsWith(stripPrefix)) continue
                        val rel = if (stripPrefix.isNotEmpty()) norm.removePrefix(stripPrefix) else norm
                        if (rel.isBlank() || rel.endsWith("session.lock")) continue
                        val outFile = File(targetDir, rel)
                        val outCanon = canonicalOrAbs(outFile)
                        if (!outCanon.startsWith(targetCanon)) continue
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            zf.getInputStream(entry).use { zin ->
                                FileOutputStream(outFile).use { fos -> zin.copyTo(fos) }
                            }
                        }
                    }
                }
                val msg = "Imported world '$importedName'"
                appendLog("LAUNCHER", msg)
                _state.update { it.copy(isBusy = false, statusMessage = msg, contentVersion = it.contentVersion + 1L) }
                refreshAll()
            } catch (t: Throwable) {
                val msg = "World import failed: ${t.message ?: t::class.java.simpleName}"
                appendLog("ERROR", msg)
                _state.update { it.copy(isBusy = false, statusMessage = msg) }
            } finally {
                tempZip.delete()
            }
        }
    }

    fun deleteWorld(instance: InstanceModel, folderName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val savesDir = File(instance.gameRoot, "saves")
            val worldDir = File(savesDir, folderName)
            val savesCanon = canonicalOrAbs(savesDir)
            val worldCanon = canonicalOrAbs(worldDir)
            if (worldDir.isDirectory && worldCanon.startsWith(savesCanon + File.separator)) {
                val freed = dirSizeBytes(worldDir)
                worldDir.deleteRecursively()
                val msg = "Deleted world '$folderName' (freed ${formatByteSize(freed)})"
                appendLog("LAUNCHER", msg)
                _state.update { it.copy(statusMessage = msg, contentVersion = it.contentVersion + 1L) }
                refreshAll()
            }
        }
    }

    fun listMods(instance: InstanceModel): List<ModEntry> {
        val dir = File(instance.gameRoot, "mods")
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles()
            ?.filter {
                it.isFile && (
                    it.name.endsWith(".jar", ignoreCase = true) ||
                        it.name.endsWith(".jar.disabled", ignoreCase = true)
                    )
            }
            ?.map {
                val enabled = !it.name.endsWith(".jar.disabled", ignoreCase = true)
                ModEntry(fileName = it.name, sizeBytes = it.length(), enabled = enabled)
            }
            ?.sortedBy { it.fileName.removeSuffix(".disabled").lowercase(Locale.US) }
            ?: emptyList()
    }

    fun importModsFromUris(instance: InstanceModel, sourceUris: List<Uri>) {
        if (sourceUris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(isBusy = true, statusMessage = "Importing ${sourceUris.size} mod(s)...") }
            val modsDir = File(instance.gameRoot, "mods").apply { mkdirs() }
            storage.cacheImportsDir.mkdirs()
            var imported = 0
            var failed = 0
            var firstError = ""
            for ((idx, sourceUri) in sourceUris.withIndex()) {
                val tempJar = File(storage.cacheImportsDir, "mod_${System.currentTimeMillis()}_$idx.jar")
                try {
                    val rawName = resolveDisplayName(sourceUri, "mod_$idx.jar")
                    val input = app.contentResolver.openInputStream(sourceUri)
                        ?: throw IllegalStateException("Cannot open $rawName")
                    input.use { src ->
                        FileOutputStream(tempJar).use { dst -> src.copyTo(dst) }
                    }
                    ZipFile(tempJar).use { zf ->
                        if (zf.size() == 0) throw IllegalArgumentException("$rawName is empty")
                    }
                    val stripped = rawName
                        .replace(Regex("\\.disabled$", RegexOption.IGNORE_CASE), "")
                        .replace(Regex("\\.jar$", RegexOption.IGNORE_CASE), "")
                    val base = sanitizeFileName(stripped, "mod_$idx")
                    var dest = File(modsDir, "$base.jar")
                    var suffix = 2
                    while (dest.exists() || File(modsDir, "${dest.name}.disabled").exists()) {
                        dest = File(modsDir, "$base ($suffix).jar")
                        suffix++
                    }
                    if (!tempJar.renameTo(dest)) {
                        tempJar.copyTo(dest, overwrite = true)
                    }
                    imported++
                    appendLog("LAUNCHER", "Imported mod '${dest.name}' into '${instance.name}'")
                } catch (t: Throwable) {
                    failed++
                    if (firstError.isBlank()) {
                        firstError = t.message ?: t::class.java.simpleName
                    }
                    appendLog("ERROR", "Mod import failed: ${t.message ?: t::class.java.simpleName}")
                } finally {
                    if (tempJar.exists()) tempJar.delete()
                }
            }
            val msg = when {
                failed == 0 -> "Imported $imported mod(s)"
                imported == 0 -> "Mod import failed: $firstError"
                else -> "Imported $imported mod(s), $failed failed: $firstError"
            }
            _state.update { it.copy(isBusy = false, statusMessage = msg, contentVersion = it.contentVersion + 1L) }
            refreshAll()
        }
    }

    fun toggleModEnabled(instance: InstanceModel, fileName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val modsDir = File(instance.gameRoot, "mods")
            val src = File(modsDir, fileName)
            val modsCanon = canonicalOrAbs(modsDir)
            if (!src.isFile || !canonicalOrAbs(src).startsWith(modsCanon + File.separator)) return@launch
            val isDisabled = src.name.endsWith(".jar.disabled", ignoreCase = true)
            val targetName = if (isDisabled) {
                src.name.dropLast(".disabled".length)
            } else {
                "${src.name}.disabled"
            }
            val dst = File(modsDir, targetName)
            if (dst.exists()) {
                _state.update { it.copy(statusMessage = "Cannot toggle: '${dst.name}' already exists") }
                return@launch
            }
            if (src.renameTo(dst)) {
                val action = if (isDisabled) "Enabled" else "Disabled"
                val display = dst.name.replace(Regex("\\.disabled$", RegexOption.IGNORE_CASE), "")
                _state.update {
                    it.copy(
                        statusMessage = "$action '$display'",
                        contentVersion = it.contentVersion + 1L
                    )
                }
                refreshAll()
            }
        }
    }

    fun deleteMod(instance: InstanceModel, fileName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val modsDir = File(instance.gameRoot, "mods")
            val file = File(modsDir, fileName)
            val modsCanon = canonicalOrAbs(modsDir)
            if (file.isFile && canonicalOrAbs(file).startsWith(modsCanon + File.separator)) {
                val freed = file.length()
                file.delete()
                val msg = "Removed mod '$fileName' (freed ${formatByteSize(freed)})"
                appendLog("LAUNCHER", msg)
                _state.update { it.copy(statusMessage = msg, contentVersion = it.contentVersion + 1L) }
                refreshAll()
            }
        }
    }

    fun listResourcePacks(instance: InstanceModel): List<ResourcePackEntry> {
        val dir = packDirFor(instance)
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles()
            ?.filter {
                it.isFile &&
                    it.name.endsWith(".zip", ignoreCase = true) &&
                    !it.name.equals("AndroidMC_Skin.zip", ignoreCase = true)
            }
            ?.map { ResourcePackEntry(fileName = it.name, sizeBytes = it.length()) }
            ?.sortedBy { it.fileName.lowercase(Locale.US) }
            ?: emptyList()
    }

    fun importResourcePackFromUri(instance: InstanceModel, sourceUri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(isBusy = true, statusMessage = "Importing pack...") }
            val tempZip = File(storage.cacheImportsDir, "pack_${System.currentTimeMillis()}.zip")
            try {
                storage.cacheImportsDir.mkdirs()
                val input = app.contentResolver.openInputStream(sourceUri)
                    ?: throw IllegalStateException("Cannot open selected file")
                input.use { src ->
                    FileOutputStream(tempZip).use { dst -> src.copyTo(dst) }
                }
                ZipFile(tempZip).use { zf ->
                    if (zf.size() == 0) throw IllegalArgumentException("Archive is empty")
                }
                val rawName = resolveDisplayName(sourceUri, "resourcepack.zip")
                val base = sanitizeFileName(rawName.removeSuffix(".zip").removeSuffix(".ZIP"), "resourcepack")
                val safeBase = if (base.equals("AndroidMC_Skin", ignoreCase = true)) "${base}_user" else base
                val dir = packDirFor(instance).apply { mkdirs() }
                var dest = File(dir, "$safeBase.zip")
                var suffix = 2
                while (dest.exists()) {
                    dest = File(dir, "$safeBase ($suffix).zip")
                    suffix++
                }
                tempZip.copyTo(dest, overwrite = true)
                val msg = "Added '${dest.name}' (enable in Options → Resource Packs)"
                appendLog("LAUNCHER", msg)
                _state.update { it.copy(isBusy = false, statusMessage = msg, contentVersion = it.contentVersion + 1L) }
                refreshAll()
            } catch (t: Throwable) {
                val msg = "Pack import failed: ${t.message ?: t::class.java.simpleName}"
                appendLog("ERROR", msg)
                _state.update { it.copy(isBusy = false, statusMessage = msg) }
            } finally {
                tempZip.delete()
            }
        }
    }

    fun deleteResourcePack(instance: InstanceModel, fileName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            if (fileName.equals("AndroidMC_Skin.zip", ignoreCase = true)) return@launch
            val dir = packDirFor(instance)
            val target = File(dir, fileName)
            val dirCanon = canonicalOrAbs(dir)
            val targetCanon = canonicalOrAbs(target)
            if (target.isFile && targetCanon.startsWith(dirCanon + File.separator)) {
                val freed = target.length()
                target.delete()
                val msg = "Removed '$fileName' (freed ${formatByteSize(freed)})"
                appendLog("LAUNCHER", msg)
                _state.update { it.copy(statusMessage = msg, contentVersion = it.contentVersion + 1L) }
                refreshAll()
            }
        }
    }

    fun listScreenshots(instance: InstanceModel): List<ScreenshotEntry> {
        val dir = File(instance.gameRoot, "screenshots")
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".png", ignoreCase = true) }
            ?.map {
                ScreenshotEntry(
                    fileName = it.name,
                    filePath = it.absolutePath,
                    sizeBytes = it.length(),
                    lastModified = it.lastModified()
                )
            }
            ?.sortedByDescending { it.lastModified }
            ?: emptyList()
    }

    fun saveScreenshotToGallery(filePath: String, fileName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val src = File(filePath)
                if (!src.isFile) throw IllegalArgumentException("Screenshot file missing")
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/TensorMC")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = app.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Unable to create gallery entry")
                try {
                    val out = resolver.openOutputStream(uri)
                        ?: throw IllegalStateException("Cannot write gallery image")
                    out.use { dst -> src.inputStream().use { inp -> inp.copyTo(dst) } }
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                } catch (t: Throwable) {
                    resolver.delete(uri, null, null)
                    throw t
                }
                _state.update { it.copy(statusMessage = "Saved '$fileName' to Pictures/TensorMC") }
            } catch (t: Throwable) {
                val msg = "Gallery save failed: ${t.message ?: t::class.java.simpleName}"
                appendLog("ERROR", msg)
                _state.update { it.copy(statusMessage = msg) }
            }
        }
    }

    fun deleteScreenshot(filePath: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val file = File(filePath)
            if (file.isFile && file.delete()) {
                _state.update {
                    it.copy(
                        statusMessage = "Deleted screenshot '${file.name}'",
                        contentVersion = it.contentVersion + 1L
                    )
                }
                refreshAll()
            }
        }
    }

    fun cancelActiveDownload() {
        downloader.cancelAll()
        mrpackImporter.cancelAll()
        jreManager.cancelDownload()
        launchJob?.cancel()
        launchJob = null
        launchInProgress.set(false)
        _state.update {
            it.copy(
                isBusy = false,
                downloadProgress = null,
                statusMessage = "Download cancelled"
            )
        }
        appendLog("LAUNCHER", "Download cancelled by user")
    }

    private fun hasVerifiedMinecraftAccount(accounts: List<AccountModel>): Boolean {
        return accounts.any {
            it.type == "MSA" && it.ownsMinecraft && it.canPlayMinecraft && it.profileId.isNotBlank()
        }
    }

    fun prepareAndLaunchInstance(instance: InstanceModel, quickPlayServer: String = "") {
        if (!launchInProgress.compareAndSet(false, true)) {
            _state.update { it.copy(statusMessage = "Another install/launch is already in progress") }
            return
        }
        launchJob = viewModelScope.launch {
            try {
                val accounts = withContext(Dispatchers.IO) { NativeCore.listAccounts() }
                if (!hasVerifiedMinecraftAccount(accounts)) {
                    val msg = "Sign in with a Microsoft account that owns Minecraft: Java Edition under your profile icon to play."
                    appendLog("ERROR", msg)
                    _state.update { it.copy(isBusy = false, statusMessage = msg, authStatus = msg) }
                    return@launch
                }
                val activeAcc = accounts.firstOrNull { it.active }
                    ?: accounts.first { it.type == "MSA" && it.ownsMinecraft && it.canPlayMinecraft && it.profileId.isNotBlank() }
                if (activeAcc.type == "MSA") {
                    val nowSec = System.currentTimeMillis() / 1000L
                    val needsRefresh = !activeAcc.ownsMinecraft ||
                        !activeAcc.canPlayMinecraft ||
                        activeAcc.yggExp <= 0L ||
                        nowSec >= activeAcc.yggExp - 300L
                    if (needsRefresh) {
                        _state.update {
                            it.copy(
                                isBusy = true,
                                statusMessage = "Refreshing Microsoft session for ${activeAcc.profileName}..."
                            )
                        }
                        appendLog("LAUNCHER", "Refreshing Microsoft session for ${activeAcc.profileName}...")
                        val refreshRes = microsoftAuth.refreshAccount(activeAcc) { st ->
                            _state.update { it.copy(statusMessage = st) }
                        }
                        if (refreshRes.isFailure) {
                            val err = refreshRes.exceptionOrNull()?.message
                                ?: "Microsoft session expired. Please sign in again under your profile icon."
                            appendLog("ERROR", err)
                            _state.update { it.copy(isBusy = false, statusMessage = err, authStatus = err) }
                            return@launch
                        }
                        refreshAll()
                        val updatedAccounts = withContext(Dispatchers.IO) { NativeCore.listAccounts() }
                        if (!hasVerifiedMinecraftAccount(updatedAccounts)) {
                            val err = "Minecraft: Java Edition ownership could not be verified for this account."
                            appendLog("ERROR", err)
                            _state.update { it.copy(isBusy = false, statusMessage = err, authStatus = err) }
                            return@launch
                        }
                    }
                }

                _state.update { it.copy(isBusy = true, statusMessage = "Resolving metadata for ${instance.name}...") }
                val fabricTag = if (instance.isFabric) ", Fabric ${instance.fabricLoaderVersion}" else ""
                appendLog("LAUNCHER", "Preparing launch for '${instance.name}' (${instance.minecraftVersion}$fabricTag)")

                appendLog("LAUNCHER", "Fetching Mojang metadata: Minecraft ${instance.minecraftVersion}")
                val metaFile = metaService.ensureMinecraftVersionFile(instance.minecraftVersion)
                if (metaFile == null) {
                    val err = "Unable to fetch metadata for Minecraft ${instance.minecraftVersion}"
                    appendLog("ERROR", err)
                    _state.update { it.copy(isBusy = false, statusMessage = err) }
                    return@launch
                }

                val fabricVer = instance.fabricLoaderVersion
                if (fabricVer.isNotBlank() &&
                    !fabricMetaService.hasValidProfile(instance.rootDir, instance.minecraftVersion, fabricVer)
                ) {
                    appendLog("LAUNCHER", "Fetching Fabric metadata: Fabric $fabricVer (MC ${instance.minecraftVersion})")
                    val fabricRes = fabricMetaService.ensureLoaderProfile(
                        instance.rootDir, instance.minecraftVersion, fabricVer
                    )
                    if (fabricRes.isFailure) {
                        val err = fabricRes.exceptionOrNull()?.message
                            ?: "Unable to fetch Fabric $fabricVer metadata"
                        appendLog("ERROR", err)
                        _state.update { it.copy(isBusy = false, statusMessage = err) }
                        return@launch
                    }
                }

                appendLog("LAUNCHER", "Building launch plan...")
                var plan = withContext(Dispatchers.IO) {
                    NativeCore.buildLaunchPlan(instance.id, quickPlayServer, "")
                }
                if (plan == null) {
                    appendLog("ERROR", "Unable to build launch plan for ${instance.id}")
                    _state.update { it.copy(isBusy = false, statusMessage = "Launch plan error") }
                    return@launch
                }

                var jreCheck = withContext(Dispatchers.IO) { jreManager.inspect(plan.jreDir) }
                val requiredSlot = JreManager.requiredSlotFor(plan.recommendedJavaMajor)
                val installedMajor = if (jreCheck.valid) JreManager.parseJavaMajor(jreCheck.javaVersion) else 0
                val needsInstall = !jreCheck.valid ||
                    (requiredSlot == 8 && installedMajor != 8) ||
                    (requiredSlot > 8 && installedMajor < plan.recommendedJavaMajor)

                if (needsInstall && instance.jrePath.isBlank()) {
                    appendLog("LAUNCHER", "MC ${instance.minecraftVersion} requires Java $requiredSlot; auto-installing 16KB ARM64 JRE $requiredSlot...")
                    _state.update {
                        it.copy(
                            downloadProgress = DownloadProgress(0, 1, "Downloading Android JRE $requiredSlot (16KB)..."),
                            statusMessage = "Installing Android JRE $requiredSlot..."
                        )
                    }
                    val jreRes = jreManager.downloadAndroidJre(requiredSlot) { st ->
                        _state.update { it.copy(downloadProgress = DownloadProgress(0, 1, st), statusMessage = st) }
                    }
                    _state.update { it.copy(downloadProgress = null) }
                    if (jreRes.isFailure) {
                        val err = jreRes.exceptionOrNull()?.message ?: "Failed to install Android JRE $requiredSlot"
                        appendLog("ERROR", err)
                        _state.update { it.copy(isBusy = false, statusMessage = err) }
                        return@launch
                    }
                    appendLog("LAUNCHER", "Installed Android JRE $requiredSlot (${jreRes.getOrThrow().javaVersion})")
                    refreshAll()
                    plan = withContext(Dispatchers.IO) {
                        NativeCore.buildLaunchPlan(instance.id, quickPlayServer, "")
                    } ?: run {
                        appendLog("ERROR", "Unable to rebuild launch plan for ${instance.id}")
                        _state.update { it.copy(isBusy = false, statusMessage = "Launch plan error") }
                        return@launch
                    }
                    jreCheck = withContext(Dispatchers.IO) { jreManager.inspect(plan.jreDir) }
                }

                if (!jreCheck.valid) {
                    appendLog("ERROR", jreCheck.error)
                    _state.update {
                        it.copy(
                            isBusy = false,
                            jreInspection = jreCheck,
                            statusMessage = "Install Android JRE $requiredSlot in Settings to launch"
                        )
                    }
                    return@launch
                }

                val finalMajor = JreManager.parseJavaMajor(jreCheck.javaVersion)
                if ((requiredSlot == 8 && finalMajor != 8) || (requiredSlot > 8 && finalMajor in 1 until plan.recommendedJavaMajor)) {
                    val msg = "MC ${instance.minecraftVersion} requires Java $requiredSlot, but Java $finalMajor is configured."
                    appendLog("ERROR", msg)
                    _state.update { it.copy(isBusy = false, statusMessage = msg) }
                    return@launch
                }

                appendLog("LAUNCHER", "Verifying ${plan.requiredDownloads.size} libraries and game assets...")
                val dlResult = downloader.downloadMissingFiles(plan) { progress ->
                    _state.update { it.copy(downloadProgress = progress) }
                }
                _state.update { it.copy(downloadProgress = null) }

                if (dlResult.isFailure) {
                    val err = dlResult.exceptionOrNull()?.message ?: "Download failed"
                    appendLog("ERROR", err)
                    _state.update { it.copy(isBusy = false, statusMessage = err) }
                    return@launch
                }

                val settings = withContext(Dispatchers.IO) { NativeCore.getGlobalSettings() }
                withContext(Dispatchers.IO) {
                    val activeAcc = NativeCore.listAccounts().firstOrNull { it.active }
                        ?: NativeCore.listAccounts().firstOrNull()
                    skinManager.syncSkinToInstance(activeAcc, instance)
                }
                val resScale = normalizeResolutionScale(settings["ResolutionScale"]?.toIntOrNull() ?: 100)
                val hudOp = (settings["HudOpacity"]?.toIntOrNull() ?: 100).coerceIn(30, 100)
                val fpsMode = when (settings["FramePacing"].orEmpty()) {
                    "display", "60", "uncapped" -> settings["FramePacing"].orEmpty()
                    else -> if (settings["UncappedFps"] == "1") "uncapped" else "display"
                }
                val heapArgs = plan.jvmArgs.filter { it.startsWith("-Xms") || it.startsWith("-Xmx") }.joinToString(" ")
                _state.update { it.copy(isBusy = false, statusMessage = "Launching ${instance.name}...") }
                appendLog(
                    "LAUNCHER",
                    "Starting isolated :game process (Java ${jreCheck.javaVersion}, $heapArgs, scale=$resScale%, pacing=$fpsMode, renderer=${plan.renderer})"
                )

                lastLaunchedInstanceId = instance.id
                val intent = Intent(app, GameSurfaceActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra(GameSurfaceActivity.EXTRA_INSTANCE_ID, instance.id)
                    putExtra(GameSurfaceActivity.EXTRA_INSTANCE_NAME, instance.name)
                    putExtra(GameSurfaceActivity.EXTRA_QUICKPLAY_SERVER, quickPlayServer)
                    putExtra(GameSurfaceActivity.EXTRA_RESOLUTION_SCALE, resScale)
                    putExtra(GameSurfaceActivity.EXTRA_HUD_OPACITY, hudOp)
                    putExtra(GameSurfaceActivity.EXTRA_FRAME_PACING, fpsMode)
                }
                app.startActivity(intent)
            } catch (_: CancellationException) {
                _state.update { it.copy(isBusy = false, downloadProgress = null) }
            } catch (t: Throwable) {
                val msg = "${t::class.java.simpleName}: ${t.message ?: "unexpected launch failure"}"
                appendLog("FATAL", msg)
                _state.update { it.copy(isBusy = false, downloadProgress = null, statusMessage = msg) }
            } finally {
                launchJob = null
                launchInProgress.set(false)
            }
        }
    }

    fun loadLatestInstanceLog(instanceId: String?) {
        val list = _state.value.instances
        val inst = list.firstOrNull { it.id == instanceId }
            ?: list.firstOrNull { it.id == lastLaunchedInstanceId }
            ?: list.maxByOrNull { File(it.gameRoot, "latest_launch.log").lastModified() }
            ?: list.firstOrNull()
            ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val collected = ArrayList<String>()
            val launchLog = File(inst.gameRoot, "latest_launch.log")
            if (launchLog.exists()) {
                val lines = runCatching { launchLog.readLines().takeLast(120) }.getOrDefault(emptyList())
                if (lines.isNotEmpty()) {
                    val fabricSuffix = if (inst.isFabric) ", Fabric ${inst.fabricLoaderVersion}" else ""
                    collected.add("--- Last :game launch log (${inst.name}, MC ${inst.minecraftVersion}$fabricSuffix) ---")
                    collected.addAll(lines)
                }
            }
            val mcLog = File(File(inst.gameRoot, "logs"), "latest.log")
            if (mcLog.exists()) {
                val lines = runCatching { mcLog.readLines().takeLast(120) }.getOrDefault(emptyList())
                if (lines.isNotEmpty()) {
                    collected.add("--- Minecraft logs/latest.log ---")
                    collected.addAll(lines)
                }
            }
            val crashDir = File(inst.gameRoot, "crash-reports")
            val newestCrash = crashDir.listFiles()?.maxByOrNull { it.lastModified() }
            if (newestCrash != null && newestCrash.isFile) {
                val lines = runCatching { newestCrash.readLines().take(60) }.getOrDefault(emptyList())
                if (lines.isNotEmpty()) {
                    collected.add("--- Crash Report: ${newestCrash.name} ---")
                    collected.addAll(lines)
                }
            }
            if (collected.isNotEmpty()) {
                _state.update { cur -> cur.copy(consoleLogs = collected.takeLast(400)) }
            }
        }
    }

    fun readLatestCrashReport(instanceId: String?): String? {
        val list = _state.value.instances
        val inst = list.firstOrNull { it.id == instanceId }
            ?: list.firstOrNull { it.id == lastLaunchedInstanceId }
            ?: list.maxByOrNull { File(it.gameRoot, "latest_launch.log").lastModified() }
            ?: list.firstOrNull()
            ?: return null
        val crashDir = File(inst.gameRoot, "crash-reports")
        val newestCrash = crashDir.listFiles()?.maxByOrNull { it.lastModified() }
        val launchLog = File(inst.gameRoot, "latest_launch.log")
        val shimLines = if (launchLog.exists()) {
            runCatching { launchLog.readLines().filter { it.contains("[VulkanShim]") }.take(20) }.getOrDefault(emptyList())
        } else emptyList()
        if (newestCrash != null && newestCrash.isFile) {
            val lines = runCatching { newestCrash.readLines().take(120) }.getOrNull()
            if (!lines.isNullOrEmpty()) {
                val sb = StringBuilder()
                if (shimLines.isNotEmpty()) {
                    sb.append(shimLines.joinToString("\n")).append("\n")
                }
                sb.append("--- Crash Report: ").append(newestCrash.name).append(" ---\n")
                sb.append(lines.joinToString("\n"))
                return sb.toString()
            }
        }
        if (launchLog.exists()) {
            val lines = runCatching { launchLog.readLines().takeLast(80) }.getOrNull()
            if (!lines.isNullOrEmpty()) {
                return "--- Launch Log (${inst.name}) ---\n" + lines.joinToString("\n")
            }
        }
        return null
    }

    fun startMicrosoftLogin() {
        authJob?.cancel()
        microsoftAuth.cancelActive()
        authJob = viewModelScope.launch {
            try {
                _state.update {
                    it.copy(
                        isSigningIn = true,
                        deviceCodePrompt = null,
                        authStatus = "Requesting Microsoft device code..."
                    )
                }
                val codeRes = microsoftAuth.requestDeviceCode()
                if (codeRes.isFailure) {
                    val err = codeRes.exceptionOrNull()?.message ?: "Unable to start Microsoft sign-in"
                    appendLog("ERROR", err)
                    _state.update {
                        it.copy(
                            isSigningIn = false,
                            deviceCodePrompt = null,
                            authStatus = err,
                            statusMessage = err
                        )
                    }
                    return@launch
                }
                val prompt = codeRes.getOrThrow()
                _state.update {
                    it.copy(
                        deviceCodePrompt = prompt,
                        authStatus = "Waiting for sign-in at ${prompt.verificationUri} with code ${prompt.userCode}..."
                    )
                }
                val loginRes = microsoftAuth.completeDeviceCodeLogin(prompt) { st ->
                    _state.update { it.copy(authStatus = st) }
                }
                if (loginRes.isSuccess) {
                    val name = loginRes.getOrThrow()
                    val msg = "Signed in as $name (Verified Minecraft: Java Edition)"
                    appendLog("LAUNCHER", msg)
                    _state.update {
                        it.copy(
                            isSigningIn = false,
                            deviceCodePrompt = null,
                            authStatus = msg,
                            statusMessage = "Signed in as $name",
                            skinVersion = it.skinVersion + 1L
                        )
                    }
                    refreshAll()
                } else {
                    val err = loginRes.exceptionOrNull()?.message ?: "Microsoft sign-in failed"
                    appendLog("ERROR", err)
                    _state.update {
                        it.copy(
                            isSigningIn = false,
                            deviceCodePrompt = null,
                            authStatus = err,
                            statusMessage = err
                        )
                    }
                }
            } catch (_: CancellationException) {
                _state.update {
                    it.copy(
                        isSigningIn = false,
                        deviceCodePrompt = null,
                        authStatus = "Microsoft sign-in cancelled"
                    )
                }
            } finally {
                authJob = null
            }
        }
    }

    fun cancelMicrosoftLogin() {
        microsoftAuth.cancelActive()
        authJob?.cancel()
        authJob = null
        _state.update {
            it.copy(
                isSigningIn = false,
                deviceCodePrompt = null,
                authStatus = "Microsoft sign-in cancelled"
            )
        }
    }

    fun refreshMicrosoftAccount(account: AccountModel) {
        if (account.type != "MSA") return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, authStatus = "Refreshing ${account.profileName}...") }
            val res = microsoftAuth.refreshAccount(account) { st ->
                _state.update { it.copy(authStatus = st) }
            }
            val msg = if (res.isSuccess) {
                "Refreshed Microsoft session for ${res.getOrThrow()}"
            } else {
                res.exceptionOrNull()?.message ?: "Failed to refresh Microsoft session"
            }
            appendLog(if (res.isSuccess) "LAUNCHER" else "ERROR", msg)
            _state.update {
                it.copy(
                    isBusy = false,
                    authStatus = msg,
                    statusMessage = msg,
                    skinVersion = it.skinVersion + 1L
                )
            }
            refreshAll()
        }
    }

    fun addOfflineAccount(username: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val existing = NativeCore.listAccounts()
            if (!hasVerifiedMinecraftAccount(existing)) {
                val msg = "Sign in with a Microsoft account that owns Minecraft: Java Edition before creating offline profiles."
                _state.update { it.copy(authStatus = msg, statusMessage = msg) }
                return@launch
            }
            val ok = accountManager.addOfflineAccount(username)
            val msg = if (ok) "Offline profile added" else "Invalid username"
            _state.update { it.copy(authStatus = msg, statusMessage = msg) }
            refreshAll()
        }
    }

    fun setActiveAccount(profileId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            NativeCore.setActiveAccount(profileId)
            refreshAll()
        }
    }

    fun removeAccount(profileId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            skinManager.deleteSkinForProfile(profileId)
            NativeCore.removeAccount(profileId)
            refreshAll()
        }
    }

    fun importActiveSkin(uri: Uri) {
        viewModelScope.launch {
            val active = _state.value.accounts.firstOrNull { it.active }
                ?: _state.value.accounts.firstOrNull()
            if (active == null) {
                _state.update { it.copy(statusMessage = "Add a profile first") }
                return@launch
            }
            _state.update { it.copy(isBusy = true) }
            val res = skinManager.importSkinFromUri(active, uri)
            val msg = if (res.isSuccess) {
                "Updated skin for ${active.profileName}"
            } else {
                res.exceptionOrNull()?.message ?: "Failed to import skin"
            }
            _state.update {
                it.copy(
                    isBusy = false,
                    authStatus = msg,
                    statusMessage = msg,
                    skinVersion = it.skinVersion + 1L
                )
            }
            refreshAll()
        }
    }

    fun fetchActiveSkinByUsername(mcUsername: String) {
        viewModelScope.launch {
            val active = _state.value.accounts.firstOrNull { it.active }
                ?: _state.value.accounts.firstOrNull()
            if (active == null) {
                _state.update { it.copy(statusMessage = "Add a profile first") }
                return@launch
            }
            _state.update { it.copy(isBusy = true, authStatus = "Fetching skin for ${mcUsername.trim()}...") }
            val res = skinManager.fetchSkinByUsername(active, mcUsername)
            val msg = if (res.isSuccess) {
                "Applied skin from ${mcUsername.trim()} (${res.getOrThrow().lowercase()})"
            } else {
                res.exceptionOrNull()?.message ?: "Failed to fetch skin"
            }
            _state.update {
                it.copy(
                    isBusy = false,
                    authStatus = msg,
                    statusMessage = msg,
                    skinVersion = it.skinVersion + 1L
                )
            }
            refreshAll()
        }
    }

    fun setActiveSkinVariant(variant: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val active = _state.value.accounts.firstOrNull { it.active }
                ?: _state.value.accounts.firstOrNull()
                ?: return@launch
            skinManager.setSkinVariant(active, variant)
            _state.update {
                it.copy(
                    statusMessage = "Skin model set to ${variant.lowercase()}",
                    skinVersion = it.skinVersion + 1L
                )
            }
            refreshAll()
        }
    }

    fun resetActiveSkin() {
        viewModelScope.launch(Dispatchers.IO) {
            val active = _state.value.accounts.firstOrNull { it.active }
                ?: _state.value.accounts.firstOrNull()
                ?: return@launch
            skinManager.resetSkin(active)
            _state.update {
                it.copy(
                    authStatus = "Reset skin to vanilla default",
                    statusMessage = "Reset skin to vanilla default",
                    skinVersion = it.skinVersion + 1L
                )
            }
            refreshAll()
        }
    }

    fun renderSkinPreview(skinPath: String, slim: Boolean) =
        skinManager.renderPreviewBitmap(skinPath, slim)

    fun renderSkinAvatar(skinPath: String, sizePx: Int = 96) =
        skinManager.renderHeadAvatarBitmap(skinPath, sizePx)

    private fun persistControlsConfig(next: ControlsConfig) {
        _state.update { it.copy(controlsConfig = next) }
        viewModelScope.launch(Dispatchers.IO) {
            ControlsConfigStore.save(storage.dataRoot, next)
        }
    }

    fun setShowConsoleTab(show: Boolean) {
        persistControlsConfig(_state.value.controlsConfig.copy(showConsoleTab = show))
    }

    fun setGamepadBinding(input: GamepadInput, action: GamepadAction) {
        val cur = _state.value.controlsConfig
        val updated = cur.gamepadMap.toMutableMap().apply { put(input.key, action.key) }
        persistControlsConfig(cur.copy(gamepadMap = updated))
    }

    fun resetGamepadBindings() {
        val cur = _state.value.controlsConfig
        persistControlsConfig(cur.copy(gamepadMap = ControlsConfig.defaultGamepadMap()))
        _state.update { it.copy(statusMessage = "Controller mapping reset to defaults") }
    }

    fun updateTouchLayout(layout: Map<String, TouchControlPlacement>, custom: Boolean) {
        val cur = _state.value.controlsConfig
        persistControlsConfig(cur.copy(touchLayout = layout, customTouchLayout = custom))
    }

    fun resetTouchLayout() {
        val cur = _state.value.controlsConfig
        persistControlsConfig(
            cur.copy(
                touchLayout = ControlsConfig.defaultTouchLayout(),
                customTouchLayout = false
            )
        )
        _state.update { it.copy(statusMessage = "Touch layout reset to default") }
    }

    fun saveSetupPerformanceSettings(
        minMem: Int,
        maxMem: Int,
        resolutionScale: Int,
        framePacing: String
    ) {
        val cur = _state.value.globalSettings
        val normalizedScale = normalizeResolutionScale(resolutionScale)
        val normalizedPacing = when (framePacing) {
            "display", "60", "uncapped" -> framePacing
            else -> "display"
        }
        val clampedMin = minMem.coerceIn(256, 4096)
        val clampedMax = maxMem.coerceIn(clampedMin.coerceAtLeast(512), 8192)
        viewModelScope.launch(Dispatchers.IO) {
            NativeCore.saveGlobalSettings(
                mapOf(
                    "MinMemAlloc" to clampedMin,
                    "MaxMemAlloc" to clampedMax,
                    "JvmArgs" to cur["JvmArgs"].orEmpty(),
                    "Renderer" to cur["Renderer"].orEmpty().ifBlank { "auto" },
                    "DefaultJrePath" to cur["DefaultJrePath"].orEmpty(),
                    "ResolutionScale" to normalizedScale,
                    "HudOpacity" to (cur["HudOpacity"]?.toIntOrNull() ?: 100).coerceIn(30, 100),
                    "FramePacing" to normalizedPacing,
                    "UncappedFps" to if (normalizedPacing == "uncapped") "1" else "0"
                )
            )
            refreshAll()
        }
    }

    fun completeFirstTimeSetup() {
        setupPrefs.edit().putBoolean("completed", true).apply()
        _state.update { it.copy(setupCompleted = true, statusMessage = "") }
    }

    fun replayFirstTimeSetup() {
        setupPrefs.edit().putBoolean("completed", false).apply()
        _state.update { it.copy(setupCompleted = false, statusMessage = "") }
    }

    fun saveGlobalSettings(
        minMem: Int,
        maxMem: Int,
        jvmArgs: String,
        renderer: String,
        jrePath: String,
        resolutionScale: Int,
        hudOpacity: Int = 100,
        framePacing: String = "display"
    ) {
        val normalizedScale = normalizeResolutionScale(resolutionScale)
        val clampedOpacity = hudOpacity.coerceIn(30, 100)
        val normalizedPacing = when (framePacing) {
            "display", "60", "uncapped" -> framePacing
            else -> "display"
        }
        viewModelScope.launch(Dispatchers.IO) {
            NativeCore.saveGlobalSettings(
                mapOf(
                    "MinMemAlloc" to minMem,
                    "MaxMemAlloc" to maxMem,
                    "JvmArgs" to jvmArgs,
                    "Renderer" to renderer,
                    "DefaultJrePath" to jrePath,
                    "ResolutionScale" to normalizedScale,
                    "HudOpacity" to clampedOpacity,
                    "FramePacing" to normalizedPacing,
                    "UncappedFps" to if (normalizedPacing == "uncapped") "1" else "0"
                )
            )
            refreshAll()
            _state.update { it.copy(statusMessage = "Global settings saved") }
        }
    }

    fun resolveTreeUriToPath(uri: Uri): String? {
        return runCatching {
            val docId = DocumentsContract.getTreeDocumentId(uri) ?: return null
            val parts = docId.split(":", limit = 2)
            val vol = parts[0]
            val rel = parts.getOrNull(1).orEmpty().trim('/')
            when {
                vol.equals("primary", ignoreCase = true) -> {
                    val base = Environment.getExternalStorageDirectory().absolutePath
                    if (rel.isEmpty()) base else "$base/$rel"
                }
                vol.startsWith("/") -> if (rel.isEmpty()) vol else "$vol/$rel"
                else -> {
                    val base = "/storage/$vol"
                    if (File(base).exists()) {
                        if (rel.isEmpty()) base else "$base/$rel"
                    } else null
                }
            }
        }.getOrNull()
    }

    fun setCustomInstancesDir(path: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val trimmed = path.trim()
            val targetPath = if (trimmed.isEmpty() || trimmed == defaultInstancesDirPath) "" else trimmed
            if (targetPath.isNotEmpty()) {
                val probe = File(targetPath)
                if (!probe.exists() && !probe.mkdirs()) {
                    _state.update { it.copy(statusMessage = "Unable to create folder: $targetPath") }
                    return@launch
                }
                if (!probe.isDirectory || !probe.canWrite()) {
                    _state.update { it.copy(statusMessage = "Folder is not writable. Grant All files access and try again.") }
                    return@launch
                }
            }
            val ok = NativeCore.setInstancesDir(targetPath)
            if (ok) {
                storage.instancesDirOverride = if (targetPath.isEmpty()) null else File(targetPath)
                val label = if (targetPath.isEmpty()) "default folder" else targetPath
                _state.update { it.copy(statusMessage = "Instances folder set to $label") }
                refreshAll()
            } else {
                _state.update { it.copy(statusMessage = "Failed to update instances folder") }
            }
        }
    }

    private fun normalizeResolutionScale(value: Int): Int = when {
        value <= 62 -> 50
        value <= 87 -> 75
        else -> 100
    }

    fun downloadOfficialJre(major: Int) {
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, statusMessage = "Downloading Android ARM64 JRE $major (16KB)...") }
            val res = jreManager.downloadAndroidJre(major) { st ->
                _state.update { it.copy(statusMessage = st) }
            }
            val msg = if (res.isSuccess) {
                val info = res.getOrThrow()
                "Installed Android JRE ${info.javaVersion.ifBlank { major.toString() }} (${info.launchMode})"
            } else {
                res.exceptionOrNull()?.message ?: "JRE $major download failed"
            }
            appendLog("LAUNCHER", msg)
            _state.update { it.copy(isBusy = false, statusMessage = msg) }
            refreshAll()
        }
    }

    fun importJreArchive(uri: Uri) {
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, statusMessage = "Extracting Android ARM64 JRE archive...") }
            val res = jreManager.importJreArchive(uri)
            val msg = if (res.isSuccess) {
                val info = res.getOrThrow()
                val ver = info.javaVersion.ifBlank { "ARM64" }
                "Verified JRE $ver (${info.launchMode})"
            } else {
                res.exceptionOrNull()?.message ?: "JRE import failed"
            }
            appendLog("LAUNCHER", msg)
            _state.update { it.copy(isBusy = false, statusMessage = msg) }
            refreshAll()
        }
    }

    fun clearStatus() {
        _state.update { it.copy(statusMessage = "") }
    }

    fun clearConsoleLogs() {
        _state.update { it.copy(consoleLogs = emptyList()) }
    }

    fun showStatus(msg: String) {
        _state.update { it.copy(statusMessage = msg) }
    }

    private fun appendLog(level: String, message: String) {
        _state.update { cur ->
            val updated = (cur.consoleLogs + "[$level] $message").takeLast(300)
            cur.copy(consoleLogs = updated)
        }
    }
}
