package org.academy.internal.client.render.erosion;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.sprite.Material;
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
import net.neoforged.neoforge.client.model.DelegateBlockStateModel;
import net.neoforged.neoforge.client.model.quad.BakedColors;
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
public final class ErodedTerrainModel extends DelegateBlockStateModel {
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final Cache<List<MaterialGrid.Face>, Bake> BAKES = CacheBuilder.newBuilder().weakKeys()
            .maximumWeight(32768).weigher((List<MaterialGrid.Face> faces, Bake bake) -> bake.weight()).build();
    private static final ConcurrentMap<Active, Long> COOLING = new ConcurrentHashMap<>();

    private ErodedTerrainModel(BlockStateModel original) {
        super(original);
    }

    @SubscribeEvent
    public static void cool(ClientTickEvent.Post ignored) {
        var level = Minecraft.getInstance().level;
        if (COOLING.isEmpty()) return;
        COOLING.forEach((active, until) -> {
            var section = active.section;
            if (active.level != level || !level.hasChunk(section.x(), section.z())) {
                COOLING.remove(active, until);
                return;
            }
            if (Math.floorMod(level.getGameTime() + section.hashCode(), 32) != 0) return;
            level.setSectionRangeDirty(section.x(), section.y(), section.z(), section.x(), section.y(), section.z());
            if (level.getGameTime() >= until) COOLING.remove(active, until);
        });
    }

    @SubscribeEvent
    public static void wrap(ModelEvent.ModifyBakingResult event) {
        BAKES.invalidateAll();
        event.getBakingResult().blockStateModels().replaceAll((state, model) ->
                BeamErosion.hasMaterialModel(state) ? new ErodedTerrainModel(model) : model);
    }

    public static long uv(BakedQuad source, Vec3 point) {
        return TerrainQuad.uv(source, point);
    }

    @Override
    public @Nullable Object createGeometryKey(BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random) {
        return ErosionRegion.cell(level, pos, state) == null ? delegate.createGeometryKey(level, pos, state, random) : null;
    }

    @Override
    public void collectParts(BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random,
                             List<BlockStateModelPart> parts) {
        var world = Minecraft.getInstance().level;
        var cell = world == null ? null : ErosionRegion.cell(level, pos, state);
        if (cell == null) {
            delegate.collectParts(level, pos, state, random, parts);
            return;
        }
        var original = new ArrayList<BlockStateModelPart>();
        delegate.collectParts(level, pos, state, random, original);
        if (original.isEmpty()) return;
        var source = new EnumMap<Direction, List<BakedQuad>>(Direction.class);
        for (var part : original) {
            for (var dir : DIRECTIONS)
                for (var quad : part.getQuads(dir))
                    source.computeIfAbsent(quad.direction(), ignored -> new ArrayList<>()).add(quad);
            for (var quad : part.getQuads(null))
                source.computeIfAbsent(quad.direction(), ignored -> new ArrayList<>()).add(quad);
        }
        if (source.isEmpty()) {
            parts.addAll(original);
            return;
        }
        var charred = ThermalFinish.sprite(MaterialGrid.Finish.CHARRED, level, pos);
        var molten = ThermalFinish.sprite(MaterialGrid.Finish.MOLTEN, level, pos);
        long now = world.getGameTime();
        var heat = cell.solid().heat();
        long until = heat.lastTick() + MaterialHeat.LIFETIME;
        if (!(level instanceof ErodedBlocks.View) && heat.lastTick() >= 0 && until > now)
            COOLING.merge(new Active(world, SectionPos.of(pos)), until, Math::max);
        int sourceFlags = 0;
        for (var part : original) sourceFlags |= part.materialFlags();
        var particle = original.getFirst().particleMaterial();
        var faces = VoxelFaces.of(cell.solid(), BeamErosion.original(state));
        var cached = BAKES.getIfPresent(faces);
        if (cached != null && cached.matches(source, sourceFlags, particle, charred, molten, heat, now)) {
            parts.add(cached.geometry);
            return;
        }
        var quads = new ArrayList<BakedQuad>(faces.size());
        var fallback = source.values().iterator().next();
        int flags = sourceFlags;
        for (var face : faces) {
            var templates = source.getOrDefault(face.normal(), fallback);
            if (face.finish() == MaterialGrid.Finish.ORIGINAL) {
                TerrainQuad.clip(face, templates, quads);
            } else {
                float temperature = VoxelFaces.temperature(heat, face, now);
                var sprite = temperature > .06f ? molten : charred;
                int emission = ThermalFinish.emission(face.finish(), temperature);
                int color = ThermalFinish.tint(face.finish(), -1, temperature);
                var base = templates.getFirst().materialInfo();
                var info = new BakedQuad.MaterialInfo(sprite, base.layer(), base.itemRenderType(),
                        base.itemGlintRenderType(), base.itemGlintSpecialRenderType(), -1, base.shadeDirectionOverride(), emission, true);
                flags |= info.flags();
                quads.add(TerrainQuad.projected(face, info, BakedColors.of(color)));
            }
        }
        var geometry = new Geometry(List.copyOf(quads), particle, flags);
        var temperatures = new float[heat.patches().size()];
        for (int i = 0; i < temperatures.length; i++)
            temperatures[i] = MaterialHeat.intensity((double) now - heat.patches().get(i).tick());
        BAKES.put(faces, new Bake(source, sourceFlags, charred, molten, temperatures, geometry));
        parts.add(geometry);
    }

    private record Bake(EnumMap<Direction, List<BakedQuad>> templates, int flags,
                        TextureAtlasSprite charred, TextureAtlasSprite molten, float[] temperatures,
                        Geometry geometry) {
        int weight() {
            int size = 1 + geometry.mesh.size();
            for (var group : templates.values()) size += group.size();
            return size;
        }

        boolean matches(EnumMap<Direction, List<BakedQuad>> source, int sourceFlags, Material.Baked particle,
                        TextureAtlasSprite soot, TextureAtlasSprite glow, MaterialHeat heat, long now) {
            if (flags != sourceFlags || charred != soot || molten != glow || !geometry.particleMaterial.equals(particle)
                    || heat.patches().size() != temperatures.length || !templates.equals(source)) return false;
            for (int i = 0; i < temperatures.length; i++) {
                if (temperatures[i] != MaterialHeat.intensity((double) now - heat.patches().get(i).tick()))
                    return false;
            }
            return true;
        }
    }

    private record Active(ClientLevel level, SectionPos section) {
    }

    private record Geometry(List<BakedQuad> mesh, Material.Baked particleMaterial,
                            int materialFlags) implements BlockStateModelPart {
        @Override
        public List<BakedQuad> getQuads(@Nullable Direction direction) {
            return direction == null ? mesh : List.of();
        }

        @Override
        public boolean useAmbientOcclusion() {
            return false;
        }
    }
}
