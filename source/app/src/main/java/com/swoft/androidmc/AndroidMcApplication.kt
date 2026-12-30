package com.swoft.androidmc

import android.app.Application
import com.swoft.androidmc.nativebridge.NativeCore
import com.swoft.androidmc.storage.AppStorage
import com.swoft.androidmc.storage.DeviceDefaults
import java.io.File

class AndroidMcApplication : Application() {
    lateinit var storage: AppStorage
        private set

    override fun onCreate() {
        super.onCreate()
        storage = AppStorage(this)
        storage.ensureBaseLayout()
        val (recMin, recMax) = DeviceDefaults.recommendedRamMb(this)
        NativeCore.init(
            storage.dataRoot.absolutePath,
            storage.runtimesDir.absolutePath,
            applicationInfo.nativeLibraryDir,
            recMin,
            recMax
        )
        val activeInstancesPath = NativeCore.getInstancesDir()
        val defaultPath = File(storage.dataRoot, "instances").absolutePath
        storage.instancesDirOverride = if (activeInstancesPath.isNotBlank() && activeInstancesPath != defaultPath) {
            File(activeInstancesPath)
        } else {
            null
        }
    }
}
