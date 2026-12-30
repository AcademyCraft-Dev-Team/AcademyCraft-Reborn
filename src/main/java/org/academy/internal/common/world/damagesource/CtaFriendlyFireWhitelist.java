package org.academy.internal.common.world.damagesource;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import org.academy.api.server.ability.CoordinatedEmpowermentQuery;
import org.academy.internal.common.util.ServerHost;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;

public final class CtaFriendlyFireWhitelist {
    private static final String TAG_PREFIX = "tag:";
    private static final int RECENT_PLAYER_HOSTILITY_TICKS = 100;
    private static final List<String> DEFAULT = List.of("tamed", "touhou_little_maid:maid");

    private CtaFriendlyFireWhitelist() {
    }

    public static boolean shouldProtect(@Nullable Player attacker, @Nullable LivingEntity target) {
        if (attacker == null || target == null) return false;
        if (attacker instanceof ServerPlayer serverAttacker
                && CoordinatedEmpowermentQuery.isCoordinatedAlly(serverAttacker, target)) {
            return true;
        }
        // A sister retaliating against a player must not bypass the explicit friendly-fire switch.
        if (target instanceof MisakaSisterEntity && FriendlyFireSetting.shouldPrevent(attacker, target)) return true;
        if (isHostileTowardPlayer(target)) return false;
        if (FriendlyFireSetting.shouldPrevent(attacker, target)) return true;
        for (var entry : getList(attacker)) {
            if (!matchesEntry(target, entry)) continue;
            var ownerId = FriendlyFireSetting.getOwnerUuid(target);
            if (ownerId != null && ownerId.equals(attacker.getUUID())) return true;
        }
        return false;
    }

    private static boolean isHostileTowardPlayer(LivingEntity target) {
        if (target instanceof Player) return false;
        if (target instanceof Mob mob && mob.getTarget() instanceof Player) return true;
        return target.getLastHurtMob() instanceof Player
                && target.tickCount - target.getLastHurtMobTimestamp() <= RECENT_PLAYER_HOSTILITY_TICKS;
    }

    public static boolean isWhitelisted(@Nullable Entity entity) {
        if (entity == null) return false;
        for (var entry : getList(entity)) if (matchesEntry(entity, entry)) return true;
        return false;
    }

    private static List<String> getList(Entity entity) {
        try {
            var server = ServerHost.server(entity.level());
            if (server == null || !server.hasAcademyCraftServer()) return DEFAULT;
            var configured = server.getAcademyCraftServer().getGenericConfig().friendlyFire.ctaWhitelist;
            return configured == null ? DEFAULT : configured;
        } catch (Throwable ignored) {
            return DEFAULT;
        }
    }

    private static boolean matchesEntry(@Nullable Entity entity, @Nullable String entry) {
        if (entity == null || entry == null || entry.isBlank()) return false;
        if ("tamed".equalsIgnoreCase(entry)) return FriendlyFireSetting.getOwnerUuid(entity) != null;
        if (entry.regionMatches(true, 0, TAG_PREFIX, 0, TAG_PREFIX.length())) {
            var id = Identifier.tryParse(entry.substring(TAG_PREFIX.length()).strip());
            if (id == null) return false;
            var tag = TagKey.create(BuiltInRegistries.ENTITY_TYPE.key(), id);
            return entity.getType().builtInRegistryHolder().is(tag);
        }
        var id = Identifier.tryParse(entry.strip());
        return id != null && Objects.equals(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()), id);
    }
}
