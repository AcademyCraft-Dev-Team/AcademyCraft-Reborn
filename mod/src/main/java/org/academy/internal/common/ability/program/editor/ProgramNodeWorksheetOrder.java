package org.academy.internal.common.ability.program.editor;

import org.academy.api.common.ability.program.ProgramBindings;
import net.minecraft.resources.ResourceLocation;
import org.academy.api.common.ability.program.ProgramCatalogs.Group;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

final class ProgramNodeWorksheetOrder {

    private static final Map<String, Placement> PLACEMENTS = placements();

    private ProgramNodeWorksheetOrder() {
    }

    static Group group(ResourceLocation id, Group fallback) {
        var placement = find(id);
        return placement == null ? fallback : placement.group();
    }

    static int index(ResourceLocation id) {
        var placement = find(id);
        return placement == null ? Integer.MAX_VALUE : placement.index();
    }

    private static @Nullable Placement find(ResourceLocation id) {
        var path = id.getPath();
        if (!id.getNamespace().equals("academy") || !path.startsWith("program/")) return null;
        return PLACEMENTS.get(path.endsWith("/entry/on_cast") ? "entry/on_cast" : path.substring("program/".length()));
    }

    private static Map<String, Placement> placements() {
        var result = new HashMap<String, Placement>();
        add(result, Group.TARGET, """
                factor/core/query/caster
                core/query/factor_look_target
                factor/core/query/entity_position
                factor/core/query/entity_look_direction
                core/query/factor_raycast
                core/query/factor_nearby
                core/query/factor_entity_data
                factor/core/query/entity_height
                factor/core/query/entity_motion
                core/spatial/factor_direction_between
                core/spatial/factor_vector_distance
                core/spatial/vector_construct
                core/spatial/vector_components
                factor/core/query/block_normal
                core/query/text_to_factor
                core/query/factor_block_data
                factor/core/query/structure_motion
                core/query/dimension_id
                core/query/phase_coordinate
                core/query/phase_chunk_status
                core/query/phase_origin
                core/query/phase_targets
                core/query/phase_status
                factor/core/query/game_time
                factor/core/query/chat_read
                factor/core/query/damage_attacker
                core/query/damage_amount
                factor/core/query/loop_index
                factor/core/query/melee_target
                core/query/chat_trigger_message
                core/query/factor_shared_variable
                core/query/factor_variable
                core/query/latest_owned_projectile
                core/query/threat_projectiles
                core/query/reflected_projectiles
                factor/aeromanip/query/owned_jet_nozzle_count
                %s
                %s
                core/query/factor_chargeable_nearby
                core/query/factor_magnetic_nearby
                factor/meltdowner/target/spatial_address
                %s
                %s
                factor/target/current_target
                factor/target/last_attacker
                core/query/factor_last_attacked
                factor/target/sight_position
                core/query/factor_to_text
                core/query/text_concat
                core/query/factor_box_targets
                core/query/crosshair_region
                core/query/mental_work_order
                core/query/mental_role_rosters
                """.formatted(
                ProgramBindings.node("phase"),
                ProgramBindings.node("nearby"),
                "factor/" + ProgramBindings.CONTROL + "/intrusion_target",
                "factor/" + ProgramBindings.CONTROL + "/roster"));
        add(result, Group.COLLECTION, """
                core/collection/factor_union
                core/collection/factor_intersection
                core/collection/factor_difference
                core/collection/factor_count
                core/collection/factor_size_compare
                core/collection/factor_nearest_point
                core/collection/factor_nearest_ray
                core/collection/factor_random
                core/collection/factor_at
                core/collection/factor_sort_point
                core/collection/factor_sort_ray
                core/collection/factor_single
                core/collection/factor_empty
                core/collection/factor_exclude
                core/collection/factor_add
                core/collection/factor_limit
                core/collection/factor_sort_entity_data
                """);
        add(result, Group.FILTER, """
                factor/core/filter/entity/exact
                factor/core/filter/block/exact
                factor/core/filter/entity/alive
                factor/core/filter/entity/allied_to
                factor/core/filter/entity/hostile_to
                core/filter/hostile_factor
                core/filter/factor_entity_type
                factor/core/filter/entity/visible_from
                core/filter/factor_health
                core/filter/factor_max_health
                factor/core/filter/entity/last_damaged_by
                core/filter/factor_block_hardness
                core/filter/factor_block_tag
                core/filter/factor_distance
                factor/core/filter/structure/blocks
                factor/core/filter/structure/source
                factor/core/filter/structure/valid
                core/filter/reflected_factor
                %s
                core/filter/magnetic_factor
                core/filter/chargeable_factor
                core/filter/factor_spatial_immunity
                %s
                %s
                %s
                """.formatted(
                ProgramBindings.node("filter"),
                "factor/" + ProgramBindings.CONTROL + "/filter/mental_immunity",
                "factor/" + ProgramBindings.CONTROL + "/filter/control_supported",
                "factor/" + ProgramBindings.CONTROL + "/filter/affected"));
        add(result, Group.LOGIC, """
                core/spatial/factor_vector_operation
                core/spatial/factor_vector_reverse
                core/spatial/factor_vector_normalize
                core/logic/factor_arithmetic
                core/logic/factor_numeric_compare
                core/logic/factor_vector_compare
                core/logic/text/compare
                core/logic/text_split
                core/logic/boolean/and
                core/logic/boolean/or
                core/logic/boolean/not
                core/logic/factor_select
                core/logic/key_down
                core/query/factor_entity_exists
                core/query/factor_block_exists
                core/logic/text_cut
                """);
        add(result, Group.FLOW, """
                entry/on_cast
                core/flow/trigger/hurt
                core/flow/trigger/loop
                core/flow/end_run
                core/flow/trigger/melee
                core/flow/trigger/owned_projectile
                core/flow/trigger/movement
                core/flow/resource_threshold
                core/flow/trigger/chat
                core/flow/skill_trigger
                core/collection/factor_foreach
                core/flow/branch
                core/flow/continue_loop
                factor/core/flow/wait
                core/flow/break_loop
                core/state/factor_sample
                core/flow/jump
                """);
        add(result, Group.ACTION, """
                core/action/cast_skill
                core/action/phase_load_chunk
                core/action/chat_text
                core/action/silence_errors
                core/action/mute
                core/action/factor_shared_variable_set
                core/action/factor_shared_variable_clear
                core/action/factor_variable_set
                core/action/factor_variable_clear
                core/action/chat_prefix
                aeromanip/action/airflow_push
                aeromanip/action/converging_airflow
                aeromanip/action/vortex_pull
                aeromanip/action/adiabatic_compression
                aeromanip/action/place_temporary_jet_nozzle
                core/action/compressed_air_platform
                aeromanip/action/fire_jets
                aeromanip/action/structure/extract
                core/action/aeromanip_center_motion
                aeromanip/action/laminar_cut
                core/action/factor_vector_push
                accelerator/action/displace_target
                core/action/throw_held_block
                accelerator/action/kinetic_shockwave
                accelerator/action/redirect_projectile
                accelerator/action/rewrite_motion
                accelerator/action/structure/extract
                core/action/accelerator_center_motion
                %s
                %s
                %s
                %s
                %s
                %s
                %s
                %s
                %s
                %s
                electromaster/action/arc_discharge
                electromaster/action/chain_discharge
                core/action/factor_current_recharge
                core/action/factor_magnetic_push
                electromaster/action/magnetic_move
                electromaster/action/structure/extract
                core/action/electromaster_center_motion
                meltdowner/action/electron_beam
                meltdowner/action/electron_fan
                meltdowner/action/mining_beam
                meltdowner/action/atomic_jet
                core/action/destroy_projectile
                meltdowner/action/block_transfer
                meltdowner/action/entity_transfer
                meltdowner/action/dimension_cut
                core/action/relative_teleport
                core/action/offset_attention
                core/action/mental_attack
                teleport/action/block_item_teleport
                teleport/action/entity_teleport
                core/action/spatial_impact
                core/action/disarm
                core/action/mental_enroll
                core/action/mental_filter
                core/action/mental_stupor
                core/action/mental_impression
                core/action/mental_release
                core/action/mental_mining
                core/action/mental_farming
                core/action/mental_equip
                core/action/mental_build
                core/action/mental_area_attack
                """.formatted(
                ProgramBindings.node("strike"),
                ProgramBindings.node("field"),
                ProgramBindings.node("dismantle"),
                ProgramBindings.node("construct"),
                ProgramBindings.node("thrust"),
                ProgramBindings.node("tune"),
                ProgramBindings.node("collect"),
                ProgramBindings.node("link"),
                ProgramBindings.node("settle"),
                ProgramBindings.node("summon")));
        add(result, Group.VALUE, """
                core/value/float
                core/value/boolean
                core/value/random_factor_number
                core/value/text
                core/value/pi
                core/value/e
                core/value/empty_factor
                """);
        return Map.copyOf(result);
    }

    private static void add(Map<String, Placement> result, Group group, String paths) {
        var ordered = paths.lines().toList();
        for (var index = 0; index < ordered.size(); index++) {
            var path = ordered.get(index);
            if (result.putIfAbsent(path, new Placement(group, index)) != null) {
                throw new IllegalStateException("Duplicate worksheet node " + path);
            }
        }
    }

    private record Placement(Group group, int index) {
    }
}
