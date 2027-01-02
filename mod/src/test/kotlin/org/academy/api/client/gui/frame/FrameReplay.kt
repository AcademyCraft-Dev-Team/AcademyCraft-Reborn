package org.academy.api.client.gui.frame

import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.gui.layout.MeasureSpec
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.widget.FrameLayoutWidget

internal class FrameSlot<T : Any>(private val release: (T) -> Unit) {
    enum class Outcome { CONSUMED, REPLACED, STALE, FAILED, CLOSED }

    private data class Entry<T>(val generation: Long, val value: T)

    private var pending: Entry<T>? = null
    val outcomes = mutableListOf<Outcome>()
    var published = 0
        private set
    val outstanding get() = published - outcomes.size

    fun publish(generation: Long, value: T) {
        discard(Outcome.REPLACED)
        pending = Entry(generation, value)
        published++
    }

    fun consume(generation: Long, draw: (T) -> Unit): Boolean {
        val entry = pending ?: return false
        pending = null
        var outcome = Outcome.STALE
        try {
            if (entry.generation != generation) return false
            outcome = Outcome.FAILED
            draw(entry.value)
            outcome = Outcome.CONSUMED
            return true
        } finally {
            outcomes.add(outcome)
            release(entry.value)
        }
    }

    fun discard(reason: Outcome = Outcome.CLOSED) {
        val entry = pending ?: return
        pending = null
        outcomes.add(reason)
        release(entry.value)
    }
}

internal class FrameReplay : AutoCloseable {
    private val previous = UiEnvironment.get()
    val a = FrameLayoutWidget()
    val b = FrameLayoutWidget()
    val roots = listOf(a, b)
    val focus = mutableListOf<Boolean>()
    val slots = roots.associateWith { FrameSlot<Canvas> { it.clear() } }
    private var lastTime = -1L

    init {
        UiFrame.clear()
        UiEnvironment.set(object : UiEnvironment by previous {
            override val guiScale = 1f
            override val guiScaledWidth = 100
            override val guiScaledHeight = 20
            override val physicalWidth = guiScaledWidth
            override val physicalHeight = guiScaledHeight
            override fun isOnRenderThread() = true
            override fun openResource(namespace: String, path: String) =
                javaClass.getResourceAsStream("/assets/$namespace/$path")

            override fun textInputFocusChanged(focused: Boolean) {
                focus.add(focused)
            }
        })
        roots.forEach { it.dispatchAttached() }
    }

    fun frame(
        ms: Long,
        before: () -> Unit = {},
        between: () -> Unit = {},
        after: () -> Unit = {}
    ): List<Int> {
        require(ms >= lastTime)
        lastTime = ms
        val counts = mutableListOf<Int>()
        UiClock.at(ms * 1_000_000) {
            before()
            UiFrame.onGameFrame()
            val env = UiEnvironment.get()
            val w = env.guiScaledWidth.toFloat()
            val h = env.guiScaledHeight.toFloat()
            for (root in roots) {
                if (root.isLayoutDirty) {
                    root.measure(MeasureSpec(MeasureSpec.Mode.EXACTLY, w), MeasureSpec(MeasureSpec.Mode.EXACTLY, h))
                    root.layout(0f, 0f, w, h)
                }
                slots.getValue(root).publish(1, Canvas().also(root::render))
                if (root === a) between()
            }
            for (slot in slots.values) {
                check(slot.consume(1) { counts.add(it.commands.size) })
                check(!slot.consume(1) { error("duplicate submit") })
            }
            after()
        }
        return counts
    }

    override fun close() {
        try {
            roots.forEach { it.dispatchDetached() }
            slots.values.forEach { it.discard() }
        } finally {
            UiFrame.clear()
            UiEnvironment.set(previous)
        }
    }
}
