package org.academy.addon.common.world.entity.projectile;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.ItemSupplier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.academy.addon.common.darkmatter.damage.DarkmatterLawMark;
import org.academy.addon.common.darkmatter.targeting.DarkmatterTargeting;
import org.academy.addon.registry.AddonItems;
import org.academy.addon.registry.AddonSkills;
import org.academy.addon.server.ability.DarkmatterGraphEffects;
import org.academy.api.common.damage.SkillDamageSource;
import org.jspecify.annotations.Nullable;
import java.util.UUID;
import static org.academy.AcademyServices.SKILL_ACTIONS;

public final class DarkmatterFeatherProjectile extends AbstractArrow implements ItemSupplier {
    private static final EntityDataAccessor<Boolean> PASSED_TARGET = SynchedEntityData.defineId(
            DarkmatterFeatherProjectile.class, EntityDataSerializers.BOOLEAN);
    private @Nullable UUID targetId;
    private float damage = 1.0f;
    private float exposureBurstDamage;
    private int maximumLifetime = 40;
    private boolean outputAdjustmentBypassed;
    private int exitTicks;

    public DarkmatterFeatherProjectile(EntityType<? extends AbstractArrow> type, Level level) {
        super(type, level);
        pickup = Pickup.DISALLOWED;
        setNoGravity(true);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(PASSED_TARGET, false);
    }

    public boolean hasPassedTarget() {
        return entityData.get(PASSED_TARGET);
    }

    @Override
    protected boolean canHitEntity(Entity entity) {

        return !hasPassedTarget() && super.canHitEntity(entity);
    }

    public void configure(
            ServerPlayer owner,
            @Nullable LivingEntity target,
            @Nullable Vec3 direction,
            float damage,
            float exposureBurstDamage
    ) {
        configure(owner, target, direction, damage, exposureBurstDamage, false);
    }

    public void configure(
            ServerPlayer owner,
            @Nullable LivingEntity target,
            @Nullable Vec3 direction,
            float damage,
            float exposureBurstDamage,
            boolean outputAdjustmentBypassed
    ) {
        configure((LivingEntity) owner, target, direction, damage, exposureBurstDamage, outputAdjustmentBypassed);
    }

    public void configure(
            LivingEntity owner,
            @Nullable LivingEntity target,
            @Nullable Vec3 direction,
            float damage,
            float exposureBurstDamage,
            boolean outputAdjustmentBypassed
    ) {
        setOwner(owner);
        entityData.set(PASSED_TARGET, false);
        exitTicks = 0;
        targetId = target == null ? null : target.getUUID();
        this.damage = Math.max(0.0f, Float.isFinite(damage) ? damage : 0.0f);
        this.exposureBurstDamage = Math.max(
                0.0f, Float.isFinite(exposureBurstDamage) ? exposureBurstDamage : 0.0f);
        this.outputAdjustmentBypassed = outputAdjustmentBypassed;
        moveTo(owner.getX(), owner.getEyeY() - 0.15, owner.getZ(),
                owner.getYRot(), owner.getXRot());
        var initial = target == null
                ? direction
                : target.getBoundingBox().getCenter().subtract(position());
        if (initial == null || initial.lengthSqr() < 1.0e-8) {
            initial = owner.getLookAngle();
        }
        var velocity = initial.normalize().scale(1.65);
        setDeltaMovement(velocity);
    }

    @Override
    public void tick() {
        if (level() instanceof ServerLevel && hasPassedTarget() && --exitTicks <= 0) {
            discard();
            return;
        }
        if (level() instanceof ServerLevel server && !hasPassedTarget() && targetId != null) {
            if (!(server.getEntity(targetId) instanceof LivingEntity target)
                    || !target.isAlive() || target.isRemoved()) {

                discard();
                return;
            }
            var desired = target.getBoundingBox().getCenter().subtract(position());
            if (desired.lengthSqr() > 1.0e-8) {
                var blended = getDeltaMovement().normalize().scale(0.65)
                        .add(desired.normalize().scale(0.35));
                if (blended.lengthSqr() > 1.0e-8) {
                    setDeltaMovement(blended.normalize().scale(1.65));
                }
            }
        }
        super.tick();
        if (level() instanceof ServerLevel && tickCount >= maximumLifetime) discard();
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        if (level().isClientSide()) return;

        if (hasPassedTarget()) return;
        if (!(level() instanceof ServerLevel level)
                || !(getOwner() instanceof LivingEntity owner)
                || !(result.getEntity() instanceof LivingEntity target)
                || !DarkmatterTargeting.isAttackableBy(owner, target)) {
            discard();
            return;
        }
        var source = SkillDamageSource.of(owner, owner instanceof ServerPlayer
                ? AddonSkills.DARKMATTER_RADIATION.get() : AddonSkills.DARKMATTER_SHAPING.get());
        if (target.isInvulnerableTo(source)) {
            discard();
            return;
        }
        target.invulnerableTime = 0;
        var hit = outputAdjustmentBypassed
                ? SKILL_ACTIONS.callWithoutOutputAdjustment(() -> hurtTarget(
                level, target, source, damage, exposureBurstDamage))
                : hurtTarget(level, target, source, damage, exposureBurstDamage);
        if (hit && owner instanceof ServerPlayer player) {
            AddonSkills.DARKMATTER_RADIATION.get().reportActivity(player, true);
            DarkmatterGraphEffects.lightContact(target);
        }
        var velocity = getDeltaMovement();
        if (!hit || velocity.lengthSqr() < 1.0e-8) {
            discard();
            return;
        }
        var forward = velocity.normalize();
        var farSide = result.getLocation().add(forward.scale(target.getBbWidth() + target.getBbHeight() + 2));
        var exit = target.getBoundingBox().inflate(0.1).clip(farSide, result.getLocation()).orElse(target.position());
        exitTicks = Math.clamp(1 + (int) Math.ceil((result.getLocation().distanceTo(exit) + 1.5) / velocity.length()), 2, 16);
        entityData.set(PASSED_TARGET, true);
        targetId = null;
        setDeltaMovement(forward.scale(1.65));
    }

    private static boolean hurtTarget(
            ServerLevel level,
            LivingEntity target,
            SkillDamageSource source,
            float damage,
            float exposureBurstDamage
    ) {
        var hit = damage > 0.0f && DarkmatterTargeting.hurt(level, target, source, damage);
        if (exposureBurstDamage > 0.0f && target.isAlive()) {
            target.invulnerableTime = 0;
            hit |= DarkmatterLawMark.damageDetonation(target, source, exposureBurstDamage);
        }
        return hit;
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        if (!level().isClientSide()) discard();
    }

    @Override
    public ItemStack getItem() {
        return new ItemStack(AddonItems.DARKMATTER_FEATHER.get());
    }

    @Override
    protected ItemStack getDefaultPickupItem() {
        return getItem();
    }

    @Override
    public void readAdditionalSaveData(CompoundTag input) {
        super.readAdditionalSaveData(input);
        if (input.contains("academy_target", Tag.TAG_STRING)) {
            var value = input.getString("academy_target");
            try {
                targetId = UUID.fromString(value);
            } catch (IllegalArgumentException ignored) {
                targetId = null;
            }
        }
        damage = (input.contains("academy_damage_milli", Tag.TAG_ANY_NUMERIC) ? input.getInt("academy_damage_milli") : 1_000) / 1_000.0f;
        exposureBurstDamage = input.getInt("academy_exposure_burst_milli") / 1_000.0f;
        maximumLifetime = Math.max(5, (input.contains("academy_maximum_lifetime", Tag.TAG_ANY_NUMERIC) ? input.getInt("academy_maximum_lifetime") : 40));
        outputAdjustmentBypassed = input.getInt("academy_output_adjustment_bypassed") != 0;
        exitTicks = Math.clamp(input.getInt("academy_exit_ticks"), 0, 16);
        entityData.set(PASSED_TARGET, exitTicks > 0);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag output) {
        super.addAdditionalSaveData(output);
        if (targetId != null) output.putString("academy_target", targetId.toString());
        output.putInt("academy_damage_milli", Math.round(damage * 1_000.0f));
        output.putInt("academy_exposure_burst_milli",
                Math.round(exposureBurstDamage * 1_000.0f));
        output.putInt("academy_maximum_lifetime", maximumLifetime);
        output.putInt("academy_output_adjustment_bypassed",
                outputAdjustmentBypassed ? 1 : 0);
        output.putInt("academy_exit_ticks", exitTicks);
    }
}
