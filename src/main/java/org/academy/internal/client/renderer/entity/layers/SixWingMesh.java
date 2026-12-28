package org.academy.internal.client.renderer.entity.layers;

import com.geckolib.cache.model.BakedGeoModel;
import com.geckolib.cache.model.GeoBone;
import com.geckolib.cache.model.GeoVertex;
import com.geckolib.cache.model.cuboid.CuboidGeoBone;
import com.geckolib.cache.model.cuboid.GeoCube;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import org.academy.internal.client.animation.ArticulatedLimbDeformer;
import org.academy.internal.client.animation.MotionCurves;
import org.academy.internal.client.animation.SixWingMotion;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/** Bakes the atlas quads once per Gecko resource reload. Both sides share one immutable bind mesh. */
final class SixWingMesh {
    private record Joint(GeoBone bone, int parent, int channel, int side, @Nullable Vector3f mountOffset,
                         Matrix4f bind, Matrix4f inverseBind) {}
    private record Vertex(Vector3f pos, Vector3f normal, float u, float v, int owner, int other, float weight) {}
    private final List<Joint> joints = new ArrayList<>();
    private final List<Vertex> vertices = new ArrayList<>();

    SixWingMesh(BakedGeoModel model) {
        GeoBone root = model.boneLookup().get().get("all");
        if (root == null) return;
        gather(root, -1);
        for (int i = 0; i < joints.size(); i++) {
            if (joints.get(i).bone instanceof CuboidGeoBone part) {
                for (GeoCube cube : part.cubes) bake(i, cube);
            }
        }
    }

    private void gather(GeoBone bone, int parent) {
        String name = bone.name();
        int channel = -1;
        if (name.matches("(Left|Right)wings[1-3][ABC]")) {
            channel = (name.charAt(name.length()-2)-'1')*3 + name.charAt(name.length()-1)-'A';
        }
        Matrix4f matrix = parent < 0 ? new Matrix4f() : new Matrix4f(joints.get(parent).bind);
        rotate(matrix, bone, 0, 0, 0);
        int index = joints.size();
        Vector3f mountOffset = null;
        if (channel >= 0 && channel % 3 == 0) {
            // Measure A after the numbered bone's authored rotation, then express the correction in its parent frame.
            var root = matrix.transformPosition(new Vector3f(bone.pivotX(), bone.pivotY(), bone.pivotZ()).div(16));
            float height = switch (channel / 3) {
                case 1 -> 8;
                case 2 -> 4;
                default -> 6;
            };
            var target = new Vector3f(Math.copySign(1f, root.x), height, 0).div(16);
            mountOffset = joints.get(parent).inverseBind.transformDirection(target.sub(root));
        }
        joints.add(new Joint(bone, parent, channel, name.startsWith("Left") ? -1 : 1, mountOffset,
                matrix, new Matrix4f(matrix).invert()));
        for (GeoBone child : bone.children()) gather(child, index);
    }

    private static void rotate(Matrix4f m, GeoBone b, float sweep, float elevation, float twist) {
        float x = b.pivotX()/16, y = b.pivotY()/16, z = b.pivotZ()/16;
        m.translate(x,y,z).rotateZYX(b.baseRotZ()+elevation, b.baseRotY()+sweep, b.baseRotX()+twist)
                .translate(-x,-y,-z);
    }

    private void bake(int index, GeoCube cube) {
        Joint joint = joints.get(index);
        float px = (float)cube.pivot().x/16, py = (float)cube.pivot().y/16, pz = (float)cube.pivot().z/16;
        var local = new Matrix4f().translate(px,py,pz)
                .rotateZYX((float)cube.rotation().z,(float)cube.rotation().y,(float)cube.rotation().x)
                .translate(-px,-py,-pz);
        boolean feather = cube.size().z == 0 && joint.channel >= 0;
        for (var quad : cube.quads()) {
            if (quad == null || feather && quad.normalZ() == 0) continue;
            GeoVertex[] v = quad.vertices();
            Vector3f normal = new Matrix4f(joint.bind).mul(local).transformDirection(quad.normalVec()).normalize();
            if (!feather) {
                for (GeoVertex point : v) vertex(index, local, normal, point, false);
                continue;
            }
            int start = Math.abs(v[1].posX()-v[0].posX()) > .001f ? 0 : 1;
            var a = v[start];
            var b = v[(start+1)%4];
            var c = v[(start+2)%4];
            var d = v[(start+3)%4];
            var cuts = new TreeSet<Float>();
            for (float t : ArticulatedLimbDeformer.RING_T) cuts.add(t);
            float xa = a.posX(), dx = b.posX()-xa;
            for (int adjacent : new int[]{index, index+1}) {
                if (adjacent >= joints.size()) continue;
                Joint hinge = joints.get(adjacent);
                if (hinge.channel < 0 || hinge.channel%3 == 0) continue;
                for (float offset : new float[]{-1.5f, 0, 1.5f}) {
                    float t = ((hinge.bone.pivotX()+offset)/16-xa)/dx;
                    if (t > 0 && t < 1) cuts.add(t);
                }
            }
            float previous = 0;
            for (float t : cuts.tailSet(0f, false)) {
                vertex(index,local,normal,lerp(a,b,previous),true);
                vertex(index,local,normal,lerp(a,b,t),true);
                vertex(index,local,normal,lerp(d,c,t),true);
                vertex(index,local,normal,lerp(d,c,previous),true);
                previous = t;
            }
        }
    }

    private static GeoVertex lerp(GeoVertex a, GeoVertex b, float t) {
        return new GeoVertex(Mth.lerp(t,a.posX(),b.posX()), Mth.lerp(t,a.posY(),b.posY()),
                Mth.lerp(t,a.posZ(),b.posZ()), Mth.lerp(t,a.texU(),b.texU()), Mth.lerp(t,a.texV(),b.texV()));
    }

    private void vertex(int index, Matrix4f local, Vector3f normal, GeoVertex v, boolean feather) {
        var p = local.transformPosition(new Vector3f(v.posX(),v.posY(),v.posZ()));
        Joint joint = joints.get(index);
        int other = index;
        float weight = 0;
        if (feather) {
            for (int next : new int[]{index-1,index+1}) {
                if (next < 0 || next >= joints.size()) continue;
                Joint neighbor = joints.get(next);
                if (neighbor.channel < 0 || neighbor.channel/3 != joint.channel/3 || neighbor.side != joint.side) continue;
                float hinge = next > index ? neighbor.bone.pivotX() : joint.bone.pivotX();
                float proximity = 1 - Math.abs(p.x*16-hinge)/1.5f;
                if (proximity > 0) {
                    other = next;
                    weight = .5f * MotionCurves.smoothStep(proximity);
                }
            }
        }
        vertices.add(new Vertex(joint.bind.transformPosition(p), normal, v.texU(), v.texV(), index, other, weight));
    }

    void render(SixWingMotion.Frame frame, PoseStack.Pose pose, VertexConsumer buffer, int light, int color) {
        Matrix4f[] animated = new Matrix4f[joints.size()], skin = new Matrix4f[joints.size()];
        for (int i=0; i<joints.size(); i++) {
            Joint j = joints.get(i);
            animated[i] = j.parent < 0 ? new Matrix4f() : new Matrix4f(animated[j.parent]);
            if (j.mountOffset != null) animated[i].translate(j.mountOffset);
            float sign = j.side*Mth.DEG_TO_RAD;
            rotate(animated[i],j.bone,j.channel < 0 ? 0 : -sign*frame.sweep()[j.channel],
                    j.channel < 0 ? 0 : sign*frame.elevation()[j.channel],
                    j.channel < 0 ? 0 : frame.twist()[j.channel]*Mth.DEG_TO_RAD);
            skin[i] = new Matrix4f(animated[i]).mul(j.inverseBind);
        }
        var p = new Vector3f();
        var n = new Vector3f();
        var tmp = new Vector3f();
        for (Vertex v : vertices) {
            skin[v.owner].transformPosition(v.pos,p);
            skin[v.owner].transformDirection(v.normal,n);
            if (v.weight > 0) {
                p.lerp(skin[v.other].transformPosition(v.pos,tmp),v.weight);
                n.lerp(skin[v.other].transformDirection(v.normal,tmp),v.weight).normalize();
            }
            pose.pose().transformPosition(p);
            pose.transformNormal(n.x,n.y,n.z,tmp);
            buffer.addVertex(p.x,p.y,p.z,color,v.u,v.v,OverlayTexture.NO_OVERLAY,light,tmp.x,tmp.y,tmp.z);
        }
    }
}
