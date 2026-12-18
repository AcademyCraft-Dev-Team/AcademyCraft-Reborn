package org.academy.api.server.time;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

public record TemporalField(
        TemporalScope scope,
        Set<TemporalChannel> channels,
        double scale,
        TemporalPauseSource pauseSource
) {
    public TemporalField {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(channels, "channels");
        Objects.requireNonNull(pauseSource, "pauseSource");
        if (channels.isEmpty()) {
            throw new IllegalArgumentException("At least one temporal channel is required.");
        }
        if (!Double.isFinite(scale)
                || scale < 0.0D
                || scale > TemporalScale.DEFAULT_MAX_SCALE) {
            throw new IllegalArgumentException(
                    "Temporal field scale must be finite and between zero and "
                            + TemporalScale.DEFAULT_MAX_SCALE + "."
            );
        }
        channels = Set.copyOf(EnumSet.copyOf(channels));
    }

    public static TemporalField scale(
            TemporalScope scope,
            Set<TemporalChannel> channels,
            double scale
    ) {
        return new TemporalField(
                scope,
                channels,
                scale,
                TemporalPauseSource.ACADEMY_PAUSE
        );
    }

    public static TemporalField pause(
            TemporalScope scope,
            Set<TemporalChannel> channels,
            TemporalPauseSource source
    ) {
        return new TemporalField(scope, channels, 0.0D, source);
    }

    public static TemporalField worldScale(TemporalScope scope, double scale) {
        return scale(scope, TemporalChannel.worldSimulation(), scale);
    }

    public static TemporalField worldPause(
            TemporalScope scope,
            TemporalPauseSource source
    ) {
        return pause(scope, TemporalChannel.worldSimulation(), source);
    }
}
