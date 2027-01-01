package org.academy.internal.common.ability.program;

import com.google.gson.JsonElement;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.api.common.entitycontrol.ControlDestination;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.academy.internal.common.ability.aeromanip.program.ServerAeromanipProgramRuntime;
import org.academy.internal.common.ability.electromaster.program.ElectromasterProgramNodeIds;
import org.academy.internal.common.ability.meltdowner.program.MeltdownerProgramNodeIds;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import org.academy.internal.common.ability.teleport.program.TeleportProgramNodeIds;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.stream.Stream;

import static org.academy.api.common.ability.program.ProgramValueTypes.*;
import static org.academy.internal.common.ability.program.ProgramFactorNodes.BridgeKind;

public final class ProgramFactorCatalog {
    private static final String PREFIX = "program/factor/";
    private static final Set<ProgramValueType> AUTHORING_TYPES =
            Set.of(FLOW, VECTOR, FLOAT, BOOLEAN, TEXT, FACTOR, FACTOR_COLLECTION);
    private static final Set<String> BUILT_IN_DOMAINS =
            Set.of("core", "accelerator", "aeromanip", "electromaster", "teleport", "meltdowner", ProgramBindings.CONSTRUCTION, ProgramBindings.CONTROL);
    private static final Set<String> ADAPTED = Set.of(
            "core/query/caster", "core/query/entity_position", "core/query/entity_look_direction",
            "core/query/entity_height", "core/query/entity_motion", "core/query/block_normal",
            "core/query/structure_motion", "core/query/game_time", "core/query/chat_read",
            "core/query/damage_attacker", "core/query/loop_index", "core/query/melee_target",
            "aeromanip/query/owned_jet_nozzle_count", "meltdowner/target/spatial_address",
            ProgramBindings.CONTROL + "/intrusion_target", ProgramBindings.CONTROL + "/roster", "target/current_target", "target/last_attacker",
            "target/sight_position", "aeromanip/action/structure/control", "aeromanip/action/structure/launch",
            "core/filter/entity/exact", "core/filter/block/exact", "core/filter/entity/alive",
            "core/filter/entity/allied_to", "core/filter/entity/hostile_to", "core/filter/entity/visible_from",
            "core/filter/entity/last_damaged_by", "core/filter/structure/blocks", "core/filter/structure/source",
            "core/filter/structure/valid", ProgramBindings.CONTROL + "/filter/mental_immunity",
            ProgramBindings.CONTROL + "/filter/control_supported", ProgramBindings.CONTROL + "/filter/affected", "core/flow/wait");
    private static final Set<String> CURRENT = Set.of(
            "core/query/factor_look_target", "core/query/factor_raycast", "core/query/factor_nearby",
            "core/query/factor_entity_data", "core/query/text_to_factor", "core/query/factor_block_data",
            "core/query/factor_box_targets", "core/query/crosshair_region", "core/query/mental_work_order", "core/query/mental_role_rosters",
            "core/query/factor_to_text", "core/query/text_concat",
            "core/query/dimension_id", "core/query/damage_amount", "core/query/chat_trigger_message",
            "core/query/factor_shared_variable", "core/query/factor_variable", "core/query/threat_projectiles",
            "core/query/latest_owned_projectile",
            "core/query/reflected_projectiles", ProgramBindings.node("phase"), ProgramBindings.node("nearby"),
            "core/query/factor_chargeable_nearby", "core/query/factor_magnetic_nearby", "core/query/factor_last_attacked",
            ProgramBindings.node("link"),
            "core/spatial/vector_construct", "core/spatial/vector_components", "core/spatial/factor_vector_operation",
            "core/spatial/factor_direction_between", "core/spatial/factor_vector_reverse", "core/spatial/factor_vector_normalize",
            "core/spatial/factor_vector_distance", "core/logic/factor_vector_compare",
            "core/collection/factor_union", "core/collection/factor_intersection", "core/collection/factor_difference",
            "core/collection/factor_count", "core/collection/factor_size_compare",
            "core/collection/factor_nearest_point", "core/collection/factor_nearest_ray", "core/collection/factor_random",
            "core/collection/factor_at", "core/collection/factor_sort_point", "core/collection/factor_sort_ray",
            "core/collection/factor_single", "core/collection/factor_empty", "core/collection/factor_exclude",
            "core/collection/factor_add", "core/collection/factor_limit", "core/collection/factor_sort_entity_data",
            "core/filter/hostile_factor", "core/filter/factor_entity_type", "core/filter/factor_health",
            "core/filter/factor_max_health", "core/filter/factor_block_hardness", "core/filter/factor_block_tag",
            "core/filter/factor_distance", "core/filter/reflected_factor", ProgramBindings.node("filter"),
            "core/filter/magnetic_factor", "core/filter/chargeable_factor", "core/filter/factor_spatial_immunity",
            "core/logic/factor_arithmetic", "core/logic/factor_numeric_compare", "core/logic/text/compare",
            "core/logic/text_split", "core/logic/text_cut", "core/logic/boolean/and", "core/logic/boolean/or", "core/logic/boolean/not",
            "core/logic/factor_select", "core/logic/key_down", "core/query/factor_entity_exists", "core/query/factor_block_exists",
            "core/flow/trigger/hurt", "core/flow/trigger/loop", "core/flow/trigger/melee", "core/flow/trigger/movement",
            "core/flow/trigger/owned_projectile",
            "core/flow/resource_threshold", "core/flow/trigger/chat", "core/flow/skill_trigger", "core/flow/end_run",
            "core/collection/factor_foreach", "core/flow/branch", "core/flow/continue_loop", "core/flow/break_loop",
            "core/state/factor_sample", "core/flow/jump", "core/value/float", "core/value/random_factor_number",
            "core/value/boolean", "core/value/text", "core/value/pi", "core/value/e", "core/value/empty_factor");

    private ProgramFactorCatalog() {
    }

    public static boolean retired(Identifier id, ProgramNodeType<?> type) {
        if (id.equals(CommonProgramNodeIds.DEBUG_OUTPUT)) return true;

        if (id.equals(ElectromasterProgramNodeIds.CURRENT_RECHARGE) && type instanceof Adapter<?>) return true;
        var path = id.getPath();
        if (id.getNamespace().equals("academy") && !(type instanceof ProgramNodeExtension<?>)
                && isSupersededStructureAction(path)) return true;
        return id.getNamespace().equals("academy") && path.startsWith("program/") && !path.contains("/action/")
                && !path.startsWith(PREFIX) && !(type instanceof ProgramNodeExtension<?>)
                && type.role() != ProgramNodeRole.ACTION && !path.endsWith("/entry/on_cast")
                && !ProgramPackageNodes.isCall(id) && !ProgramPackageNodes.isBoundary(id)
                && !CURRENT.contains(path.substring("program/".length()));
    }

    public static boolean usesLegacyActionPorts(Identifier id, ProgramNodeType<?> type, ProgramNodeSchema schema) {
        var path = id.getPath();
        if (id.equals(CommonProgramNodeIds.DEBUG_OUTPUT) || !id.getNamespace().equals("academy")
                || !path.startsWith("program/") || path.startsWith(PREFIX)
                || type instanceof ProgramNodeExtension<?> || type.role() != ProgramNodeRole.ACTION
                || isSupersededStructureAction(path)) return false;
        int domainEnd = path.indexOf('/', "program/".length());
        return domainEnd > 0 && BUILT_IN_DOMAINS.contains(path.substring("program/".length(), domainEnd))
                && Stream.concat(schema.inputs().stream(), schema.outputs().stream())
                .anyMatch(port -> !AUTHORING_TYPES.contains(port.type()));
    }

    private static boolean isSupersededStructureAction(String path) {
        return (path.startsWith("program/accelerator/action/structure/")
                || path.startsWith("program/aeromanip/action/structure/")
                || path.startsWith("program/electromaster/action/structure/"))
                && !path.endsWith("/extract") && !path.endsWith("/staticize");
    }

    public static Identifier requireVariant(Identifier id) {
        return Objects.requireNonNull(variant(id), id::toString);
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

    public static @Nullable Adapter<?> adapter(@Nullable ProgramNodeType<?> type) {
        var underlying = type instanceof ProgramGroupAction<?> group ? group.original() : type;
        return underlying instanceof Adapter<?> adapter ? adapter : null;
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
        if (type.equals(STRUCTURE_OPERATION_RESULT)) return TEXT;
        if (type.equals(CONTROL_DESTINATION)) return FACTOR;
        return bridge(type) == null ? type : FACTOR;
    }

    private static @Nullable BridgeKind collectionMember(ProgramValueType type) {
        if (type.equals(ENTITY_SET)) return BridgeKind.ENTITY;
        if (type.equals(LIVING_ENTITY_SET)) return BridgeKind.LIVING;
        if (type.equals(BLOCK_POSITION_SET)) return BridgeKind.BLOCK;
        if (type.equals(WORLD_POSITION_SET)) return BridgeKind.COORDINATE;
        if (type.equals(DIRECTION_SET)) return BridgeKind.DIRECTION;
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

    public record Adapter<C>(Identifier source, ProgramNodeType<C> original) implements ProgramNodeType<C> {
        private static Entity mentalControlDestination(
                ProgramVmContext context, String port, ProgramFactor factor
        ) {
            var actor = ProgramFactorNodes.player(context);
            if (factor instanceof ProgramFactor.Projection phase && phase.entity().isPresent())
                return ProgramProjection.resolve(context, phase).requireEntity(actor);
            if (!(factor instanceof ProgramFactor.Entity(var entityId))) {
                throw new ProgramActionFailure(ProgramVmDiagnostic.CONTROL_DESTINATION_INPUT_INVALID, port, null);
            }
            var level = BridgeKind.level(context);
            var target = level.getEntity(entityId);
            if (target != null && target.isAlive() && !target.isRemoved()) return target;
            var canProject = ProgramSpacePolicy.canProject(actor);
            for (var other : level.getServer().getAllLevels()) {
                if (other == level) continue;
                var moved = other.getEntity(entityId);
                if (moved != null && moved.isAlive() && !moved.isRemoved()) {
                    if (canProject) {
                        var projected = ProgramProjection.targetAny(actor, other, moved.position(), moved);
                        if (projected == null) throw ProgramProjection.unavailable();
                        return moved;
                    }
                    throw new ProgramActionFailure(ProgramVmDiagnostic.CONTROL_DESTINATION_CROSS_DIMENSION, port, null);
                }
            }
            throw new ProgramActionFailure(ProgramVmDiagnostic.CONTROL_DESTINATION_ENTITY_UNAVAILABLE, port, null);
        }

        @Override
        public Codec<C> configurationCodec() {
            return original.configurationCodec();
        }

        @Override
        public int schemaVersion() {
            return 1;
        }

        @Override
        public ProgramNodeRole role() {
            return original.role();
        }

        @Override
        public ProgramNodePurity purity() {
            return original.purity();
        }

        @Override
        public ProgramNodeScope scope() {
            return original.scope();
        }

        public @Nullable ProgramValueType originalPortType(JsonElement configuration, String name) {
            return original.configurationCodec().parse(JsonOps.INSTANCE, configuration)
                    .result().map(original::resolvedSchema)
                    .flatMap(schema -> schema.input(name).or(() -> schema.output(name)))
                    .map(ProgramPortDefinition::type).orElse(null);
        }

        @Override
        public ProgramNodeSchema schema(C configuration) {
            return convert(original.schema(configuration));
        }

        @Override
        public ProgramNodeSchema resolvedSchema(C configuration) {
            return convert(original.resolvedSchema(configuration));
        }

        @Override
        public List<ProgramConfigurationPort> configurationPorts(C configuration) {
            return original.configurationPorts(configuration).stream()
                    .map(port -> new ProgramConfigurationPort(port.field(), factorType(port.type()))).toList();
        }

        @Override
        public C resolveConfiguration(C configuration, ProgramInputView inputs) {
            var ports = original.configurationPorts(configuration);
            var values = new HashMap<String, List<ProgramValue<?>>>();
            for (var port : ports) {
                var type = port.type();
                var name = port.field();
                values.put(name, inputs.all(name).stream().map(value -> type.equals(INTEGER)
                        ? narrowNumber(value) : value).toList());
            }
            return original.resolveConfiguration(configuration, new ProgramInputView(values));
        }

        @SuppressWarnings("unchecked")
        public ProgramNodeExecutor<C> wrap(ProgramNodeExecutor<?> executor) {
            var typed = (ProgramNodeExecutor<C>) executor;
            return (context, config, inputs) -> execute(typed, context, config, inputs);
        }

        private boolean isMentalControlDestination() {
            return source.equals(AcademyCraft.academy("program/" + ProgramBindings.CONTROL + "/action/path_to"))
                    || source.equals(AcademyCraft.academy("program/" + ProgramBindings.CONTROL + "/action/guard_mode"));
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

                            }
                        }
                        values.add(new ProgramValue<>(port.type(), pairs.stream().map(Member::resolved).toList()));
                        collectionSources.put(port.name(), pairs);
                    } else if (port.type().equals(INTEGER)) {
                        values.add(narrowNumber(value));
                    } else if (port.type().equals(ENTITY_REFERENCE) && isSpatialTransfer()) {
                        if (value.value() instanceof ProgramFactor.Projection phase && phase.entity().isPresent()) {
                            values.add(new ProgramValue<>(ENTITY_REFERENCE, ProgramProjection.resolve(context, phase)));
                        } else if (value.value() instanceof ProgramFactor.Entity(var entityId)) {
                            values.add(new ProgramValue<>(ENTITY_REFERENCE, entityId));
                        } else {
                            throw new IllegalArgumentException("Spatial transfer requires an entity factor");
                        }
                    } else if (port.type().equals(CONTROL_DESTINATION)) {
                        var factor = (ProgramFactor) value.value();
                        if (source.equals(TeleportProgramNodeIds.ENTITY_TELEPORT)
                                && factor instanceof ProgramFactor.Projection phase) {
                            values.add(new ProgramValue<>(ENTITY_REFERENCE, ProgramProjection.resolve(context, phase)));
                        } else if (isMentalControlDestination() && factor instanceof ProgramFactor.Projection phase
                                && phase.entity().isEmpty()) {
                            var handle = ProgramProjection.resolve(context, phase);
                            if (!handle.blockAvailable(ProgramFactorNodes.player(context), false))
                                throw ProgramProjection.unavailable();
                            values.add(new ProgramValue<>(WORLD_POSITION, phase.address()));
                        } else if (factor instanceof ProgramFactor.Vector) {
                            values.add(new ProgramValue<>(WORLD_POSITION, BridgeKind.COORDINATE.unpack(context, factor)));
                        } else {
                            values.add(new ProgramValue<>(ENTITY_REFERENCE, isMentalControlDestination()
                                    ? mentalControlDestination(context, port.name(), factor)
                                    : BridgeKind.ENTITY.unpack(context, factor)));
                        }
                    } else if (port.type().equals(WORLD_POSITION) && (isSpatialTransfer() || isSafeTeleport())) {
                        var vector = (ProgramVector) value.value();
                        var dimensionPort = port.name().equals("target_position") || isSafeTeleport()
                                ? "target_dimension" : "source_dimension";
                        var dimension = inputs.first(dimensionPort)
                                .map(name -> Identifier.tryParse((String) name.value()));
                        if (dimension.isEmpty() && inputs.first(dimensionPort).isPresent()) {
                            throw new IllegalArgumentException("Invalid dimension identifier for " + dimensionPort);
                        }
                        var level = dimension.orElseGet(() -> vector.position(BridgeKind.level(context).dimension().identifier()).dimension());
                        values.add(new ProgramValue<>(WORLD_POSITION, new ProgramWorldPosition(
                                level, vector.x(), vector.y(), vector.z())));
                    } else if (kind != null) {
                        var factor = value.value() instanceof ProgramVector vector
                                ? new ProgramFactor.Vector(vector) : (ProgramFactor) value.value();
                        values.add(new ProgramValue<>(port.type(), kind.unpack(context, factor)));
                    } else {
                        values.add(value);
                    }
                }
                if (values.isEmpty() && usesDefaultRadius(port.name())) {
                    var caster = context.attachment(ProgramExecutionFrame.class)
                            .flatMap(frame -> frame.environment(ProgramTargetResolver.class))
                            .map(ProgramTargetResolver::caster).orElse(null);
                    values.add(new ProgramValue<>(FLOAT,
                            caster instanceof ServerPlayer player
                                    ? (ProgramSpacePolicy.canProject(player)
                                    ? Double.MAX_VALUE
                                    : ProgramFactorSpatialNodes.queryLimit(player))
                                    : ServerAeromanipProgramRuntime.MAX_QUERY_RANGE));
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
                } else if (type.equals(CONTROL_DESTINATION)) {
                    var factor = switch ((ControlDestination) value.value()) {
                        case ControlDestination.Entity entity -> new ProgramFactor.Entity(entity.uuid());
                        case ControlDestination.Position position -> {
                            var point = position.value();
                            if (!position.dimension().equals(BridgeKind.level(context).dimension().identifier())) {
                                var actor = ProgramFactorNodes.player(context);
                                if (!ProgramSpacePolicy.canProject(actor)) {
                                    throw new ProgramActionFailure(ProgramVmDiagnostic.CONTROL_DESTINATION_CROSS_DIMENSION,
                                            port.name(), null);
                                }
                                yield new ProgramFactor.Vector(ProgramVector.addressed(new ProgramWorldPosition(
                                        position.dimension(), point.x, point.y, point.z)));
                            }
                            yield new ProgramFactor.Vector(new ProgramVector(point.x, point.y, point.z));
                        }
                    };
                    outputs.put(port.name(), new ProgramValue<>(FACTOR, factor));
                } else if (type.equals(STRUCTURE_OPERATION_RESULT)) {
                    outputs.put(port.name(), structureResult(value));
                } else if (source.equals(MeltdownerProgramNodeIds.SPATIAL_ADDRESS) && type.equals(WORLD_POSITION)) {
                    var position = (ProgramWorldPosition) value.value();
                    outputs.put(port.name(), new ProgramValue<>(VECTOR, ProgramVector.addressed(position)));
                    outputs.put("dimension", new ProgramValue<>(TEXT, position.dimension().toString()));
                } else if (kind != null) {
                    var factor = kind.pack(context, value.value());
                    outputs.put(port.name(), factor instanceof ProgramFactor.Vector(var vector)
                            ? new ProgramValue<>(VECTOR, vector) : new ProgramValue<>(FACTOR, factor));
                } else {
                    outputs.put(port.name(), value);
                }
            }
            return new ProgramNodeStep(step.directive(), outputs, step.flowOutput(), step.delayTicks());
        }

        private boolean usesDefaultRadius(String port) {
            return port.equals("radius") && source.getPath().equals("program/aeromanip/query/owned_jet_nozzle_count");
        }

        private boolean isSpatialTransfer() {
            return source.equals(MeltdownerProgramNodeIds.ENTITY_TRANSFER)
                    || source.equals(MeltdownerProgramNodeIds.BLOCK_TRANSFER);
        }

        private boolean isSafeTeleport() {
            return source.equals(TeleportProgramNodeIds.SELF_TELEPORT);
        }

        private ProgramNodeSchema convert(ProgramNodeSchema schema) {
            var inputs = new ArrayList<ProgramPortDefinition>();
            for (var port : schema.inputs()) {
                inputs.add(new ProgramPortDefinition(port.name(), factorType(port.type()),
                        port.required() && !usesDefaultRadius(port.name()), port.maxConnections()));
            }
            if (isSpatialTransfer()) {
                inputs.add(ProgramPortDefinition.optionalInput("source_dimension", TEXT));
            }
            if (isSpatialTransfer() || isSafeTeleport()) {
                inputs.add(ProgramPortDefinition.optionalInput("target_dimension", TEXT));
            }
            var outputs = new ArrayList<ProgramPortDefinition>();
            for (var port : schema.outputs()) {
                outputs.add(new ProgramPortDefinition(port.name(), factorType(port.type()), port.required(), port.maxConnections()));
            }
            if (source.equals(MeltdownerProgramNodeIds.SPATIAL_ADDRESS)) {
                outputs.add(ProgramPortDefinition.output("dimension", TEXT));
            }
            return new ProgramNodeSchema(inputs, outputs);
        }
    }

    private record Member(ProgramFactor factor, Object resolved) {
    }
}
