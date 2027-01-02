package org.academy.internal.common.ability.accelerator.skills.lv5.wing;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.Pose;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.entity.EntityExecutionService;
import org.academy.api.server.entity.SurvivalDefense;
import org.academy.api.server.entity.SurvivalDefenseLease;
import org.academy.api.server.entity.SurvivalDefenseProfile;
import org.academy.api.server.util.ServerPlayerUtil;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.academy.internal.common.world.damagesource.CtaFriendlyFireWhitelist;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.server.entity.PlayerInstanceRebuilder;
import org.academy.mixin.common.LivingEntityDamageInvoker;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@EventBusSubscriber
public final class WingSurvivalRuntime {
    public static final int BERSERK_DURATION_TICKS = 200;
    public static final int BERSERK_COOLDOWN_TICKS = 600;
    public static final int BERSERK_ATTACK_INTERVAL_TICKS = 10;
    public static final int WHITE_REBUILD_FREE_WINDOW_TICKS = 40;
    public static final float WHITE_REBUILD_CP_RATIO = 0.20f;
    public static final float BLACK_HEALTH_FLOOR = 1.0f;

    private static final Map<UUID, State> STATES = new ConcurrentHashMap<>();

    private WingSurvivalRuntime() {
    }

    public static boolean hasLearnedBlackWing(ServerPlayer player) {
        return Skills.BLACK_WING.get().getRuntimeData(player).isPresent();
    }

    public static boolean hasLearnedWhiteWing(ServerPlayer player) {
        return Skills.WHITE_WING.get().getRuntimeData(player).isPresent();
    }

    public static boolean isBerserk(ServerPlayer player) {
        var state = STATES.get(player.getUUID());
        return state != null && state.berserkUntilTick > player.level().getGameTime();
    }

    public static boolean isFriendlyTarget(ServerPlayer player, LivingEntity target) {
        if (target == player) return true;
        if (player.isAlliedTo(target)) return true;
        if (target instanceof OwnableEntity ownable && ownable.getOwner() == player) {
            return true;
        }
        return CtaFriendlyFireWhitelist.shouldProtect(player, target)
                || PvpSetting.shouldPrevent(player, target);
    }

    public static boolean interceptImagineBreaker(ServerPlayer player, float amount) {
        if (!Float.isFinite(amount) || amount <= 0.0f) return false;
        if (isBerserk(player)) {
            enforceBerserkFloor(player);
            return true;
        }
        var current = EntityControlApi.getAuthoritativeHealth(player);
        var remaining = Math.max(0.0f, current - amount);
        if (remaining <= 0.0f) {
            return tryInterceptLethal(player);
        }
        return false;
    }

    public static boolean tryInterceptLethal(ServerPlayer player) {
        if (player.hasDisconnected()
                || player.isCreative()
                || player.isSpectator()
                || PlayerInstanceRebuilder.isRebuilding()
                || EntityExecutionService.isTerminal(player)) {
            return false;
        }
        if (hasLearnedWhiteWing(player)) {
            return handleWhiteWingRebuild(player);
        }
        if (hasLearnedBlackWing(player)) {
            return handleBlackWingBerserk(player);
        }
        return false;
    }

    private static boolean handleWhiteWingRebuild(ServerPlayer player) {
        var uuid = player.getUUID();
        var state = STATES.computeIfAbsent(uuid, ignored -> new State());
        releaseBerserk(state);
        var now = player.level().getGameTime();
        if (state.lastRebuildTick == now) {
            ((LivingEntityDamageInvoker) player).academy$setDead(false);
            player.deathTime = 0;
            EntityControlApi.forceSetTrueHealth(player, player.getMaxHealth());
            return true;
        }
        boolean inFreeWindow = now <= state.whiteFreeRebuildUntilTick;
        if (!inFreeWindow) {
            var system = AbilitySystemServer.getSystem(player);
            var maxCp = system.getPlayerMaxCP(uuid);
            var cost = maxCp * WHITE_REBUILD_CP_RATIO;
            if (!Float.isFinite(cost) || cost <= 0.0f || system.getPlayerAvailableCP(uuid) < cost) {
                return false;
            }
            system.setPlayerAvailableCP(uuid, Math.max(0.0f, system.getPlayerAvailableCP(uuid) - cost));
        }
        state.lastRebuildTick = now;
        var fresh = PlayerInstanceRebuilder.rebuildInPlace(player, player.getMaxHealth());
        if (fresh == null) {
            return false;
        }
        if (!inFreeWindow) {
            state.whiteFreeRebuildUntilTick = now + WHITE_REBUILD_FREE_WINDOW_TICKS;
        }
        return true;
    }

    private static boolean handleBlackWingBerserk(ServerPlayer player) {
        var uuid = player.getUUID();
        var state = STATES.computeIfAbsent(uuid, ignored -> new State());
        var now = player.level().getGameTime();
        if (now < state.berserkUntilTick) {
            enforceBerserkFloor(player);
            return true;
        }
        if (now < state.berserkCooldownUntilTick) {
            return false;
        }
        releaseBerserk(state);
        state.defenseLease = SurvivalDefense.acquire(player, SurvivalDefenseProfile.absolute(BLACK_HEALTH_FLOOR));
        state.berserkUntilTick = now + BERSERK_DURATION_TICKS;
        state.berserkCooldownUntilTick = state.berserkUntilTick + BERSERK_COOLDOWN_TICKS;
        state.lastBerserkAttackTick = now - BERSERK_ATTACK_INTERVAL_TICKS;
        enforceBerserkFloor(player);
        BlackWing.Server.forceActivateBerserk(player);
        return true;
    }

    private static void enforceBerserkFloor(ServerPlayer player) {
        ((LivingEntityDamageInvoker) player).academy$setDead(false);
        player.deathTime = 0;
        player.hurtTime = 0;
        player.hurtDuration = 0;
        if (player.getPose() == Pose.DYING) {
            player.setPose(Pose.STANDING);
        }
        SurvivalDefense.repairNow(player);
        PlayerInstanceRebuilder.ensureRosterIntegrity(player);
        var current = EntityControlApi.getAuthoritativeHealth(player);
        if (!Float.isFinite(current) || current < BLACK_HEALTH_FLOOR) {
            EntityControlApi.forceSetTrueHealth(player, BLACK_HEALTH_FLOOR);
        }
    }

    private static void releaseBerserk(State state) {
        var lease = state.defenseLease;
        state.defenseLease = null;
        state.berserkUntilTick = 0L;
        if (lease != null) {
            lease.close();
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && tryInterceptLethal(player)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !ServerPlayerUtil.isOnline(player)) return;
        if (hasLearnedWhiteWing(player)) {
            PlayerInstanceRebuilder.recordSafeSpot(player);
        }
        var state = STATES.get(player.getUUID());
        if (state == null) return;
        var now = player.level().getGameTime();
        if (hasLearnedWhiteWing(player) && state.defenseLease != null) {
            releaseBerserk(state);
            return;
        }
        if (state.berserkUntilTick > 0L && now < state.berserkUntilTick) {
            enforceBerserkFloor(player);
            BlackWing.Server.ensureBerserkActive(player);
            if (now - state.lastBerserkAttackTick >= BERSERK_ATTACK_INTERVAL_TICKS) {
                state.lastBerserkAttackTick = now;
                BlackWing.Server.performBerserkOmnidirectionalAttack(player);
            }
        } else if (state.defenseLease != null) {
            releaseBerserk(state);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            var state = STATES.remove(player.getUUID());
            if (state != null) releaseBerserk(state);
            PlayerInstanceRebuilder.clearPlayer(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent ignored) {
        for (var state : STATES.values()) {
            releaseBerserk(state);
        }
        STATES.clear();
        PlayerInstanceRebuilder.clearAll();
    }

    private static final class State {
        long berserkUntilTick;
        long berserkCooldownUntilTick;
        long lastBerserkAttackTick;
        @Nullable SurvivalDefenseLease defenseLease;
        long whiteFreeRebuildUntilTick;
        long lastRebuildTick = Long.MIN_VALUE;
    }
}
