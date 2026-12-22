package org.academy.api.common.damage;

/** Aeromanip asphyxiation damage at full suffocation, settling via authoritative true-health like LawDetonationDamageSource. */
public final class AsphyxiationDamageSource extends SkillDamageSource {
    public AsphyxiationDamageSource(SkillDamageSource original) {
        super(original.typeHolder(), original.getDirectEntity(), original.getEntity(), original.getSkill());
    }
}
