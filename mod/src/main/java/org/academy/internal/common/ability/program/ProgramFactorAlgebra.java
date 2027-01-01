package org.academy.internal.common.ability.program;

import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.*;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeCatalog.EntityKind;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;

import static org.academy.api.common.ability.program.ProgramPortDefinition.*;
import static org.academy.api.common.ability.program.ProgramValueTypes.*;

public final class ProgramFactorAlgebra {
    private static final Codec<Boolean> UNIT = MapCodec.unit(false).codec();
    private static final Codec<String> OPERATOR = Codec.STRING.fieldOf("operator").codec();
    private static final ProgramNodeScope CONTROL = ProgramNodeScope.category(AcademyCraft.academy(ProgramBindings.CONTROL));
    private static final List<ProgramFactorNodes.Entry<?>> ENTRIES = List.of(
            value("query/factor_to_text", UNIT, false,
                    ignored -> schema(List.of(requiredInput("value", FACTOR)), "text", TEXT),
                    (context, config, inputs) -> data("text", TEXT, ProgramFactorText.format(
                            (ProgramFactor) bindFactor(inputs.requireCompatible("value", FACTOR), FACTOR).value()))),
            value("query/text_concat", UNIT, false,
                    ignored -> schema(List.of(new ProgramPortDefinition("text", TEXT, false, ProgramFactor.Collection.MAX_MEMBERS),
                            optionalInput("collection", FACTOR_COLLECTION), optionalInput("separator", TEXT)), "result", TEXT),
                    (context, config, inputs) -> data("result", TEXT, ProgramFactorText.join(
                            inputs.all("text"), inputs.first("collection"), text(inputs, "separator", "")))),
            value("spatial/factor_vector_operation", OPERATOR, "add",
                    ProgramFactorAlgebra::vectorOperationSchema, ProgramFactorAlgebra::vectorOperation),
            value("spatial/factor_direction_between", UNIT, false,
                    ignored -> schema(List.of(requiredInput("from", VECTOR), requiredInput("to", VECTOR)), "direction", VECTOR),
                    (context, config, inputs) -> data("direction", VECTOR, vector(inputs, "to").subtract(vector(inputs, "from")))),
            value("spatial/factor_vector_reverse", UNIT, false,
                    ignored -> schema(List.of(requiredInput("vector", VECTOR)), "result", VECTOR),
                    (context, config, inputs) -> data("result", VECTOR, vector(inputs, "vector").scale(-1))),
            value("spatial/factor_vector_normalize", UNIT, false,
                    ignored -> schema(List.of(requiredInput("vector", VECTOR)), "result", VECTOR),
                    (context, config, inputs) -> data("result", VECTOR, unit(vector(inputs, "vector")))),
            value("spatial/factor_vector_distance", UNIT, false,
                    ignored -> schema(List.of(requiredInput("from", VECTOR), requiredInput("to", VECTOR)), "distance", FLOAT),
                    (context, config, inputs) -> number("distance", vector(inputs, "to").subtract(vector(inputs, "from")).length())),
            value("logic/factor_vector_compare", UNIT, false,
                    ignored -> schema(List.of(requiredInput("left", VECTOR), requiredInput("right", VECTOR)), "result", BOOLEAN),
                    (context, config, inputs) -> {
                        var left = vector(inputs, "left");
                        var right = vector(inputs, "right");
                        return data("result", BOOLEAN, sameDirection(left, right));
                    }),
            value("logic/factor_arithmetic", OPERATOR, "add",
                    operator -> schema(List.of(requiredInput("left", FLOAT),
                            "negate".equals(operator) ? optionalInput("right", FLOAT) : requiredInput("right", FLOAT),
                            optionalInput("operator", TEXT)), "result", FLOAT),
                    (context, config, inputs) -> {
                        double left = number(inputs, "left", 0);
                        double right = number(inputs, "right", 0);
                        var operator = text(inputs, "operator", config);
                        if (right == 0 && (operator.equals("divide") || operator.equals("modulo"))) {
                            throw new ProgramActionFailure(ProgramVmDiagnostic.DIVISION_BY_ZERO, "right", null);
                        }
                        return number("result", switch (operator) {
                            case "add" -> left + right;
                            case "subtract" -> left - right;
                            case "negate" -> -left;
                            case "multiply" -> left * right;
                            case "divide" -> left / right;
                            case "modulo" -> left % right;
                            case "power" -> Math.pow(left, right);
                            case "root" -> root(left, right);
                            default ->
                                    throw new ProgramActionFailure(ProgramVmDiagnostic.NUMERIC_OPERATOR_UNKNOWN, "operator", null);
                        });
                    }),
            value("logic/factor_numeric_compare", OPERATOR, "equal",
                    ignored -> schema(List.of(requiredInput("left", FLOAT), requiredInput("right", FLOAT)), "result", BOOLEAN),
                    (context, config, inputs) -> data("result", BOOLEAN,
                            compare(number(inputs, "left", 0), number(inputs, "right", 0), config))),
            value("collection/factor_count", UNIT, false,
                    ignored -> schema(List.of(requiredInput("collection", FACTOR_COLLECTION)), "count", FLOAT),
                    (context, config, inputs) -> number("count", factors(inputs).size())),
            value("collection/factor_size_compare", OPERATOR, "equal",
                    ignored -> schema(List.of(requiredInput("left", FACTOR_COLLECTION),
                            requiredInput("right", FACTOR_COLLECTION)), "result", BOOLEAN),
                    (context, config, inputs) -> data("result", BOOLEAN, compare(
                            ((ProgramFactor.Collection) inputs.require("left", FACTOR_COLLECTION).value()).values().size(),
                            ((ProgramFactor.Collection) inputs.require("right", FACTOR_COLLECTION).value()).values().size(), config))),
            value("value/random_factor_number", RandomConfiguration.CODEC, new RandomConfiguration(0, 100, false),
                    ignored -> schema(List.of(optionalInput("lower", FLOAT), optionalInput("upper", FLOAT)), "value", FLOAT),
                    (context, config, inputs) -> {
                        double lower = number(inputs, "lower", config.lower());
                        double upper = number(inputs, "upper", config.upper());
                        if (lower > upper)
                            throw new ProgramActionFailure(ProgramVmDiagnostic.RANDOM_BOUNDS_REVERSED, "upper", null);
                        double weight = lower == upper ? 0 : ThreadLocalRandom.current().nextDouble();
                        double value = lower * (1 - weight) + upper * weight;
                        return number("value", config.roundDown() ? Math.floor(value) : value);
                    }),
            new ProgramFactorNodes.Entry<>("collection/factor_limit", UNIT, false,
                    ignored -> schema(List.of(requiredInput("collection", FACTOR_COLLECTION), requiredInput("count", FLOAT)),
                            "value", FACTOR_COLLECTION), ProgramNodeRole.VALUE, ProgramNodePurity.PURE,
                    (context, config, inputs) -> {
                        var limit = new ProgramFactor.Numeric(number(inputs, "count", 0)).floorToInt(0, Integer.MAX_VALUE);
                        return collection(factors(inputs).stream().filter(factor -> factor instanceof ProgramFactor.Entity
                                || factor instanceof ProgramFactor.Projection phase && phase.entity().isPresent()).limit(limit).toList());
                    }, CONTROL),
            filter("filter/factor_entity_type", EntityKind.CODEC.fieldOf("type").codec(), EntityKind.PLAYER,
                    List.of(optionalInput("type", TEXT)), (config, inputs) -> {
                        var kind = inputs.first("type")
                                .map(value -> EntityKind.byName(((String) value.value()).strip()))
                                .orElse(config);
                        return entity -> CommonProgramExecutors.matchesEntityKind(entity, kind);
                    }),
            health("filter/factor_health", false),
            health("filter/factor_max_health", true),
            new ProgramFactorNodes.Entry<>("filter/factor_block_tag", Codec.STRING.fieldOf("selectors").codec(),
                    "minecraft:mineable/pickaxe",
                    ignored -> schema(List.of(requiredInput("collection", FACTOR_COLLECTION), optionalInput("selectors", TEXT)),
                            "value", FACTOR_COLLECTION), ProgramNodeRole.QUERY, ProgramNodePurity.WORLD_QUERY,
                    (context, config, inputs) -> {
                        var selector = text(inputs, "selectors", config).strip();
                        var id = Identifier.tryParse(selector.startsWith("#") ? selector.substring(1) : selector);
                        if (id == null || selector.isBlank() || selector.equals("#")) {
                            throw new ProgramActionFailure(ProgramVmDiagnostic.INVALID_BLOCK_TAG, "selectors", null);
                        }
                        var tag = TagKey.create(Registries.BLOCK, id);
                        if (context.selection != null) {
                            context.selection.state(state -> state.is(tag));
                            return collection(List.of());
                        }
                        return ProgramFactorSpatialNodes.filterBlocks(context, inputs, target -> target.state().is(tag), _ -> false);
                    })
    );

    private ProgramFactorAlgebra() {
    }

    public static void registerTypes(Map<Identifier, ProgramNodeType<?>> types) {
        ENTRIES.forEach(entry -> types.put(entry.id(), entry));
    }

    static void registerExecutors(Map<Identifier, ProgramNodeExecutor<?>> executors) {
        ENTRIES.forEach(entry -> executors.put(entry.id(), entry.executor()));
    }

    public static JsonObject defaultConfiguration(Identifier id) {
        return ENTRIES.stream().filter(entry -> entry.id().equals(id)).findFirst()
                .map(ProgramFactorNodes.Entry::encodeDefault).orElseGet(JsonObject::new);
    }

    private static ProgramNodeSchema vectorOperationSchema(String operation) {
        var left = requiredInput("left", VECTOR);
        return switch (operation) {
            case "scale" -> schema(List.of(left, requiredInput("scalar", FLOAT)), "result", VECTOR);
            case "dot" -> schema(List.of(left, requiredInput("right", VECTOR)), "result", FLOAT);
            case "add", "subtract", "cross" -> schema(List.of(left, requiredInput("right", VECTOR)), "result", VECTOR);
            default -> throw new IllegalArgumentException("Unknown vector operation");
        };
    }

    private static ProgramNodeStep vectorOperation(ProgramVmContext ignoredContext, String operator, ProgramInputView inputs) {
        var left = vector(inputs, "left");
        return switch (operator) {
            case "dot" -> number("result", left.dot(vector(inputs, "right")));
            case "scale" -> data("result", VECTOR, left.scale(number(inputs, "scalar", 0)));
            case "add" -> data("result", VECTOR, left.add(vector(inputs, "right")));
            case "subtract" -> data("result", VECTOR, left.subtract(vector(inputs, "right")));
            case "cross" -> data("result", VECTOR, left.cross(vector(inputs, "right")));
            default -> throw new IllegalArgumentException("Unknown vector operation");
        };
    }

    private static ProgramVector unit(ProgramVector vector) {
        var max = Math.max(Math.abs(vector.x()), Math.max(Math.abs(vector.y()), Math.abs(vector.z())));
        if (max == 0) return vector;
        var scaled = new ProgramVector(vector.x() / max, vector.y() / max, vector.z() / max);
        return scaled.scale(1 / scaled.length());
    }

    private static boolean sameDirection(ProgramVector left, ProgramVector right) {
        return unit(left).dot(unit(right)) >= 1 - 1.0e-9;
    }

    private static double root(double value, double degree) {
        if (degree == 0) throw new ProgramActionFailure(ProgramVmDiagnostic.ROOT_DEGREE_ZERO, "right", null);
        if (value < 0 && Math.abs(degree % 2) == 1) return -Math.pow(-value, 1 / degree);
        return Math.pow(value, 1 / degree);
    }

    private static ProgramFactorNodes.Entry<HealthConfiguration> health(String path, boolean maximum) {
        var defaults = new HealthConfiguration("greater", 10, false);
        return filter(path, maximum ? HealthConfiguration.MAXIMUM_CODEC : HealthConfiguration.CODEC, defaults,
                List.of(optionalInput("health", FLOAT)), (config, inputs) -> entity -> {
                    if (!(entity instanceof LivingEntity living)) return false;
                    var health = maximum ? living.getMaxHealth() : living.getHealth();
                    if (config.percent() && living.getMaxHealth() > 0) health = 100 * health / living.getMaxHealth();
                    return compare(health, number(inputs, "health", config.health()), config.operator());
                });
    }

    private static boolean compare(double left, double right, String operator) {
        return switch (operator) {
            case "greater" -> left > right;
            case "less" -> left < right;
            case "equal" -> left == right;
            default -> throw new IllegalArgumentException("Unknown comparison");
        };
    }

    private static <C> ProgramFactorNodes.Entry<C> filter(String path, Codec<C> codec, C defaults,
                                                          List<ProgramPortDefinition> options, BiFunction<C, ProgramInputView, Predicate<Entity>> predicate) {
        var ports = new ArrayList<>(options);
        ports.addFirst(requiredInput("collection", FACTOR_COLLECTION));
        return new ProgramFactorNodes.Entry<>(path, codec, defaults,
                ignored -> schema(ports, "value", FACTOR_COLLECTION), ProgramNodeRole.QUERY, ProgramNodePurity.WORLD_QUERY,
                (context, config, inputs) -> {
                    var test = predicate.apply(config, inputs);
                    if (context.selection != null) {
                        if (config instanceof EntityKind kind) {
                            context.selection.type(text(inputs, "type", kind.wireName()).strip());
                        } else {
                            context.selection.narrow(LivingEntity.class);
                            context.selection.entity(test);
                        }
                        var resolver = context.targetResolver().orElseThrow();
                        context.selection.entity(entity -> resolver.positionOf(entity).isPresent());
                    }
                    Predicate<ProgramFactor> matches = factor -> {
                        var entity = ProgramFactorSpatialNodes.entity(context, factor);
                        return entity != null && context.targetResolver().orElseThrow().positionOf(entity).isPresent() && test.test(entity);
                    };
                    return collection(factors(inputs).stream().filter(matches).toList());
                });
    }

    private static <C> ProgramFactorNodes.Entry<C> value(String path, Codec<C> codec, C defaults,
                                                         Function<C, ProgramNodeSchema> schemas, ProgramNodeExecutor<C> executor) {
        return new ProgramFactorNodes.Entry<>(path, codec, defaults, schemas, ProgramNodeRole.VALUE,
                ProgramNodePurity.PURE, executor);
    }

    private static ProgramNodeSchema schema(List<ProgramPortDefinition> inputs, String name, ProgramValueType type) {
        return new ProgramNodeSchema(inputs, List.of(output(name, type)));
    }

    private static ProgramVector vector(ProgramInputView inputs, String port) {
        return (ProgramVector) inputs.require(port, VECTOR).value();
    }

    private static double number(ProgramInputView inputs, String port, double fallback) {
        var value = inputs.first(port).map(input -> ((Number) input.value()).doubleValue()).orElse(fallback);
        return new ProgramFactor.Numeric(value).value();
    }

    private static String text(ProgramInputView inputs, String port, String fallback) {
        return inputs.first(port).map(input -> (String) input.value()).orElse(fallback);
    }

    private static List<ProgramFactor> factors(ProgramInputView inputs) {
        return ((ProgramFactor.Collection) inputs.require("collection", FACTOR_COLLECTION).value()).values();
    }

    private static ProgramNodeStep collection(List<ProgramFactor> factors) {
        return data("value", FACTOR_COLLECTION, new ProgramFactor.Collection(factors));
    }

    private static ProgramNodeStep number(String name, double number) {
        if (!Double.isFinite(number)) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.NON_FINITE_RESULT, name, null);
        }
        return data(name, FLOAT, number);
    }

    private static ProgramNodeStep data(String port, ProgramValueType type, Object value) {
        return ProgramNodeStep.data(Map.of(port, new ProgramValue<>(type, value)));
    }

    public record RandomConfiguration(double lower, double upper, boolean roundDown) {
        private static final Codec<RandomConfiguration> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.DOUBLE.fieldOf("lower").forGetter(RandomConfiguration::lower),
                Codec.DOUBLE.fieldOf("upper").forGetter(RandomConfiguration::upper),
                Codec.BOOL.fieldOf("round_down").forGetter(RandomConfiguration::roundDown)
        ).apply(instance, RandomConfiguration::new));
    }

    public record HealthConfiguration(String operator, double health, boolean percent) {
        private static final Codec<HealthConfiguration> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("operator").forGetter(HealthConfiguration::operator),
                Codec.DOUBLE.fieldOf("health").forGetter(HealthConfiguration::health),
                Codec.BOOL.fieldOf("percent").forGetter(HealthConfiguration::percent)
        ).apply(instance, HealthConfiguration::new));
        private static final Codec<HealthConfiguration> MAXIMUM_CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("operator").forGetter(HealthConfiguration::operator),
                Codec.DOUBLE.fieldOf("health").forGetter(HealthConfiguration::health)
        ).apply(instance, (operator, health) -> new HealthConfiguration(operator, health, false)));
    }
}
