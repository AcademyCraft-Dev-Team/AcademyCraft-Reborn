package org.academy.api.server.ability;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import org.academy.api.common.ability.LearningHelper;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.SkillSystems;
import org.academy.api.common.ability.data.SkillData;
import org.academy.api.common.ability.event.SkillExecutionPreEvent;

/**
 * Learned capability, independent of a hybrid skill's individual mode switches.
 */
public final class SkillAvailability {
    private SkillAvailability() {
    }

    public static boolean isLearnedAndAvailable(ServerPlayer subject, Skill skill) {
        return skill.isAccessible(subject) && SkillTuning.isSkillEnabled(subject, skill)
                && LearningHelper.isSkillAvailableForCategory(SkillSystems.of(subject)
                .getPlayerAbilityCategory(subject.getUUID()), skill)
                && skill.getRuntimeData(subject).map(SkillData::isEnabled).orElse(false);
    }

    /**
     * Applies the same paralysis and external cancellation gate as ordinary skill casts.
     */
    public static boolean requestExecution(ServerPlayer subject, Skill skill, boolean continuous) {
        if (!isLearnedAndAvailable(subject, skill) || !subject.isAlive() || subject.isSpectator()) return false;
        var event = new SkillExecutionPreEvent(skill, subject, continuous);
        NeoForge.EVENT_BUS.post(event);
        return !event.isCanceled();
    }
}
