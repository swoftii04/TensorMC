package com.swoft.androidmc.runtime

import android.app.GameManager
import android.app.GameState
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.text.InputType
import android.view.Display
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isForwardPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.swoft.androidmc.AndroidMcApplication
import com.swoft.androidmc.nativebridge.ClipboardBridge
import com.swoft.androidmc.nativebridge.NativeCore
import com.swoft.androidmc.storage.ControlsConfig
import com.swoft.androidmc.storage.ControlsConfigStore
import com.swoft.androidmc.storage.GamepadAction
import com.swoft.androidmc.storage.GamepadInput
import com.swoft.androidmc.storage.TouchControlId
import com.swoft.androidmc.ui.AndroidMcTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

private object GlfwKeys {
    const val SPACE = 32
    const val APOSTROPHE = 39
    const val COMMA = 44
    const val MINUS = 45
    const val PERIOD = 46
    const val SLASH = 47
    const val SEMICOLON = 59
    const val EQUAL = 61
    const val W = 87
    const val A = 65
    const val S = 83
    const val D = 68
    const val E = 69
    const val F = 70
    const val Q = 81
    const val T = 84
    const val LEFT_BRACKET = 91
    const val BACKSLASH = 92
    const val RIGHT_BRACKET = 93
    const val GRAVE_ACCENT = 96
    const val ESCAPE = 256
    const val ENTER = 257
    const val TAB = 258
    const val BACKSPACE = 259
    const val INSERT = 260
    const val DELETE = 261
    const val RIGHT = 262
    const val LEFT = 263
    const val DOWN = 264
    const val UP = 265
    const val PAGE_UP = 266
    const val PAGE_DOWN = 267
    const val HOME = 268
    const val END = 269
    const val F1 = 290
    const val F2 = 291
    const val F3 = 292
    const val F5 = 294
    const val LEFT_SHIFT = 340
    const val LEFT_CONTROL = 341
    const val LEFT_ALT = 342
    const val RIGHT_SHIFT = 344
    const val RIGHT_CONTROL = 345
    const val RIGHT_ALT = 346
    const val CAPS_LOCK = 280
    const val SCROLL_LOCK = 281
    const val NUM_LOCK = 282
    const val KP_0 = 320
    const val KP_DECIMAL = 330
    const val KP_DIVIDE = 331
    const val KP_MULTIPLY = 332
    const val KP_SUBTRACT = 333
    const val KP_ADD = 334
    const val KP_ENTER = 335
    const val KP_EQUAL = 336
}

private class DesktopPointerCaptureView(
    context: Context,
    private val onCapturedMotion: (MotionEvent) -> Boolean
) : View(context) {
    init {
        isFocusable = true
        isFocusableInTouchMode = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            defaultFocusHighlightEnabled = false
        }
    }

    override fun onCapturedPointerEvent(event: MotionEvent): Boolean {
        return onCapturedMotion(event)
    }
}

private class GameImeInputView(
    context: Context,
    private val isCursorGrabbed: () -> Boolean,
    private val onTextCommitted: (String) -> Unit,
    private val onBackspace: (Int) -> Unit,
    private val onDelete: (Int) -> Unit,
    private val onEnter: () -> Unit,
    private val onKeyEvent: (KeyEvent) -> Boolean
) : View(context) {
    private var composing: String = ""

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        alpha = 0f
    }

    fun resetComposing() {
        composing = ""
    }

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or
            EditorInfo.IME_FLAG_NO_FULLSCREEN or
            EditorInfo.IME_ACTION_DONE
        return object : BaseInputConnection(this, false) {
            private fun replaceComposing(newSeq: CharSequence?, finish: Boolean) {
                val next = newSeq?.toString().orEmpty()
                if (isCursorGrabbed()) {
                    val delta = if (composing.isNotEmpty() && next.startsWith(composing)) {
                        next.substring(composing.length)
                    } else {
                        next
                    }
                    composing = ""
                    if (delta.isNotEmpty()) {
                        onTextCommitted(delta)
                    }
                    if (!finish) {
                        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                        imm?.restartInput(this@GameImeInputView)
                    }
                    return
                }
                var prefix = 0
                val minLen = minOf(composing.length, next.length)
                while (prefix < minLen && composing[prefix] == next[prefix]) {
                    prefix++
                }
                val toDelete = composing.codePointCount(prefix, composing.length)
                if (toDelete > 0) {
                    onBackspace(toDelete)
                }
                if (prefix < next.length) {
                    onTextCommitted(next.substring(prefix))
                }
                composing = if (finish) "" else next
            }

            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                replaceComposing(text, finish = true)
                return true
            }

            override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
                replaceComposing(text, finish = false)
                return true
            }

            override fun finishComposingText(): Boolean {
                composing = ""
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                val back = beforeLength.coerceIn(0, 64)
                val fwd = afterLength.coerceIn(0, 64)
                if (back > 0) {
                    if (composing.isNotEmpty()) {
                        val cpCount = composing.codePointCount(0, composing.length)
                        composing = if (back >= cpCount) {
                            ""
                        } else {
                            composing.substring(0, composing.offsetByCodePoints(0, cpCount - back))
                        }
                    }
                    onBackspace(back)
                }
                if (fwd > 0) {
                    onDelete(fwd)
                }
                return true
            }

            override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
                return deleteSurroundingText(beforeLength, afterLength)
            }

            override fun performEditorAction(editorAction: Int): Boolean {
                composing = ""
                onEnter()
                return true
            }

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                if (event.action == KeyEvent.ACTION_DOWN &&
                    (event.keyCode == KeyEvent.KEYCODE_DEL ||
                        event.keyCode == KeyEvent.KEYCODE_ENTER ||
                        event.keyCode == KeyEvent.KEYCODE_ESCAPE)
                ) {
                    composing = ""
                }
                return if (onKeyEvent(event)) true else super.sendKeyEvent(event)
            }
        }
    }
}

class GameSurfaceActivity : ComponentActivity() {
    companion object {
        const val EXTRA_INSTANCE_ID = "instance_id"
        const val EXTRA_INSTANCE_NAME = "instance_name"
        const val EXTRA_QUICKPLAY_SERVER = "quickplay_server"
        const val EXTRA_RESOLUTION_SCALE = "resolution_scale"
        const val EXTRA_HUD_OPACITY = "hud_opacity"
        const val EXTRA_FRAME_PACING = "frame_pacing"
    }

    private val logs = mutableStateListOf<String>()
    private val showLogOverlay = mutableStateOf(false)
    private val isGameLoadingState = mutableStateOf(true)
    private val manualPadOverride = mutableStateOf<Boolean?>(null)
    private val cursorGrabbedState = mutableStateOf(false)
    private val controllerActiveState = mutableStateOf(false)
    private val mouseActiveState = mutableStateOf(false)
    private val desktopModeState = mutableStateOf(false)
    private val gamepadConnectedState = mutableStateOf(false)
    private val controllerCursorXState = mutableFloatStateOf(0.5f)
    private val controllerCursorYState = mutableFloatStateOf(0.5f)
    private val f3VisibleState = mutableStateOf(false)
    private val f3HudExpandedState = mutableStateOf(false)
    private val thermalStatusState = mutableIntStateOf(PowerManager.THERMAL_STATUS_NONE)
    private val surfaceWidthState = mutableIntStateOf(1280)
    private val surfaceHeightState = mutableIntStateOf(720)
    private val controlsConfigState = mutableStateOf(ControlsConfig())
    private var launched = false
    private var isGameLoading = true
    private var cap60Mode = false
    private var useDoubleTapSprintFlag = false
    private var resolutionScale = 100
    private var fixedWidth = 0
    private var fixedHeight = 0
    private var targetRefreshRate = 60f
    private var actualDisplayHz = 60f
    private var powerManager: PowerManager? = null
    private val thermalListener = PowerManager.OnThermalStatusChangedListener { status ->
        runOnUiThread {
            thermalStatusState.intValue = status
        }
    }
    private var displayManager: DisplayManager? = null
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = refreshDesktopEnvironment()
        override fun onDisplayRemoved(displayId: Int) = refreshDesktopEnvironment()
        override fun onDisplayChanged(displayId: Int) {
            if (currentDisplayId() == displayId) {
                refreshDesktopEnvironment()
                applyHighRefreshDisplayMode(cap60 = cap60Mode)
                NativeCore.setDisplayRefreshRate(actualDisplayHz.roundToInt())
            }
        }
    }
    private var inputManager: InputManager? = null
    private val inputDeviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = refreshGamepadConnected()
        override fun onInputDeviceRemoved(deviceId: Int) = refreshGamepadConnected()
        override fun onInputDeviceChanged(deviceId: Int) = refreshGamepadConnected()
    }
    private var imeInputView: GameImeInputView? = null
    private var pointerCaptureView: DesktopPointerCaptureView? = null
    private var gameSurfaceRef: Surface? = null
    private var lastCapturedButtons = 0
    private val heldPhysicalKeys = HashSet<Int>()
    private val heldMouseButtons = HashSet<Int>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingKeyReleases = HashMap<Int, Runnable>()
    @Volatile
    private var cachedClipboard = ""
    private val rehideSystemBarsRunnable = Runnable {
        val imeVisible = ViewCompat.getRootWindowInsets(window.decorView)
            ?.isVisible(WindowInsetsCompat.Type.ime()) == true
        if (!imeVisible) {
            applyImmersiveMode()
        }
    }

    private val gpMoveKeys = BooleanArray(4)
    private var gpLeftX = 0f
    private var gpLeftY = 0f
    private var gpRightX = 0f
    private var gpRightY = 0f
    private val gpActionSources = HashMap<GamepadAction, MutableSet<GamepadInput>>()
    private var gpSprintActive = false
    private var gpLtDigital = false
    private var gpLtAnalog = false
    private var gpLtEffective = false
    private var gpRtDigital = false
    private var gpRtAnalog = false
    private var gpRtEffective = false
    private var gpHatUp = false
    private var gpHatDown = false
    private var gpHatLeft = false
    private var gpHatRight = false
    private var gpMenuLeftHeld = false
    private var gpMenuRightHeld = false
    private var gpMenuShiftClickHeld = false
    private var gpMenuTabHeld = false
    private var gpLastGrabbed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val settings = NativeCore.getGlobalSettings()
        controlsConfigState.value = ControlsConfigStore.load((application as AndroidMcApplication).storage.dataRoot)
        showLogOverlay.value = controlsConfigState.value.showConsoleTab
        isGameLoadingState.value = true
        val intentPacing = intent.getStringExtra(EXTRA_FRAME_PACING).orEmpty()
        val framePacing = when (intentPacing) {
            "display", "60", "uncapped" -> intentPacing
            else -> when (settings["FramePacing"].orEmpty()) {
                "display", "60", "uncapped" -> settings["FramePacing"].orEmpty()
                else -> if (settings["UncappedFps"] == "1") "uncapped" else "display"
            }
        }
        cap60Mode = framePacing == "60"
        applyHighRefreshDisplayMode(cap60 = cap60Mode)
        refreshDesktopEnvironment()
        if (desktopModeState.value) {
            mouseActiveState.value = true
        }
        applyImmersiveMode()
        updateGameState(loading = true, active = true)
        displayManager = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        displayManager?.registerDisplayListener(displayListener, mainHandler)
        powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        powerManager?.let { pm ->
            thermalStatusState.intValue = pm.currentThermalStatus
            pm.addThermalStatusListener(thermalListener)
        }
        inputManager = getSystemService(Context.INPUT_SERVICE) as? InputManager
        inputManager?.registerInputDeviceListener(inputDeviceListener, mainHandler)
        refreshGamepadConnected()
        ViewCompat.setOnApplyWindowInsetsListener(window.decorView) { v, insets ->
            val imeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
            val barsVisible = insets.isVisible(WindowInsetsCompat.Type.statusBars()) ||
                insets.isVisible(WindowInsetsCompat.Type.navigationBars())
            val inFreeformDesktop = desktopModeState.value && isInMultiWindowMode
            if (barsVisible && !imeVisible && !inFreeformDesktop) {
                mainHandler.removeCallbacks(rehideSystemBarsRunnable)
                mainHandler.postDelayed(rehideSystemBarsRunnable, 1500L)
            }
            ViewCompat.onApplyWindowInsets(v, insets)
        }
        NativeCore.setClipboardBridge(object : ClipboardBridge {
            override fun getClipboardText(): String = readSystemClipboard()
            override fun setClipboardText(text: String) = writeSystemClipboard(text)
        })

        val instanceId = intent.getStringExtra(EXTRA_INSTANCE_ID).orEmpty()
        val instanceName = intent.getStringExtra(EXTRA_INSTANCE_NAME).orEmpty()
        val quickPlay = intent.getStringExtra(EXTRA_QUICKPLAY_SERVER).orEmpty()
        val instanceModel = NativeCore.listInstances().firstOrNull { it.id == instanceId }
        val mcVersion = instanceModel?.minecraftVersion.orEmpty()
        val gameDir = instanceModel?.gameRoot.orEmpty()
        val useDoubleTapSprint = isPre17Version(mcVersion)
        useDoubleTapSprintFlag = useDoubleTapSprint
        val intentScale = intent.getIntExtra(EXTRA_RESOLUTION_SCALE, -1)
        val rawScale = if (intentScale > 0) {
            intentScale
        } else {
            settings["ResolutionScale"]?.toIntOrNull() ?: 100
        }
        resolutionScale = when {
            rawScale <= 62 -> 50
            rawScale <= 87 -> 75
            else -> 100
        }
        val intentOpacity = intent.getIntExtra(EXTRA_HUD_OPACITY, -1)
        val rawOpacity = if (intentOpacity > 0) {
            intentOpacity
        } else {
            settings["HudOpacity"]?.toIntOrNull() ?: 100
        }
        val hudAlpha = rawOpacity.coerceIn(30, 100) / 100f

        NativeCore.setLogCallback { level, msg ->
            runOnUiThread {
                if (!isGameLoading && !showLogOverlay.value) return@runOnUiThread
                if (logs.size > 400) logs.removeAt(0)
                logs.add("[$level] $msg")
                if (msg.contains("Sound engine started") ||
                    msg.contains("SoundSystem started") ||
                    msg.contains("OpenAL initialized") ||
                    msg.contains("textures-atlas") ||
                    msg.contains("textures/atlas/gui.png-atlas") ||
                    msg.contains("textures/atlas/blocks.png-atlas")
                ) {
                    showLogOverlay.value = false
                    isGameLoading = false
                    isGameLoadingState.value = false
                    updateGameState(loading = false, active = true)
                    NativeCore.setLogCallback(null)
                }
            }
        }

        setContent {
            LaunchedEffect(Unit) {
                var sawRunning = false
                while (true) {
                    val running = NativeCore.isRunning()
                    if (running) sawRunning = true
                    else if (launched && sawRunning) {
                        finish()
                        break
                    }
                    val grabbed = NativeCore.isCursorGrabbed()
                    if (grabbed != gpLastGrabbed) {
                        gpLastGrabbed = grabbed
                        onCursorGrabStateChanged(grabbed)
                    }
                    cursorGrabbedState.value = grabbed
                    syncPointerCapture(grabbed)
                    delay(if (mouseActiveState.value || desktopModeState.value) 50L else 200L)
                }
            }

            LaunchedEffect(controllerActiveState.value) {
                if (!controllerActiveState.value) return@LaunchedEffect
                while (true) {
                    tickGamepadSticks()
                    delay(16L)
                }
            }

            val desktopOrMouse = mouseActiveState.value || desktopModeState.value
            val showControls = manualPadOverride.value ?: (
                cursorGrabbedState.value && !controllerActiveState.value && !desktopOrMouse
                )

            AndroidMcTheme {
                GameSurfaceScreen(
                    instanceName = instanceName,
                    logs = logs,
                    showLogOverlay = showLogOverlay.value,
                    isGameLoading = isGameLoadingState.value,
                    showControls = showControls,
                    desktopOrMouse = desktopOrMouse,
                    isDesktopMode = desktopModeState.value,
                    cursorGrabbed = cursorGrabbedState.value,
                    controllerActive = controllerActiveState.value,
                    gamepadConnected = gamepadConnectedState.value,
                    controllerCursorX = controllerCursorXState.floatValue,
                    controllerCursorY = controllerCursorYState.floatValue,
                    f3Visible = f3VisibleState.value,
                    f3HudExpanded = f3HudExpandedState.value,
                    thermalStatus = thermalStatusState.intValue,
                    useDoubleTapSprint = useDoubleTapSprint,
                    hudAlpha = hudAlpha,
                    surfaceWidth = surfaceWidthState.intValue,
                    surfaceHeight = surfaceHeightState.intValue,
                    controlsConfig = controlsConfigState.value,
                    onTouchInteract = {
                        if (controllerActiveState.value) {
                            controllerActiveState.value = false
                        }
                        if (mouseActiveState.value && !desktopModeState.value) {
                            mouseActiveState.value = false
                        }
                    },
                    onMouseInteract = {
                        if (!mouseActiveState.value) {
                            mouseActiveState.value = true
                        }
                        if (controllerActiveState.value) {
                            controllerActiveState.value = false
                        }
                    },
                    onCapturedPointerMotion = { ev -> handleCapturedPointerMotion(ev) },
                    onMouseButtonChange = { btn, down, mods ->
                        if (down) heldMouseButtons.add(btn) else heldMouseButtons.remove(btn)
                        NativeCore.sendMouseButton(btn, if (down) 1 else 0, mods)
                        if (down && btn == 0 && NativeCore.isCursorGrabbed()) {
                            syncPointerCapture(true)
                        }
                    },
                    onToggleLog = {
                        val next = !showLogOverlay.value
                        showLogOverlay.value = next
                        if (!next && !isGameLoading) NativeCore.setLogCallback(null)
                    },
                    onToggleControls = {
                        if (!showControls) controllerActiveState.value = false
                        manualPadOverride.value = !showControls
                    },
                    onToggleKeyboard = { toggleSoftKeyboard() },
                    onPasteClipboard = { pasteClipboardToGame() },
                    onOpenChat = { openChatWithKeyboard() },
                    onToggleF3 = {
                        tapGlfwKey(GlfwKeys.F3)
                        if (NativeCore.isCursorGrabbed() || f3VisibleState.value) {
                            f3VisibleState.value = !f3VisibleState.value
                            f3HudExpandedState.value = false
                        }
                    },
                    onExpandF3Hud = { f3HudExpandedState.value = true },
                    onScreenshot = { tapGlfwKey(GlfwKeys.F2) },
                    onSelectHotbarSlot = { slot -> tapGlfwKey(49 + slot.coerceIn(0, 8)) },
                    onCopyLogs = { copyGameLogToClipboard(gameDir) },
                    onCopyCrash = { copyLatestCrashToClipboard(gameDir) },
                    onStop = {
                        NativeCore.stopInstance()
                        finish()
                    },
                    onSurfaceLayout = { holder, viewW, viewH ->
                        val (targetW, targetH) = applySurfaceScale(holder, viewW, viewH)
                        if (targetW > 0 && targetH > 0 && (targetW != surfaceWidthState.intValue || targetH != surfaceHeightState.intValue)) {
                            surfaceWidthState.intValue = targetW
                            surfaceHeightState.intValue = targetH
                            NativeCore.resizeSurface(targetW, targetH)
                        }
                    },
                    onSurfaceCreated = { holder, viewW, viewH ->
                        gameSurfaceRef = holder.surface
                        applySurfaceFrameRate(holder.surface)
                        NativeCore.setDisplayRefreshRate(actualDisplayHz.roundToInt())
                        val (targetW, targetH) = applySurfaceScale(holder, viewW, viewH)
                        val rect = holder.surfaceFrame
                        val initW = if (targetW > 0) targetW else rect.width()
                        val initH = if (targetH > 0) targetH else rect.height()
                        if (initW > 0 && initH > 0) {
                            surfaceWidthState.intValue = initW
                            surfaceHeightState.intValue = initH
                            NativeCore.resizeSurface(initW, initH)
                        }
                        if (!launched && instanceId.isNotBlank()) {
                            launched = true
                            NativeCore.startInstance(instanceId, holder.surface, quickPlay, "", initW, initH)
                        } else {
                            NativeCore.updateSurface(holder.surface)
                        }
                    },
                    onCaptureViewReady = { view ->
                        pointerCaptureView = view
                    },
                    onImeViewReady = { view ->
                        imeInputView = view
                    },
                    onImeText = { text -> emitTextToGame(text) },
                    onImeBackspace = { count -> repeat(count) { tapGlfwKey(GlfwKeys.BACKSPACE) } },
                    onImeDelete = { count -> repeat(count) { tapGlfwKey(GlfwKeys.DELETE) } },
                    onImeEnter = {
                        tapGlfwKey(GlfwKeys.ENTER)
                        hideSoftKeyboard()
                    },
                    onImeKeyEvent = { event -> handleGameKeyEvent(event) },
                    onSurfaceChanged = { holder, width, height ->
                        gameSurfaceRef = holder.surface
                        applySurfaceFrameRate(holder.surface)
                        if (width > 0 && height > 0) {
                            surfaceWidthState.intValue = width
                            surfaceHeightState.intValue = height
                            NativeCore.resizeSurface(width, height)
                        }
                    },
                    onSurfaceDestroyed = {
                        gameSurfaceRef = null
                        releasePointerCaptureSafely()
                        NativeCore.updateSurface(null)
                    }
                )
            }
        }
        window.decorView.post { applyImmersiveMode() }
    }

    private fun applyHighRefreshDisplayMode(cap60: Boolean) {
        val activeDisplay: Display? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay
        }
        val currentMode = activeDisplay?.mode
        val supported = activeDisplay?.supportedModes
        val sameResModes = if (currentMode != null && !supported.isNullOrEmpty()) {
            supported.filter {
                it.physicalWidth == currentMode.physicalWidth && it.physicalHeight == currentMode.physicalHeight
            }.ifEmpty { supported.toList() }
        } else {
            supported?.toList().orEmpty()
        }
        val bestMode = if (sameResModes.isNotEmpty()) {
            if (cap60) {
                sameResModes.minByOrNull { abs(it.refreshRate - 60f) }
            } else {
                sameResModes.maxByOrNull { it.refreshRate }
            }
        } else {
            currentMode
        }
        if (cap60) {
            targetRefreshRate = 60f
            actualDisplayHz = ((bestMode ?: currentMode)?.refreshRate ?: 60f).coerceIn(30f, 240f)
            window.attributes = window.attributes.apply {
                if (bestMode != null && abs(bestMode.refreshRate - 60f) <= 2f) {
                    preferredDisplayModeId = bestMode.modeId
                }
                preferredRefreshRate = 60f
            }
        } else if (bestMode != null) {
            targetRefreshRate = bestMode.refreshRate.coerceIn(30f, 240f)
            actualDisplayHz = targetRefreshRate
            window.attributes = window.attributes.apply {
                preferredDisplayModeId = bestMode.modeId
                preferredRefreshRate = bestMode.refreshRate
            }
        }
    }

    private fun refreshGamepadConnected() {
        val connected = InputDevice.getDeviceIds().any { id ->
            val dev = InputDevice.getDevice(id) ?: return@any false
            !dev.isVirtual && isGamepadSource(dev.sources)
        }
        gamepadConnectedState.value = connected
    }

    private fun copyGameLogToClipboard(gameDir: String) {
        val launchLog = if (gameDir.isNotBlank()) File(gameDir, "latest_launch.log") else null
        val mcLog = if (gameDir.isNotBlank()) File(File(gameDir, "logs"), "latest.log") else null
        val text = when {
            launchLog != null && launchLog.isFile && launchLog.length() > 0L ->
                runCatching { launchLog.readText() }.getOrDefault("")
            mcLog != null && mcLog.isFile && mcLog.length() > 0L ->
                runCatching { mcLog.readText() }.getOrDefault("")
            else -> ""
        }.ifBlank { logs.joinToString("\n") }
        val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cb.setPrimaryClip(ClipData.newPlainText("TensorMC Game Log", text))
        val lineCount = if (text.isBlank()) 0 else text.lineSequence().count()
        Toast.makeText(this, "Copied $lineCount lines", Toast.LENGTH_SHORT).show()
    }

    private fun copyLatestCrashToClipboard(gameDir: String) {
        if (gameDir.isBlank()) {
            Toast.makeText(this, "No crash reports found", Toast.LENGTH_SHORT).show()
            return
        }
        val crashDir = File(gameDir, "crash-reports")
        val newest = crashDir.listFiles { f -> f.isFile && f.extension.equals("txt", ignoreCase = true) }
            ?.maxByOrNull { it.lastModified() }
        if (newest == null) {
            Toast.makeText(this, "No crash reports found", Toast.LENGTH_SHORT).show()
            return
        }
        val crashText = runCatching { newest.readText() }.getOrDefault("")
        val launchLog = File(gameDir, "latest_launch.log")
        val shimLines = if (launchLog.isFile) {
            runCatching { launchLog.readLines().filter { it.contains("[VulkanShim]") }.take(20) }.getOrDefault(emptyList())
        } else emptyList()
        val payload = buildString {
            if (shimLines.isNotEmpty()) {
                append(shimLines.joinToString("\n"))
                append("\n")
            }
            append("--- Crash Report: ")
            append(newest.name)
            append(" ---\n")
            append(crashText)
        }
        val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cb.setPrimaryClip(ClipData.newPlainText("TensorMC Crash Report", payload))
        Toast.makeText(this, "Copied ${newest.name}", Toast.LENGTH_SHORT).show()
    }

    private fun currentDisplayId(): Int {
        val activeDisplay: Display? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay
        }
        return activeDisplay?.displayId ?: Display.DEFAULT_DISPLAY
    }

    private fun refreshDesktopEnvironment() {
        val onExternalDisplay = currentDisplayId() != Display.DEFAULT_DISPLAY
        val inDesktopWindow = isInMultiWindowMode || onExternalDisplay
        desktopModeState.value = inDesktopWindow
        if (inDesktopWindow) {
            mouseActiveState.value = true
        }
    }

    private fun syncPointerCapture(grabbed: Boolean) {
        val view = pointerCaptureView ?: return
        val wantCapture = grabbed &&
            hasWindowFocus() &&
            !showLogOverlay.value &&
            (mouseActiveState.value || desktopModeState.value)
        if (wantCapture && !view.hasPointerCapture()) {
            view.requestFocus()
            view.requestPointerCapture()
        } else if (!wantCapture && view.hasPointerCapture()) {
            releasePointerCaptureSafely()
        }
    }

    private fun releasePointerCaptureSafely() {
        val view = pointerCaptureView ?: return
        if (view.hasPointerCapture()) {
            view.releasePointerCapture()
        }
        lastCapturedButtons = 0
    }

    private fun releaseHeldPhysicalInputs() {
        if (heldPhysicalKeys.isNotEmpty()) {
            val copy = heldPhysicalKeys.toList()
            heldPhysicalKeys.clear()
            for (k in copy) {
                NativeCore.sendKey(k, 0, 0, 0)
            }
        }
        if (heldMouseButtons.isNotEmpty()) {
            val copy = heldMouseButtons.toList()
            heldMouseButtons.clear()
            for (b in copy) {
                NativeCore.sendMouseButton(b, 0, 0)
            }
        }
        lastCapturedButtons = 0
    }

    private fun handleCapturedPointerMotion(event: MotionEvent): Boolean {
        if (!mouseActiveState.value) {
            mouseActiveState.value = true
        }
        if (controllerActiveState.value) {
            controllerActiveState.value = false
        }
        val mods = mapAndroidMetaToGlfw(event.metaState)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_HOVER_MOVE -> {
                var dx = 0.0
                var dy = 0.0
                for (i in 0 until event.historySize) {
                    dx += event.getHistoricalAxisValue(MotionEvent.AXIS_X, i).toDouble()
                    dy += event.getHistoricalAxisValue(MotionEvent.AXIS_Y, i).toDouble()
                }
                dx += event.getAxisValue(MotionEvent.AXIS_X).toDouble()
                dy += event.getAxisValue(MotionEvent.AXIS_Y).toDouble()
                if (dx != 0.0 || dy != 0.0) {
                    NativeCore.sendCursorDelta(dx, dy)
                }
                return true
            }
            MotionEvent.ACTION_SCROLL -> {
                val vScroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL).toDouble()
                val hScroll = event.getAxisValue(MotionEvent.AXIS_HSCROLL).toDouble()
                if (vScroll != 0.0 || hScroll != 0.0) {
                    NativeCore.sendScroll(hScroll, vScroll)
                }
                return true
            }
            MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.ACTION_BUTTON_RELEASE,
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP -> {
                val curButtons = event.buttonState
                val diff = curButtons xor lastCapturedButtons
                if (diff != 0) {
                    val mappings = arrayOf(
                        MotionEvent.BUTTON_PRIMARY to 0,
                        MotionEvent.BUTTON_SECONDARY to 1,
                        MotionEvent.BUTTON_TERTIARY to 2,
                        MotionEvent.BUTTON_BACK to 3,
                        MotionEvent.BUTTON_FORWARD to 4
                    )
                    for ((mask, glfwBtn) in mappings) {
                        if ((diff and mask) != 0) {
                            val down = (curButtons and mask) != 0
                            if (down) heldMouseButtons.add(glfwBtn) else heldMouseButtons.remove(glfwBtn)
                            NativeCore.sendMouseButton(glfwBtn, if (down) 1 else 0, mods)
                        }
                    }
                    lastCapturedButtons = curButtons
                }
                return true
            }
            else -> return false
        }
    }

    private fun updateGameState(loading: Boolean, active: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val gm = getSystemService(GameManager::class.java) ?: return
        val mode = if (active) GameState.MODE_GAMEPLAY_INTERRUPTIBLE else GameState.MODE_NONE
        runCatching { gm.setGameState(GameState(loading, mode)) }
    }

    private fun applySurfaceFrameRate(surface: Surface?) {
        if (surface == null || !surface.isValid) return
        val compat = if (cap60Mode) {
            Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE
        } else {
            Surface.FRAME_RATE_COMPATIBILITY_DEFAULT
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            surface.setFrameRate(
                targetRefreshRate,
                compat,
                Surface.CHANGE_FRAME_RATE_ALWAYS
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            surface.setFrameRate(targetRefreshRate, compat)
        }
    }

    private fun applySurfaceScale(holder: SurfaceHolder, viewW: Int, viewH: Int): Pair<Int, Int> {
        if (viewW <= 0 || viewH <= 0) return 0 to 0
        if (resolutionScale >= 100) {
            if (fixedWidth != 0 || fixedHeight != 0) {
                fixedWidth = 0
                fixedHeight = 0
                holder.setSizeFromLayout()
            }
            return viewW to viewH
        }
        val scaledW = ((viewW * resolutionScale) / 100 and 1.inv()).coerceAtLeast(320)
        val scaledH = ((viewH * resolutionScale) / 100 and 1.inv()).coerceAtLeast(240)
        if (fixedWidth != scaledW || fixedHeight != scaledH) {
            fixedWidth = scaledW
            fixedHeight = scaledH
            holder.setFixedSize(scaledW, scaledH)
        }
        return scaledW to scaledH
    }

    private fun isPre17Version(mcVersion: String): Boolean {
        val parts = mcVersion.split(".")
        val major = parts.getOrNull(0)?.toIntOrNull() ?: return false
        val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
        return major == 1 && minor <= 6
    }

    private fun applyImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.isNavigationBarContrastEnforced = false
        window.isStatusBarContrastEnforced = false
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        if (desktopModeState.value && isInMultiWindowMode) {
            controller.show(WindowInsetsCompat.Type.systemBars())
            return
        }
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun activateController() {
        val wasActive = controllerActiveState.value
        controllerActiveState.value = true
        val insets = ViewCompat.getRootWindowInsets(window.decorView)
        val imeVisible = insets?.isVisible(WindowInsetsCompat.Type.ime()) == true
        val barsVisible = insets?.isVisible(WindowInsetsCompat.Type.statusBars()) == true ||
            insets?.isVisible(WindowInsetsCompat.Type.navigationBars()) == true
        if (!imeVisible && (!wasActive || barsVisible)) {
            applyImmersiveMode()
        }
    }

    private fun readClipboardOnMain(): String {
        val text = runCatching {
            val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cb.primaryClip
            if (clip != null && clip.itemCount > 0) {
                clip.getItemAt(0).coerceToText(this)?.toString().orEmpty()
            } else {
                ""
            }
        }.getOrDefault(cachedClipboard)
        cachedClipboard = text
        return text
    }

    private fun readSystemClipboard(): String {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return readClipboardOnMain()
        }
        var result = cachedClipboard
        val latch = CountDownLatch(1)
        mainHandler.post {
            result = readClipboardOnMain()
            latch.countDown()
        }
        latch.await(250L, TimeUnit.MILLISECONDS)
        return result
    }

    private fun writeSystemClipboard(text: String) {
        cachedClipboard = text
        val writeAction = Runnable {
            runCatching {
                val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("Minecraft", text))
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            writeAction.run()
        } else {
            mainHandler.post(writeAction)
        }
    }

    private fun pasteClipboardToGame() {
        val text = readSystemClipboard().take(512)
        if (text.isEmpty()) {
            Toast.makeText(this, "Clipboard is empty", Toast.LENGTH_SHORT).show()
            return
        }
        emitTextToGame(text)
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        refreshDesktopEnvironment()
        applyImmersiveMode()
        applyHighRefreshDisplayMode(cap60 = cap60Mode)
        applySurfaceFrameRate(gameSurfaceRef)
        NativeCore.setDisplayRefreshRate(actualDisplayHz.roundToInt())
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshDesktopEnvironment()
        applyHighRefreshDisplayMode(cap60 = cap60Mode)
        applySurfaceFrameRate(gameSurfaceRef)
        NativeCore.setDisplayRefreshRate(actualDisplayHz.roundToInt())
    }

    override fun onResume() {
        super.onResume()
        controlsConfigState.value = ControlsConfigStore.load((application as AndroidMcApplication).storage.dataRoot)
        refreshDesktopEnvironment()
        refreshGamepadConnected()
        applyImmersiveMode()
        window.decorView.post {
            applyImmersiveMode()
            readClipboardOnMain()
        }
        if (launched) NativeCore.setWindowFocus(true)
        updateGameState(loading = isGameLoading, active = true)
    }

    override fun onPause() {
        super.onPause()
        releasePointerCaptureSafely()
        releaseHeldPhysicalInputs()
        releaseAllGamepadInputs()
        if (launched) NativeCore.setWindowFocus(false)
    }

    override fun onStop() {
        super.onStop()
        updateGameState(loading = false, active = false)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            refreshDesktopEnvironment()
            applyImmersiveMode()
            readClipboardOnMain()
            syncPointerCapture(NativeCore.isCursorGrabbed())
        } else {
            releasePointerCaptureSafely()
            releaseHeldPhysicalInputs()
        }
        if (launched) NativeCore.setWindowFocus(hasFocus)
    }

    private fun tapGlfwKey(glfwKey: Int, mods: Int = 0, holdMs: Long = 45L) {
        if (glfwKey == 0) return
        pendingKeyReleases.remove(glfwKey)?.let { prev ->
            mainHandler.removeCallbacks(prev)
            prev.run()
        }
        val shifted = (mods and 1) != 0
        if (shifted) NativeCore.sendKey(GlfwKeys.LEFT_SHIFT, 0, 1, mods)
        NativeCore.sendKey(glfwKey, 0, 1, mods)
        val release = Runnable {
            pendingKeyReleases.remove(glfwKey)
            NativeCore.sendKey(glfwKey, 0, 0, mods)
            if (shifted) NativeCore.sendKey(GlfwKeys.LEFT_SHIFT, 0, 0, 0)
        }
        pendingKeyReleases[glfwKey] = release
        mainHandler.postDelayed(release, holdMs)
    }

    private fun mapCodepointToGlfw(cp: Int): Pair<Int, Int>? = when (cp) {
        ' '.code -> GlfwKeys.SPACE to 0
        in 'a'.code..'z'.code -> (65 + (cp - 'a'.code)) to 0
        in 'A'.code..'Z'.code -> cp to 1
        in '0'.code..'9'.code -> cp to 0
        '\''.code -> GlfwKeys.APOSTROPHE to 0
        ','.code -> GlfwKeys.COMMA to 0
        '-'.code -> GlfwKeys.MINUS to 0
        '.'.code -> GlfwKeys.PERIOD to 0
        '/'.code -> GlfwKeys.SLASH to 0
        ';'.code -> GlfwKeys.SEMICOLON to 0
        '='.code -> GlfwKeys.EQUAL to 0
        '['.code -> GlfwKeys.LEFT_BRACKET to 0
        '\\'.code -> GlfwKeys.BACKSLASH to 0
        ']'.code -> GlfwKeys.RIGHT_BRACKET to 0
        '`'.code -> GlfwKeys.GRAVE_ACCENT to 0
        '!'.code -> '1'.code to 1
        '@'.code -> '2'.code to 1
        '#'.code -> '3'.code to 1
        '$'.code -> '4'.code to 1
        '%'.code -> '5'.code to 1
        '^'.code -> '6'.code to 1
        '&'.code -> '7'.code to 1
        '*'.code -> '8'.code to 1
        '('.code -> '9'.code to 1
        ')'.code -> '0'.code to 1
        '_'.code -> GlfwKeys.MINUS to 1
        '+'.code -> GlfwKeys.EQUAL to 1
        '{'.code -> GlfwKeys.LEFT_BRACKET to 1
        '}'.code -> GlfwKeys.RIGHT_BRACKET to 1
        '|'.code -> GlfwKeys.BACKSLASH to 1
        ':'.code -> GlfwKeys.SEMICOLON to 1
        '"'.code -> GlfwKeys.APOSTROPHE to 1
        '<'.code -> GlfwKeys.COMMA to 1
        '>'.code -> GlfwKeys.PERIOD to 1
        '?'.code -> GlfwKeys.SLASH to 1
        '~'.code -> GlfwKeys.GRAVE_ACCENT to 1
        else -> null
    }

    private fun emitTextToGame(text: CharSequence) {
        val grabbed = NativeCore.isCursorGrabbed()
        var i = 0
        while (i < text.length) {
            val cp = Character.codePointAt(text, i)
            i += Character.charCount(cp)
            when (cp) {
                '\n'.code, '\r'.code -> tapGlfwKey(GlfwKeys.ENTER)
                '\t'.code -> tapGlfwKey(GlfwKeys.TAB)
                else -> if (cp >= 32) {
                    if (grabbed) {
                        val mapped = mapCodepointToGlfw(cp)
                        if (mapped != null) {
                            tapGlfwKey(mapped.first, mapped.second)
                        }
                    } else {
                        NativeCore.sendChar(cp)
                    }
                }
            }
        }
    }

    private fun showSoftKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val target = imeInputView ?: window.decorView.apply {
            isFocusable = true
            isFocusableInTouchMode = true
        }
        imeInputView?.resetComposing()
        target.requestFocus()
        if (!imm.showSoftInput(target, InputMethodManager.SHOW_IMPLICIT)) {
            target.postDelayed({
                target.requestFocus()
                imm.showSoftInput(target, InputMethodManager.SHOW_IMPLICIT)
            }, 60L)
        }
    }

    private fun openChatWithKeyboard() {
        tapGlfwKey(GlfwKeys.T)
        mainHandler.postDelayed({ showSoftKeyboard() }, 90L)
    }

    private fun hideSoftKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val target = imeInputView ?: window.decorView
        imm.hideSoftInputFromWindow(target.windowToken, 0)
        imeInputView?.resetComposing()
        applyImmersiveMode()
    }

    private fun toggleSoftKeyboard() {
        val imeVisible = ViewCompat.getRootWindowInsets(window.decorView)
            ?.isVisible(WindowInsetsCompat.Type.ime()) == true
        if (imeVisible) {
            hideSoftKeyboard()
            return
        }
        showSoftKeyboard()
    }

    private fun isGamepadSource(source: Int): Boolean {
        return (source and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
            (source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
    }

    private fun setGpMoveKey(index: Int, glfwKey: Int, down: Boolean) {
        if (gpMoveKeys[index] != down) {
            gpMoveKeys[index] = down
            NativeCore.sendKey(glfwKey, 0, if (down) 1 else 0, 0)
        }
    }

    private fun isGamepadActionActive(action: GamepadAction): Boolean {
        return gpActionSources[action]?.isNotEmpty() == true
    }

    private fun triggerGpSprint() {
        if (isGamepadActionActive(GamepadAction.SNEAK)) return
        if (!gpSprintActive) {
            gpSprintActive = true
            NativeCore.sendKey(GlfwKeys.LEFT_CONTROL, 0, 1, 0)
            if (useDoubleTapSprintFlag && gpMoveKeys[0]) {
                NativeCore.sendKey(GlfwKeys.W, 0, 0, 0)
                mainHandler.postDelayed({
                    if (gpMoveKeys[0]) NativeCore.sendKey(GlfwKeys.W, 0, 1, 0)
                }, 55L)
            }
        }
    }

    private fun clearGpSprint() {
        if (gpSprintActive) {
            gpSprintActive = false
            NativeCore.sendKey(GlfwKeys.LEFT_CONTROL, 0, 0, 0)
        }
    }

    private fun applyGamepadActionPress(action: GamepadAction, grabbed: Boolean) {
        when (action) {
            GamepadAction.NONE -> Unit
            GamepadAction.JUMP -> NativeCore.sendKey(GlfwKeys.SPACE, 0, 1, 0)
            GamepadAction.SNEAK -> {
                NativeCore.sendKey(GlfwKeys.LEFT_SHIFT, 0, 1, 0)
                clearGpSprint()
            }
            GamepadAction.SPRINT -> {
                if (gpSprintActive) clearGpSprint() else triggerGpSprint()
            }
            GamepadAction.ATTACK -> NativeCore.sendMouseButton(0, 1, 0)
            GamepadAction.USE -> NativeCore.sendMouseButton(1, 1, 0)
            GamepadAction.PICK_BLOCK -> NativeCore.sendMouseButton(2, 1, 0)
            GamepadAction.INVENTORY -> tapGlfwKey(GlfwKeys.E)
            GamepadAction.OFFHAND -> tapGlfwKey(GlfwKeys.F)
            GamepadAction.DROP -> tapGlfwKey(GlfwKeys.Q)
            GamepadAction.HOTBAR_PREV -> NativeCore.sendScroll(0.0, if (grabbed) 1.0 else 1.5)
            GamepadAction.HOTBAR_NEXT -> NativeCore.sendScroll(0.0, if (grabbed) -1.0 else -1.5)
            GamepadAction.CAMERA -> tapGlfwKey(GlfwKeys.F5)
            GamepadAction.CHAT -> openChatWithKeyboard()
            GamepadAction.DEBUG -> {
                tapGlfwKey(GlfwKeys.F3)
                if (grabbed || f3VisibleState.value) {
                    f3VisibleState.value = !f3VisibleState.value
                    f3HudExpandedState.value = false
                }
            }
            GamepadAction.SCREENSHOT -> tapGlfwKey(GlfwKeys.F2)
            GamepadAction.PAUSE -> tapGlfwKey(GlfwKeys.ESCAPE)
            GamepadAction.PLAYER_LIST -> NativeCore.sendKey(GlfwKeys.TAB, 0, 1, 0)
        }
    }

    private fun applyGamepadActionRelease(action: GamepadAction) {
        when (action) {
            GamepadAction.JUMP -> NativeCore.sendKey(GlfwKeys.SPACE, 0, 0, 0)
            GamepadAction.SNEAK -> NativeCore.sendKey(GlfwKeys.LEFT_SHIFT, 0, 0, 0)
            GamepadAction.ATTACK -> NativeCore.sendMouseButton(0, 0, 0)
            GamepadAction.USE -> NativeCore.sendMouseButton(1, 0, 0)
            GamepadAction.PICK_BLOCK -> NativeCore.sendMouseButton(2, 0, 0)
            GamepadAction.PLAYER_LIST -> NativeCore.sendKey(GlfwKeys.TAB, 0, 0, 0)
            else -> Unit
        }
    }

    private fun dispatchGamepadInput(input: GamepadInput, down: Boolean, grabbed: Boolean) {
        val action = controlsConfigState.value.actionFor(input)
        if (action == GamepadAction.NONE) return
        if (down) {
            val sources = gpActionSources.getOrPut(action) { HashSet() }
            val wasActive = sources.isNotEmpty()
            sources.add(input)
            if (!wasActive) {
                applyGamepadActionPress(action, grabbed)
            }
        } else {
            val sources = gpActionSources[action] ?: return
            if (sources.remove(input) && sources.isEmpty()) {
                gpActionSources.remove(action)
                applyGamepadActionRelease(action)
            }
        }
    }

    private fun releaseGamepadActions(keepPlayerList: Boolean = false) {
        val actions = gpActionSources.keys.toList()
        for (action in actions) {
            if (keepPlayerList && action == GamepadAction.PLAYER_LIST) continue
            gpActionSources.remove(action)
            applyGamepadActionRelease(action)
        }
    }

    private fun syncGpTriggers(grabbed: Boolean) {
        val wantLt = gpLtDigital || gpLtAnalog
        if (wantLt != gpLtEffective) {
            gpLtEffective = wantLt
            if (grabbed || !wantLt) {
                dispatchGamepadInput(GamepadInput.LT, wantLt, grabbed)
            }
        }
        val wantRt = gpRtDigital || gpRtAnalog
        if (wantRt != gpRtEffective) {
            gpRtEffective = wantRt
            if (grabbed || !wantRt) {
                dispatchGamepadInput(GamepadInput.RT, wantRt, grabbed)
            }
        }
    }

    private fun releaseAllGamepadInputs() {
        setGpMoveKey(0, GlfwKeys.W, false)
        setGpMoveKey(1, GlfwKeys.A, false)
        setGpMoveKey(2, GlfwKeys.S, false)
        setGpMoveKey(3, GlfwKeys.D, false)
        clearGpSprint()
        releaseGamepadActions(keepPlayerList = false)
        gpLtDigital = false
        gpLtAnalog = false
        gpLtEffective = false
        gpRtDigital = false
        gpRtAnalog = false
        gpRtEffective = false
        if (gpMenuLeftHeld) {
            gpMenuLeftHeld = false
            NativeCore.sendMouseButton(0, 0, 0)
        }
        if (gpMenuRightHeld) {
            gpMenuRightHeld = false
            NativeCore.sendMouseButton(1, 0, 0)
        }
        if (gpMenuShiftClickHeld) {
            gpMenuShiftClickHeld = false
            NativeCore.sendMouseButton(0, 0, 1)
            NativeCore.sendKey(GlfwKeys.LEFT_SHIFT, 0, 0, 0)
        }
        if (gpMenuTabHeld) {
            gpMenuTabHeld = false
            NativeCore.sendKey(GlfwKeys.TAB, 0, 0, 0)
        }
        gpHatUp = false
        gpHatDown = false
        gpHatLeft = false
        gpHatRight = false
        gpLeftX = 0f
        gpLeftY = 0f
        gpRightX = 0f
        gpRightY = 0f
    }

    private fun onCursorGrabStateChanged(grabbed: Boolean) {
        if (!grabbed) {
            setGpMoveKey(0, GlfwKeys.W, false)
            setGpMoveKey(1, GlfwKeys.A, false)
            setGpMoveKey(2, GlfwKeys.S, false)
            setGpMoveKey(3, GlfwKeys.D, false)
            clearGpSprint()
            releaseGamepadActions(keepPlayerList = true)
            gpLtDigital = false
            gpLtAnalog = false
            gpLtEffective = false
            gpRtDigital = false
            gpRtAnalog = false
            gpRtEffective = false
            if (controllerActiveState.value) {
                controllerCursorXState.floatValue = 0.5f
                controllerCursorYState.floatValue = 0.5f
                NativeCore.sendCursorNorm(0.5, 0.5)
            }
        } else {
            if (gpMenuLeftHeld) {
                gpMenuLeftHeld = false
                NativeCore.sendMouseButton(0, 0, 0)
            }
            if (gpMenuRightHeld) {
                gpMenuRightHeld = false
                NativeCore.sendMouseButton(1, 0, 0)
            }
            if (gpMenuShiftClickHeld) {
                gpMenuShiftClickHeld = false
                NativeCore.sendMouseButton(0, 0, 1)
                NativeCore.sendKey(GlfwKeys.LEFT_SHIFT, 0, 0, 0)
            }
            if (gpMenuTabHeld) {
                gpMenuTabHeld = false
                NativeCore.sendKey(GlfwKeys.TAB, 0, 0, 0)
            }
        }
    }

    private fun handleGamepadDpad(up: Boolean, down: Boolean, left: Boolean, right: Boolean) {
        val grabbed = NativeCore.isCursorGrabbed()
        if (up != gpHatUp) {
            if (up) activateController()
            if (grabbed || !up) dispatchGamepadInput(GamepadInput.DPAD_UP, up, grabbed)
        }
        if (down != gpHatDown) {
            if (down) activateController()
            if (grabbed || !down) dispatchGamepadInput(GamepadInput.DPAD_DOWN, down, grabbed)
        }
        if (left != gpHatLeft) {
            if (left) activateController()
            if (grabbed || !left) dispatchGamepadInput(GamepadInput.DPAD_LEFT, left, grabbed)
        }
        if (right != gpHatRight) {
            if (right) activateController()
            if (grabbed || !right) dispatchGamepadInput(GamepadInput.DPAD_RIGHT, right, grabbed)
        }
        gpHatUp = up
        gpHatDown = down
        gpHatLeft = left
        gpHatRight = right
    }

    private fun tickGamepadSticks() {
        val grabbed = NativeCore.isCursorGrabbed()
        if (grabbed) {
            val lDist = hypot(gpLeftX.toDouble(), gpLeftY.toDouble()).toFloat()
            if (lDist < 0.20f) {
                setGpMoveKey(0, GlfwKeys.W, false)
                setGpMoveKey(1, GlfwKeys.A, false)
                setGpMoveKey(2, GlfwKeys.S, false)
                setGpMoveKey(3, GlfwKeys.D, false)
                clearGpSprint()
            } else {
                val ux = gpLeftX / lDist
                val uy = gpLeftY / lDist
                val wantW = uy <= -0.3827f
                setGpMoveKey(0, GlfwKeys.W, wantW)
                setGpMoveKey(2, GlfwKeys.S, uy >= 0.3827f)
                setGpMoveKey(1, GlfwKeys.A, ux <= -0.3827f)
                setGpMoveKey(3, GlfwKeys.D, ux >= 0.3827f)
                if (!wantW) clearGpSprint()
            }

            val rDist = hypot(gpRightX.toDouble(), gpRightY.toDouble()).toFloat()
            if (rDist >= 0.16f) {
                val scaled = ((rDist - 0.16f) / 0.84f).coerceIn(0f, 1f)
                val curved = scaled.toDouble().pow(1.6)
                val dx = (gpRightX / rDist) * curved * 14.0
                val dy = (gpRightY / rDist) * curved * 14.0
                NativeCore.sendCursorDelta(dx, dy)
            }
        } else {
            val lDist = hypot(gpLeftX.toDouble(), gpLeftY.toDouble()).toFloat()
            val rDist = hypot(gpRightX.toDouble(), gpRightY.toDouble()).toFloat()
            val (sx, sy, dist) = if (rDist >= lDist) {
                Triple(gpRightX, gpRightY, rDist)
            } else {
                Triple(gpLeftX, gpLeftY, lDist)
            }
            if (dist >= 0.18f) {
                val scaled = ((dist - 0.18f) / 0.82f).coerceIn(0f, 1f)
                val curved = scaled.pow(1.5f)
                val nx = (controllerCursorXState.floatValue + (sx / dist) * curved * 0.015f).coerceIn(0f, 1f)
                val ny = (controllerCursorYState.floatValue + (sy / dist) * curved * 0.015f).coerceIn(0f, 1f)
                controllerCursorXState.floatValue = nx
                controllerCursorYState.floatValue = ny
                NativeCore.sendCursorNorm(nx.toDouble(), ny.toDouble())
            }
        }
    }

    private fun handleGamepadMotion(event: MotionEvent): Boolean {
        if (!isGamepadSource(event.source) || event.action != MotionEvent.ACTION_MOVE) return false
        val lx = event.getAxisValue(MotionEvent.AXIS_X)
        val ly = event.getAxisValue(MotionEvent.AXIS_Y)
        var rx = event.getAxisValue(MotionEvent.AXIS_Z)
        var ry = event.getAxisValue(MotionEvent.AXIS_RZ)
        if (abs(rx) < 0.01f && abs(ry) < 0.01f) {
            val altRx = event.getAxisValue(MotionEvent.AXIS_RX)
            val altRy = event.getAxisValue(MotionEvent.AXIS_RY)
            if (abs(altRx) >= 0.01f || abs(altRy) >= 0.01f) {
                rx = altRx
                ry = altRy
            }
        }
        gpLeftX = lx
        gpLeftY = ly
        gpRightX = rx
        gpRightY = ry
        if (hypot(lx.toDouble(), ly.toDouble()) >= 0.22 || hypot(rx.toDouble(), ry.toDouble()) >= 0.20) {
            activateController()
        }

        val ltVal = max(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE))
        val rtVal = max(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS))
        val nextLt = if (gpLtAnalog) ltVal >= 0.25f else ltVal >= 0.40f
        val nextRt = if (gpRtAnalog) rtVal >= 0.25f else rtVal >= 0.40f
        if (nextLt || nextRt) activateController()
        gpLtAnalog = nextLt
        gpRtAnalog = nextRt
        syncGpTriggers(NativeCore.isCursorGrabbed())

        val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        handleGamepadDpad(
            up = hatY < -0.5f,
            down = hatY > 0.5f,
            left = hatX < -0.5f,
            right = hatX > 0.5f
        )
        return true
    }

    private fun handleGamepadKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val isGamepadBtn = KeyEvent.isGamepadButton(code)
        val isGamepadDpad = isGamepadSource(event.source) && (
            code == KeyEvent.KEYCODE_DPAD_UP ||
                code == KeyEvent.KEYCODE_DPAD_DOWN ||
                code == KeyEvent.KEYCODE_DPAD_LEFT ||
                code == KeyEvent.KEYCODE_DPAD_RIGHT
            )
        if (!isGamepadBtn && !isGamepadDpad) return false
        if (event.action != KeyEvent.ACTION_DOWN && event.action != KeyEvent.ACTION_UP) return true
        val down = event.action == KeyEvent.ACTION_DOWN
        if (down && event.repeatCount > 0) return true

        activateController()
        val grabbed = NativeCore.isCursorGrabbed()

        if (isGamepadDpad) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> handleGamepadDpad(down, gpHatDown, gpHatLeft, gpHatRight)
                KeyEvent.KEYCODE_DPAD_DOWN -> handleGamepadDpad(gpHatUp, down, gpHatLeft, gpHatRight)
                KeyEvent.KEYCODE_DPAD_LEFT -> handleGamepadDpad(gpHatUp, gpHatDown, down, gpHatRight)
                KeyEvent.KEYCODE_DPAD_RIGHT -> handleGamepadDpad(gpHatUp, gpHatDown, gpHatLeft, down)
            }
            return true
        }

        when (code) {
            KeyEvent.KEYCODE_BUTTON_START -> {
                if (grabbed) {
                    dispatchGamepadInput(GamepadInput.START, down, true)
                } else if (down) {
                    tapGlfwKey(GlfwKeys.ESCAPE)
                }
                return true
            }
            KeyEvent.KEYCODE_BUTTON_SELECT -> {
                if (grabbed) {
                    dispatchGamepadInput(GamepadInput.SELECT, down, true)
                } else if (gpMenuTabHeld != down) {
                    gpMenuTabHeld = down
                    NativeCore.sendKey(GlfwKeys.TAB, 0, if (down) 1 else 0, 0)
                }
                return true
            }
            KeyEvent.KEYCODE_BUTTON_L1 -> {
                if (grabbed) {
                    dispatchGamepadInput(GamepadInput.LB, down, true)
                } else if (down) {
                    NativeCore.sendScroll(0.0, 1.5)
                }
                return true
            }
            KeyEvent.KEYCODE_BUTTON_R1 -> {
                if (grabbed) {
                    dispatchGamepadInput(GamepadInput.RB, down, true)
                } else if (down) {
                    NativeCore.sendScroll(0.0, -1.5)
                }
                return true
            }
            KeyEvent.KEYCODE_BUTTON_L2 -> {
                gpLtDigital = down
                syncGpTriggers(grabbed)
                return true
            }
            KeyEvent.KEYCODE_BUTTON_R2 -> {
                gpRtDigital = down
                syncGpTriggers(grabbed)
                return true
            }
            KeyEvent.KEYCODE_BUTTON_A -> {
                if (grabbed) {
                    dispatchGamepadInput(GamepadInput.A, down, true)
                } else {
                    if (gpMenuLeftHeld != down) {
                        gpMenuLeftHeld = down
                        NativeCore.sendCursorNorm(
                            controllerCursorXState.floatValue.toDouble(),
                            controllerCursorYState.floatValue.toDouble()
                        )
                        NativeCore.sendMouseButton(0, if (down) 1 else 0, 0)
                    }
                }
                return true
            }
            KeyEvent.KEYCODE_BUTTON_B -> {
                if (grabbed) {
                    dispatchGamepadInput(GamepadInput.B, down, true)
                } else if (down) {
                    tapGlfwKey(GlfwKeys.ESCAPE)
                }
                return true
            }
            KeyEvent.KEYCODE_BUTTON_X -> {
                if (grabbed) {
                    dispatchGamepadInput(GamepadInput.X, down, true)
                } else {
                    if (gpMenuRightHeld != down) {
                        gpMenuRightHeld = down
                        NativeCore.sendCursorNorm(
                            controllerCursorXState.floatValue.toDouble(),
                            controllerCursorYState.floatValue.toDouble()
                        )
                        NativeCore.sendMouseButton(1, if (down) 1 else 0, 0)
                    }
                }
                return true
            }
            KeyEvent.KEYCODE_BUTTON_Y -> {
                if (grabbed) {
                    dispatchGamepadInput(GamepadInput.Y, down, true)
                } else {
                    if (gpMenuShiftClickHeld != down) {
                        gpMenuShiftClickHeld = down
                        NativeCore.sendCursorNorm(
                            controllerCursorXState.floatValue.toDouble(),
                            controllerCursorYState.floatValue.toDouble()
                        )
                        if (down) {
                            NativeCore.sendKey(GlfwKeys.LEFT_SHIFT, 0, 1, 1)
                            NativeCore.sendMouseButton(0, 1, 1)
                        } else {
                            NativeCore.sendMouseButton(0, 0, 1)
                            NativeCore.sendKey(GlfwKeys.LEFT_SHIFT, 0, 0, 0)
                        }
                    }
                }
                return true
            }
            KeyEvent.KEYCODE_BUTTON_THUMBL -> {
                if (grabbed) {
                    dispatchGamepadInput(GamepadInput.L3, down, true)
                } else if (!down) {
                    dispatchGamepadInput(GamepadInput.L3, false, false)
                }
                return true
            }
            KeyEvent.KEYCODE_BUTTON_THUMBR -> {
                if (grabbed) {
                    dispatchGamepadInput(GamepadInput.R3, down, true)
                } else if (!down) {
                    dispatchGamepadInput(GamepadInput.R3, false, false)
                }
                return true
            }
            else -> return true
        }
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (handleGamepadMotion(event)) return true
        val isMouse = event.isFromSource(InputDevice.SOURCE_MOUSE) ||
            event.isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE)
        if (event.actionMasked == MotionEvent.ACTION_HOVER_MOVE && isMouse) {
            if (!mouseActiveState.value) mouseActiveState.value = true
            if (controllerActiveState.value) controllerActiveState.value = false
            if (!NativeCore.isCursorGrabbed()) {
                val viewW = window.decorView.width.coerceAtLeast(1).toDouble()
                val viewH = window.decorView.height.coerceAtLeast(1).toDouble()
                NativeCore.sendCursorNorm(
                    (event.x / viewW).coerceIn(0.0, 1.0),
                    (event.y / viewH).coerceIn(0.0, 1.0)
                )
            }
            return true
        }
        if (event.actionMasked == MotionEvent.ACTION_SCROLL) {
            if (isMouse && !mouseActiveState.value) mouseActiveState.value = true
            val vScroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL).toDouble()
            val hScroll = event.getAxisValue(MotionEvent.AXIS_HSCROLL).toDouble()
            if (vScroll != 0.0 || hScroll != 0.0) {
                if (!NativeCore.isCursorGrabbed()) {
                    val viewW = window.decorView.width.coerceAtLeast(1).toDouble()
                    val viewH = window.decorView.height.coerceAtLeast(1).toDouble()
                    NativeCore.sendCursorNorm(
                        (event.x / viewW).coerceIn(0.0, 1.0),
                        (event.y / viewH).coerceIn(0.0, 1.0)
                    )
                }
                NativeCore.sendScroll(hScroll, vScroll)
                return true
            }
        }
        return super.onGenericMotionEvent(event)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (handleGamepadKeyEvent(event)) return true
        return if (handleGameKeyEvent(event)) true else super.dispatchKeyEvent(event)
    }

    private fun handleGameKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_MULTIPLE) {
            val chars = event.characters
            if (!chars.isNullOrEmpty()) {
                emitTextToGame(chars)
                return true
            }
            val glfwKey = mapAndroidKeyToGlfw(event.keyCode)
            if (glfwKey != 0) {
                repeat(event.repeatCount.coerceIn(1, 32)) { tapGlfwKey(glfwKey) }
                return true
            }
            return false
        }
        val action = when (event.action) {
            KeyEvent.ACTION_DOWN -> 1
            KeyEvent.ACTION_UP -> 0
            else -> return false
        }
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            val imeVisible = ViewCompat.getRootWindowInsets(window.decorView)
                ?.isVisible(WindowInsetsCompat.Type.ime()) == true
            if (imeVisible) {
                if (action == 1) hideSoftKeyboard()
                return true
            }
            NativeCore.sendKey(GlfwKeys.ESCAPE, 0, action, 0)
            return true
        }
        val mods = mapAndroidMetaToGlfw(event.metaState)
        val glfwKey = mapAndroidKeyToGlfw(event.keyCode)
        if (glfwKey != 0) {
            if (action == 1) heldPhysicalKeys.add(glfwKey) else heldPhysicalKeys.remove(glfwKey)
            NativeCore.sendKey(glfwKey, event.scanCode, action, mods)
            if (glfwKey == GlfwKeys.F3 && action == 0 && (NativeCore.isCursorGrabbed() || f3VisibleState.value)) {
                f3VisibleState.value = !f3VisibleState.value
                f3HudExpandedState.value = false
            }
        }
        val unicode = event.unicodeChar
        val printable = unicode >= 32 && (unicode and KeyCharacterMap.COMBINING_ACCENT) == 0
        if (action == 1 && printable && (mods and 2) == 0 && !NativeCore.isCursorGrabbed()) {
            NativeCore.sendChar(unicode)
        }
        return glfwKey != 0 || printable
    }

    private fun mapAndroidMetaToGlfw(metaState: Int): Int {
        var mods = 0
        if ((metaState and KeyEvent.META_SHIFT_ON) != 0) mods = mods or 1
        if ((metaState and KeyEvent.META_CTRL_ON) != 0) mods = mods or 2
        if ((metaState and KeyEvent.META_ALT_ON) != 0) mods = mods or 4
        if ((metaState and KeyEvent.META_META_ON) != 0) mods = mods or 8
        return mods
    }

    private fun mapAndroidKeyToGlfw(code: Int): Int = when (code) {
        KeyEvent.KEYCODE_SPACE -> GlfwKeys.SPACE
        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> GlfwKeys.ENTER
        KeyEvent.KEYCODE_DEL -> GlfwKeys.BACKSPACE
        KeyEvent.KEYCODE_FORWARD_DEL -> GlfwKeys.DELETE
        KeyEvent.KEYCODE_TAB -> GlfwKeys.TAB
        KeyEvent.KEYCODE_ESCAPE -> GlfwKeys.ESCAPE
        KeyEvent.KEYCODE_INSERT -> GlfwKeys.INSERT
        KeyEvent.KEYCODE_DPAD_RIGHT -> GlfwKeys.RIGHT
        KeyEvent.KEYCODE_DPAD_LEFT -> GlfwKeys.LEFT
        KeyEvent.KEYCODE_DPAD_DOWN -> GlfwKeys.DOWN
        KeyEvent.KEYCODE_DPAD_UP -> GlfwKeys.UP
        KeyEvent.KEYCODE_PAGE_UP -> GlfwKeys.PAGE_UP
        KeyEvent.KEYCODE_PAGE_DOWN -> GlfwKeys.PAGE_DOWN
        KeyEvent.KEYCODE_MOVE_HOME -> GlfwKeys.HOME
        KeyEvent.KEYCODE_MOVE_END -> GlfwKeys.END
        KeyEvent.KEYCODE_MINUS -> GlfwKeys.MINUS
        KeyEvent.KEYCODE_EQUALS -> GlfwKeys.EQUAL
        KeyEvent.KEYCODE_LEFT_BRACKET -> GlfwKeys.LEFT_BRACKET
        KeyEvent.KEYCODE_RIGHT_BRACKET -> GlfwKeys.RIGHT_BRACKET
        KeyEvent.KEYCODE_BACKSLASH -> GlfwKeys.BACKSLASH
        KeyEvent.KEYCODE_SEMICOLON -> GlfwKeys.SEMICOLON
        KeyEvent.KEYCODE_APOSTROPHE -> GlfwKeys.APOSTROPHE
        KeyEvent.KEYCODE_COMMA -> GlfwKeys.COMMA
        KeyEvent.KEYCODE_PERIOD -> GlfwKeys.PERIOD
        KeyEvent.KEYCODE_SLASH -> GlfwKeys.SLASH
        KeyEvent.KEYCODE_GRAVE -> GlfwKeys.GRAVE_ACCENT
        KeyEvent.KEYCODE_SHIFT_LEFT -> GlfwKeys.LEFT_SHIFT
        KeyEvent.KEYCODE_SHIFT_RIGHT -> GlfwKeys.RIGHT_SHIFT
        KeyEvent.KEYCODE_CTRL_LEFT -> GlfwKeys.LEFT_CONTROL
        KeyEvent.KEYCODE_CTRL_RIGHT -> GlfwKeys.RIGHT_CONTROL
        KeyEvent.KEYCODE_ALT_LEFT -> GlfwKeys.LEFT_ALT
        KeyEvent.KEYCODE_ALT_RIGHT -> GlfwKeys.RIGHT_ALT
        KeyEvent.KEYCODE_CAPS_LOCK -> GlfwKeys.CAPS_LOCK
        KeyEvent.KEYCODE_SCROLL_LOCK -> GlfwKeys.SCROLL_LOCK
        KeyEvent.KEYCODE_NUM_LOCK -> GlfwKeys.NUM_LOCK
        KeyEvent.KEYCODE_NUMPAD_DOT -> GlfwKeys.KP_DECIMAL
        KeyEvent.KEYCODE_NUMPAD_DIVIDE -> GlfwKeys.KP_DIVIDE
        KeyEvent.KEYCODE_NUMPAD_MULTIPLY -> GlfwKeys.KP_MULTIPLY
        KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> GlfwKeys.KP_SUBTRACT
        KeyEvent.KEYCODE_NUMPAD_ADD -> GlfwKeys.KP_ADD
        KeyEvent.KEYCODE_NUMPAD_EQUALS -> GlfwKeys.KP_EQUAL
        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> GlfwKeys.KP_0 + (code - KeyEvent.KEYCODE_NUMPAD_0)
        in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> GlfwKeys.F1 + (code - KeyEvent.KEYCODE_F1)
        in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> 65 + (code - KeyEvent.KEYCODE_A)
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> 48 + (code - KeyEvent.KEYCODE_0)
        else -> 0
    }

    override fun onDestroy() {
        releasePointerCaptureSafely()
        releaseHeldPhysicalInputs()
        updateGameState(loading = false, active = false)
        displayManager?.unregisterDisplayListener(displayListener)
        displayManager = null
        powerManager?.removeThermalStatusListener(thermalListener)
        powerManager = null
        inputManager?.unregisterInputDeviceListener(inputDeviceListener)
        inputManager = null
        releaseAllGamepadInputs()
        mainHandler.removeCallbacksAndMessages(null)
        pendingKeyReleases.clear()
        val finishing = isFinishing
        super.onDestroy()
        if (finishing) NativeCore.stopInstance()
        NativeCore.updateSurface(null)
        NativeCore.setLogCallback(null)
        NativeCore.setClipboardBridge(null)
        if (finishing) {
            Process.killProcess(Process.myPid())
        }
    }
}

@Composable
private fun GameSurfaceScreen(
    instanceName: String,
    logs: List<String>,
    showLogOverlay: Boolean,
    isGameLoading: Boolean,
    showControls: Boolean,
    desktopOrMouse: Boolean,
    isDesktopMode: Boolean,
    cursorGrabbed: Boolean,
    controllerActive: Boolean,
    gamepadConnected: Boolean,
    controllerCursorX: Float,
    controllerCursorY: Float,
    f3Visible: Boolean,
    f3HudExpanded: Boolean,
    thermalStatus: Int,
    useDoubleTapSprint: Boolean,
    hudAlpha: Float,
    surfaceWidth: Int,
    surfaceHeight: Int,
    controlsConfig: ControlsConfig,
    onTouchInteract: () -> Unit,
    onMouseInteract: () -> Unit,
    onCapturedPointerMotion: (MotionEvent) -> Boolean,
    onMouseButtonChange: (Int, Boolean, Int) -> Unit,
    onToggleLog: () -> Unit,
    onToggleControls: () -> Unit,
    onToggleKeyboard: () -> Unit,
    onPasteClipboard: () -> Unit,
    onOpenChat: () -> Unit,
    onToggleF3: () -> Unit,
    onExpandF3Hud: () -> Unit,
    onScreenshot: () -> Unit,
    onSelectHotbarSlot: (Int) -> Unit,
    onCopyLogs: () -> Unit,
    onCopyCrash: () -> Unit,
    onStop: () -> Unit,
    onSurfaceLayout: (SurfaceHolder, Int, Int) -> Unit,
    onSurfaceCreated: (SurfaceHolder, Int, Int) -> Unit,
    onCaptureViewReady: (DesktopPointerCaptureView) -> Unit,
    onImeViewReady: (GameImeInputView) -> Unit,
    onImeText: (String) -> Unit,
    onImeBackspace: (Int) -> Unit,
    onImeDelete: (Int) -> Unit,
    onImeEnter: () -> Unit,
    onImeKeyEvent: (KeyEvent) -> Boolean,
    onSurfaceChanged: (SurfaceHolder, Int, Int) -> Unit,
    onSurfaceDestroyed: () -> Unit
) {
    val touchScope = rememberCoroutineScope()
    var sneakToggled by remember { mutableStateOf(false) }
    var menuShiftEnabled by remember { mutableStateOf(false) }
    var menuRightClickEnabled by remember { mutableStateOf(false) }
    var stopMenuExpanded by remember { mutableStateOf(false) }
    var prevMouseMask by remember { mutableIntStateOf(0) }
    val currentMenuShift by rememberUpdatedState(menuShiftEnabled)
    val currentMenuRightClick by rememberUpdatedState(menuRightClickEnabled)

    LaunchedEffect(cursorGrabbed) {
        if (cursorGrabbed) {
            prevMouseMask = 0
        }
        if (!cursorGrabbed && sneakToggled) {
            sneakToggled = false
            NativeCore.sendKey(GlfwKeys.LEFT_SHIFT, 0, 0, 0)
        }
        if (cursorGrabbed) {
            if (menuShiftEnabled) {
                menuShiftEnabled = false
                NativeCore.sendKey(GlfwKeys.LEFT_SHIFT, 0, 0, 0)
            }
            if (menuRightClickEnabled) {
                menuRightClickEnabled = false
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (sneakToggled || menuShiftEnabled) {
                NativeCore.sendKey(GlfwKeys.LEFT_SHIFT, 0, 0, 0)
            }
        }
    }

    val cutoutHorizontal = Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))

    val currentOnMouseInteract by rememberUpdatedState(onMouseInteract)
    val currentOnCapturedMotion by rememberUpdatedState(onCapturedPointerMotion)
    val currentOnMouseButtonChange by rememberUpdatedState(onMouseButtonChange)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .then(
                if (isDesktopMode) {
                    Modifier.windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.captionBar))
                } else {
                    Modifier
                }
            )
    ) {
        AndroidView(
            modifier = Modifier.size(1.dp),
            factory = { ctx ->
                DesktopPointerCaptureView(
                    context = ctx,
                    onCapturedMotion = { ev -> currentOnCapturedMotion(ev) }
                ).also(onCaptureViewReady)
            }
        )

        AndroidView(
            modifier = Modifier.size(1.dp),
            factory = { ctx ->
                GameImeInputView(
                    context = ctx,
                    isCursorGrabbed = { NativeCore.isCursorGrabbed() },
                    onTextCommitted = onImeText,
                    onBackspace = onImeBackspace,
                    onDelete = onImeDelete,
                    onEnter = onImeEnter,
                    onKeyEvent = onImeKeyEvent
                ).also(onImeViewReady)
            }
        )

        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                        val newW = right - left
                        val newH = bottom - top
                        val oldW = oldRight - oldLeft
                        val oldH = oldBottom - oldTop
                        if (newW > 0 && newH > 0 && (newW != oldW || newH != oldH)) {
                            onSurfaceLayout(holder, newW, newH)
                        }
                    }
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) =
                            onSurfaceCreated(holder, width, height)
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                            onSurfaceChanged(holder, width, height)
                        }
                        override fun surfaceDestroyed(holder: SurfaceHolder) = onSurfaceDestroyed()
                    })
                }
            }
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.type == PointerEventType.Scroll) {
                                var dx = 0.0
                                var dy = 0.0
                                var scrollPos: Offset? = null
                                for (c in event.changes) {
                                    if (c.scrollDelta.x != 0f || c.scrollDelta.y != 0f) {
                                        dx -= c.scrollDelta.x.toDouble()
                                        dy -= c.scrollDelta.y.toDouble()
                                        if (scrollPos == null) scrollPos = c.position
                                        c.consume()
                                    }
                                }
                                if (dx != 0.0 || dy != 0.0) {
                                    currentOnMouseInteract()
                                    val w = size.width.coerceAtLeast(1).toDouble()
                                    val h = size.height.coerceAtLeast(1).toDouble()
                                    if (scrollPos != null && !NativeCore.isCursorGrabbed()) {
                                        NativeCore.sendCursorNorm(
                                            (scrollPos.x / w).coerceIn(0.0, 1.0),
                                            (scrollPos.y / h).coerceIn(0.0, 1.0)
                                        )
                                    }
                                    NativeCore.sendScroll(dx, dy)
                                }
                                continue
                            }
                            val mouseChange = event.changes.firstOrNull { it.type == PointerType.Mouse }
                                ?: continue
                            currentOnMouseInteract()
                            val w = size.width.coerceAtLeast(1).toDouble()
                            val h = size.height.coerceAtLeast(1).toDouble()
                            if (!NativeCore.isCursorGrabbed()) {
                                NativeCore.sendCursorNorm(
                                    (mouseChange.position.x / w).coerceIn(0.0, 1.0),
                                    (mouseChange.position.y / h).coerceIn(0.0, 1.0)
                                )
                            }
                            var mask = 0
                            if (event.buttons.isPrimaryPressed) mask = mask or 1
                            if (event.buttons.isSecondaryPressed) mask = mask or 2
                            if (event.buttons.isTertiaryPressed) mask = mask or 4
                            if (event.buttons.isBackPressed) mask = mask or 8
                            if (event.buttons.isForwardPressed) mask = mask or 16
                            val diff = mask xor prevMouseMask
                            if (diff != 0) {
                                var mods = 0
                                if (event.keyboardModifiers.isShiftPressed) mods = mods or 1
                                if (event.keyboardModifiers.isCtrlPressed) mods = mods or 2
                                if (event.keyboardModifiers.isAltPressed) mods = mods or 4
                                if (event.keyboardModifiers.isMetaPressed) mods = mods or 8
                                for (btn in 0..4) {
                                    val bit = 1 shl btn
                                    if ((diff and bit) != 0) {
                                        currentOnMouseButtonChange(btn, (mask and bit) != 0, mods)
                                    }
                                }
                                prevMouseMask = mask
                            }
                        }
                    }
                }
                .pointerInput(Unit) {
                    val touchSlopPx = viewConfiguration.touchSlop.coerceAtLeast(16.dp.toPx())
                    val scrollUnitPx = 22.dp.toPx().toDouble()
                    val longPressMs = 360L
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = true)
                        if (down.type == PointerType.Mouse) {
                            return@awaitEachGesture
                        }
                        onTouchInteract()
                        val w = size.width.coerceAtLeast(1).toDouble()
                        val h = size.height.coerceAtLeast(1).toDouble()
                        val grabbed = NativeCore.isCursorGrabbed()
                        val startX = down.position.x
                        val startY = down.position.y
                        var lastX = startX
                        var lastY = startY
                        var curX = startX
                        var curY = startY

                        val nx0 = (startX / w).coerceIn(0.0, 1.0)
                        val ny0 = (startY / h).coerceIn(0.0, 1.0)
                        val downTimeMs = System.currentTimeMillis()

                        var menuMode = 0
                        var mouseDownSent = false
                        var dragButton = 0
                        var dragMods = 0
                        var multiTouchActive = false
                        var pendingScrollX = 0.0
                        var pendingScrollY = 0.0

                        if (!grabbed) {
                            NativeCore.sendCursorNorm(nx0, ny0)
                        }

                        var pressed = true
                        while (pressed) {
                            val event = awaitPointerEvent()
                            val activePointers = event.changes.filter { it.pressed }
                            if (activePointers.isEmpty()) {
                                val releaseChange = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                if (releaseChange != null) {
                                    curX = releaseChange.position.x
                                    curY = releaseChange.position.y
                                }
                                if (!grabbed) {
                                    val nx1 = (curX / w).coerceIn(0.0, 1.0)
                                    val ny1 = (curY / h).coerceIn(0.0, 1.0)
                                    when (menuMode) {
                                        2 -> if (mouseDownSent) {
                                            NativeCore.sendCursorNorm(nx1, ny1)
                                            NativeCore.sendMouseButton(dragButton, 0, dragMods)
                                        }
                                        1 -> {
                                            if (abs(pendingScrollX) >= 0.02 || abs(pendingScrollY) >= 0.02) {
                                                NativeCore.sendScroll(pendingScrollX, pendingScrollY)
                                            }
                                        }
                                        else -> {
                                            val tapButton = if (currentMenuRightClick) 1 else 0
                                            val tapMods = if (currentMenuShift) 1 else 0
                                            touchScope.launch {
                                                NativeCore.sendCursorNorm(nx1, ny1)
                                                delay(20L)
                                                NativeCore.sendMouseButton(tapButton, 1, tapMods)
                                                delay(45L)
                                                NativeCore.sendMouseButton(tapButton, 0, tapMods)
                                            }
                                        }
                                    }
                                }
                                pressed = false
                                break
                            }

                            if (grabbed) {
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: activePointers.first()
                                curX = change.position.x
                                curY = change.position.y
                                if (event.type == PointerEventType.Move) {
                                    NativeCore.sendCursorDelta((curX - lastX) * 0.65, (curY - lastY) * 0.65)
                                    lastX = curX
                                    lastY = curY
                                }
                                continue
                            }

                            if (activePointers.size >= 2 && menuMode != 2) {
                                val avgX = activePointers.map { it.position.x }.average().toFloat()
                                val avgY = activePointers.map { it.position.y }.average().toFloat()
                                if (!multiTouchActive) {
                                    multiTouchActive = true
                                    menuMode = 1
                                    lastX = avgX
                                    lastY = avgY
                                } else if (event.type == PointerEventType.Move) {
                                    pendingScrollX += (avgX - lastX) / scrollUnitPx
                                    pendingScrollY += (avgY - lastY) / scrollUnitPx
                                    if (abs(pendingScrollX) >= 0.05 || abs(pendingScrollY) >= 0.05) {
                                        NativeCore.sendScroll(pendingScrollX, pendingScrollY)
                                        pendingScrollX = 0.0
                                        pendingScrollY = 0.0
                                    }
                                    lastX = avgX
                                    lastY = avgY
                                }
                                continue
                            }

                            val change = activePointers.firstOrNull { it.id == down.id } ?: activePointers.first()
                            curX = change.position.x
                            curY = change.position.y
                            if (multiTouchActive) {
                                multiTouchActive = false
                                lastX = curX
                                lastY = curY
                                continue
                            }

                            if (event.type == PointerEventType.Move) {
                                val dx = curX - lastX
                                val dy = curY - lastY
                                val totalDx = curX - startX
                                val totalDy = curY - startY

                                if (menuMode == 0) {
                                    if (hypot(totalDx.toDouble(), totalDy.toDouble()) >= touchSlopPx) {
                                        if (abs(totalDy) >= abs(totalDx)) {
                                            menuMode = 1
                                            NativeCore.sendCursorNorm(nx0, ny0)
                                            NativeCore.sendScroll(0.0, totalDy / scrollUnitPx)
                                        } else {
                                            menuMode = 2
                                            dragButton = if (currentMenuRightClick) 1 else 0
                                            dragMods = if (currentMenuShift) 1 else 0
                                            NativeCore.sendCursorNorm(nx0, ny0)
                                            NativeCore.sendMouseButton(dragButton, 1, dragMods)
                                            mouseDownSent = true
                                            NativeCore.sendCursorNorm(
                                                (curX / w).coerceIn(0.0, 1.0),
                                                (curY / h).coerceIn(0.0, 1.0)
                                            )
                                        }
                                    } else if (System.currentTimeMillis() - downTimeMs >= longPressMs) {
                                        menuMode = 2
                                        dragButton = if (currentMenuRightClick) 1 else 0
                                        dragMods = if (currentMenuShift) 1 else 0
                                        NativeCore.sendCursorNorm(nx0, ny0)
                                        NativeCore.sendMouseButton(dragButton, 1, dragMods)
                                        mouseDownSent = true
                                    }
                                } else if (menuMode == 1) {
                                    pendingScrollX += dx / scrollUnitPx
                                    pendingScrollY += dy / scrollUnitPx
                                    if (abs(pendingScrollX) >= 0.05 || abs(pendingScrollY) >= 0.05) {
                                        NativeCore.sendScroll(pendingScrollX, pendingScrollY)
                                        pendingScrollX = 0.0
                                        pendingScrollY = 0.0
                                    }
                                } else {
                                    NativeCore.sendCursorNorm(
                                        (curX / w).coerceIn(0.0, 1.0),
                                        (curY / h).coerceIn(0.0, 1.0)
                                    )
                                }
                                lastX = curX
                                lastY = curY
                            }
                        }
                    }
                }
        )

        if (isGameLoading && !showLogOverlay) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0E140F))
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = "Initializing Java",
                        color = Color(0xFFE0E5DE),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        val cleanF3Active = f3Visible && !f3HudExpanded && cursorGrabbed && !showLogOverlay && !desktopOrMouse
        val showControllerUtilityKeys = !showControls && !desktopOrMouse && (controllerActive || gamepadConnected)
        val showTopLeftControls = !showLogOverlay && !cleanF3Active && !desktopOrMouse &&
            (showControls || showControllerUtilityKeys || !cursorGrabbed)

        val topRightActions: @Composable () -> Unit = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.alpha(if (showLogOverlay) 1f else if (desktopOrMouse) 0.55f else hudAlpha)
            ) {
                if (showLogOverlay) {
                    HudSmallButton("Hide Console", onClick = onToggleLog)
                    HudSmallButton("Copy", onClick = onCopyLogs)
                } else {
                    if (thermalStatus >= PowerManager.THERMAL_STATUS_MODERATE) {
                        val isHot = thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .height(32.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (isHot) Color(0xCCF59E0B) else Color(0xAAEAB308))
                                .padding(horizontal = 10.dp)
                        ) {
                            Text(
                                text = if (isHot) "Hot" else "Warm",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.Black
                            )
                        }
                    }
                    if (!desktopOrMouse) {
                        HudSmallButton(if (showControls) "Hide Pad" else "Pad", onClick = onToggleControls)
                        HudSmallButton("KB", onClick = onToggleKeyboard)
                        if (!cursorGrabbed) {
                            HudSmallButton("Paste", onClick = onPasteClipboard)
                        }
                    }
                }
                Box {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Color(0x99262B36))
                            .clickable { stopMenuExpanded = true }
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Settings",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = stopMenuExpanded,
                        onDismissRequest = { stopMenuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(if (showLogOverlay) "Hide Console" else "Show Console") },
                            onClick = {
                                stopMenuExpanded = false
                                onToggleLog()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Copy Log") },
                            onClick = {
                                stopMenuExpanded = false
                                onCopyLogs()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Copy Crash") },
                            onClick = {
                                stopMenuExpanded = false
                                onCopyCrash()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Stop Instance", color = MaterialTheme.colorScheme.error) },
                            onClick = {
                                stopMenuExpanded = false
                                onStop()
                            }
                        )
                    }
                }
            }
        }

        if (!cleanF3Active) {
            if (desktopOrMouse) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .then(cutoutHorizontal)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    topRightActions()
                }
            } else {
                val compactTopBar = maxWidth < 760.dp
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .then(cutoutHorizontal)
                        .padding(horizontal = 24.dp, vertical = 12.dp)
                ) {
                    if (showTopLeftControls) {
                        Column(
                            modifier = Modifier.alpha(hudAlpha),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (showControls) {
                                if (compactTopBar) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        HoldKeyPad("ESC", GlfwKeys.ESCAPE, width = 50.dp, height = 34.dp)
                                        HoldKeyPad("TAB", GlfwKeys.TAB, width = 50.dp, height = 34.dp)
                                        TapHudPad("CHAT", width = 56.dp, height = 34.dp, onTap = onOpenChat)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        ToggleHudPad(
                                            label = "F3",
                                            active = f3Visible,
                                            activeColor = Color(0xCC16A34A),
                                            width = 46.dp,
                                            height = 34.dp,
                                            onToggle = onToggleF3
                                        )
                                        HoldKeyPad("F5", GlfwKeys.F5, width = 46.dp, height = 34.dp)
                                        TapHudPad("F2", width = 46.dp, height = 34.dp, onTap = onScreenshot)
                                    }
                                } else {
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        HoldKeyPad("ESC", GlfwKeys.ESCAPE, width = 50.dp, height = 34.dp)
                                        ToggleHudPad(
                                            label = "F3",
                                            active = f3Visible,
                                            activeColor = Color(0xCC16A34A),
                                            width = 44.dp,
                                            height = 34.dp,
                                            onToggle = onToggleF3
                                        )
                                        HoldKeyPad("F5", GlfwKeys.F5, width = 44.dp, height = 34.dp)
                                        TapHudPad("F2", width = 44.dp, height = 34.dp, onTap = onScreenshot)
                                        HoldKeyPad("TAB", GlfwKeys.TAB, width = 50.dp, height = 34.dp)
                                        TapHudPad("CHAT", width = 56.dp, height = 34.dp, onTap = onOpenChat)
                                    }
                                }
                            } else if (showControllerUtilityKeys) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    ToggleHudPad(
                                        label = "F3",
                                        active = f3Visible,
                                        activeColor = Color(0xCC16A34A),
                                        width = 46.dp,
                                        height = 34.dp,
                                        onToggle = onToggleF3
                                    )
                                    HoldKeyPad("F5", GlfwKeys.F5, width = 46.dp, height = 34.dp)
                                    TapHudPad("F2", width = 46.dp, height = 34.dp, onTap = onScreenshot)
                                }
                            }
                            if (!cursorGrabbed) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (!showControls) {
                                        HoldKeyPad("ESC", GlfwKeys.ESCAPE, width = 50.dp, height = 34.dp)
                                    }
                                    ToggleHudPad(
                                        label = "SHIFT",
                                        active = menuShiftEnabled,
                                        width = 60.dp,
                                        height = 34.dp,
                                        onToggle = {
                                            val next = !menuShiftEnabled
                                            menuShiftEnabled = next
                                            NativeCore.sendKey(GlfwKeys.LEFT_SHIFT, 0, if (next) 1 else 0, if (next) 1 else 0)
                                        }
                                    )
                                    ToggleHudPad(
                                        label = "R-CLK",
                                        active = menuRightClickEnabled,
                                        width = 62.dp,
                                        height = 34.dp,
                                        onToggle = { menuRightClickEnabled = !menuRightClickEnabled }
                                    )
                                }
                            }
                        }
                    }
                    topRightActions()
                }
            }
        }

        if (cleanF3Active) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp)
                    .alpha(hudAlpha),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ToggleHudPad(
                    label = "F3",
                    active = true,
                    activeColor = Color(0xCC16A34A),
                    width = 40.dp,
                    height = 28.dp,
                    onToggle = onToggleF3
                )
                TapHudPad("HUD", width = 46.dp, height = 28.dp, onTap = onExpandF3Hud)
            }
        }

        if (showControls && !showLogOverlay) {
            if (!controlsConfig.customTouchLayout) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .then(cutoutHorizontal)
                        .padding(start = 28.dp, bottom = 22.dp)
                        .alpha(hudAlpha),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    VirtualJoystick(
                        size = 138.dp,
                        knobSize = 52.dp,
                        sneakActive = sneakToggled,
                        useDoubleTapSprint = useDoubleTapSprint
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ToggleHudPad(
                            label = "SNK",
                            active = sneakToggled,
                            width = 66.dp,
                            height = 40.dp,
                            onToggle = {
                                val next = !sneakToggled
                                sneakToggled = next
                                NativeCore.sendKey(GlfwKeys.LEFT_SHIFT, 0, if (next) 1 else 0, 0)
                            }
                        )
                        HoldKeyPad("DRP", GlfwKeys.Q, width = 66.dp, height = 40.dp)
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .then(cutoutHorizontal)
                        .padding(end = 28.dp, bottom = 22.dp)
                        .alpha(hudAlpha),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        HoldKeyPad("OFF", GlfwKeys.F, width = 68.dp, height = 38.dp)
                        HoldMousePad("PICK", button = 2, width = 68.dp, height = 38.dp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        HoldMousePad("ATK", button = 0)
                        HoldMousePad("USE", button = 1)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        HoldKeyPad("INV", GlfwKeys.E, width = 64.dp, height = 48.dp)
                        HoldKeyPad("JMP", GlfwKeys.SPACE, width = 74.dp, height = 48.dp)
                    }
                }
            } else {
                val density = LocalDensity.current
                val boxW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                val boxH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
                TouchControlId.entries.forEach { id ->
                    val placement = controlsConfig.placementFor(id)
                    if (!placement.visible) return@forEach
                    val btnW = (id.baseW * placement.scale).dp
                    val btnH = (id.baseH * placement.scale).dp
                    val btnWpx = with(density) { btnW.toPx() }
                    val btnHpx = with(density) { btnH.toPx() }
                    val maxOffsetX = (boxW - btnWpx).roundToInt().coerceAtLeast(0)
                    val maxOffsetY = (boxH - btnHpx).roundToInt().coerceAtLeast(0)
                    val offsetX = (placement.x * boxW - btnWpx / 2f).roundToInt().coerceIn(0, maxOffsetX)
                    val offsetY = (placement.y * boxH - btnHpx / 2f).roundToInt().coerceIn(0, maxOffsetY)
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(offsetX, offsetY) }
                            .alpha(hudAlpha)
                    ) {
                        when (id) {
                            TouchControlId.JOYSTICK -> VirtualJoystick(
                                size = btnW,
                                knobSize = (52f * placement.scale).dp,
                                sneakActive = sneakToggled,
                                useDoubleTapSprint = useDoubleTapSprint
                            )
                            TouchControlId.SNK -> ToggleHudPad(
                                label = "SNK",
                                active = sneakToggled,
                                width = btnW,
                                height = btnH,
                                onToggle = {
                                    val next = !sneakToggled
                                    sneakToggled = next
                                    NativeCore.sendKey(GlfwKeys.LEFT_SHIFT, 0, if (next) 1 else 0, 0)
                                }
                            )
                            TouchControlId.DRP -> HoldKeyPad("DRP", GlfwKeys.Q, width = btnW, height = btnH)
                            TouchControlId.OFF -> HoldKeyPad("OFF", GlfwKeys.F, width = btnW, height = btnH)
                            TouchControlId.PICK -> HoldMousePad("PICK", button = 2, width = btnW, height = btnH)
                            TouchControlId.ATK -> HoldMousePad("ATK", button = 0, width = btnW, height = btnH)
                            TouchControlId.USE -> HoldMousePad("USE", button = 1, width = btnW, height = btnH)
                            TouchControlId.INV -> HoldKeyPad("INV", GlfwKeys.E, width = btnW, height = btnH)
                            TouchControlId.JMP -> HoldKeyPad("JMP", GlfwKeys.SPACE, width = btnW, height = btnH)
                        }
                    }
                }
            }
        }

        if (cursorGrabbed && !showLogOverlay && !desktopOrMouse) {
            val surfW = surfaceWidth.coerceAtLeast(320)
            val surfH = surfaceHeight.coerceAtLeast(240)
            var mcScale = 1
            while (surfW / (mcScale + 1) >= 320 && surfH / (mcScale + 1) >= 240) {
                mcScale++
            }
            val hotbarW = maxWidth * (182f * mcScale / surfW.toFloat()).coerceIn(0.22f, 0.56f)
            val hotbarH = (maxHeight * (22f * mcScale / surfH.toFloat()) + 10.dp).coerceAtLeast(44.dp)
            HotbarTapStrip(
                width = hotbarW,
                height = hotbarH,
                onSelectSlot = onSelectHotbarSlot,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }

        if (controllerActive && !cursorGrabbed && !showLogOverlay) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = (controllerCursorX * this.size.width).coerceIn(0f, this.size.width)
                val cy = (controllerCursorY * this.size.height).coerceIn(0f, this.size.height)
                val r = 8.dp.toPx()
                drawCircle(Color(0xAA000000), radius = r + 1.5.dp.toPx(), center = Offset(cx, cy), style = Stroke(3.dp.toPx()))
                drawCircle(Color(0xEEFFFFFF), radius = r, center = Offset(cx, cy), style = Stroke(2.dp.toPx()))
                drawCircle(Color(0xEEFFFFFF), radius = 2.dp.toPx(), center = Offset(cx, cy))
            }
        }

        if (showLogOverlay) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Color(0xAA0D1117))
                    .padding(10.dp)
            ) {
                Text(
                    text = "$instanceName — ARM64 Runtime Output",
                    color = Color(0xFF7EE787),
                    style = MaterialTheme.typography.labelMedium
                )
                LazyColumn(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    items(logs.takeLast(14)) { line ->
                        Text(
                            text = line,
                            color = Color(0xFFE6EDF3),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HudSmallButton(label: String, onClick: () -> Unit) {
    val currentOnClick by rememberUpdatedState(onClick)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0x99262B36))
            .clickable { currentOnClick() }
            .padding(horizontal = 12.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White,
            maxLines = 1
        )
    }
}

@Composable
private fun TapHudPad(
    label: String,
    width: Dp,
    height: Dp,
    onTap: () -> Unit
) {
    val currentOnTap by rememberUpdatedState(onTap)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width = width, height = height)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0x771E242E))
            .pointerInput(label) {
                awaitEachGesture {
                    val d = awaitFirstDown(requireUnconsumed = true)
                    d.consume()
                    val up = waitForUpOrCancellation()
                    if (up != null) currentOnTap()
                }
            }
    ) {
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ToggleHudPad(
    label: String,
    active: Boolean,
    width: Dp,
    height: Dp,
    activeColor: Color = Color(0xCC2563EB),
    onToggle: () -> Unit
) {
    val currentOnToggle by rememberUpdatedState(onToggle)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width = width, height = height)
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) activeColor else Color(0x771E242E))
            .then(
                if (active) Modifier.border(1.5.dp, Color(0xCCFFFFFF), RoundedCornerShape(10.dp))
                else Modifier
            )
            .pointerInput(label) {
                awaitEachGesture {
                    val d = awaitFirstDown(requireUnconsumed = true)
                    d.consume()
                    val up = waitForUpOrCancellation()
                    if (up != null) currentOnToggle()
                }
            }
    ) {
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun VirtualJoystick(
    size: Dp = 138.dp,
    knobSize: Dp = 52.dp,
    sneakActive: Boolean = false,
    useDoubleTapSprint: Boolean = false
) {
    val density = LocalDensity.current
    val maxRadiusPx = with(density) { ((size - knobSize) / 2f).toPx().coerceAtLeast(1f) }
    val joystickScope = rememberCoroutineScope()
    val currentSneak by rememberUpdatedState(sneakActive)
    var knobX by remember { mutableFloatStateOf(0f) }
    var knobY by remember { mutableFloatStateOf(0f) }
    var active by remember { mutableStateOf(false) }
    var sprinting by remember { mutableStateOf(false) }

    val keyState = remember { BooleanArray(5) }

    fun setKey(index: Int, glfwKey: Int, down: Boolean) {
        if (keyState[index] != down) {
            keyState[index] = down
            NativeCore.sendKey(glfwKey, 0, if (down) 1 else 0, 0)
        }
    }

    fun releaseAll() {
        setKey(0, GlfwKeys.W, false)
        setKey(1, GlfwKeys.A, false)
        setKey(2, GlfwKeys.S, false)
        setKey(3, GlfwKeys.D, false)
        setKey(4, GlfwKeys.LEFT_CONTROL, false)
        knobX = 0f
        knobY = 0f
        active = false
        sprinting = false
    }

    LaunchedEffect(sneakActive) {
        if (sneakActive && sprinting) {
            sprinting = false
            setKey(4, GlfwKeys.LEFT_CONTROL, false)
        }
    }

    DisposableEffect(Unit) {
        onDispose { releaseAll() }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(Color(0x551E242E))
            .border(1.5.dp, if (sprinting) Color(0xAA4ADE80) else Color(0x55FFFFFF), CircleShape)
            .pointerInput(maxRadiusPx, useDoubleTapSprint) {
                fun updateFromPos(pos: Offset) {
                    val cx = this.size.width / 2f
                    val cy = this.size.height / 2f
                    val dx = pos.x - cx
                    val dy = pos.y - cy
                    val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
                    if (dist > maxRadiusPx) {
                        val scale = maxRadiusPx / dist
                        knobX = dx * scale
                        knobY = dy * scale
                    } else {
                        knobX = dx
                        knobY = dy
                    }
                    val normDist = (dist / maxRadiusPx).coerceIn(0f, 1f)
                    if (normDist < 0.20f || dist < 1e-3f) {
                        setKey(0, GlfwKeys.W, false)
                        setKey(1, GlfwKeys.A, false)
                        setKey(2, GlfwKeys.S, false)
                        setKey(3, GlfwKeys.D, false)
                        setKey(4, GlfwKeys.LEFT_CONTROL, false)
                        sprinting = false
                    } else {
                        val ux = dx / dist
                        val uy = dy / dist
                        val wantW = uy <= -0.3827f
                        val wantS = uy >= 0.3827f
                        val wantA = ux <= -0.3827f
                        val wantD = ux >= 0.3827f
                        setKey(0, GlfwKeys.W, wantW)
                        setKey(2, GlfwKeys.S, wantS)
                        setKey(1, GlfwKeys.A, wantA)
                        setKey(3, GlfwKeys.D, wantD)

                        val forwardCone = wantW && !wantS && uy <= -0.50f
                        val nextSprint = if (currentSneak || !forwardCone) {
                            false
                        } else if (sprinting) {
                            normDist >= 0.72f
                        } else {
                            normDist >= 0.86f
                        }
                        if (nextSprint != sprinting) {
                            sprinting = nextSprint
                            setKey(4, GlfwKeys.LEFT_CONTROL, nextSprint)
                            if (nextSprint && useDoubleTapSprint && keyState[0]) {
                                joystickScope.launch {
                                    NativeCore.sendKey(GlfwKeys.W, 0, 0, 0)
                                    delay(55L)
                                    if (keyState[0]) {
                                        NativeCore.sendKey(GlfwKeys.W, 0, 1, 0)
                                    }
                                }
                            }
                        }
                    }
                }

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    down.consume()
                    active = true
                    updateFromPos(down.position)
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            change.consume()
                            updateFromPos(change.position)
                        }
                    } finally {
                        releaseAll()
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            val tickOffset = this.size.minDimension * 0.37f
            val dotR = 2.dp.toPx()
            val tickColor = Color(0x55FFFFFF)
            drawCircle(if (sprinting) Color(0xDD4ADE80) else tickColor, dotR, Offset(c.x, c.y - tickOffset))
            drawCircle(tickColor, dotR, Offset(c.x, c.y + tickOffset))
            drawCircle(tickColor, dotR, Offset(c.x - tickOffset, c.y))
            drawCircle(tickColor, dotR, Offset(c.x + tickOffset, c.y))
        }
        Box(
            modifier = Modifier
                .offset { IntOffset(knobX.roundToInt(), knobY.roundToInt()) }
                .size(knobSize)
                .clip(CircleShape)
                .background(
                    when {
                        sprinting -> Color(0xDD34D399)
                        active -> Color(0xCC5B78A4)
                        else -> Color(0xAA3A475C)
                    }
                )
                .border(1.5.dp, if (sprinting) Color(0xEEFFFFFF) else Color(0x88FFFFFF), CircleShape)
        )
    }
}

@Composable
private fun HotbarTapStrip(
    width: Dp,
    height: Dp,
    onSelectSlot: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var activeSlot by remember { mutableIntStateOf(-1) }

    Box(
        modifier = modifier
            .size(width = width, height = height)
            .pointerInput(Unit) {
                fun slotAt(x: Float): Int {
                    val w = size.width.coerceAtLeast(1).toFloat()
                    return ((x / w) * 9f).toInt().coerceIn(0, 8)
                }

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    down.consume()
                    var lastSlot = slotAt(down.position.x)
                    activeSlot = lastSlot
                    onSelectSlot(lastSlot)
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            change.consume()
                            val nextSlot = slotAt(change.position.x)
                            if (nextSlot != lastSlot) {
                                lastSlot = nextSlot
                                activeSlot = nextSlot
                                onSelectSlot(nextSlot)
                            }
                        }
                    } finally {
                        activeSlot = -1
                    }
                }
            }
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            repeat(9) { slot ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(horizontal = 1.dp, vertical = 2.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (activeSlot == slot) Color(0x44FFFFFF) else Color.Transparent)
                )
            }
        }
    }
}

@Composable
private fun HoldKeyPad(
    label: String,
    glfwKey: Int,
    width: Dp = 52.dp,
    height: Dp = 52.dp
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width = width, height = height)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0x771E242E))
            .pointerInput(glfwKey) {
                awaitEachGesture {
                    val d = awaitFirstDown(requireUnconsumed = true)
                    d.consume()
                    NativeCore.sendKey(glfwKey, 0, 1, 0)
                    waitForUpOrCancellation()
                    NativeCore.sendKey(glfwKey, 0, 0, 0)
                }
            }
    ) {
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun HoldMousePad(
    label: String,
    button: Int,
    width: Dp = 68.dp,
    height: Dp = 52.dp
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width = width, height = height)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0x88324158))
            .pointerInput(button) {
                awaitEachGesture {
                    val d = awaitFirstDown(requireUnconsumed = true)
                    d.consume()
                    NativeCore.sendMouseButton(button, 1, 0)
                    waitForUpOrCancellation()
                    NativeCore.sendMouseButton(button, 0, 0)
                }
            }
    ) {
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}
