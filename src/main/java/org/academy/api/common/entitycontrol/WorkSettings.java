package org.academy.api.common.entitycontrol;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.ArrayList;
import net.minecraft.world.item.Item;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;
import org.academy.api.common.ability.program.ProgramFactor;

/** Immutable, validated settings shared by RTS orders, adapters and precision programs. */
public record WorkSettings(Mode mode, boolean repeat, boolean harvest, boolean replant,
                           boolean denyList, List<String> filters,
                           Optional<BlockPos> input, Optional<BlockPos> output, MiningReach miningReach,
                           List<BlockPos> positions) {
    public static final int MAX_POSITIONS = ProgramFactor.Collection.MAX_MEMBERS;
    private static final Map<WorkSettings, CompiledFilters> COMPILED = new WeakHashMap<>();
    private static final class CompiledFilters {
        final List<Identifier> ids = new ArrayList<>();
        final List<TagKey<Block>> blocks = new ArrayList<>();
        final List<TagKey<Item>> items = new ArrayList<>();
        final List<TagKey<EntityType<?>>> entities = new ArrayList<>();
        CompiledFilters(List<String> filters) {
            for (var filter : filters) {
                if (filter.startsWith("#")) {
                    var id = Identifier.parse(filter.substring(1));
                    blocks.add(TagKey.create(Registries.BLOCK, id));
                    items.add(TagKey.create(Registries.ITEM, id));
                    entities.add(TagKey.create(Registries.ENTITY_TYPE, id));
                } else ids.add(Identifier.parse(filter));
            }
        }
    }
    private CompiledFilters compiled() {
        // Cache only identifiers and tag keys. Holder membership stays live across data reloads.
        synchronized (COMPILED) { return COMPILED.computeIfAbsent(this, settings -> new CompiledFilters(settings.filters)); }
    }
    public enum Mode {
        MINING, FARMING, LOGGING, SUGAR_CANE, CLEARING, SHEARING, MILKING, FEEDING, COLLECT, EQUIPPING, BUILDING;
        public boolean animals() { return this == SHEARING || this == MILKING || this == FEEDING; }
        public boolean supplyOrder() { return this == EQUIPPING || this == BUILDING; }
    }

    public enum MiningReach { ADAPTIVE, AREA, NEARBY }

    public WorkSettings(Mode mode, boolean repeat, boolean harvest, boolean replant,
                        boolean denyList, List<String> filters, Optional<BlockPos> input, Optional<BlockPos> output) {
        this(mode, repeat, harvest, replant, denyList, filters, input, output, MiningReach.ADAPTIVE);
    }

    public WorkSettings(Mode mode, boolean repeat, boolean harvest, boolean replant,
                        boolean denyList, List<String> filters, Optional<BlockPos> input, Optional<BlockPos> output,
                        MiningReach miningReach) {
        this(mode, repeat, harvest, replant, denyList, filters, input, output, miningReach, List.of());
    }

    public boolean minesBlocks() {
        return mode == Mode.MINING || mode == Mode.LOGGING || mode == Mode.SUGAR_CANE || mode == Mode.CLEARING;
    }

    public static final Codec<WorkSettings> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.xmap(Mode::valueOf, Mode::name).fieldOf("mode").forGetter(WorkSettings::mode),
            Codec.BOOL.fieldOf("repeat").forGetter(WorkSettings::repeat),
            Codec.BOOL.fieldOf("harvest").forGetter(WorkSettings::harvest),
            Codec.BOOL.fieldOf("replant").forGetter(WorkSettings::replant),
            Codec.BOOL.fieldOf("deny_list").forGetter(WorkSettings::denyList),
            Codec.STRING.listOf().fieldOf("filters").forGetter(WorkSettings::filters),
            BlockPos.CODEC.optionalFieldOf("input").forGetter(WorkSettings::input),
            BlockPos.CODEC.optionalFieldOf("output").forGetter(WorkSettings::output),
            Codec.STRING.xmap(MiningReach::valueOf, MiningReach::name)
                    .optionalFieldOf("mining_reach", MiningReach.ADAPTIVE).forGetter(WorkSettings::miningReach),
            BlockPos.CODEC.listOf(0, MAX_POSITIONS).optionalFieldOf("positions", List.of()).forGetter(WorkSettings::positions)
    ).apply(instance, WorkSettings::new));

    public WorkSettings {
        Objects.requireNonNull(mode);
        Objects.requireNonNull(miningReach);
        filters = List.copyOf(filters);
        if (filters.size() > 32) throw new IllegalArgumentException("Too many filters");
        for (var filter : filters) {
            var id = filter.startsWith("#") ? filter.substring(1) : filter;
            if (filter.length() > 128 || Identifier.tryParse(id) == null) {
                throw new IllegalArgumentException("Invalid block filter: " + filter);
            }
        }
        input = input.map(BlockPos::immutable);
        output = output.map(BlockPos::immutable);
        if (mode.supplyOrder() && input.isEmpty()) throw new IllegalArgumentException("Missing work supply position");
        if (positions.size() > MAX_POSITIONS) throw new IllegalArgumentException("Too many work positions");
        positions = positions.stream().map(BlockPos::immutable).distinct().toList();
    }

    public static WorkSettings defaults() {
        return new WorkSettings(Mode.FARMING, true, true, true, false, List.of(),
                Optional.empty(), Optional.empty());
    }

    public boolean matches(ItemStack stack) {
        if (filters.isEmpty()) return true;
        var compiled = compiled();
        var matched = compiled.ids.contains(BuiltInRegistries.ITEM.getKey(stack.getItem()))
                || compiled.items.stream().anyMatch(stack::is);
        return denyList != matched;
    }

    public boolean matches(LivingEntity entity) {
        if (filters.isEmpty()) return true;
        var compiled = compiled();
        var matched = compiled.ids.contains(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()))
                || compiled.entities.stream().anyMatch(tag -> entity.getType().builtInRegistryHolder().is(tag));
        return denyList != matched;
    }

    public boolean matches(BlockState state) {
        if (filters.isEmpty()) return true;
        var compiled = compiled();
        var matched = compiled.ids.contains(BuiltInRegistries.BLOCK.getKey(state.getBlock()))
                || compiled.blocks.stream().anyMatch(state::is);
        return denyList != matched;
    }
}
