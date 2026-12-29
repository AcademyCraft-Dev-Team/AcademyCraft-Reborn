package org.academy.internal.common.ability.accelerator.reflection.compat;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import org.academy.internal.common.attachment.AttachmentTypes;

import java.util.Map;
import java.util.UUID;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import org.jspecify.annotations.Nullable;

public final class VectorProjectileRedirects {
    private static final String ORIGINAL_OWNER_PICKUP_TAG =
            "academy_vector_original_owner_pickup";
    private static final int HISTORY_LIMIT = 2_048;
    private static final long HISTORY_TICKS = 100;
    private static final WeakHashMap<ServerLevel, LinkedHashMap<UUID, Reflection>> RECENT = new WeakHashMap<>();

    private VectorProjectileRedirects() {
    }

    public static void clearPersistentDataForNewProjectile(CompoundTag data) {
        data.remove(ORIGINAL_OWNER_PICKUP_TAG);
    }

    public static VectorProjectileRedirectData get(Projectile projectile) {
        return VectorMotionRedirects.get(projectile);
    }

    public static boolean isRedirected(Projectile projectile) {
        return get(projectile).isRedirected()
                || projectile.getData(AttachmentTypes.VECTOR_REFLECTED_PROJECTILE.get());
    }

    public static VectorProjectileRedirectData mark(
            Projectile projectile,
            ServerPlayer redirector,
            VectorRedirectKind kind
    ) {
        return mark(projectile, (LivingEntity) redirector, kind);
    }

    public static VectorProjectileRedirectData mark(
            Projectile projectile,
            LivingEntity redirector,
            VectorRedirectKind kind
    ) {
        var current = get(projectile);
        VectorAttackAttributionResolver.captureProjectileOwner(projectile);
        var originalOwnerId = current.originalOwnerId() != null
                ? current.originalOwnerId()
                : VectorAttackAttributionResolver.originalProjectileOwnerId(projectile);
        var fingerprint = fingerprint(projectile, originalOwnerId, redirector);
        var data = VectorMotionRedirects.mark(
                projectile,
                originalOwnerId,
                redirector,
                kind,
                fingerprint
        );
        projectile.getPersistentData().putBoolean(ORIGINAL_OWNER_PICKUP_TAG, true);
        projectile.setData(AttachmentTypes.VECTOR_REFLECTED_PROJECTILE.get(), true);
        if (kind == VectorRedirectKind.REFLECTION && projectile.level() instanceof ServerLevel level) {
            var history = RECENT.computeIfAbsent(level, ignored -> new LinkedHashMap<>());
            history.remove(projectile.getUUID());
            history.put(projectile.getUUID(), new Reflection(redirector.getUUID(), level.getGameTime()));
            while (history.size() > HISTORY_LIMIT) history.pollFirstEntry();
        }
        return data;
    }

    public static List<UUID> recentBy(ServerPlayer player) {
        var level = player.level();
        var history = RECENT.get(level);
        if (history == null) return List.of();
        var cutoff = level.getGameTime() - HISTORY_TICKS;
        history.values().removeIf(reflection -> reflection.tick() < cutoff);
        return history.entrySet().stream().filter(entry -> entry.getValue().actor().equals(player.getUUID()))
                .map(Map.Entry::getKey).toList();
    }

    private record Reflection(UUID actor, long tick) {
    }

    /**
     * Keeps pickup authorization separate from the redirected projectile's current owner. The
     * current owner remains the redirector for damage and attribution, while the original shooter
     * may still recover a landed projectile. The persistent marker keeps this permission across
     * chunk saves without changing the projectile owner stored by vanilla.
     */
    public static boolean allowsOriginalOwnerPickup(@Nullable Projectile projectile, @Nullable Entity picker) {
        if (projectile == null || picker == null) return false;
        var data = get(projectile);
        var redirected = data.isRedirected()
                || projectile.getPersistentData()
                .getBoolean(ORIGINAL_OWNER_PICKUP_TAG)
                .orElse(false);
        var originalOwnerId = data.originalOwnerId() != null
                ? data.originalOwnerId()
                : VectorAttackAttributionResolver.originalProjectileOwnerId(projectile);
        return allowsOriginalOwnerPickup(redirected, originalOwnerId, picker.getUUID());
    }

    static boolean allowsOriginalOwnerPickup(
            boolean redirected,
            @Nullable UUID originalOwnerId,
            @Nullable UUID pickerId
    ) {
        return redirected && originalOwnerId != null && originalOwnerId.equals(pickerId);
    }

    static long fingerprint(Projectile projectile, UUID originalOwnerId, ServerPlayer redirector) {
        return fingerprint(projectile, originalOwnerId, (LivingEntity) redirector);
    }

    static long fingerprint(Projectile projectile, @Nullable UUID originalOwnerId, LivingEntity redirector) {
        var value = projectile.level().getGameTime();
        value = 31L * value + projectile.getId();
        value = 31L * value + redirector.getUUID().hashCode();
        value = 31L * value + (originalOwnerId == null ? 0 : originalOwnerId.hashCode());
        return value;
    }
}
