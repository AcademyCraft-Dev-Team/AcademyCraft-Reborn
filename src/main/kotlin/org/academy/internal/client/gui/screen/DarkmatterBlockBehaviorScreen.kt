package org.academy.internal.client.gui.screen

import net.minecraft.client.Minecraft
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import org.academy.api.client.resources.R
import org.academy.api.common.ability.darkmatter.DarkmatterBlockBehavior
import org.academy.internal.common.world.level.block.DarkmatterConfigurableBlock
import org.academy.internal.client.gui.chrome.SkillGuiTokens
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.screen.UiScreen
import org.academy.api.client.gui.widget.*
import java.util.*
import java.util.function.BiConsumer
import kotlin.jvm.optionals.getOrNull

internal class DarkmatterBlockBehaviorScreen(
    private val parent: DarkmatterShapingScreen,
    private val current: DarkmatterBlockBehavior,
    private var gravity: Boolean,
    private val apply: BiConsumer<DarkmatterBlockBehavior, Boolean>
) : UiScreen(Component.translatable(KEY + "title")) {
    @JvmRecord
    data class BehaviorLayout(
        val frameWidth: Int,
        val visibleHeight: Int,
        val scrollWidth: Int,
        val formHeight: Int,
        val contentHeight: Int,
        val twoColumns: Boolean,
        val pad: Int,
        val col1X: Int,
        val col2X: Int,
        val colWidth: Int,
        val labelWidth: Int,
        val controlX: Int,
        val controlWidth: Int,
        val toggleRightX: Int,
        val glintToggleX: Int,
        val jadeToggleX: Int
    )

    private var triggers = current.triggers()
    private var effect = current.effect()
    private var funding = current.funding()
    private var passageDeny = current.passage().denyList()
    private var visibilityDeny = current.visibility().denyList()
    private var glint = current.glint()
    private var jadeDisguise = current.jadeDisguise()
    private var realShaping = current.realShaping()

    override fun onInit() {
        val layout = computeLayout(width, height)
        val rows = FormRows(layout.twoColumns)
        val contentHeight = maxOf(layout.formHeight, rows.jade + 26)

        root.apply {
            darkmatterPanel("behavior", layout.frameWidth, layout.visibleHeight) {
                val pad = layout.pad
                val frameWidth = layout.frameWidth
                val formHeight = layout.formHeight
                val doneWidth = (frameWidth / 3).coerceIn(52, 80)

                val form: Form
                val scroll = scrollPanel(name = "scroll") {
                    lp(layout.scrollWidth.toFloat(), formHeight.toFloat())
                    setScrollSpeed(17f)

                    frame("content") {
                        lp(layout.scrollWidth.toFloat(), contentHeight.toFloat())
                        form = buildForm(layout, rows)
                    }
                }

                if (contentHeight > formHeight) {
                    darkmatterScrollBar("scrollbar", scroll, frameWidth - 6, 4, formHeight - 4)
                }

                val status = text("", "status") {
                    lp { at(pad, formHeight + 13, maxOf(24, frameWidth - doneWidth - pad * 2 - 8), 16) }

                    textSize = SkillGuiTokens.FONT_MIN_READABLE
                }

                separator(formHeight + 5, frameWidth, pad)

                val done = Component.translatable("gui.done").string
                add("done", DarkmatterShapingScreen.textButton(done, doneWidth, 18, true)) {
                    lp { at(frameWidth - pad - doneWidth, formHeight + 11, doneWidth, 18) }

                    onClick { save(form, status) }
                }
            }
        }
    }

    private class FormRows(twoColumns: Boolean) {
        private val triggers = DarkmatterBlockBehavior.Trigger.entries.size
        private val triggerRows = if (twoColumns) (triggers + 1) / 2 else triggers

        val shaping = 32
        val gravity = shaping + if (twoColumns) 0 else 16
        val template = gravity + 18
        val packageName = template + 20
        val range = packageName + 30
        val delay = range + if (twoColumns) 0 else 20
        val trigger = delay + if (twoColumns) 22 else 20
        val effect = trigger + triggerRows * 16 + 12
        val passage = effect + 22
        val visibility = passage + 22
        val funding = visibility + 24
        val glint = funding + 22
        val jade = glint + if (twoColumns) 0 else 16
    }

    private fun FrameLayoutWidget.buildForm(layout: BehaviorLayout, rows: FormRows): Form {
        val pad = layout.pad
        val labelW = layout.labelWidth
        val ctrlX = layout.controlX
        val ctrlW = layout.controlWidth
        val toggleLabelWidth = maxOf(24, layout.glintToggleX - pad - 4)
        val numberWidth = if (layout.twoColumns) (layout.colWidth / 3).coerceIn(32, 42) else minOf(54, ctrlW)
        val numberLabelWidth = if (layout.twoColumns) maxOf(20, layout.colWidth - numberWidth - 4) else labelW
        val numberOffset = if (layout.twoColumns) layout.colWidth - numberWidth else ctrlX - pad
        val controls = mutableListOf<Widget>()

        fun updateControls() {
            controls.forEach { it.isEnabled = !realShaping }
        }

        fill(SkillGuiTokens.ACCENT_DARKMATTER, "title_accent") {
            lp { at(pad, 7, 2, 10) }
        }

        label("title", pad + 6, 7, maxOf(40, layout.scrollWidth - pad * 2 - 6))

        separator(24, layout.scrollWidth, pad)

        label("real_shaping", pad, rows.shaping + 1, toggleLabelWidth)

        option("real_shaping", layout.glintToggleX, rows.shaping, realShaping, "real_shaping_hint") {
            realShaping = it
            updateControls()
        }

        label("gravity", layout.col2X, rows.gravity + 1, toggleLabelWidth)

        controls += option("gravity", layout.jadeToggleX, rows.gravity, gravity, "gravity_hint") { gravity = it }

        label("template", pad, rows.template + 3, labelW)

        val template = field(
            "template", current.template().getOrNull()?.toString().orEmpty(),
            ctrlX, rows.template, ctrlW, 96, "minecraft:oak_fence"
        )

        label("package", pad, rows.packageName + 3, labelW)

        val packageName = field(
            "package", current.packageName().getOrNull().orEmpty(), ctrlX, rows.packageName, ctrlW, 64,
            Component.translatable(KEY + "optional").string
        )

        separator(rows.range - 8, layout.scrollWidth, pad)

        label("range", pad, rows.range + 3, numberLabelWidth)

        val range = field("range", current.range().toString(), pad + numberOffset, rows.range, numberWidth, 2)

        label("delay", layout.col2X, rows.delay + 3, numberLabelWidth)

        val delay = field(
            "delay", current.delayTicks().toString(), layout.col2X + numberOffset, rows.delay, numberWidth, 4
        )

        controls.addAll(listOf(packageName, range, delay))

        for (trigger in DarkmatterBlockBehavior.Trigger.entries) {
            val key = trigger.name.lowercase()
            val labelKey = if (trigger == DarkmatterBlockBehavior.Trigger.DELAY) "trigger_delay" else key
            val x = if (layout.twoColumns && trigger.ordinal % 2 != 0) layout.col2X else pad
            val row = if (layout.twoColumns) trigger.ordinal / 2 else trigger.ordinal
            val y = rows.trigger + 16 * row
            val toggleX = if (layout.twoColumns) x + layout.colWidth - TOGGLE_WIDTH else layout.toggleRightX
            val mask = trigger.mask()

            label(labelKey, x, y + 1, maxOf(24, toggleX - x - 4))

            controls += option(key, toggleX, y, (triggers and mask) != 0, labelKey + "_hint") { checked ->
                triggers = if (checked) triggers or mask else triggers and mask.inv()
            }
        }

        separator(rows.effect - 8, layout.scrollWidth, pad)

        controls += choice(layout, "effect", rows.effect, effectName()) {
            val values = DarkmatterBlockBehavior.Effect.entries
            effect = values[(effect.ordinal + 1) % values.size]
            effectName()
        }

        val passage = rule(layout, "passage", current.passage(), rows.passage, controls) { passageDeny = it }

        val visibility =
            rule(layout, "visibility", current.visibility(), rows.visibility, controls) { visibilityDeny = it }

        controls += choice(layout, "funding", rows.funding, fundingName()) {
            val values = DarkmatterBlockBehavior.Funding.entries
            funding = values[(funding.ordinal + 1) % values.size]
            fundingName()
        }

        label("glint", pad, rows.glint + 1, toggleLabelWidth)

        option("glint", layout.glintToggleX, rows.glint, glint) { glint = it }

        label("jade_disguise", layout.col2X, rows.jade + 1, toggleLabelWidth)

        option("jade_disguise", layout.jadeToggleX, rows.jade, jadeDisguise) { jadeDisguise = it }

        updateControls()
        return Form(template, packageName, range, delay, passage, visibility)
    }

    override fun onClose() {
        Minecraft.getInstance().gui.setScreen(parent)
    }

    private data class Form(
        val template: TextInputWidget,
        val packageName: TextInputWidget,
        val range: TextInputWidget,
        val delay: TextInputWidget,
        val passage: TextInputWidget,
        val visibility: TextInputWidget
    )

    private fun save(form: Form, status: TextWidget) {
        try {
            val rawTemplate = form.template.text.trim()
            val templateId = if (rawTemplate.isEmpty()) null else Identifier.tryParse(rawTemplate)
            if (rawTemplate.isNotEmpty() && (templateId == null || BuiltInRegistries.BLOCK.getOptional(templateId)
                    .filter { block -> block !is DarkmatterConfigurableBlock && !block.defaultBlockState().isAir }
                    .isEmpty)
            ) {
                status.text = Component.translatable(KEY + "invalid_template").string
                return
            }
            val name = form.packageName.text.trim()
            if (realShaping) {
                if (templateId == null) {
                    status.text = Component.translatable(KEY + "invalid_template").string
                    return
                }
                apply.accept(
                    DarkmatterBlockBehavior(
                        Optional.of(templateId),
                        1,
                        Optional.empty(),
                        0,
                        20,
                        DarkmatterBlockBehavior.Effect.NONE,
                        DarkmatterBlockBehavior.AccessRule.NONE,
                        DarkmatterBlockBehavior.AccessRule.ALL,
                        DarkmatterBlockBehavior.Funding.CASTER,
                        glint,
                        jadeDisguise,
                        true
                    ), false
                )
                onClose()
                return
            }
            apply.accept(
                DarkmatterBlockBehavior(
                    Optional.ofNullable(templateId),
                    form.range.text.trim().toInt(), if (name.isEmpty()) Optional.empty() else Optional.of(name),
                    triggers, form.delay.text.trim().toInt(), effect,
                    parseRule(form.passage.text, passageDeny), parseRule(form.visibility.text, visibilityDeny), funding,
                    glint, jadeDisguise, false
                ),
                gravity
            )
            onClose()
        } catch (_: IllegalArgumentException) {
            status.text = Component.translatable(KEY + "invalid_settings").string
        }
    }

    private fun effectName(): String = Component.translatable(KEY + "effect." + effect.id()).string

    private fun fundingName(): String = Component.translatable(KEY + "funding." + funding.id()).string

    companion object {
        private const val KEY = "screen.academy.darkmatter_shaping.block_behavior."
        private const val MAX_CONTENT_WIDTH = 284
        private const val FOOTER_HEIGHT = 38
        private const val TOGGLE_WIDTH = 22

        @JvmStatic
        fun computeLayout(screenW: Int, screenH: Int): BehaviorLayout {
            val marginX = if (screenW < 300) 6 else 12
            val marginY = if (screenH < 200) 6 else 12
            val availW = maxOf(120, screenW - marginX * 2)
            val availH = maxOf(96, screenH - marginY * 2)
            val frameWidth = minOf(MAX_CONTENT_WIDTH + 8, availW)
            val scrollWidth = maxOf(100, frameWidth - 8)
            val twoColumns = scrollWidth >= 252
            val pad = if (twoColumns) 10 else 8
            val colGap = 8
            val colWidth = if (twoColumns) (scrollWidth - pad * 2 - colGap) / 2 else (scrollWidth - pad * 2)
            val col2X = if (twoColumns) pad + colWidth + colGap else pad
            val labelWidth =
                if (twoColumns) minOf(104, scrollWidth * 38 / 100) else maxOf(52, scrollWidth * 36 / 100)
            val controlX = pad + labelWidth + 4
            val controlWidth = maxOf(48, scrollWidth - pad - controlX)
            val toggleRightX = scrollWidth - pad - TOGGLE_WIDTH
            val glintToggleX = if (twoColumns) pad + colWidth - TOGGLE_WIDTH else toggleRightX
            val jadeToggleX = if (twoColumns) col2X + colWidth - TOGGLE_WIDTH else toggleRightX
            val contentHeight = FormRows(twoColumns).jade + 24
            val visibleHeight = minOf(contentHeight + FOOTER_HEIGHT, availH)
            val formHeight = maxOf(40, visibleHeight - FOOTER_HEIGHT)
            return BehaviorLayout(
                frameWidth, visibleHeight, scrollWidth, formHeight, contentHeight,
                twoColumns, pad, pad, col2X, colWidth, labelWidth,
                controlX, controlWidth, toggleRightX, glintToggleX, jadeToggleX
            )
        }

        private fun parseRule(text: String, deny: Boolean): DarkmatterBlockBehavior.AccessRule {
            val ids = text.split(",").map(String::trim).filter(String::isNotEmpty).map(UUID::fromString)
            return DarkmatterBlockBehavior.AccessRule(deny, ids)
        }

        private fun FrameLayoutWidget.choice(
            layout: BehaviorLayout,
            key: String,
            y: Int,
            value: String,
            next: () -> String
        ): ButtonWidget {
            val x = layout.controlX
            val w = layout.controlWidth

            label(key, layout.pad, y + 3, layout.labelWidth)

            val button = add(key + "_button", DarkmatterShapingScreen.textButton("", w, 18)) {
                lp { at(x, y, w, 18) }
                tooltipText = Component.translatable(KEY + key + "_hint").string
            }

            val labelValue = text(value, key + "_label") {
                lp { at(x + 4, y + 2, maxOf(24, w - 8), 14) }

                textSize = SkillGuiTokens.FONT_BODY
                gravity = Gravity.CENTER_LEFT
            }
            return button.onClick { labelValue.text = next() }
        }

        private fun FrameLayoutWidget.rule(
            layout: BehaviorLayout,
            key: String,
            rule: DarkmatterBlockBehavior.AccessRule,
            y: Int,
            controls: MutableList<Widget>,
            changed: (Boolean) -> Unit
        ): TextInputWidget {
            val ids = rule.members().joinToString(",")
            val inputW = maxOf(36, layout.toggleRightX - layout.controlX - 4)

            label(key, layout.pad, y + 3, layout.labelWidth)

            val input = field(
                key, ids, layout.controlX, y, inputW, DarkmatterBlockBehavior.AccessRule.MAX_MEMBERS * 37, "UUID"
            )

            controls += input
            controls += option(key, layout.toggleRightX, y + 3, rule.denyList(), "deny_list", changed)
            return input
        }

        private fun FrameLayoutWidget.option(
            key: String,
            x: Int,
            y: Int,
            checked: Boolean,
            hintKey: String? = null,
            changed: (Boolean) -> Unit
        ) = toggle(checked, key + "_toggle") {
            lp { at(x, y, TOGGLE_WIDTH, 10) }

            trackColor = SkillGuiTokens.TOGGLE_TRACK_OFF
            checkedTrackColor = SkillGuiTokens.TOGGLE_TRACK_ON
            tooltipText = hintKey?.let { Component.translatable(KEY + it).string }

            onCheckedChange(changed)
        }

        private fun FrameLayoutWidget.separator(y: Int, containerWidth: Int, pad: Int) {
            val color = if (y == 24) SkillGuiTokens.DIVIDER_STRONG else SkillGuiTokens.DIVIDER_INNER

            fill(color, "rule_$y") {
                lp { at(pad, y, maxOf(16, containerWidth - pad * 2), 1) }
            }
        }

        private fun FrameLayoutWidget.field(
            key: String,
            value: String,
            x: Int,
            y: Int,
            width: Int,
            length: Int,
            placeholder: String = ""
        ) = textBox(length, key + "_input") {
            lp {
                at(x, y, width, 16)
                paddingLeft(4f)
            }

            text = value
            textSize = SkillGuiTokens.FONT_BODY
            gravity = Gravity.CENTER_LEFT
            background = SkillGuiTokens.inputDrawable()
            hint = placeholder
            tooltipText = Component.translatable(KEY + key + "_hint").string

            setClearWhenEnter(false)
        }

        private fun FrameLayoutWidget.label(key: String, x: Int, y: Int, width: Int) {
            text(Component.translatable(KEY + key).string, key) {
                lp { at(x, y, width, 12) }

                textSize = if (key == "title") SkillGuiTokens.FONT_TITLE else SkillGuiTokens.FONT_CAPTION
                gravity = Gravity.CENTER_LEFT
            }
        }
    }
}
