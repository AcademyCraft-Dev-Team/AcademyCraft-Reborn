package org.academy.internal.server.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundChangeDifficultyPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundSetDefaultSpawnPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetExperiencePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import org.academy.AcademyCraft;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class PlayerInstanceRebuilder {
    private static final ThreadLocal<Boolean> REBUILDING = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final Map<UUID, double[][]> SAFE_SPOTS = new ConcurrentHashMap<>();

    private PlayerInstanceRebuilder() {
    }

    public static boolean isRebuilding() {
        return Boolean.TRUE.equals(REBUILDING.get());
    }

    public static void recordSafeSpot(ServerPlayer player) {
        if (player.hasDisconnected() || player.isRemoved()) return;
        var level = player.serverLevel();
        if (!player.onGround() || player.getY() < level.getMinBuildHeight() + 1) return;
        var slots = SAFE_SPOTS.computeIfAbsent(player.getUUID(), ignored -> new double[2][]);
        slots[1] = slots[0];
        slots[0] = new double[]{player.getX(), player.getY(), player.getZ()};
    }

    public static void clearPlayer(UUID uuid) {
        SAFE_SPOTS.remove(uuid);
    }

    public static void clearAll() {
        SAFE_SPOTS.clear();
    }

    public static void ensureRosterIntegrity(ServerPlayer player) {
        if (player.hasDisconnected()) return;
        var server = player.getServer();
        var level = player.serverLevel();
        if (server == null) return;
        PlayerListBridge.ensureListed(server.getPlayerList(), player);
        if (!level.players().contains(player)) {
            try {
                level.players().add(player);
            } catch (Throwable ignored) {
            }
            try {
                level.getChunkSource().addEntity(player);
            } catch (IllegalStateException ignored) {
            } catch (Throwable error) {
                AcademyCraft.LOGGER.warn("Failed to restore player chunk tracking for {}", player.getUUID(), error);
            }
        }
        EntityCallbackBridge.ensureCallback(level, player);
    }

    public static @Nullable ServerPlayer rebuildInPlace(ServerPlayer old, float targetHealth) {
        if (isRebuilding() || old.hasDisconnected()) return null;
        var server = old.getServer();
        if (server == null) return null;
        var level = old.serverLevel();
        var yRot = old.getYRot();
        var xRot = old.getXRot();
        var sx = old.getX();
        var sy = old.getY();
        var sz = old.getZ();

        if (sy < level.getMinBuildHeight() + 1) {
            var safe = latestSafeSpot(old.getUUID());
            if (safe != null) {
                sx = safe[0];
                sy = safe[1];
                sz = safe[2];
            } else {
                var gy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                        Mth.floor(sx), Mth.floor(sz));
                if (gy > level.getMinBuildHeight()) {
                    sy = gy;
                } else {
                    BlockPos spawn = level.getSharedSpawnPos();
                    int spawnTop = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                            spawn.getX(), spawn.getZ());
                    sx = spawn.getX() + 0.5;
                    sy = Math.max(spawnTop, spawn.getY());
                    sz = spawn.getZ() + 0.5;
                }
            }
        }

        return rebuildAt(old, targetHealth, server, level, sx, sy, sz, yRot, xRot);
    }

    private static double @Nullable [] latestSafeSpot(UUID uuid) {
        var slots = SAFE_SPOTS.get(uuid);
        if (slots == null) return null;
        return slots[0] != null ? slots[0] : slots[1];
    }

    private static @Nullable ServerPlayer rebuildAt(
            ServerPlayer old,
            float targetHealth,
            MinecraftServer server,
            ServerLevel level,
            double x,
            double y,
            double z,
            float yRot,
            float xRot
    ) {
        var previous = REBUILDING.get();
        REBUILDING.set(Boolean.TRUE);
        try {
            var snapshot = snapshotInventory(old);
            var snapshotX = old.getX();
            var snapshotY = old.getY();
            var snapshotZ = old.getZ();
            var list = server.getPlayerList();

            PlayerListBridge.removePlayer(list, old);
            level.removePlayerImmediately(old, Entity.RemovalReason.DISCARDED);

            var fresh = new ServerPlayer(server, level, old.getGameProfile(), old.clientInformation());
            fresh.connection = old.connection;
            fresh.connection.player = fresh;
            fresh.restoreFrom(old, true);
            fresh.setId(old.getId());
            fresh.setMainArm(old.getMainArm());
            for (var tag : old.getTags()) {
                fresh.addTag(tag);
            }
            fresh.removeAllEffects();
            fresh.dead = false;
            fresh.deathTime = 0;
            fresh.hurtTime = 0;
            fresh.hurtDuration = 0;
            fresh.fallDistance = 0.0f;
            fresh.clearFire();
            fresh.setTicksFrozen(0);
            fresh.moveTo(x, y, z, yRot, xRot);
            var maxHealth = fresh.getMaxHealth();
            var clampedHealth = Float.isFinite(targetHealth) && targetHealth > 0.0f
                    ? Math.min(targetHealth, maxHealth)
                    : maxHealth;
            fresh.setHealth(clampedHealth);

            level.addRespawnedPlayer(fresh);
            PlayerListBridge.addPlayer(list, fresh);
            fresh.initInventoryMenu();

            fresh.connection.send(new ClientboundRespawnPacket(
                    fresh.createCommonSpawnInfo(level),
                    ClientboundRespawnPacket.KEEP_ALL_DATA
            ));
            fresh.connection.teleport(x, y, z, yRot, xRot);
            fresh.connection.send(new ClientboundSetDefaultSpawnPositionPacket(
                    level.getSharedSpawnPos(),
                    level.getSharedSpawnAngle()
            ));
            fresh.connection.send(new ClientboundChangeDifficultyPacket(
                    level.getLevelData().getDifficulty(),
                    level.getLevelData().isDifficultyLocked()
            ));
            fresh.connection.send(new ClientboundSetExperiencePacket(
                    fresh.experienceProgress,
                    fresh.totalExperience,
                    fresh.experienceLevel
            ));
            list.sendLevelInfo(fresh, level);
            list.sendPlayerPermissionLevel(fresh);
            restoreInventoryIfNeeded(fresh, level, snapshot, snapshotX, snapshotY, snapshotZ);
            fresh.inventoryMenu.broadcastFullState();
            fresh.onUpdateAbilities();
            return fresh;
        } catch (Throwable error) {
            AcademyCraft.LOGGER.warn("Player instance rebuild failed for {}", old.getUUID(), error);
            return null;
        } finally {
            REBUILDING.set(previous);
        }
    }

    private static List<ItemStack> snapshotInventory(ServerPlayer player) {
        var inv = player.getInventory();
        var size = inv.getContainerSize();
        var snapshot = new ArrayList<ItemStack>(size);
        for (int i = 0; i < size; i++) {
            snapshot.add(inv.getItem(i).copy());
        }
        return snapshot;
    }

    private static void restoreInventoryIfNeeded(
            ServerPlayer fresh,
            ServerLevel level,
            List<ItemStack> snapshot,
            double sx,
            double sy,
            double sz
    ) {
        var inv = fresh.getInventory();
        boolean hadItems = false;
        for (var stack : snapshot) {
            if (!stack.isEmpty()) {
                hadItems = true;
                break;
            }
        }
        if (!hadItems || !inv.isEmpty()) return;
        var box = new AABB(sx - 16, sy - 32, sz - 16, sx + 16, sy + 16, sz + 16);
        for (var item : level.getEntitiesOfClass(ItemEntity.class, box)) {
            if (item.tickCount <= 5) {
                item.discard();
            }
        }
        var size = Math.min(inv.getContainerSize(), snapshot.size());
        for (int i = 0; i < size; i++) {
            inv.setItem(i, snapshot.get(i).copy());
        }
    }

    private static final class PlayerListBridge {
        private static final @Nullable Field PLAYERS_FIELD = resolveField(List.class);
        private static final @Nullable Field PLAYERS_BY_UUID_FIELD = resolveField(Map.class);

        private static @Nullable Field resolveField(Class<?> targetType) {
            for (var field : PlayerList.class.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers()) && targetType.isAssignableFrom(field.getType())) {
                    if (field.trySetAccessible()) return field;
                }
            }
            return null;
        }

        @SuppressWarnings("unchecked")
        static void removePlayer(PlayerList list, ServerPlayer player) {
            if (PLAYERS_FIELD == null) return;
            try {
                var players = (List<ServerPlayer>) PLAYERS_FIELD.get(list);
                if (players != null) players.remove(player);
            } catch (Throwable ignored) {
            }
        }

        @SuppressWarnings("unchecked")
        static void addPlayer(PlayerList list, ServerPlayer player) {
            try {
                if (PLAYERS_FIELD != null) {
                    var players = (List<ServerPlayer>) PLAYERS_FIELD.get(list);
                    if (players != null && !players.contains(player)) {
                        players.add(player);
                    }
                }
                if (PLAYERS_BY_UUID_FIELD != null) {
                    var byUuid = (Map<UUID, ServerPlayer>) PLAYERS_BY_UUID_FIELD.get(list);
                    if (byUuid != null) {
                        byUuid.put(player.getUUID(), player);
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        static void ensureListed(PlayerList list, ServerPlayer player) {
            addPlayer(list, player);
        }
    }

    private static final class EntityCallbackBridge {
        private static final @Nullable Field LEVEL_CALLBACK_FIELD = resolveCallbackField();

        private static @Nullable Field resolveCallbackField() {
            for (var field : Entity.class.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers()) && field.getType() == EntityInLevelCallback.class) {
                    if (field.trySetAccessible()) return field;
                }
            }
            return null;
        }

        static void ensureCallback(ServerLevel level, ServerPlayer player) {
            if (LEVEL_CALLBACK_FIELD == null) return;
            try {
                var callback = LEVEL_CALLBACK_FIELD.get(player);
                if (callback == null || callback == EntityInLevelCallback.NULL) {
                    if (level.getEntity(player.getUUID()) == null) {
                        level.addDuringTeleport(player);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    }
}
