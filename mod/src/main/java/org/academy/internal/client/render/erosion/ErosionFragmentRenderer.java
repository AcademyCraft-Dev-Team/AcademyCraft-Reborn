package org.academy.internal.client.render.erosion;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import org.academy.api.client.render.state.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.entitycut.EntityVisualSnapshot;
import org.academy.api.client.render.state.CameraRenderState;
import org.academy.api.client.render.state.EntityRenderState;
import net.minecraft.client.renderer.LightTexture;
import org.academy.api.client.render.state.SubmitNodeCollector;
import org.academy.api.common.geometry.EntityMaterialProfiles;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.api.common.geometry.MaterialHeat;
import org.academy.internal.client.render.entitycut.EntitySnapshotCapture;
import org.academy.internal.client.render.entitycut.VanillaEntitySnapshot;
import org.academy.internal.common.erosion.BeamErosion;
import org.academy.internal.common.erosion.ErosionFragment;
import org.academy.internal.common.erosion.LivingErosion;
import org.academy.internal.common.erosion.ZombieErosion;
import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import java.util.stream.StreamSupport;

public final class ErosionFragmentRenderer extends EntityRenderer<ErosionFragment, ErosionFragmentRenderer.State> {
    private static final ResourceLocation SKIN = ResourceLocation.withDefaultNamespace("textures/entity/zombie/zombie.png");
    private final WeakHashMap<ErosionFragment.Piece, FrozenBody> frozen = new WeakHashMap<>();

    public ErosionFragmentRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    static void drawBlock(Surface surface, double now, VoxelLighting lighting, Vec3 origin, PoseStack.Pose pose,
                          VertexConsumer buffer) {
        var piece = surface.piece();
        for (var face : VoxelFaces.of(piece.grid(), BeamErosion.original(piece.material()))) {
            var dir = face.normal();
            var heat = VoxelFaces.temperature(piece.grid().heat(), face, now);
            var skin = face.finish() == MaterialGrid.Finish.ORIGINAL
                    ? surface.sprite() : heat > .06f ? surface.molten() : surface.charred();
            if (skin == null) continue;
            var normal = Vec3.atLowerCornerOf(dir.getNormal());
            int color = ThermalFinish.tint(face.finish(), -1, heat);
            int emission = Math.max(piece.material().getLightEmission(), ThermalFinish.emission(face.finish(), heat));
            for (var v : face.vertices()) {
                var sample = lighting.piece(origin, piece, v, normal).emitting(emission);
                float u = (float) (dir.getStepX() != 0 ? v.z : v.x);
                float t = (float) (dir.getStepY() != 0 ? v.z : 1 - v.y);
                buffer.addVertex(pose, (float) v.x, (float) v.y, (float) v.z).setColor(sample.color(color)).setUv(skin.getU(u), skin.getV(t))
                        .setLight(sample.light()).setOverlay(OverlayTexture.NO_OVERLAY)
                        .setNormal(pose, dir.getStepX(), dir.getStepY(), dir.getStepZ());
            }
        }
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(ErosionFragment entity, State state, float partialTick) {
        super.extractRenderState(entity, state, partialTick);
        state.surfaces.clear();
        state.bodies.clear();
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        state.now = (double) level.getGameTime() + partialTick;
        var models = Minecraft.getInstance().getBlockRenderer().getBlockModelShaper();
        for (var p : entity.pieces()) {
            if (p.source().isPresent()) {
                var surface = frozen.get(p);
                if (surface == null) {
                    var source = p.source().get();
                    Entity actor = StreamSupport.stream(level.entitiesForRendering().spliterator(), false)
                            .filter(candidate -> candidate.getUUID().equals(source.entity())).findFirst().orElse(null);
                    if (actor == null) {
                        actor = BuiltInRegistries.ENTITY_TYPE.getOptional(source.type())
                                .map(t -> t.create(level)).orElse(null);
                        if (actor != null) {

                            actor.setId(-entity.getId());
                        }
                    }
                    if (actor instanceof LivingEntity living) {
                        var snap = EntitySnapshotCapture.custom(living, partialTick)
                                .or(() -> new VanillaEntitySnapshot().capture(living, partialTick, false));
                        if (snap.isPresent()) {
                            var frame = LivingErosion.Frame.of(living, partialTick);
                            var mesh = MaterialSurface.freeze(snap.get().mesh(), frame, p.grid(), EntityMaterialProfiles.original(living));
                            surface = new FrozenBody(mesh, snap.get());
                            frozen.put(p, surface);
                        }
                    }
                }
                if (surface != null) state.bodies.add(new Body(p, surface.at(p, state.now)));
                continue;
            }
            var sprite = p.bodyPart() < 0 ? models.getTexture(p.material(), level, entity.blockPosition()) : null;
            state.surfaces.add(new Surface(p, sprite,
                    sprite == null ? null : ThermalFinish.sprite(MaterialGrid.Finish.CHARRED, entity.blockPosition()),
                    sprite == null ? null : ThermalFinish.sprite(MaterialGrid.Finish.MOLTEN, entity.blockPosition())));
        }
    }

    @Override
    public void submit(State state, PoseStack poses, SubmitNodeCollector output, CameraRenderState camera) {
        var origin = new Vec3(state.x, state.y, state.z);
        var lighting = VoxelLighting.current();
        double now = state.now;
        for (var body : state.bodies) {
            var piece = body.piece();
            poses.pushPose();
            poses.translate(piece.offset().x, piece.offset().y, piece.offset().z);
            poses.mulPose(new Quaternionf(piece.rotation()));
            poses.scale((float) piece.size().x, (float) piece.size().y, (float) piece.size().z);
            MaterialSurface.submit(body.mesh(), poses, output, v -> lighting.piece(origin, piece, v.position(), v.normal())
                    .emitting(LightTexture.block(v.light())));
            poses.popPose();
        }
        for (var surface : state.surfaces) {
            var piece = surface.piece;
            poses.pushPose();
            poses.translate(piece.offset().x, piece.offset().y, piece.offset().z);
            poses.mulPose(new Quaternionf(piece.rotation()));
            poses.scale((float) piece.size().x, (float) piece.size().y, (float) piece.size().z);
            var sprite = surface.sprite;
            output.submitCustomGeometry(poses, RenderType.entityCutoutNoCull(sprite == null ? SKIN : InventoryMenu.BLOCK_ATLAS), (pose, buffer) -> {
                if (sprite == null) {
                    ErodedZombieModel.fragment(ZombieErosion.PARTS.get(piece.bodyPart()), piece, pose, buffer, lighting, origin);
                    return;
                }
                drawBlock(surface, now, lighting, origin, pose, buffer);
            });
            poses.popPose();
        }
    }

    record Surface(ErosionFragment.Piece piece, @Nullable TextureAtlasSprite sprite,
                   @Nullable TextureAtlasSprite charred, @Nullable TextureAtlasSprite molten) {
    }

    private static final class FrozenBody {
        final List<MaterialSurface.FrozenFace> faces;
        final EntityVisualSnapshot original;
        @Nullable EntityVisualSnapshot cold;

        FrozenBody(List<MaterialSurface.FrozenFace> faces, EntityVisualSnapshot original) {
            this.faces = faces;
            this.original = original;
        }

        EntityVisualSnapshot at(ErosionFragment.Piece piece, double now) {
            if (cold != null) return cold;
            var mesh = MaterialSurface.shade(faces, piece.grid(), now);
            var result = new EntityVisualSnapshot(mesh, original.materials(), Vec3.ZERO, 0);
            if (now >= piece.grid().heat().lastTick() + MaterialHeat.LIFETIME) cold = result;
            return result;
        }
    }

    private record Body(ErosionFragment.Piece piece, EntityVisualSnapshot mesh) {
    }

    public static final class State extends EntityRenderState {
        private final List<Surface> surfaces = new ArrayList<>();
        private final List<Body> bodies = new ArrayList<>();
        private double now;
    }
}
