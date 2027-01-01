package org.academy.internal.client.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.academy.AcademyCraft;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.api.common.geometry.MaterialHeat;
import org.academy.internal.client.render.entitycut.VanillaEntitySnapshot;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.erosion.ErodedBlocks;
import org.academy.internal.common.erosion.ErosionFragment;
import org.academy.internal.common.erosion.ZombieErosion;
import org.joml.Quaternionf;

import java.util.*;

final class ErosionLightingChecks {
    private ErosionLightingChecks() {
    }

    static void verify(ClientLevel level, BlockPos pos) {
        var chunk = level.getChunkAt(pos);
        var type = AttachmentTypes.ERODED_CELLS.get();
        var saved = chunk.getExistingDataOrNull(type);
        var floor = pos.west().below();
        var lamp = pos.above();
        var oldFloor = level.getBlockState(floor);
        var oldBlock = level.getBlockState(pos);
        var oldLamp = level.getBlockState(lamp);
        var stone = Blocks.STONE.defaultBlockState();
        var step = MaterialGrid.FULL.subtract(MaterialGrid.box(0, 8, 0, 8, 16, 16));
        try {
            level.setBlock(pos, stone, Block.UPDATE_CLIENTS);
            level.setBlock(floor, stone, Block.UPDATE_CLIENTS);
            level.setBlock(lamp, Blocks.LIGHT.defaultBlockState(), Block.UPDATE_CLIENTS);
            var cell = new ErodedBlocks.Cell(stone, step, MaterialGrid.VOLUME - step.count());
            chunk.setData(type, new ErodedBlocks.ChunkData(Map.of(pos.asLong(), cell), pos.asLong()));
            var region = new RenderRegionCache().createRegion(level, SectionPos.asLong(pos));
            var cut = top(region, pos, true, .5f);
            var flat = top(region, pos, false, .5f);
            var floorRegion = new RenderRegionCache().createRegion(level, SectionPos.asLong(floor));
            var before = top(floorRegion, floor, true, 1);
            if (cut.stream().map(Vertex::color).distinct().count() < 2 || flat.stream().anyMatch(v -> v.color != 255)
                    || cut.stream().noneMatch(v -> LightCoordsUtil.block(v.light) > 0 && LightCoordsUtil.sky(v.light) > 0))
                throw new AssertionError("Unlit step " + cut + " flat " + flat);
            if (ModList.get().isLoaded("sodium")) SodiumErosionChecks.verify(level, pos, cut);
            var hot = step.withHeat(MaterialHeat.COLD.touch(MaterialGrid.FULL, level.getGameTime()));
            chunk.setData(type, new ErodedBlocks.ChunkData(Map.of(pos.asLong(), cell.carve(hot)), pos.asLong()));
            var molten = top(level, pos, true, .5f);
            if (molten.stream().anyMatch(v -> v.color < 254 || LightCoordsUtil.block(v.light) != 15))
                throw new AssertionError("Dulled emission " + molten);
            var half = MaterialGrid.box(8, 0, 0, 16, 16, 16);
            chunk.setData(type, new ErodedBlocks.ChunkData(Map.of(pos.asLong(), cell.carve(half)), pos.asLong()));
            var opened = new RenderRegionCache().createRegion(level, SectionPos.asLong(floor));
            var after = top(opened, floor, true, 1);
            if (before.equals(after) || !top(floorRegion, floor, true, 1).equals(before)
                    || !top(region, pos, true, .5f).equals(cut) || after.stream().anyMatch(v -> v.color != 255))
                throw new AssertionError("Stale terrain AO " + before + " -> " + after);
            AcademyCraft.getLogger().info("EROSION_LIGHTING cut={} flat={} molten={} floor={} opened={}", cut, flat, molten, before, after);
            var bore = MaterialGrid.FULL.subtract(MaterialGrid.box(6, 6, 0, 10, 10, 16));
            chunk.setData(type, new ErodedBlocks.ChunkData(Map.of(pos.asLong(), cell.carve(bore)), pos.asLong()));
            repeatBore(new RenderRegionCache().createRegion(level, SectionPos.asLong(pos)), pos);
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            moving(level, pos, step);
        } finally {
            if (saved == null) chunk.removeData(type);
            else chunk.setData(type, saved);
            level.setBlock(pos, oldBlock, Block.UPDATE_CLIENTS);
            level.setBlock(floor, oldFloor, Block.UPDATE_CLIENTS);
            level.setBlock(lamp, oldLamp, Block.UPDATE_CLIENTS);
        }
    }

    private static void repeatBore(BlockAndTintGetter region, BlockPos pos) {
        var mc = Minecraft.getInstance();
        var renderer = new ModelBlockRenderer(true, true, mc.getBlockColors());
        var state = region.getBlockState(pos);
        var model = mc.getModelManager().getBlockStateModelSet().get(state);
        int[] quads = {0};
        long start = System.nanoTime();
        for (int pass = 0; pass < 256; pass++) {
            renderer.tesselateBlock((x, y, z, quad, instance) -> quads[0]++, 0, 0, 0,
                    region, pos, state, model, state.getSeed(pos));
        }
        if (quads[0] < 256 * 8 || quads[0] > 256 * 64)
            throw new AssertionError("Unexpected bore mesh size " + quads[0]);
        AcademyCraft.getLogger().info("EROSION_BORE_REPLAY passes=256 quads={} micros={}", quads[0], (System.nanoTime() - start) / 1000);
    }

    private static List<Vertex> top(BlockAndTintGetter view, BlockPos pos, boolean ao, float height) {
        var result = new ArrayList<Vertex>();
        var mc = Minecraft.getInstance();
        var renderer = new ModelBlockRenderer(ao, true, mc.getBlockColors());
        var state = view.getBlockState(pos);
        renderer.tesselateBlock((x, y, z, quad, instance) -> {
            if (quad.direction() != Direction.UP || quad.position0().y() != height) return;
            for (int i = 0; i < 4; i++) result.add(new Vertex(instance.getColor(i) & 255, instance.getLightCoords(i)));
        }, 0, 0, 0, view, pos, state, mc.getModelManager().getBlockStateModelSet().get(state), state.getSeed(pos));
        if (result.isEmpty()) throw new AssertionError("Missing face at " + pos);
        return result;
    }

    private static void moving(ClientLevel level, BlockPos pos, MaterialGrid step) {
        var zombie = Objects.requireNonNull(EntityTypes.ZOMBIE.create(level, EntitySpawnReason.LOAD));
        zombie.setId(-2_000_011);
        zombie.setData(AttachmentTypes.ZOMBIE_EROSION, Map.of(ZombieErosion.Part.BODY, step));
        var cow = Objects.requireNonNull(EntityTypes.COW.create(level, EntitySpawnReason.LOAD));
        cow.setId(-2_000_012);
        cow.setData(AttachmentTypes.LIVING_EROSION, step);
        var fragment = new ErosionFragment(org.academy.internal.common.world.entity.EntityTypes.EROSION_FRAGMENT.get(), level);
        fragment.setId(-2_000_013);
        var size = new Vec3(1, 1, 1);
        var block = new ErosionFragment.Piece(Vec3.ZERO, size, new Quaternionf(), Blocks.STONE.defaultBlockState(), -1, step);
        var limb = new ErosionFragment.Piece(Vec3.ZERO, size, new Quaternionf().rotationZ(.35f),
                Blocks.AIR.defaultBlockState(), ZombieErosion.Part.BODY.ordinal(), step);
        var body = new ErosionFragment.Piece(Vec3.ZERO, size, new Quaternionf(), Blocks.AIR.defaultBlockState(), -1, step,
                Optional.of(new ErosionFragment.Source(cow.getUUID(), BuiltInRegistries.ENTITY_TYPE.getKey(cow.getType()))));
        var near = Vec3.atCenterOf(pos);
        for (var actor : List.of(zombie, cow)) checkMoved(actor, near);
        for (var piece : List.of(block, limb, body)) {
            fragment.setData(AttachmentTypes.FRAGMENT_PIECES, List.of(piece));
            checkMoved(fragment, near);
        }
        var rotated = new ErosionFragment.Piece(Vec3.ZERO, size, new Quaternionf().rotationZ((float) Math.PI),
                block.material(), -1, step);
        fragment.setData(AttachmentTypes.FRAGMENT_PIECES, List.of(block));
        int facing = brightest(fragment, near);
        fragment.setData(AttachmentTypes.FRAGMENT_PIECES, List.of(rotated));
        int turned = brightest(fragment, near);
        if (facing <= turned) throw new AssertionError("Fragment light did not rotate " + facing + " -> " + turned);
        AcademyCraft.getLogger().info("EROSION_ROTATION_PASSED facing={} turned={}", facing, turned);
    }

    private static void checkMoved(Entity actor, Vec3 near) {
        int lit = brightest(actor, near);
        int away = brightest(actor, near.add(0, 5, 0));
        if (lit <= away) throw new AssertionError("Stale light " + actor.getType() + " " + lit + " -> " + away);
        AcademyCraft.getLogger().info("EROSION_MOVED type={} lit={} away={}", actor.getType(), lit, away);
    }

    private static int brightest(Entity actor, Vec3 origin) {
        actor.snapTo(origin.x, origin.y, origin.z, 0, 0);
        var mesh = new VanillaEntitySnapshot().capture(actor, 1, true).orElseThrow().mesh();
        return mesh.triangles().stream().flatMap(t -> t.vertices().stream()).mapToInt(v -> LightCoordsUtil.smoothBlock(v.light()))
                .max().orElseThrow();
    }

    record Vertex(int color, int light) {
    }
}
