package org.academy.internal.client.ability.program;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import net.minecraft.network.chat.Component;
import org.academy.AcademyCraft;
import org.academy.api.client.ability.program.ProgramNodeEditorOptions;
import org.academy.api.common.ability.program.ProgramNodeEditorMetadata;
import org.academy.api.common.ability.program.ProgramValueType;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.academy.api.common.ability.program.ProgramValueSnapshots;
import org.academy.api.common.registries.Registries;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeIds;
import org.academy.internal.common.ability.aeromanip.program.AeromanipProgramNodeIds;
import org.academy.internal.common.ability.electromaster.program.ElectromasterProgramNodeIds;
import org.academy.internal.common.ability.meltdowner.program.MeltdownerProgramNodeIds;
import org.academy.internal.common.ability.mentalout.precision.PrecisionGraph;
import org.academy.internal.common.ability.program.ProgramFactorNodes;
import org.academy.internal.common.ability.program.ProgramFactorCatalog;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeCatalog.EntityKind;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;
import org.academy.internal.common.ability.teleport.program.TeleportProgramNodeIds;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;
import java.util.stream.StreamSupport;

/**
 * Finite node-configuration choices for the inspector.
 */
public final class ProgramConfigurationOptions {
    private static final List<String> VARIABLE_TYPE_PATHS = List.of(
            "boolean",
            "integer",
            "big_integer",
            "float",
            "text",
            "tag",
            "identifier",
            "duration",
            "vector",
            "direction",
            "world_position",
            "block_position",
            "entity_reference",
            "structure_reference",
            "structure_set",
            "living_entity_reference",
            "direction_set",
            "world_position_set",
            "block_position_set",
            "entity_set",
            "living_entity_set"
    );

    private ProgramConfigurationOptions() {
    }

    /** Chooses defaults whose actual schema best matches the dragged port. */
    public static JsonElement defaultsForConnection(
            ProgramEditorNodeCatalog catalog, ProgramEditorNodeCatalog.Entry entry,
            ProgramValueType anchorType, boolean anchorInput
    ) {
        var best = entry.defaultConfiguration();
        var bestScore = connectionScore(catalog, entry, best, anchorType, anchorInput);
        if (!best.isJsonObject()) return bestScore < 2 ? best : null;
        for (var field : best.getAsJsonObject().keySet().stream().toList()) {
            for (var option : options(entry, field, best.getAsJsonObject().get(field))) {
                var candidate = best.getAsJsonObject().deepCopy();
                candidate.add(field, option.value());
                if (entry.id().equals(CommonProgramNodeIds.SCALAR_CONSTANT)
                        && field.equals("type") && option.value().getAsString().equals("boolean")) {
                    candidate.addProperty("value", "false");
                }
                var score = connectionScore(catalog, entry, candidate, anchorType, anchorInput);
                if (score < bestScore) {
                    best = candidate;
                    bestScore = score;
                }
            }
        }
        return bestScore < 2 ? best : null;
    }

    public static int connectionScore(
            ProgramEditorNodeCatalog catalog, ProgramEditorNodeCatalog.Entry entry,
            JsonElement configuration,
            ProgramValueType anchorType, boolean anchorInput
    ) {
        if (configuration == null) return 2;
        var schema = catalog.schema(entry.id(), configuration);
        if (schema == null) return 2;
        var ports = anchorInput ? schema.outputs() : schema.inputs();
        return ports.stream().mapToInt(port -> port.type().equals(anchorType) ? 0
                : (anchorInput
                ? ProgramValueTypes.canConnect(port.type(), anchorType)
                : ProgramValueTypes.canConnect(anchorType, port.type()))
                ? 1 : 2).min().orElse(2);
    }

    public static List<Option> options(
            ProgramEditorNodeCatalog.Entry entry,
            String field,
            JsonElement currentValue
    ) {
        var dynamicOptions = ProgramNodeEditorOptions.options(entry.id(), field, currentValue)
                .stream()
                .map(option -> new Option(option.value(), option.label()))
                .toList();
        if (!dynamicOptions.isEmpty()) return dynamicOptions;
        var extensionOptions = entry.metadata(ProgramNodeEditorMetadata.class)
                .map(metadata -> metadata.options(field).stream()
                        .map(option -> new Option(
                                option.value(), Component.translatable(option.translationKey())))
                        .toList())
                .orElse(List.of());
        if (!extensionOptions.isEmpty()) return extensionOptions;
        if (entry.id().equals(CommonProgramNodeIds.THROW_HELD_BLOCK) && field.equals("mode")) {
            return stringOptions("screen.academy.program.configuration.vector_throw.", "position", "direction_distance");
        }
        if (entry.id().getPath().equals("program/core/action/darkmatter_construct")) {
            if (field.equals("mode")) return stringOptions("screen.academy.darkmatter_shaping.form.", "solid", "liquid");
            if (field.equals("liquid")) return stringOptions("screen.academy.darkmatter_shaping.form.", "water", "lava");
        }
        if (field.equals("kind") && ProgramFactorNodes.selectsTargetKind(entry.id())) {
            return List.of(option("any", "screen.academy.program.factor_kind.any"),
                    option("entity", "screen.academy.program.factor_kind.entity"),
                    option("block", "screen.academy.program.factor_kind.vector"),
                    option("structure", "screen.academy.program.factor_kind.structure"));
        }
        if (field.equals("kind") && (entry.id().equals(CommonProgramNodeIds.FACTOR_BOX_TARGETS)
                || entry.id().getPath().equals("program/core/query/crosshair_region"))) {
            return List.of(option("entity", "screen.academy.program.factor_kind.entity"),
                    option("block", "screen.academy.program.factor_kind.block_position"),
                    option("structure", "screen.academy.program.factor_kind.structure"));
        }
        if (field.equals("kind") && entry.id().equals(CommonProgramNodeIds.FACTOR_VECTOR_PUSH)) {
            return stringOptions("screen.academy.program.factor_kind.", "entity", "structure");
        }
        if (field.equals("kind") && switch (entry.id().getPath()) {
            case "program/core/query/factor_look_target", "program/core/query/factor_raycast",
                 "program/core/query/factor_nearby", "program/core/query/text_to_factor" -> true;
            default -> false;
        }) return stringOptions("screen.academy.program.factor_kind.", "entity", "block", "structure");
        if (field.equals("data") && (entry.id().getPath().equals("program/core/query/factor_entity_data")
                || entry.id().getPath().equals("program/core/collection/factor_sort_entity_data"))) {
            return stringOptions("screen.academy.program.factor_data.", "registry_name", "hp", "max_hp", "cp",
                    "max_cp", "sp", "max_sp", "mp", "max_mp");
        }
        if (field.equals("data") && entry.id().getPath().equals("program/core/query/factor_block_data")) {
            return stringOptions("screen.academy.program.factor_data.", "registry_name", "hardness",
                    "explosion_resistance", "redstone", "energy");
        }
        if (field.equals("operator") && entry.id().getPath().equals("program/core/filter/factor_block_hardness")) {
            return stringOptions("screen.academy.program.factor_data.", "greater", "equal", "less");
        }
        if (field.equals("operator")) {
            var options = switch (entry.id().getPath()) {
                case "program/core/spatial/factor_vector_operation" -> List.of("add", "subtract", "scale", "dot", "cross");
                case "program/core/logic/factor_arithmetic" -> List.of("add", "subtract", "multiply", "divide",
                        "modulo", "power", "root", "negate");
                case "program/core/logic/factor_numeric_compare", "program/core/collection/factor_size_compare", "program/core/filter/factor_health",
                     "program/core/filter/factor_max_health" -> List.of("greater", "equal", "less");
                default -> List.<String>of();
            };
            if (!options.isEmpty()) return stringOptions("screen.academy.program.factor_operator.", options.toArray(String[]::new));
        }
        if (entry.id().getPath().equals("program/core/flow/resource_threshold") && field.equals("resource")) {
            return stringOptions("screen.academy.program.threshold_resource.", "hp", "cp", "sp", "mp");
        }
        if (field.equals("mode") && entry.id().equals(CommonProgramNodeIds.RELATIVE_TELEPORT)) {
            return stringOptions("screen.academy.program.relative_teleport_mode.", "target", "caster");
        }
        if (field.equals("mode") && entry.id().getPath().equals("program/core/action/factor_current_recharge")) {
            return stringOptions("screen.academy.program.factor_recharge_mode.", "redstone", "energy", "entity");
        }
        if (field.equals("skill") && (entry.id().getPath().equals("program/core/action/cast_skill")
                || entry.id().getPath().equals("program/core/flow/skill_trigger"))) {
            if (entry.id().getPath().equals("program/core/action/cast_skill")) {
                return entry.castSkills().stream().map(id -> skillOption(id.toString())).toList();
            }
            return StreamSupport.stream(Registries.SKILLS.spliterator(), false)
                    .map(skill -> skill.getKey().toString()).sorted().map(ProgramConfigurationOptions::skillOption).toList();
        }
        var sourceId = ProgramFactorCatalog.source(entry.id());
        boolean blockTransfer = sourceId.equals(MeltdownerProgramNodeIds.BLOCK_TRANSFER);
        if (field.equals("fetch") && (blockTransfer || entry.id().equals(MeltdownerProgramNodeIds.ENTITY_TRANSFER))) {
            return List.of(option(false, "screen.academy.zero_transfer.mode.send"), option(true, "screen.academy.zero_transfer.mode.fetch"));
        }
        if (blockTransfer && field.equals("rotation")) {
            return IntStream.range(0, 4).mapToObj(i -> new Option(new JsonPrimitive(i), Component.literal(i * 90 + "°"))).toList();
        }
        if (blockTransfer && (field.equals("width") || field.equals("height") || field.equals("depth"))) {
            return IntStream.rangeClosed(1, 4).mapToObj(i -> new Option(new JsonPrimitive(i), Component.literal(Integer.toString(i)))).toList();
        }
        if (currentValue != null
                && currentValue.isJsonPrimitive()
                && currentValue.getAsJsonPrimitive().isBoolean()) {
            if (isToggle(field, currentValue)) {
                return List.of(
                        option(false, "screen.academy.program.configuration.enabled.off"),
                        option(true, "screen.academy.program.configuration.enabled.on")
                );
            }
            return List.of(
                    option(false, "screen.academy.program.configuration.boolean.false"),
                    option(true, "screen.academy.program.configuration.boolean.true")
            );
        }
        var id = sourceId;
        var orientationReset = (id.equals(AcceleratorProgramNodeIds.STRUCTURE_RESET_ORIENTATION) || id.equals(AcceleratorProgramNodeIds.STRUCTURE_RESET_GROUP))
                || (id.equals(ElectromasterProgramNodeIds.STRUCTURE_RESET_ORIENTATION) || id.equals(ElectromasterProgramNodeIds.STRUCTURE_RESET_GROUP))
                || (id.equals(AeromanipProgramNodeIds.STRUCTURE_RESET_ORIENTATION) || id.equals(AeromanipProgramNodeIds.STRUCTURE_RESET_GROUP));
        var orientationSpin = (id.equals(AcceleratorProgramNodeIds.STRUCTURE_SPIN) || id.equals(AcceleratorProgramNodeIds.STRUCTURE_SPIN_GROUP))
                || (id.equals(ElectromasterProgramNodeIds.STRUCTURE_SPIN) || id.equals(ElectromasterProgramNodeIds.STRUCTURE_SPIN_GROUP))
                || (id.equals(AeromanipProgramNodeIds.STRUCTURE_SPIN) || id.equals(AeromanipProgramNodeIds.STRUCTURE_SPIN_GROUP));
        if (orientationReset && field.equals("reset_mode")) {
            return stringOptions("screen.academy.program.configuration.reset_mode.",
                    "capture_baseline", "world_up_keep_yaw", "nearest_grid_yaw");
        }
        if (id.equals(CommonProgramNodeIds.FILTER_STRUCTURE_BLOCKS) && field.equals("match")) {
            return stringOptions("screen.academy.program.configuration.structure_match.", "any", "all");
        }
        if (id.equals(CommonProgramNodeIds.FILTER_STRUCTURE_SOURCE) && field.equals("source_mode")) {
            return stringOptions("screen.academy.program.configuration.structure_source.", "marked", "unmarked", "owned_by_caster", "skill", "fragment");
        }
        if (orientationReset && field.equals("missing_baseline")) {
            return stringOptions("screen.academy.program.configuration.missing_baseline.", "reject", "use_world_grid");
        }
        if (orientationSpin && field.equals("frame")) {
            return stringOptions("screen.academy.program.configuration.orientation_frame.", "world", "local");
        }
        if (orientationSpin && field.equals("finish_mode")) {
            return stringOptions("screen.academy.program.configuration.finish_mode.", "brake", "release_inertia");
        }
        if (id.equals(CommonProgramNodeIds.SCALAR_CONSTANT) && field.equals("type")) {
            return scalarTypes(true);
        }
        if (id.equals(CommonProgramNodeIds.NUMERIC_ARITHMETIC)) {
            if (field.equals("type")) return scalarTypes(false);
            if (field.equals("operator")) {
                return stringOptions(
                        "screen.academy.program.configuration.arithmetic.",
                        "add", "subtract", "multiply", "divide", "integer_divide", "modulo", "power", "absolute"
                );
            }
        }
        if (id.equals(CommonProgramNodeIds.NUMERIC_CONVERT)
                && (field.equals("source_type") || field.equals("target_type"))) return scalarTypes(false);
        if (id.equals(CommonProgramNodeIds.RANDOM_NUMBER) && field.equals("type")) {
            return scalarTypes(false);
        }
        if (id.equals(CommonProgramNodeIds.VEC3_OPERATION) || id.equals(CommonProgramNodeIds.TEXT_TO_VEC3)) {
            if (field.equals("type")) {
                return stringOptions(
                        "screen.academy.program.configuration.vec3_type.",
                        "vector", "direction", "world_position");
            }
            if (field.equals("operator")) {
                return stringOptions(
                        "screen.academy.program.configuration.vec3_operator.",
                        "dot", "cross", "add", "subtract", "scale", "length", "normalize");
            }
        }
        if (id.equals(CommonProgramNodeIds.ENTITY_DATA) && field.equals("data")) {
            return stringOptions(
                    "screen.academy.program.configuration.entity_data.",
                    "health", "cp", "sp");
        }
        if (id.equals(CommonProgramNodeIds.DEBUG_OUTPUT)) {
            if (field.equals("audience")) {
                return stringOptions(
                        "screen.academy.program.configuration.debug_audience.",
                        "self", "all");
            }
            if (field.equals("value_type")) {
                return stringOptions(
                        "screen.academy.program.configuration.debug_value_type.",
                        "boolean", "integer", "big_integer", "float", "text", "tag", "identifier",
                        "duration", "vector", "direction", "world_position", "block_position",
                        "entity", "direction_list", "world_position_list",
                        "block_position_list", "entity_list", "structure", "structure_list");
            }
        }
        if (id.equals(CommonProgramNodeIds.SORT_POINTS_BY_DISTANCE)) {
            if (field.equals("type")) {
                return stringOptions(
                        "screen.academy.program.configuration.point_type.",
                        "entity", "world_position", "block_position");
            }
            if (field.equals("order")) {
                return stringOptions(
                        "screen.academy.program.configuration.sort_order.",
                        "ascending", "descending");
            }
        }
        if (id.equals(CommonProgramNodeIds.NUMERIC_COMPARE)) {
            if (field.equals("type")) return scalarTypes(false);
            if (field.equals("operator")) {
                return stringOptions(
                        "screen.academy.program.configuration.comparison.",
                        "equal", "less", "less_equal", "greater", "greater_equal"
                );
            }
        }
        if ((id.equals(CommonProgramNodeIds.FILTER_ENTITY_TYPE) || id.equals(CommonProgramNodeIds.FACTOR_ENTITY_TYPE)
                || id.equals(CommonProgramNodeIds.FACTOR_BOX_TARGETS) || id.getPath().equals("program/core/query/factor_nearby")
                || id.getPath().equals("program/core/query/crosshair_region"))
                && field.equals("type")) {
            return Arrays.stream(EntityKind.values()).map(EntityKind::wireName)
                    .map(kind -> option(kind, "screen.academy.program.configuration.entity_type." + kind)).toList();
        }
        if (id.equals(CommonProgramNodeIds.LOOK_TARGET) && field.equals("target_type")) {
            return stringOptions(
                    "screen.academy.program.configuration.look_target.",
                    "entity", "block"
            );
        }
        if (id.equals(CommonProgramNodeIds.ENTITY_POSITION) && field.equals("anchor")) {
            return stringOptions(
                    "screen.academy.program.configuration.entity_position_anchor.",
                    "feet", "center", "eyes"
            );
        }
        if (id.equals(CommonProgramNodeIds.BLOCK_NORMAL) && field.equals("mode")) {
            return stringOptions(
                    "screen.academy.program.configuration.block_normal.",
                    "view", "position_direction"
            );
        }
        if (id.equals(CommonProgramNodeIds.TRIGGER_MOVEMENT) && field.equals("condition")) {
            return stringOptions(
                    "screen.academy.program.configuration.movement.",
                    "jump", "sneak", "sprint", "elytra", "swim"
            );
        }
        if (id.equals(CommonProgramNodeIds.TRIGGER_HEALTH_THRESHOLD) && field.equals("mode")) {
            return stringOptions(
                    "screen.academy.program.configuration.health_threshold.",
                    "below", "above"
            );
        }
        if (id.equals(MeltdownerProgramNodeIds.SPATIAL_ADDRESS) && field.equals("address_source")) {
            return stringOptions("screen.academy.program.configuration.address_source.",
                    "remote", "landing", "bookmark", "first_corner", "second_corner");
        }
        if ((id.equals(MeltdownerProgramNodeIds.ELECTRON_BEAM)
                || id.equals(MeltdownerProgramNodeIds.MINING_BEAM))
                && field.equals("aim_mode")) {
            return stringOptions(
                    "screen.academy.program.configuration.aim_mode.",
                    "direction", "target"
            );
        }
        if (id.equals(AeromanipProgramNodeIds.LAMINAR_CUT)
                && field.equals("charge_tier")) {
            return stringOptions(
                    "screen.academy.program.configuration.charge_tier.",
                    "instant", "half", "full"
            );
        }
        if (id.equals(AeromanipProgramNodeIds.LAMINAR_CUT)
                && field.equals("charge_acceleration")) {
            return stringOptions(
                    "screen.academy.program.configuration.charge_acceleration.",
                    "standard", "accelerated", "instant"
            );
        }
        if (id.equals(AeromanipProgramNodeIds.LAMINAR_CUT)
                && field.equals("plane_mode")) {
            return stringOptions(
                    "screen.academy.program.configuration.blade_plane.",
                    "disabled", "direction", "random"
            );
        }
        if (id.equals(AeromanipProgramNodeIds.PLACE_TEMPORARY_JET_NOZZLE)
                && field.equals("target_type")) {
            return stringOptions(
                    "screen.academy.program.configuration.nozzle_target.",
                    "entity", "block"
            );
        }
        if ((id.equals(ElectromasterProgramNodeIds.ENERGY_DETECTION)
                || id.equals(ElectromasterProgramNodeIds.ENERGY_LEVEL)
                || id.equals(ElectromasterProgramNodeIds.CURRENT_RECHARGE))
                && field.equals("target_type")) {
            return stringOptions(
                    "screen.academy.program.configuration.energy_target.",
                    "entity", "block"
            );
        }
        if ((id.equals(ElectromasterProgramNodeIds.ENERGY_DETECTION)
                || id.equals(ElectromasterProgramNodeIds.REDSTONE_DETECTION))
                && field.equals("mode")) {
            return stringOptions(
                    "screen.academy.program.configuration.detection_mode.",
                    "below", "above"
            );
        }
        if (id.equals(ElectromasterProgramNodeIds.MAGNETIC_MOVE) && field.equals("target_type")) {
            return stringOptions("screen.academy.program.configuration.energy_target.", "entity");
        }
        if (id.equals(ElectromasterProgramNodeIds.MAGNETIC_MOVE) && field.equals("mode")) {
            return stringOptions(
                    "screen.academy.program.configuration.magnetic_mode.",
                    "pull", "launch", "transfer"
            );
        }
        if (id.equals(TeleportProgramNodeIds.ENTITY_TELEPORT)
                && field.equals("target_type")) {
            return stringOptions(
                    "screen.academy.program.configuration.teleport_target.",
                    "entity", "block", "structure"
            );
        }
        if (id.equals(TeleportProgramNodeIds.BLOCK_ITEM_TELEPORT)
                && field.equals("mode")) {
            return stringOptions(
                    "screen.academy.program.configuration.block_item_teleport.",
                    "place", "collect"
            );
        }
        if (id.equals(CommonProgramNodeIds.SAMPLE_VALUE) && field.equals("type")) {
            return ProgramValueSnapshots.supportedTypes().stream().map(type -> option(
                    type.id().toString(),
                    "screen.academy.program.configuration.value_type."
                            + type.id().getPath().substring("program_type/".length())
            )).toList();
        }
        if ((id.equals(CommonProgramNodeIds.VARIABLE_GET)
                || id.equals(CommonProgramNodeIds.VARIABLE_SET)
                || id.equals(CommonProgramNodeIds.SELECT_VALUE)) && field.equals("type")) {
            return VARIABLE_TYPE_PATHS.stream().map(path -> option(
                    AcademyCraft.academy("program_type/" + path).toString(),
                    "screen.academy.program.configuration.value_type." + path
            )).toList();
        }
        if ((id.equals(CommonProgramNodeIds.SHARED_VARIABLE_GET)
                || id.equals(CommonProgramNodeIds.SHARED_VARIABLE_SET)) && field.equals("type")) {
            return VARIABLE_TYPE_PATHS.subList(0, 5).stream().map(path -> option(
                    AcademyCraft.academy("program_type/" + path).toString(),
                    "screen.academy.program.configuration.value_type." + path
            )).toList();
        }
        if (id.equals(CommonProgramNodeIds.TEXT_COMPARE) && field.equals("mode")) {
            return stringOptions("screen.academy.program.configuration.text_mode.",
                    "equals", "contains", "starts_with", "ends_with");
        }
        if (id.equals(CommonProgramNodeIds.TEXT_TO_VEC3) && field.equals("mode")) {
            return stringOptions("screen.academy.program.configuration.text_parse_mode.", "exact", "extract");
        }
        if (id.equals(CommonProgramNodeIds.TEXT_SPLIT) && field.equals("mode")) {
            return stringOptions("screen.academy.program.configuration.text_split_mode.",
                    "whitespace", "line", "sentence", "delimiter");
        }
        if (id.equals(CommonProgramNodeIds.TRIGGER_CHAT) && field.equals("mode")) {
            return stringOptions("screen.academy.program.configuration.text_mode.",
                    "any", "equals", "contains", "starts_with", "ends_with");
        }
        if (id.equals(CommonProgramNodeIds.TRIGGER_CHAT) && field.equals("sender")) {
            return stringOptions("screen.academy.program.configuration.chat_sender.",
                    "all", "self", "others");
        }
        if (field.equals("strength")
                && currentValue != null && currentValue.isJsonPrimitive()
                && currentValue.getAsJsonPrimitive().isNumber()) {
            return List.of(
                    option(0, "screen.academy.program.configuration.power.controlled"),
                    option(1, "screen.academy.program.configuration.power.standard"),
                    option(2, "screen.academy.program.configuration.power.maximum")
            );
        }
        if (field.equals("parameter")) {
            var kind = entry.metadata(PrecisionGraph.NodeKind.class).orElse(null);
            if (kind != null) return precisionOptions(kind.parameterKind());
        }
        return List.of();
    }

    public static boolean isPowerSlider(String field, JsonElement currentValue) {
        return field.equals("power")
                && currentValue != null
                && currentValue.isJsonPrimitive()
                && currentValue.getAsJsonPrimitive().isNumber();
    }

    public static boolean isToggle(String field, JsonElement currentValue) {
        return (field.equals("enabled") || field.equals("impact_damage") || field.equals("force_magnetize")
                || field.equals("include_air") || field.equals("group_mode") || field.equals("destroy_blocks")
                || field.equals("directed"))
                && currentValue != null
                && currentValue.isJsonPrimitive()
                && currentValue.getAsJsonPrimitive().isBoolean();
    }

    /**
     * Returns the adjacent option, wrapping in both directions.
     */
    public static Option step(List<Option> options, JsonElement currentValue, int direction) {
        if (options.isEmpty()) throw new IllegalArgumentException("Options must not be empty");
        var currentIndex = -1;
        for (var index = 0; index < options.size(); index++) {
            if (sameValue(options.get(index).value(), currentValue)) {
                currentIndex = index;
                break;
            }
        }
        if (currentIndex < 0) {
            return direction < 0 ? options.getLast() : options.getFirst();
        }
        return options.get(Math.floorMod(currentIndex + Integer.signum(direction), options.size()));
    }

    public static Option selected(List<Option> options, JsonElement currentValue) {
        for (var option : options) {
            if (sameValue(option.value(), currentValue)) return option;
        }
        if (currentValue instanceof JsonPrimitive saved && saved.isString() && saved.getAsString().contains(":")) {
            return new Option(saved, Component.literal(saved.getAsString()));
        }
        return options.getFirst();
    }

    private static List<Option> scalarTypes(boolean includeBoolean) {
        var options = stringOptions(
                "screen.academy.program.configuration.scalar_type.",
                "boolean", "integer", "big_integer", "float"
        );
        return includeBoolean ? options : options.subList(1, options.size());
    }

    private static List<Option> precisionOptions(PrecisionGraph.ParameterKind kind) {
        return switch (kind) {
            case CAPABILITY -> indexedOptions(
                    7, "screen.academy.precision_operation.value.capability."
            );
            case SORT_DIRECTION -> List.of(
                    option(0.0, "screen.academy.precision_operation.value.near_first"),
                    option(1.0, "screen.academy.precision_operation.value.far_first")
            );
            case ENTITY_TYPE -> indexedOptions(
                    8, "screen.academy.precision_operation.value.entity_type."
            );
            default -> List.of();
        };
    }

    private static List<Option> indexedOptions(int count, String translationPrefix) {
        return IntStream.range(0, count)
                .mapToObj(index -> option((double) index, translationPrefix + index))
                .toList();
    }

    private static List<Option> stringOptions(String translationPrefix, String... values) {
        return Arrays.stream(values)
                .map(value -> option(value, translationPrefix + value))
                .toList();
    }

    private static Option option(boolean value, String translationKey) {
        return new Option(new JsonPrimitive(value), Component.translatable(translationKey));
    }

    private static Option option(int value, String translationKey) {
        return new Option(new JsonPrimitive(value), Component.translatable(translationKey));
    }

    private static Option option(double value, String translationKey) {
        return new Option(new JsonPrimitive(value), Component.translatable(translationKey));
    }

    private static Option option(String value, String translationKey) {
        return new Option(new JsonPrimitive(value), Component.translatable(translationKey));
    }

    private static Option skillOption(String id) {
        var translation = "skill." + id.replace(':', '.').replace('/', '.');
        return new Option(new JsonPrimitive(id), Component.translatableWithFallback(translation, id));
    }

    private static boolean sameValue(JsonPrimitive option, JsonElement currentValue) {
        return currentValue != null && currentValue.isJsonPrimitive()
                && option.equals(currentValue.getAsJsonPrimitive());
    }

    public record Option(JsonPrimitive value, Component label) {
        public Option {
            Objects.requireNonNull(value);
            label = label.copy();
        }

        @Override
        public JsonPrimitive value() {
            return value.deepCopy();
        }

        @Override
        public Component label() {
            return label.copy();
        }
    }
}
