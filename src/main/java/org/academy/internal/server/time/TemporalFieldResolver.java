package org.academy.internal.server.time;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.time.TemporalChannel;
import org.academy.api.server.time.TemporalField;
import org.academy.api.server.time.TemporalPauseSource;
import org.academy.api.server.time.TemporalScale;
import org.academy.api.server.time.TemporalScope;

import java.util.UUID;
import java.util.function.Predicate;

/** Pure field-composition rule shared by runtime dispatchers. */
final class TemporalFieldResolver {
    private TemporalFieldResolver() {
    }

    static double resolve(
            Iterable<TemporalField> fields,
            ResourceKey<Level> dimension,
            Vec3 position,
            TemporalChannel channel,
            Predicate<TemporalPauseSource> pauseImmunity
    ) {
        return resolve(fields, dimension, position, null, channel, pauseImmunity, ignored -> false);
    }

    static double resolve(
            Iterable<TemporalField> fields,
            ResourceKey<Level> dimension,
            Vec3 position,
            UUID entityId,
            TemporalChannel channel,
            Predicate<TemporalPauseSource> pauseImmunity
    ) {
        return resolve(
                fields,
                dimension,
                position,
                entityId,
                channel,
                pauseImmunity,
                ignored -> false
        );
    }

    static double resolve(
            Iterable<TemporalField> fields,
            ResourceKey<Level> dimension,
            Vec3 position,
            UUID entityId,
            TemporalChannel channel,
            Predicate<TemporalPauseSource> pauseImmunity,
            Predicate<TemporalPauseSource> rateImmunity
    ) {
        if (channel == null) {
            throw new IllegalArgumentException("Temporal channel cannot be null.");
        }
        double logarithmicScale = 0.0D;
        for (var field : fields) {
            if (!field.channels().contains(channel)
                    || !field.scope().contains(dimension, position, entityId)) {
                continue;
            }
            if (rateImmunity.test(field.pauseSource())
                    || field.scale() == 0.0D && pauseImmunity.test(field.pauseSource())) {
                continue;
            }
            if (field.scale() == 0.0D) return 0.0D;
            logarithmicScale += Math.log(field.scale());
        }
        return finish(logarithmicScale);
    }

    /** Resolves only save-scoped contributions for a server-global clock. */
    static double resolveSave(
            Iterable<TemporalField> fields,
            TemporalChannel channel
    ) {
        if (channel == null) {
            throw new IllegalArgumentException("Temporal channel cannot be null.");
        }
        double logarithmicScale = 0.0D;
        for (var field : fields) {
            if (field.scope() instanceof TemporalScope.Save
                    && field.channels().contains(channel)) {
                if (field.scale() == 0.0D) return 0.0D;
                logarithmicScale += Math.log(field.scale());
            }
        }
        return finish(logarithmicScale);
    }

    private static double finish(double logarithmicScale) {
        if (logarithmicScale >= Math.log(TemporalScale.DEFAULT_MAX_SCALE)) return TemporalScale.DEFAULT_MAX_SCALE;
        return Math.exp(logarithmicScale);
    }
}
