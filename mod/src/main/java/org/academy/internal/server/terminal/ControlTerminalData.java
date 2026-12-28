package org.academy.internal.server.terminal;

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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

final class ControlTerminalData extends SavedData {
    private static final int MAX_FACTIONS = 32;
    private static final Codec<ControlTerminalData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.unboundedMap(ResourceLocation.CODEC, Codec.intRange(0, ControlTerminal.MAX_RATE))
                    .optionalFieldOf("rates", Map.of()).forGetter(data -> data.rates),
            Codec.string(1, 32).listOf().optionalFieldOf("factions", List.of())
                    .forGetter(ControlTerminalData::factions),
            Codec.unboundedMap(UUIDUtil.STRING_CODEC, Codec.string(1, 32))
                    .optionalFieldOf("members", Map.of()).forGetter(data -> data.members)
    ).apply(instance, ControlTerminalData::new));
    private static final SavedDataType<ControlTerminalData> TYPE = new SavedDataType<>(
            AcademyCraft.academy("control_terminal"), () -> new ControlTerminalData(Map.of(), List.of(), Map.of()), CODEC);

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        return TYPE.save(this, tag, registries);
    }

    private final Map<ResourceLocation, Integer> rates;
    private final TreeSet<String> factions;
    private final Map<UUID, String> members;

    private ControlTerminalData(Map<ResourceLocation, Integer> rates, List<String> factions, Map<UUID, String> members) {
        this.rates = new HashMap<>(rates);
        this.factions = new TreeSet<>(factions);
        this.members = new HashMap<>(members);
    }

    static ControlTerminalData get(MinecraftServer server) {
        return TYPE.get(server.overworld().getDataStorage());
    }

    Map<ResourceLocation, Integer> rates() {
        return Map.copyOf(rates);
    }

    int rate(ResourceLocation dimension) {
        return rates.getOrDefault(dimension, ControlTerminal.NORMAL_RATE);
    }

    void setRate(ResourceLocation dimension, int rate) {
        if (rate == ControlTerminal.NORMAL_RATE) rates.remove(dimension);
        else rates.put(dimension, rate);
        setDirty();
    }

    List<String> factions() {
        return List.copyOf(factions);
    }

    boolean addFaction(String name) {
        if (factions.size() >= MAX_FACTIONS || name.isBlank() || !factions.add(name)) return false;
        setDirty();
        return true;
    }

    boolean deleteFaction(String name) {
        if (!factions.remove(name)) return false;
        members.values().removeIf(name::equals);
        setDirty();
        return true;
    }

    boolean hasFaction(String name) {
        return factions.contains(name);
    }

    String faction(UUID entity) {
        return members.getOrDefault(entity, "");
    }

    void assign(UUID entity, String faction) {
        if (faction.isEmpty()) members.remove(entity);
        else members.put(entity, faction);
        setDirty();
    }
}
