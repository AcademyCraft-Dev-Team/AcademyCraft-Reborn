package org.academy.api.client.hud

import net.minecraft.client.Minecraft
import org.academy.api.client.ability.ClientAddonHooks
import net.minecraft.util.Mth

object HudLayout {
    const val MIN_SCALE = 0.5f
    const val MAX_SCALE = 2.0f

    enum class Anchor {
        TOP_LEFT,
        TOP_RIGHT,
        CENTER,
        CENTER_LEFT,
        CENTER_RIGHT,
        BOTTOM_LEFT
    }

    enum class Region(
        val configKey: String,
        val nameKey: String,
        val nominalWidth: Float,
        val nominalHeight: Float,
        private val anchor: Anchor,
        private val defaultOffsetX: Float,
        private val defaultOffsetY: Float
    ) {
        AEROMANIP_CHARGE(
            "aeromanip_charge",
            "hud.academy.layout.region.aeromanip_charge",
            168f,
            29f,
            Anchor.CENTER,
            0f,
            53f
        ),
        DARKMATTER_COMBAT(
            "darkmatter_combat",
            "hud.academy.layout.region.darkmatter_combat",
            144f,
            29f,
            Anchor.CENTER,
            0f,
            20f
        ),
        TOGGLE_STATUS(
            "toggle_status",
            "hud.academy.layout.region.ability_status",
            140f,
            75f,
            Anchor.TOP_LEFT,
            8f,
            8f
        ),
        MENTAL_CONTROL(
            "mental_control",
            "hud.academy.layout.region.mental_control",
            142f,
            146f,
            Anchor.CENTER_LEFT,
            8f,
            0f
        ),
        INFO(
            "info",
            "hud.academy.layout.region.cp",
            240f,
            27f,
            Anchor.TOP_RIGHT,
            -4f,
            4f
        ),
        SKILL_WHEEL(
            "skill_wheel",
            "hud.academy.layout.region.skill_name",
            0f,
            128f,
            Anchor.CENTER_RIGHT,
            0f,
            0f
        ),
        MUSIC(
            "music",
            "hud.academy.layout.region.music",
            120f,
            30f,
            Anchor.BOTTOM_LEFT,
            8f,
            -8f
        );

        var translateX: Float
            get() = HudLayoutConfig.state(configKey).translateX
            set(value) {
                HudLayoutConfig.state(configKey).translateX = value
            }

        var translateY: Float
            get() = HudLayoutConfig.state(configKey).translateY
            set(value) {
                HudLayoutConfig.state(configKey).translateY = value
            }

        var scaleXY: Float
            get() = validScale(HudLayoutConfig.state(configKey).scaleXY)
            set(value) {
                HudLayoutConfig.state(configKey).scaleXY = validScale(value)
            }

        var hidden: Boolean
            get() = HudLayoutConfig.state(configKey).hidden
            set(value) {
                HudLayoutConfig.state(configKey).hidden = value
            }

        fun baseRect(): Rect {
            val minecraft = Minecraft.getInstance()
            val live = hudLiveSizes[configKey]?.invoke()
            val logicalWidth = live?.width?.takeIf { it > 0f } ?: nominalWidth
            val logicalHeight = live?.height?.takeIf { it > 0f } ?: nominalHeight
            val width = logicalWidth * scaleXY
            val height = logicalHeight * scaleXY
            val screenWidth = minecraft.window.guiScaledWidth.toFloat()
            val screenHeight = minecraft.window.guiScaledHeight.toFloat()
            val x = anchorX(screenWidth, width)
            val y = anchorY(screenHeight, height)
            val overlapsHotbar = anchor == Anchor.BOTTOM_LEFT && x + width > screenWidth / 2f - 120f
            return Rect(x, if (overlapsHotbar) minOf(y, screenHeight - height - 62f) else y, width, height)
        }

        fun rect(): Rect {
            val minecraft = Minecraft.getInstance()
            val base = baseRect()
            val screenWidth = minecraft.window.guiScaledWidth.toFloat()
            val screenHeight = minecraft.window.guiScaledHeight.toFloat()
            return Rect(
                Mth.clamp(base.x + translateX, 0f, maxOf(0f, screenWidth - base.width)),
                Mth.clamp(base.y + translateY, 0f, maxOf(0f, screenHeight - base.height)),
                base.width,
                base.height
            )
        }

        fun setTranslate(x: Float, y: Float) {
            val minecraft = Minecraft.getInstance()
            val base = baseRect()
            val screenWidth = minecraft.window.guiScaledWidth.toFloat()
            val screenHeight = minecraft.window.guiScaledHeight.toFloat()
            translateX = Mth.clamp(x, -base.x, maxOf(-base.x, screenWidth - base.width - base.x))
            translateY = Mth.clamp(y, -base.y, maxOf(-base.y, screenHeight - base.height - base.y))
        }

        fun toggleHidden() {
            hidden = !hidden
        }

        fun reset() {
            translateX = 0f
            translateY = 0f
            scaleXY = 1f
            hidden = false
        }

        private fun anchorX(screenWidth: Float, width: Float): Float = when (anchor) {
            Anchor.CENTER -> (screenWidth - width) / 2f + defaultOffsetX
            Anchor.TOP_LEFT, Anchor.CENTER_LEFT, Anchor.BOTTOM_LEFT -> defaultOffsetX
            Anchor.TOP_RIGHT, Anchor.CENTER_RIGHT -> screenWidth - width + defaultOffsetX
        }

        private fun anchorY(screenHeight: Float, height: Float): Float = when (anchor) {
            Anchor.TOP_LEFT, Anchor.TOP_RIGHT -> defaultOffsetY
            Anchor.BOTTOM_LEFT -> screenHeight - height + defaultOffsetY
            Anchor.CENTER, Anchor.CENTER_LEFT, Anchor.CENTER_RIGHT -> (screenHeight - height) / 2f + defaultOffsetY
        }
    }

    data class Rect(val x: Float, val y: Float, val width: Float, val height: Float) {
        fun contains(px: Double, py: Double): Boolean {
            return px >= x && px <= x + width && py >= y && py <= y + height
        }
    }

    fun availableRegions(): List<Region> = Region.entries.filter { region ->
        when (region) {
            Region.DARKMATTER_COMBAT -> ClientAddonHooks.hasCombatStatus(region.configKey)
            Region.MENTAL_CONTROL -> ClientAddonHooks.hudOverlays().any { it.id() == region.configKey }
            else -> true
        }
    }

    fun resetAll() {
        availableRegions().forEach { it.reset() }
    }

    fun registerLiveSize(configKey: String, provider: (() -> Rect)?) {
        if (provider == null) {
            hudLiveSizes.remove(configKey)
        } else {
            hudLiveSizes[configKey] = provider
        }
    }

    private fun validScale(scale: Float): Float {
        return if (scale.isFinite()) Mth.clamp(scale, MIN_SCALE, MAX_SCALE) else 1f
    }
}

private val hudLiveSizes: MutableMap<String, () -> HudLayout.Rect> = HashMap()
