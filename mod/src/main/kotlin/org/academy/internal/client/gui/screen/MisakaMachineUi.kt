package org.academy.internal.client.gui.screen

import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.minecraft.world.inventory.AbstractContainerMenu
import org.academy.api.client.gui.animation.EasingFunctions
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.event.OnClickListener
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.widget.ButtonWidget
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.Widget
import org.academy.api.client.util.AnimationUtil

internal object MisakaMachineUi {
    const val SCALE_BODY = 0.75f
    const val RAIL_BUTTON_HEIGHT = 16f

    const val LABEL_ALPHA = 1f

    fun sizeRailButton(button: Widget) {
        button.lp {
            widthMode(SizeMode.MATCH_PARENT)
            height(RAIL_BUTTON_HEIGHT)
        }
    }

    fun playOpenReveal(
        widget: Widget,
        targetAlpha: Float,
        duration: Long,
        childDuration: Long
    ) {
        AnimationUtil.reveal(
            widget = widget,
            targetAlpha = targetAlpha,
            alphaDuration = childDuration,
            translationDuration = duration,
            yInterpolator = EasingFunctions.EASE_OUT_CUBIC,
            applyShowFlags = false
        )
    }

    fun confirmationOverlay(
        key: String,
        panelWidth: Float,
        panelHeight: Float,
        dismiss: () -> Unit,
        confirm: () -> Unit
    ): FrameLayoutWidget = standaloneFrame {
        lp {
            matchParent()
        }

        blendQuad("dim") {
            lp {
                matchParent()
            }

            alpha = 0.72f
        }

        frame("panel") {
            lp {
                size(panelWidth, panelHeight)
                gravity(Gravity.CENTER)
            }

            blendQuad("back") {
                lp {
                    matchParent()
                }

                alpha = 0.55f
            }

            column(spacing = 4f) {
                lp {
                    matchParent()
                    margin(10f)
                }

                text(Component.translatable("${key}_title").string, "title") {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(14f)
                    }

                    textSize = 8f * 0.85f
                }

                text(Component.translatable("${key}_body").string, "body") {
                    lp {
                        weight(1f)
                        widthMode(SizeMode.MATCH_PARENT)
                        height(0f)
                    }

                    textSize = 8f * 0.7f
                    alpha = 0.92f
                }

                row("actions", spacing = 8f) {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(18f)
                        marginTop(4f)
                    }

                    add("dismiss", localActionButton("${key}_no", onClick = dismiss)) {
                        lp {
                            weight(1f)
                            size(0f, 18f)
                        }
                    }

                    add("confirm", localActionButton("${key}_yes", onClick = confirm)) {
                        lp {
                            weight(1f)
                            size(0f, 18f)
                        }
                    }
                }
            }
        }
    }

    fun menuActionButton(
        menu: AbstractContainerMenu,
        labelKey: String,
        buttonId: Int,
        literal: Boolean = false,
        scale: Float = SCALE_BODY,
        selected: Boolean = false
    ): ButtonWidget {
        val text = if (literal) labelKey else Component.translatable(labelKey).string
        return localActionButton(text, scale, selected) {
            Minecraft.getInstance().gameMode?.handleInventoryButtonClick(menu.containerId, buttonId)
        }
    }

    fun menuListSelectButton(
        menu: AbstractContainerMenu,
        label: String,
        buttonId: Int,
        enabled: Boolean = true,
        selected: Boolean = false,
        scale: Float = 0.7f
    ): ButtonWidget {
        lateinit var button: ButtonWidget
        button = textButton(
            text = label,
            scale = scale,
            selected = selected,
            labelGravity = Gravity.CENTER_LEFT,
            labelMarginH = 4f
        ) {
            if (!button.isEnabled) {
                return@textButton
            }
            Minecraft.getInstance().gameMode?.handleInventoryButtonClick(menu.containerId, buttonId)
        }
        button.isEnabled = enabled
        button.alpha = if (enabled) 1f else 0.45f
        button.lp {
            widthMode(SizeMode.MATCH_PARENT)
            height(14f)
        }

        return button
    }

    fun localActionButton(
        labelKey: String,
        scale: Float = SCALE_BODY,
        selected: Boolean = false,
        translate: Boolean = true,
        onClick: () -> Unit
    ): ButtonWidget {
        val text = if (translate) Component.translatable(labelKey).string else labelKey
        return localActionButton(text, scale, selected, onClick)
    }

    private fun localActionButton(
        text: String,
        scale: Float,
        selected: Boolean,
        onClick: () -> Unit
    ): ButtonWidget = textButton(
        text = text,
        scale = scale,
        selected = selected,
        labelGravity = Gravity.CENTER,
        labelMarginH = 0f,
        onClick = onClick
    )

    private fun textButton(
        text: String,
        scale: Float,
        selected: Boolean,
        labelGravity: Int,
        labelMarginH: Float,
        onClick: () -> Unit
    ): ButtonWidget = ButtonWidget().apply {
        background = MisakaNetworkPanelScreen.actionBackground(selected)
        isSelected = selected
        onClickListener = OnClickListener {
            if (isEnabled) {
                onClick()
            }
        }

        text(text, "label") {
            lp {
                matchParent()
                gravity(labelGravity)
                margin(labelMarginH, 0f, labelMarginH, 0f)
            }

            gravity = labelGravity
            this.textSize = 8f * (scale)
            alpha = LABEL_ALPHA
        }
    }
}
