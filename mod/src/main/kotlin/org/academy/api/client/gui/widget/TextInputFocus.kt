package org.academy.api.client.gui.widget

import org.academy.api.client.gui.environment.UiEnvironment

/**
 * 进程级唯一的文本输入焦点 / IME 目标协调者。
 *
 * 原生 IME 只有一路 preedit，所以必须有一个唯一目标。控件聚焦时 [acquire]、失焦时
 * [release]，取代原先散落在控件内的静态字段以及控件内的 NeoForge 事件。
 */
object TextInputFocus {
    @Volatile
    private var target: TextInputWidget? = null

    fun acquire(widget: TextInputWidget) {
        val wasActive = isActive()
        target = widget
        if (!wasActive) UiEnvironment.get().textInputFocusChanged(true)
    }

    fun release(widget: TextInputWidget) {
        if (target !== widget) return
        target = null
        UiEnvironment.get().textInputFocusChanged(false)
    }

    fun isActive(): Boolean = target != null

    /** 当前焦点是否位于 [root] 子树内，用于把容器事件拦截限定在本屏幕。 */
    fun isActiveWithin(root: Widget): Boolean = focusedWithin(root) != null

    internal fun focusedWithin(root: Widget): TextInputWidget? {
        val focused = target ?: return null
        var current: Widget? = focused
        while (current != null) {
            if (current === root) return focused
            current = current.parent
        }
        return null
    }

    fun handlePreedit(event: String?): Boolean = target?.updatePreedit(event) == true
}
