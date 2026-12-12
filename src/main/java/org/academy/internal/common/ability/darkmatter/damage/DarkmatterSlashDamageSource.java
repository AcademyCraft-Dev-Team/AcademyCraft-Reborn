package org.academy.internal.common.ability.darkmatter.damage;

import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageType;
import org.academy.api.common.damage.SkillDamageSource;

/** Suppresses vanilla impact for the slash alone, without tagging all dark-matter damage. */
public final class DarkmatterSlashDamageSource extends SkillDamageSource {
    public DarkmatterSlashDamageSource(SkillDamageSource original) {
        super(original.typeHolder(), original.getDirectEntity(), original.getEntity(), original.getSkill());
    }

    @Override
    public boolean is(TagKey<DamageType> tag) {
        return DamageTypeTags.NO_KNOCKBACK.equals(tag) || super.is(tag);
    }
}
