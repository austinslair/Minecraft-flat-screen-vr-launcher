package dev.voxyquest.bridge

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.DataOutputStream
import java.io.File
import org.lwjgl.glfw.CallbackBridge
import pojlib.util.Logger
import pojlib.input.EfficientAndroidLWJGLKeycode
import pojlib.input.LwjglGlfwKeycode

/** Physical keyboard and mouse input is delivered to the focused game surface. */
class MinecraftFlatActivity : MinecraftGameActivity() {
    private var grabbing = false
    private var enteredWorld = false
    private var vrButton: android.widget.Button? = null
    private var shortcutTouch = false

    override fun enableVrShortcut() {
        if (isFinishing || isDestroyed || vrButton != null) return
        val density = resources.displayMetrics.density
        val button = android.widget.Button(this).apply {
            text = "VR On"
            isAllCaps = false
            isFocusable = false
            visibility = View.GONE
            setTextColor(0xffffeaca.toInt())
            setBackgroundColor(0xf0143836.toInt())
            setOnClickListener {
                if (!pojlib.util.VLoader.requestVr()) {
                    android.widget.Toast.makeText(context, "VR switching is unavailable here. Try the title screen.", android.widget.Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                text = "Starting VR…"
                isEnabled = false
                postDelayed({
                    if (!switchingToVr && !isDestroyed) {
                        pojlib.util.VLoader.cancelRequest()
                        isEnabled = true
                        text = "VR On"
                    }
                }, 5000)
            }
        }
        val layout = android.widget.FrameLayout.LayoutParams(
            (146 * density).toInt(), (52 * density).toInt(),
            android.view.Gravity.TOP or android.view.Gravity.END)
        layout.topMargin = (12 * density).toInt()
        layout.marginEnd = layout.topMargin
        vrButton = button
        addContentView(button, layout)
    }

    override fun onVrHandoff() {
        inputHandler.removeCallbacks(controllerTick)
        inputHandler.removeCallbacks(controllerAxisWrite)
        controllerAxisWriteScheduled = false
        vrButton?.visibility = View.GONE
        if (gameView.hasPointerCapture()) gameView.releasePointerCapture()
        releaseInputs()
        controllerButtons = 0
        controllerId = -1
        controllerAxes.fill(0f)
        writeController()
    }

    private fun shortcutEvent(event: MotionEvent): Boolean {
        val button = vrButton ?: return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            shortcutTouch = false
            if (!button.isShown) return false
            val position = IntArray(2)
            button.getLocationOnScreen(position)
            shortcutTouch = event.rawX >= position[0] && event.rawX < position[0] + button.width &&
                event.rawY >= position[1] && event.rawY < position[1] + button.height
        }
        if (!shortcutTouch) return false
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL)
            shortcutTouch = false
        super.dispatchTouchEvent(event)
        return true
    }
    private val keys = mutableSetOf<Int>()
    private var buttons = 0
    private val virtualKeys = mutableSetOf<Int>()
    private var reportedKeyboard = false
    private var reportedMouse = false
    private var reportedController = false
    private var virtualButtons = 0
    private val inputHandler = Handler(Looper.getMainLooper())
    private val controllerTick = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed && !switchingToVr) {
                if (controllerId >= 0 && InputDevice.getDevice(controllerId) == null) {
                    controllerId = -1
                    controllerAxes.fill(0f)
                    controllerButtons = 0
                    updateControllerControls()
                    writeController()
                }
                if (controllerId < 0) {
                    controllerId = InputDevice.getDeviceIds().firstOrNull { id ->
                        val sources = InputDevice.getDevice(id)?.sources ?: 0
                        sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
                            sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK
                    } ?: -1
                    if (controllerId >= 0) {
                        Logger.getInstance().appendToLog("VoxyQuest launch: controller connected (id $controllerId)")
                        writeController()
                    }
                }
                if (hasWindowFocus() && controllerId >= 0 &&
                    (kotlin.math.abs(controllerAxes[2]) > 0.16f || kotlin.math.abs(controllerAxes[3]) > 0.16f)) {
                    CallbackBridge.sendCursorPos(CallbackBridge.mouseX + controllerAxes[2] * 11f,
                        CallbackBridge.mouseY + controllerAxes[3] * 11f)
                }
                // The connected controller needs quick cursor updates; scanning
                // Android's device list at 60 Hz while none is present does not.
                inputHandler.postDelayed(this, if (controllerId >= 0) 16L else 250L)
            }
        }
    }
    private var controllerId = -1
    private var controllerButtons = 0
    private val controllerAxes = FloatArray(6)
    private var controllerAxisWriteScheduled = false
    private val controllerAxisWrite = Runnable {
        controllerAxisWriteScheduled = false
        writeController()
    }
    private val controllerFile: File by lazy { File(filesDir, "flat-gamepad.bin") }
    private val controllerTempFile: File by lazy { File(filesDir, "flat-gamepad.tmp") }
    private val gameView: View get() = gameSurface
    private val grabListener = pojlib.input.GrabListener { active ->
        runOnUiThread {
            if (switchingToVr) return@runOnUiThread
            grabbing = active
            if (active) enteredWorld = true
            vrButton?.visibility = if (enteredWorld && !active) View.VISIBLE else View.GONE
            syncPointerCapture()
        }
    }

    private fun syncPointerCapture() {
        if (grabbing && hasWindowFocus() && !switchingToVr) gameView.requestPointerCapture()
        else if (gameView.hasPointerCapture()) gameView.releasePointerCapture()
    }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        if (isFinishing) return
        gameView.isFocusableInTouchMode = true
        gameView.requestFocus()
        gameView.setOnKeyListener { _, _, event -> handleHardwareKey(event) }
        gameView.setOnGenericMotionListener { _, event -> handleHardwareMotion(event) }
        controllerId = InputDevice.getDeviceIds().firstOrNull { id ->
            val sources = InputDevice.getDevice(id)?.sources ?: 0
            sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
                sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK
        } ?: -1
        Logger.getInstance().appendToLog("VoxyQuest launch: flatscreen input ready; controller id $controllerId")
        writeController()
        inputHandler.post(controllerTick)
        gameView.setOnCapturedPointerListener { _, event ->
            reportMouse(event)
            if (event.actionMasked == MotionEvent.ACTION_MOVE) {
                var dx = event.getAxisValue(MotionEvent.AXIS_RELATIVE_X)
                var dy = event.getAxisValue(MotionEvent.AXIS_RELATIVE_Y)
                // Some Android mouse drivers put captured deltas in x/y instead.
                if (dx == 0f && dy == 0f) { dx = event.x; dy = event.y }
                CallbackBridge.sendCursorPos(CallbackBridge.mouseX + dx, CallbackBridge.mouseY + dy)
            }
            handleMouse(event)
            true
        }
        CallbackBridge.addGrabListener(grabListener)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) {
            releaseInputs()
            controllerButtons = 0
            controllerAxes.fill(0f)
            writeController()
        }
        else if (!isFinishing && !switchingToVr) {
            gameView.requestFocus()
            syncPointerCapture()
            updateControllerControls()
        }
    }

    private fun releaseInputs() {
        keys.forEach { CallbackBridge.sendKeyPress(it, 0, false) }
        keys.clear()
        virtualKeys.forEach { CallbackBridge.sendKeyPress(it, 0, false) }
        virtualKeys.clear()
        for (button in 0..4) CallbackBridge.sendMouseButton(button, false)
        buttons = 0
        virtualButtons = 0
        CallbackBridge.holdingAlt = false
        CallbackBridge.holdingCtrl = false
        CallbackBridge.holdingShift = false
    }

    override fun onDestroy() {
        inputHandler.removeCallbacks(controllerTick)
        inputHandler.removeCallbacks(controllerAxisWrite)
        controllerAxisWriteScheduled = false
        CallbackBridge.removeGrabListener(grabListener)
        releaseInputs()
        controllerId = -1
        writeController()
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        return handleHardwareKey(event) || super.dispatchKeyEvent(event)
    }

    private fun handleHardwareKey(event: KeyEvent): Boolean {
        if (isControllerEvent(event.device, event.source)) {
            if (!reportedController) {
                Log.i("VoxyQuestInput", "Controller key received from ${event.device?.name ?: "unknown"}")
                Logger.getInstance().appendToLog("VoxyQuest launch: Android controller buttons received")
                reportedController = true
            }
            val button = when (event.keyCode) {
                KeyEvent.KEYCODE_BUTTON_A -> 0; KeyEvent.KEYCODE_BUTTON_B -> 1
                KeyEvent.KEYCODE_BUTTON_X -> 2; KeyEvent.KEYCODE_BUTTON_Y -> 3
                KeyEvent.KEYCODE_BUTTON_L1 -> 4; KeyEvent.KEYCODE_BUTTON_R1 -> 5
                KeyEvent.KEYCODE_BUTTON_SELECT -> 6; KeyEvent.KEYCODE_BUTTON_START -> 7
                KeyEvent.KEYCODE_BUTTON_THUMBL -> 8; KeyEvent.KEYCODE_BUTTON_THUMBR -> 9
                KeyEvent.KEYCODE_DPAD_UP -> 11; KeyEvent.KEYCODE_DPAD_RIGHT -> 12
                KeyEvent.KEYCODE_DPAD_DOWN -> 13; KeyEvent.KEYCODE_DPAD_LEFT -> 14
                else -> -1
            }
            if (button >= 0 && (event.action == KeyEvent.ACTION_DOWN || event.action == KeyEvent.ACTION_UP)) {
                controllerId = event.deviceId
                controllerButtons = if (event.action == KeyEvent.ACTION_DOWN)
                    controllerButtons or (1 shl button) else controllerButtons and (1 shl button).inv()
                writeController()
                updateControllerControls()
                return true
            }
            return false
        }
        val index = EfficientAndroidLWJGLKeycode.getIndexByKey(event.keyCode)
        if (index < 0 || event.keyCode == KeyEvent.KEYCODE_UNKNOWN) return false
        if (event.action != KeyEvent.ACTION_DOWN && event.action != KeyEvent.ACTION_UP) return false
        if (!reportedKeyboard) {
            Log.i("VoxyQuestInput", "Keyboard key received from ${event.device?.name ?: "unknown"}")
            reportedKeyboard = true
        }
        val key = EfficientAndroidLWJGLKeycode.getValueByIndex(index).toInt()
        if (event.action == KeyEvent.ACTION_DOWN) keys.add(key) else keys.remove(key)
        if (event.action == KeyEvent.ACTION_DOWN || key !in virtualKeys)
            EfficientAndroidLWJGLKeycode.execKey(event, index)
        return true
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        return handleHardwareMotion(event) || super.dispatchGenericMotionEvent(event)
    }

    private fun handleHardwareMotion(event: MotionEvent): Boolean {
        if (!event.isFromSource(InputDevice.SOURCE_MOUSE) &&
            !event.isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE) &&
            isControllerEvent(event.device, event.source) && event.actionMasked == MotionEvent.ACTION_MOVE) {
            if (!reportedController) {
                Log.i("VoxyQuestInput", "Controller axes received from ${event.device?.name ?: "unknown"}")
                Logger.getInstance().appendToLog("VoxyQuest launch: Android controller axes received")
                reportedController = true
            }
            controllerId = event.deviceId
            val device = event.device
            val axisIds = intArrayOf(MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_Z,
                MotionEvent.AXIS_RZ, MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_RTRIGGER)
            axisIds.forEachIndexed { i, axis ->
                controllerAxes[i] = if (device?.getMotionRange(axis, InputDevice.SOURCE_JOYSTICK) != null)
                    event.getAxisValue(axis).coerceIn(-1f, 1f) else 0f
            }
            if (device?.getMotionRange(MotionEvent.AXIS_Z, InputDevice.SOURCE_JOYSTICK) == null) {
                controllerAxes[2] = event.getAxisValue(MotionEvent.AXIS_RX).coerceIn(-1f, 1f)
                controllerAxes[3] = event.getAxisValue(MotionEvent.AXIS_RY).coerceIn(-1f, 1f)
            }
            if (device?.getMotionRange(MotionEvent.AXIS_LTRIGGER, InputDevice.SOURCE_JOYSTICK) == null)
                controllerAxes[4] = event.getAxisValue(MotionEvent.AXIS_BRAKE).coerceIn(0f, 1f)
            if (device?.getMotionRange(MotionEvent.AXIS_RTRIGGER, InputDevice.SOURCE_JOYSTICK) == null)
                controllerAxes[5] = event.getAxisValue(MotionEvent.AXIS_GAS).coerceIn(0f, 1f)
            val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
            val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
            val previousButtons = controllerButtons
            if (device?.getMotionRange(MotionEvent.AXIS_HAT_X, InputDevice.SOURCE_JOYSTICK) != null) {
                controllerButtons = controllerButtons and (0x7800).inv()
                if (hatY < -0.5f) controllerButtons = controllerButtons or (1 shl 11)
                if (hatX > 0.5f) controllerButtons = controllerButtons or (1 shl 12)
                if (hatY > 0.5f) controllerButtons = controllerButtons or (1 shl 13)
                if (hatX < -0.5f) controllerButtons = controllerButtons or (1 shl 14)
            }
            for (i in 4..5) controllerAxes[i] = controllerAxes[i] * 2f - 1f
            // D-pad presses are discrete buttons and must not wait for axis coalescing.
            if (controllerButtons != previousButtons) writeController() else scheduleControllerAxisWrite()
            updateControllerControls()
            return true
        }
        if (!event.isFromSource(InputDevice.SOURCE_MOUSE) && !event.isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE))
            return false
        reportMouse(event)
        if (!grabbing) moveAbsolute(event) else if (!gameView.hasPointerCapture()) moveUncaptured(event)
        handleMouse(event)
        return true
    }

    private var lastPointerX = Float.NaN
    private var lastPointerY = Float.NaN

    /**
     * Mouse look while the system has not granted pointer capture (it can refuse, for example
     * right after a focus change): use the event's relative motion, or the change in the
     * pointer position, and ask for capture again.
     */
    private fun moveUncaptured(event: MotionEvent) {
        var dx = event.getAxisValue(MotionEvent.AXIS_RELATIVE_X)
        var dy = event.getAxisValue(MotionEvent.AXIS_RELATIVE_Y)
        if (dx == 0f && dy == 0f && !lastPointerX.isNaN()) {
            dx = event.x - lastPointerX
            dy = event.y - lastPointerY
        }
        lastPointerX = event.x
        lastPointerY = event.y
        if (dx != 0f || dy != 0f) CallbackBridge.sendCursorPos(CallbackBridge.mouseX + dx, CallbackBridge.mouseY + dy)
        if (hasWindowFocus()) gameView.requestPointerCapture()
    }

    /** Controller controls remain usable in vanilla flatscreen even without a controller mod. */
    private fun updateControllerControls() {
        if (!hasWindowFocus()) return
        val mappings = intArrayOf(LwjglGlfwKeycode.GLFW_KEY_W.toInt(), LwjglGlfwKeycode.GLFW_KEY_S.toInt(),
            LwjglGlfwKeycode.GLFW_KEY_A.toInt(), LwjglGlfwKeycode.GLFW_KEY_D.toInt(),
            LwjglGlfwKeycode.GLFW_KEY_SPACE.toInt(), LwjglGlfwKeycode.GLFW_KEY_ESCAPE.toInt(),
            LwjglGlfwKeycode.GLFW_KEY_E.toInt(), LwjglGlfwKeycode.GLFW_KEY_Q.toInt(),
            LwjglGlfwKeycode.GLFW_KEY_LEFT_SHIFT.toInt(), LwjglGlfwKeycode.GLFW_KEY_LEFT_CONTROL.toInt())
        val down = booleanArrayOf(controllerAxes[1] < -0.3f, controllerAxes[1] > 0.3f,
            controllerAxes[0] < -0.3f, controllerAxes[0] > 0.3f,
            controllerButtons and 1 != 0, controllerButtons and (1 shl 1) != 0,
            controllerButtons and (1 shl 2) != 0, controllerButtons and (1 shl 3) != 0,
            controllerButtons and (1 shl 4) != 0, controllerButtons and (1 shl 8) != 0)
        mappings.forEachIndexed { index, key ->
            if (down[index] && virtualKeys.add(key) && key !in keys) CallbackBridge.sendKeyPress(key, 0, true)
            if (!down[index] && virtualKeys.remove(key) && key !in keys) CallbackBridge.sendKeyPress(key, 0, false)
        }
        val next = (if (controllerAxes[5] > 0.25f || controllerButtons and (1 shl 5) != 0) 1 else 0) or
            (if (controllerAxes[4] > 0.25f) 2 else 0)
        for (index in 0..1) {
            val mask = 1 shl index
            if ((virtualButtons xor next) and mask != 0 && (buttons and mask) == 0)
                CallbackBridge.sendMouseButton(index, next and mask != 0)
        }
        virtualButtons = next
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (shortcutEvent(event)) return true
        if (event.isFromSource(InputDevice.SOURCE_MOUSE)) {
            reportMouse(event)
            if (!grabbing) moveAbsolute(event) else if (!gameView.hasPointerCapture()) moveUncaptured(event)
            handleMouse(event)
            return true
        }
        moveAbsolute(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { gameView.requestFocus(); CallbackBridge.sendMouseButton(0, true) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> CallbackBridge.sendMouseButton(0, false)
        }
        return true
    }

    private fun moveAbsolute(event: MotionEvent) {
        val offset = IntArray(2)
        gameView.getLocationInWindow(offset)
        CallbackBridge.sendCursorPos(event.x - offset[0], event.y - offset[1])
    }

    private fun reportMouse(event: MotionEvent) {
        if (!reportedMouse) {
            Log.i("VoxyQuestInput", "Mouse event received from ${event.device?.name ?: "unknown"}")
            Logger.getInstance().appendToLog("VoxyQuest launch: Android mouse received")
            reportedMouse = true
        }
    }

    private fun isControllerEvent(device: InputDevice?, source: Int): Boolean {
        if (device?.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC) return false
        val sources = source or (device?.sources ?: 0)
        return sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
            sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK ||
            sources and InputDevice.SOURCE_DPAD == InputDevice.SOURCE_DPAD
    }

    private var lastConnected: Boolean? = null
    private var lastButtons = 0
    private val lastAxes = FloatArray(6)

    private fun writeController() {
        // A complete snapshot is written to a temporary file, then renamed for the JVM reader.
        if (controllerAxisWriteScheduled) {
            inputHandler.removeCallbacks(controllerAxisWrite)
            controllerAxisWriteScheduled = false
        }
        val connected = controllerId >= 0 && InputDevice.getDevice(controllerId) != null
        if (lastConnected == connected && lastButtons == controllerButtons && lastAxes.contentEquals(controllerAxes)) return
        val temp = controllerTempFile
        runCatching {
            DataOutputStream(temp.outputStream().buffered()).use { stream ->
                stream.writeInt(0x56475143)
                stream.writeBoolean(connected)
                stream.writeInt(controllerButtons)
                controllerAxes.forEach(stream::writeFloat)
            }
            if (!temp.renameTo(controllerFile)) {
                controllerFile.delete()
                check(temp.renameTo(controllerFile))
            }
            lastConnected = connected
            lastButtons = controllerButtons
            controllerAxes.copyInto(lastAxes)
        }
    }

    /** Coalesce high-frequency stick events to one snapshot per display frame. */
    private fun scheduleControllerAxisWrite() {
        if (controllerAxisWriteScheduled) return
        controllerAxisWriteScheduled = true
        inputHandler.postDelayed(controllerAxisWrite, 16)
    }

    private fun handleMouse(event: MotionEvent) {
        if (event.actionMasked == MotionEvent.ACTION_SCROLL) {
            CallbackBridge.sendScroll(event.getAxisValue(MotionEvent.AXIS_HSCROLL).toDouble(),
                event.getAxisValue(MotionEvent.AXIS_VSCROLL).toDouble())
        }
        val next = if (event.actionMasked == MotionEvent.ACTION_CANCEL) 0 else event.buttonState
        val masks = intArrayOf(MotionEvent.BUTTON_PRIMARY, MotionEvent.BUTTON_SECONDARY,
            MotionEvent.BUTTON_TERTIARY, MotionEvent.BUTTON_BACK, MotionEvent.BUTTON_FORWARD)
        masks.forEachIndexed { button, mask ->
            if ((buttons xor next) and mask != 0 && (virtualButtons and (1 shl button)) == 0)
                CallbackBridge.sendMouseButton(button, next and mask != 0)
        }
        buttons = next
    }
}
