package org.academy.internal.server.time;

import org.academy.api.server.time.TemporalTimeline;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class TemporalHistory<T> {
    private final List<@Nullable T> frames;
    private long first;
    private long last;
    private long target;
    private double time;
    private double speed;

    TemporalHistory(int ticks, T initial) {
        if (ticks < 1 || ticks > TemporalTimeline.MAX_TICKS) {
            throw new IllegalArgumentException("History must be 1.." + TemporalTimeline.MAX_TICKS + " ticks");
        }
        frames = new ArrayList<>(Collections.nCopies(ticks + 1, null));
        frames.set(0, initial);
    }

    void append(T frame) {
        if (time != last) throw new IllegalStateException("Branch before recording again");
        time = ++last;
        first = Math.max(first, last - frames.size() + 1);
        frames.set(slot(last), frame);
    }

    int rewind(int ticks, double rate) {
        if (ticks <= 0 || !Double.isFinite(rate) || rate < TemporalTimeline.MIN_SPEED || rate > TemporalTimeline.MAX_SPEED) {
            throw new IllegalArgumentException("Rewind requires positive ticks and a speed of 0.25..4");
        }
        int count = Math.min(ticks, available());
        target = upperTick() - count;
        speed = rate;
        return count;
    }

    boolean advance() {
        time -= speed;
        if (time <= target + 1.0e-9) time = target;
        return time == target;
    }

    void clear() {
        frames.clear();
    }

    void branch(T current) {
        long endpoint = (long) time;
        while (last > endpoint) frames.set(slot(last--), null);
        time = last;
        frames.set(slot(last), current);
    }

    long firstTick() {
        return first;
    }

    double time() {
        return time;
    }

    long upperTick() {
        return (long) Math.ceil(time);
    }

    int available() {
        return (int) (upperTick() - first);
    }

    T current() {
        return frame(upperTick());
    }

    T frame(long tick) {
        if (tick < first || tick > last) throw new IllegalArgumentException("Sample outside retained history");
        return frames.get(slot(tick));
    }

    private int slot(long tick) {
        return (int) (tick % frames.size());
    }
}
