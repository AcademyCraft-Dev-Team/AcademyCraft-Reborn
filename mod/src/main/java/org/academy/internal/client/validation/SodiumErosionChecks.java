package org.academy.internal.client.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import org.academy.AcademyCraft;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

final class SodiumErosionChecks {
    private SodiumErosionChecks() {
    }

    private static Class<?> sodium(String name) throws ClassNotFoundException {
        return Class.forName("net.caffeinemc.mods.sodium.client." + name);
    }

    static void verify(ClientLevel level, BlockPos pos, List<ErosionLightingChecks.Vertex> expected) {
        try {
            var section = SectionPos.of(pos);
            var sliceType = sodium("world.LevelSlice");
            var cacheType = sodium("world.cloned.ClonedChunkSectionCache");
            var cache = cacheType.getConstructor(Level.class).newInstance(level);
            var context = sliceType.getMethod("prepare", Level.class, SectionPos.class, cacheType).invoke(null, level, section, cache);
            var slice = (BlockAndTintGetter) sliceType.getConstructor(ClientLevel.class).newInstance(level);
            sliceType.getMethod("copyData", context.getClass()).invoke(slice, context);
            try {
                compare(slice, pos, expected);
            } finally {
                sliceType.getMethod("reset").invoke(slice);
            }
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static void compare(BlockAndTintGetter slice, BlockPos pos, List<ErosionLightingChecks.Vertex> expected)
            throws ReflectiveOperationException {
        var mc = Minecraft.getInstance();
        var state = slice.getBlockState(pos);
        var cache = sodium("model.light.data.ArrayLightDataCache").getConstructor(BlockAndTintGetter.class).newInstance(slice);
        cache.getClass().getMethod("reset", SectionPos.class).invoke(cache, SectionPos.of(pos));
        var lights = sodium("model.light.LightPipelineProvider").getConstructor(sodium("model.light.data.LightDataAccess")).newInstance(cache);
        var colors = sodium("model.color.ColorProviderRegistry").getConstructor(BlockColors.class).newInstance(mc.getBlockColors());
        var renderer = sodium("render.chunk.compile.pipeline.BlockRenderer").getConstructor(colors.getClass(), lights.getClass())
                .newInstance(colors, lights);
        var base = sodium("render.model.AbstractBlockRenderContext");
        for (var entry : Map.of("level", slice, "slice", slice, "state", state, "pos", pos, "useAmbientOcclusion", true).entrySet()) {
            var field = base.getDeclaredField(entry.getKey());
            field.setAccessible(true);
            field.set(renderer, entry.getValue());
        }
        var lightField = base.getDeclaredField("quadLightData");
        lightField.setAccessible(true);
        var data = lightField.get(renderer);
        var brightness = (float[]) data.getClass().getField("br").get(data);
        var mutable = sodium("render.model.MutableQuadViewImpl");
        var mode = sodium("model.light.LightMode");
        var shadeMode = sodium("render.model.SodiumShadeMode");
        var shade = base.getDeclaredMethod("shadeQuad", mutable, mode, boolean.class, shadeMode);
        shade.setAccessible(true);
        var actual = new ArrayList<ErosionLightingChecks.Vertex>();
        Consumer<Object> emit = quad -> {
            try {
                if (mutable.getMethod("sodium$getLightFace").invoke(quad) != Direction.UP
                        || (float) mutable.getMethod("sodium$getY", int.class).invoke(quad, 0) != .5f) return;
                shade.invoke(renderer, quad, mode.getField("FLAT").get(null), false, shadeMode.getField("ENHANCED").get(null));
                for (int i = 0; i < 4; i++) {
                    int light = (int) mutable.getMethod("sodium$getLight", int.class).invoke(quad, i);
                    actual.add(new ErosionLightingChecks.Vertex((int) (brightness[i] * 255), light));
                }
            } catch (ReflectiveOperationException failure) {
                throw new AssertionError(failure);
            }
        };
        var parts = new ArrayList<BlockStateModelPart>();
        mc.getModelManager().getBlockStateModelSet().get(state).collectParts(slice, pos, state, RandomSource.create(state.getSeed(pos)), parts);
        var buffer = base.getMethod("bufferDefaultModel", BlockStateModelPart.class, Predicate.class, Consumer.class);
        for (var part : parts) buffer.invoke(renderer, part, (Predicate<Direction>) direction -> false, emit);
        if (!expected.equals(actual)) throw new AssertionError("Sodium cut " + actual + " vs " + expected);
        AcademyCraft.getLogger().info("EROSION_SODIUM_PASSED cut={}", actual);
    }
}
