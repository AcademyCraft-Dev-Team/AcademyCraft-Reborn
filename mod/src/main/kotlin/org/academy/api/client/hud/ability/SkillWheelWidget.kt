package org.academy.api.client.hud.ability

import com.mojang.blaze3d.platform.InputConstants
import org.academy.api.client.gui.animation.EasingFunctions
import org.academy.api.client.gui.animation.ObjectAnimator
import org.academy.api.client.gui.dsl.add
import org.academy.api.client.gui.widget.AbstractWidget
import org.academy.api.client.gui.widget.WheelPickerWidget
import org.academy.api.client.gui.widget.Widget

internal class SelectedSkillKey<T : Any>(private val selected: () -> T?) {
    private var pressed: T? = null

    fun target(action: Int): T? = when (action) {
        InputConstants.PRESS -> selected().also { pressed = it }
        InputConstants.RELEASE -> pressed.also { pressed = null }
        else -> null
    }
}

internal class SkillWheelWidget<T : Any>(
    private val skills: () -> List<T>,
    private val hidden: () -> Boolean,
    private val createItem: (T) -> AbstractWidget
) : WheelPickerWidget() {
    private var currentSkills: List<T> = emptyList()
    private var wasHidden: Boolean? = null

    val selectedSkillInfo: T?
        get() = currentSkills.getOrNull(targetSelectedPosition)

    override fun onAttached() {
        super.onAttached()
        wasHidden = null
        setFrameUpdate {
            refreshItems(skills(), hidden())
            true
        }
    }

    override fun computeItemScale(distanceRatio: Float): Float = 1f - distanceRatio * 0.07f

    private fun refreshItems(next: List<T>, hidden: Boolean) {
        if (hidden == wasHidden && next == currentSkills) return
        wasHidden = hidden
        currentSkills = next.toList()
        clearChildren()
        if (currentSkills.isEmpty() || hidden) {
            visibility = Widget.Visibility.GONE
            return
        }
        visibility = Widget.Visibility.VISIBLE
        currentSkills.forEachIndexed { index, info ->
            add("skill_$index", createItem(info)) {
                startPlacementAnimation(
                    ObjectAnimator.ofFloat({ alpha = it }, 0f, 1f)
                        .setDuration(200L)
                        .setStartDelay((index * 30L).coerceAtMost(240L))
                        .setInterpolator(EasingFunctions.EASE_OUT_QUAD)
                )
            }
        }
    }
}
