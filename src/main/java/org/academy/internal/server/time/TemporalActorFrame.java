package org.academy.internal.server.time;

import org.jspecify.annotations.Nullable;

/** A logical actor keeps its recorded id only across a resurrection performed by this session. */
record TemporalActorFrame(TemporalMotion motion, @Nullable TemporalLivingFrame living,
                          TemporalReplayAdapters.@Nullable Frame custom) {}
