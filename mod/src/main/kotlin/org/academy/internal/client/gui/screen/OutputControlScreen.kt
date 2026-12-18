package org.academy.internal.client.gui.screen

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.Minecraft
import net.minecraft.client.input.KeyEvent
import net.minecraft.network.chat.Component
import net.minecraft.util.Mth
import org.academy.api.client.gui.drawable.ColorDrawable
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.screen.UiScreen
import org.academy.api.client.gui.widget.FillWidget
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.LinearLayoutWidget
import org.academy.api.client.gui.widget.SeekBarWidget
import org.academy.api.client.gui.widget.TextWidget
import org.academy.api.client.input.InputSystem
import org.academy.internal.client.gui.chrome.SkillGuiTokens
import org.academy.internal.client.gui.chrome.SkillPanelScaffold
import org.academy.internal.client.gui.chrome.TerminalFrameWidget
import org.academy.internal.common.ability.level0.skills.OutputControl
import org.academy.internal.common.ability.program.ProgramPowerScale
import java.util.*
import kotlin.math.abs
import kotlin.math.sign

class OutputControlScreen(
    initialAbilityOutput: Float,
    initialMovementSpeed: Float,
    initialJumpHeight: Float,
    private val heldInputType: InputSystem.InputType,
    private val heldInput: Int
) : UiScreen(Component.translatable("screen.academy.output_control.title")) {
    private var abilityOutput = Mth.clamp(
        initialAbilityOutput, ProgramPowerScale.MIN, ProgramPowerScale.MAX
    )
    private var movementSpeed = Mth.clamp(initialMovementSpeed, 0f, 1f)
    private var jumpHeight = Mth.clamp(initialJumpHeight, 0f, 1f)
    private var lastSendNanos = 0L
    private var closing = false

    override fun isPauseScreen(): Boolean = false

    override fun onInit() {
        val bounds = SkillPanelScaffold.compactOverlayBounds(width, height, 304, 152, 224)
        val panel = FrameLayoutWidget().apply {
            layoutParams = FrameLayoutWidget.LayoutParams()
                .gravity(Gravity.CENTER)
                .size(bounds.width.toFloat(), bounds.height.toFloat())
        }
        root.addChild("panel", panel)

        panel.addChild("frame", TerminalFrameWidget().apply {
            layoutParams = FrameLayoutWidget.LayoutParams().sizeMode(SizeMode.MATCH_PARENT)
        })

        panel.apply {
            column {
                lp {
                    matchParent()
                    padding(10f, 7f)
                }

                orientation = Orientation.VERTICAL
                spacing = 4f

                row("header") {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(16f)
                    }
                    spacing = 5f

                    addChild("accent", FillWidget(SkillGuiTokens.ACCENT_NEUTRAL).apply {
                        layoutParams = LinearLayoutWidget.LayoutParams()
                            .size(2f, 10f)
                            .gravity(Gravity.CENTER_VERTICAL)
                    })

                    text(title.string) {
                        lp {
                            weight(1f)
                            height(14f)
                            gravity(Gravity.CENTER_LEFT)
                        }
                        textSize = SkillGuiTokens.FONT_TITLE
                        gravity = Gravity.CENTER_LEFT
                    }

                    text(
                        Component.translatable(
                            "screen.academy.output_control.hint",
                            InputSystem.formatKeyBinding(OutputControl.Client.KEY_NAME_OPEN)
                        ).string
                    ) {
                        lp {
                            height(12f)
                            gravity(Gravity.CENTER_RIGHT)
                        }
                        textSize = SkillGuiTokens.FONT_CAPTION
                        textColor = SkillGuiTokens.TEXT_SECONDARY
                        gravity = Gravity.CENTER_RIGHT
                    }
                }

                addChild("header_rule", FillWidget(SkillGuiTokens.DIVIDER_STRONG).apply {
                    layoutParams = LinearLayoutWidget.LayoutParams()
                        .widthMode(SizeMode.MATCH_PARENT)
                        .height(1f)
                })

                addChild(
                    "ability_output", createParameterRow(
                        "screen.academy.output_control.ability_output",
                        ProgramPowerScale.MIN,
                        ProgramPowerScale.MAX,
                        1.0f,
                        abilityOutput,
                        { value -> abilityValue(value) },
                        { value -> abilityOutput = value }
                    ))
                addChild(
                    "movement_speed", createParameterRow(
                        "screen.academy.output_control.movement_speed",
                        0f,
                        1f,
                        1.0f,
                        movementSpeed,
                        ::multiplierValue,
                        { value -> movementSpeed = value }
                    ))
                addChild(
                    "jump_height", createParameterRow(
                        "screen.academy.output_control.jump_height",
                        0f,
                        1f,
                        1.0f,
                        jumpHeight,
                        ::multiplierValue,
                        { value -> jumpHeight = value }
                    ))
            }
        }
    }

    override fun tick() {
        super.tick()
        if (!InputSystem.isDown(heldInputType, heldInput)) {
            closeForRelease()
        }
    }

    override fun keyReleased(event: KeyEvent): Boolean {
        if (heldInputType == InputSystem.InputType.KEYBOARD && event.key() == heldInput) {
            closeForRelease()
            return true
        }
        return super.keyReleased(event)
    }

    override fun removed() {
        sendSettings(true)
        super.removed()
    }

    private fun closeForRelease() {
        if (closing) return
        closing = true
        sendSettings(true)
        Minecraft.getInstance().gui.setScreen(null)
    }

    private fun createParameterRow(
        labelKey: String,
        min: Float,
        max: Float,
        defaultValue: Float,
        initialValue: Float,
        formatter: (Float) -> String,
        onValueChanged: (Float) -> Unit
    ): FrameLayoutWidget {
        lateinit var slider: OutputSeekBar
        lateinit var valueLabel: TextWidget

        fun applyValue(value: Float, forceSend: Boolean) {
            val clamped = Mth.clamp(value, min, max)
            slider.setProgress(clamped)
            valueLabel.text = formatter(clamped)
            onValueChanged(clamped)
            sendSettings(forceSend)
        }

        val resetToDefault = { applyValue(defaultValue, forceSend = true) }

        val row = object : FrameLayoutWidget() {
            override fun onMouseScrolled(event: MouseEvent) {
                if (!isMouseOver(event.x, event.y) || event.delta == 0.0) {
                    super.onMouseScrolled(event)
                    return
                }
                val step = (max - min) * 0.05f
                applyValue(slider.progress + sign(event.delta).toFloat() * step, forceSend = true)
                event.consume()
            }

            override fun onMousePressed(event: MouseEvent) {
                if (event.button == InputConstants.MOUSE_BUTTON_RIGHT && isMouseOver(event.x, event.y)) {
                    resetToDefault()
                    event.consume()
                    return
                }
                super.onMousePressed(event)
            }
        }.apply {
            background = ColorDrawable(ROW_PLANE)
            layoutParams = LinearLayoutWidget.LayoutParams()
                .weight(1f)
                .widthMode(SizeMode.MATCH_PARENT)
        }
        val column = LinearLayoutWidget().apply {
            orientation = Orientation.VERTICAL
            spacing = 3f
            layoutParams = FrameLayoutWidget.LayoutParams()
                .sizeMode(SizeMode.MATCH_PARENT)
                .padding(7f, 4f)
        }
        row.addChild("content", column)

        var lastHeaderClickNanos = 0L
        var lastHeaderClickX = Double.NaN
        var lastHeaderClickY = Double.NaN
        val heading = object : LinearLayoutWidget() {
            override fun onMousePressed(event: MouseEvent) {
                if (event.button == InputConstants.MOUSE_BUTTON_RIGHT && isMouseOver(event.x, event.y)) {
                    resetToDefault()
                    event.consume()
                    return
                }
                if (event.button == InputConstants.MOUSE_BUTTON_LEFT && isMouseOver(event.x, event.y)) {
                    val now = System.nanoTime()
                    val nearPrev = !lastHeaderClickX.isNaN()
                        && abs(event.x - lastHeaderClickX) <= DOUBLE_CLICK_SLOP
                        && abs(event.y - lastHeaderClickY) <= DOUBLE_CLICK_SLOP
                    if (lastHeaderClickNanos != 0L && now - lastHeaderClickNanos <= DOUBLE_CLICK_WINDOW_NANOS && nearPrev) {
                        resetToDefault()
                        lastHeaderClickNanos = 0L
                        lastHeaderClickX = Double.NaN
                        lastHeaderClickY = Double.NaN
                        event.consume()
                        return
                    }
                    lastHeaderClickNanos = now
                    lastHeaderClickX = event.x
                    lastHeaderClickY = event.y
                    event.consume()
                    return
                }
                super.onMousePressed(event)
            }
        }.apply {
            orientation = Orientation.HORIZONTAL
            spacing = 4f
            layoutParams = LinearLayoutWidget.LayoutParams()
                .widthMode(SizeMode.MATCH_PARENT)
                .height(11f)
        }
        column.addChild("heading", heading)
        heading.addChild("label", TextWidget(Component.translatable(labelKey).string).apply {
            textSize = SkillGuiTokens.FONT_BODY
            textColor = SkillGuiTokens.TEXT_SECONDARY
            layoutParams = LinearLayoutWidget.LayoutParams()
                .weight(1f)
                .height(11f)
                .gravity(Gravity.CENTER_LEFT)
            gravity = Gravity.CENTER_LEFT
        })
        valueLabel = TextWidget(formatter(initialValue)).apply {
            textSize = SkillGuiTokens.FONT_BODY
            textColor = SkillGuiTokens.TEXT_PRIMARY
            layoutParams = LinearLayoutWidget.LayoutParams()
                .width(96f)
                .height(11f)
                .gravity(Gravity.CENTER_RIGHT)
            gravity = Gravity.CENTER_RIGHT
        }
        heading.addChild("value", valueLabel)

        slider = OutputSeekBar(resetToDefault).apply {
            setMin(min)
            setMax(max)
            setProgress(initialValue)
            setBackgroundColor(SLIDER_TRACK)
            setProgressColor(PRIMARY_FOREGROUND)
            layoutParams = LinearLayoutWidget.LayoutParams()
                .widthMode(SizeMode.MATCH_PARENT)
                .height(SLIDER_HEIGHT)
            setOnSeekBarChangeListener(object : SeekBarWidget.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    seekBar: SeekBarWidget,
                    progress: Float,
                    fromUser: Boolean
                ) {
                    if (!fromUser) return
                    val value = Mth.clamp(progress, min, max)
                    valueLabel.text = formatter(value)
                    onValueChanged(value)
                    sendSettings(false)
                }

                override fun onStartTrackingTouch(seekBar: SeekBarWidget) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBarWidget) {
                    sendSettings(true)
                }
            })
        }
        column.addChild("slider", slider)
        return row
    }

    private fun sendSettings(force: Boolean) {
        val now = System.nanoTime()
        if (!force && now - lastSendNanos < SEND_INTERVAL_NANOS) return
        lastSendNanos = now
        OutputControl.Client.sendSettings(abilityOutput, movementSpeed, jumpHeight)
    }

    private fun abilityValue(value: Float): String {
        val effect = ProgramPowerScale.effectMultiplier(value)
        val cp = ProgramPowerScale.costMultiplier(value)
        return Component.translatable(
            "screen.academy.output_control.value.ability",
            decimal(effect),
            decimal(cp)
        ).string
    }

    private fun multiplierValue(value: Float): String = Component.translatable(
        "screen.academy.output_control.value.multiplier",
        decimal(value)
    ).string

    private fun decimal(value: Float): String = String.format(Locale.ROOT, "%.2f", value)

    internal class OutputSeekBar(private val onReset: () -> Unit) : SeekBarWidget() {
        override fun onMousePressed(event: MouseEvent) {
            if (!isMouseOver(event.x, event.y)) return
            if (event.button == InputConstants.MOUSE_BUTTON_RIGHT) {
                onReset()
                event.consume()
                return
            }
            if (event.button != InputConstants.MOUSE_BUTTON_LEFT) return
            super.onMousePressed(event)
        }
    }

    companion object {
        private const val SLIDER_HEIGHT = 8f
        private const val SEND_INTERVAL_NANOS = 50_000_000L
        private const val DOUBLE_CLICK_WINDOW_NANOS = 280_000_000L
        private const val DOUBLE_CLICK_SLOP = 6.0
        private const val ROW_PLANE = SkillGuiTokens.SURFACE_ROW
        private const val SLIDER_TRACK = SkillGuiTokens.SLIDER_TRACK
        private const val PRIMARY_FOREGROUND = SkillGuiTokens.SLIDER_FILL
    }
}
