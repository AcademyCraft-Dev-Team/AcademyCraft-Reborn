package org.academy.addon.client.gui.screen

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.client.resources.language.I18n
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import org.academy.addon.client.AddonResources
import org.academy.addon.common.darkmatter.DarkmatterCreatureModuleType
import org.academy.addon.common.darkmatter.DarkmatterCreatureRegistries
import org.academy.addon.common.darkmatter.creature.DarkmatterCreatureBlueprint
import org.academy.addon.common.darkmatter.skills.lv4.DarkmatterCreation
import org.academy.addon.common.world.entity.ability.DarkmatterBeetle
import org.academy.addon.registry.AddonEntityTypes
import org.academy.api.client.gui.chrome.SkillGuiTokens
import org.academy.api.client.gui.chrome.SkillPanelScaffold
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.screen.UiScreen
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.SeekBarWidget
import org.academy.api.client.gui.widget.TextInputWidget
import org.misaka.MisakaNetworkClient
import java.util.function.Consumer

class DarkmatterCreationScreen : UiScreen(Component.translatable("screen.academy.darkmatter_creation.title")) {
    private var snapshot = latest ?: DarkmatterCreation.EditorSnapshotPacket(
        0, 4, 0, List(4) { DarkmatterCreatureBlueprint.defaultFor(it, 4) }, emptyList()
    )
    private var selectedSlot = snapshot.selectedSlot
    private var editing = blueprint(selectedSlot)
    private var tab = Tab.BLUEPRINT
    private var dirty = false
    private var rosterPage = 0
    private var widgetCounter = 0
    private var nameBox: TextInputWidget? = null
    private var previewEntity: DarkmatterBeetle? = null
    private var panelWidth = PANEL_W
    private var panelHeight = PANEL_H
    private var panelX = 0
    private var panelY = 0
    private var compact = false
    private var summonStatus: String? = null
    private val moduleHoverTargets = ArrayList<ModuleHoverTarget>()

    private fun applySnapshot(packet: DarkmatterCreation.EditorSnapshotPacket) {
        snapshot = packet
        if (!dirty) {
            selectedSlot = packet.selectedSlot
            editing = blueprint(selectedSlot)
            rebuild()
        } else if (tab == Tab.SUMMONED) {
            rebuild()
        }
    }

    private fun rebuild() {
        clearWidgets()
        init()
    }

    override fun onInit() {
        widgetCounter = 0
        moduleHoverTargets.clear()
        nameBox = null
        val bounds = SkillPanelScaffold.standardPanelBounds(width, height, PANEL_W, PANEL_H, 296, 212)
        panelWidth = bounds.width
        panelHeight = bounds.height
        panelX = bounds.x
        panelY = bounds.y
        compact = panelWidth < 460 || panelHeight < 268

        root.apply {
            darkmatterPanel("darkmatter_creation", panelWidth, panelHeight) {
                buildHeader()

                when (tab) {
                    Tab.BLUEPRINT -> buildBlueprintTab()
                    Tab.PARTS -> buildPartsTab()
                    Tab.PHASE -> buildPhaseTab()
                    Tab.MODULES -> buildModulesTab()
                    Tab.SUMMONED -> buildSummonedTab()
                }

                if (tab != Tab.SUMMONED) buildActions()
            }
        }
    }

    private fun FrameLayoutWidget.buildHeader() {
        val inset = SkillGuiTokens.INSET_STANDARD

        addRule(8, 7, 2, 10, ACCENT)

        addRule(inset, 28, panelWidth - 2 * inset, 1, SkillGuiTokens.DIVIDER_STRONG)

        addRule(10, 56, panelWidth - 20, 1, SkillGuiTokens.DIVIDER_INNER)

        addRule(inset, panelHeight - 33, panelWidth - 2 * inset, 1, SkillGuiTokens.DIVIDER_INNER)

        label(tr("screen.academy.darkmatter_creation.title"), 14, 6).apply {
            textSize = SkillGuiTokens.FONT_TITLE
            textColor = SkillGuiTokens.TEXT_PRIMARY
        }

        val slotW = if (panelWidth < 380) 22 else 32
        val slotStep = slotW + SkillGuiTokens.GAP_STANDARD
        val slotsStartX = panelWidth - 10 - slotStep * 4 + SkillGuiTokens.GAP_STANDARD
        for (slot in 0 until 4) {
            addButton(
                slotsStartX + slot * slotStep,
                5,
                slotW,
                AddonResources.ui.darkmatter_creation.slot_button_height.toInt(),
                (slot + 1).toString(),
                { selectSlot(slot) },
                slot == selectedSlot,
                false,
                false
            )
        }

        val tabs = Tab.entries
        val tabGap = AddonResources.ui.darkmatter_creation.tab_gap.toInt()
        val tabWidth = (panelWidth - 20 - tabGap * (tabs.size - 1)) / tabs.size
        for (i in tabs.indices) {
            val value = tabs[i]
            addButton(
                10 + i * (tabWidth + tabGap), 33, tabWidth, 18,
                Component.translatable(value.key).string, {
                    commitName()
                    tab = value
                    rebuild()
                }, tab == value, false, false
            )
        }
    }

    private fun FrameLayoutWidget.buildActions() {
        val saveW = if (panelWidth < 360) 78 else AddonResources.ui.darkmatter_creation.save_button_width.toInt()
        val summonW =
            if (panelWidth < 360) 86 else AddonResources.ui.darkmatter_creation.summon_button_width.toInt()
        addButton(
            panelWidth - 10 - saveW - summonW - 6, panelHeight - 26, saveW, 19,
            tr("screen.academy.darkmatter_creation.save"), this@DarkmatterCreationScreen::save, false, false, false
        )

        addButton(
            panelWidth - 10 - summonW,
            panelHeight - 26,
            summonW,
            19,
            tr("screen.academy.darkmatter_creation.summon"),
            this@DarkmatterCreationScreen::saveAndSummon,
            false,
            false,
            true
        )
    }

    override fun extractRenderState(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        a: Float
    ) {
        super.extractRenderState(graphics, mouseX, mouseY, a)
        extractCreaturePreview(graphics, mouseX, mouseY)
        extractModuleTooltip(graphics, mouseX, mouseY)
    }

    private fun extractCreaturePreview(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        if (compact || tab == Tab.MODULES || tab == Tab.SUMMONED) return
        val level = minecraft.level ?: return
        val preview = previewEntity?.takeIf { it.level() === level }
            ?: DarkmatterBeetle(AddonEntityTypes.DARKMATTER_BEETLE.get(), level).also {
                it.id = Int.MIN_VALUE + 1
                previewEntity = it
            }
        preview.applyBlueprint(editing, selectedSlot, snapshot.abilityLevel, 0, false)
        InventoryScreen.extractEntityInInventoryFollowsMouse(
            graphics,
            panelX + panelWidth - 184, panelY + 66,
            panelX + panelWidth - 18, panelY + panelHeight - 42,
            62, 0.0f, mouseX.toFloat(), mouseY.toFloat(), preview
        )
    }

    private fun extractModuleTooltip(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        if (tab != Tab.MODULES) return
        for (target in moduleHoverTargets) {
            if (mouseX < panelX + target.x || mouseX >= panelX + target.x + target.width ||
                mouseY < panelY + target.y || mouseY >= panelY + target.y + target.height
            ) {
                continue
            }
            graphics.setComponentTooltipForNextFrame(
                font, listOf(
                    Component.literal(moduleName(target.module)),
                    Component.literal(moduleDescription(target.module))
                        .withColor(AddonResources.ui.darkmatter_creation.tooltip_description)
                ), mouseX, mouseY
            )
            return
        }
    }

    private fun FrameLayoutWidget.buildBlueprintTab() {
        val marginX = if (compact) 14 else 26
        val contentW = Math.max(120, if (compact) panelWidth - marginX * 2 else 238)
        val bodyTop = 62
        val bodyBottom = panelHeight - 36
        val inputY = if (compact) bodyTop + 4 else 82
        nameBox = textBox(32, "name") {
            lp {
                at(marginX, inputY, contentW, SkillGuiTokens.CONTROL_HEIGHT)
                paddingLeft(5f)
            }

            text = editing.name()
            hint = tr("screen.academy.darkmatter_creation.name")
            background = SkillGuiTokens.inputDrawable()
            textSize = SkillGuiTokens.FONT_BODY
            gravity = Gravity.CENTER_LEFT

            setClearWhenEnter(false)
            setWhenEnter { commitName() }
            setOnFocusLost { commitName() }
        }

        val investmentY = if (compact) inputY + 24 else 124
        val stepBtnW = if (compact) (contentW / 4).coerceIn(44, 60) else 76
        val plusX = if (compact) marginX + contentW - stepBtnW else 188
        val invLabelX = marginX + stepBtnW + 6
        addButton(
            marginX, investmentY, stepBtnW, SkillGuiTokens.CONTROL_HEIGHT,
            "− 5 MP", { changeInvestment(-5) }, false, false
        )

        addButton(
            plusX, investmentY, stepBtnW, SkillGuiTokens.CONTROL_HEIGHT,
            "+ 5 MP", { changeInvestment(5) }, false, false
        )

        addLabel(
            "screen.academy.darkmatter_creation.investment", invLabelX, investmentY + 5,
            "  " + editing.investment() + " MP"
        )
        val strength = editing.effectiveInvestment(0) / 5.0
        val lineStep = if (compact) ((bodyBottom - (investmentY + 24)) / 3).coerceIn(12, 18) else 21
        val statsY = if (compact) investmentY + 24 else 170
        label(
            fit(
                tr(
                    "screen.academy.darkmatter_creation.stats",
                    String.format("%.0f", 8 + 2 * strength),
                    String.format("%.1f", 2 + .4 * strength),
                    String.format("%.1f", minOf(20.0, 0.5 * strength)),
                    String.format("%.3f", .20 + .004 * strength)
                ), contentW
            ),
            marginX, statsY
        )

        label(
            fit(
                tr(
                    "screen.academy.darkmatter_creation.module_usage",
                    editing.moduleCost(), editing.moduleBudget()
                ), contentW
            ),
            marginX, statsY + lineStep
        )
        val errors = editing.validate(snapshot.abilityLevel)
        label(
            fit(
                summonStatus ?: if (errors.isEmpty()) tr("screen.academy.darkmatter_creation.valid") else tr(
                    "screen.academy.darkmatter_creation.invalid",
                    errors.joinToString(", ", transform = ::validationError)
                ),
                if (compact) contentW else 306
            ),
            marginX, Math.min(bodyBottom - 12, statsY + lineStep * 2)
        )
    }

    private fun FrameLayoutWidget.buildPartsTab() {
        val startX = if (compact) 14 else 24
        val bodyBottom = panelHeight - 36
        val firstY = if (compact) 64 else 78
        val gap = if (compact) ((bodyBottom - firstY) / 4).coerceIn(18, 28) else 35
        val btnH = if (compact) (gap - 3).coerceIn(16, 24) else 24
        addCycleButton(
            startX, firstY, btnH, "screen.academy.darkmatter_creation.part.head",
            editing.head(), HEADS
        ) { value ->
            replaceParts(
                value, editing.torso(), editing.limbs(), editing.additional()
            )
        }

        addCycleButton(
            startX, firstY + gap, btnH, "screen.academy.darkmatter_creation.part.torso",
            editing.torso(), TORSOS
        ) { value ->
            replaceParts(
                editing.head(), value, editing.limbs(), editing.additional()
            )
        }

        addCycleButton(
            startX, firstY + gap * 2, btnH, "screen.academy.darkmatter_creation.part.limbs",
            editing.limbs(), LIMBS
        ) { value ->
            replaceParts(
                editing.head(), editing.torso(), value, editing.additional()
            )
        }

        addCycleButton(
            startX, firstY + gap * 3, btnH, "screen.academy.darkmatter_creation.part.additional",
            editing.additional(), ADDITIONAL
        ) { value -> replaceParts(editing.head(), editing.torso(), editing.limbs(), value) }
    }

    private fun FrameLayoutWidget.buildPhaseTab() {
        val startX = if (compact) 14 else 24
        val bodyBottom = panelHeight - 48
        val firstY = if (compact) 63 else 75
        val gap = if (compact) ((bodyBottom - firstY) / 4).coerceIn(18, 31) else 40
        addPhaseSlider(
            startX, firstY, tr("screen.academy.darkmatter_creation.part.head"),
            editing.headAlpha(), 0
        )

        addPhaseSlider(
            startX, firstY + gap, tr("screen.academy.darkmatter_creation.part.torso"),
            editing.torsoAlpha(), 1
        )

        addPhaseSlider(
            startX, firstY + gap * 2, tr("screen.academy.darkmatter_creation.part.limbs"),
            editing.limbsAlpha(), 2
        )

        addPhaseSlider(
            startX, firstY + gap * 3,
            tr("screen.academy.darkmatter_creation.part.additional"),
            editing.additionalAlpha(), 3
        )

        label(
            tr(
                "screen.academy.darkmatter_creation.phase_pool",
                snapshot.abilityLevel * 50
            ), startX, Math.min(panelHeight - 46, firstY + gap * 4)
        )
    }

    private fun FrameLayoutWidget.buildModulesTab() {
        val marginX = if (compact) 14 else 24
        val columns = if (compact) 3 else 2
        val columnWidth = Math.max(48, (panelWidth - marginX * 2 - (columns - 1) * 6) / columns)
        val bodyBottom = panelHeight - 48
        val startY = if (compact) 64 else 73
        val rowGap = if (compact) ((bodyBottom - startY) / 3).coerceIn(19, 28) else 35
        val btnH = if (compact) (rowGap - 3).coerceIn(16, 21) else 21
        for (i in MODULES.indices) {
            val module = MODULES[i]
            val enabled = editing.modules().contains(module)
            val x = marginX + (i % columns) * (columnWidth + 6)
            val y = startY + (i / columns) * rowGap
            addButton(
                x, y, columnWidth, btnH,
                fit(
                    tr(
                        "screen.academy.darkmatter_creation.module_entry",
                        moduleName(module), moduleCost(module)
                    ), columnWidth - 8
                ),
                { toggleModule(module) }, enabled, false
            )
            moduleHoverTargets.add(ModuleHoverTarget(x, y, columnWidth, btnH, module))
        }

        label(
            tr(
                "screen.academy.darkmatter_creation.module_budget",
                editing.moduleCost(), editing.moduleBudget()
            ),
            marginX, if (compact) panelHeight - 46 else 222
        )
    }

    private fun FrameLayoutWidget.buildSummonedTab() {
        val roster = snapshot.roster
        val marginX = if (compact) 14 else 24
        val dismantleW = (panelWidth / 4).coerceIn(54, 82)
        val rowsPerPage = if (compact) ((panelHeight - 104) / 30).coerceIn(1, 4) else 6
        val from = Math.min(roster.size, rosterPage * rowsPerPage)
        val to = Math.min(roster.size, from + rowsPerPage)
        if (roster.isEmpty()) addLabel("screen.academy.darkmatter_creation.empty", marginX, 82, "")
        for (i in from until to) {
            val entry = roster[i]
            val rowY = 66 + (i - from) * 30
            addRule(
                marginX, rowY + 24, panelWidth - marginX * 2, 1,
                AddonResources.ui.darkmatter_creation.divider
            )
            val dimension = dimensionName(entry.dimension())
            val position = if (entry.loaded()) (if (entry.distance() < 0) dimension else tr(
                "screen.academy.darkmatter_creation.roster.distance",
                String.format("%.1f", entry.distance())
            )) else tr("screen.academy.darkmatter_creation.roster.unloaded", dimension)
            val rowText = tr(
                "screen.academy.darkmatter_creation.roster.row",
                entry.name(), Math.round(entry.health()), Math.round(entry.maxHealth()),
                position, entry.investment(), entry.slot() + 1
            )
            label(
                font.plainSubstrByWidth(rowText, Math.max(32, panelWidth - marginX * 2 - dismantleW - 8)),
                marginX,
                rowY + 6
            )
            addButton(
                panelWidth - marginX - dismantleW, rowY, dismantleW, 20,
                tr("screen.academy.darkmatter_creation.dismantle"),
                {
                    MisakaNetworkClient.send(
                        DarkmatterCreation.DismantlePacket(false, entry.uuid())
                    )
                },
                false, true
            )
        }

        val controlsY = panelHeight - 28
        addButton(marginX, controlsY, 26, 18, "<", {
            rosterPage = Math.max(0, rosterPage - 1)
            rebuild()
        }, false, false)
        addButton(marginX + 30, controlsY, 26, 18, ">", {
            rosterPage = ((roster.size - 1) / rowsPerPage).coerceIn(0, rosterPage + 1)
            rebuild()
        }, false, false)
        val dismantleAllW = (panelWidth - marginX * 2 - 64).coerceIn(76, 132)
        addButton(
            panelWidth - marginX - dismantleAllW, controlsY, dismantleAllW, 18,
            tr("screen.academy.darkmatter_creation.dismantle_all"),
            { MisakaNetworkClient.send(DarkmatterCreation.DismantlePacket(true, null)) },
            false, true
        )
    }

    private fun FrameLayoutWidget.addCycleButton(
        x: Int,
        y: Int,
        height: Int,
        labelKey: String,
        current: String,
        values: Array<String>,
        setter: Consumer<String>
    ) {
        addButton(
            x, y, if (compact) panelWidth - x * 2 else 300, height,
            tr(labelKey) + "  ·  " + partName(current), {
                setter.accept(values[(indexOf(values, current) + 1) % values.size])
                dirty = true
                rebuild()
            }, false, false
        )
        if (!compact) {
            label(fit(partDescription(current), 292), x + 4, y + 25)
        }
    }

    private fun FrameLayoutWidget.addPhaseSlider(x: Int, y: Int, text: String, alpha: Int, part: Int) {
        val total = Math.max(1, snapshot.abilityLevel * 50)
        val label = label(phaseLabel(text, alpha, total), x, y)
        val sliderWidth = if (compact) panelWidth - x * 2 else 300

        seekBar("phase_" + widgetCounter++) {
            lp {
                at(x, y + 11, sliderWidth, 7)
            }

            setMin(0f)
            setMax(total.toFloat())
            setBarColors(SkillGuiTokens.SLIDER_TRACK, SkillGuiTokens.SLIDER_FILL)
            setProgress(alpha.toFloat())

            setOnSeekBarChangeListener(object : SeekBarWidget.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBarWidget, progress: Float, fromUser: Boolean) {
                    if (!fromUser) return
                    val points = Math.round(progress)
                    label.text = phaseLabel(text, points, total)
                    updatePartPhase(part, points)
                }

                override fun onStartTrackingTouch(seekBar: SeekBarWidget) {}

                override fun onStopTrackingTouch(seekBar: SeekBarWidget) {}
            })
        }
    }

    private fun updatePartPhase(part: Int, points: Int) {
        editing = when (part) {
            0 -> copy(
                editing.head(), editing.torso(), editing.limbs(), editing.additional(),
                points, editing.torsoAlpha(), editing.limbsAlpha(), editing.additionalAlpha(), editing.modules()
            )

            1 -> copy(
                editing.head(), editing.torso(), editing.limbs(), editing.additional(),
                editing.headAlpha(), points, editing.limbsAlpha(), editing.additionalAlpha(), editing.modules()
            )

            2 -> copy(
                editing.head(), editing.torso(), editing.limbs(), editing.additional(),
                editing.headAlpha(), editing.torsoAlpha(), points, editing.additionalAlpha(), editing.modules()
            )

            else -> copy(
                editing.head(), editing.torso(), editing.limbs(), editing.additional(),
                editing.headAlpha(), editing.torsoAlpha(), editing.limbsAlpha(), points, editing.modules()
            )
        }
        dirty = true
    }

    private fun FrameLayoutWidget.addButton(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        text: String,
        action: Runnable,
        selected: Boolean,
        danger: Boolean,
        primary: Boolean = false
    ) {
        button("button_" + widgetCounter++) {
            lp {
                at(x, y, width, height)
            }

            background = SkillGuiTokens.planeDrawable(selected, primary, danger)
            isSelected = selected

            onClick { action.run() }

            if (selected) {
                fill(ACCENT, "rail") {
                    lp {
                        size(2f, height.toFloat())
                        gravity(Gravity.CENTER_LEFT)
                    }
                }
            }

            caption(text)
        }
    }

    private fun FrameLayoutWidget.addRule(x: Int, y: Int, width: Int, height: Int, color: Int) {
        fill(color, "rule_" + widgetCounter++) {
            lp {
                at(x, y, width, height)
            }
        }
    }

    private fun FrameLayoutWidget.label(value: String, x: Int, y: Int) = text(value, "label_" + widgetCounter++) {
        lp {
            gravity(Gravity.TOP_LEFT)
            margin(x.toFloat(), y.toFloat(), 0f, 0f)
        }

        textSize = 8f
    }

    private fun FrameLayoutWidget.addLabel(key: String, x: Int, y: Int, suffix: String) {
        label(tr(key) + suffix, x, y)
    }

    private fun fit(value: String, width: Int): String = font.plainSubstrByWidth(value, Math.max(1, width))

    private fun validationError(error: String): String {
        if (error.startsWith("module_budget:")) {
            val values = error.substring("module_budget:".length).split("/", limit = 2)
            return tr(
                "screen.academy.darkmatter_creation.error.module_budget",
                if (values.size > 0) values[0] else "?", if (values.size > 1) values[1] else "?"
            )
        }
        if (error.startsWith("module:")) {
            return tr(
                "screen.academy.darkmatter_creation.error.module",
                moduleName(error.substring("module:".length))
            )
        }
        val key = "screen.academy.darkmatter_creation.error." + error
        return localizedOrFallback(key, error)
    }

    private fun selectSlot(slot: Int) {
        commitName()
        selectedSlot = slot.coerceIn(0, 3)
        editing = blueprint(selectedSlot)
        dirty = false
        summonStatus = null
        rebuild()
    }

    private fun blueprint(slot: Int): DarkmatterCreatureBlueprint {
        if (snapshot.blueprints.size > slot) return snapshot.blueprints[slot].copy()
        return DarkmatterCreatureBlueprint.defaultFor(slot, snapshot.abilityLevel)
    }

    private fun commitName() {
        val nameBox = nameBox ?: return
        if (nameBox.text != editing.name()) {
            editing = DarkmatterCreatureBlueprint(
                nameBox.text, editing.investment(),
                editing.head(), editing.torso(), editing.limbs(), editing.additional(),
                editing.headAlpha(), editing.torsoAlpha(), editing.limbsAlpha(),
                editing.additionalAlpha(), editing.modules()
            )
            dirty = true
        }
    }

    private fun changeInvestment(delta: Int) {
        commitName()
        val value = (editing.investment() + delta).coerceIn(5, snapshot.abilityLevel * 25)
        editing = DarkmatterCreatureBlueprint(
            editing.name(), value, editing.head(),
            editing.torso(), editing.limbs(), editing.additional(), editing.headAlpha(),
            editing.torsoAlpha(), editing.limbsAlpha(), editing.additionalAlpha(), editing.modules()
        )
        dirty = true
        summonStatus = null
        rebuild()
    }

    private fun replaceParts(head: String, torso: String, limbs: String, additional: String) {
        editing = copy(
            head, torso, limbs, additional, editing.headAlpha(), editing.torsoAlpha(),
            editing.limbsAlpha(), editing.additionalAlpha(), editing.modules()
        )
    }

    private fun toggleModule(module: String) {
        val values = ArrayList(editing.modules())
        if (!values.remove(module)) values.add(module)
        editing = copy(
            editing.head(), editing.torso(), editing.limbs(), editing.additional(),
            editing.headAlpha(), editing.torsoAlpha(), editing.limbsAlpha(),
            editing.additionalAlpha(), values
        )
        dirty = true
        rebuild()
    }

    private fun copy(
        head: String,
        torso: String,
        limbs: String,
        additional: String,
        headA: Int,
        torsoA: Int,
        limbsA: Int,
        additionalA: Int,
        modules: List<String>
    ): DarkmatterCreatureBlueprint {
        return DarkmatterCreatureBlueprint(
            editing.name(), editing.investment(), head, torso,
            limbs, additional, headA, torsoA, limbsA, additionalA, modules
        )
    }

    private fun save() {
        commitName()
        if (editing.validate(snapshot.abilityLevel).isNotEmpty()) return
        MisakaNetworkClient.send(DarkmatterCreation.SaveBlueprintPacket(selectedSlot, editing))
        dirty = false
    }

    private fun saveAndSummon() {
        commitName()
        if (editing.validate(snapshot.abilityLevel).isNotEmpty()) return
        MisakaNetworkClient.send(DarkmatterCreation.SummonPacket(selectedSlot, editing))
        summonStatus = tr("screen.academy.darkmatter_creation.status.waiting")
        dirty = false
        rebuild()
    }

    private data class ModuleHoverTarget(val x: Int, val y: Int, val width: Int, val height: Int, val module: String)

    private enum class Tab(val key: String) {
        BLUEPRINT("screen.academy.darkmatter_creation.tab.blueprint"),
        PARTS("screen.academy.darkmatter_creation.tab.parts"),
        PHASE("screen.academy.darkmatter_creation.tab.phase"),
        MODULES("screen.academy.darkmatter_creation.tab.modules"),
        SUMMONED("screen.academy.darkmatter_creation.tab.summoned")
    }

    companion object {
        private val PANEL_W = AddonResources.ui.darkmatter_creation.panel_width.toInt()
        private const val PANEL_H = 310
        private const val ACCENT = 0xFF8E99F3.toInt()
        private val HEADS = arrayOf(
            DarkmatterCreatureRegistries.HEAD_JAW.toString(),
            DarkmatterCreatureRegistries.HEAD_CANNON.toString(),
            DarkmatterCreatureRegistries.HEAD_HOMING.toString()
        )
        private val TORSOS = arrayOf(
            DarkmatterCreatureRegistries.TORSO_WALK.toString(),
            DarkmatterCreatureRegistries.TORSO_FLY.toString(),
            DarkmatterCreatureRegistries.TORSO_SWIM.toString()
        )
        private val LIMBS = arrayOf(
            DarkmatterCreatureRegistries.LIMBS_GUARD.toString(),
            DarkmatterCreatureRegistries.LIMBS_MINER.toString(),
            DarkmatterCreatureRegistries.LIMBS_CARRIER.toString()
        )
        private val ADDITIONAL = arrayOf(
            DarkmatterCreatureRegistries.ADDITIONAL_NONE.toString(),
            DarkmatterCreatureRegistries.ADDITIONAL_CARAPACE.toString(),
            DarkmatterCreatureRegistries.ADDITIONAL_SENSOR.toString(),
            DarkmatterCreatureRegistries.ADDITIONAL_WEAPON.toString()
        )
        private val MODULES = arrayOf(
            DarkmatterCreatureRegistries.MODULE_GUARD.toString(),
            DarkmatterCreatureRegistries.MODULE_FOCUS.toString(),
            DarkmatterCreatureRegistries.MODULE_PICKUP.toString(),
            DarkmatterCreatureRegistries.MODULE_EXCAVATION.toString(),
            DarkmatterCreatureRegistries.MODULE_SCOUT.toString(),
            DarkmatterCreatureRegistries.MODULE_SELF_REPAIR.toString(),
            DarkmatterCreatureRegistries.MODULE_FORMATION.toString()
        )
        private var latest: DarkmatterCreation.EditorSnapshotPacket? = null

        @JvmStatic
        fun acceptSnapshot(packet: DarkmatterCreation.EditorSnapshotPacket) {
            latest = packet
            Minecraft.getInstance().execute {
                val screen = Minecraft.getInstance().gui.screen()
                if (screen is DarkmatterCreationScreen) {
                    screen.applySnapshot(packet)
                }
            }
        }

        @JvmStatic
        fun acceptRosterDelta(packet: DarkmatterCreation.RosterDeltaPacket) {
            Minecraft.getInstance().execute {
                val current = latest
                if (current == null || packet.baseRevision != current.revision ||
                    packet.revision <= packet.baseRevision
                ) {
                    MisakaNetworkClient.send(DarkmatterCreation.EditorRequestPacket.INSTANCE)
                    return@execute
                }
                val next = DarkmatterCreation.EditorSnapshotPacket(
                    packet.revision,
                    current.abilityLevel, current.selectedSlot, current.blueprints, packet.roster
                )
                latest = next
                val screen = Minecraft.getInstance().gui.screen()
                if (screen is DarkmatterCreationScreen) {
                    screen.applySnapshot(next)
                }
            }
        }

        @JvmStatic
        fun acceptSummonResult(packet: DarkmatterCreation.SummonResultPacket) {
            Minecraft.getInstance().execute {
                val minecraft = Minecraft.getInstance()
                val message = Component.translatable(packet.result.translationKey())
                minecraft.player?.sendOverlayMessage(message)
                val screen = minecraft.gui.screen()
                if (screen is DarkmatterCreationScreen) {
                    screen.summonStatus = message.string
                    if (packet.result == DarkmatterCreation.SummonResult.SUMMONED) {
                        screen.tab = Tab.SUMMONED
                        screen.rosterPage = 0
                    }
                    screen.rebuild()
                }
            }
        }

        private fun phaseLabel(label: String, alpha: Int, total: Int): String {
            val alphaPercent = Math.round(alpha * 100.0f / total)
            return tr(
                "screen.academy.darkmatter_creation.phase_value",
                label, alphaPercent, 100 - alphaPercent
            )
        }

        private fun tr(key: String): String = Component.translatable(key).string

        private fun tr(key: String, vararg arguments: Any): String = Component.translatable(key, *arguments).string

        private fun partName(raw: String): String {
            val id = Identifier.tryParse(raw)
            if (id == null) return shortId(raw)
            return DarkmatterCreatureRegistries.part(id)
                .map { type -> localizedOrFallback(type.translationKey(), shortId(raw)) }.orElseGet { shortId(raw) }
        }

        private fun partDescription(raw: String): String {
            val id = Identifier.tryParse(raw)
            if (id == null) return tr("screen.academy.darkmatter_creation.missing_part", shortId(raw))
            return DarkmatterCreatureRegistries.part(id).map { type ->
                localizedOrFallback(
                    type.descriptionTranslationKey(),
                    tr("screen.academy.darkmatter_creation.missing_description")
                )
            }.orElseGet { tr("screen.academy.darkmatter_creation.missing_part", shortId(raw)) }
        }

        private fun moduleName(raw: String): String {
            val id = Identifier.tryParse(raw)
            if (id == null) return shortId(raw)
            return DarkmatterCreatureRegistries.module(id)
                .map { type -> localizedOrFallback(type.translationKey(), shortId(raw)) }.orElseGet { shortId(raw) }
        }

        private fun moduleDescription(raw: String): String {
            val id = Identifier.tryParse(raw)
            if (id == null) return tr("screen.academy.darkmatter_creation.missing_part", shortId(raw))
            return DarkmatterCreatureRegistries.module(id).map { type ->
                localizedOrFallback(
                    type.descriptionTranslationKey(),
                    tr("screen.academy.darkmatter_creation.missing_description")
                )
            }.orElseGet { tr("screen.academy.darkmatter_creation.error.module", shortId(raw)) }
        }

        private fun moduleCost(raw: String): Int {
            val id = Identifier.tryParse(raw)
            return if (id == null) 0 else DarkmatterCreatureRegistries.module(id)
                .map(DarkmatterCreatureModuleType::budgetCost).orElse(0)
        }

        private fun localizedOrFallback(key: String, fallback: String): String {
            val localized = I18n.get(key)
            return if (localized == key) fallback else localized
        }

        private fun dimensionName(raw: String): String {
            val id = Identifier.tryParse(raw)
            if (id == null) return raw
            return localizedOrFallback("dimension." + id.namespace + "." + id.path, raw)
        }

        private fun indexOf(values: Array<String>, value: String): Int {
            for (i in values.indices) if (values[i] == value) return i
            return 0
        }

        private fun shortId(value: String?): String {
            if (value == null) return "missing"
            val split = value.indexOf(':')
            return if (split >= 0) value.substring(split + 1) else value
        }
    }
}
