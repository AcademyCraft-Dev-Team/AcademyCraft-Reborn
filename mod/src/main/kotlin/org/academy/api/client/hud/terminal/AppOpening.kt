package org.academy.api.client.hud.terminal

import org.academy.api.client.gui.animation.EasingFunctions
import org.academy.api.client.gui.animation.TimeInterpolator
import org.academy.api.client.gui.widget.Widget

internal enum class AppOpening(
    val durationMillis: Long,
    val expansion: TimeInterpolator = EasingFunctions.EASE_OUT_CUBIC
) {
    QUICK(120),
    GLIDE(180, EasingFunctions.EASE_OUT_QUAD),
    SLIDE(160),
    RISE(170),
    CURTAIN(180);

    fun placePage(page: Widget, progress: Float) {
        val remaining = (1f - progress) * (1f - progress)
        page.translationX = if (this == SLIDE) 40f * remaining else 0f
        page.translationY = if (this == RISE) 24f * remaining else 0f
        page.revealY = if (this == CURTAIN) 1f - remaining else 1f
    }
}
