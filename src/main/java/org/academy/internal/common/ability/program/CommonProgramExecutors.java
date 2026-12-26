package org.academy.internal.common.ability.program;

import org.academy.internal.common.ability.program.registry.CommonProgramNodeCatalog;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeCatalog.ArithmeticOperator;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeCatalog.ComparisonOperator;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeCatalog.NumericKind;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.internal.common.ability.program.registry.ProgramExecutorLookup;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;


import org.academy.internal.common.ability.program.AbilityProgramTriggerRuntime;
import org.academy.internal.common.ability.program.ProgramActionTransaction;
import org.academy.internal.common.ability.program.ProgramDebugFormatter;
import org.academy.internal.common.ability.program.ProgramEntityDataQuery;
import org.academy.internal.common.ability.program.ProgramExecutionFrame;
import org.academy.internal.common.ability.program.ProgramInvocationContext;
import org.academy.internal.common.ability.program.ProgramVmContext;


import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramStructureAnchor;
import org.academy.api.common.ability.program.ProgramStructurePose;
import org.academy.api.common.ability.program.ProgramStructureReference;
import org.academy.api.common.ability.program.ProgramInputView;
import org.academy.api.common.ability.program.ProgramNodeStep;
import org.academy.api.common.ability.program.ProgramNumericMath;
import org.academy.api.common.ability.program.ProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramTextOperations;
import org.academy.api.common.ability.program.ProgramValue;
import org.academy.api.common.ability.program.ProgramValueType;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.academy.api.common.ability.program.ProgramVector;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.common.ability.program.ProgramStructureReference;
import org.academy.api.server.ability.HostileTargets;
import org.academy.internal.common.ability.darkmatter.targeting.DarkmatterTargeting;
import org.jspecify.annotations.Nullable;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Comparator;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;

/**
 * Runtime implementations of the common node algebra.
 */
public final class CommonProgramExecutors implements ProgramExecutorLookup {
    public static final CommonProgramExecutors INSTANCE = new CommonProgramExecutors();

    private final Map<Identifier, ProgramNodeExecutor<?>> executors;

    private CommonProgramExecutors() {
        var result = new HashMap<Identifier, ProgramNodeExecutor<?>>();
        registerConstants(result);
        registerScalarLogic(result);
        registerTextOperations(result);
        registerTriggerEntries(result);
        registerControlAndState(result);
        registerSpatial(result);
        registerQueries(result);
        registerFilters(result);
        registerEquality(result);
        for (var domain : CommonProgramNodeCatalog.CollectionDomain.values()) {
            registerCollection(result, domain);
        }
        registerRandomCollectionValues(result);
        registerAdvancedValues(result);
        ProgramFactorNodes.registerExecutors(result);
        ProgramPackageNodes.registerExecutors(result);
        ProgramFactorAbilityNodes.registerExecutors(result);
        ProgramFactorSpatialNodes.registerExecutors(result);
        ProgramFactorAlgebra.registerExecutors(result);
        executors = Map.copyOf(result);
    }

    @Override
    public @Nullable ProgramNodeExecutor<?> find(Identifier nodeType) {
        return executors.get(nodeType);
    }

    public Map<Identifier, ProgramNodeExecutor<?>> executors() {
        return executors;
    }

    private static void registerConstants(Map<Identifier, ProgramNodeExecutor<?>> result) {
        put(result, CommonProgramNodeIds.SCALAR_CONSTANT,
                (ProgramVmContext _, CommonProgramNodeCatalog.ScalarConfiguration configuration,
                 ProgramInputView _) -> data(
                        "value",
                        configuration.kind().type(),
                        configuration.parsedValue()
                ));
        put(result, CommonProgramNodeIds.BOOLEAN_CONSTANT,
                (ProgramVmContext _, CommonProgramNodeCatalog.BooleanConfiguration configuration,
                 ProgramInputView _) -> data("value", ProgramValueTypes.BOOLEAN, configuration.value()));
        put(result, CommonProgramNodeIds.INTEGER_CONSTANT,
                (ProgramVmContext _, CommonProgramNodeCatalog.IntegerConfiguration configuration,
                 ProgramInputView _) -> data("value", ProgramValueTypes.INTEGER, configuration.value()));
        put(result, CommonProgramNodeIds.BIG_INTEGER_CONSTANT,
                (ProgramVmContext _, CommonProgramNodeCatalog.BigIntegerConfiguration configuration,
                 ProgramInputView _) -> data("value", ProgramValueTypes.BIG_INTEGER, configuration.value()));
        put(result, CommonProgramNodeIds.FLOAT_CONSTANT,
                (ProgramVmContext _, CommonProgramNodeCatalog.FloatConfiguration configuration,
                 ProgramInputView _) -> data("value", ProgramValueTypes.FLOAT, configuration.value()));
        put(result, CommonProgramNodeIds.TEXT_CONSTANT,
                (ProgramVmContext _, CommonProgramNodeCatalog.TextConfiguration configuration,
                 ProgramInputView _) -> data("value", ProgramValueTypes.TEXT, configuration.value()));
        put(result, CommonProgramNodeIds.TAG_CONSTANT,
                (ProgramVmContext _, CommonProgramNodeCatalog.TagConfiguration configuration,
                 ProgramInputView _) -> data("value", ProgramValueTypes.TAG, configuration.value()));
    }

    private static void registerTextOperations(Map<Identifier, ProgramNodeExecutor<?>> result) {
        put(result, CommonProgramNodeIds.TEXT_SPLIT,
                (ProgramVmContext _, CommonProgramNodeCatalog.TextSplitConfiguration configuration,
                 ProgramInputView inputs) -> {
                    var text = (String) raw(inputs, "text", ProgramValueTypes.TEXT);
                    var index = optionalInteger(inputs, "fragment_index", configuration.fragmentIndex());
                    var parts = text.length() > ProgramTextOperations.MAX_TEXT_LENGTH ? List.<String>of()
                            : ProgramTextOperations.split(text, configuration.splitMode(), configuration.delimiter(),
                            configuration.trim(), configuration.skipEmpty());
                    var exists = index >= 0 && index < parts.size();
                    return ProgramNodeStep.data(Map.of(
                            "text", value(ProgramValueTypes.TEXT, exists ? parts.get(index) : ""),
                            "count", value(ProgramValueTypes.INTEGER, parts.size()),
                            "exists", value(ProgramValueTypes.BOOLEAN, exists)));
                });
        put(result, CommonProgramNodeIds.TEXT_TO_VEC3,
                (ProgramVmContext context, CommonProgramNodeCatalog.TextToVec3Configuration configuration,
                 ProgramInputView inputs) -> textToVec3(context, configuration, inputs));
    }

    private static ProgramNodeStep textToVec3(ProgramVmContext context,
                                             CommonProgramNodeCatalog.TextToVec3Configuration configuration,
                                             ProgramInputView inputs) {
        var failed = data("success", ProgramValueTypes.BOOLEAN, false);
        var parsed = ProgramTextOperations.parseCoordinates((String) raw(inputs, "text", ProgramValueTypes.TEXT),
                configuration.mode().equals("extract"), optionalInteger(inputs, "match_index", configuration.matchIndex()));
        if (parsed.isEmpty()) return failed;
        var coordinates = parsed.get();
        var position = configuration.kind() == CommonProgramNodeCatalog.Vec3Kind.WORLD_POSITION;
        var reference = position || !coordinates.absolute() ? textReference(context, inputs, coordinates) : null;
        if (position && reference == null) return failed;
        var resolved = coordinates.resolve(reference, position);
        if (resolved.isEmpty()) return failed;
        var vector = resolved.get();
        Object result;
        switch (configuration.kind()) {
            case VECTOR -> result = vector;
            case WORLD_POSITION -> result = new ProgramWorldPosition(reference.origin().dimension(),
                    vector.x(), vector.y(), vector.z());
            case DIRECTION -> {
                var scale = Math.max(Math.abs(vector.x()), Math.max(Math.abs(vector.y()), Math.abs(vector.z())));
                if (scale == 0) return failed;
                result = new ProgramDirection(vector.x() / scale, vector.y() / scale, vector.z() / scale);
            }
            default -> throw new IllegalStateException("Unknown text Vec3 type");
        }
        return ProgramNodeStep.data(Map.of(
                "result", value(configuration.kind().type(), result),
                "success", value(ProgramValueTypes.BOOLEAN, true)));
    }

    private static ProgramTextOperations.@Nullable Reference textReference(
            @Nullable ProgramVmContext context, ProgramInputView inputs, ProgramTextOperations.Coordinates coordinates
    ) {
        var resolver = context == null ? null : context.targetResolver().orElse(null);
        if (resolver == null) return null;
        var entity = inputs.first("reference").isPresent()
                ? raw(inputs, "reference", ProgramValueTypes.ENTITY_REFERENCE) : resolver.caster();
        var origin = resolver.positionOf(entity).orElse(null);
        if (origin == null) return null;
        var local = coordinates.x().kind() == ProgramTextOperations.AxisKind.LOCAL;
        if (!local) return new ProgramTextOperations.Reference(origin, 0, 0);
        if (entity instanceof Entity livingReference) {
            return new ProgramTextOperations.Reference(origin, livingReference.getYRot(), livingReference.getXRot());
        }
        var direction = resolver.lookDirectionOf(entity).orElse(null);
        if (direction == null) return null;
        return new ProgramTextOperations.Reference(origin,
                Math.toDegrees(Math.atan2(-direction.x(), direction.z())),
                Math.toDegrees(Math.atan2(-direction.y(), Math.hypot(direction.x(), direction.z()))));
    }

    private static void registerScalarLogic(Map<Identifier, ProgramNodeExecutor<?>> result) {
        put(result, CommonProgramNodeIds.NUMERIC_ARITHMETIC,
                (ProgramVmContext _,
                 CommonProgramNodeCatalog.NumericArithmeticConfiguration configuration,
                 ProgramInputView inputs) -> numericArithmetic(inputs, configuration));
        put(result, CommonProgramNodeIds.NUMERIC_CONVERT,
                (ProgramVmContext _, CommonProgramNodeCatalog.NumericConversionConfiguration configuration,
                 ProgramInputView inputs) -> data("result", configuration.target().type(),
                        convertNumeric((Number) inputs.requireCompatible("value", configuration.source().type()).value(),
                                configuration.target())));
        put(result, CommonProgramNodeIds.NUMERIC_COMPARE,
                (ProgramVmContext _,
                 CommonProgramNodeCatalog.NumericComparisonConfiguration configuration,
                 ProgramInputView inputs) -> data(
                        "result",
                        ProgramValueTypes.BOOLEAN,
                        configuration.operator().test(compareNumeric(inputs, configuration.kind()))
                ));
        put(result, CommonProgramNodeIds.TEXT_COMPARE,
                (ProgramVmContext _, CommonProgramNodeCatalog.TextComparisonConfiguration configuration,
                 ProgramInputView inputs) -> {
                    var left = (String) raw(inputs, "left", ProgramValueTypes.TEXT);
                    var right = (String) raw(inputs, "right", ProgramValueTypes.TEXT);
                    if (configuration.ignoreCase()) {
                        left = left.toLowerCase(Locale.ROOT);
                        right = right.toLowerCase(Locale.ROOT);
                    }
                    var matches = switch (configuration.mode()) {
                        case "equals" -> left.equals(right);
                        case "contains" -> left.contains(right);
                        case "starts_with" -> left.startsWith(right);
                        case "ends_with" -> left.endsWith(right);
                        default -> throw new IllegalArgumentException("Unknown text comparison mode");
                    };
                    return data("result", ProgramValueTypes.BOOLEAN, matches);
                });
        legacyArithmetic(result, CommonProgramNodeIds.INTEGER_ADD, NumericKind.INTEGER, ArithmeticOperator.ADD);
        legacyArithmetic(result, CommonProgramNodeIds.INTEGER_SUBTRACT, NumericKind.INTEGER, ArithmeticOperator.SUBTRACT);
        legacyArithmetic(result, CommonProgramNodeIds.INTEGER_MULTIPLY, NumericKind.INTEGER, ArithmeticOperator.MULTIPLY);
        // Legacy int division deliberately keeps Java's MIN_VALUE / -1 wraparound. The unified
        // numeric node rejects that overflow; this ID is not an equivalent upgrade candidate.
        put(result, CommonProgramNodeIds.INTEGER_DIVIDE, (_, _, inputs) -> {
            int right = integer(inputs, "right");
            if (right == 0) throw new ProgramActionFailure(ProgramVmDiagnostic.DIVISION_BY_ZERO, "right", null);
            return data("result", ProgramValueTypes.INTEGER, integer(inputs, "left") / right);
        });
        legacyArithmetic(result, CommonProgramNodeIds.INTEGER_MODULO, NumericKind.INTEGER, ArithmeticOperator.MODULO);
        legacyComparison(result, CommonProgramNodeIds.INTEGER_EQUAL, NumericKind.INTEGER, ComparisonOperator.EQUAL);
        legacyComparison(result, CommonProgramNodeIds.INTEGER_LESS, NumericKind.INTEGER, ComparisonOperator.LESS);
        legacyComparison(result, CommonProgramNodeIds.INTEGER_LESS_EQUAL, NumericKind.INTEGER, ComparisonOperator.LESS_EQUAL);
        legacyComparison(result, CommonProgramNodeIds.INTEGER_GREATER, NumericKind.INTEGER, ComparisonOperator.GREATER);
        legacyComparison(result, CommonProgramNodeIds.INTEGER_GREATER_EQUAL, NumericKind.INTEGER, ComparisonOperator.GREATER_EQUAL);

        legacyArithmetic(result, CommonProgramNodeIds.BIG_INTEGER_ADD, NumericKind.BIG_INTEGER, ArithmeticOperator.ADD);
        legacyArithmetic(result, CommonProgramNodeIds.BIG_INTEGER_SUBTRACT, NumericKind.BIG_INTEGER, ArithmeticOperator.SUBTRACT);
        legacyArithmetic(result, CommonProgramNodeIds.BIG_INTEGER_MULTIPLY, NumericKind.BIG_INTEGER, ArithmeticOperator.MULTIPLY);
        legacyArithmetic(result, CommonProgramNodeIds.BIG_INTEGER_DIVIDE, NumericKind.BIG_INTEGER, ArithmeticOperator.DIVIDE);
        legacyArithmetic(result, CommonProgramNodeIds.BIG_INTEGER_MODULO, NumericKind.BIG_INTEGER, ArithmeticOperator.MODULO);
        legacyComparison(result, CommonProgramNodeIds.BIG_INTEGER_EQUAL, NumericKind.BIG_INTEGER, ComparisonOperator.EQUAL);
        legacyComparison(result, CommonProgramNodeIds.BIG_INTEGER_LESS, NumericKind.BIG_INTEGER, ComparisonOperator.LESS);
        legacyComparison(result, CommonProgramNodeIds.BIG_INTEGER_LESS_EQUAL, NumericKind.BIG_INTEGER, ComparisonOperator.LESS_EQUAL);
        legacyComparison(result, CommonProgramNodeIds.BIG_INTEGER_GREATER, NumericKind.BIG_INTEGER, ComparisonOperator.GREATER);
        legacyComparison(result, CommonProgramNodeIds.BIG_INTEGER_GREATER_EQUAL, NumericKind.BIG_INTEGER, ComparisonOperator.GREATER_EQUAL);

        legacyArithmetic(result, CommonProgramNodeIds.FLOAT_ADD, NumericKind.FLOAT, ArithmeticOperator.ADD);
        legacyArithmetic(result, CommonProgramNodeIds.FLOAT_SUBTRACT, NumericKind.FLOAT, ArithmeticOperator.SUBTRACT);
        legacyArithmetic(result, CommonProgramNodeIds.FLOAT_MULTIPLY, NumericKind.FLOAT, ArithmeticOperator.MULTIPLY);
        legacyArithmetic(result, CommonProgramNodeIds.FLOAT_DIVIDE, NumericKind.FLOAT, ArithmeticOperator.DIVIDE);
        legacyArithmetic(result, CommonProgramNodeIds.FLOAT_MODULO, NumericKind.FLOAT, ArithmeticOperator.MODULO);
        legacyComparison(result, CommonProgramNodeIds.FLOAT_EQUAL, NumericKind.FLOAT, ComparisonOperator.EQUAL);
        legacyComparison(result, CommonProgramNodeIds.FLOAT_LESS, NumericKind.FLOAT, ComparisonOperator.LESS);
        legacyComparison(result, CommonProgramNodeIds.FLOAT_LESS_EQUAL, NumericKind.FLOAT, ComparisonOperator.LESS_EQUAL);
        legacyComparison(result, CommonProgramNodeIds.FLOAT_GREATER, NumericKind.FLOAT, ComparisonOperator.GREATER);
        legacyComparison(result, CommonProgramNodeIds.FLOAT_GREATER_EQUAL, NumericKind.FLOAT, ComparisonOperator.GREATER_EQUAL);

        put(result, CommonProgramNodeIds.BOOLEAN_NOT, (_, _, inputs) -> data(
                "result",
                ProgramValueTypes.BOOLEAN,
                !booleanValue(inputs, "value")
        ));
        booleanBinary(result, CommonProgramNodeIds.BOOLEAN_AND, (left, right) -> left && right);
        booleanBinary(result, CommonProgramNodeIds.BOOLEAN_OR, (left, right) -> left || right);
        booleanBinary(result, CommonProgramNodeIds.BOOLEAN_XOR, (left, right) -> left ^ right);
        put(result, CommonProgramNodeIds.SELECT_VALUE,
                (ProgramVmContext _,
                 CommonProgramNodeCatalog.ValueTypeConfiguration configuration,
                 ProgramInputView inputs) -> data(
                        "value",
                        coerce(
                                inputs.requireCompatible(
                                        booleanValue(inputs, "condition")
                                                ? "when_true" : "when_false",
                                        configuration.type()
                                ),
                                configuration.type()
                        )
                ));
    }

    private static void registerControlAndState(
            Map<Identifier, ProgramNodeExecutor<?>> result
    ) {
        put(result, CommonProgramNodeIds.SAMPLE_VALUE,
                (ProgramVmContext _, ProgramSamplingNodes.Configuration configuration, ProgramInputView inputs) ->
                        ProgramSamplingNodes.sample(configuration, inputs));
        put(result, CommonProgramNodeIds.BRANCH, (_, _, inputs) -> ProgramNodeStep.next(
                Boolean.toString(booleanValue(inputs, "condition"))
        ));
        put(result, CommonProgramNodeIds.BREAK_LOOP,
                (_, _, _) -> ProgramNodeStep.breakLoop());
        put(result, CommonProgramNodeIds.CONTINUE_LOOP,
                (_, _, _) -> ProgramNodeStep.continueLoop());
        put(result, CommonProgramNodeIds.STOP, (_, _, _) -> ProgramNodeStep.stop());
        put(result, CommonProgramNodeIds.WAIT, (_, _, inputs) -> {
            var ticks = integer(inputs, "ticks");
            if (ticks < 1 || ticks > 72_000) {
                throw new ProgramActionFailure(ProgramVmDiagnostic.WAIT_DURATION_RANGE, "ticks", null);
            }
            return ProgramNodeStep.yield("flow", ticks);
        });
        put(result, CommonProgramNodeIds.VARIABLE_GET,
                (ProgramVmContext context,
                 CommonProgramNodeCatalog.VariableConfiguration configuration,
                 ProgramInputView _) -> {
                    var value = context.variable(configuration.name()).orElseThrow(() ->
                            new ProgramActionFailure(ProgramVmDiagnostic.VARIABLE_NOT_INITIALIZED, null));
                    return data("value", coerce(value, configuration.type()));
                });
        put(result, CommonProgramNodeIds.VARIABLE_SET,
                (ProgramVmContext context,
                 CommonProgramNodeCatalog.VariableConfiguration configuration,
                 ProgramInputView inputs) -> {
                    context.setVariable(
                            configuration.name(),
                            coerce(inputs.requireCompatible("value", configuration.type()), configuration.type())
                    );
                    return ProgramNodeStep.next("flow");
                });
        put(result, CommonProgramNodeIds.SHARED_VARIABLE_GET,
                (ProgramVmContext context,
                 CommonProgramNodeCatalog.SharedVariableConfiguration configuration,
                 ProgramInputView _) -> {
                    var player = serverPlayer(context);
                    var category = ProgramSharedVariables.category(player);
                    var overlay = sharedOverlay(context, category);
                    var value = overlay.read(configuration.name()).orElseGet(() ->
                            overlay.hidden(configuration.name()) ? Optional.empty()
                                    : ProgramSharedVariables.read(player, category, configuration.name()));
                    var found = value.filter(candidate -> candidate.type().equals(configuration.type()));
                    return ProgramNodeStep.data(Map.of(
                            "value", found.orElseGet(() -> ProgramSharedVariables.defaultValue(configuration.type())),
                            "exists", new ProgramValue<>(ProgramValueTypes.BOOLEAN, found.isPresent())
                    ));
                });
        put(result, CommonProgramNodeIds.SHARED_VARIABLE_SET,
                (ProgramVmContext context,
                 CommonProgramNodeCatalog.SharedVariableConfiguration configuration,
                 ProgramInputView inputs) -> {
                    var player = serverPlayer(context);
                    var category = ProgramSharedVariables.category(player);
                    var value = coerce(inputs.requireCompatible("value", configuration.type()), configuration.type());
                    ProgramSharedVariables.validateValue(value);
                    var frame = context.attachment(ProgramExecutionFrame.class).orElseThrow();
                    frame.stage(context, () -> {
                        var before = ProgramSharedVariables.snapshot(player, category).get(configuration.name());
                        ProgramSharedVariables.write(player, category, configuration.name(), value);
                        return () -> {
                            if (before == null) ProgramSharedVariables.remove(player, category, configuration.name());
                            else ProgramSharedVariables.restore(player, category, configuration.name(), before);
                        };
                    });
                    sharedOverlay(context, category).put(configuration.name(), value);
                    return ProgramNodeStep.next("flow");
                });
        put(result, CommonProgramNodeIds.SHARED_VARIABLE_CLEAR,
                (ProgramVmContext context,
                 CommonProgramNodeCatalog.SharedVariableNameConfiguration configuration,
                 ProgramInputView _) -> {
                    var player = serverPlayer(context);
                    var category = ProgramSharedVariables.category(player);
                    var frame = context.attachment(ProgramExecutionFrame.class).orElseThrow();
                    frame.stage(context, () -> {
                        var before = ProgramSharedVariables.snapshot(player, category).get(configuration.name());
                        ProgramSharedVariables.remove(player, category, configuration.name());
                        return () -> {
                            if (before != null) ProgramSharedVariables.restore(player, category, configuration.name(), before);
                        };
                    });
                    sharedOverlay(context, category).remove(configuration.name());
                    return ProgramNodeStep.next("flow");
                });
        put(result, CommonProgramNodeIds.SHARED_VARIABLE_CLEAR_ALL,
                (ProgramVmContext context, Object _, ProgramInputView _) -> {
                    var player = serverPlayer(context);
                    var category = ProgramSharedVariables.category(player);
                    var frame = context.attachment(ProgramExecutionFrame.class).orElseThrow();
                    frame.stage(context, () -> {
                        var before = ProgramSharedVariables.snapshot(player, category);
                        ProgramSharedVariables.clear(player, category);
                        return () -> before.forEach((name, value) ->
                                ProgramSharedVariables.restore(player, category, name, value));
                    });
                    sharedOverlay(context, category).clear();
                    return ProgramNodeStep.next("flow");
                });
        put(result, CommonProgramNodeIds.CHAT_READ,
                (ProgramVmContext context,
                 CommonProgramNodeCatalog.ChatReadConfiguration configuration,
                 ProgramInputView inputs) -> {
                    var player = serverPlayer(context);
                    var distance = optionalInteger(inputs, "distance", configuration.distance());
                    var start = optionalInteger(inputs, "start", configuration.start());
                    var length = optionalInteger(inputs, "length", configuration.length());
                    requireChatRange("distance", distance, 0, ProgramChatHistory.MAX_MESSAGES - 1);
                    requireChatRange("start", start, 0, ProgramChatHistory.MAX_CODE_POINTS);
                    requireChatRange("length", length, 1, ProgramChatHistory.MAX_CODE_POINTS);
                    var message = ProgramChatHistory.read(player.getUUID(), distance, configuration.coordinatesOnly());
                    return chatData(message == null ? "" : ProgramChatHistory.slice(message, start, length),
                            message != null);
                });
        put(result, CommonProgramNodeIds.CHAT_TRIGGER_MESSAGE,
                (ProgramVmContext context, Object _, ProgramInputView _) -> {
                    var message = context.attachment(ProgramExecutionFrame.class)
                            .flatMap(ProgramExecutionFrame::invocation)
                            .flatMap(ProgramInvocationContext::chatMessage);
                    return chatData(message.orElse(""), message.isPresent());
                });
        put(result, CommonProgramNodeIds.DEBUG_OUTPUT,
                (ProgramVmContext context,
                 CommonProgramNodeCatalog.DebugOutputConfiguration configuration,
                 ProgramInputView inputs) -> {
                    var caster = resolver(context).caster();
                    if (!(caster instanceof ServerPlayer player)) {
                        throw new IllegalStateException("Debug output requires a server player caster");
                    }
                    var message = Component.literal(ProgramDebugFormatter.render(
                            configuration.text(),
                            raw(inputs, "value", configuration.valueType().type())
                    ));
                    var frame = context.attachment(ProgramExecutionFrame.class).orElseThrow();
                    frame.stage(context, () -> {
                        if (configuration.audience()
                                == CommonProgramNodeCatalog.DebugAudience.ALL) {
                            player.level().getServer().getPlayerList()
                                    .broadcastSystemMessage(message, false);
                            player.level().getServer().getPlayerList().getPlayers().forEach(
                                    recipient -> ProgramChatHistory.record(recipient, message.getString()));
                        } else {
                            player.sendSystemMessage(message);
                            ProgramChatHistory.record(player, message.getString());
                        }
                        return ProgramActionTransaction.Undo.NONE;
                    });
                    return ProgramNodeStep.next("flow");
                });
    }

    private static void registerTriggerEntries(
            Map<Identifier, ProgramNodeExecutor<?>> result
    ) {
        for (var id : List.of(
                CommonProgramNodeIds.TRIGGER_HURT,
                CommonProgramNodeIds.TRIGGER_LOOP,
                CommonProgramNodeIds.TRIGGER_MELEE,
                CommonProgramNodeIds.TRIGGER_MOVEMENT,
                CommonProgramNodeIds.TRIGGER_HEALTH_THRESHOLD,
                CommonProgramNodeIds.TRIGGER_CHAT
        )) {
            put(result, id, (_, _, _) -> ProgramNodeStep.next("flow"));
        }
        put(result, CommonProgramNodeIds.TRIGGER_OWNED_PROJECTILE, (context, _, _) -> {
            var shot = context.launchedProjectile().orElseThrow(() ->
                    new ProgramActionFailure(ProgramVmDiagnostic.ACTION_UNAVAILABLE, "projectile_launch_missing"));
            return ProgramNodeStep.next("flow", Map.of("projectile",
                    new ProgramValue<>(ProgramValueTypes.FACTOR, new ProgramFactor.Entity(shot))));
        });
    }

    private static void registerSpatial(Map<Identifier, ProgramNodeExecutor<?>> result) {
        put(result, CommonProgramNodeIds.WORLD_POSITION_CONSTANT,
                (ProgramVmContext _,
                 CommonProgramNodeCatalog.WorldPositionConfiguration configuration,
                 ProgramInputView _) -> data(
                        "position",
                        ProgramValueTypes.WORLD_POSITION,
                        new ProgramWorldPosition(
                                configuration.dimension(),
                                configuration.x(),
                                configuration.y(),
                                configuration.z()
                        )
                ));
        put(result, CommonProgramNodeIds.WORLD_POSITION_CONSTRUCT,
                (ProgramVmContext _,
                 CommonProgramNodeCatalog.DimensionConfiguration configuration,
                 ProgramInputView inputs) -> data(
                        "position",
                        ProgramValueTypes.WORLD_POSITION,
                        new ProgramWorldPosition(
                                configuration.dimension(),
                                floatValue(inputs, "x"),
                                floatValue(inputs, "y"),
                                floatValue(inputs, "z")
                        )
                ));
        put(result, CommonProgramNodeIds.WORLD_POSITION_COMPONENTS, (_, _, inputs) -> {
            var position = worldPosition(inputs, "position");
            return ProgramNodeStep.data(Map.of(
                    "x", value(ProgramValueTypes.FLOAT, position.x()),
                    "y", value(ProgramValueTypes.FLOAT, position.y()),
                    "z", value(ProgramValueTypes.FLOAT, position.z())
            ));
        });
        put(result, CommonProgramNodeIds.WORLD_POSITION_OFFSET, (_, _, inputs) -> data(
                "position",
                ProgramValueTypes.WORLD_POSITION,
                worldPosition(inputs, "position").offset(
                        direction(inputs, "direction"),
                        floatValue(inputs, "distance")
                )
        ));
        put(result, CommonProgramNodeIds.WORLD_POSITION_DISTANCE, (_, _, inputs) -> data(
                "result",
                ProgramValueTypes.FLOAT,
                worldPosition(inputs, "left").distanceTo(worldPosition(inputs, "right"))
        ));
        put(result, CommonProgramNodeIds.WORLD_POSITION_SAME_DIMENSION, (_, _, inputs) -> data(
                "result",
                ProgramValueTypes.BOOLEAN,
                worldPosition(inputs, "left").dimension().equals(
                        worldPosition(inputs, "right").dimension()
                )
        ));

        put(result, CommonProgramNodeIds.BLOCK_POSITION_CONSTANT,
                (ProgramVmContext _,
                 CommonProgramNodeCatalog.BlockPositionConfiguration configuration,
                 ProgramInputView _) -> data(
                        "position",
                        ProgramValueTypes.BLOCK_POSITION,
                        new ProgramBlockPosition(
                                configuration.dimension(),
                                configuration.x(),
                                configuration.y(),
                                configuration.z()
                        )
                ));
        put(result, CommonProgramNodeIds.BLOCK_POSITION_CONSTRUCT,
                (ProgramVmContext _,
                 CommonProgramNodeCatalog.DimensionConfiguration configuration,
                 ProgramInputView inputs) -> data(
                        "position",
                        ProgramValueTypes.BLOCK_POSITION,
                        new ProgramBlockPosition(
                                configuration.dimension(),
                                integer(inputs, "x"),
                                integer(inputs, "y"),
                                integer(inputs, "z")
                        )
                ));
        put(result, CommonProgramNodeIds.BLOCK_POSITION_COMPONENTS, (_, _, inputs) -> {
            var position = blockPosition(inputs, "position");
            return ProgramNodeStep.data(Map.of(
                    "x", value(ProgramValueTypes.INTEGER, position.x()),
                    "y", value(ProgramValueTypes.INTEGER, position.y()),
                    "z", value(ProgramValueTypes.INTEGER, position.z())
            ));
        });
        put(result, CommonProgramNodeIds.POSITION_TO_BLOCK, (_, _, inputs) -> data(
                "block",
                ProgramValueTypes.BLOCK_POSITION,
                ProgramBlockPosition.containing(worldPosition(inputs, "position"))
        ));
        put(result, CommonProgramNodeIds.BLOCK_TO_CENTER, (_, _, inputs) -> data(
                "position",
                ProgramValueTypes.WORLD_POSITION,
                blockPosition(inputs, "block").center()
        ));

        put(result, CommonProgramNodeIds.STRUCTURE_POSE, (_, _, inputs) -> data(
                "pose", ProgramValueTypes.STRUCTURE_POSE,
                new ProgramStructurePose(direction(inputs, "axis"), floatValue(inputs, "angle_radians"))
        ));
        put(result, CommonProgramNodeIds.STRUCTURE_ANCHOR, (_, _, inputs) -> data(
                "anchor", ProgramValueTypes.STRUCTURE_ANCHOR,
                new ProgramStructureAnchor((ProgramStructureReference) inputs.require("structure",
                        ProgramValueTypes.STRUCTURE_REFERENCE).value(), new BlockPos(
                        integer(inputs, "local_x"), integer(inputs, "local_y"), integer(inputs, "local_z")))
        ));
        put(result, CommonProgramNodeIds.DIRECTION_CONSTANT,
                (ProgramVmContext _,
                 CommonProgramNodeCatalog.DirectionConfiguration configuration,
                 ProgramInputView _) -> data(
                        "direction",
                        ProgramValueTypes.DIRECTION,
                        new ProgramDirection(configuration.x(), configuration.y(), configuration.z())
                ));
        put(result, CommonProgramNodeIds.DIRECTION_CONSTRUCT, (_, _, inputs) -> data(
                "direction",
                ProgramValueTypes.DIRECTION,
                new ProgramDirection(
                        floatValue(inputs, "x"),
                        floatValue(inputs, "y"),
                        floatValue(inputs, "z")
                )
        ));
        put(result, CommonProgramNodeIds.DIRECTION_COMPONENTS, (_, _, inputs) -> {
            var direction = direction(inputs, "direction");
            return ProgramNodeStep.data(Map.of(
                    "x", value(ProgramValueTypes.FLOAT, direction.x()),
                    "y", value(ProgramValueTypes.FLOAT, direction.y()),
                    "z", value(ProgramValueTypes.FLOAT, direction.z())
            ));
        });
        put(result, CommonProgramNodeIds.DIRECTION_BETWEEN, (_, _, inputs) -> data(
                "direction",
                ProgramValueTypes.DIRECTION,
                ProgramDirection.between(
                        worldPosition(inputs, "from"),
                        worldPosition(inputs, "to")
                )
        ));
        put(result, CommonProgramNodeIds.DIRECTION_OPPOSITE, (_, _, inputs) -> data(
                "direction",
                ProgramValueTypes.DIRECTION,
                direction(inputs, "direction").opposite()
        ));
        put(result, CommonProgramNodeIds.DIRECTION_DOT, (_, _, inputs) -> data(
                "result",
                ProgramValueTypes.FLOAT,
                direction(inputs, "left").dot(direction(inputs, "right"))
        ));
        put(result, CommonProgramNodeIds.VECTOR_CONSTRUCT, (ProgramVmContext _,
                CommonProgramNodeCatalog.VectorConfiguration config, ProgramInputView inputs) -> {
            var components = new ProgramVector(config.x(), config.y(), config.z());
            var resultVector = inputs.first("vector")
                    .map(value -> ((ProgramVector) value.value()).add(components))
                    .orElse(components);
            return data("vector", ProgramValueTypes.VECTOR, resultVector);
        });
        put(result, CommonProgramNodeIds.VECTOR_COMPONENTS, (_, _, inputs) -> {
            var vector = (ProgramVector) raw(inputs, "value", ProgramValueTypes.VECTOR);
            return ProgramNodeStep.data(Map.of(
                    "x", value(ProgramValueTypes.FLOAT, vector.x()),
                    "y", value(ProgramValueTypes.FLOAT, vector.y()),
                    "z", value(ProgramValueTypes.FLOAT, vector.z())
            ));
        });
        put(result, CommonProgramNodeIds.VEC3_OPERATION,
                (ProgramVmContext _, CommonProgramNodeCatalog.Vec3OperationConfiguration configuration,
                 ProgramInputView inputs) -> vec3Operation(inputs, configuration));
    }

    private static void registerQueries(Map<Identifier, ProgramNodeExecutor<?>> result) {
        put(result, CommonProgramNodeIds.CASTER, (context, _, _) -> data(
                "entity",
                ProgramValueTypes.ENTITY_REFERENCE,
                resolver(context).caster()
        ));
        put(result, CommonProgramNodeIds.DAMAGE_ATTACKER, (context, _, _) ->
                damageAttacker(context)
                        .map(entity -> data(
                                "entity",
                                ProgramValueTypes.ENTITY_REFERENCE,
                                entity
                        )).orElseGet(CommonProgramExecutors::emptyData));
        put(result, CommonProgramNodeIds.DAMAGE_AMOUNT, (context, _, _) ->
                damageAmount(context)
                        .stream()
                        .mapToObj(amount -> data(
                                "amount", ProgramValueTypes.FLOAT, amount))
                        .findFirst()
                        .orElseGet(CommonProgramExecutors::emptyData));
        put(result, CommonProgramNodeIds.GAME_TIME, (context, _, _) -> data(
                "time", ProgramValueTypes.BIG_INTEGER, BigInteger.valueOf(context.gameTime())
        ));
        put(result, CommonProgramNodeIds.LOOP_INDEX, (context, _, _) -> data(
                "loop_index",
                ProgramValueTypes.BIG_INTEGER,
                BigInteger.valueOf(context.attachment(ProgramExecutionFrame.class)
                        .flatMap(ProgramExecutionFrame::invocation)
                        .map(ProgramInvocationContext::loopIndex)
                        .orElse(0L))
        ));
        put(result, CommonProgramNodeIds.MELEE_TARGET, (context, _, _) ->
                meleeTarget(context)
                        .map(entity -> data(
                                "entity", ProgramValueTypes.ENTITY_REFERENCE, entity))
                        .orElseGet(CommonProgramExecutors::emptyData));
        put(result, CommonProgramNodeIds.LOOK_TARGET,
                (ProgramVmContext context,
                 CommonProgramNodeCatalog.LookTargetConfiguration configuration,
                 ProgramInputView _) -> switch (configuration.targetType()) {
                    case ENTITY -> resolver(context).lookTarget()
                            .map(entity -> data(
                                    "entity",
                                    ProgramValueTypes.ENTITY_REFERENCE,
                                    entity
                            )).orElseGet(CommonProgramExecutors::emptyData);
                    case BLOCK -> resolver(context).lookBlockTarget()
                            .map(block -> data(
                                    "block",
                                    ProgramValueTypes.BLOCK_POSITION,
                                    block
                            )).orElseGet(CommonProgramExecutors::emptyData);
                });
        put(result, CommonProgramNodeIds.ENTITY_POSITION,
                (ProgramVmContext context,
                 CommonProgramNodeCatalog.EntityPositionConfiguration configuration,
                 ProgramInputView inputs) ->
                resolver(context).positionOf(
                                raw(inputs, "entity", ProgramValueTypes.ENTITY_REFERENCE),
                                configuration.anchor())
                        .map(position -> data(
                                "position",
                                ProgramValueTypes.WORLD_POSITION,
                                position
                        )).orElseGet(CommonProgramExecutors::emptyData));
        put(result, CommonProgramNodeIds.ENTITY_LOOK_DIRECTION, (context, _, inputs) ->
                resolver(context).lookDirectionOf(raw(
                        inputs,
                        "entity",
                        ProgramValueTypes.ENTITY_REFERENCE
                )).map(direction -> data(
                        "direction",
                        ProgramValueTypes.DIRECTION,
                        direction
                )).orElseGet(CommonProgramExecutors::emptyData));
        put(result, CommonProgramNodeIds.ENTITY_MOVEMENT_DIRECTION, (context, _, inputs) ->
                resolver(context).movementDirectionOf(raw(
                        inputs,
                        "entity",
                        ProgramValueTypes.ENTITY_REFERENCE
                )).map(direction -> data(
                        "direction",
                        ProgramValueTypes.DIRECTION,
                        direction
                )).orElseGet(CommonProgramExecutors::emptyData));
        put(result, CommonProgramNodeIds.ENTITY_MOTION, (context, _, inputs) ->
                resolver(context).motionOf(raw(
                        inputs,
                        "entity",
                        ProgramValueTypes.ENTITY_REFERENCE
                )).map(motion -> ProgramNodeStep.data(Map.of(
                        "vector", value(ProgramValueTypes.VECTOR, motion),
                        "speed", value(ProgramValueTypes.FLOAT, motion.length())
                ))).orElseGet(CommonProgramExecutors::emptyData));
        put(result, CommonProgramNodeIds.ENTITY_HEIGHT, (context, _, inputs) ->
                resolver(context).heightOf(raw(
                                inputs,
                                "entity",
                                ProgramValueTypes.ENTITY_REFERENCE
                        )).stream()
                        .mapToObj(height -> data(
                                "height", ProgramValueTypes.FLOAT, height))
                        .findFirst()
                        .orElseGet(CommonProgramExecutors::emptyData));
        put(result, CommonProgramNodeIds.ENTITY_DATA,
                (ProgramVmContext context,
                 CommonProgramNodeCatalog.EntityDataConfiguration configuration,
                 ProgramInputView inputs) -> {
                    var entity = raw(inputs, "entity", ProgramValueTypes.ENTITY_REFERENCE);
                    if (resolver(context).positionOf(entity).isEmpty()) return emptyData();
                    return ProgramEntityDataQuery.query(
                                entity,
                                configuration.data())
                        .stream()
                        .mapToObj(value -> data("value", ProgramValueTypes.FLOAT, value))
                        .findFirst()
                        .orElseGet(CommonProgramExecutors::emptyData);
                });
        put(result, CommonProgramNodeIds.LOOK_STRUCTURE, (context, _, _) ->
                resolver(context).lookStructureTarget()
                        .map(target -> data("structure", ProgramValueTypes.STRUCTURE_REFERENCE, target))
                        .orElseGet(CommonProgramExecutors::emptyData));
        put(result, CommonProgramNodeIds.STRUCTURE_VALID, (context, _, inputs) -> data("result", ProgramValueTypes.BOOLEAN,
                resolver(context).isStructureValid((ProgramStructureReference) raw(inputs, "structure", ProgramValueTypes.STRUCTURE_REFERENCE))));
        put(result, CommonProgramNodeIds.FILTER_STRUCTURE_VALID, (context, _, inputs) ->
                filterStructures(context, inputs, resolver(context)::isStructureValid));
        put(result, CommonProgramNodeIds.FILTER_STRUCTURE_BLOCKS,
                (ProgramVmContext context, org.academy.api.common.ability.program.ProgramStructureFilters.Blocks configuration, ProgramInputView inputs) ->
                        filterStructures(context, inputs, reference -> resolver(context).structureContents(reference).filter(configuration::matches).isPresent()));
        put(result, CommonProgramNodeIds.FILTER_STRUCTURE_SOURCE,
                (ProgramVmContext context, org.academy.api.common.ability.program.ProgramStructureFilters.Source configuration, ProgramInputView inputs) ->
                        filterStructures(context, inputs, reference -> resolver(context).structureSource(reference).filter(configuration::matches).isPresent()));
        for (var id : List.of(CommonProgramNodeIds.STRUCTURES_AROUND, CommonProgramNodeIds.NEAREST_STRUCTURE)) {
            put(result, id, (context, _, inputs) -> {
                var radius = nonNegative(floatValue(inputs, "radius"), "radius");
                var structures = resolver(context).structuresAround(worldPosition(inputs, "center"), radius);
                if (id.equals(CommonProgramNodeIds.STRUCTURES_AROUND)) {
                    return data("structures", ProgramValueTypes.STRUCTURE_SET, canonical(structures));
                }
                return structures.isEmpty() ? emptyData()
                        : data("structure", ProgramValueTypes.STRUCTURE_REFERENCE, structures.getFirst());
            });
        }
        put(result, CommonProgramNodeIds.NEAREST_STRUCTURE_TO_POSITION, (context, _, inputs) -> {
            var point = worldPosition(inputs, "position");
            ProgramStructureReference nearest = null;
            double distance = Double.POSITIVE_INFINITY;
            for (var raw : collection(inputs, "structures", CommonProgramNodeCatalog.CollectionDomain.STRUCTURE)) {
                var target = (ProgramStructureReference) raw;
                var observed = resolver(context).structureDistanceTo(target, point);
                if (observed.isPresent() && observed.getAsDouble() < distance) {
                    distance = observed.getAsDouble(); nearest = target;
                }
            }
            return nearest == null ? emptyData() : data("structure", ProgramValueTypes.STRUCTURE_REFERENCE, nearest);
        });
        put(result, CommonProgramNodeIds.FILTER_STRUCTURE_DISTANCE, (context, _, inputs) -> {
            var point = worldPosition(inputs, "center");
            var radius = nonNegative(floatValue(inputs, "radius"), "radius");
            var targets = collection(inputs, "structures", CommonProgramNodeCatalog.CollectionDomain.STRUCTURE).stream()
                    .filter(raw -> {
                        var distance = resolver(context).structureDistanceTo((ProgramStructureReference) raw, point);
                        return distance.isPresent() && distance.getAsDouble() <= radius;
                    }).toList();
            return data("structures", ProgramValueTypes.STRUCTURE_SET, targets);
        });
        put(result, CommonProgramNodeIds.STRUCTURE_MOTION, (context, _, inputs) -> {
            var target = (ProgramStructureReference) raw(inputs, "structure", ProgramValueTypes.STRUCTURE_REFERENCE);
            return resolver(context).structureMotion(target).map(motion -> {
                var point = motion.pose().localToWorldPoint(motion.localCenterOfMass());
                var velocity = motion.linearVelocity();
                var angular = motion.angularVelocity();
                return ProgramNodeStep.data(Map.of(
                        "position", value(ProgramValueTypes.WORLD_POSITION, new ProgramWorldPosition(
                                target.reference().dimension(), point.x, point.y, point.z)),
                        "velocity", value(ProgramValueTypes.VECTOR, new ProgramVector(velocity.x, velocity.y, velocity.z)),
                        "angular_velocity", value(ProgramValueTypes.VECTOR, new ProgramVector(angular.x, angular.y, angular.z)),
                        "mass", value(ProgramValueTypes.FLOAT, motion.mass())));
            }).orElseGet(CommonProgramExecutors::emptyData);
        });
        put(result, CommonProgramNodeIds.ENTITIES_AROUND, (context, _, inputs) -> {
            var radius = nonNegative(floatValue(inputs, "radius"), "radius");
            var entities = resolver(context).entitiesAround(worldPosition(inputs, "center"), radius);
            return data(
                    "entities",
                    ProgramValueTypes.ENTITY_SET,
                    canonical(Objects.requireNonNull(entities, "Resolved entity set"))
            );
        });
        put(result, CommonProgramNodeIds.RAYCAST_BLOCK, (context, _, inputs) -> {
            var range = nonNegative(floatValue(inputs, "range"), "range");
            return resolver(context).raycastBlock(
                            worldPosition(inputs, "origin"),
                            direction(inputs, "direction"),
                            range
                    ).map(block -> data("block", ProgramValueTypes.BLOCK_POSITION, block))
                    .orElseGet(CommonProgramExecutors::emptyData);
        });
        put(result, CommonProgramNodeIds.RAYCAST_ENTITY, (context, _, inputs) -> {
            var range = nonNegative(floatValue(inputs, "range"), "range");
            return resolver(context).raycastEntity(
                            worldPosition(inputs, "origin"),
                            direction(inputs, "direction"),
                            range
                    ).map(entity -> data("entity", ProgramValueTypes.ENTITY_REFERENCE, entity))
                    .orElseGet(CommonProgramExecutors::emptyData);
        });
        put(result, CommonProgramNodeIds.BLOCK_NORMAL,
                (ProgramVmContext context,
                 CommonProgramNodeCatalog.BlockNormalConfiguration configuration,
                 ProgramInputView inputs) -> {
                    var targets = resolver(context);
                    var range = targets.caster() instanceof ServerPlayer player
                            ? (org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player)
                                    ? ProjectedQuery.RAY_LIMIT
                                    : ProgramReach.query(player).resolve().maximumRadius())
                            : 32.0;
                    var normal = switch (configuration.mode()) {
                        case VIEW -> targets.blockNormalFromView(
                                raw(inputs, "entity", ProgramValueTypes.ENTITY_REFERENCE),
                                range
                        );
                        case POSITION_DIRECTION -> targets.raycastBlockNormal(
                                worldPosition(inputs, "origin"),
                                direction(inputs, "direction"),
                                range
                        );
                    };
                    return normal.map(value -> data(
                                    "normal", ProgramValueTypes.DIRECTION, value))
                            .orElseGet(CommonProgramExecutors::emptyData);
                });
        put(result, CommonProgramNodeIds.BLOCK_VOLUME, (_, _, inputs) -> blockVolume(inputs));
    }

    private static void registerEquality(Map<Identifier, ProgramNodeExecutor<?>> result) {
        equality(result, CommonProgramNodeIds.ENTITY_EQUAL, ProgramValueTypes.ENTITY_REFERENCE);
        equality(result, CommonProgramNodeIds.WORLD_POSITION_EQUAL, ProgramValueTypes.WORLD_POSITION);
        equality(result, CommonProgramNodeIds.BLOCK_POSITION_EQUAL, ProgramValueTypes.BLOCK_POSITION);
        equality(result, CommonProgramNodeIds.DIRECTION_EQUAL, ProgramValueTypes.DIRECTION);
    }

    private static void registerFilters(Map<Identifier, ProgramNodeExecutor<?>> result) {
        put(result, CommonProgramNodeIds.FILTER_ENTITY_ALIVE, (context, _, inputs) -> filterEntities(context,
                inputs,
                entity -> !(entity instanceof Entity value)
                        || value.isAlive() && !value.isRemoved()
        ));
        put(result, CommonProgramNodeIds.FILTER_ENTITY_DISTANCE, (context, _, inputs) -> {
            var center = worldPosition(inputs, "center");
            var radius = nonNegative(floatValue(inputs, "radius"), "radius");
            return filterEntities(inputs, entity -> resolver(context).positionOf(entity)
                    .filter(position -> position.dimension().equals(center.dimension()))
                    .map(position -> position.distanceTo(center) <= radius)
                    .orElse(false));
        });
        put(result, CommonProgramNodeIds.FILTER_ENTITY_ALLIED_TO, (context, _, inputs) -> {
            var reference = raw(inputs, "reference", ProgramValueTypes.ENTITY_REFERENCE);
            return filterEntities(context, inputs, entity -> entity instanceof Entity value
                    && reference instanceof Entity target
                    && DarkmatterTargeting.areAllied(value, target));
        });
        put(result, CommonProgramNodeIds.FILTER_ENTITY_HOSTILE_TO, (context, _, inputs) -> {
            var reference = raw(inputs, "reference", ProgramValueTypes.ENTITY_REFERENCE);
            var damageAttacker = AbilityProgramTriggerRuntime
                    .currentDamageAttacker(reference).orElse(null);
            return filterEntities(context, inputs, entity -> entity instanceof LivingEntity value
                    && reference instanceof LivingEntity target
                    && isHostileTo(value, target, damageAttacker));
        });
        put(result, CommonProgramNodeIds.FILTER_ENTITY_TARGETED_BY, (_, _, inputs) -> {
            var target = raw(inputs, "target", ProgramValueTypes.ENTITY_REFERENCE);
            return filterEntities(inputs, entity -> entity instanceof Mob mob
                    && mob.getTarget() == target);
        });
        put(result, CommonProgramNodeIds.FILTER_ENTITY_LAST_DAMAGED_BY, (context, _, inputs) -> {
            var attacker = raw(inputs, "attacker", ProgramValueTypes.ENTITY_REFERENCE);
            return filterEntities(context, inputs, entity -> entity instanceof LivingEntity living
                    && living.getLastHurtByMob() == attacker);
        });
        put(result, CommonProgramNodeIds.FILTER_ENTITY_TYPE,
                (ProgramVmContext _, CommonProgramNodeCatalog.EntityKindConfiguration configuration,
                 ProgramInputView inputs) -> filterEntities(
                        inputs,
                        entity -> matchesEntityKind(entity, configuration.type())
                ));
        put(result, CommonProgramNodeIds.FILTER_ENTITY_EXACT,
                (ProgramVmContext context, CommonProgramNodeCatalog.ExactFilterConfiguration configuration,
                 ProgramInputView inputs) -> {
                    var selectors = configuration.values();
                    return filterEntities(context, inputs, entity -> matchesEntitySelector(entity, selectors));
                });
        put(result, CommonProgramNodeIds.FILTER_ENTITY_HEALTH_AT_LEAST, (_, _, inputs) -> {
            var percent = healthPercentThreshold(inputs);
            return filterEntities(inputs, entity -> healthPercent(entity) >= percent);
        });
        put(result, CommonProgramNodeIds.FILTER_ENTITY_HEALTH_AT_MOST, (_, _, inputs) -> {
            var percent = healthPercentThreshold(inputs);
            return filterEntities(inputs, entity -> healthPercent(entity) <= percent);
        });
        put(result, CommonProgramNodeIds.FILTER_ENTITY_MAX_HEALTH_AT_LEAST, (_, _, inputs) -> {
            var health = nonNegative(floatValue(inputs, "health"), "health");
            return filterEntities(inputs, entity -> entity instanceof LivingEntity living
                    && living.getMaxHealth() >= health);
        });
        put(result, CommonProgramNodeIds.FILTER_ENTITY_MAX_HEALTH_AT_MOST, (_, _, inputs) -> {
            var health = nonNegative(floatValue(inputs, "health"), "health");
            return filterEntities(inputs, entity -> entity instanceof LivingEntity living
                    && living.getMaxHealth() <= health);
        });
        put(result, CommonProgramNodeIds.FILTER_ENTITY_HAS_TARGET, (_, _, inputs) ->
                filterEntities(inputs, entity -> entity instanceof Mob mob
                        && mob.getTarget() != null));
        put(result, CommonProgramNodeIds.FILTER_ENTITY_VISIBLE_FROM, (_, _, inputs) -> {
            var observer = raw(inputs, "observer", ProgramValueTypes.ENTITY_REFERENCE);
            return filterEntities(inputs, entity -> observer instanceof LivingEntity living
                    && entity instanceof Entity target
                    && living.level() == target.level()
                    && living.hasLineOfSight(target));
        });
        put(result, CommonProgramNodeIds.FILTER_BLOCK_EXACT,
                (ProgramVmContext context,
                 CommonProgramNodeCatalog.ExactFilterConfiguration configuration,
                 ProgramInputView inputs) -> exactBlockFilter(context, inputs, configuration));
    }

    private static ProgramNodeStep filterEntities(ProgramVmContext context, ProgramInputView inputs, Predicate<Object> predicate) {
        if (context.selection != null) context.selection.entity(predicate::test);
        return filterEntities(inputs, predicate);
    }

    private static ProgramNodeStep filterEntities(
            ProgramInputView inputs,
            Predicate<Object> predicate
    ) {
        return data(
                "entities",
                ProgramValueTypes.ENTITY_SET,
                canonical(collection(
                        inputs,
                        "entities",
                        CommonProgramNodeCatalog.CollectionDomain.ENTITY
                ).stream().filter(predicate).toList())
        );
    }

    private static ProgramNodeStep filterStructures(ProgramVmContext context, ProgramInputView inputs, Predicate<ProgramStructureReference> predicate) {
        if (context.selection != null) context.selection.structure(predicate);
        return data("structures", ProgramValueTypes.STRUCTURE_SET,
                collection(inputs, "structures", CommonProgramNodeCatalog.CollectionDomain.STRUCTURE).stream()
                        .map(ProgramStructureReference.class::cast).filter(predicate).toList());
    }

    private static boolean isHostileTo(
            LivingEntity entity,
            LivingEntity target,
            @Nullable Object damageAttacker
    ) {
        return entity != target
                && !DarkmatterTargeting.areAllied(entity, target)
                && (HostileTargets.isMarked(target, entity) || entity == damageAttacker
                || entity instanceof Mob mob && (mob.getTarget() == target || mob.canAttack(target))
                || entity.getLastHurtByMob() == target);
    }

    static boolean matchesEntityKind(
            Object entity,
            CommonProgramNodeCatalog.EntityKind type
    ) {
        return switch (type) {
            case ANY -> entity instanceof Entity;
            case LIVING -> entity instanceof LivingEntity;
            case PLAYER -> entity instanceof Player;
            case MOB -> entity instanceof Mob;
            case HOSTILE -> entity instanceof Enemy;
            case ANIMAL -> entity instanceof Animal;
            case FRIENDLY -> entity instanceof Mob
                    && !(entity instanceof Enemy)
                    && !(entity instanceof Animal);
            case PROJECTILE -> entity instanceof Projectile;
            case ITEM -> entity instanceof ItemEntity;
        };
    }

    private static void registerRandomCollectionValues(
            Map<Identifier, ProgramNodeExecutor<?>> result
    ) {
        randomCollectionValue(result, CommonProgramNodeIds.RANDOM_ENTITY,
                CommonProgramNodeCatalog.CollectionDomain.ENTITY, "entities", "entity");
        put(result, CommonProgramNodeIds.NEAREST_ENTITY_TO_POSITION, (context, _, inputs) -> {
            var origin = worldPosition(inputs, "position");
            Object nearest = null;
            var nearestDistance = Double.POSITIVE_INFINITY;
            for (var entity : collection(
                    inputs, "entities", CommonProgramNodeCatalog.CollectionDomain.ENTITY)) {
                var position = resolver(context).positionOf(entity).orElse(null);
                if (position == null || !origin.dimension().equals(position.dimension())) continue;
                var distance = squaredDistance(origin, position);
                if (distance < nearestDistance) {
                    nearest = entity;
                    nearestDistance = distance;
                }
            }
            return nearest == null
                    ? emptyData()
                    : data("entity", ProgramValueTypes.ENTITY_REFERENCE, nearest);
        });
        randomCollectionValue(result, CommonProgramNodeIds.RANDOM_WORLD_POSITION,
                CommonProgramNodeCatalog.CollectionDomain.WORLD_POSITION, "positions", "position");
        randomCollectionValue(result, CommonProgramNodeIds.RANDOM_BLOCK_POSITION,
                CommonProgramNodeCatalog.CollectionDomain.BLOCK_POSITION, "blocks", "block");
        randomCollectionValue(result, CommonProgramNodeIds.RANDOM_DIRECTION,
                CommonProgramNodeCatalog.CollectionDomain.DIRECTION, "directions", "direction");
    }

    private static void randomCollectionValue(
            Map<Identifier, ProgramNodeExecutor<?>> result,
            Identifier id,
            CommonProgramNodeCatalog.CollectionDomain domain,
            String input,
            String output
    ) {
        put(result, id, (_, _, inputs) -> {
            var values = collection(inputs, input, domain);
            if (values.isEmpty()) return emptyData();
            return data(output, domain.elementType(),
                    values.get(ThreadLocalRandom.current().nextInt(values.size())));
        });
    }

    private static void registerAdvancedValues(
            Map<Identifier, ProgramNodeExecutor<?>> result
    ) {
        put(result, CommonProgramNodeIds.RANDOM_NUMBER,
                (ProgramVmContext context, CommonProgramNodeCatalog.RandomNumberConfiguration configuration,
                 ProgramInputView _) -> data(
                        "value", configuration.kind().type(), nodeRandomNumber(context, configuration)));
        put(result, CommonProgramNodeIds.SORT_POINTS_BY_DISTANCE,
                (ProgramVmContext context,
                 CommonProgramNodeCatalog.DistanceSortConfiguration configuration,
                 ProgramInputView inputs) -> {
                    var origin = worldPosition(inputs, "origin");
                    var domain = switch (configuration.kind()) {
                        case ENTITY -> CommonProgramNodeCatalog.CollectionDomain.ENTITY;
                        case WORLD_POSITION -> CommonProgramNodeCatalog.CollectionDomain.WORLD_POSITION;
                        case BLOCK_POSITION -> CommonProgramNodeCatalog.CollectionDomain.BLOCK_POSITION;
                    };
                    record MeasuredPoint(Object value, double distance) {}
                    var values = collection(inputs, "values", domain).stream()
                            .map(value -> new MeasuredPoint(value, pointDistanceSquared(context, origin, value)))
                            .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
                    var comparator = Comparator.comparingDouble(MeasuredPoint::distance);
                    if (configuration.order().reversed()) comparator = comparator.reversed();
                    values.sort(comparator);
                    return data("values", configuration.kind().collectionType(),
                            values.stream().map(MeasuredPoint::value).toList());
                });
    }

    private static ProgramNodeStep blockVolume(ProgramInputView inputs) {
        var first = blockPosition(inputs, "first");
        var second = blockPosition(inputs, "second");
        if (!first.dimension().equals(second.dimension())) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.VOLUME_CROSS_DIMENSION, "second", null);
        }
        var minX = Math.min(first.x(), second.x());
        var minY = Math.min(first.y(), second.y());
        var minZ = Math.min(first.z(), second.z());
        var maxX = Math.max(first.x(), second.x());
        var maxY = Math.max(first.y(), second.y());
        var maxZ = Math.max(first.z(), second.z());
        var sizeX = (long) maxX - minX + 1L;
        var sizeY = (long) maxY - minY + 1L;
        var sizeZ = (long) maxZ - minZ + 1L;
        if (sizeX > 32_768L || sizeY > 32_768L || sizeZ > 32_768L
                || sizeX * sizeY > 32_768L || sizeX * sizeY * sizeZ > 32_768L) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.VOLUME_TOO_LARGE, null);
        }
        var blocks = new ArrayList<ProgramBlockPosition>((int) (sizeX * sizeY * sizeZ));
        for (long x = minX; x <= maxX; x++) {
            for (long y = minY; y <= maxY; y++) {
                for (long z = minZ; z <= maxZ; z++) {
                    blocks.add(new ProgramBlockPosition(
                            first.dimension(), (int) x, (int) y, (int) z));
                }
            }
        }
        return data("blocks", ProgramValueTypes.BLOCK_POSITION_SET, List.copyOf(blocks));
    }

    private static ProgramNodeStep exactBlockFilter(
            ProgramVmContext context,
            ProgramInputView inputs,
            CommonProgramNodeCatalog.ExactFilterConfiguration configuration
    ) {
        var caster = resolver(context).caster();
        if (!(caster instanceof ServerPlayer player)) {
            throw new IllegalStateException("Exact block filtering requires a server player");
        }
        var selectors = configuration.values();
        if (context.selection != null) context.selection.state(state -> matchesBlockState(state, selectors));
        var blocks = collection(inputs, "blocks",
                CommonProgramNodeCatalog.CollectionDomain.BLOCK_POSITION).stream()
                .map(ProgramBlockPosition.class::cast)
                .filter(position -> matchesBlockSelector(player, position, selectors))
                .toList();
        return data("blocks", ProgramValueTypes.BLOCK_POSITION_SET, blocks);
    }

    private static ProgramNodeStep vec3Operation(
            ProgramInputView inputs,
            CommonProgramNodeCatalog.Vec3OperationConfiguration configuration
    ) {
        var operator = configuration.operator();
        if (operator == CommonProgramNodeCatalog.Vec3Operator.LENGTH) {
            return data("result", ProgramValueTypes.FLOAT,
                    vector(inputs, "value", configuration.kind()).length());
        }
        if (operator == CommonProgramNodeCatalog.Vec3Operator.NORMALIZE) {
            return data("result", ProgramValueTypes.DIRECTION,
                    vector(inputs, "value", configuration.kind()).direction());
        }
        if (operator == CommonProgramNodeCatalog.Vec3Operator.SCALE) {
            var scaled = vector(inputs, "value", configuration.kind())
                    .scale(floatValue(inputs, "scalar"));
            return vectorResult(configuration.kind(), scaled,
                    worldDimension(inputs, "value", configuration.kind()));
        }

        var left = vector(inputs, "left", configuration.kind());
        var right = vector(inputs, "right", configuration.kind());
        var dimension = sharedWorldDimension(inputs, configuration.kind());
        return switch (operator) {
            case DOT -> data("result", ProgramValueTypes.FLOAT, left.dot(right));
            case CROSS -> vectorResult(configuration.kind(), left.cross(right), dimension);
            case ADD -> vectorResult(configuration.kind(), left.add(right), dimension);
            case SUBTRACT -> vectorResult(
                    configuration.kind(), left.subtract(right), dimension);
            case SCALE, LENGTH, NORMALIZE -> throw new IllegalStateException(
                    "Unary vec3 operation reached binary execution");
        };
    }

    private static ProgramVector vector(
            ProgramInputView inputs,
            String port,
            CommonProgramNodeCatalog.Vec3Kind kind
    ) {
        return switch (kind) {
            case VECTOR -> (ProgramVector) raw(inputs, port, ProgramValueTypes.VECTOR);
            case DIRECTION -> ProgramVector.of(direction(inputs, port));
            case WORLD_POSITION -> ProgramVector.of(worldPosition(inputs, port));
        };
    }

    private static ProgramNodeStep vectorResult(
            CommonProgramNodeCatalog.Vec3Kind kind,
            ProgramVector result,
            @Nullable Identifier dimension
    ) {
        return switch (kind) {
            case VECTOR -> data("result", ProgramValueTypes.VECTOR, result);
            case DIRECTION -> data("result", ProgramValueTypes.DIRECTION, result.direction());
            case WORLD_POSITION -> data(
                    "result",
                    ProgramValueTypes.WORLD_POSITION,
                    new ProgramWorldPosition(
                            Objects.requireNonNull(dimension, "Vector world dimension"),
                            result.x(), result.y(), result.z())
            );
        };
    }

    private static @Nullable Identifier worldDimension(
            ProgramInputView inputs,
            String port,
            CommonProgramNodeCatalog.Vec3Kind kind
    ) {
        return kind == CommonProgramNodeCatalog.Vec3Kind.WORLD_POSITION
                ? worldPosition(inputs, port).dimension() : null;
    }

    private static @Nullable Identifier sharedWorldDimension(
            ProgramInputView inputs,
            CommonProgramNodeCatalog.Vec3Kind kind
    ) {
        if (kind != CommonProgramNodeCatalog.Vec3Kind.WORLD_POSITION) return null;
        var left = worldPosition(inputs, "left");
        var right = worldPosition(inputs, "right");
        if (!left.dimension().equals(right.dimension())) {
            throw new IllegalArgumentException("Vec3 positions are in different dimensions");
        }
        return left.dimension();
    }

    private static Object nodeRandomNumber(
            ProgramVmContext context, CommonProgramNodeCatalog.RandomNumberConfiguration configuration
    ) {
        // Fan-out reads reuse this node's draw for the invocation. Different node IDs never share it.
        var key = "random_number:" + context.nodeId();
        var cached = context.executorState(key).orElse(null);
        if (cached != null) return cached;
        var sampled = randomNumber(configuration);
        context.setExecutorState(key, sampled);
        return sampled;
    }

    private static Object randomNumber(
            CommonProgramNodeCatalog.RandomNumberConfiguration configuration
    ) {
        return switch (configuration.kind()) {
            case INTEGER -> {
                var lower = Integer.parseInt(configuration.lower());
                var upper = Integer.parseInt(configuration.upper());
                yield lower == upper ? lower
                        : (int) ThreadLocalRandom.current().nextLong(lower, (long) upper + 1L);
            }
            case BIG_INTEGER -> randomBigInteger(
                    new BigInteger(configuration.lower()), new BigInteger(configuration.upper()));
            case FLOAT -> {
                var lower = Double.parseDouble(configuration.lower());
                var upper = Double.parseDouble(configuration.upper());
                yield lower == upper ? lower : ThreadLocalRandom.current().nextDouble(lower, upper);
            }
        };
    }

    private static BigInteger randomBigInteger(BigInteger lower, BigInteger upper) {
        var range = upper.subtract(lower).add(BigInteger.ONE);
        if (range.equals(BigInteger.ONE)) return lower;
        BigInteger offset;
        do {
            offset = new BigInteger(range.bitLength(), ThreadLocalRandom.current());
        } while (offset.compareTo(range) >= 0);
        return lower.add(offset);
    }

    private static double pointDistanceSquared(
            ProgramVmContext context,
            ProgramWorldPosition origin,
            Object value
    ) {
        ProgramWorldPosition position;
        if (value instanceof ProgramWorldPosition world) {
            position = world;
        } else if (value instanceof ProgramBlockPosition block) {
            position = block.center();
        } else {
            position = resolver(context).positionOf(value).orElseThrow(() ->
                    new ProgramActionFailure(ProgramVmDiagnostic.DISTANCE_SORT_TARGET_UNAVAILABLE, "values", null));
        }
        if (!origin.dimension().equals(position.dimension())) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.DISTANCE_SORT_CROSS_DIMENSION, "values", null);
        }
        return squaredDistance(origin, position);
    }

    private static boolean matchesEntitySelector(Object value, List<String> selectors) {
        if (!(value instanceof Entity entity)) return false;
        var typeId = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        for (var selector : selectors) {
            if (selector.startsWith("#")) {
                var id = Identifier.tryParse(selector.substring(1));
                if (id != null && BuiltInRegistries.ENTITY_TYPE
                        .wrapAsHolder(entity.getType())
                        .is(TagKey.create(Registries.ENTITY_TYPE, id))) return true;
                continue;
            }
            var id = Identifier.tryParse(selector);
            if (id != null && id.equals(typeId)) return true;
            if (selector.equals(entity.getName().getString())) return true;
        }
        return false;
    }

    private static boolean matchesBlockSelector(
            ServerPlayer player,
            ProgramBlockPosition position,
            List<String> selectors
    ) {
        var level = player.level();
        var center = position.center();
        if (ProgramProjection.remote(player, center, ProgramReach.query(player).resolve())) {
            var handle = ProgramProjection.at(player, center);
            if (handle == null) return false;
            level = handle.level();
        }
        var blockPosition = new BlockPos(position.x(), position.y(), position.z());
        var chunk = ProgramProjection.loaded(level, blockPosition);
        if (chunk == null) return false;
        return matchesBlockState(chunk.getBlockState(blockPosition), selectors);
    }

    private static boolean matchesBlockState(net.minecraft.world.level.block.state.BlockState state, List<String> selectors) {
        var blockId = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        for (var selector : selectors) {
            if (selector.startsWith("#")) {
                var id = Identifier.tryParse(selector.substring(1));
                if (id != null && state.is(TagKey.create(Registries.BLOCK, id))) return true;
                continue;
            }
            var id = Identifier.tryParse(selector);
            if (id != null && id.equals(blockId)) return true;
            if (selector.equals(state.getBlock().getName().getString())) return true;
        }
        return false;
    }

    private static double healthPercentThreshold(ProgramInputView inputs) {
        var percent = floatValue(inputs, "percent");
        if (percent < 0.0 || percent > 100.0) {
            throw new IllegalArgumentException("Health percent must be between 0 and 100");
        }
        return percent;
    }

    private static double healthPercent(Object entity) {
        if (!(entity instanceof LivingEntity living) || living.getMaxHealth() <= 0.0f) {
            return Double.NaN;
        }
        return living.getHealth() / living.getMaxHealth() * 100.0;
    }

    private static void registerCollection(
            Map<Identifier, ProgramNodeExecutor<?>> result,
            CommonProgramNodeCatalog.CollectionDomain domain
    ) {
        put(result, domain.id("empty"),
                (ProgramVmContext _,
                 CommonProgramNodeCatalog.CollectionBuilderConfiguration configuration,
                 ProgramInputView inputs) -> {
                    var values = new ArrayList<Object>(configuration.inputs());
                    for (var index = 1; index <= configuration.inputs(); index++) {
                        values.add(raw(inputs, "value_" + index, domain.elementType()));
                    }
                    return data("values", domain.collectionType(), canonical(values));
                });
        put(result, domain.id("singleton"), (_, _, inputs) -> data(
                "values",
                domain.collectionType(),
                List.of(raw(inputs, "value", domain.elementType()))
        ));
        put(result, domain.id("union"), (_, _, inputs) -> {
            var values = new LinkedHashSet<>();
            values.addAll(collection(inputs, "left", domain));
            values.addAll(collection(inputs, "right", domain));
            return data("values", domain.collectionType(), List.copyOf(values));
        });
        put(result, domain.id("intersection"), (_, _, inputs) -> {
            var right = new HashSet<>(collection(inputs, "right", domain));
            var values = collection(inputs, "left", domain).stream()
                    .filter(right::contains)
                    .toList();
            return data("values", domain.collectionType(), canonical(values));
        });
        put(result, domain.id("difference"), (_, _, inputs) -> {
            var right = new HashSet<>(collection(inputs, "right", domain));
            var values = collection(inputs, "left", domain).stream()
                    .filter(value -> !right.contains(value))
                    .toList();
            return data("values", domain.collectionType(), canonical(values));
        });
        put(result, domain.id("contains"), (_, _, inputs) -> data(
                "result",
                ProgramValueTypes.BOOLEAN,
                collection(inputs, "values", domain).contains(raw(
                        inputs,
                        "value",
                        domain.elementType()
                ))
        ));
        put(result, domain.id("size"), (_, _, inputs) -> data(
                "size",
                ProgramValueTypes.INTEGER,
                collection(inputs, "values", domain).size()
        ));
        put(result, domain.id("get"), (_, _, inputs) -> {
            var values = collection(inputs, "values", domain);
            var index = integer(inputs, "index");
            if (index < 1 || index > values.size()) {
                throw new ProgramActionFailure(ProgramVmDiagnostic.COLLECTION_INDEX_RANGE, "index",
                        index + ":1:" + values.size());
            }
            return data("value", domain.elementType(), values.get(index - 1));
        });
        put(result, domain.id("foreach"), (context, _, inputs) -> {
            var key = ProgramVmContext.structuredLoopStateKey(context.nodeId());
            var state = context.executorState(key)
                    .map(IterationState.class::cast)
                    .orElseGet(() -> new IterationState(
                            collection(inputs, "values", domain),
                            0
                    ));
            if (state.index >= state.values.size()) {
                context.removeExecutorState(key);
                return ProgramNodeStep.next("done");
            }
            context.setExecutorState(key, new IterationState(state.values, state.index + 1));
            return ProgramNodeStep.call("body", Map.of(
                    "value",
                    value(domain.elementType(), state.values.get(state.index)),
                    "index",
                    value(ProgramValueTypes.INTEGER, state.index + 1)
            ));
        });
    }

    private static void legacyArithmetic(
            Map<Identifier, ProgramNodeExecutor<?>> result,
            Identifier id,
            NumericKind kind,
            ArithmeticOperator operator
    ) {
        var configuration = new CommonProgramNodeCatalog.NumericArithmeticConfiguration(kind, operator);
        put(result, id, (_, _, inputs) -> numericArithmetic(inputs, configuration));
    }

    private static void legacyComparison(
            Map<Identifier, ProgramNodeExecutor<?>> result,
            Identifier id,
            NumericKind kind,
            ComparisonOperator operator
    ) {
        put(result, id, (_, _, inputs) -> data(
                "result",
                ProgramValueTypes.BOOLEAN,
                operator.test(compareNumeric(inputs, kind))
        ));
    }

    private static void booleanBinary(
            Map<Identifier, ProgramNodeExecutor<?>> result,
            Identifier id,
            BooleanBinaryOperator operation
    ) {
        put(result, id, (_, _, inputs) -> data(
                "result",
                ProgramValueTypes.BOOLEAN,
                operation.apply(
                        booleanValue(inputs, "left"),
                        booleanValue(inputs, "right")
                )
        ));
    }

    private static void equality(
            Map<Identifier, ProgramNodeExecutor<?>> result,
            Identifier id,
            ProgramValueType type
    ) {
        put(result, id, (_, _, inputs) -> data(
                "result",
                ProgramValueTypes.BOOLEAN,
                Objects.equals(raw(inputs, "left", type), raw(inputs, "right", type))
        ));
    }

    private static ProgramTargetResolver resolver(ProgramVmContext context) {
        var direct = context.attachment(ProgramTargetResolver.class);
        if (direct.isPresent()) return direct.get();
        return context.attachment(ProgramExecutionFrame.class)
                .flatMap(frame -> frame.environment(ProgramTargetResolver.class))
                .orElseThrow(() -> new IllegalStateException("No program target resolver is available"));
    }

    private static ServerPlayer serverPlayer(ProgramVmContext context) {
        if (resolver(context).caster() instanceof ServerPlayer player) return player;
        throw new IllegalStateException("Program chat and shared state require a server player");
    }

    private static SharedOverlay sharedOverlay(ProgramVmContext context, Identifier category) {
        var existing = context.executorState("shared_variables").orElse(null);
        if (existing instanceof SharedOverlay overlay) {
            if (!overlay.category.equals(category)) {
                throw new IllegalStateException("Program category changed during execution");
            }
            return overlay;
        }
        var overlay = new SharedOverlay(category);
        context.setExecutorState("shared_variables", overlay);
        return overlay;
    }

    static Optional<ProgramValue<?>> readSharedFactor(ProgramVmContext context, String name) {
        var player = serverPlayer(context);
        var category = ProgramSharedVariables.category(player);
        var overlay = sharedOverlay(context, category);
        return overlay.read(name).orElseGet(() -> overlay.hidden(name) ? Optional.empty()
                : ProgramSharedVariables.read(player, category, name));
    }

    static void changeSharedFactor(ProgramVmContext context, String name, @Nullable ProgramValue<?> value) {
        var player = serverPlayer(context);
        var category = ProgramSharedVariables.category(player);
        var stored = value == null ? null : ProgramSharedVariables.stripProjectionHandles(value);
        if (stored != null) ProgramSharedVariables.validateValue(stored);
        var frame = context.attachment(ProgramExecutionFrame.class).orElseThrow();
        frame.stage(context, () -> {
            var before = ProgramSharedVariables.snapshot(player, category).get(name);
            if (stored == null) ProgramSharedVariables.remove(player, category, name);
            else ProgramSharedVariables.write(player, category, name, stored);
            return () -> {
                if (before == null) ProgramSharedVariables.remove(player, category, name);
                else ProgramSharedVariables.restore(player, category, name, before);
            };
        });
        var overlay = sharedOverlay(context, category);
        if (stored == null) overlay.remove(name);
        else overlay.put(name, stored);
    }

    private static int optionalInteger(ProgramInputView inputs, String port, int fallback) {
        var value = inputs.first(port).orElse(null);
        if (value == null) return fallback;
        if (!value.type().equals(ProgramValueTypes.INTEGER)) {
            throw new IllegalArgumentException("Input " + port + " must be an integer");
        }
        return (Integer) value.value();
    }

    private static void requireChatRange(String port, int value, int min, int max) {
        if (value < min || value > max) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.CHAT_HISTORY_RANGE, port, value + ":" + min + ":" + max);
        }
    }

    private static ProgramNodeStep chatData(String message, boolean exists) {
        return ProgramNodeStep.data(Map.of(
                "text", new ProgramValue<>(ProgramValueTypes.TEXT, message),
                "exists", new ProgramValue<>(ProgramValueTypes.BOOLEAN, exists)
        ));
    }

    private static final class SharedOverlay {
        private final Identifier category;
        private final Map<String, Optional<ProgramValue<?>>> values = new HashMap<>();
        private boolean cleared;

        private SharedOverlay(Identifier category) {
            this.category = category;
        }

        private Optional<Optional<ProgramValue<?>>> read(String name) {
            return Optional.ofNullable(values.get(name));
        }

        private boolean hidden(String name) {
            return cleared || values.containsKey(name);
        }

        private void put(String name, ProgramValue<?> value) {
            values.put(name, Optional.of(value));
        }

        private void remove(String name) {
            values.put(name, Optional.empty());
        }

        private void clear() {
            values.clear();
            cleared = true;
        }
    }

    private static Optional<Object> damageAttacker(ProgramVmContext context) {
        var invocation = context.attachment(ProgramExecutionFrame.class)
                .flatMap(ProgramExecutionFrame::invocation)
                .orElse(null);
        return invocation == null
                ? AbilityProgramTriggerRuntime.currentDamageAttacker(resolver(context).caster())
                : invocation.damageAttacker();
    }

    private static OptionalDouble damageAmount(ProgramVmContext context) {
        var invocation = context.attachment(ProgramExecutionFrame.class)
                .flatMap(ProgramExecutionFrame::invocation)
                .orElse(null);
        return invocation == null
                ? AbilityProgramTriggerRuntime.currentDamageAmount(resolver(context).caster())
                : invocation.damageAmount();
    }

    private static Optional<Object> meleeTarget(ProgramVmContext context) {
        var invocation = context.attachment(ProgramExecutionFrame.class)
                .flatMap(ProgramExecutionFrame::invocation)
                .orElse(null);
        return invocation == null
                ? AbilityProgramTriggerRuntime.currentMeleeTarget(resolver(context).caster())
                : invocation.meleeTarget();
    }

    private static boolean booleanValue(ProgramInputView inputs, String port) {
        return (Boolean) inputs.require(port, ProgramValueTypes.BOOLEAN).value();
    }

    private static int compareNumeric(
            ProgramInputView inputs,
            CommonProgramNodeCatalog.NumericKind kind
    ) {
        return switch (kind) {
            case INTEGER -> Integer.compare(integer(inputs, "left"), integer(inputs, "right"));
            case BIG_INTEGER -> bigInteger(inputs, "left").compareTo(bigInteger(inputs, "right"));
            case FLOAT -> Double.compare(floatValue(inputs, "left"), floatValue(inputs, "right"));
        };
    }

    private static ProgramNodeStep numericArithmetic(
            ProgramInputView inputs,
            CommonProgramNodeCatalog.NumericArithmeticConfiguration configuration
    ) {
        if (switch (configuration.operator()) { case DIVIDE, INTEGER_DIVIDE, MODULO -> true; default -> false; }) {
            boolean zero = switch (configuration.kind()) {
                case INTEGER -> integer(inputs, "right") == 0;
                case BIG_INTEGER -> bigInteger(inputs, "right").signum() == 0;
                case FLOAT -> floatValue(inputs, "right") == 0;
            };
            if (zero) throw new ProgramActionFailure(ProgramVmDiagnostic.DIVISION_BY_ZERO, "right", null);
        }
        return switch (configuration.kind()) {
            case INTEGER -> data(
                    "result",
                    ProgramValueTypes.INTEGER,
                    switch (configuration.operator()) {
                        case ADD -> checkedInteger(() -> Math.addExact(integer(inputs, "left"), integer(inputs, "right")));
                        case SUBTRACT -> checkedInteger(() -> Math.subtractExact(
                                integer(inputs, "left"), integer(inputs, "right")));
                        case MULTIPLY -> checkedInteger(() -> Math.multiplyExact(
                                integer(inputs, "left"), integer(inputs, "right")));
                        case DIVIDE, INTEGER_DIVIDE -> {
                            int left = integer(inputs, "left");
                            int right = integer(inputs, "right");
                            if (left == Integer.MIN_VALUE && right == -1) {
                                throw new ProgramActionFailure(ProgramVmDiagnostic.INTEGER_DIVISION_OVERFLOW, "result", null);
                            }
                            yield ProgramNumericMath.integerDivide(left, right);
                        }
                        case POWER -> {
                            var power = checkedPower(BigInteger.valueOf(integer(inputs, "left")),
                                    BigInteger.valueOf(integer(inputs, "right")));
                            yield checkedInteger(power::intValueExact);
                        }
                        case MODULO -> integer(inputs, "left") % integer(inputs, "right");
                        case ABSOLUTE -> checkedInteger(() -> Math.absExact(integer(inputs, "value")));
                    }
            );
            case BIG_INTEGER -> data(
                    "result",
                    ProgramValueTypes.BIG_INTEGER,
                    switch (configuration.operator()) {
                        case ADD -> bigInteger(inputs, "left").add(bigInteger(inputs, "right"));
                        case SUBTRACT -> bigInteger(inputs, "left").subtract(bigInteger(inputs, "right"));
                        case MULTIPLY -> bigInteger(inputs, "left").multiply(bigInteger(inputs, "right"));
                        case DIVIDE, INTEGER_DIVIDE -> bigInteger(inputs, "left").divide(bigInteger(inputs, "right"));
                        case POWER -> checkedPower(bigInteger(inputs, "left"), bigInteger(inputs, "right"));
                        case MODULO -> bigInteger(inputs, "left").remainder(bigInteger(inputs, "right"));
                        case ABSOLUTE -> bigInteger(inputs, "value").abs();
                    }
            );
            case FLOAT -> data(
                    "result",
                    ProgramValueTypes.FLOAT,
                    finite(switch (configuration.operator()) {
                        case ADD -> floatValue(inputs, "left") + floatValue(inputs, "right");
                        case SUBTRACT -> floatValue(inputs, "left") - floatValue(inputs, "right");
                        case MULTIPLY -> floatValue(inputs, "left") * floatValue(inputs, "right");
                        case DIVIDE -> floatValue(inputs, "left") / floatValue(inputs, "right");
                        case INTEGER_DIVIDE -> ProgramNumericMath.integerDivide(
                                floatValue(inputs, "left"), floatValue(inputs, "right"));
                        case POWER -> Math.pow(floatValue(inputs, "left"), floatValue(inputs, "right"));
                        case MODULO -> floatValue(inputs, "left") % floatValue(inputs, "right");
                        case ABSOLUTE -> Math.abs(floatValue(inputs, "value"));
                    })
            );
        };
    }

    private static int checkedInteger(java.util.function.IntSupplier operation) {
        try {
            return operation.getAsInt();
        } catch (ArithmeticException overflow) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.INTEGER_RESULT_OVERFLOW, "result", null);
        }
    }

    private static BigInteger checkedPower(BigInteger base, BigInteger exponent) {
        if (exponent.signum() < 0) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.INTEGER_POWER_NEGATIVE_EXPONENT, "right", null);
        }
        try {
            return ProgramNumericMath.power(base, exponent);
        } catch (ArithmeticException limit) {
            // With a nonnegative exponent the shared helper's only rejection is its power budget.
            throw new ProgramActionFailure(ProgramVmDiagnostic.INTEGER_POWER_LIMIT, "result", null);
        }
    }

    private static Object convertNumeric(Number value, NumericKind target) {
        try {
            return ProgramNumericMath.convert(value, target.type());
        } catch (ArithmeticException overflow) {
            throw new ProgramActionFailure(target == NumericKind.FLOAT
                    ? ProgramVmDiagnostic.CONVERSION_FLOAT_OVERFLOW : ProgramVmDiagnostic.CONVERSION_INTEGER_OVERFLOW,
                    "value", null);
        }
    }

    private static int integer(ProgramInputView inputs, String port) {
        return (Integer) inputs.require(port, ProgramValueTypes.INTEGER).value();
    }

    private static BigInteger bigInteger(ProgramInputView inputs, String port) {
        return (BigInteger) inputs.require(port, ProgramValueTypes.BIG_INTEGER).value();
    }

    private static double floatValue(ProgramInputView inputs, String port) {
        var value = inputs.requireCompatible(port, ProgramValueTypes.FLOAT);
        if (!(value.value() instanceof Number number)) {
            throw new IllegalArgumentException("Float-compatible input is not numeric");
        }
        return finite(number.doubleValue());
    }

    private static ProgramWorldPosition worldPosition(ProgramInputView inputs, String port) {
        return (ProgramWorldPosition) inputs.require(port, ProgramValueTypes.WORLD_POSITION).value();
    }

    private static ProgramBlockPosition blockPosition(ProgramInputView inputs, String port) {
        return (ProgramBlockPosition) inputs.require(port, ProgramValueTypes.BLOCK_POSITION).value();
    }

    private static ProgramDirection direction(ProgramInputView inputs, String port) {
        return (ProgramDirection) inputs.require(port, ProgramValueTypes.DIRECTION).value();
    }

    private static Object raw(
            ProgramInputView inputs,
            String port,
            ProgramValueType type
    ) {
        return inputs.requireCompatible(port, type).value();
    }

    private static List<?> collection(
            ProgramInputView inputs,
            String port,
            CommonProgramNodeCatalog.CollectionDomain domain
    ) {
        var raw = inputs.requireCompatible(port, domain.collectionType()).value();
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("Program collection value is not a list");
        }
        var canonical = canonical(list);
        for (var value : canonical) validateElement(domain, value);
        return canonical;
    }

    private static void validateElement(
            CommonProgramNodeCatalog.CollectionDomain domain,
            Object value
    ) {
        var valid = switch (domain) {
            case ENTITY -> true;
            case STRUCTURE -> value instanceof ProgramStructureReference;
            case WORLD_POSITION -> value instanceof ProgramWorldPosition;
            case BLOCK_POSITION -> value instanceof ProgramBlockPosition;
            case DIRECTION -> value instanceof ProgramDirection;
        };
        if (!valid) throw new IllegalArgumentException("Program collection contains a foreign value");
    }

    private static List<?> canonical(List<?> values) {
        return List.copyOf(new LinkedHashSet<>(values));
    }

    private static ProgramValue<?> coerce(
            ProgramValue<?> source,
            ProgramValueType target
    ) {
        if (!ProgramValueTypes.canConnect(source.type(), target)) {
            throw new IllegalArgumentException("Cannot store incompatible program value");
        }
        var raw = source.value();
        if (source.type().equals(ProgramValueTypes.INTEGER) && target.equals(ProgramValueTypes.FLOAT)) {
            raw = ((Integer) raw).doubleValue();
        }
        if (source.type().equals(ProgramValueTypes.TAG) && target.equals(ProgramValueTypes.TEXT)) {
            raw = raw.toString();
        }
        if (raw instanceof List<?> list) raw = List.copyOf(list);
        return value(target, raw);
    }

    private static ProgramNodeStep data(
            String port,
            ProgramValueType type,
            Object raw
    ) {
        return data(port, value(type, raw));
    }

    private static ProgramNodeStep data(String port, ProgramValue<?> value) {
        return ProgramNodeStep.data(Map.of(port, value));
    }

    private static ProgramNodeStep emptyData() {
        return ProgramNodeStep.data(Map.of());
    }

    private static ProgramValue<?> value(ProgramValueType type, Object raw) {
        return new ProgramValue<>(type, raw);
    }

    private static double finite(double value) {
        if (!Double.isFinite(value)) throw new ArithmeticException("Program float result is not finite");
        return value;
    }

    private static double squaredDistance(
            ProgramWorldPosition left,
            ProgramWorldPosition right
    ) {
        var x = left.x() - right.x();
        var y = left.y() - right.y();
        var z = left.z() - right.z();
        return x * x + y * y + z * z;
    }

    private static double nonNegative(double value, String name) {
        if (value < 0.0) throw new IllegalArgumentException(name + " cannot be negative");
        return value;
    }

    private static <C> void put(
            Map<Identifier, ProgramNodeExecutor<?>> result,
            Identifier id,
            ProgramNodeExecutor<C> executor
    ) {
        if (result.putIfAbsent(id, executor) != null) {
            throw new IllegalStateException("Duplicate common program executor " + id);
        }
    }

    private record IterationState(List<?> values, int index) {
        private IterationState {
            values = List.copyOf(values);
        }
    }

    @FunctionalInterface
    private interface BooleanBinaryOperator {
        boolean apply(boolean left, boolean right);
    }
}
