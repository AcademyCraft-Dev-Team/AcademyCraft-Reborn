package org.academy.addon.common.mentalout.config;

import com.google.gson.annotations.SerializedName;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import org.academy.api.server.ability.AbilitySettings;
import org.academy.api.server.ability.SkillTuning;
import org.academy.api.server.vanilla.MinecraftServerContext;

import static org.academy.AcademyServices.ABILITIES;

public final class MentaloutConfig {
    private MentaloutConfig() {
    }

    public static SkillTuning.CategoryTuningSnapshot categoryTuning(
            AbilitySettings config, SkillTuning.CategoryTuningSnapshot base
    ) {
        var mental = config.extension("mentalout", MentaloutSettings.class, MentaloutSettings::new);
        return new SkillTuning.CategoryTuningSnapshot(
                mental.mentalStuporCostPerTarget, mental.impressionManipulationCostPerTarget,
                mental.commandPositioningCostPerTarget, mental.mentalTakeoverOccupation, mental.mentalIntrusionMaxDistance,
                base.paralysisDamageEnabled(), base.paralysisMinimumDamage(), base.paralysisMaxHealthFraction(),
                base.compressedAirCapacity(), base.compressedAirRecoveryPerTick()
        );
    }

    public static boolean allowPlayerRoster(ServerPlayer player) {
        return settings(player).allowPlayerRoster;
    }

    public static boolean allowMentalTakeover(ServerPlayer player) {
        return settings(player).allowMentalTakeover;
    }

    public static float mentalInterventionCost(ServerPlayer player) {
        return nonNegative(settings(player).mentalInterventionCost, 10.0f);
    }

    public static float targetMisidentificationCost(ServerPlayer player) {
        return nonNegative(settings(player).targetMisidentificationCost, 40.0f);
    }

    public static float mentalStuporCost(ServerPlayer player) {
        return nonNegative(settings(player).mentalStuporCostPerTarget, 10.0f);
    }

    public static float impressionManipulationCost(ServerPlayer player) {
        return nonNegative(settings(player).impressionManipulationCostPerTarget, 10.0f);
    }

    public static float commandPositioningCost(ServerPlayer player) {
        return nonNegative(settings(player).commandPositioningCostPerTarget, 10.0f);
    }

    public static float precisionStuporCost(ServerPlayer player) {
        return nonNegative(settings(player).precisionStuporCostPerTarget, 10.0f);
    }

    public static float precisionImpressionCost(ServerPlayer player) {
        return nonNegative(settings(player).precisionImpressionCostPerTarget, 10.0f);
    }

    public static float precisionMisidentificationCost(ServerPlayer player) {
        return nonNegative(settings(player).precisionMisidentificationCostPerTarget, 20.0f);
    }

    public static float precisionPathCost(ServerPlayer player) {
        return nonNegative(settings(player).precisionPathCostPerTarget, 5.0f);
    }

    public static float precisionViewCost(ServerPlayer player) {
        return nonNegative(settings(player).precisionViewCostPerTarget, 5.0f);
    }

    public static float precisionGuardCost(ServerPlayer player) {
        return nonNegative(settings(player).precisionGuardCostPerTarget, 10.0f);
    }

    public static float precisionSensoryCost(ServerPlayer player, int level) {
        var settings = settings(player);
        return switch (Mth.clamp(level, 0, 2)) {
            case 0 -> nonNegative(settings.precisionSensoryCostLevel0, 20.0f);
            case 1 -> nonNegative(settings.precisionSensoryCostLevel1, 15.0f);
            default -> nonNegative(settings.precisionSensoryCostLevel2, 10.0f);
        };
    }

    public static float precisionIntrusionCost(ServerPlayer player, int level) {
        var settings = settings(player);
        return switch (Mth.clamp(level, 0, 2)) {
            case 0 -> nonNegative(settings.precisionIntrusionCostLevel0, 20.0f);
            case 1 -> nonNegative(settings.precisionIntrusionCostLevel1, 15.0f);
            default -> nonNegative(settings.precisionIntrusionCostLevel2, 10.0f);
        };
    }

    public static float bossCostMultiplier(ServerPlayer player) {
        return Math.max(1.0f, finite(settings(player).bossCostMultiplier, 2.0f));
    }

    public static float playerControlCostMultiplier(ServerPlayer player) {
        return Math.max(1.0f, finite(settings(player).playerControlCostMultiplier, 3.0f));
    }

    public static float mentalTakeoverOccupation(ServerPlayer player) {
        return nonNegative(settings(player).mentalTakeoverOccupation, 100.0f);
    }

    public static float mentalIntrusionCost(ServerPlayer player, int level) {
        return scaled(settings(player).mentalIntrusionMaintenanceCost, 20.0f, level, 0.85f);
    }

    public static float sensoryDistortionCost(ServerPlayer player, int level) {
        return scaled(settings(player).sensoryDistortionMaintenanceCost, 30.0f, level, 5.0f / 6.0f);
    }

    public static double mentalIntrusionRange(ServerPlayer player, int level) {
        var maximum = Mth.clamp(finite(settings(player).mentalIntrusionRange, 32.0f), 1.0f, 32.0f);
        return maximum * switch (Mth.clamp(level, 0, 2)) {
            case 0 -> 0.5;
            case 1 -> 0.75;
            default -> 1.0;
        };
    }

    public static int playerIntrusionDuration(ServerPlayer player, int level) {
        var maximum = Mth.clamp(settings(player).playerIntrusionMaxTicks, 20, 200);
        return Math.max(20, Math.round(maximum * switch (Mth.clamp(level, 0, 2)) {
            case 0 -> 0.6f;
            case 1 -> 0.8f;
            default -> 1.0f;
        }));
    }

    public static int playerIntrusionCooldown(ServerPlayer player) {
        return Mth.clamp(settings(player).playerIntrusionCooldownTicks, 20, 1200);
    }

    public static double intrusionMaximumDistance(ServerPlayer player) {
        return Mth.clamp(finite(settings(player).mentalIntrusionMaxDistance, 96.0f), 16.0f, 256.0f);
    }

    private static MentaloutSettings settings(ServerPlayer player) {
        var server = player.level().getServer();
        if (!(server instanceof MinecraftServerContext context)) {
            return new MentaloutSettings();
        }
        var config = ABILITIES.settings(context);
        return config.extension("mentalout", MentaloutSettings.class, MentaloutSettings::new);
    }

    private static float nonNegative(float value, float fallback) {
        return Math.max(0.0f, finite(value, fallback));
    }

    private static float finite(float value, float fallback) {
        return Float.isFinite(value) ? value : fallback;
    }

    private static float scaled(float configured, float fallback, int level, float intermediateScale) {
        var base = nonNegative(configured, fallback);
        return base * switch (Mth.clamp(level, 0, 2)) {
            case 0 -> 1.0f;
            case 1 -> intermediateScale;
            default -> 0.7f;
        };
    }

    public static class MentaloutSettings {
        @SerializedName("allowPlayerRoster")
        public boolean allowPlayerRoster = true;
        @SerializedName("allowMentalTakeover")
        public boolean allowMentalTakeover = true;
        @SerializedName("mentalInterventionCost")
        public float mentalInterventionCost = 10.0f;
        @SerializedName("targetMisidentificationCost")
        public float targetMisidentificationCost = 40.0f;
        @SerializedName("mentalStuporCostPerTarget")
        public float mentalStuporCostPerTarget = 10.0f;
        @SerializedName("impressionManipulationCostPerTarget")
        public float impressionManipulationCostPerTarget = 10.0f;
        @SerializedName("commandPositioningCostPerTarget")
        public float commandPositioningCostPerTarget = 10.0f;
        @SerializedName("precisionStuporCostPerTarget")
        public float precisionStuporCostPerTarget = 10.0f;
        @SerializedName("precisionImpressionCostPerTarget")
        public float precisionImpressionCostPerTarget = 10.0f;
        @SerializedName("precisionMisidentificationCostPerTarget")
        public float precisionMisidentificationCostPerTarget = 20.0f;
        @SerializedName("precisionPathCostPerTarget")
        public float precisionPathCostPerTarget = 5.0f;
        @SerializedName("precisionViewCostPerTarget")
        public float precisionViewCostPerTarget = 5.0f;
        @SerializedName("precisionGuardCostPerTarget")
        public float precisionGuardCostPerTarget = 10.0f;
        @SerializedName("precisionSensoryCostLevel0")
        public float precisionSensoryCostLevel0 = 20.0f;
        @SerializedName("precisionSensoryCostLevel1")
        public float precisionSensoryCostLevel1 = 15.0f;
        @SerializedName("precisionSensoryCostLevel2")
        public float precisionSensoryCostLevel2 = 10.0f;
        @SerializedName("precisionIntrusionCostLevel0")
        public float precisionIntrusionCostLevel0 = 20.0f;
        @SerializedName("precisionIntrusionCostLevel1")
        public float precisionIntrusionCostLevel1 = 15.0f;
        @SerializedName("precisionIntrusionCostLevel2")
        public float precisionIntrusionCostLevel2 = 10.0f;
        @SerializedName("bossCostMultiplier")
        public float bossCostMultiplier = 2.0f;
        @SerializedName("playerControlCostMultiplier")
        public float playerControlCostMultiplier = 3.0f;
        @SerializedName("mentalTakeoverOccupation")
        public float mentalTakeoverOccupation = 100.0f;
        @SerializedName("mentalIntrusionMaintenanceCost")
        public float mentalIntrusionMaintenanceCost = 20.0f;
        @SerializedName("sensoryDistortionMaintenanceCost")
        public float sensoryDistortionMaintenanceCost = 30.0f;
        @SerializedName("mentalIntrusionRange")
        public float mentalIntrusionRange = 32.0f;
        @SerializedName("mentalIntrusionMaxDistance")
        public float mentalIntrusionMaxDistance = 96.0f;
        @SerializedName("playerIntrusionMaxTicks")
        public int playerIntrusionMaxTicks = 100;
        @SerializedName("playerIntrusionCooldownTicks")
        public int playerIntrusionCooldownTicks = 200;
    }
}
