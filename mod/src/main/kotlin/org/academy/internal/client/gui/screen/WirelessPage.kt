package org.academy.internal.client.gui.screen

import net.minecraft.core.BlockPos
import org.academy.api.client.gui.animation.EasingFunctions
import org.academy.api.client.gui.animation.ObjectAnimator
import org.academy.api.client.gui.dsl.add
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.screen.ContainerUiScreen
import org.academy.api.client.gui.util.wirelessPanel
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.RadioButtonWidget
import org.academy.api.client.gui.widget.RadioGroupWidget
import org.academy.api.client.gui.widget.Widget
import org.academy.api.client.util.AnimationUtil

internal fun ContainerUiScreen<*>.setupWirelessPage(
    pageButtons: RadioGroupWidget,
    invButton: RadioButtonWidget,
    content: FrameLayoutWidget,
    invPage: FrameLayoutWidget,
    mainPos: BlockPos,
    wirelessButton: RadioButtonWidget
) {
    val pageWireless = content.wirelessPanel(mainPos, true, "page_wireless") {
        visibility = Widget.Visibility.GONE
        isEnabled = false
    }

    pageButtons.apply {
        add("wireless", wirelessButton) {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(16f)
            }
        }

        onSelectionChanged = {
            when (it.name) {
                "inv" -> {
                    AnimationUtil.hide(pageWireless)
                    AnimationUtil.show(invPage)
                    isHandleContainer = true
                    isRenderInventory = true
                }

                "wireless" -> {
                    AnimationUtil.hide(invPage)
                    AnimationUtil.show(pageWireless)
                    isHandleContainer = false
                    isRenderInventory = false
                }
            }
        }

        selectButton(invButton)
    }
}

internal fun RadioGroupWidget.animatePageButtons() {
    val duration = 600L

    startAnimation(
        ObjectAnimator.ofFloat({ alpha = it }, 0f, 1f)
            .setDuration(duration - 100)
    )

    startAnimation(
        ObjectAnimator.ofFloat({ translationY = it }, 20f, 0f)
            .setDuration(duration)
            .setInterpolator(EasingFunctions.EASE_OUT_CUBIC)
    )
}
