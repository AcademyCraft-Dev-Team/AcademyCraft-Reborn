package org.academy.internal.server.time;

import org.jspecify.annotations.Nullable;

record TemporalActorFrame(TemporalMotion motion, @Nullable TemporalLivingFrame living,
                          TemporalReplayAdapters.@Nullable Frame custom) {
}
