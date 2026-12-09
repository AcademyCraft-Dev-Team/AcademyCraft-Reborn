package org.academy.internal.client.gui.chrome

/**
 * Unified three-tier responsive viewport sizing for ACR skill GUIs.
 *
 * Ensures every skill screen adapts cleanly across GUI Scale 2, 3, and 4 without fixed-pixel
 * clipping or unusable "window too small" dead-end screens.
 */
object SkillPanelScaffold {

    enum class Tier {
        COMPACT,
        STANDARD,
        WIDE
    }

    data class Bounds(val x: Int, val y: Int, val width: Int, val height: Int, val tier: Tier) {
        val right: Int get() = x + width
        val bottom: Int get() = y + height
    }

    @JvmStatic
    fun tierFor(screenWidth: Int, screenHeight: Int): Tier = when {
        screenWidth < 360 || screenHeight < 220 -> Tier.COMPACT
        screenWidth < 520 -> Tier.STANDARD
        else -> Tier.WIDE
    }

    @JvmStatic
    fun outerMargin(tier: Tier): Int = when (tier) {
        Tier.COMPACT -> 6
        Tier.STANDARD -> 12
        Tier.WIDE -> 16
    }

    /**
     * Compact overlay template (e.g. OutputControlScreen).
     */
    @JvmStatic
    @JvmOverloads
    fun compactOverlayBounds(
        screenWidth: Int,
        screenHeight: Int,
        preferredWidth: Int = 304,
        preferredHeight: Int = 152,
        minWidth: Int = 220
    ): Bounds {
        val tier = tierFor(screenWidth, screenHeight)
        val margin = outerMargin(tier)
        val maxW = (screenWidth - margin * 2).coerceAtLeast(1)
        val maxH = (screenHeight - margin * 2).coerceAtLeast(1)
        val w = preferredWidth.coerceIn(minOf(minWidth, maxW), maxW)
        val h = preferredHeight.coerceAtMost(maxH)
        return Bounds((screenWidth - w) / 2, (screenHeight - h) / 2, w, h, tier)
    }

    /**
     * Standard configuration panel template (ZeroDimensionTransfer, ReflectionFilter,
     * LocationTeleport, DarkmatterShaping, DarkmatterCreation).
     */
    @JvmStatic
    @JvmOverloads
    fun standardPanelBounds(
        screenWidth: Int,
        screenHeight: Int,
        maxWidth: Int = 560,
        maxHeight: Int = 300,
        minWidth: Int = 256,
        minHeight: Int = 188
    ): Bounds {
        val tier = tierFor(screenWidth, screenHeight)
        val margin = outerMargin(tier)
        val availW = (screenWidth - margin * 2).coerceAtLeast(1)
        val availH = (screenHeight - margin * 2).coerceAtLeast(1)
        val targetW = when (tier) {
            Tier.COMPACT -> availW
            Tier.STANDARD -> minOf(availW, maxOf(minWidth, (availW * 92) / 100))
            Tier.WIDE -> minOf(availW, maxWidth)
        }
        val w = targetW.coerceIn(minOf(minWidth, availW), minOf(maxWidth, availW))
        val targetH = when (tier) {
            Tier.COMPACT -> availH
            Tier.STANDARD -> minOf(availH, maxOf(minHeight, (availH * 88) / 100))
            Tier.WIDE -> minOf(availH, maxHeight)
        }
        val h = targetH.coerceIn(minOf(minHeight, availH), minOf(maxHeight, availH))
        return Bounds((screenWidth - w) / 2, (screenHeight - h) / 2, w, h, tier)
    }

    /**
     * Full-workspace / canvas template (ChunkLeap, ModularProgram, WideAreaInterference).
     */
    @JvmStatic
    @JvmOverloads
    fun workspaceBounds(
        screenWidth: Int,
        screenHeight: Int,
        maxWidth: Int = 880,
        maxHeight: Int = 520
    ): Bounds {
        val tier = tierFor(screenWidth, screenHeight)
        val margin = when (tier) {
            Tier.COMPACT -> 4
            Tier.STANDARD -> 8
            Tier.WIDE -> 12
        }
        val availW = (screenWidth - margin * 2).coerceAtLeast(1)
        val availH = (screenHeight - margin * 2).coerceAtLeast(1)
        val w = minOf(availW, maxWidth)
        val h = minOf(availH, maxHeight)
        return Bounds((screenWidth - w) / 2, (screenHeight - h) / 2, w, h, tier)
    }
}
