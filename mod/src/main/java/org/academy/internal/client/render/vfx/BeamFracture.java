package org.academy.internal.client.render.vfx;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.api.client.render.cut.CutMesh;
import org.academy.api.client.render.cut.CutTriangle;
import org.academy.api.client.render.cut.CutVertex;
import org.academy.api.client.render.entitycut.EntityVisualSnapshot;
import org.academy.api.client.render.entitycut.physics.FragmentBody;
import org.academy.internal.client.render.erosion.ErodedTerrainModel;
import org.academy.internal.client.render.erosion.VoxelLighting;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

final class BeamFracture {
    private static final ArrayDeque<Chip> chips = new ArrayDeque<>();
    private static final int MAX_CHIPS = 40;
    private static long lastEmission;
    private static int spawned;

    static void clear() {
        chips.clear();
    }

    static boolean isEmpty() {
        return chips.isEmpty();
    }

    static void buildLip(ClientLevel level, BlockPos pos, BlockState state, BakedQuad quad, Vec3 a, Vec3 b,
                         Vec3 outward, Vec3 intoHole, boolean exit, List<Ridge> ridges, boolean peel) {
        var sound = state.getSounds().orElse(null);
        double scale = state.is(BlockTags.LOGS) || state.is(BlockTags.PLANKS) ? 1.25
                : sound == BlockSoundSets.METAL ? .54 : sound == BlockSoundSets.GLASS ? .66 : 1;
        double length = a.distanceTo(b);
        double width = Math.min(.13, length * .25) * scale * (exit ? 1.22 : .88);
        double depth = Math.min(.14, length * .22) * scale;
        var origin = Vec3.atLowerCornerOf(pos);
        long seed = pos.asLong() ^ Double.doubleToLongBits(outward.dot(new Vec3(13, 31, 71)));
        var random = new Random(seed);
        double[] tooth = new double[7];
        for (int i = 1; i < tooth.length - 1; i++) tooth[i] = width * (.18 + .82 * random.nextDouble());
        for (int i = 0; i < 6; i++) {
            Vec3 p = a.lerp(b, i / 6.0), q = a.lerp(b, (i + 1) / 6.0);
            var c = p.add(intoHole.scale(tooth[i])).subtract(outward.scale(depth * .33));
            var d = q.add(intoHole.scale(tooth[i + 1])).subtract(outward.scale(depth * .33));
            var deepA = p.subtract(outward.scale(depth));
            var deepB = q.subtract(outward.scale(depth));
            ridges.add(new Ridge(p, q, c, d, deepA, deepB, pos, state,
                    ErodedTerrainModel.uv(quad, p.subtract(origin)), ErodedTerrainModel.uv(quad, q.subtract(origin)),
                    ErodedTerrainModel.uv(quad, c.subtract(origin)), ErodedTerrainModel.uv(quad, d.subtract(origin)),
                    ErodedTerrainModel.uv(quad, deepA.subtract(origin)), ErodedTerrainModel.uv(quad, deepB.subtract(origin))));
        }
        if (peel && available(level.getGameTime())) {
            var ridge = ridges.get(ridges.size() - 3);
            var center = ridge.crestA.lerp(ridge.crestB, .5);
            var tangent = b.subtract(a).normalize();
            var span = Math.min(length * .2, .19) * scale;
            var normal = outward.add(intoHole).normalize();
            var v0 = vertex(tangent.scale(-span * .5), UVPair.unpackU(ridge.rootUvA), UVPair.unpackV(ridge.rootUvA), normal);
            var v1 = vertex(tangent.scale(span * .6).add(intoHole.scale(.025)), UVPair.unpackU(ridge.rootUvB), UVPair.unpackV(ridge.rootUvB), normal);
            var v2 = vertex(intoHole.scale(span * .65), UVPair.unpackU(ridge.deepUvA), UVPair.unpackV(ridge.deepUvA), normal);
            var velocity = outward.scale(exit ? 2.4 : 1.05).add(intoHole.scale(.8)).add(0, .45, 0);
            emit(v0, v1, v2, normal, Math.min(span * .42, .06), center, velocity,
                    RenderTypes.entityTranslucent(Sheets.BLOCKS_MAPPER.sheet()), level.getGameTime());
        }
    }

    static void peelEntity(ClientLevel level, EntityVisualSnapshot snap, BeamMeltPatch patch, Vec3 beam) {
        int count = 0;
        for (var face : patch.faces()) {
            var material = snap.materials().get(face.frozen().materialId());
            if (!supported(material)) continue;
            var points = face.polygon();
            for (int i = 2; i < points.size() && count < 3; i++) {
                var a = points.getFirst().sample(face.frozen());
                var b = points.get(i - 1).sample(face.frozen());
                var c = points.get(i).sample(face.frozen());
                var n = a.normal().normalize();
                if (b.position().subtract(a.position()).cross(c.position().subtract(a.position())).lengthSqr() < 1e-8)
                    continue;
                if (!available(level.getGameTime())) return;
                var velocity = n.scale(1.7).add(beam.scale(.55)).add(snap.velocity().scale(.35)).add(.18 * count, .38, 0);
                emit(a.interpolate(b, .14), b.interpolate(c, .12), c.interpolate(a, .15), n, .025,
                        snap.origin().add(n.scale(.015)), velocity, material, level.getGameTime());
                count++;
            }
            if (count >= 3) break;
        }
    }

    private static boolean available(long tick) {
        if (lastEmission != tick) {
            lastEmission = tick;
            spawned = 0;
        }
        return spawned < 8;
    }

    private static boolean supported(@Nullable RenderType material) {
        if (material == null || material.primitiveTopology() != PrimitiveTopology.QUADS
                && material.primitiveTopology() != PrimitiveTopology.TRIANGLES) return false;
        return material.format().getElements().stream().allMatch(e -> {
            var attribute = DefaultVertexFormat.ENTITY.getElement(e.name());
            return attribute != null && attribute.format().equals(e.format());
        });
    }

    private static CutVertex vertex(Vec3 p, float u, float v, Vec3 n) {
        return new CutVertex(p, u, v, n, -1);
    }

    private static CutVertex back(CutVertex v, Vec3 shift) {
        return vertex(v.position().add(shift), v.u(), v.v(), v.normal().reverse());
    }

    private static void emit(CutVertex a, CutVertex b, CutVertex c, Vec3 n, double thickness,
                             Vec3 origin, Vec3 velocity, RenderType material, long born) {
        var shift = n.scale(-thickness);
        var d = back(a, shift);
        var e = back(b, shift);
        var f = back(c, shift);
        var mesh = new CutMesh(List.of(tri(a, b, c), tri(f, e, d), tri(a, d, e), tri(a, e, b),
                tri(b, e, f), tri(b, f, c), tri(c, f, d), tri(c, d, a)));
        var body = FragmentBody.create(mesh, origin, velocity);
        body.addImpulse(n.scale(.55 * body.mass()), origin.add(a.position()));
        if (chips.size() == MAX_CHIPS) chips.removeFirst();
        chips.addLast(new Chip(mesh, body, material, born));
        spawned++;
    }

    private static CutTriangle tri(CutVertex a, CutVertex b, CutVertex c) {
        return new CutTriangle(0, 0, a, b, c);
    }

    static void step(ClientLevel level) {
        chips.removeIf(chip -> level.getGameTime() - chip.born > 38);
        for (var chip : chips) {
            if (chip.body.isSleeping()) continue;
            chip.body.step(.05, bounds -> {
                var boxes = new ArrayList<AABB>();
                for (var shape : level.getBlockCollisions(null, bounds)) {
                    boxes.addAll(shape.toAabbs());
                    if (boxes.size() > FragmentBody.MAX_COLLISION_BOXES) break;
                }
                return boxes;
            });
        }
    }

    static void draw(LevelRenderEvent event, double time, VoxelLighting lighting) {
        for (var chip : chips) {
            var transform = chip.body.interpolated(event.getPartialTick());
            var pos = transform.position().subtract(event.getCameraPosition());
            var center = chip.body.centerOfMassLocal();
            var pose = new PoseStack();
            pose.last().set(event.poseStack().last());
            pose.translate(pos.x, pos.y, pos.z);
            var rotation = transform.orientation();
            pose.rotate(rotation);
            float size = (float) Math.clamp((38 - time + chip.born) / 9, 0, 1);
            pose.scale(size, size, size);
            pose.translate(-center.x, -center.y, -center.z);
            boolean quads = chip.material.primitiveTopology() == PrimitiveTopology.QUADS;
            double hot = Math.clamp(1 - (time - chip.born) / 12, 0, 1);
            event.submitPoseGeometry(pose, chip.material, (matrix, buffer) -> {
                for (int i = 0; i < chip.mesh.triangles().size(); i++) {
                    var tri = chip.mesh.triangles().get(i);
                    int color = i < 2 ? 0xffd2bbaa : 0xff000000 | (int) (80 + 170 * hot) << 16 | (int) (63 + 82 * hot) << 8 | 49;
                    var normal = i < 2 ? tri.a().normal() : tri.b().position().subtract(tri.a().position())
                            .cross(tri.c().position().subtract(tri.a().position())).normalize();
                    var worldNormal = new Vec3(rotation.transform(normal.toVector3f()));
                    for (int j = 0; j < (quads ? 4 : 3); j++) {
                        var v = j == 0 ? tri.a() : j == 1 ? tri.b() : tri.c();
                        var p = v.position();
                        var world = transform.position().add(new Vec3(rotation.transform(p.subtract(center).scale(size).toVector3f())));
                        var sample = lighting.moving(world, worldNormal).emitting(i < 2 ? 0 : (int) Math.round(15 * hot));
                        buffer.addVertex(matrix, (float) p.x, (float) p.y, (float) p.z).setColor(sample.color(color)).setUv(v.u(), v.v())
                                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(sample.light())
                                .setNormal(matrix, (float) normal.x, (float) normal.y, (float) normal.z);
                    }
                }
            });
        }
    }

    record Ridge(Vec3 rootA, Vec3 rootB, Vec3 crestA, Vec3 crestB, Vec3 deepA, Vec3 deepB,
                 BlockPos support, BlockState state, long rootUvA, long rootUvB, long crestUvA, long crestUvB,
                 long deepUvA, long deepUvB) {
    }

    private record Chip(CutMesh mesh, FragmentBody body, RenderType material, long born) {
    }
}
