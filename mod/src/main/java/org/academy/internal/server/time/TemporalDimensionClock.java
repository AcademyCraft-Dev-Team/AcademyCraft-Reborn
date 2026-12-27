package org.academy.internal.server.time;

import com.mojang.serialization.Codec;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import org.academy.AcademyCraft;
import org.academy.api.common.data.SavedDataType;

public final class TemporalDimensionClock extends SavedData {
    private static final SavedDataType<TemporalDimensionClock> TYPE = new SavedDataType<>(
            AcademyCraft.academy("dimension_clock"),
            () -> new TemporalDimensionClock(-1),
            Codec.LONG.fieldOf("game_time").codec().xmap(TemporalDimensionClock::new, TemporalDimensionClock::time));

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        return TYPE.save(this, tag, registries);
    }

    private long time;

    private TemporalDimensionClock(long time) {
        this.time = time;
    }

    public static TemporalDimensionClock load(ServerLevel level, long initialTime) {
        var clock = TYPE.get(level.getDataStorage());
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

    public interface Border {
        void academy$enableLogicalClock();
        long academy$borderTime();
    }

    public interface DerivedData {
        void academy$attachDimensionClock(TemporalDimensionClock clock);
    }
}
