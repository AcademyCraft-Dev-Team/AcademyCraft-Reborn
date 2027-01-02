package org.academy.internal.client.misaka

import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import org.academy.api.client.gui.dsl.add
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.TextWidget
import org.academy.api.client.gui.widget.Widget
import org.academy.api.client.gui.widget.WidgetContainer
import org.academy.api.client.hud.terminal.TerminalHud

object EquipmentLockHud {
    private val mark = TextWidget("[ + ]").apply {
        lp {
            size(34f, 20f)
            gravity(Gravity.CENTER)
        }

        textSize = 10f
        gravity = Gravity.CENTER
    }
    private val targetLabel = TextWidget("").apply {
        lp {
            size(160f, 12f)
            gravity(Gravity.CENTER)
            marginTop = 30f
        }

        textSize = 6f
        gravity = Gravity.CENTER
    }
    val root: WidgetContainer = FrameLayoutWidget().apply {
        lp {
            matchParent()
        }

        add("mark", mark)
        add("target", targetLabel)
        setFrameUpdate {
            val client = Minecraft.getInstance()
            val target = MisakaEquipmentClient.lockedTarget()
            val active = target != null && client.player?.isAlive == true &&
                    client.gui.screen() == null && !TerminalHud.isActive
            mark.visibility = if (active) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
            targetLabel.visibility = mark.visibility
            targetLabel.text = if (active) Component.translatable(
                "message.academy.equipment.lock_target",
                target.displayName
            ).string else ""
            true
        }
    }

    fun init() {
        root.dispatchAttached()
    }
}
