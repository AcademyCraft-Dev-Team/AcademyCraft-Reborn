package org.academy.internal.common.world.level.block.entity;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.PistonEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockProfile;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.world.item.DarkmatterBlockItem;
import org.academy.internal.common.world.item.Items;
import org.jspecify.annotations.Nullable;

import java.util.*;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class RealShapingOrigins {
    public record Origin(UUID instance, UUID owner, DarkmatterBlockProfile profile, Identifier block,
                         List<Long> parts, boolean refunded) {
        public static final Codec<Origin> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.CODEC.fieldOf("instance").forGetter(Origin::instance),
                UUIDUtil.CODEC.fieldOf("owner").forGetter(Origin::owner),
                DarkmatterBlockProfile.CODEC.fieldOf("profile").forGetter(Origin::profile),
                Identifier.CODEC.fieldOf("block").forGetter(Origin::block),
                Codec.LONG.listOf().optionalFieldOf("parts", List.of()).forGetter(Origin::parts),
                Codec.BOOL.optionalFieldOf("refunded", false).forGetter(Origin::refunded)
        ).apply(i, Origin::new));

        boolean matches(BlockState state) {
            return block.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
        }
    }
    public static final Codec<Map<Long, Origin>> CODEC = Codec.unboundedMap(Codec.STRING.xmap(Long::parseLong, Object::toString), Origin.CODEC);
    private static final Map<ServerLevel, Removals> RECENT = new WeakHashMap<>();
    private static final Map<ServerLevel, Map<BlockPos, Map<BlockPos, Origin>>> PISTONS = new WeakHashMap<>();
    private record Removals(Map<Long, Origin> removed, Set<UUID> refunded) {
        Removals() { this(new HashMap<>(), new HashSet<>()); }
    }

    public static @Nullable Origin get(Level level, BlockPos pos) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null || !chunk.hasData(AttachmentTypes.REAL_SHAPES) ? null
                : chunk.getData(AttachmentTypes.REAL_SHAPES).get(pos.asLong());
    }

    public static void record(ServerLevel level, Collection<BlockPos> parts, DarkmatterBlockProfile profile, UUID owner) {
        var instance = UUID.randomUUID();
        var positions = parts.size() == 1 ? List.<Long>of() : parts.stream().map(BlockPos::asLong).toList();
        for (var pos : parts) {
            var block = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());
            put(level.getChunkAt(pos), pos, new Origin(instance, owner, profile, block, positions, false));
        }
    }

    public static void landed(ServerLevel level, BlockPos pos, Origin origin) {
        put(level.getChunkAt(pos), pos, new Origin(origin.instance(), origin.owner(), origin.profile(),
                BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()), origin.parts(), origin.refunded()));
    }

    public static ItemStack body(Origin origin) {
        var body = new ItemStack(Items.DARKMATTER_BLOCK.get());
        DarkmatterBlockItem.setProfile(body, origin.profile());
        return body;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void beforePiston(PistonEvent.Pre event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var resolver = event.getStructureHelper();
        if (resolver == null || !resolver.resolve()) return;
        var moves = new HashMap<BlockPos, Origin>();
        for (var pos : resolver.getToPush()) {
            var origin = get(level, pos);
            if (origin != null) moves.put(pos.relative(resolver.getPushDirection()), origin);
        }
        if (!moves.isEmpty()) PISTONS.computeIfAbsent(level, unused -> new HashMap<>()).put(event.getPos(), moves);
    }

    @SubscribeEvent
    public static void afterPiston(PistonEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var pending = PISTONS.get(level);
        var moves = pending == null ? null : pending.remove(event.getPos());
        if (moves != null) moves.forEach((pos, origin) -> {
            if (level.getBlockEntity(pos) instanceof PistonMovingBlockEntity moving
                    && origin.matches(moving.getMovedState())) put(level.getChunkAt(pos), pos, origin);
        });
    }

    private static void put(LevelChunk chunk, BlockPos pos, @Nullable Origin origin) {
        var map = new HashMap<>(chunk.getData(AttachmentTypes.REAL_SHAPES));
        if (origin == null) map.remove(pos.asLong()); else map.put(pos.asLong(), origin);
        chunk.setData(AttachmentTypes.REAL_SHAPES, Map.copyOf(map));
        chunk.markUnsaved();
    }

    public static void changed(LevelChunk chunk, BlockPos pos, BlockState before, BlockState after) {
        if (!(chunk.getLevel() instanceof ServerLevel level) || before.getBlock() == after.getBlock()
                || !chunk.hasData(AttachmentTypes.REAL_SHAPES)) return;
        var recent = RECENT.get(level);
        if (recent != null && !after.isAir()) recent.removed.remove(pos.asLong());
        var entry = chunk.getData(AttachmentTypes.REAL_SHAPES).get(pos.asLong());
        if (entry == null || entry.matches(after)) return;
        put(chunk, pos, null);
        if (!level.restoringBlockSnapshots && entry.matches(before))
            RECENT.computeIfAbsent(level, ignored -> new Removals()).removed.put(pos.asLong(), entry);
    }

    @SubscribeEvent
    public static void endTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level) {
            RECENT.remove(level);
            PISTONS.remove(level);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void drops(BlockDropsEvent event) {
        var level = event.getLevel();
        var pos = event.getPos();
        var origin = get(level, pos);
        var recent = RECENT.get(level);
        if (origin == null && recent != null) origin = recent.removed.remove(pos.asLong());
        if (origin == null || !origin.matches(event.getState())) return;
        var drops = event.getDrops();
        var contents = new ArrayList<ItemStack>();
        var bodyItem = event.getState().getBlock().asItem();
        for (var drop : drops) {
            var stack = drop.getItem();
            if (!stack.is(bodyItem)) continue;
            var container = stack.get(DataComponents.CONTAINER);
            if (container != null) container.nonEmptyItemCopyStream().forEach(contents::add);
        }
        // The native container removal already released its inventory. Only block loot is replaced here.
        drops.clear();
        recent = RECENT.computeIfAbsent(level, ignored -> new Removals());
        if (!origin.refunded() && recent.refunded.add(origin.instance())) {
            for (long packed : origin.parts()) {
                var sibling = BlockPos.of(packed);
                var chunk = level.getChunkAt(sibling);
                var marked = get(level, sibling);
                if (marked != null && marked.instance().equals(origin.instance()) && !marked.refunded())
                    put(chunk, sibling, new Origin(marked.instance(), marked.owner(), marked.profile(), marked.block(), marked.parts(), true));
            }
            contents.add(body(origin));
        }
        for (var stack : contents) drops.add(new ItemEntity(level, pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5, stack));
    }
}
