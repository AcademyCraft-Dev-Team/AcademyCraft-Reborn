package org.academy.internal.client.validation

import com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT
import org.academy.AcademyCraft
import org.academy.api.client.ability.AbilitySystemClient
import org.academy.api.client.gui.dsl.add
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.dsl.text
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.ScrollPanelWidget
import org.academy.api.client.gui.widget.WidgetContainer
import org.academy.api.client.hud.ability.SkillWheelWidget
import org.academy.internal.client.hud.ability.AbilityInfoHud
import org.academy.internal.client.terminal.ControlTerminalScreen
import org.academy.internal.common.ability.AbilityCategories
import org.academy.internal.common.network.ControlTerminalPackets.*
import kotlin.math.ceil

internal abstract class SampleTrace(val id: String, val width: Int, val height: Int) : AutoCloseable {
    abstract val tree: FrameLayoutWidget
    abstract val offset: Float
    open val ready get() = true
    protected fun distance(phase: Int) = minOf(phase - 50, 98 - phase).coerceAtLeast(0)
    abstract fun expected(phase: Int): Float
    abstract fun input(phase: Int)
    open fun verify(counters: Map<String, Long>) = Unit
    override fun close() = tree.dispatchDetached()
}

internal class WheelTrace : SampleTrace("wheel", 384, 256) {
    private val skills = AbilitySystemClient.getCategorySkillInfos(AbilityCategories.ELECTROMASTER.get()).take(2)
    private val wheel = SkillWheelWidget({ skills }, { false }, AbilityInfoHud::createSkillItem)
    override val tree = FrameLayoutWidget().apply {
        add("wheel", wheel) {
            lp { size(192f, 128f) }

            isCyclic = true
            isCurtain = false
            visibleItemCount = 7
            setItemHeight(18f)
        }

        dispatchAttached()
    }
    override val offset get() = wheel.scrollOffset
    override val ready get() = wheel.children.size == 2 && wheel.children.values.all { it.alpha == 1f }
    override fun expected(phase: Int) = -distance(phase) * 0.75f

    override fun input(phase: Int) {
        when (phase) {
            50 -> tree.dispatchEvent(MouseEvent.createPressEvent(96.0, 64.0, MOUSE_BUTTON_LEFT))
            in 51..98 -> {
                val y = 64.0 - distance(phase) * 0.75
                val dy = if (phase <= 74) -0.75 else 0.75
                tree.dispatchEvent(MouseEvent.createDragEvent(96.0, y, MOUSE_BUTTON_LEFT, 0.0, dy))
            }

            99 -> tree.cancelPointerCapture()
        }
    }

    override fun verify(counters: Map<String, Long>) = check(wheel.selectedPosition == 0)
}

internal class MixedTrace : SampleTrace("mixed", 384, 128) {
    override val tree = FrameLayoutWidget().apply {
        text("Level 5  能力开发  40 / 100") {
            lp { size(176f, 24f) }

            textSize = 10f
        }

        text("学园都市  A B C  第 2 区") {
            lp { size(176f, 24f).marginTop(24f) }

            textSize = 12f
        }

        dispatchAttached()
    }
    override val offset get() = tree.translationX
    override fun expected(phase: Int) = distance(phase) * 0.625f
    override fun input(phase: Int) {
        tree.translationX = expected(phase)
    }
}

internal class ChoicesTrace : SampleTrace("choices", 1920, 1080) {
    private val names = List(12) { "第 ${it + 1} 组  Team ${it + 1}" }
    private val zone = AcademyCraft.academy("zone")
    private val screen = ControlTerminalScreen(
        State(
            Mode.AI, Ai.FACTION, 10, 10, false, false, false, names[3], names, listOf(zone), zone,
            1.0, 0.0, 0.0, 0.0, true
        )
    ).apply { init(960, 540) }
    override val tree get() = screen.root
    private lateinit var panel: ScrollPanelWidget
    override val offset get() = if (::panel.isInitialized) panel.scrollY else 0f
    override fun expected(phase: Int) = minOf(distance(phase) * 6.125f, 146f)

    override fun input(phase: Int) {
        if (!::panel.isInitialized) {
            if (phase == 0) return
            tree.dispatchEvent(MouseEvent.createMoveEvent(410.0, 299.0))
            tree.dispatchEvent(MouseEvent.createPressEvent(410.0, 299.0, MOUSE_BUTTON_LEFT))
            tree.dispatchEvent(MouseEvent.createReleaseEvent(0.0, 0.0, MOUSE_BUTTON_LEFT))
            val terminal = tree.children.getValue("terminal") as WidgetContainer
            val choices = terminal.children.getValue("choices") as WidgetContainer
            panel = choices.children.values.filterIsInstance<ScrollPanelWidget>().single()
            return
        }
        val y = expected(phase)
        panel.setScrollTarget(y).scrollTo(0f, y)
    }

    override fun verify(counters: Map<String, Long>) {
        check(panel.maxScroll == 146f)
        val rows = ceil((offset + 62f) / 16f).toLong() - (offset / 16f).toLong()
        check(counters["rowVisits"] == rows) { "Offset $offset: expected $rows rows, got $counters" }
    }

    override fun close() = screen.removed()
}
