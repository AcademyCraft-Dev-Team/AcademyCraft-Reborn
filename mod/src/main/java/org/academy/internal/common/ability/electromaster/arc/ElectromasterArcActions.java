package org.academy.internal.common.ability.electromaster.arc;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.internal.common.ability.electromaster.skills.lv5.ForcedEvolution;
import org.academy.internal.common.ability.shared.linear.LinearAttackExecutor;
import org.academy.internal.common.ability.shared.linear.LinearAttackPayload;
import org.academy.internal.common.ability.shared.linear.LinearReflectionResolver;
import org.academy.internal.common.ability.shared.linear.LinearSegment;
import org.academy.internal.server.ability.ElectromasterGraphEffects;
import org.academy.internal.server.team.TeamRelations;

/**
 * Shared damage and visual path for secondary electric arcs.
 */
public final class ElectromasterArcActions {
    private ElectromasterArcActions() {
    }

    public static boolean strikeChain(ServerLevel level, ServerPlayer attacker, SkillDamageSource source,
                                      LivingEntity origin, LivingEntity target, float damage) {
        var phase = ForcedEvolution.phase(attacker);
        var payload = LinearAttackPayload.builder(attacker, source.getSkill(),
                        phase.source(source.withElectricalChargePoints(1)), 0.125f * phase.range)
                .damage(unused -> damage * phase.damage)
                .targetFilter(entity -> entity instanceof LivingEntity && entity != origin)
                .outboundTargetFilter(entity -> !TeamRelations.areAllied(attacker, entity))
                .build();
        var attack = LinearReflectionResolver.resolve(level, new LinearSegment(
                origin.getBoundingBox().getCenter(), target.getBoundingBox().getCenter()), payload);
        ElectromasterGraphEffects.spawnBolt(level, attack.outbound().start(), attack.outbound().end(),
                ElectromasterGraphEffects.BoltStyle.CHAIN, phase.range);
        attack.returnSegment().ifPresent(segment ->
                ElectromasterGraphEffects.spawnBolt(level, segment.start(), segment.end(),
                        ElectromasterGraphEffects.BoltStyle.CHAIN, phase.range));
        return LinearAttackExecutor.execute(level, attack, payload).outboundHits().contains(target);
    }
}
