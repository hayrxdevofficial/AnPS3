package com.hayrxdev.anps3

import android.view.KeyEvent as AndroidKeyEvent

/**
 * Keyboard-to-virtual-controller mapping.
 * WASD = left stick directions; arrow keys = D-pad.
 */
enum class VirtualButton(val displayName: String) {
    LEFT_STICK_UP("Левый стик ↑"),
    LEFT_STICK_LEFT("Левый стик ←"),
    LEFT_STICK_DOWN("Левый стик ↓"),
    LEFT_STICK_RIGHT("Левый стик →"),
    DPAD_UP("D-pad ↑"),
    DPAD_LEFT("D-pad ←"),
    DPAD_DOWN("D-pad ↓"),
    DPAD_RIGHT("D-pad →"),
    SQUARE("Квадрат"),
    CIRCLE("Круг"),
    TRIANGLE("Треугольник"),
    CROSS("Крестик"),
    HOME("PS / Home");

    companion object {
        fun fromKeyCode(keyCode: Int): VirtualButton? = when (keyCode) {
            AndroidKeyEvent.KEYCODE_W -> LEFT_STICK_UP
            AndroidKeyEvent.KEYCODE_A -> LEFT_STICK_LEFT
            AndroidKeyEvent.KEYCODE_S -> LEFT_STICK_DOWN
            AndroidKeyEvent.KEYCODE_D -> LEFT_STICK_RIGHT
            AndroidKeyEvent.KEYCODE_DPAD_UP -> DPAD_UP
            AndroidKeyEvent.KEYCODE_DPAD_LEFT -> DPAD_LEFT
            AndroidKeyEvent.KEYCODE_DPAD_DOWN -> DPAD_DOWN
            AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> DPAD_RIGHT
            AndroidKeyEvent.KEYCODE_E -> SQUARE
            AndroidKeyEvent.KEYCODE_R -> CIRCLE
            AndroidKeyEvent.KEYCODE_T -> TRIANGLE
            AndroidKeyEvent.KEYCODE_Y -> CROSS
            AndroidKeyEvent.KEYCODE_H -> HOME
            else -> null
        }
    }
}
