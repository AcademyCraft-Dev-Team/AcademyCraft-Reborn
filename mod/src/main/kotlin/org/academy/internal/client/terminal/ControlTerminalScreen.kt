package org.academy.internal.client.terminal

import net.minecraft.network.chat.Component
import net.neoforged.neoforge.client.network.ClientPacketDistributor
import org.academy.api.client.gui.drawable.ColorDrawable
import org.academy.api.client.gui.drawable.StateListDrawable
import org.academy.api.client.gui.event.OnClickListener
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.screen.UiScreen
import org.academy.api.client.gui.text.model.Ellipsize
import org.academy.api.client.gui.widget.ButtonWidget
import org.academy.api.client.gui.widget.FillWidget
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.LinearLayoutWidget
import org.academy.api.client.gui.widget.ScrollBarWidget
import org.academy.api.client.gui.widget.ScrollPanelWidget
import org.academy.api.client.gui.widget.TextInputWidget
import org.academy.api.client.gui.widget.TextWidget
import org.academy.api.client.gui.widget.ToggleButtonWidget
import org.academy.api.client.gui.widget.Widget
import org.academy.api.server.time.TemporalTimeline
import org.academy.internal.common.network.ControlTerminalPackets.Action
import org.academy.internal.common.network.ControlTerminalPackets.Ai
import org.academy.internal.common.network.ControlTerminalPackets.Mode
import org.academy.internal.common.network.ControlTerminalPackets.Operation
import org.academy.internal.common.network.ControlTerminalPackets.Options
import org.academy.internal.common.network.ControlTerminalPackets.Request
import org.academy.internal.common.network.ControlTerminalPackets.Result
import org.academy.internal.common.network.ControlTerminalPackets.RewindRequest
import org.academy.internal.common.network.ControlTerminalPackets.RewindState
import org.academy.internal.common.network.ControlTerminalPackets.Scope
import org.academy.internal.common.network.ControlTerminalPackets.State
import org.academy.internal.common.network.ControlTerminalPackets.Timeline
import java.math.BigDecimal
import java.util.Locale
import kotlin.math.min

class ControlTerminalScreen(initial: State) : UiScreen(Component.translatable("item.academy.academy_control_terminal")) {
    private var state = initial
    private var mode = initial.mode()
    private var ai = initial.ai()
    private var dimensionStep = stepText(initial.dimensionStep())
    private var entityStep = stepText(initial.entityStep())
    private var drops = initial.drops()
    private var group = initial.group()
    private var bypassProtection = initial.bypassProtection()
    private var faction = initial.faction()
    private var newFaction = ""
    private var dimension = initial.dimension().toString()
    private var x = coord(initial.x())
    private var y = coord(initial.y())
    private var z = coord(initial.z())
    private var target = ""
    private var destination = ""
    private var dropdown = false
    private var confirmRemoval = false
    private var rewind: RewindState? = null
    private var scope = Options.DEFAULT.scope()
    private var profile = Options.DEFAULT.profile()
    private var radius = ""
    private var ticks = ""
    private var speed = ""
    private var statusTicks = 0
    private lateinit var status: TextWidget
    private val playback = mutableMapOf<Operation, ButtonWidget>()
    private var contentWidth = 0f
    private lateinit var panel: FrameLayoutWidget
    private lateinit var body: FrameLayoutWidget
    private lateinit var feedback: TextWidget

    override fun isPauseScreen() = false
    override fun onInit() = rebuild()

    override fun tick() {
        super.tick()
        if (mode == Mode.REWIND && ++statusTicks >= 10) {
            statusTicks = 0
            ClientPacketDistributor.sendToServer(RewindRequest(Operation.STATUS, Options.DEFAULT, null))
        }
    }

    fun update(next: RewindState) {
        if (mode != Mode.REWIND) return
        val previous = rewind
        if (previous == null) {
            val options = next.options()
            scope = options.scope()
            profile = options.profile()
            radius = options.radius().toString()
            ticks = options.ticks().toString()
            speed = options.speed().toString()
        }
        rewind = next
        if (previous == null || previous.selected() != next.selected() ||
            previous.timelines().map { it.id() } != next.timelines().map { it.id() }) {
            rebuild()
        } else {
            updateStatus(next.timelines().find { it.id() == next.selected() })
        }
        if (next.result() == Result.SAVED && next.options().profile() == TemporalTimeline.Profile.WORLD) {
            feedback.text = label("rewind.world_warning")
        } else if (next.result() != Result.NONE) {
            feedback.text = resultText(next.result())
        }
    }

    fun update(next: State) {
        val refresh = state.factions() != next.factions() || state.rate() != next.rate()
        if (state.factions() != next.factions()) {
            faction = next.faction()
            newFaction = ""
        }
        state = next
        if (refresh) rebuild()
    }

    private fun rebuild() {
        root.clearChildren()
        val panelWidth = min(384f, width - 12f)
        contentWidth = panelWidth - 112f
        panel = FrameLayoutWidget().apply {
            layoutParams = FrameLayoutWidget.LayoutParams().size(panelWidth, 192f).gravity(Gravity.CENTER)
        }
        root.addChild("terminal", panel)
        put(panel, FillWidget(0x80000000.toInt()), 0f, 0f, panelWidth, 192f)
        put(panel, FillWidget(0xB0FFFFFF.toInt()), 8f, 23f, panelWidth - 16, 1f)
        put(panel, FillWidget(0x55FFFFFF), 105f, 29f, 1f, 139f)
        put(panel, FillWidget(0x55FFFFFF), 8f, 172f, panelWidth - 16, 1f)
        put(panel, text(title.string), 32f, 4f, panelWidth - 44, 16f)
        put(panel, button("<", false, ::onClose), 8f, 4f, 18f, 16f)

        for ((index, tab) in Mode.entries.withIndex()) {
            put(panel, button(label("mode.${tab.name.lowercase(Locale.ROOT)}"), mode == tab) {
                if (tab != mode) {
                    mode = tab
                    dropdown = false
                    confirmRemoval = false
                    rewind = null
                    configure()
                    rebuild()
                }
            }, 8f, 32f + index * 23f, 92f, 19f)
        }
        body = FrameLayoutWidget()
        put(panel, body, 112f, 30f, contentWidth - 8f, 136f)
        feedback = text("", 0xAEE9FFFF.toInt())
        put(panel, feedback, 112f, 174f, contentWidth - 8f, 15f)
        when (mode) {
            Mode.DIMENSION_TIME, Mode.ENTITY_TIME -> timePage()
            Mode.AI -> aiPage()
            Mode.REMOVE -> removePage()
            Mode.TELEPORT -> teleportPage()
            Mode.REWIND -> rewindPage()
        }
    }

    private fun rewindPage() {
        val state = rewind ?: return
        val w = contentWidth - 8f
        val third = (w - 8f) / 3f
        for ((i, choice) in Scope.entries.withIndex()) {
            put(body, button(label("rewind.scope.${choice.name.lowercase(Locale.ROOT)}"), choice == scope) {
                scope = choice
                rebuild()
                operate(Operation.APPLY)
            }, i * (third + 4f), 0f, third, 18f)
        }
        toggle("rewind.world", 22f, profile == TemporalTimeline.Profile.WORLD, w - third - 66f) {
            profile = if (it) TemporalTimeline.Profile.WORLD else TemporalTimeline.Profile.MOTION
            operate(Operation.APPLY)
        }
        if (scope == Scope.SPHERE) {
            put(body, text(label("rewind.radius")), w - third - 65f, 22f, 30f, 18f)
            input(radius, "1-64", 2, w - third - 34f, 22f, 30f) { radius = it }
        }
        command(label("rewind.record"), 22f, w - third, third) { operate(Operation.RECORD) }
        put(body, text(label("rewind.ticks")), 0f, 44f, 29f, 18f)
        input(ticks, "1-200", 3, 30f, 44f, third - 30f) { ticks = it }
        put(body, text(label("rewind.speed")), third + 4f, 44f, 26f, 18f)
        input(speed, "1.00", 5, third + 30f, 44f, third - 26f) { speed = it }
        command(label("apply"), 44f, w - third, third) { operate(Operation.APPLY) }
        put(body, FillWidget(0x55FFFFFF), 0f, 67f, w, 1f)

        val lines = state.timelines()
        val index = lines.indexOfFirst { it.id() == state.selected() }
        val line = lines.getOrNull(index)
        val name = when {
            lines.isEmpty() -> label("rewind.none")
            line == null -> label("rewind.select") + " (${lines.size})"
            else -> {
                val type = label("rewind.scope.${line.scope().name.lowercase(Locale.ROOT)}")
                val kind = label("rewind.profile.${line.profile().name.lowercase(Locale.ROOT)}")
                "${index + 1}/${lines.size}  ${line.id().toString().take(8)}  $kind  $type  ${line.subject()}"
            }
        }
        put(body, text(name).apply {
            tooltipText = line?.let { "${it.subject()}  ${it.id()}" }
        }, 22f, 73f, w - 44f, 18f)
        for (direction in listOf(-1, 1)) {
            val cycle = button(if (direction < 0) "<" else ">", false) {
                val next = if (index < 0 && direction < 0) lines.lastIndex else (index + direction).mod(lines.size)
                ClientPacketDistributor.sendToServer(RewindRequest(Operation.SELECT, state.options(), lines[next].id()))
            }
            cycle.available(lines.isNotEmpty() && (line == null || lines.size > 1))
            put(body, cycle, if (direction < 0) 0f else w - 18f, 73f, 18f, 18f)
        }
        status = text("", 0xDFFFFFFF.toInt())
        put(body, status, 0f, 93f, w, 18f)
        val col = (w - 12f) / 4f
        val actions = listOf(Operation.REWIND, Operation.PAUSE, Operation.RESUME, Operation.CLOSE)
        for ((i, action) in actions.withIndex()) {
            val control = button(label("rewind.${action.name.lowercase(Locale.ROOT)}"), false) { operate(action) }
            playback[action] = control
            put(body, control, i * (col + 4f), 116f, col, 18f)
        }
        updateStatus(line)
    }

    private fun ButtonWidget.available(enabled: Boolean) {
        isEnabled = enabled
        alpha = if (enabled) 1f else 0.4f
    }

    private fun updateStatus(line: Timeline?) {
        status.text = if (line == null) "" else Component.translatable("screen.academy.control_terminal.rewind.status",
            label("rewind.status.${line.mode().name.lowercase(Locale.ROOT)}"), line.available(), line.skipped()).string
        for ((action, control) in playback) {
            control.available(line != null && when (action) {
                Operation.REWIND -> line.available() > 0
                Operation.PAUSE -> line.mode() != TemporalTimeline.Mode.PAUSED
                Operation.RESUME -> line.mode() != TemporalTimeline.Mode.RECORDING
                else -> true
            })
        }
    }

    private fun resultText(result: Result) = label("rewind.result.${result.name.lowercase(Locale.ROOT)}")

    private fun operate(action: Operation) {
        val state = rewind ?: return
        val options = if (action == Operation.APPLY || action == Operation.RECORD || action == Operation.REWIND) {
            val range = if (scope == Scope.SPHERE) radius.toIntOrNull() ?: 0 else state.options().radius()
            val values = Options(scope, profile, range, ticks.toIntOrNull() ?: 0, speed.toDoubleOrNull() ?: 0.0)
            if (!values.valid()) {
                feedback.text = resultText(Result.INVALID)
                return
            }
            values
        } else state.options()
        ClientPacketDistributor.sendToServer(RewindRequest(action, options, state.selected()))
    }

    private fun timePage() {
        val isDimension = mode == Mode.DIMENSION_TIME
        if (isDimension) row(label("dimension"), state.dimension().toString(), 0f)
        if (isDimension) row(label("rate"), coord(state.rate()) + "×", 21f)
        val at = if (isDimension) 49f else 5f
        put(body, text(label("step")), 0f, at, 68f, 18f)
        input(if (isDimension) dimensionStep else entityStep, "", 5, 70f, at, 74f) {
            if (isDimension) dimensionStep = it else entityStep = it
        }
        if (isDimension) {
            command(label("reset"), at + 27f, 0f, 94f) { request(Action.RESET) }
        }
        command(label("apply"), at + 27f, if (isDimension) 99f else 0f, 61f) {
            if (configure()) feedback.text = label("saved")
        }
    }

    private fun aiPage() {
        val col = (contentWidth - 16f) / 2f
        for ((index, action) in Ai.entries.withIndex()) {
            put(body, button(label("ai.${action.name.lowercase(Locale.ROOT)}"), ai == action) {
                ai = action
                dropdown = false
                configure()
                rebuild()
            }, (index % 2) * (col + 4f), (index / 2) * 20f, col, 17f)
        }
        if (ai == Ai.MISIDENTIFICATION) {
            toggle("group", 70f, group) { group = it; configure() }
        } else if (ai == Ai.FACTION) {
            input(newFaction, label("faction_name"), 32, 0f, 65f, col) { newFaction = it }
            command(label("create"), 65f, col + 4f, col) { request(Action.ADD_FACTION, factionName = newFaction) }
            val available = contentWidth - 8f
            command((faction.ifEmpty { label("no_faction") }) + "  ▾", 86f, 0f, available - 62f) {
                dropdown = !dropdown
                rebuild()
            }
            command(label("delete"), 86f, available - 58f, 58f) {
                if (faction.isNotEmpty()) request(Action.DELETE_FACTION, factionName = faction)
            }
            if (dropdown) choices(listOf("") + state.factions(), 104f, available - 62f, 62f) {
                faction = it
                dropdown = false
                configure()
                rebuild()
            }
        }
        if (ai == Ai.STUPOR || ai == Ai.IMPRESSION || ai == Ai.MISIDENTIFICATION) {
            toggle("bypass_protection", 92f, bypassProtection) { bypassProtection = it; configure() }
        }
    }

    private fun removePage() {
        toggle("drops", 0f, drops) { drops = it; configure() }
        input(target, label("target"), 80, 0f, 28f, contentWidth - 8f) {
            target = it
            confirmRemoval = false
        }
        command(label(if (confirmRemoval) "confirm_remove" else "remove"), 54f, 0f, 100f) {
            if (target.isBlank()) {
                feedback.text = label("target")
            } else if (confirmRemoval) {
                request(Action.REMOVE, subject = target)
                confirmRemoval = false
                rebuild()
            } else {
                confirmRemoval = true
                rebuild()
            }
        }
    }

    private fun teleportPage() {
        val available = contentWidth - 8f
        command("$dimension  ▾", 0f, 0f, available) {
            dropdown = !dropdown
            rebuild()
        }
        val col = (available - 8f) / 3f
        for ((index, axis) in listOf("X", "Y", "Z").withIndex()) {
            val start = index * (col + 4f)
            put(body, text(axis, 0xBBFFFFFF.toInt()), start, 23f, 12f, 15f)
            input(listOf(x, y, z)[index], axis, 24, start + 12f, 23f, col - 12f) {
                when (index) { 0 -> x = it; 1 -> y = it; else -> z = it }
            }
        }
        input(target, label("teleport_subject"), 80, 0f, 47f, available)
        { target = it }
        command(label("move"), 70f, 0f, available) {
            val pos = listOf(x, y, z).map(String::toDoubleOrNull)
            if (pos.any { it == null || !it.isFinite() }) {
                feedback.text = label("invalid_coordinates")
            } else request(Action.TELEPORT, target, position = pos.filterNotNull())
        }
        input(destination, label("teleport_destination"), 80, 0f, 100f, available - 68f) { destination = it }
        command(label("follow"), 100f, available - 64f, 64f) {
            if (destination.isNotBlank()) request(Action.FOLLOW, destination)
        }
        if (dropdown) choices(state.dimensions().map { it.toString() }, 18f, available, 75f) {
            dimension = it
            dropdown = false
            rebuild()
        }
    }

    private fun choices(values: List<String>, y: Float, w: Float, maxHeight: Float, choose: (String) -> Unit) {
        if (values.isEmpty()) return
        val totalHeight = 16f * values.size
        val visibleHeight = min(maxHeight, totalHeight)
        val listWidth = if (totalHeight > visibleHeight) w - 5f else w
        val list = LinearLayoutWidget().apply {
            layoutParams = FrameLayoutWidget.LayoutParams().size(listWidth, totalHeight)
        }
        for (value in values) {
            val option = button(value.ifEmpty { label("no_faction") }, value == dimension || value == faction) {
                choose(value)
            }
            option.layoutParams = LinearLayoutWidget.LayoutParams().size(listWidth, 16f)
            list.addChild("option${list.children.size}", option)
        }
        val scroll = ScrollPanelWidget().apply { setContent(list) }
        val menu = FrameLayoutWidget().apply { background = ColorDrawable(0xFF18191B.toInt()) }
        put(menu, scroll, 0f, 0f, listWidth, visibleHeight)
        if (listWidth != w) {
            put(menu, ScrollBarWidget(scroll, Orientation.VERTICAL).apply {
                setThumbColor(0x99FFFFFF.toInt())
                setTrackColor(0x24FFFFFF)
            }, listWidth, 0f, 5f, visibleHeight)
        }
        put(panel, menu, 112f, 30f + y, w, visibleHeight)
    }

    private fun row(name: String, value: String, y: Float) {
        put(body, text(name, 0xBFFFFFFF.toInt()), 0f, y, 66f, 17f)
        put(body, text(value), 70f, y, contentWidth - 78f, 17f)
    }

    private fun toggle(key: String, y: Float, checked: Boolean, width: Float = contentWidth - 9f, changed: (Boolean) -> Unit) {
        put(body, text(label(key)), 27f, y, width - 27f, 18f)
        put(body, ToggleButtonWidget().apply {
            isChecked = checked
            onCheckedChangeListener = object : ToggleButtonWidget.OnCheckedChangeListener {
                override fun onCheckedChanged(toggle: ToggleButtonWidget, isChecked: Boolean) = changed(isChecked)
            }
        }, 0f, y + 4f, 20f, 10f)
    }

    private fun command(text: String, y: Float, x: Float, w: Float, run: () -> Unit) {
        put(body, button(text, false, run), x, y, w, 18f)
    }

    private fun button(value: String, selected: Boolean, run: () -> Unit) = ButtonWidget().apply {
        val caption = text(value).apply {
            layoutParams = FrameLayoutWidget.LayoutParams().sizeMode(SizeMode.MATCH_PARENT)
                .marginHorizontal(3f)
            gravity = Gravity.CENTER
        }
        addChild("label", caption)
        background = StateListDrawable().apply {
            setDefault(ColorDrawable(if (selected) 0x62FFFFFF else 0x28FFFFFF))
            addState(Widget.PRESSED, ColorDrawable(0x75FFFFFF))
            addState(Widget.HOVERED, ColorDrawable(0x50FFFFFF))
            addState(Widget.FOCUSED, ColorDrawable(0x50FFFFFF))
        }
        onClickListener = OnClickListener { run() }
    }

    private fun input(value: String, hint: String, limit: Int, x: Float, y: Float, w: Float, changed: (String) -> Unit) {
        put(body, TextInputWidget(limit).apply {
            text = value
            this.hint = hint
            textSize = 8f
            gravity = Gravity.CENTER_LEFT
            setOnTextChanged { changed(it) }
            if (mode == Mode.REWIND) {
                setClearWhenEnter(false)
                setWhenEnter { operate(Operation.APPLY) }
            }
        }, x, y, w, 18f)
    }

    private fun text(value: String, color: Int = -1) = TextWidget(value).apply {
        textSize = 8f
        textColor = color
        gravity = Gravity.CENTER_LEFT
        ellipsize = Ellipsize.END
    }

    private fun put(parent: FrameLayoutWidget, widget: Widget, x: Float, y: Float, w: Float, h: Float) {
        widget.layoutParams = FrameLayoutWidget.LayoutParams().size(w.coerceAtLeast(1f), h).margin(x, y, 0f, 0f)
        parent.addChild("widget${parent.children.size}", widget)
    }

    private fun configure(): Boolean {
        val rate = when (mode) {
            Mode.DIMENSION_TIME -> dimensionStep
            Mode.ENTITY_TIME -> entityStep
            else -> "0.1"
        }
        val step = rate.toBigDecimalOrNull()?.movePointRight(2)
        if (step == null || step < BigDecimal.ONE || step > BigDecimal.valueOf(800)
            || step.stripTrailingZeros().scale() > 0) {
            if (::feedback.isInitialized) feedback.text = label("invalid_step")
            return false
        }
        ClientPacketDistributor.sendToServer(Request(Action.CONFIGURE, mode, ai, step.toInt(), drops, group, bypassProtection,
            faction, "", "", 0.0, 0.0, 0.0))
        return true
    }

    private fun request(action: Action, subject: String = "", factionName: String = "", position: List<Double> = listOf(0.0, 0.0, 0.0)) {
        if (!configure()) return
        ClientPacketDistributor.sendToServer(Request(action, mode, ai, 1, drops, group, bypassProtection, factionName,
            subject, dimension, position[0], position[1], position[2]))
    }

    private fun label(key: String) = Component.translatable("screen.academy.control_terminal.$key").string
    private fun coord(value: Double) = String.format(Locale.ROOT, "%.2f", value)
    private fun stepText(step: Int) = coord(step / 100.0)
}
