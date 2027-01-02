package org.academy.internal.client.ability.meltdowner

import org.academy.internal.client.gui.AcademyGuiFont
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import org.academy.internal.client.gui.chrome.SkillChromeDraw
import org.academy.internal.client.gui.chrome.SkillGuiTokens
import org.academy.internal.client.gui.chrome.SkillPanelScaffold
import org.academy.internal.client.gui.chrome.SkillTypography
import org.academy.api.client.gui.screen.UiScreen
import org.academy.api.client.input.InputSystem
import org.academy.api.server.ability.spatial.SpatialTransferOperations.Status
import org.academy.internal.common.ability.meltdowner.skills.lv5.ZeroDimensionPoint
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferData.*
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferData.Target
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferPackets.Action
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferPackets.Command
import org.academy.internal.common.gui.AcademyTextStyle
import java.util.*
import java.util.function.Supplier

class ZeroDimensionTransferScreen(private var state: State) : UiScreen(text("title"), AcademyGuiFont.get()) {
    private enum class Page { HOME, DIMENSIONS, MARKS, SELECTION, CONSENT, REVIEW }

    private enum class Style { ACTION, SELECTED, PRIMARY }

    private var draft = editable(state.settings())
    private var page = if (inSession(state)) Page.REVIEW else Page.HOME
    private var pending: Action? = null
    private val edits = HashMap<String, String>()
    private val inputs = ArrayList<Field>()
    private val controls = ArrayList<Control>()
    private val labels = ArrayList<Label>()
    private var error: Component? = null
    private var confirmDelete = -1
    private var left = 0
    private var top = 0
    private var panelWidth = 0
    private var panelHeight = 0
    private var contentLeft = 0
    private var contentWidth = 0
    private var bodyTop = 0
    private var bodyBottom = 0
    private var rowHeight = 0
    private var rows = 0
    private var scroll = 0
    private var useSidebar = false

    fun accept(next: State) {
        val previous = state
        state = next

        val acknowledged = if (next.message().isEmpty()) null else pending
        if (acknowledged != null) pending = null
        val success = "settings_saved" == next.message()

        val settingsChanged = previous.settings() != next.settings()
        if (settingsChanged || success) {
            draft = editable(next.settings())
            edits.keys.removeIf { key -> key != "mark_name" && key != "player" }
        }
        var nextPage = page
        if (inSession(next)) nextPage = Page.REVIEW
        else if (page == Page.REVIEW || success && acknowledged == Action.LOAD_MARK) nextPage = Page.HOME
        val previousSession = previous.session()
        val nextSession = next.session()
        val sessionChanged = previousSession?.status() != nextSession?.status()
        if (nextPage != page || sessionChanged) scroll = 0
        page = nextPage
        val choicesChanged = previousSession != null && nextSession != null &&
                previousSession.candidates() != nextSession.candidates()
        if (acknowledged != null || success || sessionChanged || choicesChanged || settingsChanged ||
            previous.marks() != next.marks() || previous.consent() != next.consent() ||
            previous.dimensions() != next.dimensions() || previous.enabled() != next.enabled()
        ) {
            error = null
            confirmDelete = -1
            if (minecraft.gui.screen() === this) rebuild()
        }
        if (success && acknowledged == Action.SAVE && minecraft.gui.screen() === this) super.onClose()
    }

    override fun onInit() {
        rebuild()
    }

    @JvmRecord
    data class FrameLayout(val panelWidth: Int, val panelHeight: Int, val useSidebar: Boolean)

    private fun rebuild() {
        setFocused(null)
        clearWidgets()
        root.clearChildren()
        controls.clear()
        inputs.clear()
        labels.clear()
        rows = 0
        val frame = computeFrameLayout(width, height, page == Page.REVIEW)
        panelWidth = frame.panelWidth
        panelHeight = frame.panelHeight
        left = (width - panelWidth) / 2
        top = (height - panelHeight) / 2
        useSidebar = frame.useSidebar
        rowHeight = if (panelHeight >= 220) ROW_STANDARD else ROW_COMPACT
        contentLeft = if (useSidebar) left + SIDEBAR_WIDTH + 16 else left + 10
        contentWidth = (left + panelWidth - 10) - contentLeft
        bodyTop = top + (if (useSidebar) 30 else (if (page == Page.HOME) 52 else 30))
        bodyBottom = top + panelHeight - 44

        if (useSidebar) {
            buildSidebar()
        }
        when (page) {
            Page.HOME -> {
                if (!useSidebar) for (mode in Mode.entries) {
                    fixed(
                        mode.ordinal, 3, top + 28, name("mode", mode),
                        if (mode == draft.mode()) Style.SELECTED else Style.ACTION
                    ) { chooseMode(mode) }
                }
                home()
            }

            Page.DIMENSIONS -> dimensions()
            Page.MARKS -> marks()
            Page.SELECTION -> selection()
            Page.CONSENT -> consent()
            Page.REVIEW -> review()
        }
        footer()
        scroll = scroll.coerceIn(0, maxScroll())
        if (maxScroll() > 0) {
            scrollButton(false)
            scrollButton(true)
        }
        layout()
    }

    private fun buildSidebar() {
        val sx = left + 8
        var sy = top + 30
        for (mode in Mode.entries) {
            val selected = page == Page.HOME && mode == draft.mode()
            val btn = addControl(
                -1, sx, SIDEBAR_WIDTH, name("mode", mode),
                if (selected) Style.SELECTED else Style.ACTION
            ) { chooseMode(mode) }
            btn.setY(sy)
            sy += 20
        }
        sy += 8
        if (draft.mode() != Mode.CUT) {
            val marksBtn = addControl(
                -1, sx, SIDEBAR_WIDTH, text("page.marks"),
                if (page == Page.MARKS) Style.SELECTED else Style.ACTION
            ) { go(Page.MARKS) }
            marksBtn.setY(sy)
            sy += 20
            val geometry = draft.mode() == Mode.FETCH || draft.target() == Target.BLOCKS
            if (geometry) {
                val selBtn = addControl(
                    -1, sx, SIDEBAR_WIDTH, text("page.selection"),
                    if (page == Page.SELECTION) Style.SELECTED else Style.ACTION
                ) { go(Page.SELECTION) }
                selBtn.setY(sy)
                sy += 20
            }
        }
        val consentBtn = addControl(
            -1, sx, SIDEBAR_WIDTH, text("page.consent"),
            if (page == Page.CONSENT) Style.SELECTED else Style.ACTION
        ) { go(Page.CONSENT) }
        consentBtn.setY(sy)
    }

    private fun go(next: Page) {
        page = next
        scroll = 0
        confirmDelete = -1
        error = null
        rebuild()
    }

    private fun chooseMode(mode: Mode) {
        draft = editable(draft.mode(mode))
        go(Page.HOME)
    }

    private fun chooseTarget(target: Target) {
        draft = withTarget(draft, target)
        go(Page.HOME)
    }

    private fun home() {
        if (draft.mode() == Mode.CUT) {
            label(0, text("cut_hint", InputSystem.formatKeyBinding(ZeroDimensionPoint.Client.KEY)))
            if (!useSidebar) {
                action(1, 0, 1, text("page.consent")) { go(Page.CONSENT) }
            }
            return
        }
        val fetch = draft.mode() == Mode.FETCH
        val count = if (fetch) 2 else 3
        for (i in 0 until count) {
            val target = Target.entries[i]
            control(
                0,
                i,
                count,
                name("target", target),
                if (target == draft.target()) Style.SELECTED else Style.ACTION
            ) { chooseTarget(target) }
        }
        label(1, routeHint())
        input(
            "dimension",
            2,
            0,
            2,
            draft.remote().dimension(),
            128,
            text(if (fetch) "remote_source" else "remote_destination")
        )
        action(2, 1, 2, text("dimensions")) { go(Page.DIMENSIONS) }
        input("x", 3, 0, 3, number(draft.remote().x()), 24)
        input("y", 3, 1, 3, number(draft.remote().y()), 24)
        input("z", 3, 2, 3, number(draft.remote().z()), 24)
        if (useSidebar) {
            action(4, 0, 2, text("record_current")) { send(Action.RECORD_CURRENT, "", -1, null) }
            action(4, 1, 2, text("record_aim")) { pick(Action.RECORD_AIM) }
        } else {
            action(4, 0, 3, text("page.marks")) { go(Page.MARKS) }
            action(4, 1, 3, text("record_current")) { send(Action.RECORD_CURRENT, "", -1, null) }
            action(4, 2, 3, text("record_aim")) { pick(Action.RECORD_AIM) }
            val geometry = fetch || draft.target() == Target.BLOCKS
            if (geometry) action(5, 0, 2, text("page.selection")) { go(Page.SELECTION) }
            action(5, if (geometry) 1 else 0, if (geometry) 2 else 1, text("page.consent")) { go(Page.CONSENT) }
        }
    }

    private fun routeHint(): Component =
        text(draft.mode().name.lowercase() + "_" + draft.target().name.lowercase() + "_hint")

    private fun dimensions() {
        for (i in state.dimensions().indices) {
            val dimension = state.dimensions()[i]
            val current = dimension == edits.getOrDefault("dimension", draft.remote().dimension())
            control(i, 0, 1, Component.literal(dimension), if (current) Style.SELECTED else Style.ACTION) {
                edits.put("dimension", dimension)
                go(Page.HOME)
            }
        }
    }

    private fun selection() {
        var row = 0
        val fetch = draft.mode() == Mode.FETCH
        if (fetch) {
            label(row++, text("offsets"))
            input("forward", row, 0, 3, number(draft.forward()), 16)
            input("up", row, 1, 3, number(draft.up()), 16)
            input("side", row++, 2, 3, number(draft.side()), 16)
        }
        if (draft.target() != Target.BLOCKS) return
        val span = state.maximumSpan()
        label(row++, text("capacity", "$span×$span×$span"))
        if (fetch) {
            input("width", row, 0, 3, draft.width().toString(), 1)
            input("height", row, 1, 3, draft.height().toString(), 1)
            input("depth", row++, 2, 3, draft.depth().toString(), 1)
        } else {
            label(row++, text("first", coordinate(draft.first())))
            label(row++, text("second", coordinate(draft.second())))
            action(row, 0, 2, text("pick_first")) { pick(Action.CORNER_FIRST) }
            action(row++, 1, 2, text("pick_second")) { pick(Action.CORNER_SECOND) }
            action(row++, 0, 1, text("clear_selection")) { send(Action.CLEAR_CORNERS, "", -1, null) }
        }
        action(row, 0, 1, text("rotation", draft.rotation() * 90)) {
            draft = Settings(
                draft.mode(), draft.target(), draft.remote(), draft.width(), draft.height(), draft.depth(),
                (draft.rotation() + 1) % 4, draft.forward(), draft.up(), draft.side(), draft.first(), draft.second()
            )
            rebuild()
        }
    }

    private fun marks() {
        input("mark_name", 0, 0, 2, "", 32)
        val add = control(0, 1, 2, text("add_mark"), Style.ACTION) {
            send(
                Action.SAVE_MARK,
                edits.getOrDefault("mark_name", ""),
                state.marks().size,
                null
            )
        }
        add.available = state.marks().size < 8 && state.enabled()
        if (state.marks().isEmpty()) label(1, text("marks_empty"))
        for (i in state.marks().indices) {
            val slot = i
            val mark = state.marks()[slot]
            val row = 1 + i
            addControl(
                row, x(0, 1), cell(1) - 2 * cell(5) - 4,
                Component.literal(mark.name() + "   " + coordinate(mark.point())), Style.ACTION
            ) { send(Action.LOAD_MARK, "", slot, null) }
            action(row, 3, 5, text("replace_mark")) {
                val title = edits.getOrDefault("mark_name", "")
                send(Action.SAVE_MARK, if (title.isBlank()) mark.name() else title, slot, null)
            }
            action(row, 4, 5, text(if (confirmDelete == slot) "confirm_delete" else "delete_mark")) {
                if (confirmDelete == slot) send(Action.DELETE_MARK, "", slot, null)
                else {
                    confirmDelete = slot; rebuild()
                }
            }
        }
    }

    private fun consent() {
        input("player", 0, 0, 2, "", 32)
        action(0, 1, 2, text("consent_toggle")) {
            send(
                Action.CONSENT,
                edits.getOrDefault("player", "").trim(),
                -1,
                null
            )
        }
        label(1, text("consent_hint"))
        if (state.consent().isEmpty()) label(2, text("permissions_empty"))
        for (i in state.consent().indices) label(i + 2, Component.literal(state.consent()[i]))
    }

    private fun reviewSession(): Session = checkNotNull(state.session())

    private fun review() {
        val session = reviewSession()
        label(0) { text("source", coordinate(reviewSession().source())) }
        label(1) { text("destination", coordinate(reviewSession().destination())) }
        var row = 2
        session.quote()?.let { label(row++, text("quote", number(it.cp().toDouble()), it.iterationPoints())) }
        if (session.status() == Status.SELECTING) {
            label(row++, text("candidate_hint"))
            for (candidate in session.candidates()) {
                action(row++, 0, 1, Component.literal(candidate.name())) { send(Action.SELECT, "", -1, candidate.id()) }
            }
        }
    }

    private fun footer() {
        val y = top + panelHeight - 24
        if (page == Page.REVIEW) {
            fixed(0, 2, y, text("cancel"), Style.ACTION) { send(Action.CANCEL, "", -1, null) }
            if (reviewSession().status() == Status.READY) {
                fixed(1, 2, y, text("commit"), Style.PRIMARY) { send(Action.COMMIT, "", -1, null) }
            }
        } else if (page == Page.HOME) {
            val transfer = draft.mode() != Mode.CUT
            fixed(0, if (transfer) 2 else 1, y, text("equip"), if (transfer) Style.ACTION else Style.PRIMARY) {
                send(
                    Action.SAVE,
                    "",
                    -1,
                    null
                )
            }.available = state.enabled()
            if (transfer) {
                val preview = fixed(1, 2, y, text("prepare"), Style.PRIMARY) { send(Action.PREPARE, "", -1, null) }
                preview.available = state.enabled()
                preview.setTooltip(Tooltip.create(AcademyTextStyle.apply(text("prepare_fee"))))
            }
        } else fixed(0, 1, y, text("back"), Style.ACTION) { go(Page.HOME) }
    }

    private fun pick(action: Action) {
        draft = settings(action)
        ZeroDimensionTransferClient.beginPick(action, draft)
    }

    fun submitWorldPick(action: Action, settings: Settings) {
        pending = action
        layout()
        ZeroDimensionTransferClient.send(Command(action, settings, "", -1, null, null))
    }

    private fun send(action: Action, argument: String, slot: Int, target: UUID?) {
        if (pending != null) return
        val usesDraft = page != Page.REVIEW && action != Action.CONSENT
        val settings = if (usesDraft) settings(action) else null
        pending = action
        layout()
        ZeroDimensionTransferClient.send(
            Command(
                action, settings, argument, slot,
                state.session()?.id(), target
            )
        )
    }

    private fun settings(action: Action): Settings {
        if (draft.mode() == Mode.CUT) return draft
        val fetch = draft.mode() == Mode.FETCH
        var remote = draft.remote()
        if (action != Action.LOAD_MARK && action != Action.RECORD_CURRENT && action != Action.RECORD_AIM) {
            val dimension = edits.getOrDefault("dimension", remote.dimension()).trim()
            if (dimension.isEmpty() || Identifier.tryParse(dimension) == null) throw invalid("dimension")
            remote = Point(
                dimension, numeric("x", remote.x(), -30000000, 30000000),
                numeric("y", remote.y(), -1000000, 1000000), numeric("z", remote.z(), -30000000, 30000000)
            )
        }
        var forward = draft.forward()
        var up = draft.up()
        var side = draft.side()
        var w = draft.width()
        var h = draft.height()
        var d = draft.depth()
        if (fetch) {
            forward = numeric("forward", forward, 1, 8)
            up = numeric("up", up, -8, 8)
            side = numeric("side", side, -8, 8)
            if (forward * forward + up * up + side * side > 64) throw invalid("offsets")
            if (draft.target() == Target.BLOCKS) {
                w = span("width", w); h = span("height", h); d = span("depth", d)
            }
        }
        return Settings(
            draft.mode(),
            draft.target(),
            remote,
            w,
            h,
            d,
            draft.rotation(),
            forward,
            up,
            side,
            draft.first(),
            draft.second()
        )
    }

    private fun numeric(key: String, fallback: Double, min: Int, max: Int): Double {
        val value = edits.getOrDefault(key, fallback.toString()).trim().toDoubleOrNull() ?: throw invalid(key)
        if (!value.isFinite() || value < min || value > max) throw invalid(key)
        return value
    }

    private fun span(key: String, fallback: Int): Int {
        val value = numeric(key, fallback.toDouble(), 1, state.maximumSpan())
        if (value != Math.rint(value)) throw invalid(key)
        return value.toInt()
    }

    private fun invalid(key: String): IllegalArgumentException =
        IllegalArgumentException(text("field_error", text(key)).string)

    private fun cell(columns: Int): Int = Math.max(12, (contentWidth - 16) / columns)

    private fun x(column: Int, columns: Int): Int = contentLeft + column * cell(columns)

    private fun visibleRows(): Int = Math.max(1, (bodyBottom - bodyTop) / rowHeight)

    private fun maxScroll(): Int = Math.max(0, rows - visibleRows())

    private fun label(row: Int, text: Component) {
        label(row) { text }
    }

    private fun label(row: Int, text: Supplier<Component>) {
        labels.add(Label(row, text))
        rows = Math.max(rows, row + 1)
    }

    private fun input(key: String, row: Int, col: Int, cols: Int, fallback: String, limit: Int) {
        input(key, row, col, cols, fallback, limit, text(key))
    }

    private fun input(
        key: String,
        row: Int,
        col: Int,
        cols: Int,
        fallback: String,
        limit: Int,
        label: Component
    ) {
        val input = EditBox(font, x(col, cols), 0, cell(cols) - 6, 12, text(key))
        input.setMaxLength(limit)
        input.setBordered(false)
        input.setTextColor(0xFFFFFFFF.toInt())
        input.setValue(edits.getOrDefault(key, fallback))
        input.setResponder { value -> edits.put(key, value); error = null }
        inputs.add(Field(input, row, label))
        addRenderableWidget(input)
        rows = Math.max(rows, row + 1)
    }

    private fun action(row: Int, col: Int, cols: Int, title: Component, run: Runnable) {
        control(row, col, cols, title, Style.ACTION, run)
    }

    private fun control(row: Int, col: Int, cols: Int, title: Component, style: Style, run: Runnable): Control {
        return addControl(row, x(col, cols), cell(cols) - 4, title, style, run)
    }

    private fun fixed(col: Int, cols: Int, y: Int, title: Component, style: Style, run: Runnable): Control {
        val button = addControl(-1, x(col, cols), cell(cols) - 4, title, style, run)
        button.setY(y)
        return button
    }

    private fun addControl(row: Int, x: Int, width: Int, title: Component, style: Style, run: Runnable): Control {
        val control = Control(x, Math.max(8, width), title, style, row) {
            try {
                error = null
                run.run()
            } catch (invalid: IllegalArgumentException) {
                error = Component.literal(invalid.message.orEmpty())
            }
        }
        controls.add(control)
        addRenderableWidget(control)
        if (row >= 0) rows = Math.max(rows, row + 1)
        return control
    }

    private fun scrollButton(down: Boolean) {
        val button = addControl(
            -1,
            left + panelWidth - 19,
            14,
            text(if (down) "scroll_down" else "scroll_up"),
            Style.ACTION
        ) { scrollBy(if (down) 1 else -1) }
        button.symbol = if (down) "▾" else "▴"
        button.setTooltip(Tooltip.create(AcademyTextStyle.apply(button.message)))
        button.setY(if (down) bodyBottom - 17 else bodyTop)
    }

    private fun scrollBy(delta: Int) {
        scroll = (scroll + delta).coerceIn(0, maxScroll())
        layout()
    }

    private fun layout() {
        for (field in inputs) {
            val input = field.input
            input.setY(bodyTop + (field.row - scroll) * rowHeight + 11)
            input.visible = visible(field.row)
            input.active = input.visible && pending == null
        }
        for (control in controls) {
            if (control.row >= 0) {
                control.setY(bodyTop + (control.row - scroll) * rowHeight + (rowHeight - 17) / 2)
                control.visible = visible(control.row)
            }
            control.active = control.visible && control.available && pending == null
            if (control.symbol != null) control.active =
                control.active && (if ((control.symbol == "▴")) scroll > 0 else scroll < maxScroll())
        }
        val widget = focused
        if (widget is AbstractWidget && !widget.visible) focused = null
    }

    private fun visible(row: Int): Boolean = row >= scroll && row < scroll + visibleRows()

    override fun mouseClicked(e: MouseButtonEvent, isDoubleClick: Boolean): Boolean {
        if (e.button() == InputConstants.MOUSE_BUTTON_LEFT && maxScroll() > 0) {
            val trackTop = bodyTop + 19
            val trackBottom = bodyBottom - 19
            val trackH = trackBottom - trackTop
            val trackX = left + panelWidth - 14
            if (trackH >= 12 && e.x() >= trackX - 2 && e.x() < trackX + 6 &&
                e.y() >= trackTop && e.y() < trackBottom
            ) {
                val ratio = (e.y() - trackTop) / trackH.toDouble()
                scroll = Math.round(ratio * maxScroll()).toInt().coerceIn(0, maxScroll())
                layout()
                return true
            }
        }
        val handled = super.mouseClicked(e, isDoubleClick)

        if (getFocused() != null && !children().contains(getFocused())) {
            setFocused(null)
            setDragging(false)
        }
        return handled
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (maxScroll() > 0 && mouseX >= left && mouseX < left + panelWidth && mouseY >= bodyTop && mouseY < bodyBottom && scrollY != 0.0) {
            scrollBy(-Math.signum(scrollY).toInt())
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    override fun keyPressed(e: KeyEvent): Boolean {
        if (e.key() == InputConstants.KEY_ESCAPE && page != Page.HOME && page != Page.REVIEW) {
            go(Page.HOME)
            return true
        }
        if (e.key() == InputConstants.KEY_PAGEUP || e.key() == InputConstants.KEY_PAGEDOWN) {
            scrollBy((if (e.key() == InputConstants.KEY_PAGEUP) -1 else 1) * visibleRows())
            return true
        }
        return super.keyPressed(e)
    }

    override fun onClose() {
        if (inSession(state) || pending == Action.PREPARE) ZeroDimensionTransferClient.send(Command.action(Action.CANCEL))
        super.onClose()
    }

    override fun isPauseScreen(): Boolean = false

    private fun heading(): Component {
        return when (page) {
            Page.HOME -> title
            Page.MARKS -> text("page.marks")
            Page.REVIEW -> text("review")
            Page.CONSENT -> text("page.consent")
            Page.SELECTION -> text("page.selection")
            Page.DIMENSIONS -> text("dimensions")
        }
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        super.extractRenderState(graphics, mouseX, mouseY, a)
        SkillChromeDraw.drawTerminalFrame(graphics, left, top, panelWidth, panelHeight)
        SkillChromeDraw.drawTitleAccentTick(graphics, left + 8, top + 7, 10, SkillGuiTokens.ACCENT_MELTDOWNER)
        val headerLeft = left + 14
        val right = left + panelWidth - 10
        val titleY = SkillTypography.centerY(top + 2, 20, font)
        val meter = number(Math.floor(state.availableCp().toDouble())) + " CP"
        val meterWidth = font.width(meter)
        val titleBudget = Math.max(0, (right - meterWidth - 6) - headerLeft)
        SkillTypography.drawLabel(
            graphics, font, heading(), headerLeft, top + 2, titleBudget, 20,
            SkillGuiTokens.TEXT_PRIMARY, mouseX, mouseY
        )
        graphics.text(font, meter, right - meterWidth, titleY, SkillGuiTokens.ACCENT_MELTDOWNER, false)
        graphics.fill(left + 8, top + 24, right, top + 25, SkillGuiTokens.DIVIDER_STRONG)
        if (useSidebar) {
            val dividerX = left + SIDEBAR_WIDTH + 12
            graphics.fill(dividerX, top + 28, dividerX + 1, bodyBottom, SkillGuiTokens.DIVIDER_INNER)
            graphics.fill(left + 8, top + 93, left + 8 + SIDEBAR_WIDTH, top + 94, SkillGuiTokens.DIVIDER_INNER)
        }
        for (label in labels) if (visible(label.row)) {
            val rowY = bodyTop + (label.row - scroll) * rowHeight
            SkillTypography.drawLabel(
                graphics, font, label.text.get(), contentLeft, rowY,
                cell(1) - 4, rowHeight, SkillGuiTokens.TEXT_SECONDARY, mouseX, mouseY
            )
        }
        for (field in inputs) if (field.input.visible) {
            val input = field.input
            val fieldLabel = SkillTypography.ellipsize(font, field.label.string, input.width + 4)
            graphics.text(font, fieldLabel, input.x, input.y - 10, SkillGuiTokens.TEXT_SECONDARY, false)
            SkillChromeDraw.drawUnderlineInput(
                graphics, input.x - 2, input.y - 1,
                input.width + 3, 12, input.isFocused, false, SkillGuiTokens.ACCENT_MELTDOWNER
            )
            input.extractRenderState(graphics, mouseX, mouseY, a)
        }
        for (control in controls) if (control.visible) control.extractRenderState(graphics, mouseX, mouseY, a)
        if (maxScroll() > 0) {
            val trackTop = bodyTop + 19
            val trackBottom = bodyBottom - 19
            if (trackBottom - trackTop >= 12) {
                val frac = visibleRows() / Math.max(1, rows).toFloat()
                SkillChromeDraw.drawScrollBar(
                    graphics,
                    left + panelWidth - 14,
                    trackTop,
                    4,
                    trackBottom - trackTop,
                    scroll,
                    maxScroll(),
                    frac
                )
            }
        }
        graphics.fill(left + 8, bodyBottom + 1, right, bodyBottom + 2, SkillGuiTokens.DIVIDER_INNER)
        var status: Component? = error
        if (status == null && state.message().isNotEmpty()) status =
            Component.translatable("message.academy.zero_transfer." + state.message())
        if (page == Page.REVIEW && status == null) status =
            Component.translatable("message.academy.zero_transfer." + reviewSession().detail())
        if (page == Page.REVIEW && reviewSession().status() == Status.CHARGING)
            status = text("review_progress", ZeroDimensionTransferClient.remaining())
        if (status == null && page == Page.HOME && draft.mode() != Mode.CUT) status = text("prepare_fee")
        if (status != null) {
            val statusColor = if (error != null) SkillGuiTokens.SEMANTIC_DANGER else SkillGuiTokens.TEXT_SECONDARY
            SkillTypography.drawLabel(
                graphics, font, status, left + 10, bodyBottom + 4,
                panelWidth - 20, 12, statusColor, mouseX, mouseY
            )
        }
    }

    private data class Field(val input: EditBox, val row: Int, val label: Component)

    private data class Label(val row: Int, val text: Supplier<Component>)

    private class Control(
        x: Int, width: Int, title: Component, val style: Style, val row: Int, run: Runnable
    ) : Button(x, 0, width, 17, title, { run.run() }, DEFAULT_NARRATION) {
        var available = true
        var symbol: String? = null

        init {
            if (AcademyGuiFont.get().width(title) > width - 6) {
                setTooltip(Tooltip.create(AcademyTextStyle.apply(title)))
            }
        }

        override fun extractContents(g: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
            val focus = isHoveredOrFocused
            val selected = style == Style.SELECTED
            val primary = style == Style.PRIMARY
            SkillChromeDraw.drawPlaneControl(
                g, x, y, width, height,
                active, selected, focus, primary, SkillGuiTokens.ACCENT_MELTDOWNER
            )
            val color =
                if (!active) SkillGuiTokens.TEXT_DISABLED else if (selected || focus || primary) SkillGuiTokens.TEXT_PRIMARY else SkillGuiTokens.TEXT_SECONDARY
            val font = AcademyGuiFont.get()
            val value = symbol ?: message.string
            val limit = Math.max(0, width - 8)
            val shown = SkillTypography.ellipsize(font, value, limit)
            val textY = SkillTypography.centerY(y, height, font)
            g.text(font, shown, x + (width - font.width(shown)) / 2, textY, color, false)
        }
    }

    companion object {
        private const val ROW_COMPACT = 22
        private const val ROW_STANDARD = 24
        private const val SIDEBAR_WIDTH = 96

        private fun inSession(state: State): Boolean {
            return when (state.session()?.status()) {
                Status.LOADING, Status.SELECTING, Status.CHARGING, Status.READY -> true
                else -> false
            }
        }

        private fun withTarget(s: Settings, target: Target): Settings {
            return Settings(
                s.mode(), target, s.remote(), s.width(), s.height(), s.depth(),
                s.rotation(), s.forward(), s.up(), s.side(), s.first(), s.second()
            )
        }

        private fun editable(s: Settings): Settings {
            return if (s.mode() == Mode.FETCH && s.target() == Target.SELF) withTarget(s, Target.ENTITY) else s
        }

        @JvmStatic
        fun computeFrameLayout(screenWidth: Int, screenHeight: Int, reviewPage: Boolean): FrameLayout {
            val bounds = SkillPanelScaffold.standardPanelBounds(screenWidth, screenHeight, 480, 268, 256, 152)
            val w = bounds.width
            val h = bounds.height
            val sidebar = w >= 384 && h >= 204 && !reviewPage
            return FrameLayout(w, h, sidebar)
        }

        private fun number(value: Double): String =
            if (value == Math.rint(value)) value.toLong().toString() else value.toString()

        private fun text(key: String, vararg args: Any): Component {
            return Component.translatable("screen.academy.zero_transfer." + key, *args)
        }

        private fun name(key: String, value: Enum<*>): Component = text(key + "." + value.name.lowercase())

        private fun coordinate(p: Point?): String {
            return if (p == null) "—" else p.dimension() + "  " + number(p.x()) + ", " + number(p.y()) + ", " + number(p.z())
        }
    }
}
