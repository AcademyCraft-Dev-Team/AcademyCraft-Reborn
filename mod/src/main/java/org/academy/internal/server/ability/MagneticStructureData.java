package org.academy.internal.server.ability;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.HolderLookup;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import org.academy.api.common.data.SavedDataType;
import org.academy.AcademyCraft;
import org.academy.api.common.structure.StructureRef;
import org.academy.internal.common.structure.upgrade.lifecycle.StructureProvenanceLedger;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class MagneticStructureData extends SavedData {
    private static final Codec<StructureRef> REFERENCE = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.CODEC.fieldOf("id").forGetter(StructureRef::id),
            ResourceLocation.CODEC.fieldOf("dimension").forGetter(StructureRef::dimension),
            ResourceLocation.CODEC.fieldOf("backend").forGetter(StructureRef::backend),
            Codec.LONG.fieldOf("generation").forGetter(StructureRef::generation)
    ).apply(instance, StructureRef::new));
    private static final SavedDataType<MagneticStructureData> TYPE = new SavedDataType<>(
            AcademyCraft.academy("magnetic_structures"), () -> new MagneticStructureData(List.of()),
            REFERENCE.listOf().xmap(MagneticStructureData::new, data -> List.copyOf(data.magnetized)));

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        return TYPE.save(this, tag, registries);
    }

    private final Set<StructureRef> magnetized;

    private MagneticStructureData(List<StructureRef> magnetized) {
        this.magnetized = new HashSet<>();
        magnetized.stream().map(StructureProvenanceLedger::stable).forEach(this.magnetized::add);
    }

    public static MagneticStructureData get(MinecraftServer server) {
        return TYPE.get(server.overworld().getDataStorage());
    }

    public boolean contains(StructureRef reference) {
        return magnetized.contains(StructureProvenanceLedger.stable(reference));
    }

    public void mark(StructureRef reference) {
        if (magnetized.add(StructureProvenanceLedger.stable(reference))) setDirty();
    }

    public void remove(StructureRef reference) {
        if (magnetized.remove(StructureProvenanceLedger.stable(reference))) setDirty();
    }
}
