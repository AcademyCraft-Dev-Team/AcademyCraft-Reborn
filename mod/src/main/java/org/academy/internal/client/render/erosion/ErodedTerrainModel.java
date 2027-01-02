package org.academy.internal.client.render.erosion;

import org.academy.api.client.render.state.QuadData;
import net.minecraft.util.FastColor.ABGR32;
import net.minecraft.world.level.block.Block;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.api.common.geometry.MaterialHeat;
import org.academy.internal.common.erosion.BeamErosion;
import org.academy.internal.common.erosion.ErodedBlocks;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@EventBusSubscriber(Dist.CLIENT)
public final class ErodedTerrainModel extends BakedModelWrapper<BakedModel> {
    private record Erosion(ClientLevel world, BlockPos pos, ErodedBlocks.Cell cell) {}
    private static final ModelProperty<Erosion> EROSION = new ModelProperty<>();
    private record Active(ClientLevel level, SectionPos section) {}
    private static final ConcurrentMap<Active, Long> COOLING = new ConcurrentHashMap<>();
    private ErodedTerrainModel(BakedModel original) { super(original); }

    @SubscribeEvent public static void cool(ClientTickEvent.Post ignored) {
        var level = Minecraft.getInstance().level;
        if (COOLING.isEmpty()) return;
        COOLING.forEach((active, until) -> {
            var section = active.section;
            if (active.level != level || !level.hasChunk(section.x(), section.z())) {
                COOLING.remove(active, until);
                return;
            }
            if (Math.floorMod(level.getGameTime() + section.hashCode(), 32) != 0) return;
            Minecraft.getInstance().levelRenderer.setSectionDirty(section.x(), section.y(), section.z());
            if (level.getGameTime() >= until) COOLING.remove(active, until);
        });
    }

    @SubscribeEvent public static void wrap(ModelEvent.ModifyBakingResult event) {
        var models = event.getModels();
        for (var state : Block.BLOCK_STATE_REGISTRY) {
            if (!BeamErosion.hasMaterialModel(state)) continue;
            models.computeIfPresent(BlockModelShaper.stateToModelLocation(state),
                    (id, model) -> new ErodedTerrainModel(model));
        }
    }

    @Override
    public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
        var original = super.getModelData(level, pos, state, data);
        var world = Minecraft.getInstance().level;
        if (world == null) return original;
        var cell = ErosionRegion.cell(level, pos, state);
        if (cell == null) return original;
        return original.derive().with(EROSION, new Erosion(world, pos.immutable(), cell)).build();
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource random,
                                    ModelData data, @Nullable RenderType layer) {
        var erosion = data.get(EROSION);
        if (erosion == null || state == null) return super.getQuads(state, side, random, data, layer);
        if (side != null) return List.of();
        var world = erosion.world();
        var cell = erosion.cell();
        var pos = erosion.pos();
        long seed = state.getSeed(pos);
        var source = new EnumMap<Direction, List<BakedQuad>>(Direction.class);
        for (var dir : Direction.values()) {
            random.setSeed(seed);
            for (var quad : super.getQuads(state, dir, random, data, layer)) {
                source.computeIfAbsent(quad.getDirection(), ignored -> new ArrayList<>()).add(quad);
            }
        }
        random.setSeed(seed);
        for (var quad : super.getQuads(state, null, random, data, layer)) {
            source.computeIfAbsent(quad.getDirection(), ignored -> new ArrayList<>()).add(quad);
        }
        if (source.isEmpty()) return List.of();
        var quads = new ArrayList<BakedQuad>();
        var charred = ThermalFinish.sprite(MaterialGrid.Finish.CHARRED, pos);
        var molten = ThermalFinish.sprite(MaterialGrid.Finish.MOLTEN, pos);
        long now = world.getGameTime();
        var heat = cell.solid().heat();
        long until = heat.lastTick() + MaterialHeat.LIFETIME;
        if (heat.lastTick() >= 0 && until > now) COOLING.merge(new Active(world, SectionPos.of(pos)), until, Math::max);
        for (var face : VoxelFaces.of(cell.solid(), BeamErosion.original(state))) {
            var templates = source.getOrDefault(face.normal(), source.values().iterator().next());
            if (face.finish() == MaterialGrid.Finish.ORIGINAL) {
                TerrainQuad.clip(face, templates, quads);
            } else {
                float temperature = VoxelFaces.temperature(heat, face, now);
                var sprite = temperature > .06f ? molten : charred;
                int emission = ThermalFinish.emission(face.finish(), temperature);
                int color = ThermalFinish.tint(face.finish(), -1, temperature);
                quads.add(projected(face, sprite, -1, color, emission));
            }
        }
        return quads;
    }

    static BakedQuad projected(MaterialGrid.Face face, TextureAtlasSprite sprite, int tintIndex, int color, int emission) {
        var vertices = new int[4 * QuadData.STRIDE];
        var normal = face.normal();
        int normalData = (normal.getStepX() * 127 & 255) | (normal.getStepY() * 127 & 255) << 8
                | (normal.getStepZ() * 127 & 255) << 16;
        int index = 0;
        for (var point : List.of(face.a(), face.b(), face.c(), face.d())) {
            float u = (float) (normal.getStepX() != 0 ? point.z : point.x);
            float v = (float) (normal.getStepY() != 0 ? point.z : 1 - point.y);
            writeVertex(vertices, index, point, sprite.getU(u), sprite.getV(v));
            vertices[index + 3] = ABGR32.fromArgb32(color);
            vertices[index + 6] = emission << 4;
            vertices[index + 7] = normalData;
            index += QuadData.STRIDE;
        }
        return new BakedQuad(vertices, tintIndex, normal, sprite, emission == 0, emission == 0);
    }

    static void writeVertex(int[] data, int offset, Vec3 point, float u, float v) {
        data[offset] = Float.floatToRawIntBits((float) point.x);
        data[offset + 1] = Float.floatToRawIntBits((float) point.y);
        data[offset + 2] = Float.floatToRawIntBits((float) point.z);
        data[offset + 4] = Float.floatToRawIntBits(u);
        data[offset + 5] = Float.floatToRawIntBits(v);
    }

    public static long uv(BakedQuad source, Vec3 point) {
        return TerrainQuad.uv(source, point);
    }
}
