package org.academy.internal.server.time;

import com.mojang.serialization.Codec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.academy.AcademyCraft;

public final class TemporalDimensionClock extends SavedData {
    private static final SavedDataType<TemporalDimensionClock> TYPE = new SavedDataType<>(
            AcademyCraft.academy("dimension_clock"),
            () -> new TemporalDimensionClock(-1),
            Codec.LONG.fieldOf("game_time").codec().xmap(TemporalDimensionClock::new, TemporalDimensionClock::time));

    private long time;

    private TemporalDimensionClock(long time) {
        this.time = time;
    }

    public static TemporalDimensionClock load(ServerLevel level, long initialTime) {
        var clock = level.getDataStorage().computeIfAbsent(TYPE);
        if (clock.time < 0) clock.setTime(initialTime);
        return clock;
    }

    public long time() {
        return time;
    }

    public void setTime(long time) {
        this.time = time;
        setDirty();
    }

    public interface DerivedData {
        void academy$attachDimensionClock(TemporalDimensionClock clock);
    }
}
