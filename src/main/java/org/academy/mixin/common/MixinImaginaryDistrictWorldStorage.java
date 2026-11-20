package org.academy.mixin.common;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.WorldGenSettings;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.academy.AcademyCraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.Collections;
import java.util.LinkedHashMap;

@Mixin(LevelStorageSource.class)
abstract class MixinImaginaryDistrictWorldStorage {
    @Unique
    private static final ResourceKey<LevelStem> academy$legacyDistrict =
            ResourceKey.create(Registries.LEVEL_STEM, AcademyCraft.academy("imaginary_district"));

    // Existing saves bake their stored dimension stems together with the current datapack registries.
    @ModifyVariable(method = "getLevelDataAndDimensions", at = @At("STORE"), ordinal = 0)
    private static WorldGenSettings academy$removeLegacyDistrict(WorldGenSettings settings) {
        var dimensions = settings.dimensions().dimensions();
        if (!dimensions.containsKey(academy$legacyDistrict)) return settings;
        var active = new LinkedHashMap<>(dimensions);
        active.remove(academy$legacyDistrict);
        var migrated = new WorldGenSettings(settings.options(), new WorldDimensions(Collections.unmodifiableMap(active)));
        migrated.setDirty();
        return migrated;
    }
}
