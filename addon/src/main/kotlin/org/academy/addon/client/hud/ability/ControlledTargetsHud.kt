package org.academy.addon.client.hud.ability

import org.academy.addon.registry.AddonAbilityCategories

import com.mojang.blaze3d.pipeline.RenderTarget
import net.minecraft.client.Minecraft
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.api.client.ability.AbilitySystemClient
import org.academy.api.client.ability.ClientAddonHooks
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.widget.*
import org.academy.api.client.vanilla.ResizeDisplayEvent
import org.academy.api.common.util.L10n
import org.academy.addon.client.mentalout.MentaloutRosterClientState
import org.academy.addon.client.mentalout.MentaloutRosterClientState.Entry
import org.academy.internal.client.gui.DataTerminalTheme
import org.academy.internal.client.hud.HudLayout
import java.util.*

class ControlledTargetsHud private constructor() {
    private val context = Context()
    private val uiContext = UiContext()

    val root: WidgetContainer
        get() = context.get()

    fun perform(mouseX: Double, mouseY: Double, deltaPartialTick: Float) {
        uiContext.perform(context.get(), mouseX, mouseY, deltaPartialTick)
    }

    fun render(target: RenderTarget) {
        uiContext.upload(target, false)
        context.get().invalidate()
    }

    @SubscribeEvent
    fun onTick(@Suppress("unused") event: ClientTickEvent.Post) {
        if (Minecraft.getInstance().player == null) {
            MentaloutRosterClientState.clearLocal()
        } else {
            MentaloutRosterClientState.tick()
        }
    }

    @SubscribeEvent
    fun onLoggingOut(@Suppress("unused") event: ClientPlayerNetworkEvent.LoggingOut) {
        MentaloutRosterClientState.clearLocal()
    }

    fun rebuildLayout() {
        context.rebuildLayout()
    }

    @SubscribeEvent
    fun onResizeDisplay(@Suppress("unused") event: ResizeDisplayEvent) {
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
            root.dispatchAttached()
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
            val base = region.baseRect()
            val layout = FrameLayoutWidget()
            layout.layoutParams = FrameLayoutWidget.LayoutParams().sizeMode(SizeMode.MATCH_PARENT)
            val mount = FrameLayoutWidget()
            mount.visibility = Widget.Visibility.GONE
            mount.origin = 0f
            mount.layoutParams = FrameLayoutWidget.LayoutParams().apply {
                size(region.nominalWidth, region.nominalHeight)
                gravity(Gravity.TOP_LEFT)
                marginLeft = base.x
                marginTop = base.y
            }
            mount.translationX = region.translateX
            mount.translationY = region.translateY
            mount.scaleX = region.scaleXY
            mount.scaleY = region.scaleXY
            mount.addChild("background", FillWidget(TRANSPARENT).also {
                it.layoutParams = FrameLayoutWidget.LayoutParams().sizeMode(SizeMode.MATCH_PARENT)
            })
            val mountContent = LinearLayoutWidget()
            mountContent.orientation = Orientation.VERTICAL
            mountContent.spacing = 1f
            mountContent.layoutParams = FrameLayoutWidget.LayoutParams()
                .sizeMode(SizeMode.MATCH_PARENT)
                .padding(4f, 3f, 4f, 3f)
            mount.addChild("content", mountContent)
            panel = mount
            content = mountContent
            layout.addChild("mental_control", mount)
            root.addChild("layout", layout)
        }

        private fun refresh() {
            val state = MentaloutRosterClientState.snapshot()
            val isMentalout = Minecraft.getInstance().player != null &&
                    AbilitySystemClient.getCategory() === AddonAbilityCategories.MENTALOUT.get()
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
            content.clearChildren()
            if (!visible) return

            content.addChild("header", createHeader(state.entries().size))
            nearest.forEachIndexed { index, entry ->
                content.addChild("target_$index", createTargetRow(entry))
            }
            repeat(MAX_VISIBLE_TARGETS - nearest.size) { index ->
                content.addChild("spacer_$index", createSpacer())
            }
            content.addChild(
                "footer",
                createFooter(
                    (state.entries().size - MAX_VISIBLE_TARGETS).coerceAtLeast(0),
                    state.stuporCp(),
                    state.impressionCp()
                )
            )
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

        private fun createHeader(total: Int): Widget {
            val header = LinearLayoutWidget()
            header.orientation = Orientation.HORIZONTAL
            header.spacing = 3f
            header.layoutParams = LinearLayoutWidget.LayoutParams().size(CONTENT_WIDTH, HEADER_HEIGHT)
            header.addChild("status", FillWidget(ACCENT).also {
                it.layoutParams = LinearLayoutWidget.LayoutParams()
                    .size(2f, 7f)
                    .gravity(Gravity.CENTER_VERTICAL)
            })
            header.addChild(
                "title",
                label(
                    text("hud.academy.mental_control.title"),
                    7f,
                    CONTENT_WIDTH - 35f,
                    HEADER_HEIGHT,
                    TEXT_PRIMARY
                )
            )
            header.addChild(
                "count",
                label(total.toString(), 7f, 27f, HEADER_HEIGHT, ACCENT).also {
                    it.layoutParams.gravity = Gravity.RIGHT or Gravity.CENTER_VERTICAL
                }
            )
            return header
        }

        private fun createTargetRow(entry: Entry): Widget {
            val row = FrameLayoutWidget()
            row.layoutParams = LinearLayoutWidget.LayoutParams().size(CONTENT_WIDTH, TARGET_ROW_HEIGHT)
            row.addChild("background", FillWidget(TRANSPARENT).also {
                it.layoutParams = FrameLayoutWidget.LayoutParams().sizeMode(SizeMode.MATCH_PARENT)
            })
            row.addChild("support_signal", FillWidget(supportColor(entry.support())).also {
                it.layoutParams = FrameLayoutWidget.LayoutParams()
                    .width(2f)
                    .heightMode(SizeMode.MATCH_PARENT)
            })

            val body = LinearLayoutWidget()
            body.orientation = Orientation.VERTICAL
            body.spacing = 0f
            body.layoutParams = FrameLayoutWidget.LayoutParams()
                .sizeMode(SizeMode.MATCH_PARENT)
                .padding(3f, 1f, 2f, 1f)
            row.addChild("body", body)

            val top = LinearLayoutWidget()
            top.orientation = Orientation.HORIZONTAL
            top.spacing = 2f
            top.layoutParams = LinearLayoutWidget.LayoutParams().size(INNER_WIDTH, 5.5f)
            top.addChild("name", label(entry.displayName(), 5.8f, 62f, 5.5f, TEXT_PRIMARY))
            top.addChild("distance", label(distance(entry.distance()), 5.2f, 26f, 5.5f, TEXT_SECONDARY))
            top.addChild(
                "support",
                label(support(entry.support()), 5.0f, 32f, 5.5f, supportColor(entry.support()))
            )
            body.addChild("top", top)

            val details = LinearLayoutWidget()
            details.orientation = Orientation.HORIZONTAL
            details.spacing = 2f
            details.layoutParams = LinearLayoutWidget.LayoutParams().size(INNER_WIDTH, 5f)
            details.addChild("type", label(entityType(entry.entityTypeId()), 5f, 54f, 5f, TEXT_MUTED))
            details.addChild("health", label(health(entry), 5f, 36f, 5f, healthColor(entry)))
            details.addChild("effects", label(effects(entry), 5f, 34f, 5f, ACCENT))
            body.addChild("details", details)

            val healthBar = ProgressBarWidget()
                .setMax(if (entry.maxHealth() > 0f) entry.maxHealth() else 1f)
                .setProgress(entry.health())
                .setBackgroundColor(HEALTH_BACKGROUND)
                .setProgressColor(healthColor(entry))
            healthBar.layoutParams = LinearLayoutWidget.LayoutParams().size(INNER_WIDTH, 1.5f)
            body.addChild("health_bar", healthBar)
            return row
        }

        private fun createSpacer(): Widget {
            return FillWidget(TRANSPARENT).also {
                it.layoutParams = LinearLayoutWidget.LayoutParams().size(CONTENT_WIDTH, TARGET_ROW_HEIGHT)
            }
        }

        private fun createFooter(hidden: Int, stuporCp: Int, impressionCp: Int): Widget {
            val hiddenText = if (hidden > 0) "+$hidden | " else ""
            val value = text(
                "hud.academy.mental_control.cp",
                hiddenText,
                stuporCp,
                impressionCp
            )
            return label(value, 5.3f, CONTENT_WIDTH, FOOTER_HEIGHT, TEXT_SECONDARY)
        }
    }

    companion object : ClientAddonHooks.AddonHudOverlay {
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

        override fun perform(mouseX: Double, mouseY: Double, deltaPartialTick: Float) =
            instance.perform(mouseX, mouseY, deltaPartialTick)

        override fun render(target: RenderTarget) = instance.render(target)

        override fun initMain() {
            INSTANCE = ControlledTargetsHud()
            NeoForge.EVENT_BUS.register(INSTANCE)
        }

        private fun label(text: String, fontSize: Float, width: Float, height: Float, color: Int): TextWidget {
            return TextWidget(text).also {
                it.textSize = fontSize
                it.layoutParams = LinearLayoutWidget.LayoutParams()
                    .size(width, height)
                    .gravity(Gravity.CENTER_VERTICAL)
                it.gravity = Gravity.CENTER_VERTICAL
                it.rgb(((color shr 16) and 0xFF) / 255f, ((color shr 8) and 0xFF) / 255f, (color and 0xFF) / 255f)
            }
        }

        private fun text(key: String, vararg values: Any): String {
            return L10n[key].format(*values)
        }

        private fun support(value: Byte): String {
            val suffix = when (value) {
                MentaloutRosterClientState.SUPPORT_FULL -> "full"
                MentaloutRosterClientState.SUPPORT_BEST_EFFORT -> "best_effort"
                else -> "unsupported"
            }
            return text("hud.academy.mental_control.support.$suffix")
        }

        private fun supportColor(value: Byte): Int = when (value) {
            MentaloutRosterClientState.SUPPORT_FULL -> ACCENT
            MentaloutRosterClientState.SUPPORT_BEST_EFFORT -> WARNING
            else -> DANGER
        }

        private fun effects(entry: Entry): String {
            val values = ArrayList<String>(4)
            if (entry.hasFlag(MentaloutRosterClientState.FLAG_STUPOR)) {
                values.add(text("hud.academy.mental_control.effect.stupor"))
            }
            if (entry.hasFlag(MentaloutRosterClientState.FLAG_IMPRESSION)) {
                values.add(text("hud.academy.mental_control.effect.impression"))
            }
            if (entry.hasFlag(MentaloutRosterClientState.FLAG_MISIDENTIFICATION)) {
                values.add(text("hud.academy.mental_control.effect.misidentification"))
            }
            if (entry.hasFlag(MentaloutRosterClientState.FLAG_OVERRIDDEN)) {
                values.add(text("hud.academy.mental_control.effect.overridden"))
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
