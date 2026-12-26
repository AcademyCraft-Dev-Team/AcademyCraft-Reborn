package org.academy.internal.client.renderer.blockentity;

import com.mojang.blaze3d.vertex.QuadInstance;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.internal.common.world.level.block.Blocks;
import org.academy.internal.common.world.level.block.ImaginaryDistrictPhase;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Caches the exposed phase-iron faces by chunk, including surfaces across room seams. */
@EventBusSubscriber(Dist.CLIENT)
public final class PhasedIronRenderer {
    private static final int MAX_DISTANCE_SQUARED = 96 * 96;
    private static final Map<ChunkPos, Set<BlockPos>> CHUNKS = new HashMap<>();
    private static final Map<ChunkPos, List<Face>> MESHES = new HashMap<>();
    private static @Nullable ClientLevel trackedLevel;
    private static @Nullable BlockStateModelSet cachedModels;
    private static List<BlockStateModelPart> model = List.of();

    private PhasedIronRenderer() {
    }

    @SubscribeEvent
    public static void chunkLoaded(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ClientLevel level) || !(event.getChunk() instanceof LevelChunk chunk)) return;
        track(level);
        var positions = new HashSet<BlockPos>();
        var chunkPos = chunk.getPos();
        var sections = chunk.getSections();
        for (int index = 0; index < sections.length; index++) {
            var section = sections[index];
            if (!section.maybeHas(PhasedIronRenderer::isIron)) continue;
            int minY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(index));
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                if (isIron(section.getBlockState(x, y, z))) {
                    positions.add(new BlockPos(chunkPos.getMinBlockX() + x, minY + y, chunkPos.getMinBlockZ() + z));
                }
            }
        }
        if (positions.isEmpty()) CHUNKS.remove(chunkPos);
        else CHUNKS.put(chunkPos, positions);
        invalidate(chunkPos);
    }

    @SubscribeEvent
    public static void chunkUnloaded(ChunkEvent.Unload event) {
        if (event.getLevel() == trackedLevel) {
            var pos = event.getChunk().getPos();
            CHUNKS.remove(pos);
            invalidate(pos);
        }
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        CHUNKS.clear();
        MESHES.clear();
        trackedLevel = null;
    }

    public static void blockChanged(ClientLevel level, BlockPos pos, BlockState before, BlockState after) {
        boolean wasIron = isIron(before);
        boolean iron = isIron(after);
        if (CHUNKS.isEmpty() && !iron) return;
        track(level);
        var chunk = new ChunkPos(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
        if (iron && !wasIron) CHUNKS.computeIfAbsent(chunk, _ -> new HashSet<>()).add(pos.immutable());
        else if (!iron && wasIron) {
            var positions = CHUNKS.get(chunk);
            if (positions != null && positions.remove(pos) && positions.isEmpty()) CHUNKS.remove(chunk);
        }
        if (iron != wasIron || before.isSolidRender() != after.isSolidRender()) {
            MESHES.remove(chunk);
            if ((pos.getX() & 15) == 0) MESHES.remove(new ChunkPos(chunk.x() - 1, chunk.z()));
            if ((pos.getX() & 15) == 15) MESHES.remove(new ChunkPos(chunk.x() + 1, chunk.z()));
            if ((pos.getZ() & 15) == 0) MESHES.remove(new ChunkPos(chunk.x(), chunk.z() - 1));
            if ((pos.getZ() & 15) == 15) MESHES.remove(new ChunkPos(chunk.x(), chunk.z() + 1));
        }
    }

    @SubscribeEvent
    public static void render(LevelRenderEvent event) {
        var minecraft = Minecraft.getInstance();
        var level = minecraft.level;
        if (level == null || level != trackedLevel || CHUNKS.isEmpty()
                || !ImaginaryDistrictPhase.canPerceive(minecraft.player)) return;
        var models = minecraft.getModelManager().getBlockStateModelSet();
        if (cachedModels != models) {
            var parts = new ArrayList<BlockStateModelPart>();
            models.get(net.minecraft.world.level.block.Blocks.IRON_BLOCK.defaultBlockState())
                    .collectParts(RandomSource.create(0L), parts);
            model = List.copyOf(parts);
            cachedModels = models;
            MESHES.clear();
        }

        var camera = event.getCameraPosition();
        var visible = new ArrayList<LitMesh>();
        for (var entry : CHUNKS.entrySet()) {
            var chunk = entry.getKey();
            if (Math.abs(chunk.getMinBlockX() + 8 - camera.x) > 104
                    || Math.abs(chunk.getMinBlockZ() + 8 - camera.z) > 104) continue;
            var faces = MESHES.computeIfAbsent(chunk, _ -> mesh(level, entry.getValue()));
            if (faces.isEmpty()) continue;
            var lights = new int[faces.size()];
            for (int i = 0; i < faces.size(); i++) {
                var face = faces.get(i);
                lights[i] = face.pos().distToCenterSqr(camera) > MAX_DISTANCE_SQUARED
                        ? -1 : LightCoordsUtil.getLightCoords(level, face.lightPos());
            }
            visible.add(new LitMesh(faces, lights));
        }
        if (visible.isEmpty()) return;
        event.submitPoseGeometry(RenderTypes.solidMovingBlock(), (pose, vertices) -> {
            var stack = new com.mojang.blaze3d.vertex.PoseStack();
            stack.last().set(pose);
            var quad = new QuadInstance();
            quad.setColor(0xFFFFFFFF);
            for (var mesh : visible) {
                BlockPos placed = null;
                for (int i = 0; i < mesh.faces().size(); i++) {
                    int light = mesh.lights()[i];
                    if (light < 0) continue;
                    var face = mesh.faces().get(i);
                    if (face.pos() != placed) {
                        if (placed != null) stack.popPose();
                        placed = face.pos();
                        stack.pushPose();
                        stack.translate(placed.getX() - camera.x, placed.getY() - camera.y, placed.getZ() - camera.z);
                    }
                    quad.setLightCoords(light);
                    vertices.putBakedQuad(stack.last(), face.quad(), quad);
                }
                if (placed != null) stack.popPose();
            }
        });
    }

    private static List<Face> mesh(ClientLevel level, Set<BlockPos> positions) {
        var faces = new ArrayList<Face>();
        for (var pos : positions) {
            for (var part : model) {
                addFaces(faces, part.getQuads(null), pos, pos);
                for (var side : Direction.values()) {
                    var neighbor = pos.relative(side);
                    var adjacent = level.getBlockState(neighbor);
                    if (!isIron(adjacent) && !adjacent.isSolidRender()) {
                        addFaces(faces, part.getQuads(side), pos, neighbor);
                    }
                }
            }
        }
        return List.copyOf(faces);
    }

    private static void addFaces(List<Face> output, List<BakedQuad> quads, BlockPos pos, BlockPos lightPos) {
        for (var quad : quads) output.add(new Face(quad, pos, lightPos));
    }

    private static void invalidate(ChunkPos chunk) {
        MESHES.remove(chunk);
        MESHES.remove(new ChunkPos(chunk.x() - 1, chunk.z()));
        MESHES.remove(new ChunkPos(chunk.x() + 1, chunk.z()));
        MESHES.remove(new ChunkPos(chunk.x(), chunk.z() - 1));
        MESHES.remove(new ChunkPos(chunk.x(), chunk.z() + 1));
    }

    private static void track(ClientLevel level) {
        if (level != trackedLevel) {
            CHUNKS.clear();
            MESHES.clear();
            trackedLevel = level;
        }
    }

    private static boolean isIron(BlockState state) {
        return state.is(Blocks.PHASED_IRON.get());
    }

    private record Face(BakedQuad quad, BlockPos pos, BlockPos lightPos) {
    }

    private record LitMesh(List<Face> faces, int[] lights) {
    }
}
