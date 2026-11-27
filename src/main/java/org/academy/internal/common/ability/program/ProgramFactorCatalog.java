package org.academy.internal.common.ability.program;

import com.mojang.serialization.Codec;
import net.minecraft.resources.Identifier;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.*;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.academy.api.common.ability.program.ProgramValueTypes.*;
import static org.academy.internal.common.ability.program.ProgramFactorNodes.BridgeKind;

/** The non-action authoring catalog defined by the precision-operation worksheet. */
public final class ProgramFactorCatalog {
    private static final String PREFIX = "program/factor/";
    private static final Set<String> ADAPTED = Set.of(
            "core/query/caster", "core/query/entity_position", "core/query/entity_look_direction",
            "core/query/entity_height", "core/query/entity_motion", "core/query/block_normal",
            "core/query/structure_motion", "core/query/game_time", "core/query/chat_read",
            "core/query/damage_attacker", "core/query/loop_index", "core/query/melee_target",
            "aeromanip/query/owned_jet_nozzle_count", "meltdowner/target/spatial_address",
            "mentalout/intrusion_target", "mentalout/roster", "target/current_target", "target/last_attacker",
            "core/filter/entity/exact", "core/filter/block/exact", "core/filter/entity/alive",
            "core/filter/entity/allied_to", "core/filter/entity/hostile_to", "core/filter/entity/visible_from",
            "core/filter/entity/last_damaged_by", "core/filter/structure/blocks", "core/filter/structure/source",
            "core/filter/structure/valid", "mentalout/filter/mental_immunity",
            "mentalout/filter/control_supported", "mentalout/filter/affected", "core/flow/wait");
    private static final Set<String> CURRENT = Set.of(
            "core/query/factor_look_target", "core/query/factor_raycast", "core/query/factor_nearby",
            "core/query/factor_entity_data", "core/query/text_to_factor", "core/query/factor_block_data",
            "core/query/dimension_id", "core/query/damage_amount", "core/query/chat_trigger_message",
            "core/query/factor_shared_variable", "core/query/factor_variable", "core/query/threat_projectiles",
            "core/query/reflected_projectiles", "darkmatter/query/phase_state", "core/query/factor_darkmatter_nearby",
            "core/query/factor_chargeable_nearby", "core/query/factor_magnetic_nearby", "core/query/factor_last_attacked",
            "core/query/darkmatter_entanglement",
            "core/spatial/vector_construct", "core/spatial/vector_components", "core/spatial/factor_vector_operation",
            "core/spatial/factor_direction_between", "core/spatial/factor_vector_reverse", "core/spatial/factor_vector_normalize",
            "core/spatial/factor_vector_distance", "core/logic/factor_vector_compare",
            "core/collection/factor_union", "core/collection/factor_intersection", "core/collection/factor_difference",
            "core/collection/factor_nearest_point", "core/collection/factor_nearest_ray", "core/collection/factor_random",
            "core/collection/factor_at", "core/collection/factor_sort_point", "core/collection/factor_sort_ray",
            "core/collection/factor_single", "core/collection/factor_empty", "core/collection/factor_exclude",
            "core/collection/factor_add", "core/collection/factor_limit", "core/collection/factor_sort_entity_data",
            "core/filter/hostile_factor", "core/filter/factor_entity_type", "core/filter/factor_health",
            "core/filter/factor_max_health", "core/filter/factor_block_hardness", "core/filter/factor_block_tag",
            "core/filter/factor_distance", "core/filter/reflected_factor", "core/filter/darkmatter_factor",
            "core/filter/magnetic_factor", "core/filter/chargeable_factor", "core/filter/factor_spatial_immunity",
            "core/logic/factor_arithmetic", "core/logic/factor_numeric_compare", "core/logic/text/compare",
            "core/logic/text_divide", "core/logic/boolean/and", "core/logic/boolean/or", "core/logic/boolean/not",
            "core/logic/factor_select", "core/logic/key_down", "core/query/factor_entity_exists", "core/query/factor_block_exists",
            "core/flow/trigger/hurt", "core/flow/trigger/loop", "core/flow/trigger/melee", "core/flow/trigger/movement",
            "core/flow/resource_threshold", "core/flow/trigger/chat", "core/flow/skill_trigger", "core/flow/end_run",
            "core/collection/factor_foreach", "core/flow/branch", "core/flow/continue_loop", "core/flow/break_loop",
            "core/state/factor_sample", "core/flow/jump", "core/value/float", "core/value/random_factor_number",
            "core/value/text", "core/value/pi", "core/value/e", "core/value/empty_factor",
            "core/value/factor_pack", "core/value/factor_unpack");

    private ProgramFactorCatalog() {}

    public static boolean retired(Identifier id, ProgramNodeType<?> type) {
        if (id.equals(org.academy.internal.common.ability.electromaster.program.ElectromasterProgramNodeIds.CURRENT_RECHARGE)) return true;
        var path = id.getPath();
        return id.getNamespace().equals("academy") && path.startsWith("program/") && !path.contains("/action/")
                && !path.startsWith(PREFIX) && !(type instanceof ProgramNodeExtension<?>)
                && type.role() != ProgramNodeRole.ACTION && !path.endsWith("/entry/on_cast")
                && !ProgramPackageNodes.isCall(id) && !ProgramPackageNodes.isBoundary(id)
                && !CURRENT.contains(path.substring("program/".length()));
    }

    public static @Nullable Identifier variant(Identifier id) {
        var path = id.getPath();
        if (!id.getNamespace().equals("academy") || !path.startsWith("program/")) return null;
        var suffix = path.substring("program/".length());
        return ADAPTED.contains(suffix) ? AcademyCraft.academy(PREFIX + suffix) : null;
    }

    public static Identifier source(Identifier id) {
        if (!id.getNamespace().equals("academy") || !id.getPath().startsWith(PREFIX)) return id;
        return AcademyCraft.academy("program/" + id.getPath().substring(PREFIX.length()));
    }

    public record Adapter<C>(Identifier source, ProgramNodeType<C> original) implements ProgramNodeType<C> {
        @Override public Codec<C> configurationCodec() { return original.configurationCodec(); }
        @Override public int schemaVersion() { return 1; }
        @Override public ProgramNodeRole role() { return original.role(); }
        @Override public ProgramNodePurity purity() { return original.purity(); }
        @Override public ProgramNodeScope scope() { return original.scope(); }

        @Override
        public ProgramNodeSchema schema(C configuration) {
            return convert(original.schema(configuration));
        }

        @Override
        public ProgramNodeSchema resolvedSchema(C configuration) {
            return convert(original.resolvedSchema(configuration));
        }

        @Override
        public C resolveConfiguration(C configuration, ProgramInputView inputs) {
            var ports = original.configurationPorts(configuration);
            var values = new HashMap<String, List<ProgramValue<?>>>();
            for (var port : ports) {
                var type = port.type();
                var name = port.field();
                if (type.equals(INTEGER) && inputs.first(name).isPresent()) {
                    values.put(name, List.of(narrowNumber(inputs.first(name).orElseThrow())));
                } else {
                    values.put(name, inputs.all(name));
                }
            }
            return original.resolveConfiguration(configuration, new ProgramInputView(values));
        }

        @SuppressWarnings("unchecked")
        public ProgramNodeExecutor<C> wrap(ProgramNodeExecutor<?> executor) {
            var typed = (ProgramNodeExecutor<C>) executor;
            return (context, config, inputs) -> execute(typed, context, config, inputs);
        }

        private ProgramNodeStep execute(ProgramNodeExecutor<C> executor, ProgramVmContext context, C config,
                                        ProgramInputView inputs) {
            var schema = original.resolvedSchema(config);
            var converted = new HashMap<String, List<ProgramValue<?>>>();
            var collectionSources = new HashMap<String, List<Member>>();
            for (var port : schema.inputs()) {
                var values = new ArrayList<ProgramValue<?>>();
                var member = collectionMember(port.type());
                var kind = bridge(port.type());
                for (var value : inputs.all(port.name())) {
                    if (member != null) {
                        var pairs = new ArrayList<Member>();
                        for (var factor : ((ProgramFactor.Collection) value.value()).values()) {
                            try {
                                pairs.add(new Member(factor, member.unpack(context, factor)));
                            } catch (IllegalArgumentException ignored) {
                                // An unloaded or differently typed member is outside this filter's domain.
                            }
                        }
                        values.add(new ProgramValue<>(port.type(), pairs.stream().map(Member::resolved).toList()));
                        collectionSources.put(port.name(), pairs);
                    } else if (port.type().equals(INTEGER)) {
                        values.add(narrowNumber(value));
                    } else if (kind != null) {
                        var factor = value.value() instanceof ProgramVector vector
                                ? new ProgramFactor.Vector(vector) : (ProgramFactor) value.value();
                        values.add(new ProgramValue<>(port.type(), kind.unpack(context, factor)));
                    } else {
                        values.add(value);
                    }
                }
                if (values.isEmpty() && usesDefaultRadius(port.name())) {
                    values.add(new ProgramValue<>(FLOAT, 16.0));
                }
                converted.put(port.name(), values);
            }
            var step = executor.execute(context, config, new ProgramInputView(converted));
            if (step.directive() == ProgramNodeStep.Directive.RETRY) return step;
            var outputs = new HashMap<String, ProgramValue<?>>();
            for (var port : schema.outputs()) {
                var type = port.type();
                var member = collectionMember(type);
                var kind = bridge(type);
                var value = step.outputs().get(port.name());
                if (value == null) {
                    if (factorType(type).equals(FACTOR)) {
                        outputs.put(port.name(), new ProgramValue<>(FACTOR, ProgramFactor.Empty.INSTANCE));
                    }
                    continue;
                }
                if (member != null) {
                    var remaining = (List<?>) value.value();
                    var source = collectionSources.get(port.name());
                    List<ProgramFactor> members;
                    if (source == null) {
                        members = remaining.stream().limit(ProgramFactor.Collection.MAX_MEMBERS)
                                .map(item -> member.pack(context, item)).toList();
                    } else {
                        var retained = new HashSet<>(remaining);
                        members = source.stream().filter(item -> retained.contains(item.resolved()))
                                .map(Member::factor).toList();
                    }
                    outputs.put(port.name(), new ProgramValue<>(FACTOR_COLLECTION, new ProgramFactor.Collection(members)));
                } else if (factorType(type).equals(FLOAT) && !type.equals(FLOAT)) {
                    outputs.put(port.name(), new ProgramValue<>(FLOAT, ((Number) value.value()).doubleValue()));
                } else if (kind != null) {
                    var factor = kind.pack(context, value.value());
                    outputs.put(port.name(), factor instanceof ProgramFactor.Vector vector
                            ? new ProgramValue<>(VECTOR, vector.value()) : new ProgramValue<>(FACTOR, factor));
                } else {
                    outputs.put(port.name(), value);
                }
            }
            return new ProgramNodeStep(step.directive(), outputs, step.flowOutput(), step.delayTicks());
        }

        private boolean usesDefaultRadius(String port) {
            return port.equals("radius") && source.getPath().equals("program/aeromanip/query/owned_jet_nozzle_count");
        }

        private ProgramNodeSchema convert(ProgramNodeSchema schema) {
            return new ProgramNodeSchema(schema.inputs().stream().map(port -> new ProgramPortDefinition(
                            port.name(), factorType(port.type()), port.required() && !usesDefaultRadius(port.name()),
                            port.maxConnections())).toList(),
                    schema.outputs().stream().map(port -> new ProgramPortDefinition(
                            port.name(), factorType(port.type()), port.required(), port.maxConnections())).toList());
        }
    }

    static ProgramValue<String> structureResult(ProgramValue<?> value) {
        var result = (ProgramStructureOperationResult) value.value();
        return new ProgramValue<>(TEXT, result.status().name().toLowerCase(Locale.ROOT));
    }

    private static ProgramValue<?> narrowNumber(ProgramValue<?> value) {
        return new ProgramValue<>(INTEGER, new ProgramFactor.Numeric(((Number) value.value()).doubleValue())
                .floorToInt(Integer.MIN_VALUE, Integer.MAX_VALUE));
    }

    private static ProgramValueType factorType(ProgramValueType type) {
        if (collectionMember(type) != null) return FACTOR_COLLECTION;
        if (type.equals(DIRECTION) || type.equals(WORLD_POSITION) || type.equals(BLOCK_POSITION)) return VECTOR;
        if (type.equals(INTEGER) || type.equals(BIG_INTEGER)) return FLOAT;
        return bridge(type) == null ? type : FACTOR;
    }

    private static @Nullable BridgeKind collectionMember(ProgramValueType type) {
        if (type.equals(ENTITY_SET)) return BridgeKind.ENTITY;
        if (type.equals(LIVING_ENTITY_SET)) return BridgeKind.LIVING;
        if (type.equals(BLOCK_POSITION_SET)) return BridgeKind.BLOCK;
        if (type.equals(STRUCTURE_SET)) return BridgeKind.STRUCTURE;
        return null;
    }

    private static @Nullable BridgeKind bridge(ProgramValueType type) {
        if (type.equals(DIRECTION)) return BridgeKind.DIRECTION;
        if (type.equals(WORLD_POSITION)) return BridgeKind.COORDINATE;
        if (type.equals(BLOCK_POSITION)) return BridgeKind.BLOCK;
        if (type.equals(ENTITY_REFERENCE)) return BridgeKind.ENTITY;
        if (type.equals(LIVING_ENTITY_REFERENCE)) return BridgeKind.LIVING;
        if (type.equals(STRUCTURE_REFERENCE)) return BridgeKind.STRUCTURE;
        return null;
    }

    private record Member(ProgramFactor factor, Object resolved) {}
}
