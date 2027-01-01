package org.academy.internal.client.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.api.common.geometry.MaterialHeat;
import org.academy.internal.client.render.erosion.ErodedTerrainModel;
import org.academy.internal.client.render.vfx.BeamMeltClient;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.erosion.BeamErosion;
import org.academy.internal.common.erosion.ErodedBlocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class ErodedTerrainClientChecks {
    private ErodedTerrainClientChecks() {
    }

    static void verify(ClientLevel level, BlockPos pos) {
        var chunk = level.getChunkAt(pos);
        var type = AttachmentTypes.ERODED_CELLS.get();
        var saved = chunk.getExistingDataOrNull(type);
        int states = 0;
        int mismatches = 0;
        try {
            verifyThermalPatches(level, pos);
            for (var block : List.of(Blocks.SNOW, Blocks.SHORT_GRASS, Blocks.TALL_GRASS, Blocks.OAK_LEAVES, Blocks.ICE)) {
                var state = block.defaultBlockState();
                for (var dir : Direction.values()) {
                    if (!BeamMeltClient.supportFaces(level, pos, state, dir).isEmpty())
                        throw new AssertionError("Spurious solid rim on " + state);
                }
            }
            for (int layer = 1; layer < 8; layer++) {
                var snow = Blocks.SNOW.defaultBlockState().setValue(BlockStateProperties.LAYERS, layer);
                if (!BeamMeltClient.supportFaces(level, pos, snow, Direction.UP).isEmpty())
                    throw new AssertionError("Floating snow rim " + layer);
            }
            if (BeamMeltClient.supportFaces(level, pos, Blocks.STONE.defaultBlockState(), Direction.UP).isEmpty())
                throw new AssertionError("Missing stone rim");
            for (var block : List.of(Blocks.SANDSTONE_SLAB, Blocks.SANDSTONE_STAIRS, Blocks.GRASS_BLOCK)) {
                for (var state : block.getStateDefinition().getPossibleStates()) {
                    if (state.hasProperty(BlockStateProperties.WATERLOGGED) && state.getValue(BlockStateProperties.WATERLOGGED))
                        continue;
                    var original = BeamErosion.original(state);
                    if (original == MaterialGrid.FULL && block != Blocks.GRASS_BLOCK) continue;
                    var start = new Vec3(.3125, -1, .6875);
                    var solid = original.melt(start, start.add(0, 3, 0), .125, MaterialGrid.UNIT, original, level.getGameTime());
                    chunk.setData(type, ErodedBlocks.ChunkData.EMPTY);
                    var source = quads(level, pos, state);
                    var cell = new ErodedBlocks.Cell(state, solid, original.count() - solid.count());
                    chunk.setData(type, new ErodedBlocks.ChunkData(Map.of(pos.asLong(), cell), pos.asLong()));
                    var result = quads(level, pos, state);
                    double area = 0;
                    for (var quad : result) {
                        var a = new Vec3(quad.position0());
                        var b = new Vec3(quad.position1());
                        var d = new Vec3(quad.position3());
                        var n = Vec3.atLowerCornerOf(quad.direction().getUnitVec3i());
                        var size = b.subtract(a).cross(d.subtract(a)).dot(n);
                        if (size <= 0) throw new AssertionError("Inverted surface " + state);
                        if (!quad.materialInfo().isTinted() || quad.direction() == Direction.UP) area += size;
                        var center = a.lerp(new Vec3(quad.position2()), .5);
                        if (!contains(solid, center.subtract(n.scale(.01))) || contains(solid, center.add(n.scale(.01))))
                            throw new AssertionError("Surface outside remaining material " + state + " " + center);
                        if (quad.materialInfo().sprite().contents().name().getPath().equals("block/magma")) continue;
                        if (source.stream().noneMatch(q -> matches(q, quad))) {
                            if (mismatches++ == 0)
                                AcademyCraft.getLogger().warn("EROSION_UV_MISMATCH {} {} {} {}", state,
                                        quad.direction(), center, quad.materialInfo().sprite().contents().name());
                        }
                    }
                    if (block == Blocks.GRASS_BLOCK && !state.getValue(BlockStateProperties.SNOWY)
                            && result.stream().noneMatch(q -> q.direction() == Direction.NORTH && q.materialInfo().isTinted()))
                        throw new AssertionError("Missing grass overlay");
                    double expected = solid.faces().stream().mapToDouble(f -> f.a().distanceTo(f.b()) * f.a().distanceTo(f.d())).sum();
                    if (Math.abs(area - expected) > 1e-6)
                        throw new AssertionError("Surface area " + state + " " + area + " vs " + expected);
                    states++;
                }
            }
        } finally {
            if (saved == null) chunk.removeData(type);
            else chunk.setData(type, saved);
        }
        if (states != 44 || mismatches != 0)
            throw new AssertionError("Eroded shapes " + states + ", UV mismatches " + mismatches);
        AcademyCraft.getLogger().info("ERODED_TERRAIN_PASSED states={}", states);
    }

    private static void verifyThermalPatches(ClientLevel level, BlockPos pos) {
        var chunk = level.getChunkAt(pos);
        var type = AttachmentTypes.ERODED_CELLS.get();
        var state = Blocks.STONE.defaultBlockState();
        var base = MaterialGrid.box(0, 0, 0, 16, 8, 16);
        var strip = MaterialGrid.box(3, 7, 0, 5, 8, 16);
        var now = level.getGameTime();
        var heat = MaterialHeat.COLD.touch(strip, now);
        var cell = new ErodedBlocks.Cell(state, base.withHeat(heat), 2048);
        chunk.setData(type, new ErodedBlocks.ChunkData(Map.of(pos.asLong(), cell), pos.asLong()));
        var hot = quads(level, pos, state);
        var replay = quads(level, pos, state);
        if (hot.size() != replay.size()) throw new AssertionError("Unstable terrain mesh");
        double glowing = 0;
        for (int i = 0; i < hot.size(); i++) {
            var quad = hot.get(i);
            if (quad != replay.get(i)) throw new AssertionError("Rebuilt identical terrain quad");
            if (quad.direction() != Direction.UP || quad.materialInfo().lightEmission() == 0) continue;
            var a = new Vec3(quad.position0());
            var c = new Vec3(quad.position2());
            if (Math.min(a.x, c.x) < 3 / 16. || Math.max(a.x, c.x) > 5 / 16.
                    || quad.materialInfo().lightEmission() != 15) throw new AssertionError("Heat escaped strip");
            glowing += Math.abs((a.x - c.x) * (a.z - c.z));
        }
        if (glowing != .125) throw new AssertionError("Lost heat strip " + glowing);
        var cold = cell.carve(cell.solid().withHeat(heat.retime(now - MaterialHeat.LIFETIME)));
        chunk.setData(type, new ErodedBlocks.ChunkData(Map.of(pos.asLong(), cold), pos.asLong()));
        if (quads(level, pos, state).stream().anyMatch(q -> q.materialInfo().lightEmission() != 0))
            throw new AssertionError("Cached heat survived cooling");
        var source = hot.getFirst();
        var quad = new BakedQuad(source.position0(), source.position1(), source.position2(), source.position3(),
                UVPair.pack(0, 0), UVPair.pack(1, 0), UVPair.pack(.5f, .75f), UVPair.pack(0, 1),
                source.direction(), source.materialInfo());
        var center = new Vec3(quad.position0()).lerp(new Vec3(quad.position2()), .5);
        long sampled = ErodedTerrainModel.uv(quad, center);
        if (UVPair.unpackU(sampled) != .375f || UVPair.unpackV(sampled) != .4375f)
            throw new AssertionError("Lost fourth UV corner");
        chunk.setData(type, ErodedBlocks.ChunkData.EMPTY);
        AcademyCraft.getLogger().info("EROSION_THERMAL_PASSED hotArea={} reused={} cooled=true", glowing, hot.size());
    }

    private static boolean contains(MaterialGrid grid, Vec3 point) {
        return grid.solid((int) Math.floor(16 * point.x), (int) Math.floor(16 * point.y), (int) Math.floor(16 * point.z));
    }

    private static List<BakedQuad> quads(ClientLevel level, BlockPos pos, BlockState state) {
        var parts = new ArrayList<BlockStateModelPart>();
        var model = Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(state);
        model.collectParts(level, pos, state, RandomSource.create(state.getSeed(pos)), parts);
        var quads = new ArrayList<BakedQuad>();
        for (var part : parts) {
            quads.addAll(part.getQuads(null));
            for (var direction : Direction.values()) quads.addAll(part.getQuads(direction));
        }
        return quads;
    }

    private static boolean matches(BakedQuad source, BakedQuad face) {
        if (source.direction() != face.direction() || source.materialInfo().sprite() != face.materialInfo().sprite())
            return false;
        var origin = new Vec3(source.position0());
        var u = new Vec3(source.position1()).subtract(origin);
        var v = new Vec3(source.position3()).subtract(origin);
        for (int i = 0; i < 4; i++) {
            var offset = new Vec3(face.position(i)).subtract(origin);
            var s = offset.dot(u) / u.lengthSqr();
            var t = offset.dot(v) / v.lengthSqr();
            if (s < -1e-5 || t < -1e-5 || s > 1.00001 || t > 1.00001 || Math.abs(offset.dot(u.cross(v))) > 1e-5)
                return false;
            double x = 0, y = 0;
            for (int j = 0; j < 4; j++) {
                var weight = (j == 0 || j == 3 ? 1 - s : s) * (j < 2 ? 1 - t : t);
                x += weight * UVPair.unpackU(source.packedUV(j));
                y += weight * UVPair.unpackV(source.packedUV(j));
            }
            if (Math.abs(x - UVPair.unpackU(face.packedUV(i))) > 1e-6 || Math.abs(y - UVPair.unpackV(face.packedUV(i))) > 1e-6)
                return false;
        }
        return true;
    }
}
