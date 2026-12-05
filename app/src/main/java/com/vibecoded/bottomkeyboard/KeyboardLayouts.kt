package com.vibecoded.bottomkeyboard

import android.view.KeyEvent

/**
 * All layouts are 6 rows of 10 width-units. Rows are stretched to fill the whole screen,
 * so on the 4:3 bottom display the keys come out big.
 */
object KeyboardLayouts {

    private fun ch(s: String, w: Float = 1f) = Key(s, KeyKind.CHAR, w)

    private fun chars(s: String): List<Key> = s.map { ch(it.toString()) }

    private fun code(label: String, keyCode: Int, w: Float = 1f) = Key(label, KeyKind.CODE, w, keyCode)

    private fun arrow(icon: KeyIcon, keyCode: Int) =
        Key("", KeyKind.CODE, 1f, keyCode, icon, repeat = true)

    private fun pad(w: Float) = Key("", KeyKind.SPACER, w)

    private val backspace =
        Key("", KeyKind.CODE, 1.5f, KeyEvent.KEYCODE_DEL, KeyIcon.BACKSPACE, repeat = true)

    private val shiftKey = Key("", KeyKind.SHIFT, 1.5f, icon = KeyIcon.SHIFT)

    /** Esc / Tab / Ctrl / Alt / arrows / Home / End: handy for terminals and emulators. */
    private val topRow: List<Key> = listOf(
        code("Esc", KeyEvent.KEYCODE_ESCAPE),
        code("Tab", KeyEvent.KEYCODE_TAB),
        Key("Ctrl", KeyKind.CTRL),
        Key("Alt", KeyKind.ALT),
        arrow(KeyIcon.LEFT, KeyEvent.KEYCODE_DPAD_LEFT),
        arrow(KeyIcon.UP, KeyEvent.KEYCODE_DPAD_UP),
        arrow(KeyIcon.DOWN, KeyEvent.KEYCODE_DPAD_DOWN),
        arrow(KeyIcon.RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT),
        code("Home", KeyEvent.KEYCODE_MOVE_HOME),
        code("End", KeyEvent.KEYCODE_MOVE_END)
    )

    private fun bottomRow(toggleLabel: String, toggleTarget: Layer): List<Key> = listOf(
        Key(toggleLabel, KeyKind.LAYER, 1.25f, target = toggleTarget),
        Key("", KeyKind.HIDE, 1f, icon = KeyIcon.HIDE),
        ch(","),
        Key("", KeyKind.SPACE, 3.75f),
        ch("."),
        Key("", KeyKind.ENTER, 2f, icon = KeyIcon.ENTER)
    )

    private val letters: List<List<Key>> = listOf(
        topRow,
        chars("1234567890"),
        chars("qwertyuiop"),
        listOf(pad(0.5f)) + chars("asdfghjkl") + listOf(pad(0.5f)),
        listOf(shiftKey) + chars("zxcvbnm") + listOf(backspace),
        bottomRow("?123", Layer.SYMBOLS1)
    )

    private val symbols1: List<List<Key>> = listOf(
        topRow,
        chars("1234567890"),
        chars("@#\$%&-+()/"),
        listOf(pad(0.5f)) + chars("*\"':;!?=_") + listOf(pad(0.5f)),
        listOf(Key("=\\<", KeyKind.LAYER, 1.5f, target = Layer.SYMBOLS2)) +
            chars("~`|\\^<>") + listOf(backspace),
        bottomRow("ABC", Layer.LETTERS)
    )

    private val symbols2: List<List<Key>> = listOf(
        topRow,
        (1..10).map { code("F$it", KeyEvent.KEYCODE_F1 + it - 1) },
        chars("[]{}€£¥°•±"),
        listOf(
            pad(0.5f),
            code("F11", KeyEvent.KEYCODE_F11),
            code("F12", KeyEvent.KEYCODE_F12),
            code("Ins", KeyEvent.KEYCODE_INSERT),
            code("Del", KeyEvent.KEYCODE_FORWARD_DEL),
            code("PgUp", KeyEvent.KEYCODE_PAGE_UP),
            code("PgDn", KeyEvent.KEYCODE_PAGE_DOWN)
        ) + chars("©®™") + listOf(pad(0.5f)),
        listOf(Key("?123", KeyKind.LAYER, 1.5f, target = Layer.SYMBOLS1)) +
            chars("¿¡«»…·¬") + listOf(backspace),
        bottomRow("ABC", Layer.LETTERS)
    )

    fun rows(layer: Layer): List<List<Key>> = when (layer) {
        Layer.LETTERS -> letters
        Layer.SYMBOLS1 -> symbols1
        Layer.SYMBOLS2 -> symbols2
    }
}
