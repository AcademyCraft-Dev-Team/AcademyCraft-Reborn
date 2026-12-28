package org.academy.api.server.ability;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.academy.api.common.ability.WingControlIntent;
import org.academy.api.common.ability.WingFlightMotion;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;

import java.util.Objects;

/** Actor-neutral wing propulsion. Player input transport and local prediction belong to the caller. */
public final class WingFlightService {
    private WingFlightService() {}

    public static Session start(AbilityActorContext actor, Identifier source, double movementScale,
                                 float remainingMomentum) {
        if (!actor.level().getServer().isSameThread()) throw new IllegalStateException("Flight requires the server thread");
        if (!Double.isFinite(movementScale) || movementScale <= 0) throw new IllegalArgumentException("movementScale");
        return new Session(actor, Objects.requireNonNull(source), movementScale,
                WingFlightMotion.clampMomentum(remainingMomentum));
    }

    public static final class Session implements AbilityExecutionHandle {
        private final AbilityActorContext actor;
        private final ServerLevel level;
        private final Identifier source;
        private final double scale;
        private final WingControlIntent.Mailbox mailbox = new WingControlIntent.Mailbox();
        private long sequence;
        private long lastTick = Long.MIN_VALUE;
        private int previousButtons;
        private boolean stopped;

        private Session(AbilityActorContext actor, Identifier source, double scale, float momentum) {
            this.actor = actor;
            level = actor.level();
            this.source = source;
            this.scale = scale;
            mailbox.accept(++sequence, new WingControlIntent(0, actor.subject().getYRot(),
                    actor.subject().getXRot(), momentum), System.nanoTime());
            GravityControl.set(actor.subject(), source, true);
        }

        public void accept(WingControlIntent input) {
            if (!stopped) mailbox.accept(++sequence, Objects.requireNonNull(input), System.nanoTime());
        }

        public WingControlIntent input() {
            return mailbox.sample(System.nanoTime(), actor.subject().getYRot(), actor.subject().getXRot());
        }

        @Override public boolean tick() {
            var subject = actor.subject();
            if (stopped || !subject.isAlive() || subject.isRemoved() || subject.level() != level
                    || subject.isSpectator() || subject.isPassenger()
                    || subject instanceof ServerPlayer player && player.hasDisconnected()) {
                stop();
                return false;
            }
            if (lastTick == level.getGameTime()) return true;
            lastTick = level.getGameTime();
            var input = input();
            EntityMotionGuard.runWithMotionSource(subject, () -> subject.setDeltaMovement(WingFlightMotion.step(
                    WingFlightMotion.afterMove(subject.getDeltaMovement(), previousButtons), input,
                    previousButtons, input.remainingMomentum(), scale)));
            previousButtons = input.buttons();
            subject.resetFallDistance();
            return true;
        }

        @Override public void stop() {
            if (stopped) return;
            stopped = true;
            GravityControl.set(actor.subject(), source, false);
        }
    }
}
