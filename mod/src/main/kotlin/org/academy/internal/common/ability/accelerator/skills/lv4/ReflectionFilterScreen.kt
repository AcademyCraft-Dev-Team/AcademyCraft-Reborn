package org.academy.internal.common.ability.accelerator.skills.lv4

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.locale.Language
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.world.effect.MobEffectCategory
import org.academy.api.client.gui.chrome.SkillChromeDraw
import org.academy.api.client.gui.chrome.SkillGuiTokens
import org.academy.api.client.gui.chrome.SkillTypography
import org.academy.api.client.gui.imgui.ImGuiUtilApi
import org.academy.api.client.gui.screen.UiScreen
import org.academy.api.client.util.ClientUtil
import org.academy.api.server.ability.accelerator.ExternalStatusFilter
import org.academy.internal.client.gui.AcademyGuiFont
import org.academy.internal.client.gui.OperationGuideOverlay
import org.academy.internal.client.gui.layout.ReflectionFilterLayout
import org.academy.internal.client.gui.layout.ReflectionFilterLayout.*
import org.academy.internal.client.gui.layout.buildReflectionFilterLayout
import org.misaka.MisakaNetworkClient
import java.util.*

class ReflectionFilterScreen @JvmOverloads constructor(
    data: ReflectionFilter.Data,
    externalFields: List<String> = emptyList()
) :
    UiScreen(label("title")) {
    private val uiFont = AcademyGuiFont.get()
    private var data = ReflectionFilter.normalizeData(data.copy())
    private val registeredEffects = (BuiltInRegistries.MOB_EFFECT.mapNotNull { effect ->
        val id = BuiltInRegistries.MOB_EFFECT.getKey(effect) ?: return@mapNotNull null
        EffectEntry(id.toString(), Component.translatable(effect.descriptionId).string, effect.category, Library.POTION)
    } + ExternalStatusFilter.statuses().filter { !BuiltInRegistries.MOB_EFFECT.keySet().contains(it.id()) }.map {
        EffectEntry(
            it.id().toString(), Component.translatableWithFallback(it.translationKey(), it.id().toString()).string,
            it.category(), Library.FIELD
        )
    }).distinctBy { it.id }
    private var allEffects = effectLibrary(externalFields)
    private var effectsById = allEffects.associateBy(EffectEntry::id)
    private var shownLibrary = Library.POTION
    private var filteredEffects = allEffects.filter { it.library == shownLibrary }
    private val libraryState = ListState()
    private val tags = ReflectionTagLists()
    private val ruleStates = RuleList.entries.associateWith { ListState() }
    private var shownList = RuleList.ACCEPT
    private val guide = OperationGuideOverlay()
    private lateinit var layout: ReflectionFilterLayout
    private lateinit var searchBox: EditBox
    private var searchValue = ""
    private var otherSearchValue = ""
    private var lastRestoredField: String? = null
    private var lastRestoredAtMs: Long = 0L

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
        searchBox = addWidget(EditBox(uiFont, 0, 0, 1, 10, label("search")).apply {
            setHint(label(if (shownLibrary == Library.TAGS) "tags.search" else "search"))
            setMaxLength(if (shownLibrary == Library.TAGS) ReflectionTags.MAX_TAG_BYTES else 64)
            isBordered = false
            setTextColor(TEXT)
            textShadow = false
            value = searchValue
            setResponder(::updateSearch)
        })
        repositionElements()
    }

    override fun repositionElements() {
        if (!::searchBox.isInitialized) return
        val guideLabel =
            if (width < 350) Component.literal("?") else Component.translatable("screen.academy.operation_guide")
        layout = buildReflectionFilterLayout(width, height, uiFont.width(guideLabel) + 20)
        guide.reset()
        val frame = layout.body?.search
        searchBox.isVisible = frame != null
        searchBox.active = searchBox.isVisible
        if (frame != null) {
            searchBox.x = frame.x + 5
            searchBox.y = SkillTypography.centerY(frame.y, frame.height, uiFont)
            searchBox.width = frame.width - 10
        } else if (focused === searchBox) {
            clearFocus()
        }
        clampScrolling()
    }

    private fun updateSearch(value: String) {
        searchValue = value
        if (shownLibrary == Library.TAGS) {
            tags.filter(value)
            return
        }
        val query = value.trim().lowercase(Locale.ROOT)
        filteredEffects = allEffects.filter {
            it.library == shownLibrary && (query.isEmpty() ||
                    it.name.lowercase(Locale.ROOT).contains(query) || it.id.lowercase(Locale.ROOT).contains(query))
        }
        libraryState.scroll = 0
        if (filteredEffects.none { it.id == libraryState.selected }) libraryState.selected = null
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor) {
        val mouseX = graphics.mouseX()
        val mouseY = graphics.mouseY()
        super.extractRenderState(graphics)
        if (!::layout.isInitialized || layout.panel.height < 48 || layout.title.width <= 0) return
        val panel = layout.panel
        SkillChromeDraw.drawTerminalFrame(graphics, panel.x, panel.y, panel.width, panel.height)
        SkillChromeDraw.drawTitleAccentTick(graphics, panel.x + 6, panel.y + 6, 10, ACCENT)
        fill(graphics, layout.headerRule, HEADER_RULE)
        fill(graphics, layout.footerRule, RULE)
        val titleRect = layout.title.copy(x = layout.title.x + 5, width = (layout.title.width - 5).coerceAtLeast(0))
        drawLabel(graphics, titleRect, title, TEXT, centerY = false)
        drawButton(graphics, layout.done, Component.translatable("gui.done"), mouseX, mouseY, primary = true)
        val body = layout.body
        if (body == null) {
            if (panel.height >= 76) drawLabel(
                graphics,
                layout.title.copy(y = layout.headerRule.bottom + 7),
                label("small_window"),
                DIM
            )
            return
        }

        val tagPage = shownLibrary == Library.TAGS
        drawLabel(
            graphics,
            body.headerNote,
            label(if (tagPage) "library.tags" else "header_note"),
            DIM,
            alignRight = true,
            centerY = false
        )
        val restoredFeedback = lastRestoredField?.takeIf { System.currentTimeMillis() - lastRestoredAtMs < 3000L }
        drawLabel(
            graphics,
            layout.footerNote,
            if (tagPage) label(tags.status) else if (restoredFeedback != null) label(
                "restore_field.done",
                restoredFeedback
            ) else label("immediate"),
            if (tagPage || restoredFeedback != null) RESTORE_TEXT else DIM
        )
        renderDefaultRule(graphics, body, mouseX, mouseY)
        fill(graphics, body.bodyRule, RULE)
        if (!tagPage) fill(graphics, body.splitRule, RULE)
        for (category in Library.entries) {
            val tab = body.libraryTabs[category.ordinal]
            val name = label(category.key)
            drawButton(graphics, tab, name, mouseX, mouseY, selected = shownLibrary == category, horizontalPadding = 2)
            if (tab.contains(mouseX.toDouble(), mouseY.toDouble()) && uiFont.width(name) > tab.width - 4) {
                graphics.setTooltipForNextFrame(uiFont, name, mouseX, mouseY)
            }
        }
        val frame = body.search
        SkillChromeDraw.drawUnderlineInput(graphics, frame.x, frame.y, frame.width, frame.height, searchBox.isFocused)
        searchBox.extractRenderState(graphics)
        if (tagPage) {
            renderTags(graphics, body, mouseX, mouseY)
            guide.render(graphics, uiFont, mouseX, mouseY, panel.right, layout.title.y, label("tags.guide"))
            return
        }
        renderRows(
            graphics,
            body.effects,
            libraryState,
            filteredEffects,
            EffectEntry::id,
            mouseX,
            mouseY,
            "no_matches",
            null
        )
        val actionButtons = if (shownLibrary == Library.FIELD) body.fieldAddButtons else body.addButtons
        for (list in RuleList.entries) {
            val add = actionButtons[list.ordinal]
            val target = ids(list)
            val id = libraryState.selected
            val full = target.size >= ReflectionFilter.MAX_EFFECT_LIST_SIZE
            val enabled = id != null && id !in target && !full
                    && (list != RuleList.ACCEPT || effectsById[id]?.category != null)
            val fullLabel = label(list.addKey)
            val addLabel = if (uiFont.width(fullLabel) <= add.width - 6) fullLabel else label(list.shortAddKey)
            drawButton(graphics, add, addLabel, mouseX, mouseY, enabled = enabled, leftAligned = true)
            if (add.contains(mouseX.toDouble(), mouseY.toDouble())) {
                if (full) graphics.setTooltipForNextFrame(
                    uiFont,
                    label("list_full", label(list.headingKey)),
                    mouseX,
                    mouseY
                )
                else if (addLabel != fullLabel) graphics.setTooltipForNextFrame(uiFont, fullLabel, mouseX, mouseY)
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
            renderRows(graphics, pane.list, state, target, { it }, mouseX, mouseY, "empty", list)
            if (state.selected in target) drawButton(graphics, pane.remove, label("remove"), mouseX, mouseY)
        }
        if (shownLibrary == Library.FIELD) {
            val restoreRect = body.fieldAddButtons[2]
            val selectedId = libraryState.selected
            val restoreEnabled = canRestoreField(selectedId)
            val fullRestoreLabel = label("restore_field")
            val restoreLabel =
                if (uiFont.width(fullRestoreLabel) <= restoreRect.width - 6) fullRestoreLabel else label("restore_field_short")
            drawButton(graphics, restoreRect, restoreLabel, mouseX, mouseY, enabled = restoreEnabled)
            if (restoreRect.contains(mouseX.toDouble(), mouseY.toDouble())) {
                val restoreTooltip = if (selectedId != null && !restoreEnabled) {
                    label("restore_field.unavailable")
                } else {
                    label("restore_field.tooltip")
                }
                graphics.setTooltipForNextFrame(uiFont, restoreTooltip, mouseX, mouseY)
            }
        }
        guide.render(graphics, uiFont, mouseX, mouseY, panel.right, layout.title.y, label("guide"))
    }

    fun setTags(view: ReflectionTags.Snapshot) {
        if (shownLibrary == Library.TAGS) tags.update(view, searchValue, layout.body)
    }

    private fun renderTags(graphics: GuiGraphicsExtractor, body: Body, mouseX: Int, mouseY: Int) {
        drawButton(graphics, body.tagRefresh, label("tags.refresh"), mouseX, mouseY)
        for ((i, column) in tags.columns.withIndex()) {
            val pane = body.tagPanes[i]
            drawLabel(graphics, pane.heading, label(column.heading, column.rows.size), TEXT)
            val bounds = pane.list
            if (column.rows.isEmpty()) drawLabel(
                graphics,
                bounds.viewport,
                label("tags.no_matches"),
                DIM,
                centered = true
            )
            for (offset in 0 until bounds.visibleRows) {
                val entry = column.rows.getOrNull(column.scroll + offset) ?: break
                val row = bounds.row(offset) ?: break
                val hover = row.contains(mouseX.toDouble(), mouseY.toDouble())
                val selected = column.selected == entry.index
                fill(graphics, row, if (selected) SELECTED else if (hover) HOVER else ROW)
                if (selected) fill(graphics, row.copy(width = 2), ACCENT)
                val text = Component.literal(entry.value)
                drawLabel(graphics, row.insetX(5), text, TEXT)
                if (hover) graphics.setTooltipForNextFrame(uiFont, text, mouseX, mouseY)
            }
            drawScrollBar(
                graphics, bounds.scrollbar, column.scroll, bounds.maxScroll(column.rows.size),
                bounds.visibleRows.toFloat() / column.rows.size.coerceAtLeast(1)
            )
            drawButton(graphics, pane.action, label(column.action), mouseX, mouseY, enabled = column.selected != null)
        }
    }

    private fun renderDefaultRule(graphics: GuiGraphicsExtractor, body: Body, mouseX: Int, mouseY: Int) {
        for (mode in ReflectionFilter.Mode.entries) {
            drawButton(
                graphics,
                body.modes[mode.ordinal],
                label(mode.key()),
                mouseX,
                mouseY,
                selected = data.mode == mode
            )
        }
        val description = body.modeDescription
        val policy = label("policy_description", label("${data.mode.key()}.desc"))
        val lines = uiFont.split(policy, description.width)
        for ((row, line) in lines.take(description.height / uiFont.lineHeight).withIndex()) {
            graphics.text(uiFont, line, description.x, description.y + row * uiFont.lineHeight, DIM, false)
        }
        val fm = body.forcedMovement
        val fmEnabled = data.forcedMovementProtectionValue()
        val fmHover = fm.contains(mouseX.toDouble(), mouseY.toDouble())
        if (fmHover) fill(graphics, fm, HOVER)
        val toggleW = 18
        val toggleH = 9
        val toggleX = fm.x
        val toggleY = fm.y + (fm.height - toggleH) / 2
        SkillChromeDraw.drawToggleSwitch(graphics, toggleX, toggleY, toggleW, toggleH, fmEnabled, fmHover)
        val protectionKey = if (fmEnabled) "forced_movement.on" else "forced_movement.off"
        drawLabel(
            graphics,
            Rect(toggleX + toggleW + 5, fm.y, (fm.width - toggleW - 5).coerceAtLeast(0), fm.height),
            label(protectionKey),
            if (fmEnabled || fmHover) TEXT else DIM
        )
    }

    private fun <T> renderRows(
        graphics: GuiGraphicsExtractor,
        bounds: ListBounds,
        state: ListState,
        items: List<T>,
        idOf: (T) -> String,
        mouseX: Int,
        mouseY: Int,
        emptyKey: String,
        ruleList: RuleList?
    ) {
        val viewport = bounds.viewport
        if (!viewport.hasArea) return
        val inViewport = viewport.contains(mouseX.toDouble(), mouseY.toDouble())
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
            val hover = inViewport && row.contains(mouseX.toDouble(), mouseY.toDouble())
            fill(
                graphics, row, when {
                    selected -> SELECTED
                    hover -> HOVER
                    else -> ROW
                }
            )
            if (selected) fill(graphics, row.copy(width = 2), ACCENT)

            var rightEdge = row.right - 3
            var buttonHovered = false
            if (ruleList == null && (hover || selected)) {
                val buttons = inlineLibraryButtons(row, viewport, shownLibrary == Library.FIELD && canRestoreField(id))
                val blockRect = buttons.block
                val acceptRect = buttons.accept
                val restoreRect = buttons.restore
                if (blockRect != null) {
                    val inBlock = id in data.mutableBlacklist()
                    val blockFull = data.mutableBlacklist().size >= ReflectionFilter.MAX_EFFECT_LIST_SIZE
                    val canBlock = canBlockEffect(id)
                    val overBlock = inViewport && blockRect.contains(mouseX.toDouble(), mouseY.toDouble())
                    val bHover = canBlock && overBlock
                    fill(
                        graphics, blockRect, when {
                            inBlock -> SkillGuiTokens.SEMANTIC_DANGER_BG
                            bHover -> 0x55E16F68
                            canBlock -> 0x26E16F68
                            else -> SkillGuiTokens.CONTROL_DISABLED
                        }
                    )
                    drawLabel(
                        graphics, blockRect, Component.literal(if (inBlock) "✓" else "−"),
                        if (canBlock || inBlock) SkillGuiTokens.SEMANTIC_DANGER else DISABLED, centered = true
                    )
                    if (overBlock) {
                        buttonHovered = true
                        tooltip = when {
                            inBlock -> label(RuleList.BLOCK.headingKey)
                            blockFull -> label("list_full", label(RuleList.BLOCK.headingKey))
                            else -> label(RuleList.BLOCK.addKey)
                        }
                    }
                    rightEdge = blockRect.x - 2
                }
                if (acceptRect != null) {
                    val inAccept = id in data.mutableWhitelist()
                    val acceptFull = data.mutableWhitelist().size >= ReflectionFilter.MAX_EFFECT_LIST_SIZE
                    val canAccept = canAcceptEffect(id)
                    val overAccept = inViewport && acceptRect.contains(mouseX.toDouble(), mouseY.toDouble())
                    val aHover = canAccept && overAccept
                    fill(
                        graphics, acceptRect, when {
                            inAccept -> SkillGuiTokens.SEMANTIC_OK_BG
                            aHover -> 0x5579C58D
                            canAccept -> 0x2679C58D
                            else -> SkillGuiTokens.CONTROL_DISABLED
                        }
                    )
                    drawLabel(
                        graphics, acceptRect, Component.literal(if (inAccept) "✓" else "+"),
                        if (canAccept || inAccept) SkillGuiTokens.SEMANTIC_OK else DISABLED, centered = true
                    )
                    if (overAccept) {
                        buttonHovered = true
                        tooltip = when {
                            inAccept -> label(RuleList.ACCEPT.headingKey)
                            acceptFull -> label("list_full", label(RuleList.ACCEPT.headingKey))
                            effect?.category == null -> label("category.unknown")
                            else -> label(RuleList.ACCEPT.addKey)
                        }
                    }
                    rightEdge = acceptRect.x - 2
                }
                if (restoreRect != null) {
                    val overRestore = inViewport && restoreRect.contains(mouseX.toDouble(), mouseY.toDouble())
                    fill(graphics, restoreRect, if (overRestore) RESTORE_BG_HOVER else RESTORE_BG)
                    drawLabel(graphics, restoreRect, Component.literal("↺"), RESTORE_TEXT, centered = true)
                    if (overRestore) {
                        buttonHovered = true
                        tooltip = label("restore_field.tooltip")
                    }
                    rightEdge = restoreRect.x - 3
                }
            } else if (ruleList != null && (hover || selected)) {
                val removeRect = inlineRemoveButton(row, viewport)
                if (removeRect != null) {
                    val rHover = inViewport && removeRect.contains(mouseX.toDouble(), mouseY.toDouble())
                    fill(
                        graphics,
                        removeRect,
                        if (rHover) SkillGuiTokens.SEMANTIC_DANGER_BG else SkillGuiTokens.CONTROL_REST
                    )
                    drawLabel(
                        graphics, removeRect, Component.literal("×"),
                        if (rHover) SkillGuiTokens.SEMANTIC_DANGER else TEXT, centered = true
                    )
                    if (rHover) {
                        buttonHovered = true
                        tooltip = label("remove")
                    }
                    rightEdge = removeRect.x - 2
                }
            }

            val textX = row.x + 5
            val textW = (rightEdge - textX).coerceAtLeast(0)
            val category = effect?.takeIf { state === libraryState }
                ?.let { label(it.category?.categoryKey() ?: "category.unknown") }
            val suffix = category?.let { " · ${it.string}" }.orEmpty()
            val y = SkillTypography.centerY(row.y, row.height, uiFont)
            if (textW > 0) {
                val fullNameW = uiFont.width(name)
                val fullSuffixW = if (suffix.isEmpty()) 0 else uiFont.width(suffix)
                if (suffix.isEmpty() || fullNameW + fullSuffixW <= textW) {
                    val shownName = clipped(name, textW)
                    graphics.text(uiFont, shownName, textX, y, TEXT, false)
                    if (suffix.isNotEmpty() && fullNameW + fullSuffixW <= textW) {
                        graphics.text(uiFont, suffix, textX + uiFont.width(shownName), y, DIM, false)
                    }
                } else {
                    val minSuffixW = uiFont.width(" · ") + uiFont.width("…")
                    val suffixCap = minOf(fullSuffixW, (textW * 38) / 100)
                    val reserveSuffix = if (suffixCap >= minSuffixW && textW - suffixCap >= 20) suffixCap else 0
                    val shownName = clipped(name, (textW - reserveSuffix).coerceAtLeast(0))
                    val drawnNameW = uiFont.width(shownName)
                    if (shownName.isNotEmpty()) {
                        graphics.text(uiFont, shownName, textX, y, TEXT, false)
                    }
                    val remaining = (textW - drawnNameW).coerceAtLeast(0)
                    if (reserveSuffix > 0 && remaining >= minSuffixW) {
                        val shownSuffix = clipped(suffix, remaining)
                        if (shownSuffix.isNotEmpty()) {
                            graphics.text(uiFont, shownSuffix, textX + drawnNameW, y, DIM, false)
                        }
                    }
                }
            }
            if (hover && !buttonHovered) tooltip = Component.literal("$name\n$id")
        }
        graphics.disableScissor()
        tooltip?.let { graphics.setTooltipForNextFrame(uiFont, it, mouseX, mouseY) }
        drawScrollBar(
            graphics, bounds.scrollbar, state.scroll, bounds.maxScroll(items.size),
            bounds.visibleRows.toFloat() / items.size.coerceAtLeast(1)
        )
    }

    private fun canAcceptEffect(id: String): Boolean =
        id !in data.mutableWhitelist()
                && effectsById[id]?.category != null
                && data.mutableWhitelist().size < ReflectionFilter.MAX_EFFECT_LIST_SIZE

    private fun canBlockEffect(id: String): Boolean =
        id !in data.mutableBlacklist()
                && data.mutableBlacklist().size < ReflectionFilter.MAX_EFFECT_LIST_SIZE

    private fun canRestoreField(id: String?): Boolean =
        id != null && ReflectionFilter.isRestorableExternalField(id)

    private fun clipToViewport(rect: Rect, viewport: Rect): Rect? {
        val left = maxOf(rect.x, viewport.x)
        val top = maxOf(rect.y, viewport.y)
        val right = minOf(rect.right, viewport.right)
        val bottom = minOf(rect.bottom, viewport.bottom)
        if (right - left < 8 || bottom - top < 8) return null
        return Rect(left, top, right - left, bottom - top)
    }

    private data class InlineLibraryButtons(val restore: Rect?, val accept: Rect?, val block: Rect?)

    private fun inlineLibraryButtons(row: Rect, viewport: Rect, includeRestore: Boolean): InlineLibraryButtons {
        if (row.width < 76 || row.height < 10) return InlineLibraryButtons(null, null, null)
        val btnW = 14
        val btnH = (row.height - 4).coerceIn(8, row.height - 2)
        val btnY = row.y + (row.height - btnH) / 2
        val block = clipToViewport(Rect(row.right - btnW - 2, btnY, btnW, btnH), viewport)
        val accept = clipToViewport(Rect(row.right - btnW * 2 - 4, btnY, btnW, btnH), viewport)
        val restore = if (includeRestore && row.width >= 96) {
            clipToViewport(Rect(row.right - btnW * 3 - 6, btnY, btnW, btnH), viewport)
        } else null
        return InlineLibraryButtons(restore, accept, block)
    }

    private fun inlineRemoveButton(row: Rect, viewport: Rect): Rect? {
        if (row.width < 46 || row.height < 10) return null
        val btnW = 13
        val btnH = (row.height - 4).coerceIn(8, row.height - 2)
        val btnY = row.y + (row.height - btnH) / 2
        return clipToViewport(Rect(row.right - btnW - 2, btnY, btnW, btnH), viewport)
    }

    override fun mouseClicked(e: MouseButtonEvent, isDoubleClick: Boolean): Boolean {
        if (ImGuiUtilApi.wantCaptureMouse()) return true
        if (e.button() != InputConstants.MOUSE_BUTTON_LEFT || !::layout.isInitialized) return super.mouseClicked(
            e,
            isDoubleClick
        )
        val x = e.x()
        val y = e.y()
        if (layout.panel.height >= 48 && layout.done.contains(x, y)) {
            ClientUtil.playDownSound()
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
            isDragging = false
        }

        for (mode in ReflectionFilter.Mode.entries) {
            if (body.modes[mode.ordinal].contains(x, y)) {
                ClientUtil.playDownSound()
                if (mode != data.mode) {
                    data.rawMode(mode.name)
                    sendUpdate()
                }
                return true
            }
        }
        if (body.forcedMovement.contains(x, y)) {
            ClientUtil.playDownSound()
            data.forcedMovementProtectionValue(!data.forcedMovementProtectionValue())
            sendUpdate()
            return true
        }
        for (category in Library.entries) {
            if (body.libraryTabs[category.ordinal].contains(x, y)) {
                ClientUtil.playDownSound()
                if (shownLibrary != category) {
                    val switchSearch = shownLibrary == Library.TAGS || category == Library.TAGS
                    shownLibrary = category
                    libraryState.selected = null
                    searchBox.setHint(label(if (category == Library.TAGS) "tags.search" else "search"))
                    if (switchSearch) {
                        val previous = searchValue
                        searchBox.setMaxLength(if (category == Library.TAGS) ReflectionTags.MAX_TAG_BYTES else 64)
                        searchBox.value = otherSearchValue
                        otherSearchValue = previous
                    } else updateSearch(searchValue)
                    if (category == Library.TAGS) tags.refresh()
                }
                return true
            }
        }
        if (shownLibrary == Library.TAGS) {
            if (tags.click(body, x, y)) ClientUtil.playDownSound()
            return true
        }
        if (body.effects.viewport.contains(x, y)) {
            val rowIndex = body.effects.rowAt(x, y)
            if (rowIndex != null) {
                val entry = filteredEffects.getOrNull(libraryState.scroll + rowIndex)
                if (entry != null) {
                    libraryState.selected = entry.id
                    val rowRect = body.effects.row(rowIndex)
                    if (rowRect != null) {
                        val buttons = inlineLibraryButtons(
                            rowRect, body.effects.viewport,
                            shownLibrary == Library.FIELD && canRestoreField(entry.id)
                        )
                        if (buttons.restore != null && buttons.restore.contains(x, y)) {
                            ClientUtil.playDownSound()
                            restoreField(entry.id)
                            return true
                        }
                        if (buttons.accept != null && buttons.accept.contains(x, y)) {
                            if (canAcceptEffect(entry.id)) {
                                ClientUtil.playDownSound()
                                assignSelectedEffect(body, RuleList.ACCEPT)
                            }
                            return true
                        }
                        if (buttons.block != null && buttons.block.contains(x, y)) {
                            if (canBlockEffect(entry.id)) {
                                ClientUtil.playDownSound()
                                assignSelectedEffect(body, RuleList.BLOCK)
                            }
                            return true
                        }
                    }
                    ClientUtil.playDownSound()
                }
            }
            return true
        }
        val actionButtons = if (shownLibrary == Library.FIELD) body.fieldAddButtons else body.addButtons
        if (shownLibrary == Library.FIELD && body.fieldAddButtons[2].contains(x, y)) {
            libraryState.selected?.takeIf(::canRestoreField)?.let {
                ClientUtil.playDownSound()
                restoreField(it)
            }
            return true
        }
        for (list in RuleList.entries) {
            if (actionButtons[list.ordinal].contains(x, y)) {
                val selected = libraryState.selected
                val allowed =
                    selected != null && if (list == RuleList.ACCEPT) canAcceptEffect(selected) else canBlockEffect(
                        selected
                    )
                if (allowed) {
                    ClientUtil.playDownSound()
                    assignSelectedEffect(body, list)
                }
                return true
            }
            if (body.narrow && body.ruleTabs[list.ordinal].contains(x, y)) {
                ClientUtil.playDownSound()
                shownList = list
                return true
            }
            val pane = paneFor(body, list) ?: continue
            val ids = ids(list)
            val state = ruleStates.getValue(list)
            if (pane.remove.contains(x, y)) {
                val id = state.selected
                if (id != null && ids.remove(id)) {
                    ClientUtil.playDownSound()
                    state.selected = null
                    sendUpdate()
                }
                return true
            }
            if (pane.list.viewport.contains(x, y)) {
                val rowIndex = pane.list.rowAt(x, y)
                if (rowIndex != null) {
                    val itemId = ids.getOrNull(state.scroll + rowIndex)
                    if (itemId != null) {
                        val rowRect = pane.list.row(rowIndex)
                        val removeRect = rowRect?.let { inlineRemoveButton(it, pane.list.viewport) }
                        if (removeRect != null && removeRect.contains(x, y)) {
                            if (ids.remove(itemId)) {
                                ClientUtil.playDownSound()
                                if (state.selected == itemId) state.selected = null
                                sendUpdate()
                            }
                            return true
                        }
                        ClientUtil.playDownSound()
                        state.selected = itemId
                    }
                }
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
        if (shownLibrary == Library.TAGS) {
            tags.scroll(body, mouseX, mouseY, step)
            return true
        }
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

    private fun restoreField(id: String) {
        if (!canRestoreField(id)) return
        MisakaNetworkClient.send(ReflectionFilter.RestoreFieldPacket(id))
    }

    @JvmOverloads
    fun setData(updated: ReflectionFilter.Data, externalFields: List<String>, restoredField: String = "") {
        data = ReflectionFilter.normalizeData(updated.copy())
        val updatedLibrary = effectLibrary(externalFields)
        if (allEffects != updatedLibrary) {
            allEffects = updatedLibrary
            effectsById = allEffects.associateBy(EffectEntry::id)
            updateSearch(searchValue)
        }
        if (restoredField.isNotEmpty()) {
            lastRestoredField = effectsById[restoredField]?.name ?: restoredField
            lastRestoredAtMs = System.currentTimeMillis()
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
        tags.clamp(body)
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
        if (uiFont.width(text) <= width) return text
        val available = width - uiFont.width("…")
        return if (available < 0) "" else uiFont.plainSubstrByWidth(text, available) + "…"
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
        if (rect.width <= 0 || rect.height < uiFont.lineHeight) return
        val text = clipped(value.string, rect.width)
        val x = when {
            centered -> rect.x + (rect.width - uiFont.width(text)) / 2
            alignRight -> rect.right - uiFont.width(text)
            else -> rect.x
        }
        val y = if (centerY) SkillTypography.centerY(rect.y, rect.height, uiFont) else rect.y
        graphics.text(uiFont, text, x, y, color, false)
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
        SkillChromeDraw.drawPlaneControl(
            graphics, rect.x, rect.y, rect.width, rect.height,
            enabled = enabled, selected = selected, hovered = hover, primary = primary, accentColor = ACCENT
        )
        val content = rect.insetX(horizontalPadding)
        drawLabel(
            graphics, content, value, when {
                !enabled -> DISABLED
                selected || hover || primary -> TEXT
                else -> DIM
            }, centered = !leftAligned
        )
        if (hover && uiFont.width(value) > content.width) graphics.setTooltipForNextFrame(uiFont, value, mouseX, mouseY)
    }

    private class ListState(var scroll: Int = 0, var selected: String? = null)

    private data class EffectEntry(
        val id: String,
        val name: String,
        val category: MobEffectCategory?,
        val library: Library
    )

    private enum class Library(val key: String) {
        POTION("library.potion"),
        FIELD("library.field"),
        TAGS("library.tags")
    }

    private enum class RuleList(
        val headingKey: String,
        val policyKey: String,
        val addKey: String,
        val shortAddKey: String
    ) {
        ACCEPT("whitelist", "allow_policy", "add_white", "add_accept"),
        BLOCK("blacklist", "block_policy", "add_black", "add_block");

        fun other(): RuleList = if (this == ACCEPT) BLOCK else ACCEPT
    }

    private companion object {
        const val ROW = SkillGuiTokens.SURFACE_ROW
        const val HOVER = SkillGuiTokens.CONTROL_HOVER
        const val SELECTED = SkillGuiTokens.CONTROL_SELECTED
        const val HEADER_RULE = SkillGuiTokens.DIVIDER_STRONG
        const val RULE = SkillGuiTokens.DIVIDER_INNER
        const val ACCENT = SkillGuiTokens.ACCENT_ACCELERATOR
        const val TEXT = SkillGuiTokens.TEXT_PRIMARY
        const val DIM = SkillGuiTokens.TEXT_SECONDARY
        const val DISABLED = SkillGuiTokens.TEXT_DISABLED
        const val RESTORE_BG = 0x2665B7E8
        const val RESTORE_BG_HOVER = 0x5565B7E8
        const val RESTORE_TEXT = 0xFF7AD0FF.toInt()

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

        fun drawScrollBar(graphics: GuiGraphicsExtractor, rect: Rect, scroll: Int, maxScroll: Int, fraction: Float) {
            if (!rect.hasArea || maxScroll <= 0) return
            SkillChromeDraw.drawScrollBar(
                graphics,
                rect.x,
                rect.y,
                rect.width,
                rect.height,
                scroll,
                maxScroll,
                fraction
            )
        }
    }
}

internal fun assignReflectionFilterEffect(
    target: MutableList<String>,
    other: MutableList<String>,
    id: String
): Boolean {
    if (target.size >= ReflectionFilter.MAX_EFFECT_LIST_SIZE || id in target) return false
    target.add(id)
    other.remove(id)
    return true
}
