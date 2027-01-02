package org.academy.internal.client.render.erosion;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.storage.loot.parameters.LootContextParam;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.internal.client.animation.EntityRenderContext;
import org.academy.internal.client.render.entitycut.CutVertexCapture;
import org.academy.internal.common.erosion.ErosionFragment;
import org.academy.internal.common.erosion.ZombieErosion.Part;
import org.jspecify.annotations.Nullable;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.WeakHashMap;

public final class ErodedZombieModel {
    public static final LootContextParam<Map<Part, MaterialGrid>> WOUNDS = new LootContextParam<>(AcademyCraft.academy("erosion"));
    private static final Map<ModelPart.Cube, Wound> GRIDS = new WeakHashMap<>();
    private static final Map<Part, ModelPart.Cube> SKIN = new EnumMap<>(Part.class);

    private ErodedZombieModel() {}
    private record Wound(MaterialGrid grid, Vec3 origin) {
    }

    public static void apply(HumanoidModel<?> model, Map<Part, MaterialGrid> wounds, Zombie zombie) {
        if (wounds.isEmpty() && GRIDS.isEmpty()) return;
        var state = EntityRenderContext.current(zombie);
        var origin = state == null ? zombie.position() : new Vec3(state.x, state.y, state.z);
        set(model.body, wounds.get(Part.BODY), origin);
        set(model.head, wounds.get(Part.HEAD), origin);
        set(model.hat, wounds.get(Part.HEAD), origin);
        set(model.leftArm, wounds.get(Part.LEFT_ARM), origin);
        set(model.rightArm, wounds.get(Part.RIGHT_ARM), origin);
        set(model.leftLeg, wounds.get(Part.LEFT_LEG), origin);
        set(model.rightLeg, wounds.get(Part.RIGHT_LEG), origin);
    }

    private static void set(ModelPart part, @Nullable MaterialGrid grid, Vec3 origin) {
        for (var cube : part.cubes) {
            if (grid == null) GRIDS.remove(cube);
            else GRIDS.put(cube, new Wound(grid, origin));
        }
    }

    public static boolean replace(ModelPart.Cube cube, PoseStack.Pose pose, VertexConsumer buffer, int overlay, int color) {
        if (GRIDS.isEmpty()) return false;
        var wound = GRIDS.get(cube);
        if (wound == null) return false;
        var origin = buffer instanceof CutVertexCapture ? wound.origin
                : Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        var lighting = VoxelLighting.current();
        draw(wound.grid, cube, pose, buffer, (point, normal) -> {
            var world = origin.add(new Vec3(pose.pose().transformPosition(modelPosition(cube, point).toVector3f())));
            var worldNormal = new Vec3(pose.normal().transform(normal.toVector3f())).normalize();
            return lighting.moving(world, worldNormal, VoxelLighting.local(wound.grid, point, Direction.getNearest(normal)));
        }, overlay, color, false);
        return true;
    }

    private static Vec3 modelPosition(ModelPart.Cube cube, Vec3 p) {
        return new Vec3(cube.minX + p.x * (cube.maxX - cube.minX), cube.minY + p.y * (cube.maxY - cube.minY),
                cube.minZ + p.z * (cube.maxZ - cube.minZ)).scale(1 / 16.);
    }

    static void fragment(Part part, ErosionFragment.Piece piece, PoseStack.Pose pose, VertexConsumer buffer,
                         VoxelLighting lighting, Vec3 origin) {
        var cube = SKIN.computeIfAbsent(part, p -> {
            boolean arm = p == Part.LEFT_ARM || p == Part.RIGHT_ARM;
            int w = p == Part.HEAD || p == Part.BODY ? 8 : 4;
            return new ModelPart.Cube(arm ? 40 : p == Part.BODY ? 16 : 0, p == Part.HEAD ? 0 : 16,
                    0,0,0,w,p == Part.HEAD ? 8 : 12,p == Part.HEAD ? 8 : 4,0,0,0,
                    p == Part.LEFT_ARM || p == Part.LEFT_LEG, 64,64, EnumSet.allOf(Direction.class));
        });
        draw(piece.grid(), cube, pose, buffer, (point, normal) -> lighting.piece(origin, piece, point, normal),
                OverlayTexture.NO_OVERLAY, -1, true);
    }

    private static void draw(MaterialGrid grid, ModelPart.Cube cube, PoseStack.Pose pose, VertexConsumer buffer,
                             java.util.function.BiFunction<Vec3, Vec3, VoxelLighting.Sample> lighting,
                             int overlay, int color, boolean unit) {
        double now = ThermalFinish.time();
        for (var face : VoxelFaces.of(grid, MaterialGrid.FULL)) {
            float heat = VoxelFaces.temperature(grid.heat(), face, now);
            var normal = face.normal();
            ModelPart.Polygon match = null;
            for (var poly : cube.polygons) {
                var n = poly.normal;
                if (n.x()*normal.getStepX()+n.y()*normal.getStepY()+n.z()*normal.getStepZ() > .9) { match = poly; break; }
            }
            if (match == null) continue;
            var uv = match.vertices;
            var a = normalized(uv[0], cube);
            var s = normalized(uv[1], cube).subtract(a);
            var t = normalized(uv[3], cube).subtract(a);
            for (var p : face.vertices()) {
                var d = p.subtract(a);
                double u = d.dot(s)/s.lengthSqr(), v = d.dot(t)/t.lengthSqr();
                var pos = unit ? p : modelPosition(cube, p);
                var sample = lighting.apply(p, Vec3.atLowerCornerOf(normal.getNormal()))
                        .emitting(ThermalFinish.emission(face.finish(), heat));
                buffer.addVertex(pose,(float)pos.x,(float)pos.y,(float)pos.z)
                        .setColor(sample.color(ThermalFinish.tint(face.finish(), color, heat)))
                        .setUv((float)(uv[0].u+u*(uv[1].u-uv[0].u)+v*(uv[3].u-uv[0].u)),
                                (float)(uv[0].v+u*(uv[1].v-uv[0].v)+v*(uv[3].v-uv[0].v)))
                        .setOverlay(overlay).setLight(sample.light())
                        .setNormal(pose,normal.getStepX(),normal.getStepY(),normal.getStepZ());
            }
        }
    }
    private static Vec3 normalized(ModelPart.Vertex v, ModelPart.Cube cube) {
        return new Vec3((v.pos.x()-cube.minX)/(cube.maxX-cube.minX), (v.pos.y()-cube.minY)/(cube.maxY-cube.minY),
                (v.pos.z()-cube.minZ)/(cube.maxZ-cube.minZ));
    }
}
