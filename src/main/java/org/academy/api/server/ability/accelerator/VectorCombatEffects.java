package org.academy.api.server.ability.accelerator;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.ability.AbilityActorContext;
import org.academy.api.server.damage.AbilityDamageService;
import org.academy.api.server.vfx.SkillVfxService;
import org.academy.internal.common.ability.accelerator.skills.lv2.dirstrike.DirStrike;
import org.academy.internal.common.ability.accelerator.skills.lv2.KineticEnergyApplied;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.internal.common.ability.accelerator.skills.lv2.dirstrike.DirStrikeVisualPacket;
import org.academy.internal.common.ability.accelerator.skills.lv5.BloodflowReverse;
import org.academy.internal.common.ability.accelerator.skills.lv5.PlasmaGeneration;
import org.academy.internal.common.ability.effect.TimedSkillEffectRuntime;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.entity.EntityTypes;
import org.academy.internal.common.world.entity.skill.Plasma;

import java.util.function.Predicate;

/** Server-thread effects of an authorized cast. The caller owns costs and target admission. */
public final class VectorCombatEffects {
    private VectorCombatEffects() {}

    public static void blast(AbilityActorContext actor, Predicate<LivingEntity> permitted) {
        org.academy.internal.common.ability.accelerator.skills.lv1.VectorBlast.Server.fire(actor.subject(), actor.level(),
                actor.milestone(), org.academy.api.server.ability.SkillTuning.rangeMultiplier(actor.level(), actor.skill()),
                (float) (actor.abilityPower() * actor.damageMultiplier()), permitted, permitted);
    }

    public static void blackSweep(AbilityActorContext actor, Predicate<LivingEntity> permitted, LivingEntity target) {
        var time = actor.level().getGameTime();
        var id = actor.subject().getId();
        var start = new org.academy.internal.common.ability.accelerator.skills.lv5.wing.BlackWingStatePacket(id, time, 0, true);
        var strike = new org.academy.internal.common.ability.accelerator.skills.lv5.wing.BlackWingAttackPacket(id,
                org.academy.api.common.ability.VortexAttackPattern.COMPRESSED_THRUST, time,
                java.util.List.of(target.getBoundingBox().getCenter()), time, 1, 0f);
        for (var observer : actor.level().getChunkSource().chunkMap.getPlayersWatching(actor.subject())) {
            org.misaka.MisakaNetworkServer.send(observer, start);
            org.misaka.MisakaNetworkServer.send(observer, strike);
        }
        org.academy.internal.common.ability.accelerator.skills.lv5.wing.WingFlightSupport.fanAttack(actor.subject(), actor.skill(),
                actor.milestone(), (float) actor.damageMultiplier(), org.academy.api.server.ability.SkillTuning.rangeMultiplier(actor.level(), actor.skill()), permitted);
    }

    /** Executes an authorized shockwave with strength 1 through 6. */
    public static void shockwave(AbilityActorContext actor, Vec3 center, Vec3 direction, int strength,
                                 Predicate<LivingEntity> permitted) {
        int tier = Math.clamp(strength, KineticEnergyApplied.MIN_IMPACT_LEVEL, KineticEnergyApplied.MAX_ACTOR_IMPACT_LEVEL);
        float radius = KineticEnergyApplied.getActorImpactRadius(tier) * (actor.milestone() >= 2 ? 1.15f : 1f);
        float range = radius * org.academy.api.server.ability.SkillTuning.rangeMultiplier(actor.level(), actor.skill());
        float damage = KineticEnergyApplied.getActorImpactDamage(tier, (float) actor.abilityPower(), (float) actor.damageMultiplier());
        var source = SkillDamageSource.of(actor.subject(), actor.skill(), DamageTypes.CTA);
        KineticEnergyApplied.Server.spawnShockwave(actor.level(), actor.subject(), center, direction, range, tier);
        for (var target : org.academy.api.server.ability.AreaEffectTargets.inSphereByBoundsCenter(actor.level(), center, range, permitted))
            KineticEnergyApplied.Server.applyImpactDamage(actor.level(), actor.subject(), target, source, damage, actor.milestone() >= 3, permitted);
    }

    public static void stomp(AbilityActorContext actor, Vec3 ground, Predicate<LivingEntity> permitted) {
        DirStrike.Server.strike(actor.subject(), actor.level(), false, actor.milestone(),
                org.academy.api.server.ability.SkillTuning.rangeMultiplier(actor.level(), actor.skill()),
                DirStrike.getDamage((float) actor.abilityPower(), (float) actor.damageMultiplier()), permitted);
    }

    public static void hit(AbilityActorContext actor, LivingEntity target, float damage) {
        AbilityDamageService.apply(actor.subject(), target, actor.skill(), AbilityDamageService.Request.of(damage).withType(DamageTypes.VEC));
    }

    public static void reverseBloodflow(AbilityActorContext actor, LivingEntity target) {
        BloodflowReverse.Server.applyHit(actor.subject(), target, actor.milestone(),
                (float) (actor.subject() instanceof net.minecraft.server.level.ServerPlayer
                        ? actor.damageMultiplier() : actor.abilityPower() * actor.damageMultiplier()));
    }

    public interface PlasmaCharge extends AutoCloseable {
        void update(Vec3 focus, int chargeTicks);
        void fire(Vec3 target, Predicate<LivingEntity> permitted);
        @Override void close();
    }

    public static PlasmaCharge chargePlasma(AbilityActorContext actor, Vec3 focus, float volume) {
        var plasma = new Plasma(EntityTypes.PLASMA.get(), actor.level());
        plasma.setPos(focus);
        plasma.setOwnerEntityId(actor.subject().getId());
        plasma.setGatherProgress(.01f);
        if (!actor.level().addFreshEntity(plasma)) return null;
        actor.level().playSound(null, actor.subject().blockPosition(),
                org.academy.internal.common.sounds.SoundEvents.PLASMA_GENERATION.get(),
                net.minecraft.sounds.SoundSource.PLAYERS, volume, 1f);
        return new PlasmaCharge() {
            private boolean finished;
            private int ticks;
            public void update(Vec3 position, int chargeTicks) {
                if (finished) return;
                ticks = Math.clamp(chargeTicks, 0, PlasmaGeneration.MAX_CHARGE_TICKS);
                plasma.setPos(position);
                plasma.setGatherProgress(Math.max(.01f, PlasmaGeneration.getChargeProgress(ticks)));
            }
            public void fire(Vec3 target, Predicate<LivingEntity> permitted) {
                if (finished) return;
                int stage = PlasmaGeneration.calculateStage(actor.milestone() >= 2 ? Math.round(ticks / .8f) : ticks);
                if (stage <= 0) { close(); return; }
                finished = true;
                plasma.launchForActor(actor.subject(), target, PlasmaGeneration.TRAVEL_SPEED,
                        (float) (stage * PlasmaGeneration.DAMAGE_PER_STAGE * actor.abilityPower() * actor.damageMultiplier()),
                        stage * PlasmaGeneration.RADIUS_PER_STAGE * (actor.milestone() >= 2 ? 1.1f : 1f), actor.milestone(), permitted, volume);
            }
            public void close() {
                if (!finished) plasma.discard();
                finished = true;
            }
        };
    }
}
