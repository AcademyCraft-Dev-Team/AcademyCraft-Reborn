package org.academy.api.server.ability;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.network.MentaloutVisualPacket;
import org.academy.internal.common.network.MentaloutVisualPacket.Kind;
import org.academy.internal.server.ability.AbilityVisualBroadcast;
import org.jspecify.annotations.Nullable;

/** One-shot presentation for settled Mentalout actions. Call on the logical server thread. */
public final class MentaloutVisualEffects {
    private MentaloutVisualEffects() {
    }

    public static void remotePulse(LivingEntity actor) {
        var position = actor.position().add(0, actor.getBbHeight() * 0.7, 0)
                .add(actor.getLookAngle().scale(actor.getBbWidth() * 0.5 + 0.25));
        emit(actor, null, Kind.REMOTE_PULSE, position, 9);
    }

    public static void commandPing(LivingEntity actor, Vec3 targetPos) {
        emit(actor, null, Kind.COMMAND_PING, targetPos, 20);
    }

    public static void painBlock(LivingEntity actor) {
        if (actor.level() instanceof ServerLevel level
                && AbilitySoundFeedback.tryAcquire(level, actor, "academy:pain_block_visual", 8)) {
            emit(actor, actor, Kind.PAIN_BLOCK, actor.getBoundingBox().getCenter(), 12);
        }
    }

    /** A defense strip carries both entity IDs and a longer shatter duration. */
    public static void mindDestruction(LivingEntity actor, LivingEntity target, boolean stripBurst) {
        emit(actor, target, stripBurst ? Kind.STAR_SHATTER : Kind.MIND_DESTRUCTION,
                target.getBoundingBox().getCenter(), stripBurst ? 24 : 10);
    }

    public static void starShatter(LivingEntity target) {
        emit(target, target, Kind.STAR_SHATTER, target.getBoundingBox().getCenter(), 12);
    }

    private static void emit(LivingEntity actor, @Nullable LivingEntity target,
                             Kind kind, Vec3 position, int durationTicks) {
        if (!(actor.level() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || target != null && target.level() != level) return;
        AbilityVisualBroadcast.send(level, position, new MentaloutVisualPacket(level.dimension().identifier(),
                kind, actor.getId(), target == null ? -1 : target.getId(), position, true, durationTicks));
    }
}
