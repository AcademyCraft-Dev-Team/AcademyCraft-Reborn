package org.academy.internal.client.renderer.entity;

import java.time.LocalDate;
import org.academy.api.client.render.state.QuadData;
import net.minecraft.util.FastColor.ABGR32;
import com.mojang.math.Axis;
import com.mojang.blaze3d.vertex.VertexMultiConsumer;
import com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.model.geom.ModelPart;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.Sheets;
import org.academy.api.client.render.state.SubmitNodeCollector;
import org.academy.api.client.render.state.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.RenderType;

import org.academy.api.client.render.state.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.FastColor.ARGB32;
import org.academy.AcademyCraft;
import org.academy.internal.client.renderer.entity.state.NativeStructureProjectionRenderState;
import org.academy.internal.client.structure.NativeStructureMiningClient;
import org.academy.internal.client.sublevel.SubLevelClientState;
import org.academy.internal.client.sublevel.SubLevelMiningClient;
import org.academy.internal.common.world.entity.structure.NativeStructureProjectionEntity;
import org.joml.Quaternionf;

import java.util.*;

public final class NativeStructureProjectionRenderer
        extends EntityRenderer<NativeStructureProjectionEntity, NativeStructureProjectionRenderState> {
    private static final boolean SMOKE_DIAGNOSTICS = Boolean.getBoolean("academy.nativeStructureProjectionSmoke")
            || Boolean.getBoolean("academy.nativeStructureChestSmoke")
            || Boolean.getBoolean("academy.nativeStructurePlacementSmoke")
            || Boolean.getBoolean("academy.nativeStructureMiningSmoke")
            || Boolean.getBoolean("academy.nativeStructurePhysicsSmoke")
            || Boolean.getBoolean("academy.nativeStructureMultiplayerSmoke")
            || Boolean.getBoolean("academy.sublevelClientSmoke")
            || Boolean.getBoolean("academy.sublevelSceneSmoke");
    private static final Map<Integer, Submission> SMOKE_SUBMISSIONS = new HashMap<>();
    private static final boolean FORCE_BLOCK_RENDERER =
            Boolean.getBoolean("academy.nativeStructureForceBlockRenderer");
    private static final Set<Integer> DIAGNOSED_MESHES = new HashSet<>();
    private final ModelPart chestModel;
    private final Material chestSprite;

    public NativeStructureProjectionRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 0;
        chestModel = context.bakeLayer(ModelLayers.CHEST);
        var today = LocalDate.now();
        chestSprite = today.getMonthValue() == 12 && today.getDayOfMonth() >= 24 && today.getDayOfMonth() <= 26
                ? Sheets.CHEST_XMAS_LOCATION : Sheets.CHEST_LOCATION;
    }

    @Override
    public NativeStructureProjectionRenderState createRenderState() {
        return new NativeStructureProjectionRenderState();
    }

    @Override
    public void extractRenderState(NativeStructureProjectionEntity entity,
                                   NativeStructureProjectionRenderState state, float partialTick) {
        super.extractRenderState(entity, state, partialTick);
        var pose = entity.renderPose(partialTick);

        state.x = pose.worldOrigin().x;
        state.y = pose.worldOrigin().y;
        state.z = pose.worldOrigin().z;
        state.projectionEntityId = entity.getId();
        state.runtimeRevision = entity.viewState().revision();
        if (entity.level() instanceof ClientLevel level) {
            state.updateBlocks(entity.view(), level, pose, position -> entity.chestOpenness(position, partialTick));
            var cracks = new HashMap<>(NativeStructureMiningClient.cracks(entity));
            var subLevelId = SubLevelClientState.subLevelOf(entity);
            if (subLevelId != null) {
                cracks.putAll(SubLevelMiningClient.cracks(subLevelId, entity.view()));
            }
            state.updateCracks(cracks);
            if (Boolean.getBoolean("academy.sublevelMeshDiagnostics") && DIAGNOSED_MESHES.size() < 256
                    && DIAGNOSED_MESHES.add(entity.getId())) {
                diagnoseMesh(state);
            }
        }
    }

    @Override
    public void submit(NativeStructureProjectionRenderState state, PoseStack poseStack,
                       SubmitNodeCollector nodeCollector, CameraRenderState cameraRenderState) {
        if (state.blocks.isEmpty() && state.chests.isEmpty()) return;
        poseStack.pushPose();
        var pose = state.pose;
        poseStack.mulPose(new Quaternionf((float) pose.rotationX(), (float) pose.rotationY(),
                (float) pose.rotationZ(), (float) pose.rotationW()).normalize());
        boolean blockRenderer = usesBlockRenderer(state);
        if (!blockRenderer) {
            submitBatch(state.solidBatches, state, poseStack, nodeCollector,
                    RenderType.solid());
            submitBatch(state.cutoutBatches, state, poseStack, nodeCollector,
                    RenderType.cutout());
            submitBatch(state.translucentBatches, state, poseStack, nodeCollector,
                    RenderType.translucentMovingBlock());
        }
        for (var cell : blockRenderer ? state.blocks : state.unbatchedBlocks) {
            var position = cell.localPosition();
            poseStack.pushPose();
            poseStack.translate(position.getX(), position.getY(), position.getZ());
            nodeCollector.submitMovingBlock(poseStack, cell.renderState(), state.outlineColor);
            poseStack.popPose();
        }
        int maximumCrackStage = -1;
        for (var crack : state.cracks) {
            poseStack.pushPose();
            var position = crack.localPosition();
            poseStack.translate(position.getX(), position.getY(), position.getZ());
            var input = crack.input();
            Minecraft.getInstance().getBlockRenderer().renderBreakingTexture(input.blockState, position, input,
                    poseStack, crackBuffer(poseStack, crack.stage()));
            poseStack.popPose();
            maximumCrackStage = Math.max(maximumCrackStage, crack.stage());
        }
        float maximumChestOpenness = 0;
        for (var chest : state.chests) {
            poseStack.pushPose();
            var position = chest.localPosition;
            poseStack.translate(position.getX(), position.getY(), position.getZ());
            var vertices = chestSprite.buffer(nodeCollector.buffers(), RenderType::entityCutout);
            if (chest.crackStage >= 0 && chest.crackStage <= 9) {
                vertices = VertexMultiConsumer.create(crackBuffer(poseStack, chest.crackStage), vertices);
            }
            poseStack.translate(0.5f, 0.5f, 0.5f);
            poseStack.mulPose(Axis.YP.rotationDegrees(-chest.facing.toYRot()));
            poseStack.translate(-0.5f, -0.5f, -0.5f);
            var closed = 1.0f - chest.openness;
            var easedOpen = 1.0f - closed * closed * closed;
            float angle = -easedOpen * (float) (Math.PI / 2);
            chestModel.getChild("lid").xRot = angle;
            chestModel.getChild("lock").xRot = angle;
            chestModel.render(poseStack, vertices, chest.lightCoords, OverlayTexture.NO_OVERLAY);
            maximumChestOpenness = Math.max(maximumChestOpenness, chest.openness);
            maximumCrackStage = Math.max(maximumCrackStage, chest.crackStage);
            poseStack.popPose();
        }
        poseStack.popPose();
        if (SMOKE_DIAGNOSTICS) {
            var previous = SMOKE_SUBMISSIONS.get(state.projectionEntityId);
            int batchCount = (state.solidBatches.isEmpty() ? 0 : 1)
                    + (state.cutoutBatches.isEmpty() ? 0 : 1) + (state.translucentBatches.isEmpty() ? 0 : 1);
            if (blockRenderer) batchCount = 0;
            int quadCount = 0;
            for (var cell : state.solidBatches) quadCount += cell.quads.size();
            for (var cell : state.cutoutBatches) quadCount += cell.quads.size();
            for (var cell : state.translucentBatches) quadCount += cell.quads.size();
            SMOKE_SUBMISSIONS.put(state.projectionEntityId, new Submission(
                    previous == null ? 1 : previous.frames() + 1, state.runtimeRevision,
                    (previous == null ? 0 : previous.chestFrames()) + (state.chests.isEmpty() ? 0 : 1),
                    maximumChestOpenness,
                    (previous == null ? 0 : previous.crackFrames()) + (maximumCrackStage < 0 ? 0 : 1), maximumCrackStage,
                    batchCount, blockRenderer ? state.blocks.size() : state.unbatchedBlocks.size(),
                    blockRenderer ? 0 : quadCount));
        }
    }

    private static VertexConsumer crackBuffer(PoseStack pose, int stage) {
        var buffers = Minecraft.getInstance().renderBuffers().crumblingBufferSource();
        return new SheetedDecalTextureGenerator(buffers.getBuffer(ModelBakery.DESTROY_TYPES.get(stage)),
                pose.last().copy(), 1.0f);
    }

    static boolean usesBlockRenderer(NativeStructureProjectionRenderState state) {

        return FORCE_BLOCK_RENDERER || state.outlineColor != 0;
    }

    private static void submitBatch(List<NativeStructureProjectionRenderState.BatchRenderData> cells,
                                    NativeStructureProjectionRenderState state, PoseStack poseStack,
                                    SubmitNodeCollector collector,
                                    RenderType renderType) {
        if (cells.isEmpty()) return;
        collector.submitCustomGeometry(poseStack, renderType,
                (batchPose, buffer) -> emitBatchGeometry(cells, state, batchPose, buffer));
    }

    static void emitBatchGeometry(List<NativeStructureProjectionRenderState.BatchRenderData> cells,
                                  NativeStructureProjectionRenderState state,
                                  PoseStack.Pose pose, VertexConsumer buffer) {
        var light = new int[4];
        var brightness = new float[4];
        for (var cell : cells) for (int quadIndex = 0; quadIndex < cell.quads.size(); quadIndex++) {
            var quad = cell.quads.get(quadIndex);
            float shade = quad.isShade() ? state.batchLighting.byFace(quad.getDirection()) : 1.0f;
            int color = cell.tint(quadIndex);
            for (int vertex = 0; vertex < 4; vertex++) {
                light[vertex] = cell.vertexLight(quadIndex, vertex);
                brightness[vertex] = shade * cell.brightness(quadIndex, vertex);
            }
            buffer.putBulkData(pose, quad, brightness, ARGB32.red(color) / 255.0f, ARGB32.green(color) / 255.0f,
                    ARGB32.blue(color) / 255.0f, 1.0f, light, OverlayTexture.NO_OVERLAY, true);
        }
    }

    private static void diagnoseMesh(NativeStructureProjectionRenderState state) {
        int vertices = 0, black = 0, transparent = 0, unlitCells = 0;
        int minColor = 255, maxColor = 0, minLight = Integer.MAX_VALUE, maxLight = 0;
        var cells = new ArrayList<>(state.solidBatches);
        cells.addAll(state.cutoutBatches);
        cells.addAll(state.translucentBatches);
        for (var cell : cells) {
            minLight = Math.min(minLight, cell.lightCoords);
            maxLight = Math.max(maxLight, cell.lightCoords);
            if (cell.lightCoords == 0) unlitCells++;
            for (int index = 0; index < cell.quads.size(); index++) for (int vertex = 0; vertex < 4; vertex++) {
                int baked = cell.quads.get(index).getVertices()[vertex * QuadData.STRIDE + 3];
                int color = ARGB32.multiply(cell.tint(index), ABGR32.fromArgb32(baked));
                vertices++;
                if ((color & 0xFFFFFF) == 0) black++;
                if ((color >>> 24) == 0) transparent++;
                minColor = Math.min(minColor, Math.min(ARGB32.red(color), Math.min(ARGB32.green(color), ARGB32.blue(color))));
                maxColor = Math.max(maxColor, Math.max(ARGB32.red(color), Math.max(ARGB32.green(color), ARGB32.blue(color))));
            }
        }
        AcademyCraft.LOGGER.info("PROJECTION_MESH_DIAGNOSTICS entity={} origin={} cells={} "
                        + "vertices={} black_vertices={} transparent_vertices={} color_range={}:{} "
                        + "unlit_cells={} light_range={}:{} directional={} force_block_renderer={}",
                state.projectionEntityId, state.pose.worldOrigin(), cells.size(), vertices, black, transparent,
                minColor, maxColor, unlitCells, minLight, maxLight, state.batchLighting, FORCE_BLOCK_RENDERER);
    }

    public static long submittedFrames(int entityId) {
        var submission = SMOKE_SUBMISSIONS.get(entityId);
        return submission == null ? 0 : submission.frames();
    }

    public static long lastSubmittedRevision(int entityId) {
        var submission = SMOKE_SUBMISSIONS.get(entityId);
        return submission == null ? -1 : submission.revision();
    }

    public static long submittedChestFrames(int entityId) {
        var submission = SMOKE_SUBMISSIONS.get(entityId);
        return submission == null ? 0 : submission.chestFrames();
    }

    public static float lastSubmittedChestOpenness(int entityId) {
        var submission = SMOKE_SUBMISSIONS.get(entityId);
        return submission == null ? 0 : submission.chestOpenness();
    }

    public static long submittedCrackFrames(int entityId) {
        var submission = SMOKE_SUBMISSIONS.get(entityId);
        return submission == null ? 0 : submission.crackFrames();
    }

    public static int lastSubmittedCrackStage(int entityId) {
        var submission = SMOKE_SUBMISSIONS.get(entityId);
        return submission == null ? -1 : submission.crackStage();
    }

    public static int lastSubmittedBatchCount(int entityId) {
        var submission = SMOKE_SUBMISSIONS.get(entityId);
        return submission == null ? 0 : submission.batches();
    }

    public static int lastSubmittedUnbatchedCells(int entityId) {
        var submission = SMOKE_SUBMISSIONS.get(entityId);
        return submission == null ? 0 : submission.unbatchedCells();
    }

    public static int lastSubmittedBatchedQuads(int entityId) {
        var submission = SMOKE_SUBMISSIONS.get(entityId);
        return submission == null ? 0 : submission.batchedQuads();
    }

    private record Submission(long frames, long revision, long chestFrames, float chestOpenness, long crackFrames,
                              int crackStage, int batches, int unbatchedCells, int batchedQuads) {
    }
}
