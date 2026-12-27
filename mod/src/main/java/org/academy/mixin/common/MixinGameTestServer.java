package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.WorldLoader;
import net.minecraft.world.level.levelgen.WorldDimensions;
import org.academy.internal.common.structure.space.NativeStructureDimensions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.LinkedHashMap;

@Mixin(GameTestServer.class)
public abstract class MixinGameTestServer {
    @ModifyExpressionValue(method = "lambda$create$1", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/presets/WorldPreset;createWorldDimensions()Lnet/minecraft/world/level/levelgen/WorldDimensions;"))
    private static WorldDimensions academy$includeStructureStorage(
            WorldDimensions preset, @Local(argsOnly = true) WorldLoader.DataLoadContext context) {
        var dimensions = new LinkedHashMap<>(preset.dimensions());
        for (var entry : context.datapackDimensions().registryOrThrow(Registries.LEVEL_STEM).entrySet()) {
            var key = ResourceKey.create(Registries.DIMENSION, entry.getKey().location());
            if (NativeStructureDimensions.isStorageLevel(key)) dimensions.put(entry.getKey(), entry.getValue());
        }
        return new WorldDimensions(dimensions);
    }
}
