package org.academy.internal.server.ability;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.academy.api.common.ability.Skill;
import org.academy.api.server.ability.SkillTuning;
import org.academy.internal.server.config.AbilityConfig;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

public final class SkillTuningCore implements SkillTuning.Provider {
    private static final float MAX_MULTIPLIER = 4.0f;
    private static final int MAX_ITERATION_TICKS = 20 * 60;

    @Override
    public Optional<SkillTuning.Entry> entry(MinecraftServer server, String skillId) {
        return entry(config(server), skillId);
    }

    @Override
    public boolean skillEnabled(MinecraftServer server, String skillId) {
        return isSkillEnabled(config(server), skillId);
    }

    @Override
    public float globalDamageMultiplier(MinecraftServer server) {
        var config = config(server);
        return config == null ? 1.0f : config.damageMultiplier;
    }

    @Override
    public float maxHealthDamageMultiplier(MinecraftServer server, String skillId) {
        var settings = settings(config(server), skillId);
        return settings == null ? 1.0f : settings.maxHealthDamageMultiplier;
    }

    @Override
    public boolean allowsMaxHealthDamage(MinecraftServer server, String skillId) {
        var settings = settings(config(server), skillId);
        return settings == null || settings.advanced.maxHealthDamage;
    }

    @Override
    public boolean allowDisarmPlayers(MinecraftServer server, String skillId) {
        var settings = settings(config(server), skillId);
        return settings != null && settings.advanced.disarmPlayers;
    }

    public static float rangeMultiplier(@Nullable AbilityConfig config, @Nullable String skillId) {
        return clampMultiplier(entry(config, skillId).map(SkillTuning.Entry::rangeMultiplier).orElse(1.0f));
    }

    public static int maxStacks(@Nullable AbilityConfig config, Skill skill, int fallback) {
        return maxStacks(config, path(skill), fallback);
    }

    public static int maxStacks(@Nullable AbilityConfig config, @Nullable String skillId, int fallback) {
        int configured = entry(config, skillId).map(SkillTuning.Entry::maxStacks)
                .orElse(SkillTuning.USE_DEFAULT);
        if (configured < 0) return fallback;
        return Math.min(configured, 512);
    }

    public static boolean allowBlockDestruction(@Nullable AbilityConfig config, Skill skill) {
        return entry(config, path(skill)).map(SkillTuning.Entry::blockDestruction).orElse(true);
    }

    public static float globalDamageMultiplier(@Nullable AbilityConfig config) {
        return config == null ? 1.0f : clampMultiplier(config.damageMultiplier);
    }

    public static float damageMultiplier(@Nullable AbilityConfig config, @Nullable String skillId) {
        var local = clampMultiplier(entry(config, skillId).map(SkillTuning.Entry::damageMultiplier).orElse(1.0f));
        return local * globalDamageMultiplier(config);
    }

    public static float costMultiplier(@Nullable AbilityConfig config, @Nullable String skillId) {
        return clampMultiplier(entry(config, skillId).map(SkillTuning.Entry::costMultiplier).orElse(1.0f));
    }

    public static int iterationTicks(@Nullable AbilityConfig config, @Nullable String skillId, int fallback) {
        int configured = entry(config, skillId).map(SkillTuning.Entry::iterationTicks)
                .orElse(SkillTuning.USE_DEFAULT);
        return configured == SkillTuning.USE_DEFAULT
                ? fallback : Math.clamp(configured, 0, MAX_ITERATION_TICKS);
    }

    public static boolean isSkillEnabled(@Nullable AbilityConfig config, @Nullable String skillId) {
        var settings = settings(config, skillId);
        return settings == null || settings.enabled;
    }

    public static boolean allowBlockDestruction(@Nullable AbilityConfig config, @Nullable String skillId) {
        return entry(config, skillId).map(SkillTuning.Entry::blockDestruction).orElse(true);
    }

    public static boolean allowDisarmPlayers(@Nullable AbilityConfig config, @Nullable String skillId) {
        var settings = settings(config, skillId);
        return settings != null && settings.advanced.disarmPlayers;
    }

    public static float maxHealthDamageMultiplier(@Nullable AbilityConfig config, @Nullable String skillId) {
        var settings = settings(config, skillId);
        return clampMultiplier(settings == null ? 1.0f : settings.maxHealthDamageMultiplier);
    }

    public static boolean allowsMaxHealthDamage(@Nullable AbilityConfig config, @Nullable String skillId) {
        var settings = settings(config, skillId);
        return settings == null || settings.advanced.maxHealthDamage;
    }

    public static float scaleMaxHealthDamage(@Nullable AbilityConfig config, @Nullable String skillId,
                                             float maxHealthDamage) {
        if (!Float.isFinite(maxHealthDamage) || maxHealthDamage <= 0.0f) return 0.0f;
        if (!allowsMaxHealthDamage(config, skillId)) return 0.0f;
        var multiplier = maxHealthDamageMultiplier(config, skillId);
        return Float.isFinite(multiplier) ? Math.max(0.0f, maxHealthDamage * multiplier) : maxHealthDamage;
    }

    public static SkillTuning.SyncPacket snapshot(@Nullable AbilityConfig config) {
        if (config == null) return new SkillTuning.SyncPacket(Map.of(), 1.0f);
        var resolved = new HashMap<String, SkillTuning.Entry>();
        for (var group : config.skills.values()) {
            for (var entry : group.entrySet()) {
                resolved.put(entry.getKey(), entry(entry.getValue()));
            }
        }
        var base = SkillTuning.CategoryTuningSnapshot.DEFAULT;
        var electro = config.electromaster;
        var air = config.aeromanip;
        var tuning = new SkillTuning.CategoryTuningSnapshot(
                base.mentalStuporCostPerTarget(), base.impressionManipulationCostPerTarget(),
                base.commandPositioningCostPerTarget(), base.mentalTakeoverOccupation(), base.mentalIntrusionMaxDistance(),
                electro.paralysisDamageEnabled, electro.paralysisMinimumDamage, electro.paralysisMaxHealthFraction,
                air.compressedAirCapacity, air.compressedAirRecoveryPerTick
        ).withExtensions(config);
        return new SkillTuning.SyncPacket(resolved, clampMultiplier(config.damageMultiplier), tuning);
    }

    @EventBusSubscriber
    public static final class Events {
        private Events() {
        }

        @SubscribeEvent
        public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) {
                MisakaNetworkServer.send(player, snapshot(config(player.serverLevel().getServer())));
            }
        }
    }

    private static Optional<SkillTuning.Entry> entry(@Nullable AbilityConfig config, @Nullable String skillId) {
        var settings = settings(config, skillId);
        if (settings == null) return Optional.empty();
        return Optional.of(entry(settings));
    }

    private static SkillTuning.Entry entry(AbilityConfig.SkillSettings settings) {
        return new SkillTuning.Entry(
                settings.enabled,
                clampMultiplier(settings.damageMultiplier),
                clampMultiplier(settings.rangeMultiplier),
                clampMultiplier(settings.costMultiplier),
                settings.iterationTicks,
                settings.maxStacks,
                settings.advanced.blockDestruction,
                clampMultiplier(settings.maxHealthDamageMultiplier),
                settings.advanced.maxHealthDamage,
                settings.floatMap
        );
    }

    private static AbilityConfig.@Nullable SkillSettings settings(
            @Nullable AbilityConfig config, @Nullable String skillId) {
        if (config == null || skillId == null) return null;
        return config.skillSettings(skillId);
    }

    private static @Nullable AbilityConfig config(@Nullable MinecraftServer server) {
        if (server == null) return null;
        var academyServer = server.getAcademyCraftServer();
        return academyServer.getAbilityConfig();
    }

    private static @Nullable String path(@Nullable Skill skill) {
        return skill == null ? null : skill.getKey().getPath();
    }

    private static float clampMultiplier(float value) {
        return Float.isFinite(value) ? Math.clamp(value, 0.0f, MAX_MULTIPLIER) : 1.0f;
    }

    @Override
    public int miningLevel(MinecraftServer server, String skillId) {
        var value = settings(config(server), skillId);
        return value == null ? 3 : Math.clamp(value.advanced.miningLevel, 0, 3);
    }

    @Override
    public int halfChargeMiningLevel(MinecraftServer server, String skillId) {
        var value = settings(config(server), skillId);
        return value == null ? 0 : Math.clamp(value.advanced.halfChargeMiningLevel, 0, 3);
    }
}
