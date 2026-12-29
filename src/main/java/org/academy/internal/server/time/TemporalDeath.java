package org.academy.internal.server.time;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import org.academy.AcademyCraft;
import org.academy.api.server.time.TemporalPauseSource;
import org.academy.api.server.time.TemporalScope;
import org.academy.mixin.common.TemporalOrbAccess;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;

/** An accepted death and its receipts. Never infer loot ownership by proximity. */
final class TemporalDeath {
    private static final int MAX_RECEIPTS = 16;
    private static final int MAX_BYTES = 64 * 1024;
    final long tick;
    final Mob actor;
    private final CompoundTag snapshot;
    private final List<ExperienceOrb> orbs = new ArrayList<>();
    private final List<Drop> drops = new ArrayList<>();
    private int expectedXp;
    private boolean observed;
    private boolean rejected;

    TemporalDeath(long tick, Mob actor, ServerLevel level) {
        this.tick = tick;
        this.actor = actor;
        var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        actor.saveWithoutId(output);
        snapshot = output.buildResult();
        if (snapshot.sizeInBytes() > MAX_BYTES || snapshot.contains("Passengers")) {
            throw new IllegalArgumentException("Unsupported death snapshot");
        }
    }

    void captureItems(Collection<ItemEntity> items) {
        if (observed || items.size() > MAX_RECEIPTS) {
            rejected = true;
            return;
        }
        for (var item : items) drops.add(new Drop(item, item.getItem().copy()));
    }

    void verifyItems(Collection<ItemEntity> items, boolean cancelled) {
        observed = true;
        if (cancelled || drops.size() != items.size()) rejected = true;
        for (var drop : drops) {
            if (!items.contains(drop.entity) || drop.stackMismatch()) rejected = true;
        }
    }

    void experience(int amount) {
        if (amount < 0 || expectedXp != 0) rejected = true;
        expectedXp = amount;
    }

    void reject() { rejected = true; }

    void orb(ExperienceOrb orb) {
        if (orbs.size() == MAX_RECEIPTS) rejected = true;
        else orbs.add(orb);
    }

    void validate(ServerLevel level, TemporalScope scope, TemporalRuntime runtime) {
        if (rejected) return;
        if (!observed || immune(actor, runtime) || actor.isAlive()
                || actor.isRemoved() && actor.getRemovalReason() != Entity.RemovalReason.KILLED
                || !scope.contains(level.dimension(), actor.position(), actor.getUUID())) {
            rejected = true;
            return;
        }
        for (var drop : drops) {
            if (drop.stackMismatch() || ownershipLost(level, scope, runtime, drop.entity)) rejected = true;
        }
        // Vanilla can merge XP during award or later. Neither case permits removing another award.
        long amount = 0;
        for (var orb : orbs) {
            if (((TemporalOrbAccess) orb).academy$orbCount() != 1 || ownershipLost(level, scope, runtime, orb)) rejected = true;
            amount += orb.getValue();
        }
        if (amount != expectedXp) rejected = true;
    }

    private static boolean immune(Entity entity, TemporalRuntime runtime) {
        return runtime.isImmune(entity, TemporalPauseSource.ACADEMY_PAUSE)
                || runtime.isRateImmune(entity, TemporalPauseSource.ACADEMY_PAUSE);
    }

    private boolean ownershipLost(ServerLevel level, TemporalScope scope, TemporalRuntime runtime, Entity entity) {
        return entity.isRemoved() || entity.level() != level || level.getEntity(entity.getUUID()) != entity
                || immune(entity, runtime) || entity.isPassenger() || entity.isVehicle()
                || runtime.hasSingleTimeline(entity.getUUID())
                || !(scope instanceof TemporalScope.Entities ? entity.distanceToSqr(actor) <= 16 * 16
                && !runtime.inAreaTimeline(entity)
                : scope.contains(level.dimension(), entity.position()));
    }

    @Nullable Mob revive(ServerLevel level, TemporalScope scope, TemporalRuntime runtime, TemporalActorFrame state) {
        validate(level, scope, runtime);
        var position = state.motion().position();
        var pos = BlockPos.containing(position);
        if (rejected || !hasChunkAt(level, pos) || !level.isInWorldBounds(pos)
                || !level.getWorldBorder().isWithinBounds(pos) || !hasChunkAt(level, actor.blockPosition())
                || !scope.contains(level.dimension(), position, actor.getUUID())) return null;
        for (var dimension : level.getServer().getAllLevels()) {
            var existing = dimension.getEntity(actor.getUUID());
            if (existing != null && existing != actor) return null;
        }
        var replacement = prepare(level, state);
        if (replacement == null || immune(replacement, runtime)) return null;
        if (!actor.isRemoved()) {
            if (level.getEntity(actor.getUUID()) != actor || actor.isAlive()) return null;
            actor.discard();
            if (!actor.isRemoved()) return null;
        }
        // Admission can be vetoed or change the loot. Consume nothing on a failed admission.
        boolean committed = false;
        try {
            if (!level.addWithUUID(replacement) || level.getEntity(actor.getUUID()) != replacement
                    || !replacement.getUUID().equals(actor.getUUID()) || replacement.level() != level
                    || replacement.position().distanceToSqr(position) > 1.0e-8
                    || immune(replacement, runtime) || !replacement.isAlive()
                    || drops.stream().anyMatch(drop -> drop.stackMismatch() || ownershipLost(level, scope, runtime, drop.entity))
                    || orbs.stream().anyMatch(orb -> ownershipLost(level, scope, runtime, orb)
                    || ((TemporalOrbAccess) orb).academy$orbCount() != 1)) return null;
            for (var drop : drops) drop.entity.discard();
            for (var orb : orbs) orb.discard();
            if (drops.stream().anyMatch(drop -> !drop.entity.isRemoved())
                    || orbs.stream().anyMatch(orb -> !orb.isRemoved())) return null;
            committed = true;
            return replacement;
        } catch (RuntimeException error) {
            AcademyCraft.LOGGER.warn("Temporal admission failed for {}", actor.getUUID(), error);
            return null;
        } finally {
            if (!committed && !replacement.isRemoved()) replacement.discard();
        }
    }

    private @Nullable Mob prepare(ServerLevel level, TemporalActorFrame state) {
        try {
            var living = state.living();
            if (living == null || !Float.isFinite(living.health()) || living.health() <= 0
                    || !(actor.getType().create(level, EntitySpawnReason.LOAD) instanceof Mob replacement)) return null;
            snapshot.putFloat(LivingEntity.TAG_HEALTH, living.health());
            snapshot.putShort(LivingEntity.TAG_DEATH_TIME, (short) 0);
            replacement.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), snapshot));
            if (!replacement.getUUID().equals(actor.getUUID()) || !replacement.isAlive()
                    || !state.motion().apply(level, replacement, state.motion().entityId())
                    || !level.noCollision(replacement, replacement.getBoundingBox())) return null;
            return replacement;
        } catch (RuntimeException error) {
            AcademyCraft.LOGGER.warn("Could not restore temporal death snapshot for {}", actor.getUUID(), error);
            return null;
        }
    }

    private record Drop(ItemEntity entity, ItemStack stack) {
        boolean stackMismatch() {
            return stack.isEmpty() || !ItemStack.matches(stack, entity.getItem());
        }
    }
}
