package org.academy.internal.client.render.erosion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.sprite.Material;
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
import net.neoforged.neoforge.client.model.DelegateBlockStateModel;
import net.neoforged.neoforge.client.model.quad.BakedColors;
import net.neoforged.neoforge.client.model.quad.BakedNormals;
import org.academy.AcademyCraft;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.api.common.geometry.MaterialHeat;
import org.academy.internal.common.erosion.BeamErosion;
import org.academy.internal.common.erosion.ErodedBlocks;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class ErodedTerrainModel extends DelegateBlockStateModel {
    private record Active(ClientLevel level, SectionPos section) {}
    private static final ConcurrentMap<Active, Long> COOLING = new ConcurrentHashMap<>();
    private ErodedTerrainModel(BlockStateModel original) { super(original); }

    @SubscribeEvent public static void cool(ClientTickEvent.Post ignored) {
        var current = Minecraft.getInstance().level;
        if (COOLING.isEmpty()) return;
        COOLING.forEach((active, until) -> {
            var level = active.level;
            var section = active.section;
            if (level != current || !level.hasChunk(section.x(), section.z())) {
                COOLING.remove(active, until);
                return;
            }
            if (Math.floorMod(level.getGameTime() + section.hashCode(), 32) != 0) return;
            level.setSectionRangeDirty(section.x(), section.y(), section.z(), section.x(), section.y(), section.z());
            if (level.getGameTime() >= until) COOLING.remove(active, until);
        });
    }

    @SubscribeEvent public static void wrap(ModelEvent.ModifyBakingResult event) {
        event.getBakingResult().blockStateModels().replaceAll((state, model) ->
                BeamErosion.hasMaterialModel(state) ? new ErodedTerrainModel(model) : model);
    }

    public static ErodedBlocks.@Nullable Cell cell(BlockPos pos, BlockState state) {
        var level = Minecraft.getInstance().level;
        var cell = level == null ? null : ErodedBlocks.at(level, pos);
        return cell != null && cell.state() == state ? cell : null;
    }

    @Override public @Nullable Object createGeometryKey(@NonNull BlockAndTintGetter level, @NonNull BlockPos pos, @NonNull BlockState state, @NonNull RandomSource random) {
        return cell(pos, state) == null ? delegate.createGeometryKey(level, pos, state, random) : null;
    }

    @Override public void collectParts(@NonNull BlockAndTintGetter level, @NonNull BlockPos pos, @NonNull BlockState state, @NonNull RandomSource random,
                                       @NonNull List<BlockStateModelPart> parts) {
        var world = Minecraft.getInstance().level;
        var cell = world == null ? null : ErodedBlocks.at(world, pos);
        if (cell != null && cell.state() != state) cell = null;
        if (cell == null) { delegate.collectParts(level, pos, state, random, parts); return; }
        var original = new ArrayList<BlockStateModelPart>();
        delegate.collectParts(level, pos, state, random, original);
        if (original.isEmpty()) return;
        var source = new EnumMap<Direction, List<BakedQuad>>(Direction.class);
        for (var part : original) {
            for (var dir : Direction.values()) for (var quad : part.getQuads(dir))
                source.computeIfAbsent(quad.direction(), ignored -> new ArrayList<>()).add(quad);
            for (var quad : part.getQuads(null))
                source.computeIfAbsent(quad.direction(), ignored -> new ArrayList<>()).add(quad);
        }
        if (source.isEmpty()) { parts.addAll(original); return; }
        var quads = new ArrayList<BakedQuad>();
        var charred = ThermalFinish.sprite(MaterialGrid.Finish.CHARRED, level, pos);
        var molten = ThermalFinish.sprite(MaterialGrid.Finish.MOLTEN, level, pos);
        long now = world.getGameTime();
        var heat = cell.solid().heat();
        long until = heat.lastTick() + MaterialHeat.LIFETIME;
        if (heat.lastTick() >= 0 && until > now) COOLING.merge(new Active(world,SectionPos.of(pos)), until, Math::max);
        int flags = original.getFirst().materialFlags();
        for (var face : cell.solid().thermalFaces(BeamErosion.original(state))) {
            var templates = source.getOrDefault(face.normal(), source.values().iterator().next());
            if (face.finish() == MaterialGrid.Finish.ORIGINAL) {
                emitFace(face, templates, quads);
            } else {
                float temperature = heat.at(face.a().lerp(face.c(), .5), now);
                var sprite = temperature > .06f ? molten : charred;
                int emission = ThermalFinish.emission(face.finish(), temperature);
                int color = ThermalFinish.tint(face.finish(), -1, temperature);
                var base = templates.getFirst().materialInfo();
                var info = new BakedQuad.MaterialInfo(sprite, base.layer(), base.itemRenderType(), -1, emission == 0, emission, emission == 0);
                flags |= info.flags();
                quads.add(new BakedQuad(face.a().toVector3f(), face.b().toVector3f(), face.c().toVector3f(), face.d().toVector3f(),
                        thermalUV(info, face.normal(), face.a()), thermalUV(info, face.normal(), face.b()),
                        thermalUV(info, face.normal(), face.c()), thermalUV(info, face.normal(), face.d()), face.normal(), info,
                        BakedNormals.UNSPECIFIED,
                        BakedColors.of(color,color,color,color)));
            }
        }
        parts.add(new Geometry(List.copyOf(quads), original.getFirst().particleMaterial(), flags));
    }

    private static long thermalUV(BakedQuad.MaterialInfo info, Direction normal, Vec3 point) {
        float u = (float)(normal.getStepX() != 0 ? point.z : point.x);
        float v = (float)(normal.getStepY() != 0 ? point.z : 1 - point.y);
        return UVPair.pack(info.sprite().getU(u), info.sprite().getV(v));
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
        // A greedy face can straddle two original stair treads with different UV rectangles.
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
                var lo = new Vec3(candidate.position0());
                var hi = new Vec3(candidate.position2());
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
        return new BakedQuad(face.a().toVector3f(), face.b().toVector3f(), face.c().toVector3f(), face.d().toVector3f(),
                uv(template, face.a()), uv(template, face.b()), uv(template, face.c()), uv(template, face.d()),
                face.normal(), template.materialInfo());
    }

    private static long uv(BakedQuad source, Vec3 point) {
        var origin = new Vec3(source.position0());
        var du = new Vec3(source.position1()).subtract(origin);
        var dv = new Vec3(source.position3()).subtract(origin);
        var p = point.subtract(origin);
        double u = Math.clamp(p.dot(du) / Math.max(1e-8, du.lengthSqr()), 0, 1);
        double v = Math.clamp(p.dot(dv) / Math.max(1e-8, dv.lengthSqr()), 0, 1);
        long a = source.packedUV0(), b = source.packedUV1(), d = source.packedUV3();
        float x = UVPair.unpackU(a), y = UVPair.unpackV(a);
        return UVPair.pack((float)(x + u * (UVPair.unpackU(b)-x) + v * (UVPair.unpackU(d)-x)),
                (float)(y + u * (UVPair.unpackV(b)-y) + v * (UVPair.unpackV(d)-y)));
    }

    private record Geometry(List<BakedQuad> mesh, Material.Baked particleMaterial, int materialFlags) implements BlockStateModelPart {
        @Override public @NonNull List<BakedQuad> getQuads(@Nullable Direction direction) { return direction == null ? mesh : List.of(); }
        @Override public boolean useAmbientOcclusion() { return false; }
    }
}
