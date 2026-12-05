package com.vibecoded.bottomkeyboard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

/** Setup + settings + a diagnostics readout (handy because the keyboard can't be debugged on a PC). */
class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var setupStatus: TextView
    private lateinit var overlayStatus: TextView
    private lateinit var diagnostics: TextView
    private lateinit var displayGroup: RadioGroup
    private var rebuildingChoices = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)

        val pad = dp(20)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad * 2)
        }
        setContentView(ScrollView(this).apply { addView(column) })

        // ---- title
        column.addView(TextView(this).apply {
            text = "Bottom Keyboard"
            textSize = 28f
            setTypeface(typeface, Typeface.BOLD)
        })
        column.addView(body("Shows the keyboard on your handheld's bottom screen so the top screen keeps the whole app."))

        // ---- setup
        column.addView(heading("1. Set up"))
        setupStatus = body("")
        column.addView(setupStatus)
        column.addView(button("Enable the keyboard") {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        })
        column.addView(button("Choose it as the active keyboard") {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        })

        // ---- which screen
        column.addView(heading("2. Keyboard screen"))
        column.addView(body("Automatic picks the built-in second screen. If it picks the wrong one, choose a display yourself."))
        displayGroup = RadioGroup(this)
        displayGroup.setOnCheckedChangeListener { group, checkedId ->
            if (!rebuildingChoices) {
                val chosen = group.findViewById<RadioButton>(checkedId)
                if (chosen != null) prefs.targetDisplay = chosen.tag as String
            }
        }
        column.addView(displayGroup)

        // ---- appearance
        column.addView(heading("3. Look and feel"))
        val themeGroup = RadioGroup(this)
        listOf(
            Prefs.THEME_SYSTEM to "Follow system light/dark",
            Prefs.THEME_LIGHT to "Always light",
            Prefs.THEME_DARK to "Always dark"
        ).forEach { (value, label) ->
            val rb = RadioButton(this).apply {
                text = label
                tag = value
                id = View.generateViewId()
            }
            themeGroup.addView(rb)
            if (prefs.theme == value) themeGroup.check(rb.id)
        }
        themeGroup.setOnCheckedChangeListener { group, checkedId ->
            val chosen = group.findViewById<RadioButton>(checkedId)
            if (chosen != null) prefs.theme = chosen.tag as String
        }
        column.addView(themeGroup)

        column.addView(Switch(this).apply {
            text = "Vibrate on key press"
            isChecked = prefs.haptics
            setOnCheckedChangeListener { _, checked -> prefs.haptics = checked }
        })
        column.addView(Switch(this).apply {
            text = "Pop-up over the pressed key"
            isChecked = prefs.keyPreview
            setOnCheckedChangeListener { _, checked -> prefs.keyPreview = checked }
        })

        val heightLabel = body("Inline keyboard height: ${prefs.inlineHeightPercent}% of the screen")
        column.addView(heightLabel)
        column.addView(body("Only used when the keyboard has to share a screen with the app (single-screen devices)."))
        column.addView(SeekBar(this).apply {
            max = 35
            progress = prefs.inlineHeightPercent - 25
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                    prefs.inlineHeightPercent = 25 + value
                    heightLabel.text = "Inline keyboard height: ${25 + value}% of the screen"
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        })

        // ---- overlay fallback
        column.addView(heading("4. Only if the keyboard won't show on the bottom screen"))
        column.addView(body(
            "Normally the keyboard uses Android's Presentation windows. If your bottom screen refuses those, " +
                "the keyboard can fall back to an overlay window, which needs \"Display over other apps\"."
        ))
        overlayStatus = body("")
        column.addView(overlayStatus)
        column.addView(button("Allow display over other apps") {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        })

        // ---- test field
        column.addView(heading("5. Try it"))
        column.addView(EditText(this).apply {
            hint = "Tap here to bring up the keyboard"
            minLines = 3
            gravity = Gravity.TOP
        })

        // ---- diagnostics
        column.addView(heading("Diagnostics"))
        column.addView(body("If something doesn't work, this is the most useful thing to copy and send back."))
        diagnostics = body("").apply {
            setTextIsSelectable(true)
            typeface = Typeface.MONOSPACE
            textSize = 12f
        }
        column.addView(diagnostics)
        column.addView(button("Refresh") { refresh() })
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    // ---------------------------------------------------------------- state

    private fun refresh() {
        val enabled = isKeyboardEnabled()
        val active = isKeyboardActive()
        setupStatus.text = "Enabled: ${if (enabled) "yes" else "not yet"}   •   Active keyboard: ${if (active) "yes" else "not yet"}"
        overlayStatus.text = "Permission: ${if (Settings.canDrawOverlays(this)) "granted" else "not granted"}"
        rebuildDisplayChoices()
        diagnostics.text = buildDiagnostics()
    }

    private fun isKeyboardEnabled(): Boolean {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        return imm.enabledInputMethodList.any { it.packageName == packageName }
    }

    private fun isKeyboardActive(): Boolean {
        val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        return current != null && current.startsWith("$packageName/")
    }

    private fun rebuildDisplayChoices() {
        rebuildingChoices = true
        displayGroup.removeAllViews()

        fun add(value: String, label: String) {
            val rb = RadioButton(this).apply {
                text = label
                tag = value
                id = View.generateViewId()
            }
            displayGroup.addView(rb)
            if (prefs.targetDisplay == value) displayGroup.check(rb.id)
        }

        add(Prefs.TARGET_AUTO, "Automatic (recommended)")
        add(Prefs.TARGET_INLINE, "Never use a second screen")
        val dm = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val presentationIds = presentationIds(dm)
        for (d in dm.displays) add(d.displayId.toString(), describe(d, presentationIds))

        rebuildingChoices = false
    }

    private fun presentationIds(dm: DisplayManager): Set<Int> =
        dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).map { it.displayId }.toSet()

    private fun describe(d: Display, presentationIds: Set<Int>): String {
        val mode = d.mode
        val tags = ArrayList<String>()
        if (d.displayId == Display.DEFAULT_DISPLAY) tags.add("default")
        if (d.displayId in presentationIds) tags.add("presentation")
        if ((d.flags and Display.FLAG_PRIVATE) != 0) tags.add("private")
        if (d.state == Display.STATE_OFF) tags.add("off")
        val suffix = if (tags.isEmpty()) "" else " [${tags.joinToString(", ")}]"
        return "Display ${d.displayId}: ${d.name} (${mode.physicalWidth}×${mode.physicalHeight})$suffix"
    }

    private fun buildDiagnostics(): String {
        val dm = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val presentationIds = presentationIds(dm)
        val sb = StringBuilder()
        sb.append("Device: ${Build.MANUFACTURER} ${Build.MODEL}\n")
        sb.append("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
        sb.append("Displays:\n")
        for (d in dm.displays) sb.append("  ").append(describe(d, presentationIds)).append('\n')
        sb.append("Selected target: ${prefs.targetDisplay}\n")
        sb.append("Overlay permission: ${Settings.canDrawOverlays(this)}\n")
        sb.append("Last keyboard status:\n  ${prefs.status}")
        return sb.toString()
    }

    // ---------------------------------------------------------------- tiny view helpers

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun heading(label: String): TextView = TextView(this).apply {
        text = label
        textSize = 18f
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(24), 0, dp(6))
    }

    private fun body(label: String): TextView = TextView(this).apply {
        text = label
        textSize = 14f
        setPadding(0, dp(2), 0, dp(6))
    }

    private fun button(label: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { onClick() }
    }
}
