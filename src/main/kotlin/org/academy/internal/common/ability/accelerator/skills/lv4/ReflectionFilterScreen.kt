package org.academy.internal.common.ability.accelerator.skills.lv4

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.world.effect.MobEffectCategory
import org.academy.api.client.gui.screen.UiScreen
import org.academy.api.client.gui.util.border
import org.academy.internal.client.gui.OperationGuideOverlay
import org.academy.internal.client.gui.layout.ReflectionFilterLayout
import org.academy.internal.client.gui.layout.ReflectionFilterLayout.ListBounds
import org.academy.internal.client.gui.layout.ReflectionFilterLayout.Rect
import org.academy.internal.client.gui.layout.ReflectionFilterLayout.RulePane
import org.academy.internal.client.gui.layout.buildReflectionFilterLayout
import org.misaka.MisakaNetworkClient
import java.util.Locale

class ReflectionFilterScreen(data: ReflectionFilter.Data) : UiScreen(label("title")) {
    private var data = ReflectionFilter.normalizeData(data.copy())
    private val allEffects = BuiltInRegistries.MOB_EFFECT.mapNotNull { effect ->
        val id = BuiltInRegistries.MOB_EFFECT.getKey(effect) ?: return@mapNotNull null
        EffectEntry(id.toString(), Component.translatable(effect.descriptionId).string, effect.category)
    }.sortedWith(compareBy({ it.name.lowercase(Locale.ROOT) }, { it.id }))
    private val effectsById = allEffects.associateBy(EffectEntry::id)
    private var filteredEffects = allEffects
    private val libraryState = ListState()
    private val ruleStates = RuleList.entries.associateWith { ListState() }
    private var shownList = RuleList.ACCEPT
    private val guide = OperationGuideOverlay()
    private lateinit var layout: ReflectionFilterLayout
    private lateinit var searchBox: EditBox
    private var searchValue = ""

    override fun onInit() {
        guide.reset()
        layout = buildReflectionFilterLayout(width, height)
        root.addChild("reflection_filter_layout", layout.root)
        val frame = layout.search
        searchBox = EditBox(font, frame.x, frame.y, maxOf(1, frame.width), frame.height, label("search")).apply {
            setHint(label("search"))
            setMaxLength(64)
            isBordered = false
            setTextColor(TEXT)
            visible = frame.width > 8 && frame.height >= font.lineHeight
            value = searchValue
            setResponder(::updateSearch)
        }
        addWidget(searchBox)
        clampScrolling()
    }

    private fun updateSearch(value: String) {
        searchValue = value
        val query = value.trim().lowercase(Locale.ROOT)
        filteredEffects = if (query.isEmpty()) allEffects else allEffects.filter {
            it.name.lowercase(Locale.ROOT).contains(query) || it.id.lowercase(Locale.ROOT).contains(query)
        }
        libraryState.scroll = 0
        if (filteredEffects.none { it.id == libraryState.selected }) libraryState.selected = null
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        super.extractRenderState(graphics, mouseX, mouseY, a)
        drawLabel(graphics, layout.title, title, TEXT, centerY = false)
        renderDefaultRule(graphics, mouseX, mouseY)
        fillSection(graphics, layout.librarySection)
        fillSection(graphics, layout.rulesSection)
        drawLabel(graphics, layout.libraryTitle, label("effects"), TEXT)
        drawLabel(graphics, layout.rulesTitle, label("exceptions"), TEXT)

        if (searchBox.visible) {
            val frame = layout.search
            graphics.fill(frame.x, frame.y, frame.right, frame.bottom, if (searchBox.isFocused) INPUT_FOCUSED else INPUT)
            border(graphics, frame.x, frame.y, frame.width, frame.height, if (searchBox.isFocused) TEXT else BORDER_DIM)
            searchBox.extractRenderState(graphics, mouseX, mouseY, a)
        }
        renderRows(graphics, layout.effects, libraryState, filteredEffects, EffectEntry::id, mouseX, mouseY, "no_matches")
        for (list in RuleList.entries) {
            val add = layout.addButtons[list.ordinal]
            val target = ids(list)
            val id = libraryState.selected
            val full = target.size >= ReflectionFilter.MAX_EFFECT_LIST_SIZE
            val enabled = id != null && id !in target && !full
            drawButton(graphics, add, label(list.addKey), mouseX, mouseY, enabled = enabled)
            if (full && add.contains(mouseX.toDouble(), mouseY.toDouble())) {
                graphics.setTooltipForNextFrame(label("list_full", label(list.headingKey)), mouseX, mouseY)
            }
            if (layout.narrow) {
                drawButton(graphics, layout.ruleTabs[list.ordinal], label(list.tabKey), mouseX, mouseY, selected = list == shownList)
            }
            val pane = paneFor(list) ?: continue
            val state = ruleStates.getValue(list)
            if (!layout.narrow) drawLabel(graphics, pane.heading, label(list.headingKey), DIM)
            renderRows(graphics, pane.list, state, target, { it }, mouseX, mouseY, "empty")
            drawLabel(graphics, pane.count, Component.literal("${target.size}/${ReflectionFilter.MAX_EFFECT_LIST_SIZE}"),
                if (full) TEXT else DIM)
            drawButton(graphics, pane.remove, label("remove"), mouseX, mouseY, enabled = state.selected in target)
        }
        guide.render(graphics, font, mouseX, mouseY, layout.panel.right, layout.title.y, label("guide"))
    }

    private fun renderDefaultRule(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        drawLabel(graphics, layout.defaultMode, label("default_mode"), DIM)
        for (mode in ReflectionFilter.Mode.entries) {
            drawButton(graphics, layout.modes[mode.ordinal], label(mode.key()), mouseX, mouseY,
                selected = data.mode == mode)
        }
        val description = layout.modeDescription
        if (description.hasArea) {
            val lines = font.split(label("${data.mode.key()}.desc"), description.width)
            for ((row, line) in lines.take(description.height / font.lineHeight).withIndex()) {
                graphics.text(font, line, description.x, description.y + row * font.lineHeight, DIM, false)
            }
        }
        val protection = data.forcedMovementProtectionValue()
        val protectionKey = if (protection) "forced_movement.on" else "forced_movement.off"
        drawButton(graphics, layout.forcedMovement, label(protectionKey), mouseX, mouseY, selected = protection)
    }

    private fun <T> renderRows(
        graphics: GuiGraphicsExtractor,
        bounds: ListBounds,
        state: ListState,
        items: List<T>,
        idOf: (T) -> String,
        mouseX: Int,
        mouseY: Int,
        emptyKey: String
    ) {
        val viewport = bounds.viewport
        if (!viewport.hasArea) return
        var tooltip: Component? = null
        graphics.enableScissor(viewport.x, viewport.y, viewport.right, viewport.bottom)
        if (items.isEmpty()) {
            drawLabel(graphics, viewport, label(emptyKey), DIM, centered = true, centerY = false)
        }
        for (index in state.scroll until items.size) {
            val row = bounds.row(index - state.scroll) ?: break
            val id = idOf(items[index])
            val effect = effectsById[id]
            val name = effect?.name ?: id
            val selected = id == state.selected
            val hover = row.contains(mouseX.toDouble(), mouseY.toDouble())
            graphics.fill(row.x, row.y, row.right, row.bottom, if (selected || hover) ROW_HOVER else ROW)
            if (selected) graphics.fill(row.x, row.y, row.x + minOf(2, row.width), row.bottom, TEXT)
            val marker = effect?.category?.takeIf { state === libraryState && row.width >= 18 }
            if (marker != null) graphics.fill(row.x + 5, row.y + 7, row.x + 10, row.y + 12, marker.color())
            val inset = if (marker != null) 14 else 5
            val textWidth = (row.width - inset - 3).coerceAtLeast(0)
            graphics.text(font, font.plainSubstrByWidth(name, textWidth), row.x + inset, row.y + 2, TEXT, false)
            graphics.text(font, font.plainSubstrByWidth(id, textWidth), row.x + inset, row.y + 11, DIM, false)
            if (hover && (font.width(name) > textWidth || font.width(id) > textWidth || row.height < 20)) {
                tooltip = Component.literal("$name\n$id")
            }
        }
        graphics.disableScissor()
        tooltip?.let { graphics.setTooltipForNextFrame(it, mouseX, mouseY) }
        drawScrollBar(graphics, bounds.scrollbar, state.scroll, bounds.maxScroll(items.size))
    }

    override fun mouseClicked(e: MouseButtonEvent, isDoubleClick: Boolean): Boolean {
        if (e.button() != 0) return super.mouseClicked(e, isDoubleClick)
        val x = e.x()
        val y = e.y()
        if (searchBox.visible && layout.search.contains(x, y)) return super.mouseClicked(e, isDoubleClick)
        if (focused === searchBox) focused = null

        for (mode in ReflectionFilter.Mode.entries) {
            if (layout.modes[mode.ordinal].contains(x, y)) {
                if (mode != data.mode) {
                    data.rawMode(mode.name)
                    sendUpdate()
                }
                return true
            }
        }
        if (layout.forcedMovement.contains(x, y)) {
            data.forcedMovementProtectionValue(!data.forcedMovementProtectionValue())
            sendUpdate()
            return true
        }
        if (layout.effects.viewport.contains(x, y)) {
            val row = layout.effects.rowAt(x, y)
            if (row != null) filteredEffects.getOrNull(libraryState.scroll + row)?.let { libraryState.selected = it.id }
            return true
        }
        for (list in RuleList.entries) {
            if (layout.addButtons[list.ordinal].contains(x, y)) {
                assignSelectedEffect(list)
                return true
            }
            if (layout.narrow && layout.ruleTabs[list.ordinal].contains(x, y)) {
                shownList = list
                return true
            }
            val pane = paneFor(list) ?: continue
            val ids = ids(list)
            val state = ruleStates.getValue(list)
            if (pane.remove.contains(x, y)) {
                val id = state.selected
                if (id != null && ids.remove(id)) {
                    state.selected = null
                    sendUpdate()
                }
                return true
            }
            if (pane.list.viewport.contains(x, y)) {
                val row = pane.list.rowAt(x, y)
                if (row != null) ids.getOrNull(state.scroll + row)?.let { state.selected = it }
                return true
            }
        }
        return super.mouseClicked(e, isDoubleClick)
    }

    private fun assignSelectedEffect(list: RuleList) {
        val id = libraryState.selected ?: return
        val target = ids(list)
        if (!assignReflectionFilterEffect(target, ids(list.other()), id)) return
        shownList = list
        val state = ruleStates.getValue(list)
        state.selected = id
        paneFor(list)?.let { state.scroll = it.list.maxScroll(target.size) }
        sendUpdate()
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        val step = if (scrollY > 0.0) -1 else if (scrollY < 0.0) 1 else 0
        if (step == 0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        if (layout.effects.viewport.contains(mouseX, mouseY)) {
            libraryState.scroll = (libraryState.scroll + step).coerceIn(0, layout.effects.maxScroll(filteredEffects.size))
            return true
        }
        for (list in RuleList.entries) {
            val bounds = paneFor(list)?.list ?: continue
            if (bounds.viewport.contains(mouseX, mouseY)) {
                val state = ruleStates.getValue(list)
                state.scroll = (state.scroll + step).coerceIn(0, bounds.maxScroll(ids(list).size))
                return true
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    override fun removed() {
        guide.reset()
        super.removed()
    }

    private fun sendUpdate() {
        ReflectionFilter.normalizeData(data)
        reconcileRuleSelections()
        MisakaNetworkClient.send(
            ReflectionFilter.UpdatePacket(
                data.rawMode(), data.mutableWhitelist(), data.mutableBlacklist(), data.forcedMovementProtectionValue()
            )
        )
    }

    fun setData(updated: ReflectionFilter.Data) {
        data = ReflectionFilter.normalizeData(updated.copy())
        reconcileRuleSelections()
    }

    private fun reconcileRuleSelections() {
        for (list in RuleList.entries) {
            val state = ruleStates.getValue(list)
            if (state.selected !in ids(list)) state.selected = null
        }
        if (::layout.isInitialized) clampScrolling()
    }

    private fun clampScrolling() {
        libraryState.scroll = libraryState.scroll.coerceIn(0, layout.effects.maxScroll(filteredEffects.size))
        for (list in RuleList.entries) {
            val bounds = if (layout.narrow) layout.rulePanes.single() else layout.rulePanes[list.ordinal]
            val state = ruleStates.getValue(list)
            state.scroll = state.scroll.coerceIn(0, bounds.list.maxScroll(ids(list).size))
        }
    }

    private fun ids(list: RuleList): MutableList<String> = when (list) {
        RuleList.ACCEPT -> data.mutableWhitelist()
        RuleList.BLOCK -> data.mutableBlacklist()
    }

    private fun paneFor(list: RuleList): RulePane? = when {
        !layout.narrow -> layout.rulePanes[list.ordinal]
        shownList == list -> layout.rulePanes.single()
        else -> null
    }

    private fun drawLabel(
        graphics: GuiGraphicsExtractor,
        rect: Rect,
        value: Component,
        color: Int,
        centered: Boolean = false,
        centerY: Boolean = true
    ) {
        if (rect.width <= 0 || rect.height < font.lineHeight) return
        val maxWidth = if (centered) (rect.width - 6).coerceAtLeast(0) else rect.width
        val text = font.plainSubstrByWidth(value.string, maxWidth)
        val y = rect.y + if (centerY) (rect.height - font.lineHeight) / 2 else 0
        if (centered) graphics.centeredText(font, text, rect.x + rect.width / 2, y, color)
        else graphics.text(font, text, rect.x, y, color, false)
    }

    private fun drawButton(
        graphics: GuiGraphicsExtractor,
        rect: Rect,
        value: Component,
        mouseX: Int,
        mouseY: Int,
        enabled: Boolean = true,
        selected: Boolean = false
    ) {
        if (!rect.hasArea) return
        val hover = enabled && rect.contains(mouseX.toDouble(), mouseY.toDouble())
        val background = when {
            !enabled -> DISABLED_BACKGROUND
            selected -> ROW_HOVER
            hover -> ROW
            else -> CONTROL
        }
        graphics.fill(rect.x, rect.y, rect.right, rect.bottom, background)
        border(graphics, rect.x, rect.y, rect.width, rect.height, if (selected || hover) DIM else BORDER_DIM)
        if (selected && rect.width > 2 && rect.height > 2) {
            graphics.fill(rect.x + 1, rect.y + 1, rect.x + 2, rect.bottom - 1, TEXT)
        }
        drawLabel(graphics, rect, value, if (enabled) TEXT else DISABLED, centered = true)
    }

    private class ListState(var scroll: Int = 0, var selected: String? = null)

    private data class EffectEntry(val id: String, val name: String, val category: MobEffectCategory)

    private enum class RuleList(val tabKey: String, val headingKey: String, val addKey: String) {
        ACCEPT("accept", "accept_list", "add_accept"),
        BLOCK("block", "block_list", "add_block");

        fun other(): RuleList = if (this == ACCEPT) BLOCK else ACCEPT
    }

    private companion object {
        const val SECTION = 0x40000000
        const val CONTROL = 0x28000000
        const val INPUT = 0x5F1F1F1F
        const val INPUT_FOCUSED = 0x5F5A5A5A
        const val ROW = 0x3DFFFFFF
        const val ROW_HOVER = 0x55FFFFFF
        const val BORDER_DIM = 0x60FFFFFF
        const val TEXT = 0xFFFFFFFF.toInt()
        const val DIM = 0xBFFFFFFF.toInt()
        const val DISABLED = 0x55FFFFFF
        const val DISABLED_BACKGROUND = 0x18000000

        fun label(key: String, vararg args: Any): Component =
            Component.translatable("screen.academy.reflection_filter.$key", *args)

        fun ReflectionFilter.Mode.key(): String = when (this) {
            ReflectionFilter.Mode.REFLECT_ALL -> "mode.all"
            ReflectionFilter.Mode.POSITIVE_FILTER -> "mode.positive"
            ReflectionFilter.Mode.NEUTRAL_FILTER -> "mode.neutral"
        }

        fun MobEffectCategory.color(): Int = when (this) {
            MobEffectCategory.BENEFICIAL -> 0xFF25C4FF.toInt()
            MobEffectCategory.HARMFUL -> 0xFFFF6C00.toInt()
            else -> 0xFF7680DE.toInt()
        }

        fun fillSection(graphics: GuiGraphicsExtractor, rect: Rect) {
            if (!rect.hasArea) return
            graphics.fill(rect.x, rect.y, rect.right, rect.bottom, SECTION)
            border(graphics, rect.x, rect.y, rect.width, rect.height, BORDER_DIM)
        }

        fun drawScrollBar(graphics: GuiGraphicsExtractor, rect: Rect, scroll: Int, maxScroll: Int) {
            if (!rect.hasArea || maxScroll <= 0) return
            graphics.fill(rect.x, rect.y, rect.right, rect.bottom, CONTROL)
            val thumbHeight = minOf(rect.height, maxOf(8, rect.height / 4))
            val thumbY = rect.y + (rect.height - thumbHeight) * scroll / maxScroll
            graphics.fill(rect.x, thumbY, rect.right, thumbY + thumbHeight, DIM)
        }
    }
}

internal fun assignReflectionFilterEffect(target: MutableList<String>, other: MutableList<String>, id: String): Boolean {
    if (target.size >= ReflectionFilter.MAX_EFFECT_LIST_SIZE || id in target) return false
    target.add(id)
    other.remove(id)
    return true
}
