package org.academy.internal.server.world.imaginarydistrict;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.academy.AcademyCraft.academy;

final class ImaginaryDistrictData extends SavedData {
    private static final int CELL_SIZE = 256;
    private static final int COLUMNS = 16384;
    private static final int LAYOUT_VERSION = 1;

    private static final SavedDataType<ImaginaryDistrictData> TYPE = new SavedDataType<>(
            academy("imaginary_district"), ImaginaryDistrictData::new,
            Entry.CODEC.listOf().xmap(ImaginaryDistrictData::new, data -> List.copyOf(data.entries))
    );

    private final List<Entry> entries;
    private final Map<BlockPos, Integer> byAnchor = new HashMap<>();

    private ImaginaryDistrictData() {
        this(List.of());
    }

    private ImaginaryDistrictData(List<Entry> entries) {
        this.entries = new ArrayList<>(entries);
        for (int i = 0; i < entries.size(); i++) byAnchor.put(entries.get(i).anchor.wall(), i);
    }

    static ImaginaryDistrictData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    int index(ImaginaryDistrictAnchor anchor) {
        Integer existing = byAnchor.get(anchor.wall());
        if (existing != null) return existing;

        int index = entries.size();
        entries.add(new Entry(anchor, LAYOUT_VERSION, false));
        byAnchor.put(anchor.wall(), index);
        setDirty();
        return index;
    }

    Entry get(int index) {
        return entries.get(index);
    }

    Stream<BlockPos> knownWalls() {
        return byAnchor.keySet().stream();
    }

    void markReady(int index) {
        var previous = entries.get(index);
        entries.set(index, new Entry(previous.anchor, previous.layoutVersion, true));
        setDirty();
    }

    int indexAt(BlockPos pos) {
        int column = Math.floorDiv(pos.getX(), CELL_SIZE);
        int row = Math.floorDiv(pos.getZ(), CELL_SIZE);
        long index = (long) row * COLUMNS + column;
        return column >= 0 && column < COLUMNS && index >= 0 && index < entries.size() ? (int) index : -1;
    }

    static BlockPos base(int index) {
        return new BlockPos(index % COLUMNS * CELL_SIZE + CELL_SIZE / 2, 64,
                index / COLUMNS * CELL_SIZE + CELL_SIZE / 2);
    }

    record Entry(ImaginaryDistrictAnchor anchor, int layoutVersion, boolean ready) {
        private static final Codec<Entry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ImaginaryDistrictAnchor.CODEC.fieldOf("anchor").forGetter(Entry::anchor),
                Codec.INT.fieldOf("layout_version").forGetter(Entry::layoutVersion),
                Codec.BOOL.fieldOf("ready").forGetter(Entry::ready)
        ).apply(instance, Entry::new));

        ImaginaryDistrictLayout.@Nullable Plan plan(int index) {
            return layoutVersion == LAYOUT_VERSION ? ImaginaryDistrictLayout.plan(base(index), anchor.seed()) : null;
        }
    }
}
