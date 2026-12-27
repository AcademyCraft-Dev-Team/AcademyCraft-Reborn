package org.academy.api.client.gui.event

import org.lwjgl.glfw.GLFW
import net.minecraft.client.Minecraft

class KeyEvent(type: EventType, keyCode: Int, scanCode: Int, modifiers: Int) : InputEvent(type) {
    val keyCode: Int
    val scanCode: Int
    val modifiers: Int

    init {
        require(!(type != EventType.KEY_PRESSED && type != EventType.KEY_RELEASED)) { "This constructor is for KEY_PRESSED or KEY_RELEASED events." }
        this.keyCode = keyCode
        this.scanCode = scanCode
        this.modifiers = modifiers
    }

    fun hasAltDown(): Boolean {
        return (modifiers and GLFW.GLFW_MOD_ALT) != 0
    }

    fun hasShiftDown(): Boolean {
        return (modifiers and GLFW.GLFW_MOD_SHIFT) != 0
    }

    fun hasControlDown(): Boolean {
        return (modifiers and GLFW.GLFW_MOD_CONTROL) != 0
    }

    fun hasControlDownWithQuirk(): Boolean {
        return (modifiers and (if (Minecraft.ON_OSX) GLFW.GLFW_MOD_SUPER else GLFW.GLFW_MOD_CONTROL)) != 0
    }
}
