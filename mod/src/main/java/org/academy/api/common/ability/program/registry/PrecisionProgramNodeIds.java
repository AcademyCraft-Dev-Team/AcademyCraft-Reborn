package org.academy.api.common.ability.program.registry;

import org.academy.api.common.ability.program.ProgramBindings;
import net.minecraft.resources.Identifier;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.precision.PrecisionGraph;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

public final class PrecisionProgramNodeIds {
    public static final Identifier ON_CAST = AcademyCraft.academy("program/entry/on_cast");
    public static final Identifier FILTER_MENTAL_IMMUNITY = AcademyCraft.academy("program/" + ProgramBindings.CONTROL + "/filter/mental_immunity");
    public static final Identifier COORDINATED_EMPOWER = AcademyCraft.academy("program/" + ProgramBindings.CONTROL + "/action/coordinated_empower");
    public static final Identifier WIDE_AREA_EMPOWER = AcademyCraft.academy("program/" + ProgramBindings.CONTROL + "/action/wide_area_empower");

    private static final String[] PATHS = {
            "target/caster",
            ProgramBindings.CONTROL + "/roster",
            ProgramBindings.CONTROL + "/intrusion_target",
            "target/look_living",
            "target/nearby_living",
            "filter/alive",
            "filter/distance",
            "filter/allies",
            "filter/enemies",
            ProgramBindings.CONTROL + "/filter/control_supported",
            "collection/exclude",
            "collection/nearest",
            "collection/limit",
            ProgramBindings.CONTROL + "/action/target_misidentification",
            ProgramBindings.CONTROL + "/action/mental_stupor",
            ProgramBindings.CONTROL + "/action/impression_manipulation",
            ProgramBindings.CONTROL + "/action/perception_mask",
            ProgramBindings.CONTROL + "/action/start_intrusion",
            ProgramBindings.CONTROL + "/action/end_intrusion",
            "filter/targeted_by",
            "filter/hostile_to",
            "filter/last_damaged_by",
            "target/player_target",
            "collection/sort_by_distance",
            "collection/random",
            "filter/entity_type",
            "filter/health",
            "filter/has_target",
            ProgramBindings.CONTROL + "/filter/affected",
            ProgramBindings.CONTROL + "/action/path_to",
            ProgramBindings.CONTROL + "/action/view_control",
            ProgramBindings.CONTROL + "/action/remove_control",
            "target/current_target",
            "target/last_attacker",
            "collection/entity_to_set",
            "collection/union",
            "collection/intersection",
            "collection/subtract",
            "collection/farthest",
            "collection/lowest_health",
            "collection/highest_health",
            "filter/health_below",
            "filter/visible_from",
            "target/sight_position",
            ProgramBindings.CONTROL + "/action/guard_mode",
            "target/nearby_all_entities",
            "target/nearby_items",
            "target/nearby_projectiles",
            "target/entity_position",
            "target/direction_between",
            "target/position_offset",
            "flow/health_ratio_branch",
            "flow/distance_branch",
            "flow/entity_type_branch",
            "flow/status_effect_branch"
    };
    private static final Map<Identifier, PrecisionGraph.NodeKind> KINDS_BY_ID = kindsById();

    static {
        if (PATHS.length != PrecisionGraph.NodeKind.values().length) {
            throw new IllegalStateException("Precision node id table is incomplete");
        }
    }

    private PrecisionProgramNodeIds() {
    }

    public static Identifier id(PrecisionGraph.NodeKind kind) {
        return AcademyCraft.academy("program/" + PATHS[kind.wireId()]);
    }

    public static PrecisionGraph.@Nullable NodeKind kind(Identifier id) {
        return KINDS_BY_ID.get(id);
    }

    private static Map<Identifier, PrecisionGraph.NodeKind> kindsById() {
        var result = new HashMap<Identifier, PrecisionGraph.NodeKind>();
        for (var kind : PrecisionGraph.NodeKind.values()) result.put(id(kind), kind);
        return Map.copyOf(result);
    }
}
