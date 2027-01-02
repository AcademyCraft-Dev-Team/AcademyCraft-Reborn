package org.academy.internal.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.api.client.render.Render;
import org.academy.api.client.render.cut.CutTriangle;
import org.academy.api.client.render.entitycut.EntityVisualSnapshot;
import org.academy.api.client.render.entitycut.EntityVisualSnapshots;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.internal.client.render.erosion.BlockDebrisVisual;
import org.academy.internal.client.render.erosion.VoxelLighting;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.erosion.BeamErosion;
import org.academy.internal.common.network.BeamMeltPacket;
import org.academy.internal.common.network.BlockDebrisPacket;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.api.common.network.annotation.SubscribePacket;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

@EventBusSubscriber(Dist.CLIENT)
public final class BeamMeltClient {
    private static final Identifier LIP = AcademyCraft.academy("textures/ability/meltdowner/beam_melt_lip.png");
    private static final Identifier DROPS = AcademyCraft.academy("vfxgraph/beam_melt_drops");
    private static final Identifier SCAR = AcademyCraft.academy("textures/ability/meltdowner/beam_melt_scar.png");
    private static final LinkedHashMap<BlockPos, Hole> holes = new LinkedHashMap<>();
    private static final LinkedHashMap<Integer, Wound> wounds = new LinkedHashMap<>();
    private static final LinkedHashMap<BlockPos, Contact> contacts = new LinkedHashMap<>();
    private static final VoxelLighting.Sample GLOW = new VoxelLighting.Sample(0xf000f0, 1);
    private static @Nullable ClientLevel scene;
    private static long dropTick;
    private static int dropsThisTick;
    private static int poseCursor;

    public static void init() {
        MisakaNetworkClient.NETWORK_MANAGER.register(BeamMeltClient.class);
    }

    private static void updateScene() {
        var level = Minecraft.getInstance().level;
        if (scene != level) {
            holes.clear();
            wounds.clear();
            contacts.clear();
            BeamFracture.clear();
            BlockDebrisVisual.clear();
            scene = level;
        }
    }

    @SubscribePacket
    public static void debris(BlockDebrisPacket packet) {
        updateScene();
        if (scene != null && scene.dimension().identifier().equals(packet.dimension))
            BlockDebrisVisual.add(scene, packet);
    }

    @SubscribePacket
    public static void handle(BeamMeltPacket packet) {
        updateScene();
        if (scene == null || !scene.dimension().identifier().equals(packet.dimension)) return;
        var now = scene.getGameTime();
        if (packet.entityId == BeamMeltPacket.SURFACE_CONTACT && packet.cells.size() == 1) {
            var pos = packet.cells.getFirst();
            if (!BeamErosion.hasMaterialModel(scene.getBlockState(pos))) return;
            if (contacts.size() >= 32) contacts.pollFirstEntry();
            contacts.put(pos, new Contact(scene.getBlockState(pos), packet.contact, packet.direction, now));
        } else if (packet.entityId == BeamMeltPacket.OPENED_CELLS) {
            var mc = Minecraft.getInstance();
            boolean reduced = Runtime.getRuntime().availableProcessors() <= 4
                    || mc.options.particles().get() == ParticleStatus.MINIMAL;
            for (var cell : packet.cells) {
                if (reduced && (mc.player == null || mc.player.distanceToSqr(Vec3.atCenterOf(cell)) > 16 * 16))
                    continue;
                if (holes.size() >= (reduced ? 12 : 96)) holes.pollFirstEntry();
                holes.put(cell, new Hole(now, packet.direction));
            }
        } else if (scene.getEntity(packet.entityId) instanceof LivingEntity entity) {
            var old = wounds.get(packet.entityId);
            if (old != null && now - old.born < 3) return;
            var entry = entity.position().add(packet.contact);
            drop(entry, now);
            if (hasPhysicalWound(entity)) return;
            EntityVisualSnapshots.capture(entity, 1).ifPresent(snap -> {
                var patch = BeamMeltPatch.select(snap, entry.subtract(snap.origin()), packet.direction);
                if (patch.faces().isEmpty()) return;
                BeamFracture.peelEntity(scene, snap, patch, packet.direction);
                if (wounds.size() >= 12) wounds.pollFirstEntry();
                wounds.put(entity.getId(), new Wound(entity, now, patch, snap));
            });
        }
    }

    private static boolean hasPhysicalWound(LivingEntity living) {
        return living.hasData(AttachmentTypes.ZOMBIE_EROSION)
                || living.hasData(AttachmentTypes.LIVING_EROSION);
    }

    private static void drop(Vec3 position, long now) {
        if (dropTick != now) {
            dropTick = now;
            dropsThisTick = 0;
        }
        if (dropsThisTick++ >= 5) return;
        var effect = VfxGraphManager.INSTANCE.spawn(DROPS, position.toVector3f());
        effect.setGameTimeLifetimeSeconds(.55f);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post ignored) {
        updateScene();
        if (scene == null || Minecraft.getInstance().isPaused()) return;
        long now = scene.getGameTime();
        BlockDebrisVisual.tick(now);
        contacts.values().removeIf(c -> now - c.born >= 76);
        holes.entrySet().removeIf(e -> now - e.getValue().born >= 76);
        BeamFracture.step(scene);
        for (var entry : holes.entrySet()) {
            var hole = entry.getValue();
            var cell = entry.getKey();
            if (now - hole.born <= 3 && scene.getBlockState(cell).isAir()) rebuild(scene, cell, hole);
        }
        wounds.values().removeIf(w -> now - w.born >= 32 || w.entity.isRemoved() || hasPhysicalWound(w.entity));
        if (!wounds.isEmpty()) {
            var active = List.copyOf(wounds.values());
            for (int i = 0; i < Math.min(3, active.size()); i++) {
                poseCursor = Math.floorMod(poseCursor, active.size());
                var w = active.get(poseCursor++);
                EntityVisualSnapshots.capture(w.entity, 1).ifPresent(snapshot -> w.posed = snapshot);
            }
        }
    }

    private static Vec3 unit(Direction dir) {
        return new Vec3(dir.getStepX(), dir.getStepY(), dir.getStepZ());
    }

    public static List<BakedQuad> supportFaces(ClientLevel level, BlockPos pos, BlockState state, Direction normal) {
        if (!BeamErosion.hasMaterialModel(state)) return List.of();
        var model = Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(state);
        var parts = new ArrayList<BlockStateModelPart>();
        model.collectParts(level, pos, state, RandomSource.create(state.getSeed(pos)), parts);
        var faces = new ArrayList<BakedQuad>();
        for (var part : parts) {
            for (var group : List.of(part.getQuads(normal), part.getQuads(null))) {
                for (var quad : group) {
                    if (quad.direction() != normal || quad.materialInfo().layer() != ChunkSectionLayer.SOLID) continue;
                    var axis = normal.getAxis().ordinal();
                    float plane = normal.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
                    if (Math.abs(quad.position0().get(axis) - plane) < 1e-5 && Math.abs(quad.position2().get(axis) - plane) < 1e-5)
                        faces.add(quad);
                }
            }
        }
        return faces;
    }

    private static void rebuild(ClientLevel level, BlockPos cell, Hole hole) {
        hole.strips.clear();
        hole.ridges.clear();
        for (var inward : Direction.values()) {
            var support = cell.relative(inward);
            var state = level.getBlockState(support);
            if (state.isAir()) continue;
            var n = unit(inward.getOpposite());
            for (var quad : supportFaces(level, support, state, inward.getOpposite())) {
                var box = new AABB(new Vec3(quad.position0()), new Vec3(quad.position2()));
                var face = box.getCenter().add(Vec3.atLowerCornerOf(support)).add(n.scale(.003));
                for (var side : Direction.values()) {
                    var t = unit(side);
                    if (side.getAxis() == inward.getAxis() || Math.abs(t.dot(hole.direction)) < .32) continue;
                    double edgePlane = side.getAxisDirection() == Direction.AxisDirection.POSITIVE
                            ? box.max(side.getAxis()) : 1 - box.min(side.getAxis());
                    if (edgePlane < .99999 || !level.getBlockState(support.relative(side)).isAir()) continue;
                    var along = n.cross(t);
                    var edge = face.add(t.scale(extent(box, t) * .5));
                    var half = along.scale(extent(box, along) * .5);
                    var a = edge.subtract(half);
                    var b = edge.add(half);
                    hole.strips.add(new Strip(support, state, a, b, t.scale(-Math.min(.22, extent(box, t))), n));
                    var roll = t.scale(.003).subtract(n.scale(.003));
                    boolean shed = !hole.peeled && t.dot(hole.direction) < 0;
                    BeamFracture.buildLip(level, support, state, quad, a.add(roll), b.add(roll),
                            t, n, t.dot(hole.direction) > 0, hole.ridges, shed);
                    if (shed) hole.peeled = true;
                    if (!hole.dripped && inward == Direction.UP && t.dot(hole.direction) < 0) {
                        drop(edge.add(0, -.04, 0), level.getGameTime());
                        hole.dripped = true;
                    }
                }
            }
        }
    }

    private static double extent(AABB box, Vec3 axis) {
        return Math.abs(axis.x) * box.getXsize() + Math.abs(axis.y) * box.getYsize() + Math.abs(axis.z) * box.getZsize();
    }

    @SubscribeEvent
    public static void render(LevelRenderEvent event) {
        if (scene == null || scene != Minecraft.getInstance().level) return;
        var camera = event.getCameraPosition();
        var time = scene.getGameTime() + event.getPartialTick();
        var material = RenderTypes.entityTranslucent(LIP);
        var scar = RenderTypes.entityTranslucent(SCAR);
        BlockDebrisVisual.draw(event, time);
        if (holes.isEmpty() && wounds.isEmpty() && contacts.isEmpty() && BeamFracture.isEmpty()) return;
        var lighting = VoxelLighting.current();
        BeamFracture.draw(event, time, lighting);
        for (var entry : contacts.entrySet()) {
            var c = entry.getValue();
            if (scene.getBlockState(entry.getKey()) != c.state || c.state.isAir()) continue;
            var right = (Math.abs(c.normal.y) < .8 ? new Vec3(0, 1, 0) : new Vec3(0, 0, 1)).cross(c.normal).scale(.21);
            var up = c.normal.cross(right).scale(.86);
            var p = c.point.subtract(camera).add(c.normal.scale(.005));
            var age = time - c.born;
            int soot = (int) (255 * Math.clamp((76 - age) / 22, 0, 1)) << 24 | 0xffffff;
            var contactLight = lighting.moving(c.point, c.normal);
            event.submitPoseGeometry(scar, (pose, buffer) -> decal(buffer, pose, p, right, up, soot, c.normal, contactLight));
            if (age < 5) event.submitPoseGeometry(material, (pose, buffer) -> decal(buffer, pose,
                    p.add(c.normal.scale(.002)), right.scale(.55), up.scale(.6), tint(age / 5), c.normal, GLOW));
        }
        for (var entry : holes.entrySet()) {
            var hole = entry.getValue();
            if (hole.strips.isEmpty() || !scene.getBlockState(entry.getKey()).isAir()) continue;
            int tint = tint((time - hole.born) / 30);
            int fade = (int) (255 * Math.clamp((76 - time + hole.born) / 18, 0, 1)) << 24;
            var ridges = hole.ridges.stream().filter(r -> scene.getBlockState(r.support()) == r.state()).toList();
            event.submitPoseGeometry(RenderTypes.entityTranslucent(Sheets.BLOCKS_MAPPER.sheet()), (pose, buffer) -> {
                for (var r : ridges) {
                    var n = r.rootB().subtract(r.rootA()).cross(r.crestA().subtract(r.rootA())).normalize();
                    var deepNormal = r.deepA().subtract(r.crestA()).cross(r.crestB().subtract(r.crestA())).normalize();
                    ridgeQuad(lighting, buffer, pose, camera, r.rootA(), r.rootB(), r.crestB(), r.crestA(),
                            r.rootUvA(), r.rootUvB(), r.crestUvB(), r.crestUvA(), fade | 0xbba998, n);
                    ridgeQuad(lighting, buffer, pose, camera, r.crestA(), r.crestB(), r.deepB(), r.deepA(),
                            r.crestUvA(), r.crestUvB(), r.deepUvB(), r.deepUvA(), fade | 0x66443b, deepNormal);
                }
            });
            if (time - hole.born >= 30) continue;
            var visible = hole.strips.stream().filter(s -> scene.getBlockState(s.support) == s.state).toList();
            event.submitPoseGeometry(material, (pose, buffer) -> {
                for (var s : visible) {
                    var a = s.a.subtract(camera);
                    var b = s.b.subtract(camera);
                    vertex(buffer, pose, a, 0, 1, tint, s.normal);
                    vertex(buffer, pose, b, 1, 1, tint, s.normal);
                    vertex(buffer, pose, b.add(s.width), 1, 0, tint, s.normal);
                    vertex(buffer, pose, a.add(s.width), 0, 0, tint, s.normal);
                }
                for (var r : ridges) {
                    var a = r.crestA().subtract(camera);
                    var b = r.crestB().subtract(camera);
                    var c = r.rootB().subtract(camera);
                    var d = r.rootA().subtract(camera);
                    var normal = b.subtract(a).cross(a.subtract(d)).normalize();
                    var lift = normal.scale(.005);
                    vertex(buffer, pose, a.add(lift), 0, 1, tint, normal);
                    vertex(buffer, pose, b.add(lift), 1, 1, tint, normal);
                    vertex(buffer, pose, c.add(lift), 1, 0, tint, normal);
                    vertex(buffer, pose, d.add(lift), 0, 0, tint, normal);
                }
            });
            double heat = Math.clamp(1 - (time - hole.born) / 30, 0, 1);
            event.submitPoseGeometry(Render.RenderTypes.POS_COLOR_QUADS_NO_DEPTH_WRITE,
                    (pose, buffer) -> {
                        for (var r : ridges) {
                            var a = r.crestA().subtract(camera);
                            var b = r.crestB().subtract(camera);
                            var edge = b.subtract(a);
                            var back = r.rootA().subtract(r.crestA()).add(r.rootB().subtract(r.crestB())).normalize();
                            var lift = back.cross(edge).normalize().scale(.008);
                            var width = back.scale(.013 + .017 * heat);
                            int inner = (int) (240 * heat) << 24 | 0xff0000 | (int) (35 + 181 * heat * heat) << 8 | (int) (72 * heat * heat);
                            int outer = (int) (132 * heat) << 24 | 0x94290e;
                            colorVertex(buffer, pose, a.add(lift), inner);
                            colorVertex(buffer, pose, b.add(lift), inner);
                            colorVertex(buffer, pose, b.add(lift).add(width), outer);
                            colorVertex(buffer, pose, a.add(lift).add(width), outer);
                        }
                    });
        }
        for (var w : wounds.values()) {
            float age = (time - w.born);
            var posed = w.posed;
            var pos = w.entity.getPosition(event.getPartialTick()).subtract(camera);
            for (var face : w.patch.faces()) {
                if (face.index() >= posed.mesh().triangles().size()) continue;
                var tri = posed.mesh().triangles().get(face.index());
                if (!face.matches(tri)) continue;
                int soot = (int) (235 * Math.clamp((32 - age) / 14, 0, 1)) << 24 | 0xffffff;
                var scarLight = lighting.moving(pos.add(camera).add(tri.a().position()), tri.a().normal());
                event.submitPoseGeometry(scar, (pose, buffer) -> polygon(face, tri, pos, soot, .006, pose, buffer, scarLight));
                if (age < 16) event.submitPoseGeometry(material, (pose, buffer) ->
                        polygon(face, tri, pos, tint(age / 16), .01, pose, buffer, GLOW));
            }
        }
    }

    private static void polygon(BeamMeltPatch.Face face, CutTriangle tri, Vec3 offset, int tint,
                                double lift, PoseStack.Pose pose, VertexConsumer buffer, VoxelLighting.Sample light) {
        var points = face.polygon();
        for (int i = 2; i < points.size(); i++) {
            for (int j = 0; j < 4; j++) {
                var p = points.get(j == 0 ? 0 : j == 1 ? i - 1 : i);
                var sampled = p.sample(tri);
                var n = sampled.normal();
                var xyz = p.at(tri).add(offset).add(n.scale(lift));
                vertex(buffer, pose, xyz, (float) p.u(), 1 - (float) p.v(), tint, n, light);
            }
        }
    }

    private static int tint(double age) {
        float cool = (float) Math.clamp(age, 0, 1);
        return (int) (255 * (1 - cool * cool)) << 24 | 255 << 16 | (int) (255 * (1 - .83 * cool)) << 8 | (int) (255 * (1 - cool));
    }

    private static void decal(VertexConsumer buffer, PoseStack.Pose pose, Vec3 p, Vec3 right, Vec3 up, int tint,
                              Vec3 n, VoxelLighting.Sample light) {
        vertex(buffer, pose, p.subtract(right).subtract(up), 0, 1, tint, n, light);
        vertex(buffer, pose, p.add(right).subtract(up), 1, 1, tint, n, light);
        vertex(buffer, pose, p.add(right).add(up), 1, 0, tint, n, light);
        vertex(buffer, pose, p.subtract(right).add(up), 0, 0, tint, n, light);
    }

    private static void ridgeQuad(VoxelLighting lighting, VertexConsumer buffer, PoseStack.Pose pose, Vec3 camera, Vec3 a, Vec3 b,
                                  Vec3 c, Vec3 d, long uvA, long uvB, long uvC, long uvD, int color, Vec3 n) {
        ridgeVertex(lighting, buffer, pose, camera, a, uvA, color, n);
        ridgeVertex(lighting, buffer, pose, camera, b, uvB, color, n);
        ridgeVertex(lighting, buffer, pose, camera, c, uvC, color, n);
        ridgeVertex(lighting, buffer, pose, camera, d, uvD, color, n);
    }

    private static void ridgeVertex(VoxelLighting lighting, VertexConsumer buffer, PoseStack.Pose pose, Vec3 camera,
                                    Vec3 world, long uv, int color, Vec3 normal) {
        vertex(buffer, pose, world.subtract(camera), UVPair.unpackU(uv), UVPair.unpackV(uv),
                color, normal, lighting.moving(world, normal));
    }

    private static void colorVertex(VertexConsumer buffer, PoseStack.Pose pose, Vec3 p, int color) {
        buffer.addVertex(pose, (float) p.x, (float) p.y, (float) p.z).setColor(color);
    }

    private static void vertex(VertexConsumer buffer, PoseStack.Pose pose, Vec3 p, float u, float v, int tint, Vec3 n) {
        vertex(buffer, pose, p, u, v, tint, n, GLOW);
    }

    private static void vertex(VertexConsumer buffer, PoseStack.Pose pose, Vec3 p, float u, float v, int tint,
                               Vec3 n, VoxelLighting.Sample light) {
        buffer.addVertex(pose, (float) p.x, (float) p.y, (float) p.z).setColor(light.color(tint)).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light.light()).setNormal(pose, (float) n.x, (float) n.y, (float) n.z);
    }

    private record Strip(BlockPos support, BlockState state, Vec3 a, Vec3 b, Vec3 width, Vec3 normal) {
    }

    private record Contact(BlockState state, Vec3 point, Vec3 normal, long born) {
    }

    private static final class Hole {
        final long born;
        final Vec3 direction;
        final List<Strip> strips = new ArrayList<>();
        final List<BeamFracture.Ridge> ridges = new ArrayList<>();
        boolean dripped, peeled;

        Hole(long born, Vec3 direction) {
            this.born = born;
            this.direction = direction;
        }
    }

    private static final class Wound {
        final LivingEntity entity;
        final long born;
        final BeamMeltPatch patch;
        EntityVisualSnapshot posed;

        Wound(LivingEntity entity, long born, BeamMeltPatch patch, EntityVisualSnapshot frozen) {
            this.entity = entity;
            this.born = born;
            this.patch = patch;
            this.posed = frozen;
        }
    }
}
