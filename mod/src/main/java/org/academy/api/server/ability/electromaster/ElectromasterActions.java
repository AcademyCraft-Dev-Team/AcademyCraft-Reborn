package org.academy.api.server.ability.electromaster;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyElectricalActions;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.ability.AbilityActorContext;
import org.academy.api.server.ability.AbilityExecutionHandle;

import java.util.List;
import java.util.function.Predicate;

public final class ElectromasterActions {
    private ElectromasterActions() {
    }

    public static StrikeResult linearStrike(LivingEntity caster, Skill skill,
                                            SkillDamageSource source, Vec3 start, Vec3 end, float radius, float damage,
                                            Predicate<LivingEntity> allowed, BoltStyle style) {
        return AcademyElectricalActions.linearStrike(caster, skill, source, start, end, radius, damage, allowed, style);
    }

    public static void fireArc(AbilityActorContext actor, LivingEntity target, Predicate<LivingEntity> allowed) {
        AcademyElectricalActions.fireArc(actor, target, allowed);
    }

    public static void fireLance(AbilityActorContext actor, LivingEntity target, Predicate<LivingEntity> allowed) {
        AcademyElectricalActions.fireLance(actor, target, allowed);
    }

    public static float damage(AbilityActorContext actor, float base) {
        return AcademyElectricalActions.damage(actor, base);
    }

    public static boolean contactHit(LivingEntity caster, LivingEntity target, Skill skill, float damage,
                                     Predicate<LivingEntity> allowed, boolean particles) {
        return AcademyElectricalActions.contactHit(caster, target, skill, damage, allowed, particles);
    }

    public static AbilityExecutionHandle electricalContact(AbilityActorContext actor, Predicate<LivingEntity> allowed) {
        return AcademyElectricalActions.electricalContact(actor, allowed);
    }

    public static AbilityExecutionHandle lightningNova(AbilityActorContext actor, Predicate<LivingEntity> allowed) {
        return AcademyElectricalActions.lightningNova(actor, allowed);
    }

    public enum BoltStyle {ARC, LANCE, CHAIN}

    public record StrikeResult(List<Entity> outboundHits,
                               List<Entity> returnHits) {
    }
}
