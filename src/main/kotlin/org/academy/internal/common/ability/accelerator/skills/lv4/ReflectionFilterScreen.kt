package org.academy.internal.common.ability.accelerator.skills.lv4

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.locale.Language
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.world.effect.MobEffectCategory
import org.academy.api.client.gui.imgui.ImGuiUtilApi
import org.academy.api.client.gui.screen.UiScreen
import org.academy.api.client.gui.util.border
import org.academy.api.server.ability.accelerator.ExternalStatusFilter
import org.academy.internal.client.gui.AcademyGuiFont
import org.academy.internal.client.gui.OperationGuideOverlay
import org.academy.internal.client.gui.layout.ReflectionFilterLayout
import org.academy.internal.client.gui.layout.ReflectionFilterLayout.Body
import org.academy.internal.client.gui.layout.ReflectionFilterLayout.ListBounds
import org.academy.internal.client.gui.layout.ReflectionFilterLayout.Rect
import org.academy.internal.client.gui.layout.ReflectionFilterLayout.RulePane
import org.academy.internal.client.gui.layout.buildReflectionFilterLayout
import org.misaka.MisakaNetworkClient
import java.util.Locale

class ReflectionFilterScreen @JvmOverloads constructor(data: ReflectionFilter.Data, externalFields: List<String> = emptyList()) :
    UiScreen(label("title"), AcademyGuiFont.get()) {
    private var data = ReflectionFilter.normalizeData(data.copy())
    private val registeredEffects = (BuiltInRegistries.MOB_EFFECT.mapNotNull { effect ->
        val id = BuiltInRegistries.MOB_EFFECT.getKey(effect) ?: return@mapNotNull null
        EffectEntry(id.toString(), Component.translatable(effect.descriptionId).string, effect.category, Library.POTION)
    } + ExternalStatusFilter.statuses().filter { !BuiltInRegistries.MOB_EFFECT.keySet().contains(it.id()) }.map {
        EffectEntry(it.id().toString(), Component.translatableWithFallback(it.translationKey(), it.id().toString()).string,
            it.category(), Library.FIELD)
    }).distinctBy { it.id }
    private var allEffects = effectLibrary(externalFields)
    private var effectsById = allEffects.associateBy(EffectEntry::id)
    private var shownLibrary = Library.POTION
    private var filteredEffects = allEffects.filter { it.library == shownLibrary }
    private val libraryState = ListState()
    private val ruleStates = RuleList.entries.associateWith { ListState() }
    private var shownList = RuleList.ACCEPT
    private val guide = OperationGuideOverlay()
    private lateinit var layout: ReflectionFilterLayout
    private lateinit var searchBox: EditBox
    private var searchValue = ""

    private fun effectLibrary(externalFields: List<String>) =
        (registeredEffects + externalFields.map { EffectEntry(it, fieldDisplayName(it), null, Library.FIELD) })
            .distinctBy { it.id }.sortedWith(compareBy({ it.name.lowercase(Locale.ROOT) }, { it.id }))

    private fun fieldDisplayName(key: String): String {
        val id = Identifier.parse(key)
        val field = id.path.substringAfterLast('/')
        val attachment = id.path.removePrefix("attachment/").substringBeforeLast('/').replace('/', '.')
        val language = Language.getInstance()
        val translation = listOf(
            "field.${id.namespace}.$attachment.$field",
            "effect.${id.namespace}.$field"
        ).firstOrNull(language::has)
        return translation?.let(language::getOrDefault) ?: key
    }

    override fun onInit() {
        searchBox = addWidget(EditBox(font, 0, 0, 1, 10, label("search")).apply {
            setHint(label("search"))
            setMaxLength(64)
            isBordered = false
            setTextColor(TEXT)
            setTextShadow(false)
            value = searchValue
            setResponder(::updateSearch)
        })
        repositionElements()
    }

    override fun repositionElements() {
        if (!::searchBox.isInitialized) return
        val guideLabel = if (width < 350) Component.literal("?") else Component.translatable("screen.academy.operation_guide")
        layout = buildReflectionFilterLayout(width, height, font.width(guideLabel) + 20)
        guide.reset()
        val frame = layout.body?.search
        searchBox.visible = frame != null
        searchBox.active = searchBox.visible
        if (frame != null) {
            searchBox.x = frame.x + 4
            searchBox.y = frame.y + (frame.height - font.lineHeight) / 2
            searchBox.width = frame.width - 8
        } else if (focused === searchBox) {
            clearFocus()
        }
        clampScrolling()
    }

    private fun updateSearch(value: String) {
        searchValue = value
        val query = value.trim().lowercase(Locale.ROOT)
        filteredEffects = allEffects.filter {
            it.library == shownLibrary && (query.isEmpty() ||
                it.name.lowercase(Locale.ROOT).contains(query) || it.id.lowercase(Locale.ROOT).contains(query))
        }
        libraryState.scroll = 0
        if (filteredEffects.none { it.id == libraryState.selected }) libraryState.selected = null
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        super.extractRenderState(graphics, mouseX, mouseY, a)
        if (!::layout.isInitialized || layout.panel.height < 48 || layout.title.width <= 0) return
        val panel = layout.panel
        fill(graphics, panel, PANEL)
        fill(graphics, panel.copy(height = 1), TEXT)
        fill(graphics, panel.copy(y = panel.bottom - 1, height = 1), RULE)
        fill(graphics, layout.headerRule, RULE)
        fill(graphics, layout.footerRule, RULE)
        drawLabel(graphics, layout.title, title, TEXT, centerY = false)
        drawButton(graphics, layout.done, Component.translatable("gui.done"), mouseX, mouseY, primary = true)
        val body = layout.body
        if (body == null) {
            if (panel.height >= 76) drawLabel(graphics, layout.title.copy(y = layout.headerRule.bottom + 7), label("small_window"), DIM)
            return
        }

        drawLabel(graphics, body.headerNote, label("header_note"), DIM, alignRight = true, centerY = false)
        drawLabel(graphics, layout.footerNote, label("immediate"), DIM)
        renderDefaultRule(graphics, body, mouseX, mouseY)
        fill(graphics, body.bodyRule, RULE)
        fill(graphics, body.splitRule, RULE)
        for (category in Library.entries) {
            val tab = body.libraryTabs[category.ordinal]
            val name = label(category.key)
            drawButton(graphics, tab, name, mouseX, mouseY, selected = shownLibrary == category, horizontalPadding = 2)
            if (tab.contains(mouseX.toDouble(), mouseY.toDouble()) && font.width(name) > tab.width - 4) {
                graphics.setTooltipForNextFrame(font, name, mouseX, mouseY)
            }
        }
        val frame = body.search
        fill(graphics, frame, if (searchBox.isFocused) HOVER else ROW)
        if (searchBox.isFocused) fill(graphics, frame.copy(y = frame.bottom - 1, height = 1), TEXT)
        searchBox.extractRenderState(graphics, mouseX, mouseY, a)
        renderRows(graphics, body.effects, libraryState, filteredEffects, EffectEntry::id, mouseX, mouseY, "no_matches")
        for (list in RuleList.entries) {
            val add = body.addButtons[list.ordinal]
            val target = ids(list)
            val id = libraryState.selected
            val full = target.size >= ReflectionFilter.MAX_EFFECT_LIST_SIZE
            val enabled = id != null && id !in target && !full
                && (list != RuleList.ACCEPT || effectsById[id]?.category != null)
            val fullLabel = label(list.addKey)
            val addLabel = if (font.width(fullLabel) <= add.width - 6) fullLabel else label(list.shortAddKey)
            drawButton(graphics, add, addLabel, mouseX, mouseY, enabled = enabled, leftAligned = true)
            if (add.contains(mouseX.toDouble(), mouseY.toDouble())) {
                if (full) graphics.setTooltipForNextFrame(font, label("list_full", label(list.headingKey)), mouseX, mouseY)
                else if (addLabel != fullLabel) graphics.setTooltipForNextFrame(font, fullLabel, mouseX, mouseY)
            }
            if (body.narrow) {
                drawButton(
                    graphics, body.ruleTabs[list.ordinal], label(list.headingKey), mouseX, mouseY,
                    selected = list == shownList, horizontalPadding = 1
                )
            }
            val pane = paneFor(body, list) ?: continue
            val state = ruleStates.getValue(list)
            if (!body.narrow) drawLabel(graphics, pane.heading, label(list.headingKey), TEXT)
            drawLabel(graphics, pane.policy, label(list.policyKey), DIM)
            renderRows(graphics, pane.list, state, target, { it }, mouseX, mouseY, "empty")
            if (state.selected in target) drawButton(graphics, pane.remove, label("remove"), mouseX, mouseY)
        }
        guide.render(graphics, font, mouseX, mouseY, panel.right, layout.title.y, label("guide"))
    }

    private fun renderDefaultRule(graphics: GuiGraphicsExtractor, body: Body, mouseX: Int, mouseY: Int) {
        for (mode in ReflectionFilter.Mode.entries) {
            drawButton(graphics, body.modes[mode.ordinal], label(mode.key()), mouseX, mouseY, selected = data.mode == mode)
        }
        val description = body.modeDescription
        val policy = label("policy_description", label("${data.mode.key()}.desc"))
        val lines = font.split(policy, description.width)
        for ((row, line) in lines.take(description.height / font.lineHeight).withIndex()) {
            graphics.text(font, line, description.x, description.y + row * font.lineHeight, DIM, false)
        }
        val protectionKey = if (data.forcedMovementProtectionValue()) "forced_movement.on" else "forced_movement.off"
        drawButton(graphics, body.forcedMovement, label(protectionKey), mouseX, mouseY, leftAligned = true)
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
            fill(graphics, row, if (hover) HOVER else ROW)
            if (selected) fill(graphics, row.copy(width = 1), TEXT)
            val display = row.insetX(4)
            val category = effect?.takeIf { state === libraryState }
                ?.let { label(it.category?.categoryKey() ?: "category.unknown") }
            val suffix = category?.let { " · ${it.string}" }.orEmpty()
            val shownName = clipped(name, display.width - font.width(suffix))
            val y = row.y + (row.height - font.lineHeight) / 2
            graphics.text(font, shownName, display.x, y, TEXT, false)
            if (category != null) graphics.text(font, suffix, display.x + font.width(shownName), y, DIM, false)
            if (hover) tooltip = Component.literal("$name\n$id")
        }
        graphics.disableScissor()
        tooltip?.let { graphics.setTooltipForNextFrame(font, it, mouseX, mouseY) }
        drawScrollBar(graphics, bounds.scrollbar, state.scroll, bounds.maxScroll(items.size))
    }

    override fun mouseClicked(e: MouseButtonEvent, isDoubleClick: Boolean): Boolean {
        if (ImGuiUtilApi.wantCaptureMouse()) return true
        if (e.button() != 0 || !::layout.isInitialized) return super.mouseClicked(e, isDoubleClick)
        val x = e.x()
        val y = e.y()
        if (layout.panel.height >= 48 && layout.done.contains(x, y)) {
            onClose()
            return true
        }
        val body = layout.body ?: return super.mouseClicked(e, isDoubleClick)
        if (body.search.contains(x, y)) {
            if (!super.mouseClicked(e, isDoubleClick)) focused = searchBox
            return true
        }
        if (focused === searchBox) {
            clearFocus()
            setDragging(false)
        }

        for (mode in ReflectionFilter.Mode.entries) {
            if (body.modes[mode.ordinal].contains(x, y)) {
                if (mode != data.mode) {
                    data.rawMode(mode.name)
                    sendUpdate()
                }
                return true
            }
        }
        if (body.forcedMovement.contains(x, y)) {
            data.forcedMovementProtectionValue(!data.forcedMovementProtectionValue())
            sendUpdate()
            return true
        }
        if (body.effects.viewport.contains(x, y)) {
            val row = body.effects.rowAt(x, y)
            if (row != null) filteredEffects.getOrNull(libraryState.scroll + row)?.let { libraryState.selected = it.id }
            return true
        }
        for (category in Library.entries) {
            if (body.libraryTabs[category.ordinal].contains(x, y)) {
                if (shownLibrary != category) {
                    shownLibrary = category
                    libraryState.selected = null
                    updateSearch(searchValue)
                }
                return true
            }
        }
        for (list in RuleList.entries) {
            if (body.addButtons[list.ordinal].contains(x, y)) {
                assignSelectedEffect(body, list)
                return true
            }
            if (body.narrow && body.ruleTabs[list.ordinal].contains(x, y)) {
                shownList = list
                return true
            }
            val pane = paneFor(body, list) ?: continue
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

    private fun assignSelectedEffect(body: Body, list: RuleList) {
        val id = libraryState.selected ?: return
        if (list == RuleList.ACCEPT && effectsById[id]?.category == null) return
        val target = ids(list)
        if (!assignReflectionFilterEffect(target, ids(list.other()), id)) return
        shownList = list
        val state = ruleStates.getValue(list)
        state.selected = id
        paneFor(body, list)?.let { state.scroll = it.list.maxScroll(target.size) }
        sendUpdate()
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (ImGuiUtilApi.wantCaptureMouse()) return true
        val step = if (scrollY > 0.0) -1 else if (scrollY < 0.0) 1 else 0
        val body = if (::layout.isInitialized) layout.body else null
        if (step == 0 || body == null) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        if (body.effects.viewport.contains(mouseX, mouseY)) {
            libraryState.scroll = (libraryState.scroll + step).coerceIn(0, body.effects.maxScroll(filteredEffects.size))
            return true
        }
        for (list in RuleList.entries) {
            val bounds = paneFor(body, list)?.list ?: continue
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

    fun setData(updated: ReflectionFilter.Data, externalFields: List<String>) {
        data = ReflectionFilter.normalizeData(updated.copy())
        val updatedLibrary = effectLibrary(externalFields)
        if (allEffects != updatedLibrary) {
            allEffects = updatedLibrary
            effectsById = allEffects.associateBy(EffectEntry::id)
            updateSearch(searchValue)
        }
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
        val body = layout.body ?: return
        libraryState.scroll = libraryState.scroll.coerceIn(0, body.effects.maxScroll(filteredEffects.size))
        for (list in RuleList.entries) {
            val bounds = if (body.narrow) body.rulePanes.single() else body.rulePanes[list.ordinal]
            val state = ruleStates.getValue(list)
            state.scroll = state.scroll.coerceIn(0, bounds.list.maxScroll(ids(list).size))
        }
    }

    private fun ids(list: RuleList): MutableList<String> = when (list) {
        RuleList.ACCEPT -> data.mutableWhitelist()
        RuleList.BLOCK -> data.mutableBlacklist()
    }

    private fun paneFor(body: Body, list: RuleList): RulePane? = when {
        !body.narrow -> body.rulePanes[list.ordinal]
        shownList == list -> body.rulePanes.single()
        else -> null
    }

    private fun clipped(text: String, width: Int): String {
        if (font.width(text) <= width) return text
        val available = width - font.width("…")
        return if (available < 0) "" else font.plainSubstrByWidth(text, available) + "…"
    }

    private fun drawLabel(
        graphics: GuiGraphicsExtractor,
        rect: Rect,
        value: Component,
        color: Int,
        centered: Boolean = false,
        alignRight: Boolean = false,
        centerY: Boolean = true
    ) {
        if (rect.width <= 0 || rect.height < font.lineHeight) return
        val text = clipped(value.string, rect.width)
        val x = when {
            centered -> rect.x + (rect.width - font.width(text)) / 2
            alignRight -> rect.right - font.width(text)
            else -> rect.x
        }
        val y = rect.y + if (centerY) (rect.height - font.lineHeight) / 2 else 0
        graphics.text(font, text, x, y, color, false)
    }

    private fun drawButton(
        graphics: GuiGraphicsExtractor,
        rect: Rect,
        value: Component,
        mouseX: Int,
        mouseY: Int,
        enabled: Boolean = true,
        selected: Boolean = false,
        leftAligned: Boolean = false,
        primary: Boolean = false,
        horizontalPadding: Int = 3
    ) {
        if (!rect.hasArea) return
        val hover = enabled && rect.contains(mouseX.toDouble(), mouseY.toDouble())
        if (selected || hover) fill(graphics, rect, if (selected) SELECTED else HOVER)
        if (primary) border(graphics, rect.x, rect.y, rect.width, rect.height, if (hover) TEXT else DIM)
        val content = rect.insetX(horizontalPadding)
        drawLabel(graphics, content, value, when {
            !enabled -> DISABLED
            selected || hover || primary -> TEXT
            else -> DIM
        }, centered = !leftAligned)
        if (hover && font.width(value) > content.width) graphics.setTooltipForNextFrame(font, value, mouseX, mouseY)
    }

    private class ListState(var scroll: Int = 0, var selected: String? = null)

    private data class EffectEntry(val id: String, val name: String, val category: MobEffectCategory?, val library: Library)

    private enum class Library(val key: String) {
        POTION("library.potion"),
        FIELD("library.field")
    }

    private enum class RuleList(val headingKey: String, val policyKey: String, val addKey: String, val shortAddKey: String) {
        ACCEPT("whitelist", "allow_policy", "add_white", "add_accept"),
        BLOCK("blacklist", "block_policy", "add_black", "add_block");

        fun other(): RuleList = if (this == ACCEPT) BLOCK else ACCEPT
    }

    private companion object {
        const val PANEL = 0x80000000.toInt()
        const val ROW = 0x40000000
        const val HOVER = 0x18FFFFFF
        const val SELECTED = 0x38FFFFFF
        const val RULE = 0x5EFFFFFF
        const val TEXT = 0xFFFFFFFF.toInt()
        const val DIM = 0xC4FFFFFF.toInt()
        const val DISABLED = 0x66FFFFFF

        fun label(key: String, vararg args: Any): Component =
            Component.translatable("screen.academy.reflection_filter.$key", *args)

        fun ReflectionFilter.Mode.key(): String = when (this) {
            ReflectionFilter.Mode.REFLECT_ALL -> "mode.all"
            ReflectionFilter.Mode.POSITIVE_FILTER -> "mode.positive"
            ReflectionFilter.Mode.NEUTRAL_FILTER -> "mode.neutral"
        }

        fun MobEffectCategory.categoryKey(): String = when (this) {
            MobEffectCategory.BENEFICIAL -> "category.beneficial"
            MobEffectCategory.HARMFUL -> "category.harmful"
            MobEffectCategory.NEUTRAL -> "category.neutral"
        }

        fun fill(graphics: GuiGraphicsExtractor, rect: Rect, color: Int) {
            if (rect.hasArea) graphics.fill(rect.x, rect.y, rect.right, rect.bottom, color)
        }

        fun drawScrollBar(graphics: GuiGraphicsExtractor, rect: Rect, scroll: Int, maxScroll: Int) {
            if (!rect.hasArea || maxScroll <= 0) return
            fill(graphics, rect, ROW)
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
