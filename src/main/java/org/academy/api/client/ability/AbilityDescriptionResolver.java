package org.academy.api.client.ability;

import net.minecraft.client.Minecraft;
import net.minecraft.locale.Language;
import net.minecraft.resources.Identifier;
import org.academy.AcademyCraft;
import org.academy.api.common.util.L10nUtil;
import org.academy.api.common.ability.AbilityDescriptionFormatter;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.attribute.PlayerAttributes;
import org.academy.api.server.ability.SkillTuning;
import org.academy.internal.common.ability.AbilityCategoryNames;
import org.academy.internal.common.ability.proficiency.ProficiencyPolicy;
import org.academy.internal.server.config.AbilityConfig;
import org.jspecify.annotations.Nullable;

import java.util.Map;

/**
 * Client-side resolver that formats localized skill, proficiency, and program-node descriptions
 * against the live synchronized {@link SkillTuning}, {@link ProficiencyPolicy}, and local player
 * {@link PlayerAttributes}.
 */
public final class AbilityDescriptionResolver {
    private static final Identifier MENTALOUT_CATEGORY = AcademyCraft.academy(AbilityCategoryNames.MENTALOUT);

    private static final AbilityDescriptionFormatter.SkillLookup CLIENT_SKILL_LOOKUP =
            new AbilityDescriptionFormatter.SkillLookup() {
                @Override
                public SkillTuning.Entry entry(String skillPath) {
                    return SkillTuning.clientEntry(skillPath);
                }

                @Override
                public float globalDamageMultiplier() {
                    return SkillTuning.clientDamageMultiplier((String) null);
                }
            };

    private AbilityDescriptionResolver() {
    }

    public static String resolveSkillDescription(@Nullable Skill skill) {
        if (skill == null) return "";
        return resolveSkillDescription(skill, L10nUtil.get(skill.getDescriptionId() + ".desc"));
    }

    public static String resolveSkillDescription(@Nullable Skill skill, @Nullable String rawTemplate) {
        if (rawTemplate == null || rawTemplate.isEmpty()) return "";
        if (skill == null) return rawTemplate;
        return AbilityDescriptionFormatter.format(rawTemplate, contextForSkill(skill));
    }

    public static String resolveSkillProficiency(@Nullable Skill skill, int threshold) {
        if (skill == null) return "";
        String key = skill.getDescriptionId() + ".proficiency." + threshold;
        String raw = Language.getInstance().getOrDefault(key);
        return AbilityDescriptionFormatter.format(raw, contextForSkill(skill));
    }

    public static String resolveProgramNodeDescription(@Nullable Identifier category, @Nullable String translationKey) {
        if (translationKey == null || translationKey.isEmpty()) return "";
        String raw = Language.getInstance().getOrDefault(translationKey);
        return AbilityDescriptionFormatter.format(raw, contextForProgram(category));
    }

    public static String resolvePrecisionNodeDescription(String translationKey) {
        return resolveProgramNodeDescription(MENTALOUT_CATEGORY, translationKey);
    }

    /**
     * Lightweight stamp combining server tuning revision, proficiency policy, and the local
     * player's precision operation range attribute so client UI tooltip caches invalidate
     * automatically whenever config or attributes change.
     */
    public static long clientCacheStamp() {
        long revision = SkillTuning.clientRevision();
        long policyHash = Integer.toUnsignedLong(ProficiencyPolicy.client().hashCode());
        long rangeBits = Double.doubleToRawLongBits(localPrecisionRangeMultiplier());
        return (revision * 31L + policyHash) * 31L + rangeBits;
    }

    private static AbilityDescriptionFormatter.Context contextForSkill(Skill skill) {
        var entry = SkillTuning.clientEntry(skill);
        var skillPath = skill.getKey().getPath();
        return new AbilityDescriptionFormatter.Context(
                skillPath,
                SkillTuning.clientDamageMultiplier(skill),
                SkillTuning.clientRangeMultiplier(skill),
                SkillTuning.clientCostMultiplier(skill),
                SkillTuning.clientMaxHealthDamageMultiplier(skill),
                SkillTuning.clientAllowsMaxHealthDamage(skill),
                entry.iterationTicks(),
                entry.floatParams(),
                SkillTuning.clientCategoryTuning(),
                ProficiencyPolicy.client(),
                localPrecisionRangeMultiplier(),
                skill.getCategory().getKey(),
                CLIENT_SKILL_LOOKUP
        );
    }

    private static AbilityDescriptionFormatter.Context contextForProgram(@Nullable Identifier category) {
        return new AbilityDescriptionFormatter.Context(
                null,
                SkillTuning.clientDamageMultiplier((String) null),
                1.0f,
                1.0f,
                1.0f,
                true,
                AbilityConfig.SkillSettings.USE_DEFAULT,
                Map.of(),
                SkillTuning.clientCategoryTuning(),
                ProficiencyPolicy.client(),
                localPrecisionRangeMultiplier(),
                category,
                CLIENT_SKILL_LOOKUP
        );
    }

    private static double localPrecisionRangeMultiplier() {
        var minecraft = Minecraft.getInstance();
        var player = minecraft == null ? null : minecraft.player;
        if (player == null) return 1.0;
        var attribute = player.getAttribute(PlayerAttributes.PRECISION_OPERATION_RANGE_MULTIPLIER);
        if (attribute == null) return 1.0;
        double value = attribute.getValue();
        return Double.isFinite(value) && value > 0.0 ? value : 1.0;
    }
}
