package com.vibecoded.bottomkeyboard

enum class Layer { LETTERS, SYMBOLS1, SYMBOLS2 }

/** Shift / Ctrl / Alt cycle: off -> next key only -> locked -> off. */
enum class ModState {
    OFF, ONCE, LOCK;

    fun next(): ModState = when (this) {
        OFF -> ONCE
        ONCE -> LOCK
        LOCK -> OFF
    }
}

enum class KeyKind { CHAR, CODE, SPACE, ENTER, SHIFT, CTRL, ALT, LAYER, HIDE, SPACER }

enum class KeyIcon { NONE, BACKSPACE, SHIFT, ENTER, HIDE, LEFT, UP, DOWN, RIGHT }

class Key(
    val label: String,
    val kind: KeyKind,
    val weight: Float = 1f,
    /** Android KeyEvent.KEYCODE_* for [KeyKind.CODE] keys. */
    val code: Int = 0,
    val icon: KeyIcon = KeyIcon.NONE,
    /** Layer to switch to for [KeyKind.LAYER] keys. */
    val target: Layer? = null,
    /** Fire immediately on press and auto-repeat while held. */
    val repeat: Boolean = false
)
