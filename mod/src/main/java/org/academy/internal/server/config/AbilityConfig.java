package org.academy.internal.server.config;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.TypeAdapter;
import com.google.gson.annotations.SerializedName;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.common.registries.Registries;
import org.academy.api.server.ability.AbilitySettings;
import org.academy.api.server.ability.SkillTuning;
import org.academy.internal.common.ability.electromaster.LevitationTuning;
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

public class AbilityConfig implements AbilitySettings {
    public static final String KEY = "ability";

    private static final String UNCATEGORIZED = "uncategorized";

    @SerializedName("skills")
    public final Map<String, Map<String, SkillSettings>> skills = new TreeMap<>();
    @SerializedName("aeromanip")
    public final AeromanipSettings aeromanip = new AeromanipSettings();
    @SerializedName("electromaster")
    public final ElectromasterSettings electromaster = new ElectromasterSettings();
    @SerializedName("proficiency")
    public final ProficiencySettings proficiency = new ProficiencySettings();

    @SerializedName("damageMultiplier")
    public float damageMultiplier = 1.0f;

    private static final Map<String, String> LEGACY_SKILL_IDS = Map.of(
            "air_cushion", "laminar_buffer",
            "breathing_film", "breathing_bubble",
            "pressure_lock", "turbulent_cavitation",
            "atmosphere_blast_gun", "rejecting_wind",
            "wind_corridor", "high_speed_jet",
            "atmospheric_dominion", "adiabatic_compression"
    );

    private static final Map<String, String> CORE_CATEGORY_FALLBACK = Map.ofEntries(
            entry("airflow_jet", "aeromanip"), entry("laminar_buffer", "aeromanip"),
            entry("flow_sense", "aeromanip"), entry("breathing_bubble", "aeromanip"),
            entry("pneumatic_grasp", "aeromanip"), entry("tailwind_field", "aeromanip"),
            entry("atmosphere_shield", "aeromanip"), entry("laminar_cutter", "aeromanip"),
            entry("rejecting_wind", "aeromanip"), entry("vortex_pull", "aeromanip"),
            entry("high_speed_jet", "aeromanip"), entry("turbulent_cavitation", "aeromanip"),
            entry("flight", "aeromanip"), entry("vacuum_domain", "aeromanip"),
            entry("adiabatic_compression", "aeromanip"),
            entry("kinetic_energy_applied", "accelerator"), entry("plasma_generation", "accelerator"),
            entry("bloodflow_reverse", "accelerator"), entry("black_wing", "accelerator"),
            entry("white_wing", "accelerator"), entry("platinum_wing", "accelerator"),
            entry("railgun", "electromaster"), entry("ball_lightning", "electromaster"),
            entry("forced_evolution", "electromaster"), entry("thunderclap", "electromaster"), entry("lightning_storm", "electromaster"),
            entry("mining_beam", "meltdowner"), entry("scatter_bomb", "meltdowner"),
            entry("particle_wave_cannon", "meltdowner"),
            entry("single_high_speed_electron_beam", "meltdowner"),
            entry("disintegrate", "meltdowner"), entry("auto_cruise_beam_cannon", "meltdowner"),
            entry("self_teleport", "teleport"), entry("disarm", "teleport")
    );

    private static Map.Entry<String, String> entry(String skill, String category) {
        return Map.entry(skill, category);
    }

    private static final Set<String> EXTENSIONS = ConcurrentHashMap.newKeySet();
    private final transient JsonObject extensions = new JsonObject();

    public static void registerExtension(String key) {
        EXTENSIONS.add(key);
    }

    public <T> T extension(String key, Class<T> type, Supplier<T> defaults) {
        if (!EXTENSIONS.contains(key)) throw new IllegalArgumentException(key);
        var gson = new Gson();
        if (!extensions.has(key)) extensions.add(key, gson.toJsonTree(defaults.get()));
        var value = gson.fromJson(extensions.get(key), type);
        return value == null ? defaults.get() : value;
    }

    public @Nullable SkillSettings skillSettings(@Nullable String skillId) {
        if (skillId == null) return null;
        var settings = findSkill(skillId);
        return settings != null ? settings : findSkill(LEGACY_SKILL_IDS.get(skillId));
    }

    private @Nullable SkillSettings findSkill(@Nullable String skillId) {
        if (skillId == null) return null;
        for (var group : skills.values()) {
            var settings = group.get(skillId);
            if (settings != null) return settings;
        }
        return null;
    }

    public Map<String, SkillSettings> group(@Nullable String category) {
        return skills.computeIfAbsent(category == null ? UNCATEGORIZED : category, unused -> new LinkedHashMap<>());
    }

    public SkillSettings ensureSkill(String category, String skillPath) {
        return group(category).computeIfAbsent(skillPath, unused -> new SkillSettings());
    }

    public SkillSettings seed(String skillPath) {
        var existing = skillSettings(skillPath);
        return existing != null ? existing : ensureSkill(categoryOf(skillPath), skillPath);
    }

    static Set<String> blockDestructionGatePaths() {
        var paths = new HashSet<String>();
        for (var id : DestroyBlocksSetting.destructiveSkillIds()) {
            paths.add(id.substring(id.indexOf(':') + 1));
        }
        return paths;
    }

    static Set<String> maxHealthDamageGatePaths() {
        return SkillTuning.maxHealthDamageSkillIds();
    }

    static Set<String> disarmGatePaths() {
        return Set.of("disarm");
    }

    static String categoryOf(String skillPath) {
        var resolved = categoryFromRegistry(skillPath);
        return resolved != null
                ? resolved
                : CORE_CATEGORY_FALLBACK.getOrDefault(skillPath, UNCATEGORIZED);
    }

    private static @Nullable String categoryFromRegistry(String skillPath) {
        try {
            for (var skill : Registries.SKILLS) {
                if (skill.getKey().getPath().equals(skillPath)) {
                    var categoryKey = Registries.ABILITY_CATEGORIES.getKey(skill.getCategory());
                    if (categoryKey != null) return categoryKey.getPath();
                }
            }
        } catch (Throwable ignored) {

        }
        return null;
    }

    void migrateLegacySkillKeys() {
        for (var groupEntry : List.copyOf(skills.entrySet())) {
            var groupName = groupEntry.getKey();
            var group = groupEntry.getValue();
            if (group == null) {
                skills.remove(groupName);
                continue;
            }
            for (var skillEntry : List.copyOf(group.entrySet())) {
                migrateFloatMap(skillEntry.getValue());
            }
        }
    }

    private static boolean looksLikeSkillSettings(JsonObject object) {
        return object.has("floatMap") || object.has("booleanMap")
                || object.has("advanced") || object.has("damageMultiplier")
                || object.has("rangeMultiplier") || object.has("costMultiplier")
                || object.has("maxHealthDamageMultiplier") || object.has("iterationTicks")
                || object.has("maxStacks") || object.has("enabled");
    }

    private static void migrateFloatMap(@Nullable SkillSettings settings) {
        if (settings == null) return;
        if (settings.damageMultiplier == 1.0f) {
            settings.damageMultiplier = settings.floatMap.getOrDefault(
                    "damageMultiplier", settings.damageMultiplier);
        }
        if (settings.rangeMultiplier == 1.0f) {
            settings.rangeMultiplier = settings.floatMap.getOrDefault(
                    "rangeMultiplier", settings.rangeMultiplier);
        }
        if (settings.costMultiplier == 1.0f) {
            settings.costMultiplier = settings.floatMap.getOrDefault(
                    "cpMultiplier", settings.costMultiplier);
        }
        settings.floatMap.remove("damageMultiplier");
        settings.floatMap.remove("rangeMultiplier");
        settings.floatMap.remove("cpMultiplier");
    }

    public static class ProficiencySettings {
        @SerializedName("enabled")
        public boolean enabled = true;
        @SerializedName("allowMiningBeamSmelting")
        public boolean allowMiningBeamSmelting = true;
        @SerializedName("allowAreaTeleportTransforms")
        public boolean allowAreaTeleportTransforms = true;
        @SerializedName("allowAreaTeleportSwap")
        public boolean allowAreaTeleportSwap = true;
        @SerializedName("allowMentalTakeoverExtendedControls")
        public boolean allowMentalTakeoverExtendedControls = true;
        @SerializedName("maxAreaTeleportAxis")
        public int maxAreaTeleportAxis = 40;
        @SerializedName("maxCapturedProjectiles")
        public int maxCapturedProjectiles = 16;
        @SerializedName("maxBonusEntitiesPerTick")
        public int maxBonusEntitiesPerTick = 96;
    }

    public static class AeromanipSettings {
        @SerializedName("compressedAirCapacity")
        public int compressedAirCapacity = 128;
        @SerializedName("compressedAirRecoveryPerTick")
        public float compressedAirRecoveryPerTick = 4.0f;
        @SerializedName("pvpForceMultiplier")
        public float pvpForceMultiplier = 0.5f;
        @SerializedName("pvpControlDurationMultiplier")
        public float pvpControlDurationMultiplier = 0.4f;
        @SerializedName("maxPlacedFieldsPerPlayer")
        public int maxPlacedFieldsPerPlayer = 1;
        @SerializedName("allowSoftBlockInteraction")
        public boolean allowSoftBlockInteraction = true;
    }

    public static class ElectromasterSettings {
        @SerializedName("paralysisDamageEnabled")
        public boolean paralysisDamageEnabled = true;
        @SerializedName("paralysisMinimumDamage")
        public float paralysisMinimumDamage = 2.0f;

        @SerializedName("paralysisMaxHealthFraction")
        public float paralysisMaxHealthFraction = 0.01f;

        @SerializedName("levitationRestClearance")
        public float levitationRestClearance = 1.5f;

        @SerializedName("levitationInputClearanceOffset")
        public float levitationInputClearanceOffset = 4.0f;

        @SerializedName("levitationFollowGain")
        public float levitationFollowGain = 0.40f;

        @SerializedName("levitationMaxClimbSpeed")
        public float levitationMaxClimbSpeed = 0.50f;

        @SerializedName("levitationMaxDescentSpeed")
        public float levitationMaxDescentSpeed = 0.30f;

        @SerializedName("levitationInputVerticalSpeed")
        public float levitationInputVerticalSpeed = 0.30f;

        @SerializedName("levitationSinkSpeed")
        public float levitationSinkSpeed = 0.25f;

        @SerializedName("levitationGraceSpeedFactor")
        public float levitationGraceSpeedFactor = 0.60f;

        @SerializedName("levitationMaxSupportSamples")
        public int levitationMaxSupportSamples = 1152;

        @SerializedName("levitationGraceTicks")
        public int levitationGraceTicks = 6;

        public float paralysisDamage(float maximumHealth) {
            if (!paralysisDamageEnabled) return 0.0f;
            var minimum = Float.isFinite(paralysisMinimumDamage)
                    ? Math.max(0.0f, paralysisMinimumDamage) : 2.0f;
            var fraction = Float.isFinite(paralysisMaxHealthFraction)
                    ? Math.clamp(paralysisMaxHealthFraction, 0.0f, 1.0f) : 0.01f;
            return Math.max(minimum, Float.isFinite(maximumHealth)
                    ? Math.max(0.0f, maximumHealth) * fraction : 0.0f);
        }

        public LevitationTuning levitation() {
            return new LevitationTuning(
                    levitationRestClearance, levitationInputClearanceOffset, levitationFollowGain,
                    levitationMaxClimbSpeed, levitationMaxDescentSpeed, levitationInputVerticalSpeed,
                    levitationSinkSpeed, levitationGraceSpeedFactor,
                    levitationMaxSupportSamples, levitationGraceTicks);
        }
    }

    public static class SkillSettings {
        public static final int USE_DEFAULT = -1;

        @SerializedName("enabled")
        public boolean enabled = true;
        @SerializedName("damageMultiplier")
        public float damageMultiplier = 1.0f;
        @SerializedName("rangeMultiplier")
        public float rangeMultiplier = 1.0f;
        @SerializedName("costMultiplier")
        public float costMultiplier = 1.0f;

        @SerializedName("maxHealthDamageMultiplier")
        public float maxHealthDamageMultiplier = 1.0f;
        @SerializedName("iterationTicks")
        public int iterationTicks = USE_DEFAULT;
        @SerializedName("maxStacks")
        public int maxStacks = USE_DEFAULT;
        @SerializedName("advanced")
        public final AdvancedSettings advanced = new AdvancedSettings();

        @SerializedName("booleanMap")
        public final Map<String, Boolean> booleanMap = new HashMap<>();

        @SerializedName("floatMap")
        public final Map<String, Float> floatMap = new HashMap<>();

        public static class AdvancedSettings {
            public int miningLevel = 3;
            public int halfChargeMiningLevel = 0;
            @SerializedName("blockDestruction")
            public boolean blockDestruction = true;

            @SerializedName("maxHealthDamage")
            public boolean maxHealthDamage = true;

            @SerializedName("disarmPlayers")
            public boolean disarmPlayers = false;
        }
    }

    public static class Action implements TypeHandler<AbilityConfig> {
        public static final TypeHandler<AbilityConfig> INSTANCE = new Action();

        private Action() {
        }

        @Override
        public AbilityConfig getDefault() {
            var defaultConfig = new AbilityConfig();

            defaultConfig.seed("single_high_speed_electron_beam")
                    .floatMap.put("attackDelayTicks", 10.0f);

            defaultConfig.seed("pneumatic_grasp").floatMap.put("compressedAirPerInterval", 2.0f);
            defaultConfig.seed("atmosphere_shield").floatMap.put("compressedAirPerEffect", 8.0f);
            defaultConfig.seed("high_speed_jet").floatMap.put("maximumNozzles", 8.0f);
            defaultConfig.seed("flight").floatMap.put("compressedAirPerInterval", 2.0f);
            defaultConfig.seed("flight").floatMap.put("compressedAirIntervalTicks", 20.0f);
            defaultConfig.seed("vacuum_domain").floatMap.put("compressedAirPerInterval", 8.0f);
            defaultConfig.seed("vacuum_domain").floatMap.put("compressedAirIntervalTicks", 10.0f);
            defaultConfig.seed("adiabatic_compression").floatMap.put("compressedAirPerInterval", 8.0f);
            defaultConfig.seed("adiabatic_compression").floatMap.put("compressedAirIntervalTicks", 10.0f);
            defaultConfig.seed("adiabatic_compression").floatMap.put("damagePerStack", 0.5f);

            for (var skillId : DestroyBlocksSetting.destructiveSkillIds()) {
                defaultConfig.seed(skillId.substring(skillId.indexOf(':') + 1));
            }

            for (var path : SkillTuning.maxHealthDamageSkillIds()) {
                defaultConfig.seed(path);
            }

            defaultConfig.seed("disarm");

            return defaultConfig;
        }

        @Override
        public TypeAdapter<AbilityConfig> getAdapter(Gson gson) {
            var delegate = gson.getAdapter(AbilityConfig.class);
            return new TypeAdapter<>() {
                @Override
                public void write(JsonWriter out, @Nullable AbilityConfig value)
                        throws IOException {
                    if (value == null) {
                        out.nullValue();
                        return;
                    }

                    gson.toJson(toTrimmedTree(gson, value), out);
                }

                @Override
                public AbilityConfig read(JsonReader in)
                        throws IOException {
                    var element = JsonParser.parseReader(in);

                    if (element.isJsonObject()) {
                        var root = element.getAsJsonObject();
                        for (var key : List.of("skills", "aeromanip", "electromaster", "proficiency")) {
                            if (root.has(key) && root.get(key).isJsonNull()) root.remove(key);
                        }
                        if (root.has("skills") && root.get("skills").isJsonObject()) {
                            regroupFlatSkills(root);
                            removeNullSettings(root.getAsJsonObject("skills"));
                        }
                    }
                    var config = delegate.fromJsonTree(element);
                    if (config != null) {
                        config.migrateLegacySkillKeys();
                        config.skills.replaceAll((name, group) -> new LinkedHashMap<>(group));
                        config.seed("mining_beam");
                        config.seed("particle_wave_cannon");
                        config.seed("single_high_speed_electron_beam");
                        config.seed("laminar_cutter");
                        var values = element.getAsJsonObject();
                        for (var key : EXTENSIONS) {
                            if (values.has(key)) config.extensions.add(key, values.get(key).deepCopy());
                        }
                    }
                    return config;
                }
            };
        }

        private static JsonObject toTrimmedTree(
                Gson gson, AbilityConfig config) {
            var root = new JsonObject();

            root.addProperty("damageMultiplier", config.damageMultiplier);
            root.add("aeromanip", gson.toJsonTree(config.aeromanip));
            root.add("electromaster", gson.toJsonTree(config.electromaster));
            config.extensions.entrySet().forEach(entry -> root.add(entry.getKey(), entry.getValue().deepCopy()));
            root.add("proficiency", gson.toJsonTree(config.proficiency));

            var blockGates = blockDestructionGatePaths();
            var maxHealthGates = maxHealthDamageGatePaths();
            var disarmGates = disarmGatePaths();

            var skills = new JsonObject();

            for (var groupName : new TreeSet<>(config.skills.keySet())) {
                var group = config.skills.get(groupName);
                if (group == null) continue;
                var groupJson = new JsonObject();
                for (var skillPath : new TreeSet<>(group.keySet())) {
                    var settings = group.get(skillPath);
                    if (settings == null) continue;
                    var settingsJson = skillToTrimmedTree(gson, settings,
                            blockGates.contains(skillPath),
                            maxHealthGates.contains(skillPath),
                            disarmGates.contains(skillPath));
                    if (!settingsJson.isEmpty()) groupJson.add(skillPath, settingsJson);
                }
                if (!groupJson.isEmpty()) skills.add(groupName, groupJson);
            }
            if (!skills.isEmpty()) root.add("skills", skills);
            return root;
        }

        private static JsonObject skillToTrimmedTree(
                Gson gson, SkillSettings settings,
                boolean blockGate, boolean maxHealthGate, boolean disarmGate) {
            var json = new JsonObject();
            if (!settings.enabled) json.addProperty("enabled", false);
            if (settings.damageMultiplier != 1.0f) json.addProperty("damageMultiplier", settings.damageMultiplier);
            if (settings.rangeMultiplier != 1.0f) json.addProperty("rangeMultiplier", settings.rangeMultiplier);
            if (settings.costMultiplier != 1.0f) json.addProperty("costMultiplier", settings.costMultiplier);
            if (settings.maxHealthDamageMultiplier != 1.0f) {
                json.addProperty("maxHealthDamageMultiplier", settings.maxHealthDamageMultiplier);
            }
            if (settings.iterationTicks != SkillSettings.USE_DEFAULT) {
                json.addProperty("iterationTicks", settings.iterationTicks);
            }
            if (settings.maxStacks != SkillSettings.USE_DEFAULT) {
                json.addProperty("maxStacks", settings.maxStacks);
            }

            var advanced = new JsonObject();
            if (blockGate || settings.advanced.miningLevel != 3) advanced.addProperty("miningLevel", settings.advanced.miningLevel);
            if (blockGate || settings.advanced.halfChargeMiningLevel != 0) advanced.addProperty("halfChargeMiningLevel", settings.advanced.halfChargeMiningLevel);

            if (blockGate || !settings.advanced.blockDestruction) {
                advanced.addProperty("blockDestruction", settings.advanced.blockDestruction);
            }
            if (maxHealthGate || !settings.advanced.maxHealthDamage) {
                advanced.addProperty("maxHealthDamage", settings.advanced.maxHealthDamage);
            }
            if (disarmGate || settings.advanced.disarmPlayers) {
                advanced.addProperty("disarmPlayers", settings.advanced.disarmPlayers);
            }
            if (!advanced.isEmpty()) json.add("advanced", advanced);

            if (!settings.booleanMap.isEmpty()) json.add("booleanMap", gson.toJsonTree(settings.booleanMap));
            if (!settings.floatMap.isEmpty()) json.add("floatMap", gson.toJsonTree(settings.floatMap));
            return json;
        }

        private static void removeNullSettings(JsonObject settings) {
            var values = settings.asMap().values();
            values.removeIf(JsonElement::isJsonNull);
            for (var value : values) {
                if (value.isJsonObject()) removeNullSettings(value.getAsJsonObject());
            }
        }

        private static void regroupFlatSkills(JsonObject root) {
            var flat = root.getAsJsonObject("skills");
            if (!hasFlatSkillEntries(flat)) return;
            var grouped = new JsonObject();
            for (var entry : flat.entrySet()) {
                if (!entry.getValue().isJsonObject()
                        || !looksLikeSkillSettings(entry.getValue().getAsJsonObject())) continue;
                var category = categoryOf(entry.getKey());
                var group = grouped.has(category)
                        ? grouped.getAsJsonObject(category) : new JsonObject();
                group.add(entry.getKey(), entry.getValue());
                grouped.add(category, group);
            }
            root.add("skills", grouped);
        }

        private static boolean hasFlatSkillEntries(JsonObject skills) {
            for (var entry : skills.entrySet()) {
                if (entry.getValue().isJsonObject() && looksLikeSkillSettings(entry.getValue().getAsJsonObject())) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public Class<AbilityConfig> getTypeClass() {
            return AbilityConfig.class;
        }
    }
}
