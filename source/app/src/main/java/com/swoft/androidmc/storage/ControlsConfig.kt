package com.swoft.androidmc.storage

import org.json.JSONObject
import java.io.File

enum class GamepadAction(val key: String, val label: String) {
    NONE("none", "Unbound"),
    JUMP("jump", "Jump / Fly Up"),
    SNEAK("sneak", "Sneak / Dismount"),
    SPRINT("sprint", "Toggle Sprint"),
    ATTACK("attack", "Attack / Mine"),
    USE("use", "Use / Place Block"),
    PICK_BLOCK("pick", "Pick Block"),
    INVENTORY("inventory", "Open Inventory"),
    OFFHAND("offhand", "Swap Offhand"),
    DROP("drop", "Drop Held Item"),
    HOTBAR_PREV("hotbar_prev", "Hotbar Previous"),
    HOTBAR_NEXT("hotbar_next", "Hotbar Next"),
    CAMERA("camera", "Toggle Camera (F5)"),
    CHAT("chat", "Open Chat"),
    DEBUG("debug", "Debug Screen (F3)"),
    SCREENSHOT("screenshot", "Screenshot (F2)"),
    PAUSE("pause", "Pause / Menu (ESC)"),
    PLAYER_LIST("player_list", "Player List (TAB)");

    companion object {
        fun fromKey(key: String?): GamepadAction =
            entries.firstOrNull { it.key == key } ?: NONE
    }
}

enum class GamepadInput(
    val key: String,
    val label: String,
    val group: String,
    val defaultAction: GamepadAction
) {
    A("btn_a", "A / Cross", "Face buttons", GamepadAction.JUMP),
    B("btn_b", "B / Circle", "Face buttons", GamepadAction.SNEAK),
    X("btn_x", "X / Square", "Face buttons", GamepadAction.INVENTORY),
    Y("btn_y", "Y / Triangle", "Face buttons", GamepadAction.INVENTORY),
    LB("btn_l1", "LB / L1", "Bumpers & triggers", GamepadAction.HOTBAR_PREV),
    RB("btn_r1", "RB / R1", "Bumpers & triggers", GamepadAction.HOTBAR_NEXT),
    LT("btn_l2", "LT / L2", "Bumpers & triggers", GamepadAction.USE),
    RT("btn_r2", "RT / R2", "Bumpers & triggers", GamepadAction.ATTACK),
    L3("btn_l3", "L3 (Left Stick Click)", "Sticks & menu", GamepadAction.SPRINT),
    R3("btn_r3", "R3 (Right Stick Click)", "Sticks & menu", GamepadAction.SNEAK),
    START("btn_start", "Menu / Start / Options", "Sticks & menu", GamepadAction.PAUSE),
    SELECT("btn_select", "View / Select / Share", "Sticks & menu", GamepadAction.PLAYER_LIST),
    DPAD_UP("dpad_up", "D-Pad Up", "D-pad", GamepadAction.CAMERA),
    DPAD_DOWN("dpad_down", "D-Pad Down", "D-pad", GamepadAction.DROP),
    DPAD_LEFT("dpad_left", "D-Pad Left", "D-pad", GamepadAction.OFFHAND),
    DPAD_RIGHT("dpad_right", "D-Pad Right", "D-pad", GamepadAction.CHAT)
}

enum class TouchControlId(
    val key: String,
    val shortLabel: String,
    val label: String,
    val defaultX: Float,
    val defaultY: Float,
    val baseW: Float,
    val baseH: Float
) {
    JOYSTICK("joystick", "MOVE", "Move stick", 0.14f, 0.65f, 138f, 138f),
    SNK("snk", "SNK", "Sneak", 0.095f, 0.89f, 66f, 40f),
    DRP("drp", "DRP", "Drop", 0.19f, 0.89f, 66f, 40f),
    OFF("off", "OFF", "Offhand", 0.785f, 0.54f, 68f, 38f),
    PICK("pick", "PICK", "Pick block", 0.895f, 0.54f, 68f, 38f),
    ATK("atk", "ATK", "Attack", 0.785f, 0.71f, 68f, 52f),
    USE("use", "USE", "Use / Place", 0.895f, 0.71f, 68f, 52f),
    INV("inv", "INV", "Inventory", 0.785f, 0.88f, 64f, 48f),
    JMP("jmp", "JMP", "Jump", 0.895f, 0.88f, 74f, 48f)
}

data class TouchControlPlacement(
    val x: Float,
    val y: Float,
    val scale: Float = 1f,
    val visible: Boolean = true
)

data class ControlsConfig(
    val showConsoleTab: Boolean = false,
    val gamepadMap: Map<String, String> = defaultGamepadMap(),
    val touchLayout: Map<String, TouchControlPlacement> = defaultTouchLayout(),
    val customTouchLayout: Boolean = false
) {
    fun actionFor(input: GamepadInput): GamepadAction {
        val raw = gamepadMap[input.key]
        return if (raw != null) GamepadAction.fromKey(raw) else input.defaultAction
    }

    fun placementFor(id: TouchControlId): TouchControlPlacement {
        return touchLayout[id.key] ?: TouchControlPlacement(id.defaultX, id.defaultY, 1f, true)
    }

    companion object {
        fun defaultGamepadMap(): Map<String, String> =
            GamepadInput.entries.associate { it.key to it.defaultAction.key }

        fun defaultTouchLayout(): Map<String, TouchControlPlacement> =
            TouchControlId.entries.associate {
                it.key to TouchControlPlacement(it.defaultX, it.defaultY, 1f, true)
            }
    }
}

object ControlsConfigStore {
    private const val FILE_NAME = "controls_config.json"

    fun load(dataRoot: File): ControlsConfig {
        val file = File(dataRoot, FILE_NAME)
        if (!file.isFile) return ControlsConfig()
        return runCatching {
            val root = JSONObject(file.readText())
            val showConsoleTab = root.optBoolean("showConsoleTab", false)
            val customTouchLayout = root.optBoolean("customTouchLayout", false)

            val gpMap = ControlsConfig.defaultGamepadMap().toMutableMap()
            val gpObj = root.optJSONObject("gamepadMap")
            if (gpObj != null) {
                for (input in GamepadInput.entries) {
                    if (gpObj.has(input.key)) {
                        gpMap[input.key] = GamepadAction.fromKey(gpObj.optString(input.key)).key
                    }
                }
            }

            val touchMap = ControlsConfig.defaultTouchLayout().toMutableMap()
            val touchObj = root.optJSONObject("touchLayout")
            if (touchObj != null) {
                for (id in TouchControlId.entries) {
                    val o = touchObj.optJSONObject(id.key) ?: continue
                    touchMap[id.key] = TouchControlPlacement(
                        x = o.optDouble("x", id.defaultX.toDouble()).toFloat().coerceIn(0.05f, 0.95f),
                        y = o.optDouble("y", id.defaultY.toDouble()).toFloat().coerceIn(0.08f, 0.94f),
                        scale = o.optDouble("scale", 1.0).toFloat().coerceIn(0.65f, 1.6f),
                        visible = o.optBoolean("visible", true)
                    )
                }
            }

            ControlsConfig(
                showConsoleTab = showConsoleTab,
                gamepadMap = gpMap,
                touchLayout = touchMap,
                customTouchLayout = customTouchLayout
            )
        }.getOrDefault(ControlsConfig())
    }

    fun save(dataRoot: File, config: ControlsConfig): Boolean {
        return runCatching {
            if (!dataRoot.exists()) dataRoot.mkdirs()
            val root = JSONObject()
            root.put("showConsoleTab", config.showConsoleTab)
            root.put("customTouchLayout", config.customTouchLayout)

            val gpObj = JSONObject()
            for (input in GamepadInput.entries) {
                gpObj.put(input.key, config.actionFor(input).key)
            }
            root.put("gamepadMap", gpObj)

            val touchObj = JSONObject()
            for (id in TouchControlId.entries) {
                val p = config.placementFor(id)
                val o = JSONObject()
                o.put("x", p.x.coerceIn(0.05f, 0.95f).toDouble())
                o.put("y", p.y.coerceIn(0.08f, 0.94f).toDouble())
                o.put("scale", p.scale.coerceIn(0.65f, 1.6f).toDouble())
                o.put("visible", p.visible)
                touchObj.put(id.key, o)
            }
            root.put("touchLayout", touchObj)

            val target = File(dataRoot, FILE_NAME)
            val tmp = File(dataRoot, "$FILE_NAME.${System.nanoTime()}.tmp")
            try {
                tmp.writeText(root.toString())
                if (target.exists() && !tmp.renameTo(target)) {
                    target.delete()
                    if (!tmp.renameTo(target)) {
                        target.writeText(root.toString())
                    }
                } else if (!target.exists() && !tmp.renameTo(target)) {
                    target.writeText(root.toString())
                }
            } finally {
                if (tmp.exists()) tmp.delete()
            }
            true
        }.getOrDefault(false)
    }
}
