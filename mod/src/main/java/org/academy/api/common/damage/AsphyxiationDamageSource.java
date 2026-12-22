package org.academy.api.common.damage;

public final class AsphyxiationDamageSource extends SkillDamageSource {
    public AsphyxiationDamageSource(SkillDamageSource original) {
        super(original.typeHolder(), original.getDirectEntity(), original.getEntity(), original.getSkill());
    }
}
