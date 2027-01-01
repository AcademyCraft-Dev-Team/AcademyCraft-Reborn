package org.academy.addon.client.gui.screen

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack
import org.academy.AcademyServices.ABILITIES
import org.academy.addon.client.AddonResources
import org.academy.addon.client.darkmatter.DarkmatterClientState
import org.academy.addon.common.darkmatter.*
import org.academy.addon.common.darkmatter.skills.lv1.DarkmatterShaping
import org.academy.addon.registry.AddonSkills
import org.academy.api.client.ability.AbilitySystemClient
import org.academy.api.client.gui.chrome.SkillGuiTokens
import org.academy.api.client.gui.chrome.SkillPanelScaffold
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.screen.UiScreen
import org.academy.api.client.gui.widget.*
import java.util.*

class DarkmatterShapingScreen : UiScreen(Component.translatable("screen.academy.darkmatter_shaping.title")) {
    @JvmRecord
    data class LayoutMetrics(
        val panelW: Int,
        val panelH: Int,
        val pad: Int,
        val leftColW: Int,
        val leftSepX: Int,
        val midColX: Int,
        val midColW: Int,
        val rightSepX: Int,
        val rightColX: Int,
        val rightColW: Int,
        val bodyTop: Int,
        val listTop: Int,
        val bodyBottom: Int,
        val footerTop: Int,
        val listHeight: Int,
        val shapeBtnW: Int,
        val modRowW: Int,
        val paramsY: Int,
        val paramsHeight: Int,
        val blockHardnessY: Int,
        val blockResistanceY: Int,
        val blockCostY: Int,
        val liquidCostY: Int,
        val liquidParamsY: Int,
        val liquidParamsHeight: Int
    ) {
        fun batchX(): Int = panelW - pad - DarkmatterBatchSelector.WIDTH
    }

    private var layout = computeLayout(444, 232)
    private val modifiers = LinkedHashMap<String, Int>()
    private val shapeButtons = LinkedHashMap<DarkmatterShape, ButtonWidget>()
    private val phaseWidgets = ArrayList<Widget>()
    private val blockWidgets = ArrayList<Widget>()
    private val materialButtons = ArrayList<ButtonWidget>()
    private val modifierRows = LinkedHashMap<FrameLayoutWidget, DarkmatterModifierType>()
    private val modifierRowFills = LinkedHashMap<FrameLayoutWidget, FillWidget>()
    private var selectedShape = DarkmatterShape.TOOL
    private var alphaPercent = 50
    private lateinit var modifierContent: LinearLayoutWidget
    private var modifierScroll: ScrollPanelWidget? = null
    private var lastModifierMouseX = Double.NaN
    private var lastModifierMouseY = Double.NaN
    private lateinit var alphaLabel: TextWidget
    private lateinit var phaseHeader: TextWidget
    private lateinit var betaLabel: TextWidget
    private lateinit var budgetLabel: TextWidget
    private lateinit var costLabel: TextWidget
    private lateinit var parametersLabel: TextWidget
    private lateinit var selectionLabel: TextWidget
    private var statusLabel: TextWidget? = null
    private lateinit var blockTemplateLabel: TextWidget
    private lateinit var blockEffectLabel: TextWidget
    private lateinit var hardnessInput: TextInputWidget
    private lateinit var resistanceInput: TextInputWidget
    private var batchSelector: DarkmatterBatchSelector? = null
    private var createButton: ButtonWidget? = null
    private var blockHardness = DarkmatterBlockProfile.DEFAULT.hardness()
    private var blockResistance = DarkmatterBlockProfile.DEFAULT.explosionResistance()
    private var blockGravity = DarkmatterBlockProfile.DEFAULT.gravity()
    private var blockBehavior = DarkmatterBlockBehavior.NONE
    private var blockLiquid: DarkmatterLiquid? = null
    private var requestPending = false

    init {
        DarkmatterModifiers.bootstrap()
    }

    override fun onInit() {
        shapeButtons.clear()
        phaseWidgets.clear()
        blockWidgets.clear()
        materialButtons.clear()
        modifierRows.clear()
        modifierRowFills.clear()
        layout = computeLayout(width, height)
        root.apply {
            darkmatterPanel("darkmatter_shaping", layout.panelW, layout.panelH) {
                buildPanel()

                buildShapeList()

                buildPhaseEditor()

                buildModifierList()

                buildFooter()
            }
        }

        refreshAll()
    }

    private fun FrameLayoutWidget.buildPanel() {
        val pad = layout.pad
        val panelW = layout.panelW
        val separatorHeight = maxOf(1, layout.bodyBottom - layout.bodyTop)
        val batches = batchSelector?.text() ?: "1"

        fill(ACCENT, "title_accent") {
            lp { at(pad, 7, 2, 10) }
        }

        fill(SkillGuiTokens.DIVIDER_STRONG, "header_rule") {
            lp { at(pad, 25, panelW - pad * 2, 1) }
        }

        fill(SkillGuiTokens.DIVIDER_INNER, "footer_rule") {
            lp { at(pad, layout.footerTop, panelW - pad * 2, 1) }
        }

        fill(SkillGuiTokens.DIVIDER_INNER, "left_separator") {
            lp { at(layout.leftSepX, layout.bodyTop, 1, separatorHeight) }
        }

        fill(SkillGuiTokens.DIVIDER_INNER, "right_separator") {
            lp { at(layout.rightSepX, layout.bodyTop, 1, separatorHeight) }
        }

        text(Component.translatable("screen.academy.darkmatter_shaping.title").string, "title") {
            lp { at(pad + 6, 5, maxOf(24, layout.batchX() - pad - 10), 14) }

            textSize = if (panelW < 300) SkillGuiTokens.FONT_BODY else SkillGuiTokens.FONT_TITLE
            gravity = Gravity.CENTER_LEFT
        }

        batchSelector = add("batches", DarkmatterBatchSelector(batches) { refreshSummary() }) {
            lp { at(layout.batchX(), 4, DarkmatterBatchSelector.WIDTH, 16) }
        }
    }

    private fun FrameLayoutWidget.section(key: String, name: String, x: Int, width: Int) =
        text(Component.translatable("screen.academy.darkmatter_shaping.$key").string, name) {
            lp { at(x, layout.bodyTop, width, 10) }

            textSize = SkillGuiTokens.FONT_CAPTION
            textColor = SkillGuiTokens.TEXT_SECONDARY
        }

    private fun FrameLayoutWidget.buildShapeList() {
        val pad = layout.pad
        val listTop = layout.listTop
        val listHeight = layout.listHeight
        val btnW = layout.shapeBtnW

        section("shapes", "shape_header", pad, layout.leftColW)

        val scroll = scrollPanel(name = "shape_scroll") {
            lp { at(pad, listTop, btnW + 1, listHeight) }

            setScrollSpeed(18f)

            linearContent(spacing = 2f) {
                lp(width = btnW.toFloat())

                DarkmatterShape.entries.forEachIndexed { index, shape ->
                    val unlocked = shape.isUnlockedAt(currentAbilityLevel())
                    val name = Component.translatable(shape.translationKey()).string
                    val title = if (unlocked) name else Component.translatable(
                        "screen.academy.darkmatter_shaping.locked.entry", name, shape.requiredAbilityLevel()
                    ).string

                    shapeButtons[shape] = add("shape_$index", textButton(title, btnW, 18)) {
                        isEnabled = unlocked
                        alpha = if (unlocked) 1f else 0.34f
                        tooltipText = if (unlocked) {
                            Component.translatable(
                                "screen.academy.darkmatter_shaping.shape.tooltip", shape.baseMatterCost()
                            ).string
                        } else {
                            Component.translatable(
                                "screen.academy.darkmatter_shaping.shape.tooltip.locked",
                                shape.baseMatterCost(), shape.requiredAbilityLevel()
                            ).string
                        }

                        onClick { selectShape(shape) }
                    }
                }
            }
        }

        darkmatterScrollBar("shape_scrollbar", scroll, pad + btnW + 2, listTop, listHeight)
    }

    private fun FrameLayoutWidget.buildPhaseEditor() {
        val midColX = layout.midColX
        val midColW = layout.midColW
        val listTop = layout.listTop
        val halfMid = maxOf(24, midColW / 2 - 1)

        phaseHeader = section("phase", "phase_header", midColX, midColW)

        selectionLabel = text("", "selection") {
            lp { at(midColX, listTop, midColW, 11) }

            textSize = SkillGuiTokens.FONT_HEADING
        }

        alphaLabel = text("", "alpha") {
            lp { at(midColX, listTop + 14, halfMid, 9) }

            textSize = SkillGuiTokens.FONT_CAPTION
            gravity = Gravity.CENTER_LEFT
        }

        betaLabel = text("", "beta") {
            lp { at(midColX + midColW - halfMid, listTop + 14, halfMid, 9) }

            textSize = SkillGuiTokens.FONT_CAPTION
            gravity = Gravity.CENTER_RIGHT
        }

        val slider = seekBar("phase_slider") {
            lp { at(midColX, listTop + 26, midColW, 7) }

            tooltipText = Component.translatable("screen.academy.darkmatter_shaping.phase_hint").string

            range(0f, 100f)
            setProgress(alphaPercent.toFloat())
            setKeyProgressIncrement(1)
            setBarColors(SkillGuiTokens.SLIDER_TRACK, SkillGuiTokens.SLIDER_FILL)

            setOnSeekBarChangeListener(object : SeekBarWidget.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBarWidget, progress: Float, fromUser: Boolean) {
                    alphaPercent = Math.round(progress)
                    refreshSummary()
                }

                override fun onStartTrackingTouch(seekBar: SeekBarWidget) {}

                override fun onStopTrackingTouch(seekBar: SeekBarWidget) {}
            })
        }

        budgetLabel = text("", "budget") {
            lp { at(midColX, listTop + 37, midColW, 9) }

            textSize = SkillGuiTokens.FONT_CAPTION
        }

        phaseWidgets.addAll(listOf(alphaLabel, betaLabel, slider, budgetLabel))

        costLabel = text("", "cost") {
            lp { at(midColX, listTop + 49, midColW, 9) }

            textSize = SkillGuiTokens.FONT_CAPTION
            textColor = SkillGuiTokens.TEXT_SECONDARY
        }

        parametersLabel = text("", "parameters") {
            lp { at(midColX, layout.paramsY, midColW, layout.paramsHeight) }

            textSize = SkillGuiTokens.FONT_MIN_READABLE
            textColor = SkillGuiTokens.TEXT_SECONDARY
        }

        hardnessInput = blockNumber(
            "hardness", layout.blockHardnessY, DarkmatterBlockProfile.MIN_HARDNESS,
            DarkmatterBlockProfile.MAX_HARDNESS, blockHardness, 1
        ) { blockHardness = it }

        resistanceInput = blockNumber(
            "resistance", layout.blockResistanceY, DarkmatterBlockProfile.MIN_EXPLOSION_RESISTANCE,
            DarkmatterBlockProfile.MAX_EXPLOSION_RESISTANCE, blockResistance, 10
        ) { blockResistance = it }
    }

    private fun FrameLayoutWidget.blockNumber(
        key: String,
        y: Int,
        minimum: Float,
        maximum: Float,
        initial: Float,
        step: Int,
        changed: (Float) -> Unit
    ): TextInputWidget {
        val midColX = layout.midColX
        val midColW = layout.midColW
        val prefix = "screen.academy.darkmatter_shaping.block.$key"
        val tooltip = Component.translatable(prefix + "_hint", decimal(minimum), decimal(maximum)).string
        val fieldW = (midColW * 42 / 100).coerceIn(28, 46)

        val title = text(Component.translatable(prefix + "_label").string, "block_${key}_label") {
            lp { at(midColX, y, maxOf(16, midColW - fieldW - 3), 14) }

            textSize = SkillGuiTokens.FONT_CAPTION
            gravity = Gravity.CENTER_LEFT
        }

        val field = textBox(12, "block_${key}_input") {
            lp {
                at(midColX + midColW - fieldW, y, fieldW, 14)
                paddingLeft(3f)
            }

            text = initial.toString()
            textSize = SkillGuiTokens.FONT_BODY
            gravity = Gravity.CENTER_LEFT
            background = SkillGuiTokens.inputDrawable()
            tooltipText = tooltip

            setClearWhenEnter(false)
        }

        val slider = seekBar("block_${key}_slider") {
            lp { at(midColX, y + 16, midColW, 6) }

            tooltipText = tooltip

            range(minimum, maximum)
            setProgress(initial)
            setKeyProgressIncrement(step)
            setBarColors(SkillGuiTokens.SLIDER_TRACK, SkillGuiTokens.SLIDER_FILL)

            setOnSeekBarChangeListener(object : SeekBarWidget.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBarWidget, progress: Float, fromUser: Boolean) {
                    if (fromUser) field.text = decimal(progress)
                }

                override fun onStartTrackingTouch(seekBar: SeekBarWidget) {}

                override fun onStopTrackingTouch(seekBar: SeekBarWidget) {}
            })
        }

        field.setOnTextChanged { text ->
            val value = parseBlockNumber(text, minimum, maximum)
            if (value != null) {
                changed(value)
                slider.setProgress(value)
            }
            refreshSummary()
        }

        blockWidgets.addAll(listOf(title, field, slider))
        return field
    }

    private fun validBlockNumbers(): Boolean {
        return selectedShape != DarkmatterShape.BLOCK || blockLiquid != null ||
                parseBlockNumber(
                    hardnessInput.text, DarkmatterBlockProfile.MIN_HARDNESS,
                    DarkmatterBlockProfile.MAX_HARDNESS
                ) != null &&
                parseBlockNumber(
                    resistanceInput.text, DarkmatterBlockProfile.MIN_EXPLOSION_RESISTANCE,
                    DarkmatterBlockProfile.MAX_EXPLOSION_RESISTANCE
                ) != null
    }

    private fun FrameLayoutWidget.buildModifierList() {
        val rightColX = layout.rightColX
        val rightColW = layout.rightColW
        val listTop = layout.listTop
        val listHeight = layout.listHeight
        val matGap = if (rightColW < 92) 2 else 3
        val matW = maxOf(16, (rightColW - matGap * 2) / 3)
        val matLastW = maxOf(16, rightColW - (matW + matGap) * 2)
        val behaviorY = listTop + 22
        val summaryTop = behaviorY + 22
        val summaryAvail = maxOf(20, layout.bodyBottom - summaryTop)
        val summaryH = ((summaryAvail - 2) / 2).coerceIn(10, 18)
        val modRowW = layout.modRowW

        section("modifiers", "modifier_header", rightColX, rightColW)

        addBlockMaterial(null, "solid", rightColX, listTop, matW)

        addBlockMaterial(DarkmatterLiquid.WATER, "water", rightColX + matW + matGap, listTop, matW)

        addBlockMaterial(DarkmatterLiquid.LAVA, "lava", rightColX + (matW + matGap) * 2, listTop, matLastW)

        val edit = Component.translatable("screen.academy.darkmatter_shaping.block_behavior.edit").string
        val buttonBehavior = add("block_behavior", textButton(edit, rightColW, 18)) {
            lp { at(rightColX, behaviorY, rightColW, 18) }

            tooltipText = Component.translatable("screen.academy.darkmatter_shaping.block_behavior.open_hint").string

            onClick {
                Minecraft.getInstance().gui.setScreen(
                    DarkmatterBlockBehaviorScreen(
                        this@DarkmatterShapingScreen,
                        blockBehavior,
                        blockGravity
                    ) { value, gravity ->
                        blockBehavior = value
                        blockGravity = gravity
                    }
                )
            }
        }

        blockWidgets.add(buttonBehavior)

        blockTemplateLabel = blockSummary("template", summaryTop, summaryH)

        blockEffectLabel = blockSummary(
            "effect", summaryTop + summaryH + 2,
            (layout.bodyBottom - (summaryTop + summaryH + 2)).coerceIn(10, 18)
        )

        val scroll = scrollPanel(name = "modifier_scroll") {
            lp { at(rightColX, listTop, modRowW + 1, listHeight) }

            setScrollSpeed(18f)

            modifierContent = linearContent(spacing = 2f) {
                lp(width = modRowW.toFloat())
            }
        }

        val bar = darkmatterScrollBar("modifier_scrollbar", scroll, rightColX + modRowW + 2, listTop, listHeight)

        modifierScroll = scroll
        phaseWidgets.add(scroll)
        phaseWidgets.add(bar)
    }

    private fun FrameLayoutWidget.addBlockMaterial(liquid: DarkmatterLiquid?, key: String, x: Int, y: Int, w: Int) {
        val title = Component.translatable("screen.academy.darkmatter_shaping.form.$key").string

        val button = add("block_form_$key", textButton(title, w, 18)) {
            lp { at(x, y, w, 18) }

            onClick {
                blockLiquid = liquid
                refreshSummary()
            }
        }

        materialButtons.add(button)
    }

    private fun FrameLayoutWidget.blockSummary(key: String, y: Int, height: Int): TextWidget {
        val label = text("", "block_summary_$key") {
            lp { at(layout.rightColX, y, layout.rightColW, height) }

            textSize = SkillGuiTokens.FONT_CAPTION
            textColor = SkillGuiTokens.TEXT_SECONDARY
        }

        blockWidgets.add(label)
        return label
    }

    private fun FrameLayoutWidget.buildFooter() {
        val pad = layout.pad
        val panelW = layout.panelW
        val footerY = layout.footerTop + 5
        val createW = layout.rightColW.coerceIn(68, 116)
        val statusW = maxOf(24, panelW - createW - pad * 2 - 8)
        val title = Component.translatable("screen.academy.darkmatter_shaping.create").string

        statusLabel = text("", "status") {
            lp { at(pad, footerY + 1, statusW, 16) }

            textSize = SkillGuiTokens.FONT_CAPTION
            textColor = SkillGuiTokens.TEXT_SECONDARY
            gravity = Gravity.CENTER_LEFT
        }

        createButton = add("create", textButton(title, createW, 18, true)) {
            lp { at(panelW - pad - createW, footerY, createW, 18) }

            onClick { submit() }
        }
    }

    private fun selectShape(shape: DarkmatterShape) {
        if (!shape.isUnlockedAt(currentAbilityLevel())) {
            showLevelRequirement(shape.requiredAbilityLevel())
            return
        }
        selectedShape = shape
        modifiers.entries.removeIf { entry ->
            DarkmatterShapingRegistries.modifier(entry.key).map { type -> !type.supports(shape) }.orElse(true)
        }
        refreshAll()
    }

    private fun refreshAll() {
        shapeButtons.forEach { shape, button ->
            val unlocked = shape.isUnlockedAt(currentAbilityLevel())
            button.isSelected = unlocked && shape == selectedShape
            button.isEnabled = unlocked
            button.alpha = if (unlocked) 1.0f else 0.34f
        }
        rebuildModifierRows()
        refreshSummary()
    }

    private fun rebuildModifierRows() {
        modifierRows.clear()
        modifierRowFills.clear()
        modifierContent.apply {
            clearChildren()

            for (type in DarkmatterShapingRegistries.modifiers()) {
                if (type.supports(selectedShape)) modifierRow(type)
            }

            if (modifierRows.isEmpty()) {
                text(
                    Component.translatable("screen.academy.darkmatter_shaping.modifiers.none").string,
                    "modifier_empty"
                ) {
                    lp { size(layout.modRowW.toFloat(), 18f) }

                    textSize = SkillGuiTokens.FONT_CAPTION
                    textColor = SkillGuiTokens.TEXT_MUTED
                }
            }
        }
    }

    private fun LinearLayoutWidget.modifierRow(type: DarkmatterModifierType) {
        val modRowW = layout.modRowW
        val stepW = if (modRowW < 84) 14 else 16
        val level = modifiers.getOrDefault(type.id(), 0)
        val name = Component.translatable(type.nameKey()).string
        val unlocked = type.isUnlockedAt(currentAbilityLevel())
        val displayName = if (unlocked) name else Component.translatable(
            "screen.academy.darkmatter_shaping.locked.entry", name, type.requiredAbilityLevel()
        ).string

        frame("modifier_${modifierRows.size}") {
            lp { size(modRowW.toFloat(), 18f) }

            modifierRows[this] = type

            modifierRowFills[this] = fill(SkillGuiTokens.SURFACE_ROW, "fill") {
                lp { matchParent() }
            }

            add("minus", textButton("−", stepW, 16)) {
                lp {
                    gravity(Gravity.CENTER_LEFT)
                    marginLeft(1f)
                }

                isEnabled = unlocked
                alpha = if (unlocked) 1f else 0.34f

                onClick { changeModifier(type, -1) }
            }

            text(if (level > 0) "$displayName  $level" else displayName, "name") {
                lp {
                    size(maxOf(16, modRowW - stepW * 2 - 4).toFloat(), 16f)
                    gravity(Gravity.CENTER)
                }

                textSize = SkillGuiTokens.FONT_CAPTION
                gravity = Gravity.CENTER
                alpha = when {
                    !unlocked -> 0.34f
                    level > 0 -> 1f
                    else -> 0.72f
                }
            }

            add("plus", textButton("+", stepW, 16)) {
                lp {
                    gravity(Gravity.CENTER_RIGHT)
                    marginRight(1f)
                }

                isEnabled = unlocked
                alpha = if (unlocked) 1f else 0.34f

                onClick { changeModifier(type, 1) }
            }
        }
    }

    override fun extractRenderState(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        a: Float
    ) {
        super.extractRenderState(graphics, mouseX, mouseY, a)
        extractModifierTooltip(graphics, mouseX, mouseY)
    }

    private fun extractModifierTooltip(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int
    ) {
        val type = modifierAt(mouseX.toDouble(), mouseY.toDouble())
        if (type == null) return
        val level = modifiers.getOrDefault(type.id(), 0)
        val maxWidth = modifierTooltipTextWidth(width)
        val lines = ArrayList<Component>()
        addWrappedTooltipText(
            lines, Component.translatable(type.nameKey()).string,
            maxWidth, ACCENT and 0xFFFFFF
        )
        addWrappedTooltipText(
            lines, Component.translatable(
                "screen.academy.darkmatter_shaping.modifier.detail.stats",
                level, type.maxLevel(), type.pointCost()
            ).string,
            maxWidth, 0xAEB7C5
        )
        addWrappedTooltipText(
            lines, Component.translatable(
                "screen.academy.darkmatter_shaping.modifier.detail.effect"
            ).string,
            maxWidth, 0xD8DCE5
        )
        addWrappedTooltipText(
            lines, Component.translatable(type.descriptionKey()).string,
            maxWidth, 0xFFFFFF
        )
        if (!type.isUnlockedAt(currentAbilityLevel())) {
            addWrappedTooltipText(
                lines, Component.translatable(
                    "screen.academy.darkmatter_shaping.modifier.detail.locked",
                    type.requiredAbilityLevel()
                ).string,
                maxWidth, 0xFF966C
            )
        }
        graphics.setComponentTooltipForNextFrame(font, lines, mouseX, mouseY)
    }

    private fun addWrappedTooltipText(
        lines: MutableList<Component>,
        text: String,
        maxWidth: Int,
        color: Int
    ) {
        for (paragraph in text.split(Regex("\\R"))) {
            if (paragraph.isEmpty()) {
                lines.add(Component.empty())
                continue
            }
            var start = 0
            while (start < paragraph.length) {
                var end = start
                var lastBreak = -1
                while (end < paragraph.length) {
                    val next = paragraph.offsetByCodePoints(end, 1)
                    if (end > start && font.width(paragraph.substring(start, next)) > maxWidth) {
                        break
                    }
                    end = next
                    if (Character.isWhitespace(paragraph.codePointBefore(end))) {
                        lastBreak = end
                    }
                }
                if (end < paragraph.length && lastBreak > start) end = lastBreak
                val line = paragraph.substring(start, end).trim()
                if (line.isNotEmpty()) lines.add(Component.literal(line).withColor(color))
                start = end
                while (start < paragraph.length &&
                    Character.isWhitespace(paragraph.codePointAt(start))
                ) {
                    start = paragraph.offsetByCodePoints(start, 1)
                }
            }
        }
    }

    override fun mouseMoved(mouseX: Double, mouseY: Double) {
        super.mouseMoved(mouseX, mouseY)
        lastModifierMouseX = mouseX
        lastModifierMouseY = mouseY
        updateModifierHover(mouseX, mouseY)
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double
    ): Boolean {
        val handled = super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        lastModifierMouseX = mouseX
        lastModifierMouseY = mouseY
        updateModifierHover(mouseX, mouseY)
        return handled
    }

    override fun tick() {
        super.tick()
        if (lastModifierMouseX.isFinite() &&
            lastModifierMouseY.isFinite()
        ) {
            updateModifierHover(lastModifierMouseX, lastModifierMouseY)
        }
    }

    private fun updateModifierHover(mouseX: Double, mouseY: Double) {
        val selected = modifierAt(mouseX, mouseY)
        val selectedRow = rowFor(selected)
        modifierRows.forEach { row, _ ->
            modifierRowFills.getValue(row).setColor(
                if (row === selectedRow) 0x507680DE else 0x28000000
            )
        }
    }

    private fun modifierAt(mouseX: Double, mouseY: Double): DarkmatterModifierType? {
        if (modifierScroll?.isMouseOver(mouseX, mouseY) != true) return null
        for (entry in modifierRows.entries) {
            if (entry.key.isMouseOver(mouseX, mouseY)) return entry.value
        }
        return null
    }

    private fun rowFor(type: DarkmatterModifierType?): FrameLayoutWidget? {
        if (type == null) return null
        for (entry in modifierRows.entries) {
            if (entry.value === type) return entry.key
        }
        return null
    }

    private fun changeModifier(type: DarkmatterModifierType, delta: Int) {
        if (!type.isUnlockedAt(currentAbilityLevel())) {
            showLevelRequirement(type.requiredAbilityLevel())
            return
        }
        val current = modifiers.getOrDefault(type.id(), 0)
        val next = (current + delta).coerceIn(0, type.maxLevel())
        if (next > 0) {
            for (conflict in type.conflicts()) modifiers.remove(conflict)
            val candidate = LinkedHashMap(modifiers)
            candidate.put(type.id(), next)
            if (!clientValidation(candidate).valid()) return
            modifiers.put(type.id(), next)
        } else {
            modifiers.remove(type.id())
        }
        rebuildModifierRows()
        refreshSummary()
    }

    private fun clientValidation(candidate: Map<String, Int>): DarkmatterShaping.Server.ModifierValidation {
        return DarkmatterShaping.Server.validateModifiers(selectedShape, candidate, currentAbilityLevel(), milestone())
    }

    private fun refreshSummary() {
        val validation = clientValidation(modifiers)
        val blockMode = selectedShape == DarkmatterShape.BLOCK
        val liquid = if (blockMode) blockLiquid else null
        val liquidMode = liquid != null
        phaseHeader.text = Component.translatable(
            "screen.academy.darkmatter_shaping." +
                    (if (liquidMode) "form.liquid" else if (blockMode) "block.physical" else "phase")
        ).string
        setGroupVisible(phaseWidgets, !blockMode)
        setGroupVisible(blockWidgets, blockMode && !liquidMode)
        for (i in materialButtons.indices) {
            val button = materialButtons[i]
            button.visibility = if (blockMode) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
            button.isEnabled = blockMode && !requestPending
            button.isSelected =
                i == (if (blockLiquid == null) 0 else if (blockLiquid == DarkmatterLiquid.WATER) 1 else 2)
        }
        parametersLabel.visibility = if (blockMode && !liquidMode) Widget.Visibility.GONE else Widget.Visibility.VISIBLE
        val costY = when {
            liquidMode -> layout.liquidCostY
            blockMode -> layout.blockCostY
            else -> layout.listTop + 49
        }
        costLabel.lp {
            marginTop(costY.toFloat())
        }

        parametersLabel.lp {
            height((if (liquidMode) layout.liquidParamsHeight else layout.paramsHeight).toFloat())
            marginTop((if (liquidMode) layout.liquidParamsY else layout.paramsY).toFloat())
        }

        selectionLabel.text = Component.translatable(selectedShape.translationKey()).string
        alphaLabel.text = Component.translatable(
            "screen.academy.darkmatter_shaping.alpha", alphaPercent
        ).string
        betaLabel.text = Component.translatable(
            "screen.academy.darkmatter_shaping.beta", 100 - alphaPercent
        ).string
        budgetLabel.text = Component.translatable(
            "screen.academy.darkmatter_shaping.budget",
            validation.usedPoints(), validation.budget()
        ).string
        val batchSelector = checkNotNull(this.batchSelector)
        batchSelector.refresh(requestPending)
        val batches = batchSelector.batches()
        val validBatches = batchSelector.valid()
        val cost = if (validBatches) DarkmatterShaping.Server.batchCost(
            if (liquid != null) liquid.baseMatterCost() else selectedShape.baseMatterCost(),
            if (liquidMode) 0 else validation.usedPoints(), milestone(), batches
        ) else 0f
        costLabel.text = if (validBatches) Component.translatable(
            "screen.academy.darkmatter_shaping.cost", formatCost(cost)
        ).string else ""
        val key = "screen.academy.darkmatter_shaping.block_behavior."
        val template = blockBehavior.template().flatMap(BuiltInRegistries.BLOCK::getOptional)
            .map { block -> block.getName().string }
            .orElseGet { Component.translatable(key + "default_template").string }
        updateBlockSummary(blockTemplateLabel, Component.translatable(key + "template_summary", template))
        updateBlockSummary(
            blockEffectLabel, Component.translatable(
                key + "effect_summary",
                Component.translatable(key + "effect." + blockBehavior.effect().id())
            )
        )
        parametersLabel.text =
            if (!liquidMode) parameterText(previewProfile()) else if (validBatches) Component.translatable(
                "screen.academy.darkmatter_shaping.form.requires_bucket", batches
            ).string else ""
        val canCreate = !requestPending && validBatches && validation.valid() && validBlockNumbers()
        createButton?.let { createButton ->
            createButton.isEnabled = canCreate
            createButton.alpha = if (canCreate) 1.0f else 0.34f
        }
        if (!requestPending) {
            val requiredLevel = firstLockedRequirement()
            if (requiredLevel > 0) showLevelRequirement(requiredLevel)
            else if (!validBatches) statusLabel().text = Component.translatable(
                DarkmatterShaping.Result.INVALID_BATCHES.translationKey()
            ).string
            else if (!validBlockNumbers()) statusLabel().text = Component.translatable(
                "screen.academy.darkmatter_shaping.block.invalid_number"
            ).string
            else if (!validation.valid()) statusLabel().text = Component.translatable(
                DarkmatterShaping.Result.INVALID_PROFILE.translationKey()
            ).string
            else statusLabel().text = Component.translatable(
                "screen.academy.darkmatter_shaping.output",
                if (liquid != null) ItemStack(liquid.bucket()).hoverName else Component.translatable(selectedShape.translationKey()),
                if (selectedShape.isArmor()) batches else batches * selectedShape.outputCount()
            ).string
        }
    }

    private fun updateBlockSummary(label: TextWidget, component: Component) {
        val message = component.string
        val maxW = Math.max(24, layout.rightColW - 2)
        label.text = if (font.width(message) <= maxW) message else font.plainSubstrByWidth(
            message,
            Math.max(8, maxW - font.width("…"))
        ) + "…"
        label.tooltipText = message
    }

    private fun previewProfile(): DarkmatterShapingProfile {
        val level = DarkmatterClientState.level().coerceIn(1, 5)
        val total = level * 50
        val alpha = Math.round(total * alphaPercent / 100.0f)
        return DarkmatterShapingProfile(level, alpha, total - alpha, modifiers)
    }

    private fun parameterText(profile: DarkmatterShapingProfile): String {
        val alpha = profile.alphaPower()
        val beta = profile.betaPower()
        val penetration = DarkmatterShaping.Server.penetration(selectedShape, beta) * 100.0f
        return when (selectedShape) {
            DarkmatterShape.TOOL -> Component.translatable(
                "screen.academy.darkmatter_shaping.parameters.tool",
                DarkmatterShaping.Server.toolEfficiency(alpha),
                DarkmatterShaping.Server.toolFortune(beta),
                decimal(DarkmatterShaping.Server.directDamage(selectedShape, alpha)),
                decimal(penetration)
            ).string

            DarkmatterShape.SPEAR -> Component.translatable(
                "screen.academy.darkmatter_shaping.parameters.spear",
                decimal(DarkmatterShaping.Server.spearDamage(alpha)),
                decimal(DarkmatterShaping.Server.spearRange(alpha)),
                decimal(DarkmatterShaping.Server.spearSpeed(beta)),
                decimal(penetration)
            ).string

            DarkmatterShape.SWORD, DarkmatterShape.TRIDENT -> Component.translatable(
                "screen.academy.darkmatter_shaping.parameters.weapon",
                decimal(DarkmatterShaping.Server.directDamage(selectedShape, alpha)),
                decimal(penetration)
            ).string

            DarkmatterShape.MACE -> Component.translatable(
                "screen.academy.darkmatter_shaping.parameters.mace",
                decimal(DarkmatterShaping.Server.phaseDamageBonus(alpha)),
                decimal(penetration)
            ).string

            DarkmatterShape.BOW, DarkmatterShape.CROSSBOW, DarkmatterShape.ARROW -> Component.translatable(
                "screen.academy.darkmatter_shaping.parameters.ranged",
                decimal(DarkmatterShaping.Server.phaseDamageBonus(alpha)),
                decimal(penetration),
                if (selectedShape == DarkmatterShape.CROSSBOW) 8 else 15
            ).string

            DarkmatterShape.ARMOR -> Component.translatable(
                "screen.academy.darkmatter_shaping.parameters.armor",
                decimal(DarkmatterShaping.Server.armorReduction(alpha) * 100.0f),
                DarkmatterShaping.Server.armorWeaknessTicks(beta)
            ).string

            DarkmatterShape.COATING -> Component.translatable(
                "screen.academy.darkmatter_shaping.parameters.coating",
                decimal(DarkmatterShaping.Server.phaseDamageBonus(alpha)),
                DarkmatterShaping.Server.toolEfficiency(alpha),
                DarkmatterShaping.Server.toolFortune(beta),
                decimal(
                    DarkmatterShaping.Server.penetration(
                        DarkmatterShape.TOOL, beta
                    ) * 100.0f
                )
            ).string

            DarkmatterShape.BLOCK -> ""
        }
    }

    private fun blockProfile(): DarkmatterBlockProfile {
        return DarkmatterBlockProfile(blockHardness, blockResistance, blockGravity, blockBehavior)
    }

    private fun submit() {
        if (requestPending) return
        val validation = clientValidation(modifiers)
        if (!validation.valid() || !validBlockNumbers()) return
        val batchSelector = checkNotNull(this.batchSelector)
        if (!batchSelector.valid()) return
        requestPending = true
        batchSelector.refresh(true)
        statusLabel().text = Component.translatable(
            "screen.academy.darkmatter_shaping.status.waiting"
        ).string
        createButton?.let { createButton ->
            createButton.isEnabled = false
            createButton.alpha = 0.34f
        }
        val liquid = blockLiquid
        if (selectedShape == DarkmatterShape.BLOCK && liquid != null) {
            DarkmatterShaping.Client.fillBucket(liquid, batchSelector.batches())
        } else {
            DarkmatterShaping.Client.shape(
                selectedShape,
                alphaPercent,
                modifiers,
                blockProfile(),
                batchSelector.batches()
            )
        }
    }

    private fun firstLockedRequirement(): Int {
        if (!selectedShape.isUnlockedAt(currentAbilityLevel())) {
            return selectedShape.requiredAbilityLevel()
        }
        for (entry in modifiers.entries) {
            if (entry.value <= 0) continue
            val type = DarkmatterShapingRegistries.modifier(entry.key).orElse(null)
            if (type != null && !type.isUnlockedAt(currentAbilityLevel())) {
                return type.requiredAbilityLevel()
            }
        }
        return 0
    }

    private fun statusLabel(): TextWidget = checkNotNull(statusLabel)

    private fun showLevelRequirement(requiredLevel: Int) {
        statusLabel?.text = Component.translatable(
            "screen.academy.darkmatter_shaping.locked.level", requiredLevel
        ).string
    }

    fun acceptServerResult(result: DarkmatterShaping.Result) {
        requestPending = false
        if (result == DarkmatterShaping.Result.SHAPED) {
            minecraft.player?.sendOverlayMessage(Component.translatable(result.translationKey()))
            minecraft.gui.setScreen(null)
            return
        }
        refreshSummary()
        statusLabel().text = Component.translatable(result.translationKey()).string
    }

    private class DarkmatterBatchSelector(value: String, changed: () -> Unit) : FrameLayoutWidget() {
        private val minus: ButtonWidget
        private val input: TextInputWidget
        private val plus: ButtonWidget

        init {
            text(Component.translatable("screen.academy.darkmatter_shaping.batches").string, "label") {
                lp {
                    size(36f, 16f)
                    gravity(Gravity.CENTER_LEFT)
                }

                textSize = SkillGuiTokens.FONT_BODY
                gravity = Gravity.CENTER_RIGHT
                textColor = SkillGuiTokens.TEXT_SECONDARY
            }

            minus = add("minus", textButton("-", 16, 16)) {
                lp {
                    gravity(Gravity.CENTER_LEFT)
                    marginLeft(40f)
                }

                onClick { step(-1) }
            }

            input = textBox(3, "count") {
                lp {
                    size(26f, 16f)
                    gravity(Gravity.CENTER_LEFT)
                    marginLeft(58f)
                }

                text = value
                textSize = SkillGuiTokens.FONT_BODY
                gravity = Gravity.CENTER
                background = SkillGuiTokens.inputDrawable()
                tooltipText = "1 - $MAX"

                setClearWhenEnter(false)
                setInputValidator { it.all { ch -> ch in '0'..'9' } }
                setOnTextChanged { changed() }
            }

            plus = add("plus", textButton("+", 16, 16)) {
                lp { gravity(Gravity.CENTER_RIGHT) }

                onClick { step(1) }
            }
        }

        fun text() = input.text

        fun batches(): Int {
            val value = text()
            if (value.length !in 1..2 || value.any { it !in '0'..'9' }) return 0
            return value.toInt()
        }

        fun valid() = batches() in 1..MAX

        fun refresh(pending: Boolean) {
            val count = batches()
            input.isEnabled = !pending
            input.textColor = if (count in 1..MAX) SkillGuiTokens.TEXT_PRIMARY else SkillGuiTokens.SEMANTIC_WARN
            minus.isEnabled = !pending && count > 1
            plus.isEnabled = !pending && count < MAX
            minus.alpha = if (minus.isEnabled) 1f else 0.34f
            plus.alpha = if (plus.isEnabled) 1f else 0.34f
        }

        private fun step(delta: Int) {
            input.text = (batches() + delta).coerceIn(1, MAX).toString()
        }

        companion object {
            const val WIDTH = 102
            private const val MAX = DarkmatterShaping.MAX_BATCHES
        }
    }

    companion object {
        private const val MODIFIER_TOOLTIP_MAX_WIDTH = 180
        private const val MODIFIER_TOOLTIP_SCREEN_MARGIN = 24
        private val ACCENT = AddonResources.ACCENT_DARKMATTER

        @JvmStatic
        fun computeLayout(screenW: Int, screenH: Int): LayoutMetrics {
            val bounds = SkillPanelScaffold.standardPanelBounds(screenW, screenH, 444, 232, 244, 168)
            val panelW = bounds.width
            val panelH = bounds.height
            val pad = if (panelW < 300) 6 else 10
            val sepGap = if (panelW < 300) 7 else 14
            val usableW = Math.max(96, panelW - pad * 2 - sepGap * 2)
            val minLeft = (usableW / 4).coerceIn(36, 54)
            val preferredLeftWidth = usableW * 23 / 100
            val leftColW = preferredLeftWidth.coerceIn(minLeft, Math.min(96, usableW - 60))
            val remW = Math.max(40, usableW - leftColW)
            val midColW = Math.max(20, remW * 51 / 100)
            val rightColW = Math.max(20, remW - midColW)
            val leftSepX = pad + leftColW + sepGap / 2
            val midColX = pad + leftColW + sepGap
            val rightSepX = midColX + midColW + sepGap / 2
            val rightColX = midColX + midColW + sepGap

            val footerTop = Math.max(90, panelH - 28)
            val bodyTop = 29
            val listTop = 41
            val bodyBottom = Math.max(listTop + 24, footerTop - 3)
            val listHeight = Math.max(24, bodyBottom - listTop)
            val shapeBtnW = Math.max(24, leftColW - 6)
            val modRowW = Math.max(40, rightColW - 6)

            val paramsY = listTop + 61
            val paramsHeight = Math.max(10, bodyBottom - paramsY)
            val blockHardnessY = listTop + 15
            val blockResistanceY = listTop + 41
            val blockCostY = Math.min(bodyBottom - 10, listTop + 67)
            val liquidCostY = listTop + 18
            val liquidParamsY = listTop + 32
            val liquidParamsHeight = Math.max(10, bodyBottom - liquidParamsY)
            return LayoutMetrics(
                panelW, panelH, pad, leftColW, leftSepX, midColX, midColW,
                rightSepX, rightColX, rightColW, bodyTop, listTop, bodyBottom,
                footerTop, listHeight, shapeBtnW, modRowW, paramsY, paramsHeight,
                blockHardnessY, blockResistanceY, blockCostY, liquidCostY,
                liquidParamsY, liquidParamsHeight
            )
        }

        @JvmStatic
        fun parseBlockNumber(text: String, minimum: Float, maximum: Float): Float? {
            val value = text.trim().replace(',', '.').toFloatOrNull() ?: return null
            return value.takeIf { it.isFinite() && it >= minimum && it <= maximum }
        }

        @JvmStatic
        fun modifierTooltipTextWidth(screenWidth: Int): Int {
            return (screenWidth - MODIFIER_TOOLTIP_SCREEN_MARGIN).coerceIn(1, MODIFIER_TOOLTIP_MAX_WIDTH)
        }

        private fun milestone(): Int {
            return if (ABILITIES.clientPolicy()
                    .enabled()
            ) AbilitySystemClient.getSkillProficiencyMilestone(AddonSkills.DARKMATTER_SHAPING.get()) else 0
        }

        @JvmStatic
        fun formatCost(cost: Float): String {
            val value = String.format(Locale.ROOT, "%.2f", cost)
            return value.trimEnd('0').trimEnd('.')
        }

        private fun setGroupVisible(widgets: List<Widget>, visible: Boolean) {
            for (widget in widgets) {
                widget.visibility = if (visible) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
                widget.isEnabled = visible
            }
        }

        private fun decimal(value: Float): String = String.format(Locale.ROOT, "%.1f", value)

        private fun currentAbilityLevel(): Int = DarkmatterClientState.level().coerceIn(1, 5)

        @JvmStatic
        @JvmOverloads
        fun textButton(text: String, width: Int, height: Int, primary: Boolean = false) = ButtonWidget().apply {
            lp {
                size(width.toFloat(), height.toFloat())
            }

            background = SkillGuiTokens.planeDrawable(false, primary, false)

            caption(text)
        }
    }
}
