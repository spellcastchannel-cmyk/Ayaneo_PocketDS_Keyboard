package com.vibecoded.bottomkeyboard

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager

/** A window on another display that holds a [KeyboardView]. */
interface KeyboardHost {
    val displayId: Int
    val keyboard: KeyboardView
    val isActive: Boolean
    fun close()
}

private const val NO_FOCUS_FLAGS =
    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

/**
 * Preferred path: Android's Presentation API, a window type meant for secondary displays.
 * FLAG_NOT_FOCUSABLE is the important bit: the app on the other screen keeps input focus,
 * so the service keeps its InputConnection while you tap keys here.
 */
class KeyboardPresentation(outer: Context, targetDisplay: Display) :
    Presentation(outer, targetDisplay), KeyboardHost {

    override val displayId: Int = targetDisplay.displayId

    // Built with the Presentation's own context so density matches the secondary display.
    override val keyboard: KeyboardView = KeyboardView(context)

    override val isActive: Boolean
        get() = isShowing

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(
            keyboard,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            w.addFlags(NO_FOCUS_FLAGS)
        }
    }

    override fun close() {
        try {
            dismiss()
        } catch (_: Exception) {
        }
    }
}

/**
 * Fallback path for displays that aren't flagged as presentation-capable: a plain overlay
 * window on that display. Needs the "Display over other apps" permission.
 */
class OverlayHost(base: Context, targetDisplay: Display) : KeyboardHost {

    override val displayId: Int = targetDisplay.displayId
    override val keyboard: KeyboardView
    private val windowContext: Context
    private val windowManager: WindowManager
    private var added = false

    override val isActive: Boolean
        get() = added

    init {
        val displayContext = base.createDisplayContext(targetDisplay)
        windowContext = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            displayContext.createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        } else {
            displayContext
        }
        windowManager = windowContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        keyboard = KeyboardView(windowContext)
    }

    fun show() {
        val lp = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            NO_FOCUS_FLAGS,
            PixelFormat.OPAQUE
        )
        windowManager.addView(keyboard, lp)
        added = true
    }

    override fun close() {
        if (!added) return
        try {
            windowManager.removeView(keyboard)
        } catch (_: Exception) {
        }
        added = false
    }
}
