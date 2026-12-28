package org.academy.internal.client.render.entitycut;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.gizmos.DrawableGizmoPrimitives;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.client.ClientHooks;
import org.academy.api.client.render.cut.CutMesh;
import org.academy.api.client.render.cut.CutTriangle;
import org.academy.AcademyCraft;
import org.academy.api.client.render.entitycut.EntityVisualSnapshot;
import org.academy.api.client.render.entitycut.EntityVisualSnapshotProvider;
import org.academy.internal.client.render.erosion.AnimatedMaterialSurface;
import org.academy.internal.client.render.erosion.MaterialSurface;
import org.academy.internal.common.erosion.LivingErosion.Frame;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Captures ModelPart submissions and posed custom geometry, including GeckoLib bone rendering. */
public final class VanillaEntitySnapshot implements EntityVisualSnapshotProvider {
    @Override
    public Optional<EntityVisualSnapshot> capture(LivingEntity entity, float partialTick) {
        return capture(entity, partialTick, true);
    }

    public Optional<EntityVisualSnapshot> capture(Entity entity, float partialTick, boolean wounds) {
        var mc = Minecraft.getInstance();
        var dispatcher = mc.getEntityRenderDispatcher();
        var state = dispatcher.extractEntity(entity, partialTick);
        var renderer = dispatcher.getRenderer(state);
        if (state.isInvisible) return Optional.empty();
        var collector = new Collector();
        var pose = new PoseStack();
        var offset = renderer.getRenderOffset(state);
        var camera = mc.gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
        if (wounds && entity.hasData(AttachmentTypes.LIVING_EROSION)) {
            dispatcher.submit(state,camera,0,0,0,pose,collector);
        } else {
            pose.translate(offset.x, offset.y, offset.z);
            renderer.submit(state, pose, collector, camera);
        }
        if (collector.triangles.isEmpty()) return Optional.empty();
        var mesh = new CutMesh(collector.triangles);
        return Optional.of(new EntityVisualSnapshot(mesh, collector.materials,
                new Vec3(state.x, state.y, state.z), entity.getDeltaMovement().scale(20), collector.omitted));
    }

    public record Damage(Frame frame, MaterialGrid solid, MaterialGrid original, int entityId, float partialTick) {}

    public static boolean submitDamaged(Damage damage, PoseStack root, SubmitNodeCollector out,
                                         Consumer<SubmitNodeCollector> submitLocal) {
        var level = Minecraft.getInstance().level;
        double now = level == null ? 0 : (double)level.getGameTime() + damage.partialTick;
        var entity = level == null ? null : level.getEntity(damage.entityId);
        if (entity instanceof LivingEntity actor) {
            var provided = EntitySnapshotCapture.custom(actor, damage.partialTick);
            if (provided.isPresent()) {
                var raw = provided.get();
                var surface = AnimatedMaterialSurface.animate(
                        actor, raw.mesh(), damage.frame,damage.solid,damage.original, now);
                MaterialSurface.submit(new EntityVisualSnapshot(surface,raw.materials(),raw.origin(),raw.velocity(),raw.omittedSubmissions()),root,out);
                return true;
            }
        }
        var collector = new Collector();
        submitLocal.accept(collector);
        if (collector.omitted != 0 || collector.triangles.isEmpty()) return false;
        var mesh = AnimatedMaterialSurface.animate(
                entity == null ? damage : entity, new CutMesh(collector.triangles),damage.frame,damage.solid,damage.original, now);
        MaterialSurface.submit(new EntityVisualSnapshot(mesh,collector.materials,Vec3.ZERO,0),root,out);
        for (var command : collector.auxiliary) command.accept(root,out);
        return true;
    }

    public static boolean deferLayer(SubmitNodeCollector collector, PoseStack pose,
                                     Consumer<PoseStack> submit) {
        if (!(collector instanceof Collector capture)) return false;
        var matrix = new Matrix4f(pose.last().pose());
        capture.auxiliary.add((root, out) -> {
            if (out instanceof Collector) return;
            root.pushPose();
            try {
                root.mulPose(matrix);
                submit.accept(root);
            } finally {
                root.popPose();
            }
        });
        return true;
    }

    private static final class Collector implements SubmitNodeCollector {
        private final List<CutTriangle> triangles = new ArrayList<>();
        private final Map<Integer, RenderType> materials = new HashMap<>();
        private final Map<RenderType, Integer> materialIds = new HashMap<>();
        private int nextComponent;
        private int omitted;
        private final List<BiConsumer<PoseStack,SubmitNodeCollector>> auxiliary = new ArrayList<>();

        @Override public @NonNull OrderedSubmitNodeCollector order(int order) { return this; }

        @Override
        public <S> void submitModel(@NonNull Model<? super S> model, @NonNull S state, @NonNull PoseStack pose, @NonNull RenderType type,
                                    int light, int overlay, int color, TextureAtlasSprite sprite, int outline,
                                    ModelFeatureRenderer.CrumblingOverlay crumbling) {
            captureBatch(type, sprite, vertices -> {
                model.setupAnim(state);
                var visibility = ClientHooks.updateModelVisibility(model, state);
                try {
                    // Some libraries supply their own model tree at the vanilla render entry point.
                    model.renderToBuffer(copyPose(pose), vertices, light, overlay, color);
                } finally {
                    ClientHooks.resetVisibility(visibility);
                }
            });
        }

        private void captureBatch(RenderType source, @Nullable TextureAtlasSprite sprite,
                                  Consumer<CutVertexCapture> render) {
            int start = triangles.size();
            try {
                var material = CutRenderMaterial.forReplay(source);
                if (material == null) {
                    omitted++;
                    return;
                }
                int id = materialIds.getOrDefault(material, materials.size());
                var vertices = new CutVertexCapture(triangles, id, source.primitiveTopology(), () -> nextComponent++, sprite);
                render.accept(vertices);
                vertices.finish();
                if (triangles.size() > start && id == materials.size()) {
                    materials.put(id, material);
                    materialIds.put(material, id);
                }
            } catch (RuntimeException | LinkageError failure) {
                triangles.subList(start, triangles.size()).clear();
                omitted++;
                AcademyCraft.LOGGER.debug("Skipping unsupported entity snapshot submission {}", source, failure);
            }
        }

        private static PoseStack copyPose(PoseStack pose) {
            var isolated = new PoseStack();
            isolated.last().set(pose.last());
            return isolated;
        }

        @Override public void submitItem(@NonNull PoseStack pose, @NonNull ItemDisplayContext context, int light, int overlay, int outline,
                                         int @NonNull [] tints, List<BakedQuad> quads, ItemStackRenderState.@NonNull FoilType foil) {
            var instance = new QuadInstance();
            instance.setLightCoords(light);
            instance.setOverlayCoords(overlay);
            for (var quad : quads) {
                var material = quad.materialInfo();
                instance.setColor(material.isTinted() && material.tintIndex() >= 0 && material.tintIndex() < tints.length
                        ? tints[material.tintIndex()] : -1);
                captureBatch(material.itemRenderType(), null, vertices -> vertices.putBakedQuad(pose.last(),quad,instance));
            }
        }
        @Override public void submitCustomGeometry(@NonNull PoseStack pose, @NonNull RenderType type, @NonNull CustomGeometryRenderer renderer) {
            captureBatch(type, null, vertices -> renderer.render(copyPose(pose).last(), vertices));
        }
        @Override public void submitMovingBlock(@NonNull PoseStack pose, @NonNull MovingBlockRenderState state, int outline) { omitted++; }
        @Override public void submitBlockModel(@NonNull PoseStack pose, @NonNull RenderType type, @NonNull List<BlockStateModelPart> parts,
                                               int @NonNull [] tints, int light, int overlay, int outline) {
            var instance = new QuadInstance();
            instance.setLightCoords(light);
            instance.setOverlayCoords(overlay);
            captureBatch(type,null, vertices -> {
                for (var part : parts) {
                    var surfaces = new ArrayList<>(part.getQuads(null));
                    for (var face : Direction.values()) surfaces.addAll(part.getQuads(face));
                    for (var quad : surfaces) {
                        int tint = quad.materialInfo().tintIndex();
                        instance.setColor(tint >= 0 && tint < tints.length ? tints[tint] : -1);
                        vertices.putBakedQuad(pose.last(),quad,instance);
                    }
                }
            });
        }
        @Override public void submitBreakingBlockModel(@NonNull PoseStack pose, @NonNull List<BlockStateModelPart> parts, int progress) { omitted++; }
        @Override public void submitShadow(@NonNull PoseStack pose, float radius, @NonNull List<EntityRenderState.ShadowPiece> pieces) {}
        @Override public void submitNameTag(PoseStack pose, Vec3 attachment, int offset, @NonNull Component name, boolean seeThrough, int light, @NonNull CameraRenderState camera) {
            var matrix = new Matrix4f(pose.last().pose());
            auxiliary.add((root, out) -> {
                root.pushPose();
                try {
                    root.mulPose(matrix);
                    out.submitNameTag(root,attachment,offset,name,seeThrough,light,camera);
                } finally { root.popPose(); }
            });
        }
        @Override public void submitText(@NonNull PoseStack pose, float x, float y, @NonNull FormattedCharSequence text, boolean shadow,
                                         Font.@NonNull DisplayMode mode, int light, int color, int background, int outline) { omitted++; }
        @Override public void submitFlame(@NonNull PoseStack pose, @NonNull EntityRenderState state, @NonNull Quaternionf rotation) {}
        @Override public void submitLeash(PoseStack pose, EntityRenderState.@NonNull LeashState state) {
            var matrix = new Matrix4f(pose.last().pose());
            auxiliary.add((root,out) -> {
                root.pushPose();
                try { root.mulPose(matrix); out.submitLeash(root,state); }
                finally { root.popPose(); }
            });
        }
        @Override public void submitShapeOutline(@NonNull PoseStack pose, @NonNull VoxelShape shape, @NonNull RenderType type, int color, float width, boolean afterTerrain) {}
        @Override public void submitQuadParticleGroup(@NonNull QuadParticleRenderState particles) { omitted++; }
        @Override public void submitGizmoPrimitives(DrawableGizmoPrimitives.@NonNull Group group, @NonNull CameraRenderState camera, boolean onTop) {}
    }
}
