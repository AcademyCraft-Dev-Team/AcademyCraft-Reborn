package org.academy.internal.common.world.level.levelgen.structure;

import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import org.academy.api.common.data.TagValues;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.academy.AcademyCraft;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.world.level.block.HibernationPodBlock;
import org.academy.internal.common.world.level.block.MultiBlock;
import org.academy.internal.common.world.level.material.Fluids;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

final class ImaginaryDistrictTemplatePiece extends StructurePiece {
    private static final int APPROACH_LENGTH = 10;
    private static final int APPROACH_RADIUS = 7;
    private final BlockPos origin;
    private final long seed;
    private final ImaginaryDistrictLayout.Plan plan;
    private volatile @Nullable Optional<Map<ChunkPos, Slice>> slices;

    ImaginaryDistrictTemplatePiece(BlockPos origin, long seed, ImaginaryDistrictLayout.Plan plan) {
        super(ImaginaryDistrictStructures.TEMPLATE_PIECE.get(), 0, bounds(plan));
        this.origin = origin;
        this.seed = seed;
        this.plan = plan;
    }

    ImaginaryDistrictTemplatePiece(CompoundTag tag) {
        super(ImaginaryDistrictStructures.TEMPLATE_PIECE.get(), tag);
        origin = NbtUtils.readBlockPos(tag, "origin").orElseThrow();
        seed = TagValues.getLong(tag, "layout_seed").orElse(0L);
        plan = ImaginaryDistrictLayout.complex(origin.offset(8, 0, 8), seed);
    }

    static BoundingBox bounds(ImaginaryDistrictLayout.Plan plan) {
        var entrance = plan.pieces().getFirst();
        var boxes = new ArrayList<BoundingBox>();
        boxes.add(BoundingBox.fromCorners(entrance.at(-APPROACH_RADIUS, -2, -APPROACH_LENGTH),
                entrance.at(APPROACH_RADIUS, 5, -1)));
        for (var piece : plan.pieces()) {
            var module = piece.module();
            var start = piece.placementOrigin();
            var size = new BlockPos(module.width - 1, module.height - 1, module.length - 1);
            boxes.add(BoundingBox.fromCorners(start, start.offset(size.rotate(piece.rotation()))));
        }
        return BoundingBox.encapsulatingBoxes(boxes).orElseThrow();
    }

    @Override
    protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
        tag.put("origin", NbtUtils.writeBlockPos(origin));
        tag.putLong("layout_seed", seed);
    }

    @Override
    public BlockPos getLocatorPosition() {
        return origin.offset(8, 1, 8);
    }

    @Override
    public void postProcess(
            WorldGenLevel level, StructureManager structures, ChunkGenerator generator, RandomSource random,
            BoundingBox chunkBounds, ChunkPos chunkPos, BlockPos reference
    ) {
        if (!level.getLevel().dimension().equals(Level.OVERWORLD)) return;
        var chunk = level.getChunk(chunkPos.x, chunkPos.z);
        if (chunk.getPersistedStatus().isOrAfter(ChunkStatus.FULL)
                || chunk.hasData(AttachmentTypes.IMAGINARY_DISTRICT_FRAGMENT)) return;
        var slice = slices(level).map(all -> all.get(chunkPos)).orElse(null);
        if (slice == null) return;
        for (var pos : slice.excavation) {
            var state = level.getBlockState(pos);
            if (state.hasBlockEntity() || state.is(Blocks.BEDROCK)) return;
        }
        for (var pos : slice.excavation) level.setBlock(pos, CAVE_AIR, Block.UPDATE_CLIENTS);
        for (var room : slice.rooms.entrySet()) {
            var piece = room.getKey();
            var start = piece.placementOrigin();
            var settings = new StructurePlaceSettings().setBoundingBox(chunkBounds).setRotation(piece.rotation())
                    .setKnownShape(true).setIgnoreEntities(true).setLiquidSettings(LiquidSettings.IGNORE_WATERLOGGING);
            room.getValue().placeInWorld(level, start, start, settings, RandomSource.create(start.asLong()), Block.UPDATE_CLIENTS);
        }
        slice.finish.forEach((pos, state) -> level.setBlock(pos, state, Block.UPDATE_CLIENTS));
        placePods(level, slice.pods);

        var phased = new HashSet<BlockPos>();
        for (var pos : slice.excavation) {
            var state = level.getBlockState(pos);
            if (!state.isAir() && !slice.visible.contains(pos)) phased.add(pos);
        }
        for (var pos : slice.pool) level.scheduleTick(pos, level.getFluidState(pos).getType(), 0);
        chunk.setData(AttachmentTypes.IMAGINARY_DISTRICT_TEMPLATE_BLOCKS, Set.copyOf(phased));
        var protectedCells = new HashSet<>(slice.visible);
        protectedCells.addAll(slice.entryClearance);
        chunk.setData(AttachmentTypes.IMAGINARY_DISTRICT_FRAGMENT,
                Optional.of(new ImaginaryDistrictFragmentChunk(origin, Set.copyOf(slice.pool), Set.copyOf(protectedCells))));
    }

    private void placePods(WorldGenLevel level, List<BlockPos> pods) {
        if (pods.isEmpty()) return;
        var block = org.academy.internal.common.world.level.block.Blocks.HIBERNATION_POD.get();
        var state = block.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, plan.podFacing());
        for (var base : pods) {
            var subjects = MultiBlock.getRotatedSubjectBlocks(base, plan.podFacing(), HibernationPodBlock.SUBJECT_BLOCKS);
            if (!level.isEmptyBlock(base) || !subjects.stream().allMatch(level::isEmptyBlock)) continue;
            if (level.setBlock(base, state, Block.UPDATE_CLIENTS)) MultiBlock.setSubBlocks(level, base, state, subjects);
        }
    }

    private Optional<Map<ChunkPos, Slice>> slices(WorldGenLevel level) {
        var result = slices;
        if (result != null) return result;
        synchronized (this) {
            result = slices;
            if (result == null) {
                result = prepare(level);
                slices = result;
                if (result.isEmpty()) AcademyCraft.LOGGER.warn("Unable to load Imaginary District templates at {}", origin);
            }
            return result;
        }
    }

    private Optional<Map<ChunkPos, Slice>> prepare(WorldGenLevel level) {
        var byChunk = new HashMap<ChunkPos, Slice>();
        var manager = level.getLevel().getServer().getStructureManager();
        for (var piece : plan.pieces()) {
            var module = piece.module();
            var template = manager.get(module.id).orElse(null);
            if (template == null || !template.getSize().equals(new BlockPos(module.width, module.height, module.length))) {
                return Optional.empty();
            }
            var columns = new HashMap<BlockPos, VerticalRange>();
            var start = piece.placementOrigin();
            for (var block : template.save(new CompoundTag()).getList("blocks", Tag.TAG_COMPOUND).stream().map(CompoundTag.class::cast).toList()) {
                var local = block.getList("pos", Tag.TAG_INT);
                if (local.size() != 3) continue;
                int x = local.getInt(0);
                int y = local.getInt(1);
                int z = local.getInt(2);
                if (x < 0 || x >= module.width || y < 0 || y >= module.height || z < 0 || z >= module.length) {
                    return Optional.empty();
                }
                var column = start.offset(new BlockPos(x, 0, z).rotate(piece.rotation()));
                columns.computeIfAbsent(column, ignored -> new VerticalRange()).include(y);
            }
            columns.forEach((column, range) -> {
                var slice = sliceAt(byChunk, column);
                slice.rooms.put(piece, template);
                for (int y = range.min; y <= range.max; y++) slice.excavation.add(column.above(y));
            });
        }
        var hall = plan.pieces().get(1);
        ImaginaryDistrictLayout.forEachBranchBlock(hall, 1, (pos, state) -> finish(byChunk, pos, state));
        ImaginaryDistrictLayout.forEachBranchBlock(hall, -1, (pos, state) -> finish(byChunk, pos, state));
        approach(byChunk, plan.pieces().getFirst());
        var core = getLocatorPosition();
        finish(byChunk, core, org.academy.internal.common.world.level.block.Blocks.INERT_AIM_DIFFUSION_FIELD.get()
                .defaultBlockState());
        for (var pod : plan.pods()) sliceAt(byChunk, pod).pods.add(pod);
        return Optional.of(Map.copyOf(byChunk));
    }

    private void approach(Map<ChunkPos, Slice> slices, ImaginaryDistrictLayout.Piece entrance) {
        var random = RandomSource.create(seed);
        int poolSide = random.nextBoolean() ? 1 : -1;
        var quartz = Blocks.QUARTZ_BLOCK.defaultBlockState();
        var liquid = Fluids.IMAG_PHASE.get().defaultFluidState().createLegacyBlock();
        for (int z = -APPROACH_LENGTH; z < 0; z++) {
            int radius = z == -1 ? 3 : Math.min(APPROACH_RADIUS, 2 + Math.min(z + APPROACH_LENGTH, -z) + random.nextInt(2));
            if (z >= -7 && z <= -3) radius = Math.max(radius, 5);
            for (int x = -radius; x <= radius; x++) {
                var pos = entrance.at(x, 0, z);
                var slice = sliceAt(slices, pos);
                int lateral = x * poolSide;
                boolean pool = lateral >= 2 && lateral <= 4 && (z >= -7 && z <= -4 || z == -3 && lateral == 3);
                int depth = pool ? (lateral == 3 && z >= -6 && z <= -5 ? 2 : 1) : 0;
                for (int y = -depth; y <= 5; y++) slice.excavation.add(pos.above(y));
                finish(slices, pos.below(depth), quartz);
                slice.visible.add(pos.below(depth));
                for (int y = 0; y < depth; y++) {
                    var source = pos.below(y);
                    finish(slices, source, liquid);
                    slice.pool.add(source);
                    slice.visible.add(source);
                }
            }
        }
        for (int z = -APPROACH_LENGTH; z <= 0; z++) {
            for (int x = -1; x <= 1; x++) {
                for (int y = 1; y <= 3; y++) {
                    var pos = entrance.at(x, y, z);
                    sliceAt(slices, pos).entryClearance.add(pos);
                }
            }
        }
    }

    private static void finish(Map<ChunkPos, Slice> slices, BlockPos pos, BlockState state) {
        var slice = sliceAt(slices, pos);
        slice.excavation.add(pos);
        slice.finish.put(pos, state);
    }

    private static Slice sliceAt(Map<ChunkPos, Slice> slices, BlockPos pos) {
        return slices.computeIfAbsent(new ChunkPos(pos.getX() >> 4, pos.getZ() >> 4), ignored -> new Slice());
    }

    private static final class Slice {
        private final Map<ImaginaryDistrictLayout.Piece, StructureTemplate> rooms = new LinkedHashMap<>();
        private final Set<BlockPos> excavation = new HashSet<>();
        private final Map<BlockPos, BlockState> finish = new LinkedHashMap<>();
        private final Set<BlockPos> visible = new HashSet<>();
        private final Set<BlockPos> pool = new HashSet<>();
        private final Set<BlockPos> entryClearance = new HashSet<>();
        private final List<BlockPos> pods = new ArrayList<>();
    }

    private static final class VerticalRange {
        private int min = Integer.MAX_VALUE;
        private int max = Integer.MIN_VALUE;

        void include(int y) {
            min = Math.min(min, y);
            max = Math.max(max, y);
        }
    }
}
