package org.academy.internal.server.ability;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.ability.AbilityActorContext;
import org.academy.api.server.ability.AreaEffectTargets;
import org.academy.api.server.ability.SkillTuning;
import org.academy.api.server.ability.accelerator.VectorCombatEffects.PlasmaCharge;
import org.academy.api.server.ability.accelerator.VectorCombatEffects.Provider;
import org.academy.internal.common.ability.accelerator.skills.lv1.VectorBlast;
import org.academy.internal.common.ability.accelerator.skills.lv2.KineticEnergyApplied;
import org.academy.internal.common.ability.accelerator.skills.lv2.dirstrike.DirStrike;
import org.academy.internal.common.ability.accelerator.skills.lv5.BloodflowReverse;
import org.academy.internal.common.ability.accelerator.skills.lv5.PlasmaGeneration;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.BlackWingAttackPacket;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.BlackWingStatePacket;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.VortexAttackPattern;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.WingFlightSupport;
import org.academy.internal.common.sounds.SoundEvents;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.entity.EntityTypes;
import org.academy.internal.common.world.entity.skill.Plasma;
import org.academy.internal.server.damage.AbilityDamageService;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;

import java.util.List;
import java.util.function.Predicate;

public final class VectorCombatEffectsBinding implements Provider {
    public VectorCombatEffectsBinding() {
    }

    @Override
    public void blast(AbilityActorContext actor, Predicate<LivingEntity> permitted) {
        VectorBlast.Server.fire(actor.subject(), actor.level(),
                actor.milestone(), SkillTuning.rangeMultiplier(actor.level(), actor.skill()),
                (float) (actor.abilityPower() * actor.damageMultiplier()), permitted, permitted);
    }

    @Override
    public void blackSweep(AbilityActorContext actor, Predicate<LivingEntity> permitted, LivingEntity target) {
        var time = actor.level().getGameTime();
        var id = actor.subject().getId();
        var start = new BlackWingStatePacket(id, time, 0, true);
        var strike = new BlackWingAttackPacket(id,
                VortexAttackPattern.COMPRESSED_THRUST, time,
                List.of(target.getBoundingBox().getCenter()), time, 1, 0f);
        for (var observer : actor.level().getChunkSource().chunkMap.getPlayersWatching(actor.subject())) {
            MisakaNetworkServer.send(observer, start);
            MisakaNetworkServer.send(observer, strike);
        }
        WingFlightSupport.fanAttack(actor.subject(), actor.skill(),
                actor.milestone(), (float) actor.damageMultiplier(), SkillTuning.rangeMultiplier(actor.level(), actor.skill()), permitted);
    }

    @Override
    public void shockwave(AbilityActorContext actor, Vec3 center, Vec3 direction, int strength,
                          Predicate<LivingEntity> permitted) {
        int tier = Math.clamp(strength, KineticEnergyApplied.MIN_IMPACT_LEVEL, KineticEnergyApplied.MAX_ACTOR_IMPACT_LEVEL);
        float radius = KineticEnergyApplied.getActorImpactRadius(tier) * (actor.milestone() >= 2 ? 1.15f : 1f);
        float range = radius * SkillTuning.rangeMultiplier(actor.level(), actor.skill());
        float damage = KineticEnergyApplied.getActorImpactDamage(tier, (float) actor.abilityPower(), (float) actor.damageMultiplier());
        var source = SkillDamageSource.of(actor.subject(), actor.skill(), DamageTypes.CTA);
        KineticEnergyApplied.Server.spawnShockwave(actor.level(), actor.subject(), center, direction, range, tier);
        for (var target : AreaEffectTargets.inSphereByBoundsCenter(actor.level(), center, range, permitted))
            KineticEnergyApplied.Server.applyImpactDamage(actor.level(), actor.subject(), target, source, damage, actor.milestone() >= 3, permitted);
    }

    @Override
    public void stomp(AbilityActorContext actor, Vec3 ground, Predicate<LivingEntity> permitted) {
        DirStrike.Server.strike(actor.subject(), actor.level(), false, actor.milestone(),
                SkillTuning.rangeMultiplier(actor.level(), actor.skill()),
                DirStrike.getDamage((float) actor.abilityPower(), (float) actor.damageMultiplier()), permitted);
    }

    @Override
    public void hit(AbilityActorContext actor, LivingEntity target, float damage) {
        AbilityDamageService.apply(actor.subject(), target, actor.skill(), AbilityDamageService.Request.of(damage).withType(DamageTypes.VEC));
    }

    @Override
    public void reverseBloodflow(AbilityActorContext actor, LivingEntity target) {
        BloodflowReverse.Server.applyHit(actor.subject(), target, actor.milestone(),
                (float) (actor.subject() instanceof ServerPlayer
                        ? actor.damageMultiplier() : actor.abilityPower() * actor.damageMultiplier()));
    }

    @Override
    public @Nullable PlasmaCharge chargePlasma(AbilityActorContext actor, Vec3 focus, float volume) {
        var plasma = new Plasma(EntityTypes.PLASMA.get(), actor.level());
        plasma.setPos(focus);
        plasma.setOwnerEntityId(actor.subject().getId());
        plasma.setGatherProgress(.01f);
        if (!actor.level().addFreshEntity(plasma)) return null;
        actor.level().playSound(null, actor.subject().blockPosition(),
                SoundEvents.PLASMA_GENERATION.get(),
                SoundSource.PLAYERS, volume, 1f);
        return new PlasmaCharge() {
            private boolean finished;
            private int ticks;

            public void update(Vec3 position, int chargeTicks) {
                if (finished) return;
                ticks = Math.clamp(chargeTicks, 0, PlasmaGeneration.MAX_CHARGE_TICKS);
                plasma.setPos(position);
                plasma.setGatherProgress(Math.max(.01f, PlasmaGeneration.getChargeProgress(0, ticks)));
            }

            public void fire(Vec3 target, Predicate<LivingEntity> permitted) {
                if (finished) return;
                int stage = PlasmaGeneration.calculateStage(actor.milestone() >= 2 ? Math.round(ticks / .8f) : ticks);
                if (stage <= 0) {
                    close();
                    return;
                }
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
