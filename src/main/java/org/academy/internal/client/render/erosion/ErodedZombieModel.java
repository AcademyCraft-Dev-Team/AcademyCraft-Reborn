package org.academy.internal.client.render.erosion;

import org.academy.mixin.client.MixinModelPartAccessor;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.util.context.ContextKey;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.internal.client.render.entitycut.CutVertexCapture;
import org.academy.internal.common.erosion.ErosionFragment;
import org.academy.internal.common.erosion.ZombieErosion.Part;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.WeakHashMap;

public final class ErodedZombieModel {
    public static final ContextKey<Map<Part, MaterialGrid>> WOUNDS = new ContextKey<>(AcademyCraft.academy("erosion"));
    private static final Map<ModelPart.Cube, Wound> GRIDS = new WeakHashMap<>();
    private static final Map<Part, ModelPart.Cube> SKIN = new EnumMap<>(Part.class);
    private ErodedZombieModel() {
    }

    public static void apply(HumanoidModel<?> model, Map<Part, MaterialGrid> wounds, HumanoidRenderState state) {
        if (wounds.isEmpty() && GRIDS.isEmpty()) return;
        var origin = new Vec3(state.x, state.y, state.z);
        set(model.body, wounds.get(Part.BODY), origin);
        set(model.head, wounds.get(Part.HEAD), origin);
        set(model.hat, wounds.get(Part.HEAD), origin);
        set(model.leftArm, wounds.get(Part.LEFT_ARM), origin);
        set(model.rightArm, wounds.get(Part.RIGHT_ARM), origin);
        set(model.leftLeg, wounds.get(Part.LEFT_LEG), origin);
        set(model.rightLeg, wounds.get(Part.RIGHT_LEG), origin);
    }

    private static void set(ModelPart part, @Nullable MaterialGrid grid, Vec3 origin) {
        for (var cube : ((MixinModelPartAccessor) (Object) part).academy$getCubes()) {
            if (grid == null) GRIDS.remove(cube);
            else GRIDS.put(cube, new Wound(grid, origin));
        }
    }

    public static boolean replace(ModelPart.Cube cube, PoseStack.Pose pose, VertexConsumer buffer, int overlay, int color) {
        if (GRIDS.isEmpty()) return false;
        var wound = GRIDS.get(cube);
        if (wound == null) return false;
        var origin = buffer instanceof CutVertexCapture ? wound.origin
                : Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState.pos;
        draw(wound.grid, cube, pose, buffer, overlay, color, false, VoxelLighting.current(), origin);
        return true;
    }

    static void fragment(Part part, ErosionFragment.Piece piece, PoseStack.Pose pose, VertexConsumer buffer,
                         VoxelLighting lighting, Vec3 origin) {
        var cube = SKIN.computeIfAbsent(part, p -> {
            boolean arm = p == Part.LEFT_ARM || p == Part.RIGHT_ARM;
            int w = p == Part.HEAD || p == Part.BODY ? 8 : 4;
            return new ModelPart.Cube(arm ? 40 : p == Part.BODY ? 16 : 0, p == Part.HEAD ? 0 : 16,
                    0, 0, 0, w, p == Part.HEAD ? 8 : 12, p == Part.HEAD ? 8 : 4, 0, 0, 0,
                    p == Part.LEFT_ARM || p == Part.LEFT_LEG, 64, 64, EnumSet.allOf(Direction.class));
        });
        draw(piece.grid(), cube, pose, buffer, OverlayTexture.NO_OVERLAY, -1, true, lighting,
                origin.add(piece.offset()).subtract(new Vec3(pose.pose().getTranslation(new Vector3f()))));
    }

    private static void draw(MaterialGrid grid, ModelPart.Cube cube, PoseStack.Pose pose, VertexConsumer buffer,
                             int overlay, int color, boolean unit, VoxelLighting lighting, Vec3 origin) {
        double now = ThermalFinish.time();
        for (var face : VoxelFaces.of(grid, MaterialGrid.FULL)) {
            float heat = VoxelFaces.temperature(grid.heat(), face, now);
            var normal = face.normal();
            var worldNormal = new Vec3(pose.transformNormal(normal.getUnitVec3f(), new Vector3f())).normalize();
            int tint = ThermalFinish.tint(face.finish(), color, heat);
            int emission = ThermalFinish.emission(face.finish(), heat);
            ModelPart.Polygon match = null;
            for (var poly : cube.polygons) {
                var n = poly.normal();
                if (n.x() * normal.getStepX() + n.y() * normal.getStepY() + n.z() * normal.getStepZ() > .9) {
                    match = poly;
                    break;
                }
            }
            if (match == null) continue;
            var uv = match.vertices();
            var a = normalized(uv[0], cube);
            var s = normalized(uv[1], cube).subtract(a);
            var t = normalized(uv[3], cube).subtract(a);
            for (var p : face.vertices()) {
                var d = p.subtract(a);
                double u = d.dot(s) / s.lengthSqr(), v = d.dot(t) / t.lengthSqr();
                var pos = unit ? p : new Vec3(cube.minX + p.x * (cube.maxX - cube.minX),
                        cube.minY + p.y * (cube.maxY - cube.minY), cube.minZ + p.z * (cube.maxZ - cube.minZ)).scale(1 / 16.);
                var world = origin.add(new Vec3(pose.pose().transformPosition(pos.toVector3f())));
                var sample = lighting.moving(world, worldNormal, VoxelLighting.local(grid, p, normal)).emitting(emission);
                buffer.addVertex(pose, (float) pos.x, (float) pos.y, (float) pos.z).setColor(sample.color(tint))
                        .setUv((float) (uv[0].u() + u * (uv[1].u() - uv[0].u()) + v * (uv[3].u() - uv[0].u())),
                                (float) (uv[0].v() + u * (uv[1].v() - uv[0].v()) + v * (uv[3].v() - uv[0].v())))
                        .setOverlay(overlay).setLight(sample.light())
                        .setNormal(pose, normal.getStepX(), normal.getStepY(), normal.getStepZ());
            }
        }
    }

    private static Vec3 normalized(ModelPart.Vertex v, ModelPart.Cube cube) {
        return new Vec3((v.x() - cube.minX) / (cube.maxX - cube.minX), (v.y() - cube.minY) / (cube.maxY - cube.minY),
                (v.z() - cube.minZ) / (cube.maxZ - cube.minZ));
    }

    private record Wound(MaterialGrid grid, Vec3 origin) {
    }
}
