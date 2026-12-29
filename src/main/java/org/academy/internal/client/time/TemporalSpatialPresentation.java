package org.academy.internal.client.time;

import net.minecraft.client.multiplayer.ClientLevel;
import org.academy.api.server.time.TemporalScale;
import org.academy.internal.common.network.TemporalVisualFields;
import org.jspecify.annotations.Nullable;

import java.util.UUID;
import java.util.function.Predicate;

public final class TemporalSpatialPresentation {
    private static final double MAX_LOG_SCALE = Math.log(TemporalScale.DEFAULT_MAX_SCALE);
    private static @Nullable ClientLevel level;
    private static TemporalVisualFields.Field[] fields = {};

    private TemporalSpatialPresentation() {}

    static void receive(ClientLevel current, TemporalVisualFields packet) {
        if (!current.dimension().identifier().equals(packet.dimension())) return;
        level = current;
        fields = packet.fields().toArray(TemporalVisualFields.Field[]::new);
    }

    static void unload(ClientLevel unloaded) {
        if (level != unloaded) return;
        level = null;
        fields = new TemporalVisualFields.Field[0];
        TemporalBlockEntityPresentation.reset();
    }

    private static boolean hasNoFields(ClientLevel current) {
        return current != level || fields.length == 0;
    }

    public static boolean hasLocalSpheres(ClientLevel current) {
        if (hasNoFields(current)) return false;
        for (var field : fields) {
            if (field.radius() != 0.0D) return true;
        }
        return false;
    }

    public static double scale(ClientLevel current, int channel, double x, double y, double z) {
        if (hasNoFields(current)) return 1.0D;
        return scale(fields, channel, x, y, z, null);
    }

    public static double particleScale(ClientLevel current, @Nullable UUID emitter, double x, double y, double z) {
        if (hasNoFields(current)) return 1.0D;
        if (emitter != null && TemporalReplayClient.active()) {
            var track = TemporalReplayClient.track(x, y, z);
            if (track != null && track.playing()) {
                var source = current.getEntity(emitter);
                if (source != null && TemporalReplayClient.immune(source)) {
                    return scale(fields, TemporalVisualFields.PARTICLE, x, y, z, track::matches);
                }
            }
        }
        return scale(fields, TemporalVisualFields.PARTICLE, x, y, z, null);
    }

    static double scale(TemporalVisualFields.Field[] fields, int channel, double x, double y, double z,
                        @Nullable Predicate<TemporalVisualFields.Field> exemptPause) {
        double logScale = 0.0D;
        for (var field : fields) {
            if ((field.channels() & channel) == 0) continue;
            double dx = x - field.x();
            double dy = y - field.y();
            double dz = z - field.z();
            double radius = field.radius();
            if (radius != 0.0D && dx * dx + dy * dy + dz * dz > radius * radius) continue;
            if (field.scale() == 0.0D) {
                // Only the timeline's own pause is exempt, even if another field has identical geometry.
                if (exemptPause == null || !exemptPause.test(field)) return 0.0D;
                exemptPause = null;
                continue;
            }
            logScale += Math.log(field.scale());
        }
        return logScale >= MAX_LOG_SCALE ? TemporalScale.DEFAULT_MAX_SCALE : Math.exp(logScale);
    }

    public interface ParticleClock {
        int academy$particleTicks();
        float academy$particlePhase(float partialTick);
    }
}
