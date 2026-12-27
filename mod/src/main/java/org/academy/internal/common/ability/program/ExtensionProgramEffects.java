package org.academy.internal.common.ability.program;

import org.academy.api.common.ability.program.ProgramActionTransaction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.program.ProgramEffect;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.program.PrecisionTarget;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@EventBusSubscriber
public final class ExtensionProgramEffects {
    private static final List<Lease> ACTIVE = new ArrayList<>();

    private ExtensionProgramEffects() {
    }

    static ProgramActionTransaction.Undo track(ServerPlayer player, List<LivingEntity> targets, ProgramEffect effect,
                                                ServerProgramScheduler.@Nullable SessionKey key,
                                                ResourceLocation category, Skill skill, List<PrecisionTarget> bindings) {
        var lease = new Lease(player, targets, effect, player.serverLevel().dimension().location(),
                player.serverLevel().getGameTime() + effect.lifetimeTicks(), key, category, skill, bindings);
        if (effect.lifetimeTicks() > 0) ACTIVE.add(lease);
        return lease::close;
    }

    static void cancel(MinecraftServer server, ServerProgramScheduler.SessionKey key) {
        for (var lease : List.copyOf(ACTIVE)) {
            if (lease.player.serverLevel().getServer() == server && key.equals(lease.key)) lease.close();
        }
    }

    static void cancelOwner(MinecraftServer server, UUID owner) {
        for (var lease : List.copyOf(ACTIVE)) {
            if (lease.player.serverLevel().getServer() == server && lease.player.getUUID().equals(owner)) lease.close();
        }
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        for (var lease : List.copyOf(ACTIVE)) {
            if (lease.player.serverLevel().getServer() != event.getServer()) continue;
            var system = AbilitySystemServer.getSystem(lease.player);
            if (!lease.player.isAlive() || lease.player.hasDisconnected()
                    || !system.getPlayerAbilityCategory(lease.player.getUUID()).getKey().equals(lease.category)
                    || system.getPlayerLevel(lease.player.getUUID()) < 5 || !lease.skill.isEnabled(lease.player)
                    || !lease.player.serverLevel().dimension().location().equals(lease.dimension)
                    || lease.player.serverLevel().getGameTime() >= lease.until
                    || lease.bindings.stream().anyMatch(binding -> !binding.valid())
                    || lease.targets.stream().anyMatch(target -> !target.isAlive() || target.isRemoved()
                    || target.level() != lease.player.serverLevel() && lease.bindings.stream().noneMatch(b -> b.entity() == target))) lease.close();
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        for (var lease : List.copyOf(ACTIVE)) {
            if (lease.player.serverLevel().getServer() == event.getServer()) lease.close();
        }
    }

    private static final class Lease {
        private final ServerPlayer player;
        private final List<LivingEntity> targets;
        private final List<PrecisionTarget> bindings;
        private final ProgramEffect effect;
        private final ResourceLocation category;
        private final Skill skill;
        private final ResourceLocation dimension;
        private final long until;
        private final ServerProgramScheduler.@Nullable SessionKey key;
        private boolean closed;

        private Lease(ServerPlayer player, List<LivingEntity> targets, ProgramEffect effect,
                      ResourceLocation dimension, long until, ServerProgramScheduler.@Nullable SessionKey key,
                      ResourceLocation category, Skill skill, List<PrecisionTarget> bindings) {
            this.bindings = bindings;
            this.player = player;
            this.targets = targets;
            this.effect = effect;
            this.dimension = dimension;
            this.until = until;
            this.key = key;
            this.category = category;
            this.skill = skill;
        }

        private void close() {
            if (closed) return;
            closed = true;
            ACTIVE.remove(this);
            try {
                effect.cleanup().close();
            } catch (Exception exception) {
                AcademyCraft.LOGGER.error("Addon program effect cleanup failed", exception);
            }
        }
    }
}
