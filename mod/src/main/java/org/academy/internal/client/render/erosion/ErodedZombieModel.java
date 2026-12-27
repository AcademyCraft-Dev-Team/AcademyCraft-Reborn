package org.academy.internal.client.render.erosion;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.world.level.storage.loot.parameters.LootContextParam;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.internal.common.erosion.ZombieErosion.Part;
import org.jspecify.annotations.Nullable;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.WeakHashMap;

public final class ErodedZombieModel {
    public static final LootContextParam<Map<Part, MaterialGrid>> WOUNDS = new LootContextParam<>(AcademyCraft.academy("erosion"));
    private static final Map<ModelPart.Cube, MaterialGrid> GRIDS = new WeakHashMap<>();
    private static final Map<Part, ModelPart.Cube> SKIN = new EnumMap<>(Part.class);

    private ErodedZombieModel() {}
    public static void apply(HumanoidModel<?> model, Map<Part,MaterialGrid> wounds) {
        set(model.body, wounds.get(Part.BODY));
        set(model.head, wounds.get(Part.HEAD));
        set(model.hat, wounds.get(Part.HEAD));
        set(model.leftArm, wounds.get(Part.LEFT_ARM));
        set(model.rightArm, wounds.get(Part.RIGHT_ARM));
        set(model.leftLeg, wounds.get(Part.LEFT_LEG));
        set(model.rightLeg, wounds.get(Part.RIGHT_LEG));
    }
    private static void set(ModelPart part, @Nullable MaterialGrid grid) {
        for (var cube : part.cubes) {
            if (grid == null) GRIDS.remove(cube); else GRIDS.put(cube, grid);
        }
    }
    public static boolean replace(ModelPart.Cube cube, PoseStack.Pose pose, VertexConsumer buffer, int light, int overlay, int color) {
        if (GRIDS.isEmpty()) return false;
        var grid = GRIDS.get(cube);
        if (grid == null) return false;
        draw(grid, cube, pose, buffer, light, overlay, color, false);
        return true;
    }
    public static void fragment(Part part, MaterialGrid grid, PoseStack.Pose pose, VertexConsumer buffer, int light) {
        var cube = SKIN.computeIfAbsent(part, p -> {
            boolean arm = p == Part.LEFT_ARM || p == Part.RIGHT_ARM;
            int w = p == Part.HEAD || p == Part.BODY ? 8 : 4;
            return new ModelPart.Cube(arm ? 40 : p == Part.BODY ? 16 : 0, p == Part.HEAD ? 0 : 16,
                    0,0,0,w,p == Part.HEAD ? 8 : 12,p == Part.HEAD ? 8 : 4,0,0,0,
                    p == Part.LEFT_ARM || p == Part.LEFT_LEG, 64,64, EnumSet.allOf(Direction.class));
        });
        draw(grid, cube, pose, buffer, light, OverlayTexture.NO_OVERLAY, -1, true);
    }

    private static void draw(MaterialGrid grid, ModelPart.Cube cube, PoseStack.Pose pose, VertexConsumer buffer,
                             int light, int overlay, int color, boolean unit) {
        double now = ThermalFinish.time();
        for (var face : grid.thermalFaces(MaterialGrid.FULL)) {
            float heat = grid.heat().at(face.a().lerp(face.c(), .5), now);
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
                var pos = unit ? p : new Vec3(cube.minX + p.x*(cube.maxX-cube.minX),
                        cube.minY+p.y*(cube.maxY-cube.minY), cube.minZ+p.z*(cube.maxZ-cube.minZ)).scale(1/16.);
                buffer.addVertex(pose,(float)pos.x,(float)pos.y,(float)pos.z).setColor(ThermalFinish.tint(face.finish(), color, heat))
                        .setUv((float)(uv[0].u+u*(uv[1].u-uv[0].u)+v*(uv[3].u-uv[0].u)),
                                (float)(uv[0].v+u*(uv[1].v-uv[0].v)+v*(uv[3].v-uv[0].v)))
                        .setOverlay(overlay).setLight(ThermalFinish.light(face.finish(), light, heat))
                        .setNormal(pose,normal.getStepX(),normal.getStepY(),normal.getStepZ());
            }
        }
    }
    private static Vec3 normalized(ModelPart.Vertex v, ModelPart.Cube cube) {
        return new Vec3((v.pos.x()-cube.minX)/(cube.maxX-cube.minX), (v.pos.y()-cube.minY)/(cube.maxY-cube.minY),
                (v.pos.z()-cube.minZ)/(cube.maxZ-cube.minZ));
    }
}
