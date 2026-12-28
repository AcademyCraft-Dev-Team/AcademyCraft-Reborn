package org.academy.internal.client.render.erosion;

import org.academy.api.client.render.state.QuadData;
import net.minecraft.util.FastColor.ABGR32;
import net.minecraft.world.level.block.Block;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.api.common.geometry.MaterialHeat;
import org.academy.internal.common.erosion.BeamErosion;
import org.academy.internal.common.erosion.ErodedBlocks;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@EventBusSubscriber(Dist.CLIENT)
public final class ErodedTerrainModel extends BakedModelWrapper<BakedModel> {
    private record Erosion(ClientLevel world, BlockPos pos, ErodedBlocks.Cell cell) {}
    private static final ModelProperty<Erosion> EROSION = new ModelProperty<>();
    private record Active(ClientLevel level, SectionPos section) {}
    private static final ConcurrentMap<Active, Long> COOLING = new ConcurrentHashMap<>();
    private ErodedTerrainModel(BakedModel original) { super(original); }

    @SubscribeEvent public static void cool(ClientTickEvent.Post ignored) {
        var level = Minecraft.getInstance().level;
        if (COOLING.isEmpty()) return;
        COOLING.forEach((active, until) -> {
            var section = active.section;
            if (active.level != level || !level.hasChunk(section.x(), section.z())) {
                COOLING.remove(active, until);
                return;
            }
            if (Math.floorMod(level.getGameTime() + section.hashCode(), 32) != 0) return;
            Minecraft.getInstance().levelRenderer.setSectionDirty(section.x(), section.y(), section.z());
            if (level.getGameTime() >= until) COOLING.remove(active, until);
        });
    }

    @SubscribeEvent public static void wrap(ModelEvent.ModifyBakingResult event) {
        var models = event.getModels();
        for (var state : Block.BLOCK_STATE_REGISTRY) {
            if (!BeamErosion.hasMaterialModel(state)) continue;
            models.computeIfPresent(BlockModelShaper.stateToModelLocation(state),
                    (id, model) -> new ErodedTerrainModel(model));
        }
    }

    public static ErodedBlocks.@Nullable Cell cell(BlockPos pos, BlockState state) {
        var level = Minecraft.getInstance().level;
        var cell = level == null ? null : ErodedBlocks.at(level, pos);
        return cell != null && cell.state() == state ? cell : null;
    }

    @Override
    public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
        var original = super.getModelData(level, pos, state, data);
        var world = Minecraft.getInstance().level;
        if (world == null) return original;
        var cell = ErodedBlocks.at(world, pos);
        if (cell == null || cell.state() != state) return original;
        return original.derive().with(EROSION, new Erosion(world, pos.immutable(), cell)).build();
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource random,
                                    ModelData data, @Nullable RenderType layer) {
        var erosion = data.get(EROSION);
        if (erosion == null || state == null) return super.getQuads(state, side, random, data, layer);
        if (side != null) return List.of();
        var world = erosion.world();
        var cell = erosion.cell();
        var pos = erosion.pos();
        long seed = state.getSeed(pos);
        var source = new EnumMap<Direction, List<BakedQuad>>(Direction.class);
        for (var dir : Direction.values()) {
            random.setSeed(seed);
            for (var quad : super.getQuads(state, dir, random, data, layer)) {
                source.computeIfAbsent(quad.getDirection(), ignored -> new ArrayList<>()).add(quad);
            }
        }
        random.setSeed(seed);
        for (var quad : super.getQuads(state, null, random, data, layer)) {
            source.computeIfAbsent(quad.getDirection(), ignored -> new ArrayList<>()).add(quad);
        }
        if (source.isEmpty()) return List.of();
        var quads = new ArrayList<BakedQuad>();
        var charred = ThermalFinish.sprite(MaterialGrid.Finish.CHARRED, world, pos);
        var molten = ThermalFinish.sprite(MaterialGrid.Finish.MOLTEN, world, pos);
        long now = world.getGameTime();
        var heat = cell.solid().heat();
        long until = heat.lastTick() + MaterialHeat.LIFETIME;
        if (heat.lastTick() >= 0 && until > now) COOLING.merge(new Active(world, SectionPos.of(pos)), until, Math::max);
        for (var face : cell.solid().thermalFaces(BeamErosion.original(state))) {
            var templates = source.getOrDefault(face.normal(), source.values().iterator().next());
            if (face.finish() == MaterialGrid.Finish.ORIGINAL) {
                emitFace(face, templates, quads);
            } else {
                float temperature = heat.at(face.a().lerp(face.c(), .5), now);
                var sprite = temperature > .06f ? molten : charred;
                int emission = ThermalFinish.emission(face.finish(), temperature);
                int color = ThermalFinish.tint(face.finish(), -1, temperature);
                quads.add(thermalQuad(face, sprite, color, emission));
            }
        }
        return quads;
    }

    private static BakedQuad thermalQuad(MaterialGrid.Face face, TextureAtlasSprite sprite, int color, int emission) {
        var vertices = new int[4 * QuadData.STRIDE];
        var normal = face.normal();
        int normalData = (normal.getStepX() * 127 & 255) | (normal.getStepY() * 127 & 255) << 8
                | (normal.getStepZ() * 127 & 255) << 16;
        int index = 0;
        for (var point : List.of(face.a(), face.b(), face.c(), face.d())) {
            float u = (float) (normal.getStepX() != 0 ? point.z : point.x);
            float v = (float) (normal.getStepY() != 0 ? point.z : 1 - point.y);
            writeVertex(vertices, index, point, sprite.getU(u), sprite.getV(v));
            vertices[index + 3] = ABGR32.fromArgb32(color);
            vertices[index + 6] = emission << 4;
            vertices[index + 7] = normalData;
            index += QuadData.STRIDE;
        }
        return new BakedQuad(vertices, -1, normal, sprite, emission == 0, emission == 0);
    }

    private static void writeVertex(int[] data, int offset, Vec3 point, float u, float v) {
        data[offset] = Float.floatToRawIntBits((float) point.x);
        data[offset + 1] = Float.floatToRawIntBits((float) point.y);
        data[offset + 2] = Float.floatToRawIntBits((float) point.z);
        data[offset + 4] = Float.floatToRawIntBits(u);
        data[offset + 5] = Float.floatToRawIntBits(v);
    }

    private static final double[] UNSPLIT = {0, 1};

    private static double[] halfIntervals(Vec3 start, Vec3 step) {
        double delta = step.x + step.y + step.z;
        double coord = step.x != 0 ? start.x : step.y != 0 ? start.y : start.z;
        double t = (.5 - coord) / delta;
        return t > 0 && t < 1 ? new double[]{0, t, 1} : UNSPLIT;
    }

    private static void emitFace(MaterialGrid.Face face, List<BakedQuad> templates, List<BakedQuad> out) {
        if (templates.size() == 1) {
            out.add(bake(face, templates.getFirst()));
            return;
        }

        var du = face.b().subtract(face.a());
        var dv = face.d().subtract(face.a());
        var us = halfIntervals(face.a(), du);
        var vs = halfIntervals(face.a(), dv);
        for (int i = 1; i < us.length; i++) for (int j = 1; j < vs.length; j++) {
            var a = face.a().add(du.scale(us[i-1])).add(dv.scale(vs[j-1]));
            var b = a.add(du.scale(us[i]-us[i-1]));
            var d = a.add(dv.scale(vs[j]-vs[j-1]));
            var c = d.add(b.subtract(a));
            var center = a.lerp(c, .5);
            var template = templates.getFirst();
            double bestPlane = Double.POSITIVE_INFINITY;
            for (var candidate : templates) {
                var lo = new Vec3(QuadData.position(candidate, 0));
                var hi = new Vec3(QuadData.position(candidate, 2));
                var axis = face.normal().getAxis();
                var projected = center.with(axis, lo.get(axis));
                if (new AABB(lo, hi).distanceToSqr(projected) > 1e-10) continue;
                double plane = Math.abs(center.get(axis) - lo.get(axis));
                if (plane < bestPlane) { bestPlane = plane; template = candidate; }
            }
            out.add(bake(new MaterialGrid.Face(face.normal(), a, b, c, d), template));
        }
    }

    private static BakedQuad bake(MaterialGrid.Face face, BakedQuad template) {
        var vertices = template.getVertices().clone();
        var origin = new Vec3(QuadData.position(template, 0));
        var du = new Vec3(QuadData.position(template, 1)).subtract(origin);
        var dv = new Vec3(QuadData.position(template, 3)).subtract(origin);
        float x = QuadData.u(template, 0);
        float y = QuadData.v(template, 0);
        int index = 0;
        for (var point : List.of(face.a(), face.b(), face.c(), face.d())) {
            var p = point.subtract(origin);
            double u = Math.clamp(p.dot(du) / Math.max(1e-8, du.lengthSqr()), 0, 1);
            double v = Math.clamp(p.dot(dv) / Math.max(1e-8, dv.lengthSqr()), 0, 1);
            float atlasU = (float) (x + u * (QuadData.u(template, 1) - x) + v * (QuadData.u(template, 3) - x));
            float atlasV = (float) (y + u * (QuadData.v(template, 1) - y) + v * (QuadData.v(template, 3) - y));
            writeVertex(vertices, index, point, atlasU, atlasV);
            index += QuadData.STRIDE;
        }
        return new BakedQuad(vertices, template.getTintIndex(), face.normal(), template.getSprite(),
                template.isShade(), template.hasAmbientOcclusion());
    }
}
