package org.academy.internal.client.app.tutorial

import com.mojang.renderpearl.api.textures.FilterMode
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ItemLike
import org.academy.api.client.gui.drawable.ColorDrawable
import org.academy.api.client.gui.drawable.StateListDrawable
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.widget.*
import org.academy.api.client.resources.R
import org.academy.api.common.util.L10n
import java.util.function.Consumer

object TutorialUi {
    private const val ACCENT_SOFT = 0x421177D6
    private const val CHIP_HOVER = 0x551177D6
    private const val CHIP_PRESSED = 0x7A1177D6
    private const val CLICKABLE_SLOT_FILL = 0x331177D6
    private const val CLICKABLE_SLOT_HOVER = 0x5A1177D6
    private const val CLICKABLE_SLOT_PRESSED = 0x801177D6.toInt()

    fun create(onBack: () -> Unit): Widget = standaloneColumn(spacing = 1f) {
        lp {
            matchParent()
        }

        val ingredientLinks by lazy { TutorialCatalog.ingredientPageMap() }
        val history = ArrayDeque<String>()
        var currentSection = TutorialCatalog.Section.PROGRESSION
        var currentPage = TutorialCatalog.pages.first()
        var activeVariantIndex = 0
        var suppressNavCallback = false

        lateinit var containerArticle: FrameLayoutWidget
        lateinit var containerPreview: FrameLayoutWidget
        lateinit var containerNavList: FrameLayoutWidget
        lateinit var buttonHistoryBack: ButtonWidget
        lateinit var labelPositionHeader: TextWidget
        val sectionButtons = LinkedHashMap<TutorialCatalog.Section, ButtonWidget>()
        val sectionBars = LinkedHashMap<TutorialCatalog.Section, FillWidget>()
        var currentNavButtons = listOf<RadioButtonWidget>()
        var currentNavPages = listOf<TutorialCatalog.Page>()
        var currentNavGroup: RadioGroupWidget? = null

        lateinit var openPage: (String, Boolean) -> Unit
        lateinit var refreshPreview: () -> Unit

        fun WidgetContainer.labelArticle(
            value: String,
            name: String,
            fontSize: Float,
            alpha: Float,
            height: Float,
            gravity: Int = Gravity.CENTER_LEFT
        ): TextWidget = text(value, name) {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(height)
                gravity(gravity)
            }

            textSize = fontSize
            this.alpha = alpha
            this.gravity = gravity
        }

        fun WidgetContainer.textPreview(key: String?, name: String): TextWidget =
            text(key?.let(L10n::get) ?: "", name) {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    heightMode(SizeMode.WRAP_CONTENT)
                }

                textSize = R.ui.tutorial.font_body
                singleLine = false
                alpha = 0.80f
            }

        fun chipDrawable(): StateListDrawable = StateListDrawable().apply {
            addState(Widget.PRESSED, ColorDrawable(CHIP_PRESSED))
            addState(Widget.HOVERED, ColorDrawable(CHIP_HOVER))
            addState(Widget.FOCUSED, ColorDrawable(CHIP_HOVER))
            setDefault(ColorDrawable(ACCENT_SOFT))
        }

        fun clickableSlotDrawable(): StateListDrawable = StateListDrawable().apply {
            addState(Widget.PRESSED, ColorDrawable(CLICKABLE_SLOT_PRESSED))
            addState(Widget.HOVERED, ColorDrawable(CLICKABLE_SLOT_HOVER))
            addState(Widget.FOCUSED, ColorDrawable(CLICKABLE_SLOT_HOVER))
            setDefault(ColorDrawable(CLICKABLE_SLOT_FILL))
        }

        fun WidgetContainer.addItemCell(
            name: String,
            item: ItemLike?,
            slotSize: Float,
            count: Int = 1,
            allowJump: Boolean = true
        ) {
            val targetPageId = if (allowJump && item != null) ingredientLinks[item] else null
            val canJump = targetPageId != null && targetPageId != currentPage.id
            val baseName = item?.let { L10n[it.asItem().descriptionId] } ?: ""
            val tooltip = when {
                item == null -> null
                canJump -> "$baseName\n${L10n["app.academy.tutorial.click_recipe"]}"
                else -> baseName
            }

            fun WidgetContainer.addIconAndCount(stackItem: ItemLike) {
                val iconSize = (slotSize - 2f).coerceAtMost(ItemStackWidget.ITEM_SIZE)
                add("item", ItemStackWidget(ItemStack(stackItem, count))) {
                    lp {
                        size(iconSize, iconSize)
                        gravity(Gravity.CENTER)
                    }

                    tooltipText = tooltip
                }
                if (count > 1) {
                    text(count.toString(), "count") {
                        lp {
                            widthMode(SizeMode.WRAP_CONTENT)
                            height(7f)
                            gravity(Gravity.BOTTOM_RIGHT)
                            margin(0f, 0f, 1f, 0f)
                        }

                        textSize = 5.5f
                        gravity = Gravity.BOTTOM_RIGHT
                    }
                }
            }

            if (canJump && item != null) {
                button(name) {
                    lp {
                        size(slotSize, slotSize)
                    }

                    background = clickableSlotDrawable()
                    tooltipText = tooltip
                    addIconAndCount(item)
                    fill(R.ui.tutorial.progression_blue, "link_bar") {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            height(1f)
                            gravity(Gravity.BOTTOM)
                        }
                    }
                    onClick {
                        openPage(targetPageId, true)
                    }
                }
            } else {
                frame(name) {
                    lp {
                        size(slotSize, slotSize)
                    }

                    background = ColorDrawable(if (item == null) 0x10000000 else R.ui.tutorial.row_fill)
                    if (item != null) {
                        addIconAndCount(item)
                    }
                }
            }
        }

        fun LinearLayoutWidget.addPreviewProject(page: TutorialCatalog.Page) {
            image(R.textures.gui.app.tutorial.icon, "icon") {
                lp {
                    size(28f, 28f)
                    gravity(Gravity.CENTER)
                }

                sampler(FilterMode.NEAREST, false)
            }

            labelArticle("MISAKA CLOUD", "text_brand", 7.5f, 0.95f, 11f, Gravity.CENTER)

            fill(R.ui.tutorial.progression_blue, "rule") {
                lp {
                    width(52f)
                    height(1.5f)
                    gravity(Gravity.CENTER)
                }
            }

            textPreview(page.keyPreview, "text_description")
        }

        fun LinearLayoutWidget.addPreviewStage(page: TutorialCatalog.Page) {
            val stage = page.stage ?: 0
            val stageText = if (stage == 0) {
                L10n["app.academy.tutorial.stage.overview"]
            } else {
                "${stage.toString().padStart(2, '0')} / ${TutorialCatalog.TOTAL_STAGES.toString().padStart(2, '0')}"
            }

            labelArticle(stageText, "text_stage", 11f, 1f, 16f, Gravity.CENTER)

            frame("progress") {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(2.5f)
                }

                background = ColorDrawable(0x30000000)

                val fillRatio = if (stage == 0) 1f else stage.toFloat() / TutorialCatalog.TOTAL_STAGES.toFloat()
                fill(R.ui.tutorial.progression_blue, "value") {
                    lp {
                        width(((R.ui.tutorial.preview_width - 14f) * fillRatio).coerceAtLeast(3f))
                        heightMode(SizeMode.MATCH_PARENT)
                    }
                }
            }

            textPreview(page.keyPreview, "text_description")
        }

        fun LinearLayoutWidget.addPreviewText(page: TutorialCatalog.Page) {
            val badge = if (page.section == TutorialCatalog.Section.MISAKA) "MISAKA NET" else "DATA / NOTE"
            labelArticle(badge, "text_mark", 9f, 0.95f, 14f, Gravity.CENTER)

            fill(R.ui.tutorial.progression_blue, "rule") {
                lp {
                    width(52f)
                    height(1.5f)
                    gravity(Gravity.CENTER)
                }
            }

            textPreview(page.keyPreview, "text_description")
        }

        fun LinearLayoutWidget.addPreviewFusion() {
            column("fusion_list", spacing = 2f) {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    heightMode(SizeMode.WRAP_CONTENT)
                }

                TutorialCatalog.fusionEntries.forEachIndexed { idx, entry ->
                    row("fusion_$idx", spacing = 3f) {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            height(17f)
                            padding(3f, 0.5f)
                        }

                        background = ColorDrawable(R.ui.tutorial.row_fill)

                        addItemCell("in", entry.input(), 16f, entry.inputCount, allowJump = false)

                        text("→", "arrow") {
                            lp {
                                size(10f, 16f)
                                gravity(Gravity.CENTER)
                            }

                            textSize = 6f
                            alpha = 0.78f
                            gravity = Gravity.CENTER
                        }

                        addItemCell("out", entry.output(), 16f, 1, allowJump = false)

                        text("${entry.ticks}t", "ticks") {
                            lp {
                                height(16f)
                                gravity(Gravity.CENTER_RIGHT)
                                weight(1f)
                            }

                            textSize = 5.5f
                            alpha = 0.72f
                            gravity = Gravity.CENTER_RIGHT
                        }
                    }
                }
            }
        }

        fun LinearLayoutWidget.addPreviewRecipes(page: TutorialCatalog.Page) {
            val variants = page.recipes
            val safeIndex = activeVariantIndex.coerceIn(0, variants.lastIndex)
            val variant = variants[safeIndex]

            if (variants.size > 1) {
                row("variant_tabs", spacing = 2f) {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(12f)
                    }

                    variants.forEachIndexed { index, option ->
                        val selected = index == safeIndex
                        button("variant_$index") {
                            lp {
                                heightMode(SizeMode.MATCH_PARENT)
                                weight(1f)
                            }

                            background = StateListDrawable().apply {
                                if (selected) {
                                    setDefault(ColorDrawable(0x661177D6))
                                } else {
                                    addState(Widget.PRESSED, ColorDrawable(CHIP_PRESSED))
                                    addState(Widget.HOVERED, ColorDrawable(CHIP_HOVER))
                                    setDefault(ColorDrawable(0x22000000))
                                }
                            }

                            text(option.keyLabel?.let(L10n::get) ?: "${index + 1}", "label") {
                                lp {
                                    matchParent()
                                    gravity(Gravity.CENTER)
                                }

                                textSize = 5.5f
                                gravity = Gravity.CENTER
                            }
                            onClick {
                                if (activeVariantIndex != index) {
                                    activeVariantIndex = index
                                    refreshPreview()
                                }
                            }
                        }
                    }
                }
            }

            val slotSize = R.ui.tutorial.recipe_slot_size
            val slotGap = R.ui.tutorial.recipe_slot_gap
            val rows = variant.rows()
            val resultItem = variant.result()

            row("row_recipe", spacing = 3f) {
                lp {
                    widthMode(SizeMode.WRAP_CONTENT)
                    heightMode(SizeMode.WRAP_CONTENT)
                    gravity(Gravity.CENTER)
                }

                column("grid", spacing = slotGap) {
                    lp {
                        size(slotSize * 3f + slotGap * 2f, slotSize * 3f + slotGap * 2f)
                        gravity(Gravity.CENTER)
                    }

                    rows.forEachIndexed { rowIndex, rowValue ->
                        row("row_$rowIndex", spacing = slotGap) {
                            lp {
                                widthMode(SizeMode.MATCH_PARENT)
                                height(slotSize)
                            }

                            rowValue.forEachIndexed { columnIndex, item ->
                                addItemCell("cell_$columnIndex", item, slotSize, 1, allowJump = true)
                            }
                        }
                    }
                }

                text("→", "text_arrow") {
                    lp {
                        size(12f, slotSize)
                        gravity(Gravity.CENTER)
                    }

                    textSize = R.ui.tutorial.font_body
                    alpha = 0.8f
                    gravity = Gravity.CENTER
                }

                addItemCell("cell_result", resultItem, slotSize, variant.resultCount, allowJump = false)
            }

            fill(R.ui.tutorial.rule_soft, "rule_recipe") {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(1f)
                }
            }

            if (variant.isOmniCrafting) {
                column("omni_req", spacing = 2f) {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        heightMode(SizeMode.WRAP_CONTENT)
                        padding(4f, 3f)
                    }

                    background = ColorDrawable(R.ui.tutorial.row_fill)

                    text(L10n["app.academy.tutorial.omni.energy"].format(variant.energyCost), "req_energy") {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            heightMode(SizeMode.WRAP_CONTENT)
                        }

                        textSize = 5.8f
                        alpha = 0.92f
                    }

                    text(
                        L10n["app.academy.tutorial.omni.fluid"].format(variant.fluidCostMb, variant.fluidCostMb / 1000),
                        "req_fluid"
                    ) {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            heightMode(SizeMode.WRAP_CONTENT)
                        }

                        textSize = 5.8f
                        alpha = 0.92f
                    }
                }
            }

            text(L10n["app.academy.tutorial.recipe.hint"], "recipe_hint") {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    heightMode(SizeMode.WRAP_CONTENT)
                }

                textSize = 5.5f
                singleLine = false
                alpha = 0.68f
            }
        }

        fun createNavigationPreview(): LinearLayoutWidget = standaloneRow(spacing = 4f) {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(15f)
            }

            val indexInSection = currentNavPages.indexOfFirst { it.id == currentPage.id }.coerceAtLeast(0)
            val totalInSection = currentNavPages.size.coerceAtLeast(1)

            button("button_previous") {
                lp {
                    size(15f, 15f)
                }

                tooltipText = L10n["app.academy.tutorial.previous"]

                image(R.textures.gui.icon.arrow_back, "icon")

                onClick {
                    val prevIndex = if (indexInSection == 0) currentNavPages.lastIndex else indexInSection - 1
                    openPage(currentNavPages[prevIndex].id, false)
                }
            }

            text("${indexInSection + 1} / $totalInSection", "text_position") {
                lp {
                    heightMode(SizeMode.MATCH_PARENT)
                    gravity(Gravity.CENTER)
                    weight(1f)
                }

                textSize = 6.5f
                alpha = 0.7f
                gravity = Gravity.CENTER
            }

            button("button_next") {
                lp {
                    size(15f, 15f)
                }

                tooltipText = L10n["app.academy.tutorial.next"]

                image(R.textures.gui.icon.arrow_foward, "icon")

                onClick {
                    val nextIndex = if (indexInSection >= currentNavPages.lastIndex) 0 else indexInSection + 1
                    openPage(currentNavPages[nextIndex].id, false)
                }
            }
        }

        fun createArticle(page: TutorialCatalog.Page): FrameLayoutWidget = standaloneFrame {
            lp {
                sizeMode(SizeMode.MATCH_PARENT)
            }

            val panel = scrollPanel(name = "scroll") {
                lp {
                    matchParent()
                    padding(6f, 5f, 9f, 5f)
                }

                scrollSpeed(18f)

                column("content", spacing = 4f) {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        heightMode(SizeMode.WRAP_CONTENT)
                    }

                    val eyebrow = if (page.stage != null && page.stage > 0) {
                        "${L10n[page.keyEyebrow]} · ${
                            page.stage.toString().padStart(2, '0')
                        }/${TutorialCatalog.TOTAL_STAGES.toString().padStart(2, '0')}"
                    } else {
                        L10n[page.keyEyebrow]
                    }

                    labelArticle(eyebrow, "label_eyebrow", R.ui.tutorial.font_body, 0.70f, 9f)

                    labelArticle(L10n[page.keyTitle], "text_title", R.ui.tutorial.font_subtitle, 1f, 13f)

                    fill(R.ui.tutorial.rule_medium, "rule") {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            height(1f)
                        }
                    }

                    row("brief_box", spacing = 4f) {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            heightMode(SizeMode.WRAP_CONTENT)
                        }

                        background = ColorDrawable(R.ui.tutorial.row_fill)

                        fill(R.ui.tutorial.progression_blue, "accent") {
                            lp {
                                width(2f)
                                heightMode(SizeMode.MATCH_PARENT)
                            }
                        }

                        text(L10n[page.keyBrief], "text_brief") {
                            lp {
                                heightMode(SizeMode.WRAP_CONTENT)
                                padding(2f, 3f, 4f, 3f)
                                weight(1f)
                            }

                            textSize = R.ui.tutorial.font_body
                            singleLine = false
                            alpha = 0.92f
                        }
                    }

                    page.keysBody.forEachIndexed { bodyIndex, key ->
                        text(L10n[key], "text_body_$bodyIndex") {
                            lp {
                                widthMode(SizeMode.MATCH_PARENT)
                                heightMode(SizeMode.WRAP_CONTENT)
                            }

                            textSize = R.ui.tutorial.font_body
                            singleLine = false
                            alpha = 0.85f
                        }
                    }

                    val related = page.relatedPageIds.mapNotNull(TutorialCatalog::pageById)
                    if (related.isNotEmpty()) {
                        fill(R.ui.tutorial.rule_soft, "rule_related") {
                            lp {
                                widthMode(SizeMode.MATCH_PARENT)
                                height(1f)
                                margin(0f, 2f, 0f, 0f)
                            }
                        }

                        labelArticle(L10n["app.academy.tutorial.related"], "label_related", 5.8f, 0.68f, 9f)

                        column("related_rows", spacing = 2f) {
                            lp {
                                widthMode(SizeMode.MATCH_PARENT)
                                heightMode(SizeMode.WRAP_CONTENT)
                            }

                            related.chunked(2).forEachIndexed { rowIdx, pair ->
                                row("related_row_$rowIdx", spacing = 3f) {
                                    lp {
                                        widthMode(SizeMode.MATCH_PARENT)
                                        height(13f)
                                    }

                                    pair.forEach { target ->
                                        button("jump_${target.id}") {
                                            lp {
                                                heightMode(SizeMode.MATCH_PARENT)
                                                weight(1f)
                                            }

                                            background = chipDrawable()
                                            text("→ ${L10n[target.keyNav]}", "label") {
                                                lp {
                                                    matchParent()
                                                    padding(3f, 0f)
                                                    gravity(Gravity.CENTER_LEFT)
                                                }

                                                textSize = 5.8f
                                                gravity = Gravity.CENTER_LEFT
                                            }
                                            onClick {
                                                openPage(target.id, true)
                                            }
                                        }
                                    }

                                    if (pair.size == 1) {
                                        empty("pad") {
                                            lp {
                                                heightMode(SizeMode.MATCH_PARENT)
                                                weight(1f)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            scrollBar(panel, Orientation.VERTICAL, "scroll_bar") {
                lp {
                    width(3f)
                    heightMode(SizeMode.MATCH_PARENT)
                    gravity(Gravity.RIGHT)
                    margin(0f, 5f, 2f, 5f)
                }

                trackColor(0x20000000)
                thumbColor(0xA0FFFFFF.toInt())
            }
        }

        fun createPreview(page: TutorialCatalog.Page): LinearLayoutWidget = standaloneColumn(spacing = 3f) {
            lp {
                sizeMode(SizeMode.MATCH_PARENT)
                padding(6f, 5f)
            }

            val previewHeaderKey = when {
                page.isFusion -> "app.academy.tutorial.fusion_label"
                page.recipes.isNotEmpty() && page.recipes.first().isOmniCrafting -> "app.academy.tutorial.omni_recipe"
                page.recipes.size > 1 -> "app.academy.tutorial.multiblock_recipe"
                page.recipes.isNotEmpty() -> "app.academy.tutorial.recipe"
                else -> "app.academy.tutorial.preview"
            }

            labelArticle(L10n[previewHeaderKey], "label_preview", R.ui.tutorial.font_body, 0.70f, 9f)

            when {
                page.isFusion -> addPreviewFusion()
                page.recipes.isNotEmpty() -> addPreviewRecipes(page)
                page.stage != null -> addPreviewStage(page)
                page.id == "project" -> addPreviewProject(page)
                else -> addPreviewText(page)
            }

            empty("spacer") {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    weight(1f)
                }
            }

            add("navigation", createNavigationPreview())
        }

        fun updateSectionTabVisuals() {
            TutorialCatalog.Section.entries.forEach { section ->
                val active = section == currentSection
                sectionButtons[section]?.isSelected = active
                sectionBars[section]?.visibility = if (active) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
            }
        }

        fun rebuildNavList(section: TutorialCatalog.Section, selectedId: String) {
            currentSection = section
            currentNavPages = TutorialCatalog.pagesIn(section)
            val navButtons = mutableListOf<RadioButtonWidget>()
            containerNavList.clearChildren()

            lateinit var group: RadioGroupWidget
            containerNavList.apply {
                val panel = scrollPanel(name = "scroll") {
                    lp {
                        matchParent()
                        paddingRight(5f)
                    }

                    scrollSpeed(15f)

                    group = radioGroup("group_nav") {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            heightMode(SizeMode.WRAP_CONTENT)
                        }

                        orientation = Orientation.VERTICAL
                        spacing = 2f

                        currentNavPages.forEach { page ->
                            navButtons.add(radio(page.id) {
                                lp {
                                    widthMode(SizeMode.MATCH_PARENT)
                                    height(13f)
                                }

                                background = StateListDrawable().apply {
                                    addState(Widget.SELECTED, ColorDrawable(0x661177D6))
                                    addState(Widget.PRESSED, ColorDrawable(0x4FFFFFFF))
                                    addState(Widget.FOCUSED, ColorDrawable(0x38FFFFFF))
                                    addState(Widget.HOVERED, ColorDrawable(0x28FFFFFF))
                                    setDefault(ColorDrawable(0x10000000))
                                }

                                text(L10n[page.keyNav], "text") {
                                    lp {
                                        sizeMode(SizeMode.MATCH_PARENT)
                                        padding(4f, 1f, 3f, 1f)
                                        gravity(Gravity.CENTER_LEFT)
                                    }

                                    textSize = 6.5f
                                    alpha = 0.88f
                                    gravity = Gravity.CENTER_LEFT
                                }
                            })
                        }
                    }
                }

                scrollBar(panel, Orientation.VERTICAL, "scroll_bar") {
                    lp {
                        width(3f)
                        heightMode(SizeMode.MATCH_PARENT)
                        gravity(Gravity.RIGHT)
                    }

                    trackColor(0x20000000)
                    thumbColor(0x90FFFFFF.toInt())
                }
            }

            currentNavButtons = navButtons
            currentNavGroup = group

            group.onSelectionChanged = Consumer { button ->
                if (!suppressNavCallback && button.id in currentNavPages.indices) {
                    openPage(currentNavPages[button.id].id, false)
                }
            }

            val targetIdx = currentNavPages.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
            suppressNavCallback = true
            if (targetIdx in navButtons.indices) {
                group.selectButton(navButtons[targetIdx])
            }
            suppressNavCallback = false
            updateSectionTabVisuals()
        }

        refreshPreview = {
            containerPreview.clearChildren()
            containerPreview.add("page", createPreview(currentPage))
        }

        openPage = { pageId, recordHistory ->
            val target = TutorialCatalog.pageById(pageId)
            if (target != null) {
                if (recordHistory && target.id != currentPage.id) {
                    history.addLast(currentPage.id)
                    while (history.size > 24) history.removeFirst()
                }
                if (target.id != currentPage.id) {
                    activeVariantIndex = 0
                }
                val sectionChanged = target.section != currentSection || currentNavPages.isEmpty()
                currentPage = target
                if (sectionChanged) {
                    rebuildNavList(target.section, target.id)
                } else {
                    val idx = currentNavPages.indexOfFirst { it.id == target.id }
                    if (idx in currentNavButtons.indices) {
                        suppressNavCallback = true
                        currentNavGroup?.selectButton(currentNavButtons[idx])
                        suppressNavCallback = false
                    }
                    updateSectionTabVisuals()
                }

                buttonHistoryBack.visibility =
                    if (history.isEmpty()) Widget.Visibility.GONE else Widget.Visibility.VISIBLE
                val globalIndex = TutorialCatalog.pages.indexOfFirst { it.id == target.id } + 1
                labelPositionHeader.text = "$globalIndex/${TutorialCatalog.pages.size}"

                containerArticle.clearChildren()
                containerPreview.clearChildren()
                containerArticle.add("page", createArticle(target))
                containerPreview.add("page", createPreview(target))
            }
        }

        row("header", spacing = 3f) {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(17f)
                padding(2f, 1f, 4f, 0f)
            }

            button("button_back") {
                lp {
                    size(15f, 15f)
                    gravity(Gravity.CENTER_VERTICAL)
                }

                tooltipText = L10n["app.academy.tutorial.close"]
                onClick { onBack() }
                image(R.textures.gui.icon.arrow_back, "icon")
            }

            buttonHistoryBack = button("button_history_back") {
                lp {
                    size(34f, 13f)
                    gravity(Gravity.CENTER_VERTICAL)
                }

                visibility = Widget.Visibility.GONE
                background = chipDrawable()
                text(L10n["app.academy.tutorial.back_history"], "label") {
                    lp {
                        matchParent()
                        gravity(Gravity.CENTER)
                    }

                    textSize = 5.8f
                    gravity = Gravity.CENTER
                }
                onClick {
                    if (history.isNotEmpty()) {
                        val previousId = history.removeLast()
                        openPage(previousId, false)
                    }
                }
            }

            text(L10n["app.academy.tutorial.title"], "text_title") {
                lp {
                    height(15f)
                    gravity(Gravity.CENTER)
                    weight(1f)
                }

                textSize = 7.5f
                gravity = Gravity.CENTER
            }

            labelPositionHeader = text("1/${TutorialCatalog.pages.size}", "text_total") {
                lp {
                    width(24f)
                    height(15f)
                    gravity(Gravity.CENTER_RIGHT)
                }

                textSize = 6f
                alpha = 0.62f
                gravity = Gravity.CENTER_RIGHT
            }
        }

        row("section_tabs", spacing = 2f) {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(14f)
                padding(4f, 0f)
            }

            TutorialCatalog.Section.entries.forEach { section ->
                val tab = button("tab_${section.id}") {
                    lp {
                        heightMode(SizeMode.MATCH_PARENT)
                        weight(1f)
                    }

                    background = StateListDrawable().apply {
                        addState(Widget.SELECTED, ColorDrawable(0x401177D6))
                        addState(Widget.PRESSED, ColorDrawable(0x50FFFFFF))
                        addState(Widget.HOVERED, ColorDrawable(0x28FFFFFF))
                        setDefault(ColorDrawable(0x18000000))
                    }

                    text(L10n[section.keyLabel], "label") {
                        lp {
                            matchParent()
                            gravity(Gravity.CENTER)
                        }

                        textSize = 6.2f
                        gravity = Gravity.CENTER
                    }

                    val bar = fill(R.ui.tutorial.progression_blue, "active_bar") {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            height(1.5f)
                            gravity(Gravity.BOTTOM)
                        }

                        visibility = Widget.Visibility.GONE
                    }
                    sectionBars[section] = bar
                    onClick {
                        val firstInSection = TutorialCatalog.pagesIn(section).firstOrNull()
                        if (firstInSection != null && currentSection != section) {
                            openPage(firstInSection.id, true)
                        }
                    }
                }
                sectionButtons[section] = tab
            }
        }

        fill(R.ui.tutorial.rule_strong, "rule_header") {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(1f)
                padding(2f, 0f)
            }
        }

        row("body", spacing = 1f) {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                weight(1f)
            }

            column("navigation", spacing = 2f) {
                lp {
                    width(R.ui.tutorial.nav_width)
                    heightMode(SizeMode.MATCH_PARENT)
                    padding(4f, 4f, 3f, 4f)
                }

                background = ColorDrawable(R.ui.tutorial.row_fill)

                text(L10n["app.academy.tutorial.index"], "label_index") {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(9f)
                        gravity(Gravity.CENTER_LEFT)
                    }

                    textSize = 6.5f
                    alpha = 0.65f
                    gravity = Gravity.CENTER_LEFT
                }

                fill(R.ui.tutorial.rule_soft, "rule") {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(1f)
                    }
                }

                containerNavList = frame("area_entries") {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        weight(1f)
                    }
                }
            }

            fill(R.ui.tutorial.rule_faint, "rule_navigation") {
                lp {
                    width(1f)
                    heightMode(SizeMode.MATCH_PARENT)
                    paddingBottom(4f)
                }
            }

            containerArticle = frame("article") {
                lp {
                    heightMode(SizeMode.MATCH_PARENT)
                    weight(1f)
                }
            }

            fill(R.ui.tutorial.rule_faint, "rule_preview") {
                lp {
                    width(1f)
                    heightMode(SizeMode.MATCH_PARENT)
                    paddingBottom(4f)
                }
            }

            containerPreview = frame("preview") {
                lp {
                    width(R.ui.tutorial.preview_width)
                    heightMode(SizeMode.MATCH_PARENT)
                }

                background = ColorDrawable(R.ui.tutorial.plane_preview)
            }
        }

        openPage(TutorialCatalog.pages.first().id, false)
    }
}
