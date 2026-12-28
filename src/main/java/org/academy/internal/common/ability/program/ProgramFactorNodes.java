package org.academy.internal.common.ability.program;

import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.MapCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.*;
import org.academy.api.server.ability.program.ProgramSkillCasting;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import static org.academy.api.common.ability.program.ProgramPortDefinition.optionalInput;
import static org.academy.api.common.ability.program.ProgramPortDefinition.output;
import static org.academy.api.common.ability.program.ProgramPortDefinition.requiredInput;
import static org.academy.api.common.ability.program.ProgramValueTypes.*;

/** Common factor nodes with their schema and executor declared together. */
public final class ProgramFactorNodes {
    private static final Codec<VoidConfig> UNIT = MapCodec.unit(VoidConfig.INSTANCE).codec();
    private static final Codec<String> NAME = Codec.STRING.fieldOf("name").codec();
    private static final Codec<String> TARGET_KIND = Codec.STRING.validate(kind -> switch (kind) {
        case "any", "entity", "block", "structure" -> DataResult.success(kind);
        default -> DataResult.error(() -> "Unknown factor target kind");
    }).optionalFieldOf("kind").xmap(value -> value.orElse("any"), Optional::of).codec();
    private static final Codec<String> SKILL = Codec.STRING.validate(name ->
            Identifier.tryParse(name) != null ? DataResult.success(name)
                    : DataResult.error(() -> "Invalid skill identifier")).fieldOf("skill").codec();

    private static final List<Entry<?>> ENTRIES = List.of(
            // Saved legacy recipes can feed factor actions explicitly without relaxing port compatibility.
            // This node deliberately stays out of the current authoring catalog.
            new Entry<>("compat/template_factor", TemplateFactor.CODEC, TemplateFactor.BLOCK,
                    kind -> schema(List.of(requiredInput("value", kind.input())), output("value", kind.output())),
                    ProgramNodeRole.QUERY, ProgramNodePurity.WORLD_QUERY, ProgramFactorNodes::convertTemplateFactor),
            pure("value/empty_factor", schema(List.of(), output("value", FACTOR)),
                    (context, config, inputs) -> data(ProgramFactor.Empty.INSTANCE)),
            pure("collection/factor_empty", schema(List.of(), output("value", FACTOR_COLLECTION)),
                    (context, config, inputs) -> collection(new ProgramFactor.Collection(List.of()))),
            pure("collection/factor_single", schema(List.of(requiredInput("value", FACTOR)),
                            output("result", FACTOR_COLLECTION)),
                    (context, config, inputs) -> result(single(inputs))),
            pure("collection/factor_add", itemSchema(),
                    (context, config, inputs) -> result(members(inputs, "collection").union(single(inputs)))),
            pure("collection/factor_exclude", itemSchema(),
                    (context, config, inputs) -> result(members(inputs, "collection").difference(single(inputs)))),
            pure("collection/factor_union", pairSchema(),
                    (context, config, inputs) -> result(members(inputs, "left").union(members(inputs, "right")))),
            pure("collection/factor_intersection", pairSchema(),
                    (context, config, inputs) -> result(members(inputs, "left").intersection(members(inputs, "right")))),
            pure("collection/factor_difference", pairSchema(),
                    (context, config, inputs) -> result(members(inputs, "left").difference(members(inputs, "right")))),
            new Entry<>("collection/factor_at", TARGET_KIND, "entity",
                    ignored -> schema(List.of(requiredInput("collection", FACTOR_COLLECTION),
                            requiredInput("index", FLOAT)), output("value", FACTOR)),
                    ProgramNodeRole.QUERY, ProgramNodePurity.PURE,
                    (context, kind, inputs) -> data(new ProgramFactor.Collection(targets(inputs, kind)).at(new ProgramFactor.Numeric(
                            ((Number) inputs.requireCompatible("index", FLOAT).value()).doubleValue())))),
            new Entry<>("collection/factor_foreach", TARGET_KIND, "entity",
                    ignored -> schema(List.of(flowInput(), requiredInput("collection", FACTOR_COLLECTION)),
                            flowOutput("body"), flowOutput("done"), output("value", FACTOR), output("index", FLOAT)),
                    ProgramNodeRole.CONTROL, ProgramNodePurity.STATE, ProgramFactorNodes::iterate),
            new Entry<>("collection/factor_random", TARGET_KIND, "entity",
                    ignored -> schema(List.of(requiredInput("collection", FACTOR_COLLECTION)), output("value", FACTOR)),
                    ProgramNodeRole.QUERY, ProgramNodePurity.WORLD_QUERY, (context, kind, inputs) -> {
                        var choices = targets(inputs, kind);
                        return data(choices.isEmpty() ? ProgramFactor.Empty.INSTANCE
                                : choices.get(player(context).getRandom().nextInt(choices.size())));
                    }),
            new Entry<>("collection/factor_nearest_point", TARGET_KIND, "entity",
                    ignored -> schema(List.of(requiredInput("collection", FACTOR_COLLECTION),
                            requiredInput("position", VECTOR)), output("value", FACTOR)),
                    ProgramNodeRole.QUERY, ProgramNodePurity.WORLD_QUERY,
                    (context, kind, inputs) -> nearest(context, kind, inputs, false)),
            new Entry<>("collection/factor_nearest_ray", TARGET_KIND, "entity",
                    ignored -> schema(List.of(requiredInput("collection", FACTOR_COLLECTION),
                            requiredInput("position", VECTOR), requiredInput("direction", VECTOR)), output("value", FACTOR)),
                    ProgramNodeRole.QUERY, ProgramNodePurity.WORLD_QUERY,
                    (context, kind, inputs) -> nearest(context, kind, inputs, true)),
            distanceSort("collection/factor_sort_point", false),
            distanceSort("collection/factor_sort_ray", true),
            pure("value/pi", schema(List.of(), output("value", FLOAT)),
                    (context, config, inputs) -> ProgramNodeStep.data(Map.of("value", new ProgramValue<>(FLOAT, Math.PI)))),
            pure("value/e", schema(List.of(), output("value", FLOAT)),
                    (context, config, inputs) -> ProgramNodeStep.data(Map.of("value", new ProgramValue<>(FLOAT, Math.E)))),
            new Entry<>("query/dimension_id", UNIT, VoidConfig.INSTANCE,
                    ignored -> schema(List.of(), output("value", TEXT)), ProgramNodeRole.QUERY, ProgramNodePurity.WORLD_QUERY,
                    (context, config, inputs) -> ProgramNodeStep.data(Map.of("value", new ProgramValue<>(TEXT,
                            BridgeKind.level(context).dimension().identifier().toString())))),
            new Entry<>("state/factor_sample", UNIT, VoidConfig.INSTANCE,
                    ignored -> schema(List.of(flowInput(), requiredInput("value", FACTOR)),
                            flowOutput("flow"), output("value", FACTOR)),
                    ProgramNodeRole.CONTROL, ProgramNodePurity.STATE, (context, config, inputs) ->
                            ProgramNodeStep.next("flow", Map.of("value", new ProgramValue<>(FACTOR, factor(inputs, "value"))))),
            pure("logic/factor_select", schema(List.of(requiredInput("condition", BOOLEAN),
                            requiredInput("true_value", FACTOR), requiredInput("false_value", FACTOR)),
                            output("value", FACTOR)),
                    (context, config, inputs) -> data(factor(inputs,
                            selectedPort((Boolean) inputs.require("condition", BOOLEAN).value())))),
            variable("query/factor_variable", false, false, false),
            variable("query/factor_shared_variable", true, false, false),
            variable("action/factor_variable_set", false, true, false),
            variable("action/factor_variable_clear", false, true, true),
            variable("action/factor_shared_variable_set", true, true, false),
            variable("action/factor_shared_variable_clear", true, true, true),
            new Entry<>("action/chat_text", Codec.BOOL.fieldOf("public").codec(), false,
                    ignored -> schema(List.of(flowInput(), requiredInput("text", TEXT)), flowOutput("flow")),
                    ProgramNodeRole.ACTION, ProgramNodePurity.ACTION, (context, publicly, inputs) -> {
                        var player = player(context);
                        var text = (String) inputs.requireCompatible("text", TEXT).value();
                        frame(context).stage(context, () -> {
                            ProgramChatActions.send(player, text, publicly);
                            return ProgramActionTransaction.Undo.NONE;
                        });
                        return ProgramNodeStep.next("flow");
                    }),
            new Entry<>("action/chat_prefix", UNIT, VoidConfig.INSTANCE,
                    ignored -> schema(List.of(flowInput(), requiredInput("text", TEXT)), flowOutput("flow")),
                    ProgramNodeRole.ACTION, ProgramNodePurity.ACTION, (context, config, inputs) -> {
                        var player = player(context);
                        var prefix = (String) inputs.requireCompatible("text", TEXT).value();
                        frame(context).stage(context, () -> ProgramChatActions.replacePrefix(player.getUUID(), prefix));
                        return ProgramNodeStep.next("flow");
                    }),
            new Entry<>("action/mute", UNIT, VoidConfig.INSTANCE,
                    ignored -> schema(List.of(flowInput()), flowOutput("flow")),
                    ProgramNodeRole.ACTION, ProgramNodePurity.STATE, (context, config, inputs) -> {
                        frame(context).muteSounds();
                        return ProgramNodeStep.next("flow");
                    }),
            new Entry<>("action/silence_errors", UNIT, VoidConfig.INSTANCE,
                    ignored -> schema(List.of(flowInput()), flowOutput("flow")),
                    ProgramNodeRole.ACTION, ProgramNodePurity.STATE, (context, config, inputs) -> {
                        frame(context).invocation().ifPresent(ProgramInvocationContext::silenceErrors);
                        return ProgramNodeStep.next("flow");
                    }),
            new Entry<>("flow/resource_threshold", ProgramTriggers.ThresholdConfiguration.CODEC,
                    new ProgramTriggers.ThresholdConfiguration("hp", false, 10),
                    ignored -> schema(List.of(), flowOutput("flow")), ProgramNodeRole.ENTRY,
                    ProgramNodePurity.PURE, (context, config, inputs) -> ProgramNodeStep.next("flow")),
            new Entry<>("flow/skill_trigger", SKILL, "academy:vortex_pull",
                    ignored -> schema(List.of(), flowOutput("flow")), ProgramNodeRole.ENTRY,
                    ProgramNodePurity.PURE, (context, config, inputs) -> ProgramNodeStep.next("flow")),
            new Entry<>("flow/jump", UNIT, VoidConfig.INSTANCE,
                    ignored -> schema(List.of(flowInput(), requiredInput("node_id", FLOAT))),
                    ProgramNodeRole.CONTROL, ProgramNodePurity.STATE, (context, config, inputs) ->
                    ProgramNodeStep.jump(new ProgramFactor.Numeric(((Number) inputs.requireCompatible("node_id", FLOAT)
                            .value()).doubleValue()).floorToInt(0, Integer.MAX_VALUE))),
            new Entry<>("flow/end_run", UNIT, VoidConfig.INSTANCE, ignored -> schema(List.of(flowInput())),
                    ProgramNodeRole.CONTROL, ProgramNodePurity.STATE, (context, config, inputs) -> {
                        frame(context).invocation().ifPresent(ProgramInvocationContext::requestLoopStop);
                        return ProgramNodeStep.stop();
                    }),
            new Entry<>("action/cast_skill", SKILL, "academy:vortex_pull",
                    ignored -> schema(List.of(flowInput(), optionalInput("skill", TEXT)), flowOutput("flow")),
                    ProgramNodeRole.ACTION, ProgramNodePurity.ACTION, (context, config, inputs) -> {
                        var player = player(context);
                        var skill = Identifier.parse(inputs.first("skill").map(value -> (String) value.value()).orElse(config));
                        frame(context).stage(context, () -> {
                            if (!ProgramSkillCasting.tryCast(player, skill)) {
                                throw new ProgramActionFailure(ProgramVmDiagnostic.ACTION_REJECTED,
                                        "Skill is unavailable for program casting");
                            }
                            return ProgramActionTransaction.Undo.NONE;
                        });
                        return ProgramNodeStep.next("flow");
                    })
    );

    private ProgramFactorNodes() {
    }

    public static void registerTypes(Map<Identifier, ProgramNodeType<?>> types) {
        for (var entry : ENTRIES) types.put(entry.id(), entry);
    }

    static void registerExecutors(Map<Identifier, ProgramNodeExecutor<?>> executors) {
        for (var entry : ENTRIES) executors.put(entry.id(), entry.executor());
    }

    public static JsonObject defaultConfiguration(Identifier id) {
        for (var entry : ENTRIES) {
            if (entry.id().equals(id)) return entry.encodeDefault();
        }
        return new JsonObject();
    }

    public static boolean selectsTargetKind(Identifier id) {
        return switch (id.getPath()) {
            case "program/core/collection/factor_at", "program/core/collection/factor_foreach",
                 "program/core/collection/factor_random", "program/core/collection/factor_nearest_point",
                 "program/core/collection/factor_nearest_ray", "program/core/collection/factor_sort_point",
                 "program/core/collection/factor_sort_ray" -> true;
            default -> false;
        };
    }

    private static Entry<VoidConfig> pure(String path, ProgramNodeSchema schema, ProgramNodeExecutor<VoidConfig> executor) {
        return new Entry<>(path, UNIT, VoidConfig.INSTANCE, ignored -> schema, ProgramNodeRole.VALUE,
                ProgramNodePurity.PURE, executor);
    }

    private static Entry<String> variable(String path, boolean shared, boolean action, boolean clear) {
        var inputs = new ArrayList<ProgramPortDefinition>();
        if (action) {
            inputs.add(flowInput());
            if (!clear) inputs.add(requiredInput("value", FACTOR));
        }
        inputs.add(optionalInput("name", TEXT));
        var schema = action ? schema(inputs, flowOutput("flow"))
                : schema(inputs, output("value", FACTOR), output("exists", BOOLEAN));
        return new Entry<>(path, NAME, "value", ignored -> schema,
                action ? ProgramNodeRole.ACTION : ProgramNodeRole.QUERY,
                    action ? (shared ? ProgramNodePurity.ACTION : ProgramNodePurity.STATE) : ProgramNodePurity.WORLD_QUERY,
                (context, configured, values) -> {
                    var name = values.first("name").map(value -> (String) value.value()).orElse(configured);
                    ProgramSharedVariables.validateName(name);
                    if (action) {
                        var value = clear ? null : new ProgramValue<>(FACTOR, factor(values, "value"));
                        if (shared) CommonProgramExecutors.changeSharedFactor(context, name, value);
                        else if (clear) context.removeVariable(name);
                        else context.setVariable(name, value);
                        return ProgramNodeStep.next("flow");
                    }
                    var stored = shared ? CommonProgramExecutors.readSharedFactor(context, name) : context.variable(name);
                    var factor = stored.map(ProgramValue::value).filter(ProgramFactor.class::isInstance)
                            .map(ProgramFactor.class::cast);
                    return ProgramNodeStep.data(Map.of(
                            "value", new ProgramValue<>(FACTOR, factor.orElse(ProgramFactor.Empty.INSTANCE)),
                            "exists", new ProgramValue<>(BOOLEAN, factor.isPresent())));
                });
    }

    private static ProgramNodeSchema itemSchema() {
        return schema(List.of(requiredInput("collection", FACTOR_COLLECTION), requiredInput("value", FACTOR)),
                output("result", FACTOR_COLLECTION));
    }

    private static ProgramNodeSchema pairSchema() {
        return schema(List.of(requiredInput("left", FACTOR_COLLECTION), requiredInput("right", FACTOR_COLLECTION)),
                output("result", FACTOR_COLLECTION));
    }

    private static ProgramNodeSchema schema(List<ProgramPortDefinition> inputs, ProgramPortDefinition... outputs) {
        return new ProgramNodeSchema(inputs, List.of(outputs));
    }

    private static ProgramExecutionFrame frame(ProgramVmContext context) {
        return context.attachment(ProgramExecutionFrame.class).orElseThrow();
    }

    static ServerPlayer player(ProgramVmContext context) {
        if (context.targetResolver().orElseThrow().caster() instanceof ServerPlayer player) return player;
        throw new IllegalStateException("Program chat requires a server player");
    }

    private static ProgramPortDefinition flowInput() {
        return new ProgramPortDefinition("flow", FLOW, true, ProgramPortDefinition.UNBOUNDED_CONNECTIONS);
    }

    private static ProgramPortDefinition flowOutput(String port) {
        return new ProgramPortDefinition(port, FLOW, false, 1);
    }

    static String selectedPort(boolean condition) {
        return condition ? "true_value" : "false_value";
    }

    private static ProgramFactor factor(ProgramInputView inputs, String port) {
        return (ProgramFactor) inputs.requireCompatible(port, FACTOR).value();
    }

    private static ProgramFactor.Collection members(ProgramInputView inputs, String port) {
        return (ProgramFactor.Collection) inputs.require(port, FACTOR_COLLECTION).value();
    }

    private static ProgramFactor.Collection single(ProgramInputView inputs) {
        return new ProgramFactor.Collection(List.of(factor(inputs, "value")));
    }

    private static ProgramNodeStep iterate(ProgramVmContext context, String kind, ProgramInputView inputs) {
        var key = ProgramVmContext.structuredLoopStateKey(context.nodeId());
        var iteration = context.executorState(key).map(Iteration.class::cast)
                .orElseGet(() -> new Iteration(targets(inputs, kind), 0));
        var index = iteration.index();
        if (index == iteration.values().size()) {
            context.removeExecutorState(key);
            return ProgramNodeStep.next("done");
        }
        context.setExecutorState(key, new Iteration(iteration.values(), index + 1));
        return ProgramNodeStep.call("body", Map.of(
                "value", new ProgramValue<>(FACTOR, iteration.values().get(index)),
                "index", new ProgramValue<>(FLOAT, index + 1.0)));
    }

    private static List<ProgramFactor> targets(ProgramInputView inputs, String kind) {
        var values = members(inputs, "collection").values();
        return switch (kind) {
            case "entity" -> values.stream().filter(value -> value instanceof ProgramFactor.Entity
                    || value instanceof ProgramFactor.Projection phase && phase.entity().isPresent()).toList();
            case "block" -> values.stream().filter(value -> value instanceof ProgramFactor.Vector
                    || value instanceof ProgramFactor.Projection phase && phase.entity().isEmpty()).toList();
            case "structure" -> values.stream().filter(ProgramFactor.Structure.class::isInstance).toList();
            default -> values;
        };
    }

    private static ProgramNodeStep nearest(ProgramVmContext context, String kind, ProgramInputView inputs, boolean ray) {
        var candidates = measured(context, kind, inputs, ray, true);
        return data(candidates.stream().min(Comparator.comparingDouble(Measured::distance))
                .map(Measured::factor).orElse(ProgramFactor.Empty.INSTANCE));
    }

    private static Entry<String> distanceSort(String id, boolean ray) {
        return new Entry<>(id, TARGET_KIND, "any", ignored -> {
            var inputs = new ArrayList<>(List.of(requiredInput("collection", FACTOR_COLLECTION),
                    requiredInput("position", VECTOR), optionalInput("descending", BOOLEAN)));
            if (ray) inputs.add(requiredInput("direction", VECTOR));
            return schema(inputs, output("result", FACTOR_COLLECTION));
        }, ProgramNodeRole.QUERY, ProgramNodePurity.WORLD_QUERY, (context, kind, inputs) -> {
            var order = Comparator.comparingDouble(Measured::distance);
            if (inputs.first("descending").map(value -> (boolean) value.value()).orElse(false)) order = order.reversed();
            return result(new ProgramFactor.Collection(measured(context, kind, inputs, ray, false).stream().sorted(order)
                    .map(Measured::factor).toList()));
        });
    }

    private static List<Measured> measured(
            ProgramVmContext context, String kind, ProgramInputView inputs, boolean ray, boolean selecting) {
        var origin = (ProgramVector) inputs.require("position", VECTOR).value();
        ProgramVector direction = null;
        if (ray) {
            var vector = (ProgramVector) inputs.require("direction", VECTOR).value();
            try {
                direction = ProgramVector.of(vector.direction());
            } catch (IllegalStateException zeroDirection) {
                throw new ProgramActionFailure(ProgramVmDiagnostic.RAY_DIRECTION_ZERO, "direction", null);
            }
        }
        var resolver = context.targetResolver().orElseThrow();
        var level = BridgeKind.level(context);
        var caster = selecting ? player(context) : null;
        var dimension = level.dimension().identifier();
        var address = origin.position(dimension);
        var area = caster == null ? null : ProgramReach.query(caster).resolve();
        if (area != null && ProgramProjection.remote(caster, address, area)) {
            ProgramProjection.requirePoint(caster, address);
        }
        var measured = new ArrayList<Measured>();
        for (var value : targets(inputs, kind)) {
            var position = switch (value) {
                case ProgramFactor.Vector vector -> vector.value();
                case ProgramFactor.Projection phase -> {
                    var projection = ProgramProjection.handles(context).find(phase);
                    if (projection == null || !projection.available(player(context), false)) yield null;
                    if (phase.entity().isEmpty()) yield ProgramVector.addressed(phase.address());
                    var p = projection.requireEntity(player(context)).position();
                    yield new ProgramVector(p.x, p.y, p.z, phase.address().dimension());
                }
                case ProgramFactor.Entity entity -> {
                    var candidate = level.getEntity(entity.id());
                    yield candidate == null ? null : resolver.positionOf(candidate).map(ProgramVector::of).orElse(null);
                }
                case ProgramFactor.Structure structure -> resolver.structureMotion(structure.value()).map(motion -> {
                    var center = motion.pose().localToWorldPoint(motion.localCenterOfMass());
                    return new ProgramVector(center.x, center.y, center.z);
                }).orElse(null);
                default -> null;
            };
            if (position == null) continue;
            var candidate = position.position(dimension);
            if (!address.dimension().equals(candidate.dimension())) continue;
            if (area != null && (!dimension.equals(candidate.dimension()) || !area.permitsStep(
                    new Vec3(origin.x(), origin.y(), origin.z()), new Vec3(position.x(), position.y(), position.z())))
                    && ProgramProjection.at(caster, candidate) == null) continue;
            var offset = position.subtract(origin);
            var distance = direction == null ? offset.lengthSquared()
                    : offset.subtract(direction.scale(Math.max(0, offset.dot(direction)))).lengthSquared();
            if (Double.isFinite(distance)) measured.add(new Measured(value, distance));
        }
        return measured;
    }

    private static ProgramNodeStep data(ProgramFactor value) {
        return ProgramNodeStep.data(Map.of("value", new ProgramValue<>(FACTOR, value)));
    }

    private static ProgramNodeStep collection(ProgramFactor.Collection value) {
        return ProgramNodeStep.data(Map.of("value", new ProgramValue<>(FACTOR_COLLECTION, value)));
    }

    private static ProgramNodeStep result(ProgramFactor.Collection value) {
        return ProgramNodeStep.data(Map.of("result", new ProgramValue<>(FACTOR_COLLECTION, value)));
    }

    private enum TemplateFactor implements StringRepresentable {
        BLOCK("block"), POSITION("position"), ENTITIES("entities");

        static final Codec<TemplateFactor> CODEC = StringRepresentable
                .fromEnum(TemplateFactor::values).fieldOf("kind").codec();
        private final String name;

        TemplateFactor(String name) { this.name = name; }

        ProgramValueType input() {
            return switch (this) {
                case BLOCK -> BLOCK_POSITION;
                case POSITION -> WORLD_POSITION;
                case ENTITIES -> ENTITY_SET;
            };
        }

        ProgramValueType output() { return this == ENTITIES ? FACTOR_COLLECTION : VECTOR; }

        @Override public String getSerializedName() { return name; }
    }

    private static ProgramNodeStep convertTemplateFactor(ProgramVmContext context, TemplateFactor kind, ProgramInputView inputs) {
        var value = inputs.require("value", kind.input()).value();
        var result = switch (kind) {
            case BLOCK -> ((ProgramFactor.Vector) BridgeKind.BLOCK.pack(context, value)).value();
            case POSITION -> ((ProgramFactor.Vector) BridgeKind.COORDINATE.pack(context, value)).value();
            case ENTITIES -> new ProgramFactor.Collection(((List<?>) value).stream()
                    .map(entity -> BridgeKind.ENTITY.pack(context, entity)).toList());
        };
        return ProgramNodeStep.data(Map.of("value", new ProgramValue<>(kind.output(), result)));
    }

    enum BridgeKind {
        DIRECTION, COORDINATE, BLOCK, ENTITY, LIVING, STRUCTURE;

        ProgramFactor pack(ProgramVmContext context, Object value) {
            return switch (this) {
                case DIRECTION -> new ProgramFactor.Vector(ProgramVector.of((ProgramDirection) value));
                case COORDINATE -> fromPosition(context, (ProgramWorldPosition) value);
                case BLOCK -> fromPosition(context, ((ProgramBlockPosition) value).center());
                case ENTITY, LIVING -> {
                    var entity = (Entity) value;
                    if (entity.level() instanceof ServerLevel world && world != level(context))
                        yield ProgramProjection.entityFactor(context, player(context), world, entity.position(), entity);
                    yield new ProgramFactor.Entity(entity.getUUID());
                }
                case STRUCTURE -> new ProgramFactor.Structure((ProgramStructureReference) value);
            };
        }

        Object unpack(ProgramVmContext context, ProgramFactor factor) {
            return switch (this) {
                case DIRECTION -> require(factor, ProgramFactor.Vector.class).value().direction();
                case COORDINATE -> {
                    if (factor instanceof ProgramFactor.Projection phase) {
                        var handle = ProgramProjection.resolve(context, phase);
                        if (handle.isEntityProjection()) {
                            var entity = handle.requireEntity(player(context));
                            yield new ProgramWorldPosition(entity.level().dimension().identifier(),
                                    entity.getX(), entity.getY(), entity.getZ());
                        }
                        if (!handle.blockAvailable(player(context), false)) {
                            throw ProgramProjection.unavailable();
                        }
                        yield phase.address();
                    }
                    yield position(context, factor);
                }
                case BLOCK -> {
                    if (factor instanceof ProgramFactor.Projection phase) {
                        var handle = ProgramProjection.resolve(context, phase);
                        if (handle.isEntityProjection()) {
                            var entity = handle.requireEntity(player(context));
                            yield ProgramBlockPosition.containing(new ProgramWorldPosition(
                                    entity.level().dimension().identifier(), entity.getX(), entity.getY(), entity.getZ()));
                        }
                        if (!handle.blockAvailable(player(context), false)) {
                            throw ProgramProjection.unavailable();
                        }
                        yield ProgramBlockPosition.containing(phase.address());
                    }
                    yield ProgramBlockPosition.containing(position(context, factor));
                }
                case ENTITY, LIVING -> {
                    var node = ProgramFactorCatalog.source(context.nodeType());
                    var actor = player(context);
                    if (factor instanceof ProgramFactor.Entity(var entityId) && node.getNamespace().equals(AcademyCraft.MOD_ID)
                            && projectedAction(node.getPath())) {
                        var candidate = findEntity(actor, entityId);
                        if (candidate != null && ProgramSpacePolicy.canProject(actor)
                                && (candidate.level() != actor.level() || !ProgramReach.action(actor).contains(candidate.position()))
                                && candidate.level() instanceof ServerLevel targetLevel) {
                            var projection = ProgramProjection.targetAny(actor, targetLevel, candidate.position(), candidate);
                            if (projection == null) throw ProgramProjection.unavailable();
                            yield projection;
                        }
                    }
                    if (factor instanceof ProgramFactor.Projection phase && phase.entity().isPresent()) {
                        var handle = frame(context).projections().require(phase);
                        if (node.getNamespace().equals(AcademyCraft.MOD_ID) && projectedAction(node.getPath())) {
                            yield handle;
                        }
                        yield this == LIVING ? handle.requireLiving(actor) : handle.requireEntity(actor);
                    }
                    if (factor instanceof ProgramFactor.Projection) {
                        throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_TYPE_UNSUPPORTED, "entity", "projection");
                    }
                    var entity = findEntity(actor, require(factor, ProgramFactor.Entity.class).id());
                    if (entity == null || entity.isRemoved() || (this == LIVING
                            && !(entity instanceof LivingEntity))) {
                        throw new IllegalArgumentException("Factor entity is unavailable in this dimension");
                    }
                    yield entity;
                }
                case STRUCTURE -> {
                    var structure = require(factor, ProgramFactor.Structure.class).value();
                    if (!context.targetResolver().orElseThrow().isStructureValid(structure)) {
                        throw new IllegalArgumentException("Factor structure is unavailable or has been reactivated");
                    }
                    yield structure;
                }
            };
        }

        private static @Nullable Entity findEntity(ServerPlayer actor, UUID id) {
            var local = actor.level().getEntity(id);
            if (local != null) return local;
            if (!ProgramSpacePolicy.canProject(actor)) return null;
            for (var other : actor.level().getServer().getAllLevels()) {
                if (other == actor.level()) continue;
                var candidate = other.getEntity(id);
                if (candidate != null) return candidate;
            }
            return null;
        }

        private static boolean projectedAction(String path) {
            return switch (path) {
                case "program/electromaster/action/arc_discharge", "program/core/action/factor_vector_push",
                     "program/accelerator/action/redirect_projectile", "program/core/action/destroy_projectile",
                     "program/accelerator/action/separate_entity", "program/accelerator/action/apply_vector",
                     "program/core/action/factor_airflow_push", "program/core/action/factor_magnetic_push",
                     "program/teleport/action/entity_teleport", "program/teleport/logic/space_safety",
                     "program/accelerator/action/kinetic_shockwave", "program/core/action/vector_kinetic_strike",
                     "program/core/action/relative_teleport", "program/accelerator/action/rewrite_motion",
                     "program/meltdowner/action/atomic_jet",
                     "program/electromaster/action/chain_discharge", "program/electromaster/action/current_recharge",
                     "program/electromaster/action/magnetic_move", "program/aeromanip/action/airflow_push",
                     "program/aeromanip/action/converging_airflow",
                     "program/aeromanip/action/place_temporary_jet_nozzle",
                     "program/core/action/spatial_impact" -> true;
                default -> false;
            };
        }

        private static ProgramFactor fromPosition(ProgramVmContext context, ProgramWorldPosition position) {
            if (!level(context).dimension().identifier().equals(position.dimension())) {
                ProgramProjection.requirePoint(player(context), position);
                return new ProgramFactor.Vector(ProgramVector.addressed(position));
            }
            return new ProgramFactor.Vector(ProgramVector.of(position));
        }

        private static ProgramWorldPosition position(ProgramVmContext context, ProgramFactor factor) {
            var vector = require(factor, ProgramFactor.Vector.class).value();
            return vector.position(level(context).dimension().identifier());
        }

        static ServerLevel level(ProgramVmContext context) {
            if (context.targetResolver().orElseThrow().caster() instanceof Entity entity
                    && entity.level() instanceof ServerLevel level) return level;
            throw new IllegalStateException("Factor conversion requires a server world");
        }

        private static <T extends ProgramFactor> T require(ProgramFactor factor, Class<T> type) {
            if (!type.isInstance(factor)) throw new IllegalArgumentException("Factor does not match the chosen kind");
            return type.cast(factor);
        }
    }

    private enum VoidConfig { INSTANCE }

    private record Iteration(List<ProgramFactor> values, int index) {
    }

    private record Measured(ProgramFactor factor, double distance) {
    }

    record Entry<C>(String path, Codec<C> configurationCodec, C defaultValue,
                            Function<C, ProgramNodeSchema> schemas, ProgramNodeRole role, ProgramNodePurity purity,
                            ProgramNodeExecutor<C> executor, ProgramNodeScope scope) implements ProgramNodeType<C> {
        Entry(String path, Codec<C> configurationCodec, C defaultValue,
              Function<C, ProgramNodeSchema> schemas, ProgramNodeRole role, ProgramNodePurity purity,
              ProgramNodeExecutor<C> executor) {
            this(path, configurationCodec, defaultValue, schemas, role, purity, executor, ProgramNodeScope.COMMON);
        }

        Identifier id() {
            return AcademyCraft.academy("program/core/" + path);
        }

        JsonObject encodeDefault() {
            return configurationCodec.encodeStart(JsonOps.INSTANCE, defaultValue)
                    .getOrThrow().getAsJsonObject();
        }

        @Override public int schemaVersion() { return 1; }
        @Override public ProgramNodeSchema schema(C configuration) { return schemas.apply(configuration); }
        @Override public List<ProgramConfigurationPort> configurationPorts(C configuration) { return List.of(); }
    }
}
