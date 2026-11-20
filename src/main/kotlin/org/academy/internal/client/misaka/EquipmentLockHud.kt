package org.academy.internal.client.misaka

import com.mojang.blaze3d.pipeline.RenderTarget
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.TextWidget
import org.academy.api.client.gui.widget.Widget
import org.academy.api.client.gui.widget.WidgetContainer
import org.academy.api.client.hud.terminal.TerminalHud

/** A compact head-lock reticle and target name centered on the aim point. */
object EquipmentLockHud {
    private val ui = UiContext()
    private val mark = TextWidget("[ + ]").apply {
        textSize = 10f
        gravity = Gravity.CENTER
        layoutParams = FrameLayoutWidget.LayoutParams().size(34f, 20f).gravity(Gravity.CENTER)
    }
    private val targetLabel = TextWidget("").apply {
        textSize = 6f
        gravity = Gravity.CENTER
        layoutParams = FrameLayoutWidget.LayoutParams().size(160f, 12f).gravity(Gravity.CENTER).apply {
            marginTop = 30f
        }
    }
    val root: WidgetContainer = FrameLayoutWidget().apply {
        layoutParams = WidgetContainer.LayoutParams().sizeMode(SizeMode.MATCH_PARENT)
        addChild("mark", mark)
        addChild("target", targetLabel)
        setFrameUpdate {
            val client = Minecraft.getInstance()
            val target = MisakaEquipmentClient.lockedTarget()
            val active = target != null && client.player?.isAlive == true &&
                client.gui.screen() == null && !TerminalHud.isActive
            mark.visibility = if (active) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
            targetLabel.visibility = mark.visibility
            targetLabel.text = if (active) Component.translatable("message.academy.equipment.lock_target", target!!.displayName).string else ""
            true
        }
    }

    fun init() {
        root.dispatchAttached()
    }

    fun perform(mouseX: Double, mouseY: Double, partialTick: Float) {
        ui.perform(root, mouseX, mouseY, partialTick)
    }

    fun render(target: RenderTarget) {
        ui.upload(target, false)
        root.invalidate()
    }
}
