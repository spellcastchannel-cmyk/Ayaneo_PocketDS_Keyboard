package com.vibecoded.bottomkeyboard

import android.content.Context
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.util.Log
import android.view.Display
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.FrameLayout

/**
 * The keyboard. How it works:
 *
 *  - The system keeps showing this IME's own window on whichever screen the focused app is on,
 *    but we make that window a 1px placeholder so the app never resizes or shifts.
 *  - The real keyboard lives in a separate window (Presentation) on the bottom screen.
 *  - Keys are sent to the focused app through the normal InputConnection, so the bottom
 *    screen being a different display doesn't matter to the app.
 *
 * If there is no second screen (or the app you're typing in is already on the keyboard's
 * screen), it falls back to an ordinary keyboard along the bottom of the current screen.
 */
class BottomKeyboardService : InputMethodService(), KeyboardView.Listener {

    private lateinit var prefs: Prefs

    private var rootView: FrameLayout? = null
    private var inlineKeyboard: KeyboardView? = null
    private var host: KeyboardHost? = null

    private var layer = Layer.LETTERS
    private var shift = ModState.OFF
    private var ctrl = ModState.OFF
    private var alt = ModState.OFF

    /** True while the current shift state was set by auto-capitalisation rather than by a tap. */
    private var shiftAuto = false

    /**
     * Set before the IME window is attached (so we can't yet ask which screen the app is on):
     * start with the placeholder instead of flashing an inline keyboard on the top screen.
     */
    private var expectSecondary = false

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
    }

    override fun onDestroy() {
        closeHost()
        super.onDestroy()
    }

    // ------------------------------------------------------------ IME lifecycle

    /** No full-screen "extract" editor in landscape; the keyboard isn't on this screen anyway. */
    override fun onEvaluateFullscreenMode(): Boolean = false

    /** Keep the soft keyboard available even if the handheld reports a hardware keyboard / gamepad. */
    override fun onEvaluateInputViewShown(): Boolean = true

    override fun onCreateInputView(): View {
        val frame = FrameLayout(this)
        rootView = frame
        if (host == null) expectSecondary = guessSecondary()
        populateRoot()
        return frame
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (!restarting) {
            layer = layerFor(info)
            ctrl = ModState.OFF
            alt = ModState.OFF
        }
        updateAutoCaps()
        // Before the window is attached we can't tell which screen the app is on; onWindowShown handles that.
        if (windowIsAttached()) {
            refreshPlacement()
        } else {
            expectSecondary = guessSecondary()
            populateRoot()
            pushConfig()
            pushState()
        }
    }

    override fun onWindowShown() {
        super.onWindowShown()
        refreshPlacement()
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        closeHost()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        pushConfig()
    }

    // ------------------------------------------------------------ placement

    private fun windowIsAttached(): Boolean =
        try {
            window?.window?.decorView?.isAttachedToWindow == true
        } catch (_: Exception) {
            false
        }

    /** The display the IME window (and therefore the focused app) is on. */
    private fun hostDisplayId(): Int =
        try {
            window?.window?.decorView?.display?.displayId ?: Display.DEFAULT_DISPLAY
        } catch (_: Exception) {
            Display.DEFAULT_DISPLAY
        }

    /** Best guess before the window exists: assume the app is on the default display. */
    private fun guessSecondary(): Boolean {
        val target = resolveTargetDisplay()
        return target != null && target.displayId != Display.DEFAULT_DISPLAY
    }

    private fun resolveTargetDisplay(): Display? {
        val dm = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        return when (val choice = prefs.targetDisplay) {
            Prefs.TARGET_INLINE -> null
            Prefs.TARGET_AUTO -> autoDisplay(dm)
            else -> choice.toIntOrNull()
                ?.let { dm.getDisplay(it) }
                ?.takeIf { it.state != Display.STATE_OFF }
        }
    }

    /** First built-in-looking secondary display that is switched on. */
    private fun autoDisplay(dm: DisplayManager): Display? {
        val presentationIds = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
            .map { it.displayId }
            .toSet()
        val skipNames = Regex("hdmi|cast|virtual|wfd|miracast", RegexOption.IGNORE_CASE)
        val candidates = dm.displays.filter {
            it.displayId != Display.DEFAULT_DISPLAY &&
                (it.flags and Display.FLAG_PRIVATE) == 0 &&
                it.state != Display.STATE_OFF &&
                !skipNames.containsMatchIn(it.name ?: "")
        }
        return candidates.firstOrNull { it.displayId in presentationIds } ?: candidates.firstOrNull()
    }

    /** Decide where the keyboard goes (bottom screen window vs. inline) and bring everything in line. */
    private fun refreshPlacement() {
        val hostId = hostDisplayId()
        val target = resolveTargetDisplay()

        if (target == null || target.displayId == hostId) {
            // No second screen, or the app is already on the keyboard's screen: plain inline keyboard.
            closeHost()
            prefs.status = if (target == null) {
                "Inline keyboard: no second screen selected or available (app is on display $hostId)."
            } else {
                "Inline keyboard: the app is on display $hostId, the same screen as the keyboard target."
            }
        } else {
            val current = host
            if (current == null || !current.isActive || current.displayId != target.displayId) {
                closeHost()
                host = openHost(target)
            }
        }
        expectSecondary = false // from here on, `host` is the source of truth
        populateRoot()
        pushConfig()
        pushState()
    }

    private fun openHost(display: Display): KeyboardHost? {
        val problems = StringBuilder()

        var presentation: KeyboardPresentation? = null
        try {
            val p = KeyboardPresentation(this, display)
            presentation = p
            p.show()
            p.keyboard.listener = this
            prefs.status = "Keyboard on display ${display.displayId} (${display.name}) via Presentation."
            return p
        } catch (e: Exception) {
            presentation?.close()
            problems.append("Presentation failed: ${e.javaClass.simpleName}: ${e.message}")
            Log.w(TAG, "Presentation failed", e)
        }

        if (Settings.canDrawOverlays(this)) {
            try {
                val o = OverlayHost(this, display)
                o.show()
                o.keyboard.listener = this
                prefs.status = "Keyboard on display ${display.displayId} (${display.name}) via overlay window. " +
                    "(Presentation failed: ${problems})"
                return o
            } catch (e: Exception) {
                problems.append(" | Overlay failed: ${e.javaClass.simpleName}: ${e.message}")
                Log.w(TAG, "Overlay failed", e)
            }
        } else {
            problems.append(" | 'Display over other apps' permission not granted, so no overlay fallback.")
        }

        prefs.status = "Falling back to inline keyboard. $problems"
        return null
    }

    private fun closeHost() {
        host?.close()
        host = null
    }

    private fun inlineKeyboardView(): KeyboardView {
        inlineKeyboard?.let { return it }
        val kv = KeyboardView(this)
        kv.listener = this
        inlineKeyboard = kv
        return kv
    }

    /** The IME window's own content: a 1px placeholder when the real keyboard is elsewhere. */
    private fun populateRoot() {
        val frame = rootView ?: return
        frame.removeAllViews()
        if (host?.isActive == true || expectSecondary) {
            frame.addView(View(this), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
        } else {
            val kv = inlineKeyboardView()
            (kv.parent as? ViewGroup)?.removeView(kv)
            val height = (resources.displayMetrics.heightPixels * prefs.inlineHeightPercent / 100f).toInt()
            frame.addView(kv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height))
        }
    }

    private fun keyboards(): List<KeyboardView> = listOfNotNull(inlineKeyboard, host?.keyboard)

    private fun isDark(): Boolean = when (prefs.theme) {
        Prefs.THEME_DARK -> true
        Prefs.THEME_LIGHT -> false
        else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    }

    private fun pushConfig() {
        val dark = isDark()
        for (kv in keyboards()) {
            kv.dark = dark
            kv.hapticsEnabled = prefs.haptics
            kv.previewEnabled = prefs.keyPreview
        }
    }

    private fun pushState() {
        for (kv in keyboards()) kv.setState(layer, shift, ctrl, alt)
    }

    // ------------------------------------------------------------ key handling

    override fun onKeyTapped(key: Key) {
        when (key.kind) {
            KeyKind.SHIFT -> {
                // Tapping shift while auto-capitalisation has it on cancels it, like most keyboards.
                shift = if (shiftAuto && shift == ModState.ONCE) ModState.OFF else shift.next()
                shiftAuto = false
                pushState()
                return
            }
            KeyKind.CTRL -> {
                ctrl = ctrl.next()
                pushState()
                return
            }
            KeyKind.ALT -> {
                alt = alt.next()
                pushState()
                return
            }
            KeyKind.LAYER -> {
                layer = key.target ?: layer
                pushState()
                return
            }
            KeyKind.HIDE -> {
                requestHideSelf(0)
                return
            }
            KeyKind.SPACER -> return
            else -> Unit
        }

        val ic = currentInputConnection ?: return
        val ctrlOn = ctrl != ModState.OFF
        val altOn = alt != ModState.OFF
        val shiftOn = shift != ModState.OFF
        val anyChordMod = ctrlOn || altOn

        when (key.kind) {
            KeyKind.CHAR -> {
                val isLetter = key.label.length == 1 && key.label[0].isLetter()
                val text = if (shiftOn && isLetter) key.label.uppercase() else key.label
                val keyCode = if (anyChordMod && text.length == 1) keyCodeFor(text[0]) else null
                if (keyCode != null) {
                    sendChord(ic, keyCode, ctrlOn, altOn, shiftOn && isLetter)
                } else {
                    ic.commitText(text, 1)
                }
            }

            KeyKind.SPACE -> {
                if (anyChordMod) sendChord(ic, KeyEvent.KEYCODE_SPACE, ctrlOn, altOn, false)
                else ic.commitText(" ", 1)
            }

            KeyKind.ENTER -> {
                if (anyChordMod) sendChord(ic, KeyEvent.KEYCODE_ENTER, ctrlOn, altOn, false)
                else performEnter(ic)
            }

            KeyKind.CODE -> {
                // Shift only means "select" for navigation keys, and not when it came from auto-caps.
                val useShift = shiftOn && !shiftAuto && isNavigationKey(key.code)
                if (anyChordMod || useShift) sendChord(ic, key.code, ctrlOn, altOn, useShift)
                else sendDownUpKeyEvents(key.code)
            }

            else -> Unit
        }

        // One-shot modifiers are used up by the key that was just typed.
        if (ctrl == ModState.ONCE) ctrl = ModState.OFF
        if (alt == ModState.ONCE) alt = ModState.OFF
        if (shift == ModState.ONCE) shift = ModState.OFF
        updateAutoCaps()
        pushState()
    }

    private fun performEnter(ic: InputConnection) {
        val info = currentInputEditorInfo
        val action = info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        val noEnterAction = info != null && (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        if (info != null && !noEnterAction &&
            action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED
        ) {
            ic.performEditorAction(action)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
    }

    /** Sends modifier-down, key down/up, modifier-up, so shortcuts like Ctrl+C / Ctrl+V / Ctrl+A work. */
    private fun sendChord(ic: InputConnection, keyCode: Int, ctrlOn: Boolean, altOn: Boolean, shiftOn: Boolean) {
        val now = SystemClock.uptimeMillis()
        var meta = 0

        fun send(action: Int, code: Int, metaState: Int) {
            ic.sendKeyEvent(
                KeyEvent(
                    now, now, action, code, 0, metaState,
                    KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                    KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
                )
            )
        }

        val ctrlMeta = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        val altMeta = KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON
        val shiftMeta = KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON

        if (ctrlOn) {
            meta = meta or ctrlMeta
            send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CTRL_LEFT, meta)
        }
        if (altOn) {
            meta = meta or altMeta
            send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ALT_LEFT, meta)
        }
        if (shiftOn) {
            meta = meta or shiftMeta
            send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT, meta)
        }

        send(KeyEvent.ACTION_DOWN, keyCode, meta)
        send(KeyEvent.ACTION_UP, keyCode, meta)

        if (shiftOn) {
            meta = meta and shiftMeta.inv()
            send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT, meta)
        }
        if (altOn) {
            meta = meta and altMeta.inv()
            send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ALT_LEFT, meta)
        }
        if (ctrlOn) {
            meta = meta and ctrlMeta.inv()
            send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_CTRL_LEFT, meta)
        }
    }

    private fun keyCodeFor(ch: Char): Int? {
        val c = ch.lowercaseChar()
        return when {
            c in 'a'..'z' -> KeyEvent.KEYCODE_A + (c - 'a')
            c in '0'..'9' -> KeyEvent.KEYCODE_0 + (c - '0')
            else -> when (c) {
                '-' -> KeyEvent.KEYCODE_MINUS
                '=' -> KeyEvent.KEYCODE_EQUALS
                '[' -> KeyEvent.KEYCODE_LEFT_BRACKET
                ']' -> KeyEvent.KEYCODE_RIGHT_BRACKET
                '\\' -> KeyEvent.KEYCODE_BACKSLASH
                ';' -> KeyEvent.KEYCODE_SEMICOLON
                '\'' -> KeyEvent.KEYCODE_APOSTROPHE
                ',' -> KeyEvent.KEYCODE_COMMA
                '.' -> KeyEvent.KEYCODE_PERIOD
                '/' -> KeyEvent.KEYCODE_SLASH
                '`' -> KeyEvent.KEYCODE_GRAVE
                '@' -> KeyEvent.KEYCODE_AT
                '+' -> KeyEvent.KEYCODE_PLUS
                '*' -> KeyEvent.KEYCODE_STAR
                '#' -> KeyEvent.KEYCODE_POUND
                else -> null
            }
        }
    }

    private fun isNavigationKey(code: Int): Boolean = when (code) {
        KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_UP,
        KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_MOVE_HOME,
        KeyEvent.KEYCODE_MOVE_END,
        KeyEvent.KEYCODE_PAGE_UP,
        KeyEvent.KEYCODE_PAGE_DOWN -> true
        else -> false
    }

    private fun layerFor(info: EditorInfo?): Layer {
        val cls = (info?.inputType ?: 0) and InputType.TYPE_MASK_CLASS
        return if (cls == InputType.TYPE_CLASS_NUMBER ||
            cls == InputType.TYPE_CLASS_PHONE ||
            cls == InputType.TYPE_CLASS_DATETIME
        ) Layer.SYMBOLS1 else Layer.LETTERS
    }

    /** Turns shift on for the start of a sentence / word, as the text field requests. */
    private fun updateAutoCaps() {
        if (shift == ModState.LOCK) return
        if (shift == ModState.ONCE && !shiftAuto) return // the user tapped shift themselves
        val info = currentInputEditorInfo
        val ic = currentInputConnection
        val caps = if (info != null && ic != null && info.inputType != InputType.TYPE_NULL) {
            ic.getCursorCapsMode(info.inputType)
        } else {
            0
        }
        shift = if (caps != 0) ModState.ONCE else ModState.OFF
        shiftAuto = caps != 0
    }

    companion object {
        private const val TAG = "BottomKeyboard"
    }
}
