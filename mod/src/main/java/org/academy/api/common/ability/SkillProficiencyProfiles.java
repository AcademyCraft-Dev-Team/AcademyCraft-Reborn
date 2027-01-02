package org.academy.api.common.ability;

import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.academy.api.common.ability.SkillProficiencyProfile.CostKind.*;

public final class SkillProficiencyProfiles {
    private static final String PREFIX = "academy:";
    private static final Set<String> DECLARED_SKILLS = new HashSet<>(Set.of(
            "airflow_jet", "laminar_buffer", "flow_sense", "atmosphere_shield", "breathing_bubble",
            "pneumatic_grasp", "tailwind_field", "laminar_cutter", "rejecting_wind", "vortex_pull",
            "high_speed_jet", "turbulent_cavitation", "flight", "vacuum_domain", "adiabatic_compression",
            "vector_reflection", "reflection_filter", "vector_blast", "vector_accel", "vector_deviation",
            "kinetic_energy_applied", "kinetic_throw", "dir_strike", "bloodflow_reverse", "black_wing", "white_wing",
            "platinum_wing", "crossing_the_abyss", "storm_wing", "plasma_generation",
            "arc_generate", "magnet_manipulation", "mine_detect", "magnetic_weapon", "current_symbiosis",
            "bioelectric_operation", "electromagnetic_shield", "iron_sand_arsenal", "thunder_lance",
            "railgun", "ball_lightning", "current_recharge", "electrical_contact", "lightning_nova",
            "lightning_storm", "thunderclap", "forced_evolution",
            "single_high_speed_electron_beam", "scatter_bomb", "radiation_intensify", "mining_beam",
            "light_shield", "cloudroom", "particle_wave_cannon", "jet_strike", "disintegrate",
            "auto_cruise_beam_cannon", "zero_dimension_point",
            "threatening_teleport", "space_folding_theorem", "self_teleport", "spatial_synergy",
            "piercing_teleportation", "flesh_ripping", "location_teleport", "quick_location_teleport",
            "area_teleport_select", "flashing",
            "defensive_teleport", "spacial_excision", "disarm", "shackle", "chunk_leap"
    ));
    private static final Map<String, String> CUSTOM_PROFILE_REASONS = new HashMap<>(Map.ofEntries(
            Map.entry("zero_dimension_point", "entity cutting uses fixed cost, reach and damage at every proficiency tier"),
            Map.entry("airflow_jet", "release-tier damage, movement, and duration milestones are resolved together"),
            Map.entry("laminar_buffer", "sharing, hover duration, and platform lifetime milestones are resolved together"),
            Map.entry("flow_sense", "range, cadence and synchronization budgets are resolved together"),
            Map.entry("pneumatic_grasp", "continuous costs depend on the selected entity class"),
            Map.entry("breathing_bubble", "activation cost, shared breathing protection and water-suppression radius milestones"),
            Map.entry("turbulent_cavitation", "refreshable marks batch distance, block-collision damage, and armor wear"),
            Map.entry("tailwind_field", "release mode, field radius, duration and force milestones are resolved together"),
            Map.entry("rejecting_wind", "release-tier force, control effects and low-drag duration are resolved together"),
            Map.entry("high_speed_jet", "nozzle count, duration and stacked acceleration milestones are resolved together"),
            Map.entry("forced_evolution", "mastery sustains full phase bonuses until manual release with selectable appearance"),
            Map.entry("flight", "creative-flight speed and compressed-air upkeep are resolved by its flight lease"),
            Map.entry("vacuum_domain", "compressed-air upkeep, oxygen depletion, and the final radius are resolved together"),
            Map.entry("radiation_intensify", "mark duration and damage segments are resolved by the mark runtime"),
            Map.entry("space_folding_theorem", "passive damage and refund rules have no scalar CP profile"),
            Map.entry("spacial_excision", "state activation has no proficiency branch"),
            Map.entry("chunk_leap", "swap geometry and volume-based cost have no proficiency branch")
    ));
    private static final Map<String, SkillProficiencyProfile> PROFILES = createProfiles();

    private SkillProficiencyProfiles() {
    }

    public static synchronized void register(Map<String, SkillProficiencyProfile> profiles, Map<String, String> custom) {
        var paths = new HashSet<>(profiles.keySet());
        paths.addAll(custom.keySet());
        if (paths.size() != profiles.size() + custom.size() || paths.stream().anyMatch(DECLARED_SKILLS::contains)) {
            throw new IllegalArgumentException("Duplicate skill proficiency plan");
        }
        PROFILES.putAll(profiles);
        CUSTOM_PROFILE_REASONS.putAll(custom);
        DECLARED_SKILLS.addAll(paths);
    }

    public static SkillProficiencyProfile forSkill(@Nullable String skillId) {
        if (skillId == null || !skillId.startsWith(PREFIX)) return SkillProficiencyProfile.NONE;
        return PROFILES.getOrDefault(skillId.substring(PREFIX.length()), SkillProficiencyProfile.NONE);
    }

    public static boolean isDeclared(@Nullable String skillId) {
        return skillId != null && skillId.startsWith(PREFIX)
                && DECLARED_SKILLS.contains(skillId.substring(PREFIX.length()));
    }

    public static Set<String> declaredSkillPaths() {
        return Set.copyOf(DECLARED_SKILLS);
    }

    public static @Nullable String customProfileReason(@Nullable String skillId) {
        if (skillId == null || !skillId.startsWith(PREFIX)) return null;
        return CUSTOM_PROFILE_REASONS.get(skillId.substring(PREFIX.length()));
    }

    private static Map<String, SkillProficiencyProfile> createProfiles() {
        var profiles = new HashMap<String, SkillProficiencyProfile>();

        put(profiles, continuous(), "magnet_manipulation", "current_recharge",
                "mining_beam", "light_shield", "particle_wave_cannon");
        put(profiles, costs(Map.of(MAINTENANCE, 0.9f, CONTINUOUS, 0.9f, DYNAMIC, 0.9f)),
                "atmosphere_shield");
        put(profiles, maintenance(),
                "kinetic_energy_applied", "black_wing", "white_wing", "platinum_wing",
                "crossing_the_abyss", "storm_wing", "mine_detect", "magnetic_weapon",
                "current_symbiosis", "bioelectric_operation", "electrical_contact",
                "cloudroom", "spatial_synergy");
        put(profiles, costs(Map.of(MAINTENANCE, 0.9f, DYNAMIC, 0.9f)), "iron_sand_arsenal");
        put(profiles, continuous(), "adiabatic_compression");
        put(profiles, cast(), "laminar_cutter", "vortex_pull",
                "vector_blast", "vector_accel", "kinetic_throw", "dir_strike", "bloodflow_reverse", "plasma_generation",
                "arc_generate", "thunder_lance", "railgun", "ball_lightning", "lightning_nova",
                "lightning_storm", "thunderclap", "single_high_speed_electron_beam", "scatter_bomb",
                "jet_strike", "disintegrate", "threatening_teleport", "self_teleport", "piercing_teleportation",
                "flesh_ripping", "location_teleport", "quick_location_teleport", "area_teleport_select",
                "disarm", "shackle");
        put(profiles, costs(Map.of(MAINTENANCE, 0.9f, CONTINUOUS, 0.9f)),
                "electromagnetic_shield", "flashing", "defensive_teleport");
        put(profiles, costs(Map.of(CAST, 0.9f, CONTINUOUS, 0.9f, MAINTENANCE, 0.9f)),
                "auto_cruise_beam_cannon");
        put(profiles, costs(Map.of(DYNAMIC, 0.85f)), "reflection_filter");
        put(profiles, SkillProficiencyProfile.builder()
                        .iterationTicks(10, 10, 10, 5)
                        .build(),
                "vector_reflection", "vector_deviation");
        return profiles;
    }

    private static SkillProficiencyProfile cast() {
        return costs(Map.of(CAST, 0.9f));
    }

    private static SkillProficiencyProfile continuous() {
        return costs(Map.of(CONTINUOUS, 0.9f));
    }

    private static SkillProficiencyProfile maintenance() {
        return costs(Map.of(MAINTENANCE, 0.9f));
    }

    private static SkillProficiencyProfile costs(Map<SkillProficiencyProfile.CostKind, Float> values) {
        var builder = SkillProficiencyProfile.builder();
        values.forEach((kind, value) -> builder.costs(kind, 1.0f, value, value, value));
        return builder.build();
    }

    private static void put(
            Map<String, SkillProficiencyProfile> profiles,
            SkillProficiencyProfile profile,
            String... skillPaths
    ) {
        for (var skillPath : skillPaths) {
            if (profiles.put(skillPath, profile) != null) {
                throw new IllegalStateException("Duplicate proficiency profile: " + skillPath);
            }
        }
    }
}
