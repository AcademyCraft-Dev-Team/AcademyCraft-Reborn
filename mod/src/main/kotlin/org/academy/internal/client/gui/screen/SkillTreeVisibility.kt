package org.academy.internal.client.gui.screen

import org.academy.api.common.ability.SkillScope

object SkillTreeVisibility {
    @JvmStatic
    fun shouldDisplay(
        scope: SkillScope,
        learned: Boolean,
        dependenciesSatisfied: Boolean,
        conditionsSatisfied: Boolean
    ): Boolean = scope == SkillScope.COMMON || learned || dependenciesSatisfied && conditionsSatisfied
}
