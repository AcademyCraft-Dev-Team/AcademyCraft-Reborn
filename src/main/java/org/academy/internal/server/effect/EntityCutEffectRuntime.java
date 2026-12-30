package org.academy.internal.server.effect;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.effect.CutPlane;
import org.academy.api.common.effect.EntityCutEffectRequest;
import org.academy.api.server.effect.EntityCutEffects;
import org.academy.api.server.util.ServerPlayerUtil;
import org.academy.internal.common.network.EntityCutEffectPacket;
import org.academy.mixin.common.LivingEntityDamageInvoker;
import org.misaka.MisakaNetworkServer;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class EntityCutEffectRuntime {
    public static final int PREPARE_LIFETIME_TICKS = 40;
    public static final int EFFECT_LIFETIME_TICKS = 160;
    private static final double OBSERVER_RANGE_SQUARED = 128.0 * 128.0;
    private static final int MAX_PENDING_PER_SERVER = 256;
    private static final Map<UUID, Preparation> PENDING = new HashMap<>();

    private EntityCutEffectRuntime() {
    }

    public static EntityCutEffects.PreparedCut prepare(LivingEntity target, CutPlane plane) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(plane, "plane");
        if (!(target.level() instanceof ServerLevel level)) {
            throw new IllegalArgumentException("Cut effects require a server target");
        }
        requireServerThread(level.getServer());
        if (target.isRemoved() || !target.isAlive() || ((LivingEntityDamageInvoker) target).academy$isDead()) {
            throw new IllegalArgumentException("Cut effects must be prepared before the target dies");
        }
        if (PENDING.values().stream().filter(entry -> entry.level.getServer() == level.getServer()).count()
                >= MAX_PENDING_PER_SERVER) {
            // Cosmetic saturation must not stop the caller's authorized damage operation.
            return new DeclinedPreparation(UUID.randomUUID());
        }
        var preparation = new Preparation(target, level, plane);
        PENDING.put(preparation.sessionId, preparation);
        preparation.send(EntityCutEffectRequest.Phase.PREPARE, preparation.expiresAt);
        return preparation;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void tick(ServerTickEvent.Post event) {
        for (var preparation : List.copyOf(PENDING.values())) {
            if (preparation.level.getServer() != event.getServer()) continue;
            var sameLevel = preparation.target.level() == preparation.level;
            var expired = !sameLevel || preparation.level.getGameTime() >= preparation.expiresAt;
            var state = preparation.confirmation.settle(preparation.acceptedDeath(),
                    preparation.target.getHealth(), expired);
            if (state == CutDeathConfirmation.State.COMMITTED) {
                preparation.finish(EntityCutEffectRequest.Phase.COMMIT,
                        preparation.level.getGameTime() + EFFECT_LIFETIME_TICKS);
            } else if (state == CutDeathConfirmation.State.CANCELLED) {
                preparation.finish(EntityCutEffectRequest.Phase.CANCEL, preparation.expiresAt);
            }
        }
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        PENDING.values().removeIf(preparation -> preparation.level.getServer() == event.getServer());
    }

    private static void requireServerThread(MinecraftServer server) {
        if (!server.isSameThread()) throw new IllegalStateException("Cut effects require the server thread");
    }

    /** ServerPlayer completes death without setting LivingEntity.dead. Called after its accepted death body. */
    public static void playerDeathAccepted(ServerPlayer player) {
        requireServerThread(player.level().getServer());
        for (var preparation : PENDING.values()) {
            if (preparation.target == player) preparation.playerDeathAccepted = true;
        }
    }

    private record DeclinedPreparation(UUID sessionId) implements EntityCutEffects.PreparedCut {
        @Override public boolean complete(boolean damageApplied) { return false; }
        @Override public void cancel() { }
        @Override public void close() { }
    }

    private static final class Preparation implements EntityCutEffects.PreparedCut {
        private final UUID sessionId = UUID.randomUUID();
        private final LivingEntity target;
        private final ServerLevel level;
        private final CutPlane plane;
        private final long expiresAt;
        private final List<UUID> observers;
        private final CutDeathConfirmation confirmation = new CutDeathConfirmation();
        private boolean finished;
        private boolean playerDeathAccepted;

        private Preparation(LivingEntity target, ServerLevel level, CutPlane plane) {
            this.target = target;
            this.level = level;
            this.plane = plane;
            expiresAt = level.getGameTime() + PREPARE_LIFETIME_TICKS;
            observers = level.players().stream()
                    .filter(ServerPlayerUtil::isOnline)
                    .filter(observer -> observer.distanceToSqr(target) <= OBSERVER_RANGE_SQUARED)
                    .map(LivingEntity::getUUID).toList();
        }

        @Override
        public UUID sessionId() {
            return sessionId;
        }

        @Override
        public boolean complete(boolean damageApplied) {
            requireServerThread(level.getServer());
            if (finished || confirmation.state() != CutDeathConfirmation.State.PREPARED) return false;
            var confirmed = confirmation.complete(damageApplied && target.level() == level
                            && level.getGameTime() < expiresAt,
                    acceptedDeath(), target.getHealth());
            if (!confirmed) finish(EntityCutEffectRequest.Phase.CANCEL, expiresAt);
            return confirmed;
        }

        private boolean acceptedDeath() {
            // Unlike health <= 0 or LivingDeathEvent, this flag is set only after death is accepted.
            return playerDeathAccepted || ((LivingEntityDamageInvoker) target).academy$isDead();
        }

        @Override
        public void cancel() {
            requireServerThread(level.getServer());
            if (finished) return;
            confirmation.cancel();
            finish(EntityCutEffectRequest.Phase.CANCEL, expiresAt);
        }

        @Override
        public void close() {
            requireServerThread(level.getServer());
            if (confirmation.state() == CutDeathConfirmation.State.PREPARED) cancel();
        }

        private void finish(EntityCutEffectRequest.Phase phase, long expiry) {
            if (finished) return;
            finished = true;
            PENDING.remove(sessionId, this);
            send(phase, expiry);
        }

        private void send(EntityCutEffectRequest.Phase phase, long expiry) {
            var request = new EntityCutEffectRequest(sessionId, target.getUUID(), level.dimension().identifier(),
                    target.getId(), phase, plane, expiry);
            var packet = new EntityCutEffectPacket(request);
            for (var observerId : observers) {
                var observer = level.getServer().getPlayerList().getPlayer(observerId);
                if (observer != null && observer.level() == level && !observer.hasDisconnected()) {
                    try {
                        MisakaNetworkServer.send(observer, packet);
                    } catch (RuntimeException error) {
                        AcademyCraft.LOGGER.debug("Cannot send entity cut visual to {}", observerId, error);
                    }
                }
            }
        }
    }
}
