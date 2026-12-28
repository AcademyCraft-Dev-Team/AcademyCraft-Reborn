package org.academy.internal.common.world.entity.skill;

import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.structure.upgrade.StructureDamage;
import org.academy.api.common.structure.upgrade.StructureDamages;
import org.academy.api.common.structure.upgrade.StructureOperation;
import org.academy.api.common.structure.upgrade.StructurePathDamage;
import org.academy.api.common.vfx.PlasmaChargeVisuals;
import org.academy.api.common.vfx.SkillVfxState;
import org.academy.api.server.vfx.SkillVfxService;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.effect.TimedSkillEffectRuntime;
import org.academy.internal.common.sounds.SoundEvents;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;
import org.academy.internal.common.world.entity.RenderOnlyEntity;
import org.academy.internal.common.world.level.block.DarkmatterConfigurableBlock;
import org.academy.internal.server.time.TemporalEntityTracking;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;

public class Plasma extends RenderOnlyEntity {
    private static final EntityDataAccessor<Float> GATHER_PROGRESS = SynchedEntityData.defineId(
            Plasma.class, EntityDataSerializers.FLOAT
    );
    private static final EntityDataAccessor<Boolean> LAUNCHED = SynchedEntityData.defineId(
            Plasma.class, EntityDataSerializers.BOOLEAN
    );
    private static final EntityDataAccessor<Integer> OWNER_ENTITY_ID = SynchedEntityData.defineId(
            Plasma.class, EntityDataSerializers.INT
    );
    private static final int MAX_FLIGHT_TICKS = 20 * 30;
    private static final int LAUNCH_DELAY_TICKS = 4;

    private @Nullable UUID ownerUUID;
    private @Nullable Predicate<LivingEntity> actorTargets;
    private @Nullable Vec3 targetPosition;
    private double travelSpeed;
    private float damage;
    private float damageRadius;
    private float explosionPower;
    private float launchScale = 1f;
    private boolean destroyBlocks;
    private int proficiencyMilestone;
    private int launchDelayTicks;
    private int flightTicks;
    private @Nullable Vec3 visualChargeOrigin;
    private SkillVfxState.@Nullable Plasma visualSnapshot;
    private long visualReceivedAt;

    public Plasma(EntityType<?> entityType, Level level) {
        super(entityType, level);
        noPhysics = true;
        setNoGravity(true);
    }

    private static void destroyExplosionBlocks(
            ServerLevel level,
            ServerPlayer owner,
            Vec3 center,
            float radius
    ) {
        final var rayCount = 24;
        final var goldenAngle = Mth.PI * (3.0 - Mth.sqrt((float) (5.0)));
        var authority = new StructureDamage.ActiveActor(new StructureOperation.ActorContext(level, owner));
        for (var index = 0; index < rayCount; index++) {
            var y = 1.0 - 2.0 * (index + 0.5) / rayCount;
            var horizontal = Mth.sqrt((float) (Math.max(0.0, 1.0 - y * y)));
            var angle = index * goldenAngle;
            var direction = new Vec3(
                    Mth.cos(angle) * horizontal,
                    y,
                    Mth.sin(angle) * horizontal
            );
            StructurePathDamage.Request ray;
            try {
                ray = new StructurePathDamage.Request(center, center.add(direction.scale(radius)), 0.7f,
                        3, StructureDamage.DropPolicy.NO_DROPS, false, true, false, true, true, null);
            } catch (IllegalArgumentException invalidPath) {
                continue;
            }
            StructureDamages.service().path(authority, ray, new PlasmaTransmission(radius));
        }
    }

    private static final class PlasmaTransmission implements StructurePathDamage.Transmission {
        private double power;

        private PlasmaTransmission(float power) {
            this.power = power;
        }

        @Override
        public boolean passes(BlockState state, BlockGetter view, BlockPos position, double traveled) {
            if (!(state.getBlock() instanceof DarkmatterConfigurableBlock)) return true;
            // Vanilla rays lose 0.225 power per 0.3 blocks, plus a resistance cost at contact.
            power -= (state.getExplosionResistance(view, position, null) + .3) * .3;
            return power > traveled * .75;
        }
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(GATHER_PROGRESS, 0.0f);
        builder.define(LAUNCHED, false);
        builder.define(OWNER_ENTITY_ID, 0);
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide() || !isLaunched()) return;
        var target = targetPosition;
        if (++flightTicks > MAX_FLIGHT_TICKS || target == null) {
            discard();
            return;
        }
        if (launchDelayTicks > 0) {
            launchDelayTicks--;
            setDeltaMovement(Vec3.ZERO);
            return;
        }

        var delta = target.subtract(position());
        var distance = delta.length();
        var finalStep = distance <= travelSpeed;
        var movement = finalStep ? delta : delta.scale(travelSpeed / distance);
        setDeltaMovement(movement);
        move(MoverType.SELF, movement);
        if (finalStep && position().distanceToSqr(target) <= 1.0E-12 && !TemporalEntityTracking.blockMotion(this)) {
            impact();
            discard();
        }
    }

    public void launch(UUID ownerUUID, Vec3 targetPosition, double travelSpeed,
                       float damage, float damageRadius, float explosionPower,
                       boolean destroyBlocks, int proficiencyMilestone) {
        launch(ownerUUID, targetPosition, travelSpeed, damage, damageRadius, explosionPower,
                destroyBlocks, proficiencyMilestone,
                PlasmaChargeVisuals.formation(getGatherProgress()));
    }

    public void launch(UUID ownerUUID, Vec3 targetPosition, double travelSpeed,
                       float damage, float damageRadius, float explosionPower,
                       boolean destroyBlocks, int proficiencyMilestone, float launchScale) {
        this.ownerUUID = ownerUUID;
        this.targetPosition = targetPosition;
        this.travelSpeed = Math.max(0.05, travelSpeed);
        this.damage = Math.max(0.0f, damage);
        this.damageRadius = Math.max(0.0f, damageRadius);
        this.explosionPower = Math.max(0.0f, explosionPower);
        this.destroyBlocks = destroyBlocks;
        this.proficiencyMilestone = Math.clamp(proficiencyMilestone, 0, 3);
        this.launchDelayTicks = LAUNCH_DELAY_TICKS;
        this.flightTicks = 0;
        this.launchScale = Float.isFinite(launchScale) ? Math.clamp(launchScale, 0f, 1f) : 0f;
        entityData.set(LAUNCHED, true);
    }

    private float impactVolume = 1f;

    public void launchForActor(LivingEntity owner, Vec3 target, double speed, float damage,
                               float radius, int milestone, Predicate<LivingEntity> permitted, float volume) {
        actorTargets = Objects.requireNonNull(permitted);
        impactVolume = Math.clamp(volume, 0f, 1f);
        launch(owner.getUUID(), target, speed, damage, radius, 0, false, milestone);
    }

    private void impact() {
        if (!(level() instanceof ServerLevel level)) return;
        var impact = position();
        SkillVfxService.plasmaImpact(level, impact, damageRadius);
        var sourceEntity = ownerUUID == null ? null : actorTargets == null
                ? level.getServer().getPlayerList().getPlayer(ownerUUID) : level.getEntity(ownerUUID);
        LivingEntity owner = sourceEntity instanceof LivingEntity living ? living : null;

        level.playSound(null, impact.x, impact.y, impact.z,
                SoundEvents.PLASMA_GENERATION_BOOM.get(), SoundSource.PLAYERS, impactVolume, 1.0f);

        if (owner != null && damage > 0.0f && damageRadius > 0.0f) {
            var source = SkillDamageSource.of(
                    owner,
                    Skills.PLASMA_GENERATION.get(),
                    DamageTypes.VEC
            );
            var radiusSquared = damageRadius * damageRadius;
            var area = new AABB(impact, impact).inflate(damageRadius);
            for (var target : level.getEntitiesOfClass(
                    LivingEntity.class,
                    area,
                    target -> target != owner
                            && target.isAlive() && (actorTargets == null || actorTargets.test(target))
                            && target.distanceToSqr(impact) <= radiusSquared
            )) {
                SkillDamageUtil.applyVerifiedTrueHealth(target, source, damage);
            }
            if (proficiencyMilestone >= 3) {
                for (var pulse = 1; pulse <= 5; pulse++) {
                    TimedSkillEffectRuntime.schedule(owner, pulse * 20, () -> {
                        if (owner.isRemoved() || !owner.isAlive()) return;
                        for (var target : level.getEntitiesOfClass(
                                LivingEntity.class,
                                area,
                                entity -> entity != owner && entity.isAlive() && (actorTargets == null || actorTargets.test(entity))
                                        && entity.distanceToSqr(impact) <= radiusSquared)) {
                            SkillDamageUtil.applyVerifiedTrueHealth(
                                    target, source, damage * 0.08f);
                        }
                    });
                }
            }
        }

        if (destroyBlocks && owner instanceof ServerPlayer player && explosionPower > 0.0f) {
            destroyExplosionBlocks(level, player, impact, explosionPower);
        }
    }

    @Override
    public boolean broadcastToPlayer(ServerPlayer player) { return false; }

    public Vec3 visualTarget() { return targetPosition == null ? position() : targetPosition; }
    public float visualSpeed() { return (float) travelSpeed; }
    public int visualLaunchDelay() { return launchDelayTicks; }
    public float getLaunchScale() { return launchScale; }
    public @Nullable Vec3 visualChargeOrigin() { return visualChargeOrigin; }

    public void applyVisualSnapshot(SkillVfxState.Plasma state, float elapsed) {
        if (!level().isClientSide()) throw new IllegalStateException("Visual snapshot on server");
        visualSnapshot = state;
        launchScale = state.launchScale();
        visualReceivedAt = System.nanoTime() - (long) (elapsed * 50_000_000L);
        if (!state.launched()) visualChargeOrigin = state.chargeOrigin();
        entityData.set(LAUNCHED, state.launched());
        setGatherProgress(state.launched() ? 1f : Math.clamp(state.progress() + elapsed * state.chargeRate(), 0f, 1f));
        setPos(visualPosition());
    }

    public Vec3 visualPosition() {
        var state = visualSnapshot;
        if (state == null) return position();
        float elapsed = Math.min(25f, (System.nanoTime() - visualReceivedAt) / 50_000_000f);
        // Charge/focus capture this position once, before the mirror has ever ticked.
        return state.positionAt(elapsed);
    }

    public float getGatherProgress() {
        return entityData.get(GATHER_PROGRESS);
    }

    public void setGatherProgress(float progress) {
        entityData.set(GATHER_PROGRESS, Mth.clamp(progress, 0.0f, 1.0f));
    }

    public boolean isLaunched() {
        return entityData.get(LAUNCHED);
    }

    public int getOwnerEntityId() {
        return entityData.get(OWNER_ENTITY_ID);
    }

    public void setOwnerEntityId(int entityId) {
        entityData.set(OWNER_ENTITY_ID, entityId);
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }
}
