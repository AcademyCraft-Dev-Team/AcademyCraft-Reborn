package org.academy.internal.client.time;

import net.minecraft.client.multiplayer.ClientLevel;
import org.academy.api.server.time.TemporalScale;
import org.academy.internal.common.network.TemporalVisualFields;
import org.jspecify.annotations.Nullable;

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

    public static boolean hasLocalSpheres(ClientLevel current) {
        if (current != level || fields.length == 0) return false;
        for (var field : fields) {
            if (field.radius() != 0.0D) return true;
        }
        return false;
    }

    public static double scale(ClientLevel current, int channel, double x, double y, double z) {
        if (current != level || fields.length == 0) return 1.0D;
        double logScale = 0.0D;
        for (var field : fields) {
            if ((field.channels() & channel) == 0) continue;
            double dx = x - field.x();
            double dy = y - field.y();
            double dz = z - field.z();
            double radius = field.radius();
            if (radius != 0.0D && dx * dx + dy * dy + dz * dz > radius * radius) continue;
            if (field.scale() == 0.0D) return 0.0D;
            logScale += Math.log(field.scale());
        }
        return logScale >= MAX_LOG_SCALE ? TemporalScale.DEFAULT_MAX_SCALE : Math.exp(logScale);
    }

    public interface ParticleClock {
        int academy$particleTicks();
        float academy$particlePhase(float partialTick);
    }
}
