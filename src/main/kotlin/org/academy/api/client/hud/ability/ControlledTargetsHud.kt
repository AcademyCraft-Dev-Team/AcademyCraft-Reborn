package org.academy.api.client.hud.ability

import net.minecraft.client.Minecraft
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.internal.client.ability.mentalout.MentaloutRosterClientState
import org.academy.internal.client.ability.mentalout.MentaloutRosterClientState.Entry
import org.academy.internal.common.ability.AbilityCategories
import org.academy.api.client.ability.AbilitySystemClient
import org.academy.internal.client.gui.DataTerminalTheme
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.widget.*
import org.academy.internal.client.hud.HudLayer
import org.academy.internal.client.hud.HudLayout
import org.academy.api.common.util.L10n
import java.util.*

class ControlledTargetsHud private constructor() {
    private val context = Context()

    val root: WidgetContainer
        get() = context.get()

    @SubscribeEvent
    fun onTick(event: ClientTickEvent.Post) {
        if (Minecraft.getInstance().player == null) {
            MentaloutRosterClientState.clearLocal()
        } else {
            MentaloutRosterClientState.tick()
        }
    }

    @SubscribeEvent
    fun onLoggingOut(event: ClientPlayerNetworkEvent.LoggingOut) {
        MentaloutRosterClientState.clearLocal()
    }

    fun rebuildLayout() {
        context.rebuildLayout()
    }

    private class Context : WidgetContext {
        private lateinit var panel: FrameLayoutWidget
        private lateinit var content: LinearLayoutWidget
        private var cachedSignature: String? = null
        private val root = FrameLayoutWidget().apply {
            setFrameUpdate {
                refresh()
                true
            }
        }

        init {
            build()
        }

        override fun get(): WidgetContainer = root

        fun rebuildLayout() {
            root.clearChildren()
            build()
            root.requestLayout()
        }

        private fun build() {
            cachedSignature = null
            val region = HudLayout.Region.MENTAL_CONTROL
            val base = region.baseRect(Minecraft.getInstance())
            root.apply {
                frame("layout") {
                    lp { matchParent() }

                    panel = frame("mental_control") {
                        lp {
                            size(region.nominalWidth, region.nominalHeight)
                            gravity(Gravity.TOP_LEFT)
                            marginLeft(base.x)
                            marginTop(base.y)
                        }

                        visibility = Widget.Visibility.GONE
                        origin = 0f
                        translationX = region.translateX
                        translationY = region.translateY
                        scaleX = region.scaleXY
                        scaleY = region.scaleXY

                        fill(TRANSPARENT, "background") {
                            lp { matchParent() }
                        }

                        content = column("content", spacing = 1f) {
                            lp {
                                matchParent()
                                padding(4f, 3f)
                            }
                        }
                    }
                }
            }
        }

        private fun refresh() {
            val state = MentaloutRosterClientState.snapshot()
            val isMentalout = Minecraft.getInstance().player != null &&
                    AbilitySystemClient.getCategory() === AbilityCategories.MENTALOUT.get()
            val visible = isMentalout && state.entries().isNotEmpty()
            val nearest = if (visible) {
                selectNearest(state.entries())
            } else {
                emptyList()
            }
            val signature = buildString {
                append(isMentalout).append('|').append(state.entries().size)
                append('|').append(state.stuporCp()).append('|').append(state.impressionCp())
                nearest.forEach { entry ->
                    append('|').append(entry.targetUuid()).append(':').append(entry.entityTypeId())
                    append(':').append(entry.displayName()).append(':').append(entry.health())
                    append(':').append(entry.maxHealth()).append(':').append(entry.distance())
                    append(':').append(entry.support()).append(':').append(entry.flags())
                    append(':').append(entry.misidentificationTicks())
                }
            }
            if (signature == cachedSignature) return
            cachedSignature = signature
            panel.visibility = if (!HudLayout.Region.MENTAL_CONTROL.hidden && visible) {
                Widget.Visibility.VISIBLE
            } else {
                Widget.Visibility.GONE
            }
            content.apply {
                clearChildren()
                if (!visible) return

                header(state.entries().size)

                nearest.forEachIndexed { index, entry ->
                    targetRow(index, entry)
                }

                repeat(MAX_VISIBLE_TARGETS - nearest.size) { index ->
                    fill(TRANSPARENT, "spacer_$index") {
                        lp { size(CONTENT_WIDTH, TARGET_ROW_HEIGHT) }
                    }
                }

                val hidden = state.entries().size - MAX_VISIBLE_TARGETS
                val prefix = if (hidden > 0) "+$hidden | " else ""
                val value = localized("hud.academy.mental_control.cp", prefix, state.stuporCp(), state.impressionCp())
                label("footer", value, 5.3f, CONTENT_WIDTH, FOOTER_HEIGHT, TEXT_SECONDARY)
            }
        }

        private fun selectNearest(entries: List<Entry>): List<Entry> {
            val nearest = ArrayList<Entry>(MAX_VISIBLE_TARGETS)
            entries.forEach { entry ->
                var low = 0
                var high = nearest.size
                while (low < high) {
                    val middle = (low + high) ushr 1
                    if (NEAREST_COMPARATOR.compare(nearest[middle], entry) <= 0) {
                        low = middle + 1
                    } else {
                        high = middle
                    }
                }
                if (low < MAX_VISIBLE_TARGETS) {
                    nearest.add(low, entry)
                    if (nearest.size > MAX_VISIBLE_TARGETS) nearest.removeAt(nearest.lastIndex)
                }
            }
            return nearest
        }

        private fun LinearLayoutWidget.header(total: Int) {
            row("header", spacing = 3f) {
                lp { size(CONTENT_WIDTH, HEADER_HEIGHT) }

                fill(ACCENT, "status") {
                    lp {
                        size(2f, 7f)
                        gravity(Gravity.CENTER_VERTICAL)
                    }
                }

                label(
                    "title",
                    localized("hud.academy.mental_control.title"),
                    7f,
                    CONTENT_WIDTH - 35f,
                    HEADER_HEIGHT,
                    TEXT_PRIMARY
                )

                label(
                    "count",
                    total.toString(),
                    7f,
                    27f,
                    HEADER_HEIGHT,
                    ACCENT,
                    Gravity.RIGHT or Gravity.CENTER_VERTICAL
                )
            }
        }

        private fun LinearLayoutWidget.targetRow(index: Int, entry: Entry) {
            val supportColor = supportColor(entry.support())
            val healthColor = healthColor(entry)

            frame("target_$index") {
                lp { size(CONTENT_WIDTH, TARGET_ROW_HEIGHT) }

                fill(TRANSPARENT, "background") {
                    lp { matchParent() }
                }

                fill(supportColor, "support_signal") {
                    lp {
                        width(2f)
                        heightMode(SizeMode.MATCH_PARENT)
                    }
                }

                column("body") {
                    lp {
                        matchParent()
                        padding(3f, 1f, 2f, 1f)
                    }

                    row("top", spacing = 2f) {
                        lp { size(INNER_WIDTH, 5.5f) }

                        label("name", entry.displayName(), 5.8f, 62f, 5.5f, TEXT_PRIMARY)

                        label("distance", distance(entry.distance()), 5.2f, 26f, 5.5f, TEXT_SECONDARY)

                        label("support", support(entry.support()), 5f, 32f, 5.5f, supportColor)
                    }

                    row("details", spacing = 2f) {
                        lp { size(INNER_WIDTH, 5f) }

                        label("type", entityType(entry.entityTypeId()), 5f, 54f, 5f, TEXT_MUTED)

                        label("health", health(entry), 5f, 36f, 5f, healthColor)

                        label("effects", effects(entry), 5f, 34f, 5f, ACCENT)
                    }

                    progress("health_bar") {
                        lp { size(INNER_WIDTH, 1.5f) }

                        setMax(if (entry.maxHealth() > 0f) entry.maxHealth() else 1f)
                        setProgress(entry.health())
                        colors(HEALTH_BACKGROUND, healthColor)
                    }
                }
            }
        }
    }

    companion object : HudLayer {
        private const val CONTENT_WIDTH = 134f
        private const val INNER_WIDTH = 128f
        private const val HEADER_HEIGHT = 10f
        private const val TARGET_ROW_HEIGHT = 14f
        private const val FOOTER_HEIGHT = 9f
        private const val MAX_VISIBLE_TARGETS = 8

        private val NEAREST_COMPARATOR = compareBy<Entry> { it.distance() }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.displayName() }
            .thenBy { it.targetUuid().toString() }

        private const val TRANSPARENT = 0x00000000
        private const val HEALTH_BACKGROUND = DataTerminalTheme.HEALTH_BACKGROUND
        private const val TEXT_PRIMARY = DataTerminalTheme.TEXT
        private const val TEXT_SECONDARY = DataTerminalTheme.TEXT_DIM
        private const val TEXT_MUTED = DataTerminalTheme.TEXT_MUTED
        private const val ACCENT = DataTerminalTheme.ACCENT
        private const val WARNING = DataTerminalTheme.WARNING
        private const val DANGER = DataTerminalTheme.DANGER

        private lateinit var INSTANCE: ControlledTargetsHud

        val instance: ControlledTargetsHud
            get() = INSTANCE

        override fun id() = "mental_control"

        override fun root() = instance.root

        override fun rebuildLayout() = instance.rebuildLayout()

        override fun onRemoved() {
            NeoForge.EVENT_BUS.unregister(instance)
        }

        override fun initMain() {
            INSTANCE = ControlledTargetsHud()
            NeoForge.EVENT_BUS.register(INSTANCE)
        }

        private fun LinearLayoutWidget.label(
            name: String,
            value: String,
            fontSize: Float,
            width: Float,
            height: Float,
            color: Int,
            alignment: Int = Gravity.CENTER_VERTICAL
        ) = text(value, name) {
            lp {
                size(width, height)
                gravity(alignment)
            }

            textSize = fontSize
            gravity = Gravity.CENTER_VERTICAL

            rgb(((color shr 16) and 0xFF) / 255f, ((color shr 8) and 0xFF) / 255f, (color and 0xFF) / 255f)
        }

        private fun localized(key: String, vararg values: Any) = L10n[key].format(*values)

        private fun support(value: Byte): String {
            val suffix = when (value) {
                MentaloutRosterClientState.SUPPORT_FULL -> "full"
                MentaloutRosterClientState.SUPPORT_BEST_EFFORT -> "best_effort"
                else -> "unsupported"
            }
            return localized("hud.academy.mental_control.support.$suffix")
        }

        private fun supportColor(value: Byte): Int = when (value) {
            MentaloutRosterClientState.SUPPORT_FULL -> ACCENT
            MentaloutRosterClientState.SUPPORT_BEST_EFFORT -> WARNING
            else -> DANGER
        }

        private fun effects(entry: Entry): String {
            val values = ArrayList<String>(4)
            if (entry.hasFlag(MentaloutRosterClientState.FLAG_STUPOR)) {
                values.add(localized("hud.academy.mental_control.effect.stupor"))
            }
            if (entry.hasFlag(MentaloutRosterClientState.FLAG_IMPRESSION)) {
                values.add(localized("hud.academy.mental_control.effect.impression"))
            }
            if (entry.hasFlag(MentaloutRosterClientState.FLAG_MISIDENTIFICATION)) {
                values.add(localized("hud.academy.mental_control.effect.misidentification"))
            }
            if (entry.hasFlag(MentaloutRosterClientState.FLAG_OVERRIDDEN)) {
                values.add(localized("hud.academy.mental_control.effect.overridden"))
            }
            return values.joinToString(" ").ifEmpty { "-" }
        }

        private fun entityType(typeId: String): String {
            val parts = typeId.split(':', limit = 2)
            if (parts.size != 2) return typeId
            val fallback = parts[1].replace('_', ' ')
            return L10n["entity.${parts[0]}.${parts[1]}", fallback]
        }

        private fun distance(distance: Float): String {
            if (!distance.isFinite() || distance == Float.MAX_VALUE) return "? m"
            return String.format(Locale.ROOT, "%.1f m", distance)
        }

        private fun health(entry: Entry): String {
            return String.format(Locale.ROOT, "%.0f/%.0f", entry.health(), entry.maxHealth())
        }

        private fun healthColor(entry: Entry): Int {
            val ratio = if (entry.maxHealth() > 0f) entry.health() / entry.maxHealth() else 0f
            return when {
                ratio > 0.55f -> ACCENT
                ratio > 0.25f -> WARNING
                else -> DANGER
            }
        }
    }
}
