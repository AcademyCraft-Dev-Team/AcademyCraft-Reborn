package org.academy.internal.client.structure;

import it.unimi.dsi.fastutil.longs.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.academy.api.common.structure.StructurePose;
import org.academy.internal.client.renderer.entity.state.BlockStructureRenderState;
import org.academy.internal.common.world.entity.structure.BlockStructureEntity;
import org.academy.internal.common.world.entity.structure.NativeStructureProjectionEntity;
import org.jspecify.annotations.Nullable;
import java.util.Optional;

@EventBusSubscriber(Dist.CLIENT)
public final class StructureTerrainOcclusion {
    private static final int SAMPLE_RADIUS = 2;
    private static volatile @Nullable Snapshot current;

    private StructureTerrainOcclusion() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void tick(ClientTickEvent.Post ignored) {
        var client = Minecraft.getInstance();
        var level = client.level;
        if (level == null || client.isPaused()) return;
        var cells = new Long2ObjectOpenHashMap<BlockState>();
        if (client.options.ambientOcclusion().get()) {
            for (var entity : level.entitiesForRendering()) {
                if (entity.isRemoved()) continue;
                if (entity instanceof NativeStructureProjectionEntity projection) {
                    var pose = projection.renderPose(1);
                    for (var cell : projection.view().cells()) add(level, cells, pose, cell.position(), cell.state());
                } else if (entity instanceof BlockStructureEntity structure) {
                    var snapshot = structure.snapshot();
                    var pose = StructurePose.fromYawAroundPivot(structure.position(), structure.getYRot(),
                            new Vec3(snapshot.pivotX(), 0, snapshot.pivotZ()));
                    var observer = Optional.ofNullable(client.player).map(player -> player.getUUID());
                    for (var block : snapshot.blocks()) {
                        add(level, cells, pose, block.relativePosition(), BlockStructureRenderState.modelState(block, observer));
                    }
                }
            }
        }
        var previous = current;
        Long2ObjectMap<BlockState> old = previous != null && previous.level == level
                ? previous.cells : Long2ObjectMaps.emptyMap();
        if (cells.equals(old)) return;
        var sections = new LongOpenHashSet();
        var dirty = new LongOpenHashSet();
        for (var entry : cells.long2ObjectEntrySet()) {
            long pos = entry.getLongKey();
            includeNeighbors(sections, pos);
            if (old.get(pos) != entry.getValue()) includeNeighbors(dirty, pos);
        }
        for (var iter = old.keySet().iterator(); iter.hasNext(); ) {
            long pos = iter.nextLong();
            if (!cells.containsKey(pos)) includeNeighbors(dirty, pos);
        }
        current = cells.isEmpty() ? null : new Snapshot(level, cells, sections);
        for (var iter = dirty.iterator(); iter.hasNext(); ) {
            long section = iter.nextLong();
            int x = SectionPos.x(section), y = SectionPos.y(section), z = SectionPos.z(section);
            var chunk = level.getChunkSource().getChunkNow(x, z);
            if (chunk == null || y < level.getMinSection() || y >= level.getMaxSection()) continue;
            if (chunk.getSection(chunk.getSectionIndexFromSectionY(y)).hasOnlyAir()) continue;
            client.levelRenderer.setSectionDirty(x, y, z);
        }
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        var snapshot = current;
        if (snapshot != null && event.getLevel() == snapshot.level) current = null;
    }

    private static void add(ClientLevel level, Long2ObjectMap<BlockState> cells, StructurePose pose, BlockPos local, BlockState state) {
        if (state.getRenderShape() != RenderShape.MODEL) return;
        var pos = BlockPos.containing(pose.localToWorldPoint(Vec3.atCenterOf(local)));
        if (state.isSolidRender(level, pos)) cells.put(pos.asLong(), state);
        else cells.putIfAbsent(pos.asLong(), state);
    }

    private static void includeNeighbors(LongSet sections, long pos) {
        int x = BlockPos.getX(pos), y = BlockPos.getY(pos), z = BlockPos.getZ(pos);
        for (int sx = (x - SAMPLE_RADIUS) >> 4; sx <= (x + SAMPLE_RADIUS) >> 4; sx++)
            for (int sy = (y - SAMPLE_RADIUS) >> 4; sy <= (y + SAMPLE_RADIUS) >> 4; sy++)
                for (int sz = (z - SAMPLE_RADIUS) >> 4; sz <= (z + SAMPLE_RADIUS) >> 4; sz++)
                    sections.add(SectionPos.asLong(sx, sy, sz));
    }

    public static BlockAndTintGetter capture(ClientLevel level, long section, BlockAndTintGetter region) {
        var snapshot = current;
        if (snapshot == null || snapshot.level != level || !snapshot.sections.contains(section)) return region;
        return new LightingView(region, snapshot.cells);
    }

    public interface Region {
        BlockAndTintGetter academy$ambientOcclusionView();
    }

    private record Snapshot(ClientLevel level, Long2ObjectMap<BlockState> cells, LongSet sections) {
    }

    private record LightingView(BlockAndTintGetter region,
                                Long2ObjectMap<BlockState> cells) implements BlockAndTintGetter {
        @Override
        public BlockState getBlockState(BlockPos pos) {
            var terrain = region.getBlockState(pos);
            return terrain.isAir() ? cells.getOrDefault(pos.asLong(), terrain) : terrain;
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return region.getFluidState(pos);
        }

        @Override
        public @Nullable BlockEntity getBlockEntity(BlockPos pos) {
            return region.getBlockEntity(pos);
        }

        @Override
        public int getHeight() {
            return region.getHeight();
        }

        @Override
        public int getMinBuildHeight() {
            return region.getMinBuildHeight();
        }

        @Override
        public float getShade(Direction direction, boolean shade) {
            return region.getShade(direction, shade);
        }

        @Override
        public LevelLightEngine getLightEngine() {
            return region.getLightEngine();
        }

        @Override
        public int getBlockTint(BlockPos pos, ColorResolver color) {
            return region.getBlockTint(pos, color);
        }
    }
}
