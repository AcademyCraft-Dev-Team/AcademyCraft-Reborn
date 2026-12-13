package org.academy.api.server.ability;

import net.minecraft.server.level.ServerPlayer;
import org.academy.api.common.ability.Skill;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.mentalout.config.MentaloutConfig;

/** Current learning record, independent of the user's toggle and transient ability state. */
public record SkillProgressView(boolean learned, float proficiency, boolean mastered, boolean enabledByServer) {
    public static SkillProgressView get(ServerPlayer player, Skill skill) {
        var data = skill.getRuntimeData(player).orElse(null);
        var enabled = SkillTuning.isSkillEnabled(player, skill)
                && (skill != Skills.MENTAL_TAKEOVER.get() || MentaloutConfig.allowMentalTakeover(player));
        return new SkillProgressView(data != null, data == null ? 0.0f : data.getProficiency(),
                data != null && data.isMaxProficiency(), enabled);
    }
}
