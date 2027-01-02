package org.academy.internal.server.misaka;

import org.academy.internal.common.ability.mentalout.control.MentalControlRuntime;
import org.academy.internal.common.ability.mentalout.control.PlayerControlSessionManager;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.attribute.AbilityFactor;
import org.academy.api.common.misaka.EquipmentPerformance;
import org.academy.api.common.misaka.EquipmentTargeting;
import org.academy.api.common.misaka.MisakaEquipmentSlots;
import org.academy.api.server.ability.EquipmentEffects;
import org.academy.internal.common.network.misaka.MisakaEquipmentStatePacket;
import org.academy.internal.common.world.item.MisakaEquipmentItem;
import org.academy.internal.server.util.PlayerSnapshotSync;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;

import java.util.*;

public final class MisakaEquipmentRuntime {
    private static final Map<UUID, State> STATES = new HashMap<>();
    private static final PlayerSnapshotSync<MisakaEquipmentStatePacket> SNAPSHOTS =
            new PlayerSnapshotSync<>(MisakaEquipmentRuntime::sameUnlockedState);

    private MisakaEquipmentRuntime() {
    }

    private static boolean blocked(ServerPlayer player) {
        return !player.isAlive() || player.isSpectator() || player.isRemoved()
                || PlayerControlSessionManager.blocksUntrustedWorldAction(player)
                || MentalControlRuntime.isFrozen(player);
    }

    public static void requestTick(ServerPlayer player) {
        var state = STATES.computeIfAbsent(player.getUUID(), ignored -> new State());
        long tick = player.level().getServer().getTickCount();
        if (state.requestedTick == tick) return;
        state.requestedTick = tick;
        state.pending.clear();
        if (blocked(player)) return;
        var access = ServerMisakaComputeAccess.INSTANCE;
        for (var kind : MisakaEquipmentItem.Kind.values()) {
            var stack = MisakaEquipmentSlots.equipped(player, kind);
            if (stack.isEmpty() || !MisakaEquipmentItem.enabled(stack)) continue;
            var item = (MisakaEquipmentItem) stack.getItem();
            if (item.getEnergyStored(stack) < kind.energyPerTick) continue;
            float demand = Math.min(kind.maxMskPerSecond,
                    access.playerBudgetMskPerSecond(player) * access.effectivePercent(player, kind.id) / 100f);
            if (!(demand > 0)) continue;
            state.pending.put(kind, stack);
            access.consumeRate(player, kind.id, demand);
        }
    }

    public static void finalizeTick(ServerPlayer player) {
        var state = STATES.get(player.getUUID());
        if (state == null) return;
        long tick = player.level().getServer().getTickCount();
        if (state.settledTick == tick) return;
        state.settledTick = tick;
        var ability = player.level().getServer().getAcademyCraftServer().getAbilitySystemServer();
        var playerData = ability.findPlayerData(player.getUUID()).orElse(null);
        if (playerData == null) return;
        float ratio = MisakaComputeContribution.cpPerMsk(player.level().getServer());
        var cpBonuses = new HashMap<Identifier, Float>();
        for (var kind : MisakaEquipmentItem.Kind.values()) {
            var stack = state.pending.getOrDefault(kind, ItemStack.EMPTY);
            float rate = ServerMisakaComputeAccess.INSTANCE.grantedThisTick(player, kind.id) * 20;
            if (stack.isEmpty() || !(rate > 0) || blocked(player)
                    || MisakaEquipmentSlots.equipped(player, kind) != stack) rate = 0;
            if (rate > 0) {
                var item = (MisakaEquipmentItem) stack.getItem();
                if (item.extractEnergy(stack, kind.energyPerTick, false) != kind.energyPerTick) rate = 0;
            }
            state.rates.put(kind, rate);
            if (kind == MisakaEquipmentItem.Kind.ELECTRODE) {
                cpBonuses.put(kind.id, EquipmentPerformance.cpCapacity(rate, ratio));
            } else if (kind == MisakaEquipmentItem.Kind.BANDAGE) {
                cpBonuses.put(kind.id, EquipmentPerformance.cpCapacity(rate, ratio * 0.25f));
                double boost = EquipmentPerformance.physicalPoints(rate);
                EquipmentEffects.setPhysicalBoost(player, kind.id, boost, boost);
                var props = playerData.getPropsData();
                player.causeFoodExhaustion(EquipmentPerformance.excessExhaustionPerTick(boost,
                        props.get(AbilityFactor.MUSCLE_STRENGTH), props.get(AbilityFactor.DEXTERITY)));
            }
        }
        EquipmentEffects.setCpCapacities(player, cpBonuses);
        if (state.rates.getOrDefault(MisakaEquipmentItem.Kind.GOGGLES, 0f) <= 0
                || state.target != null && (state.target.level() != player.level()
                || !EquipmentTargeting.canLock(player, state.target, lockRange(state)))) state.target = null;
        if (tick % 5 == 0) sync(player, false);
    }

    private static double lockRange(State state) {
        return EquipmentPerformance.lockRange(state.rates.getOrDefault(MisakaEquipmentItem.Kind.GOGGLES, 0f));
    }

    public static void action(ServerPlayer player, int action, boolean enabled, float yaw, float pitch) {
        if (blocked(player)) return;
        var state = STATES.computeIfAbsent(player.getUUID(), ignored -> new State());
        long tick = player.level().getServer().getTickCount();
        if (action >= 3 && state.lastActionTick == tick) return;
        if (action >= 3) state.lastActionTick = tick;
        if (action >= 0 && action < MisakaEquipmentItem.Kind.values().length) {
            var stack = MisakaEquipmentSlots.equipped(player, MisakaEquipmentItem.Kind.values()[action]);
            if (!stack.isEmpty()) MisakaEquipmentItem.setEnabled(stack, enabled);
        } else if (action == 3) {
            if (!Float.isFinite(yaw) || !Float.isFinite(pitch) || pitch < -90 || pitch > 90) return;
            var range = lockRange(state);
            if (range <= 0) {
                player.sendOverlayMessage(Component.translatable("message.academy.equipment.lock_unpowered"));
                return;
            }
            var look = Vec3.directionFromRotation(pitch, Mth.wrapDegrees(yaw));
            var candidates = EquipmentTargeting.candidates(player, range, look);
            if (candidates.isEmpty()) state.target = null;
            else if (state.target == null) state.target = candidates.getFirst();
            else {
                var cycle = new ArrayList<>(candidates);
                cycle.sort(Comparator.comparingInt(LivingEntity::getId));
                state.target = cycle.get((cycle.indexOf(state.target) + 1) % cycle.size());
            }
            player.sendOverlayMessage(state.target == null
                    ? Component.translatable("message.academy.equipment.lock_no_target")
                    : Component.translatable("message.academy.equipment.lock_target", state.target.getDisplayName()));
        } else if (action == 4) {
            state.target = null;
            player.sendOverlayMessage(Component.translatable("message.academy.equipment.lock_clear"));
        }
        sync(player);
    }

    public static void sync(ServerPlayer player) {
        sync(player, true);
    }

    static boolean sameUnlockedState(MisakaEquipmentStatePacket last, MisakaEquipmentStatePacket next) {
        return last.targetUuid() == null && next.targetUuid() == null
                && last.targetId() == next.targetId() && last.rows().equals(next.rows());
    }

    private static void sync(ServerPlayer player, boolean force) {
        var state = STATES.get(player.getUUID());
        var rows = new ArrayList<MisakaEquipmentStatePacket.Row>();
        for (var kind : MisakaEquipmentItem.Kind.values()) {
            var stack = MisakaEquipmentSlots.equipped(player, kind);
            rows.add(new MisakaEquipmentStatePacket.Row(!stack.isEmpty(), MisakaEquipmentItem.enabled(stack),
                    state == null ? 0 : state.rates.getOrDefault(kind, 0f)));
        }
        var target = state == null ? null : state.target;
        var packet = new MisakaEquipmentStatePacket(rows,
                target == null ? -1 : target.getId(), target == null ? null : target.getUUID());
        SNAPSHOTS.sync(player.getUUID(), player.level().getServer().getTickCount(), packet, force,
                update -> MisakaNetworkServer.send(player, update));
    }

    public static void clear(UUID player) {
        STATES.remove(player);
        SNAPSHOTS.remove(player);
    }

    public static void clearRuntime() {
        STATES.clear();
        SNAPSHOTS.clear();
    }

    private static final class State {
        final Map<MisakaEquipmentItem.Kind, ItemStack> pending = new EnumMap<>(MisakaEquipmentItem.Kind.class);
        final Map<MisakaEquipmentItem.Kind, Float> rates = new EnumMap<>(MisakaEquipmentItem.Kind.class);
        @Nullable LivingEntity target;
        long lastActionTick = Long.MIN_VALUE;
        long requestedTick = Long.MIN_VALUE;
        long settledTick = Long.MIN_VALUE;
    }
}
