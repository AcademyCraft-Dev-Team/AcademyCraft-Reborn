package org.academy.api.common.ability.program;

import org.academy.AcademyCraft;

/**
 * Value types provided by the shared ability-program runtime.
 */
public final class ProgramValueTypes {
    public static final ProgramValueType FLOW = type("flow");
    public static final ProgramValueType BOOLEAN = type("boolean");
    public static final ProgramValueType INTEGER = type("integer");
    public static final ProgramValueType BIG_INTEGER = type("big_integer");
    public static final ProgramValueType FLOAT = type("float");
    public static final ProgramValueType TEXT = type("text");
    public static final ProgramValueType TAG = type("tag");
    public static final ProgramValueType IDENTIFIER = type("identifier");
    public static final ProgramValueType DURATION = type("duration");
    public static final ProgramValueType VECTOR = type("vector");
    public static final ProgramValueType DIRECTION = type("direction");
    public static final ProgramValueType DIRECTION_SET = type("direction_set");
    public static final ProgramValueType CONTROL_DESTINATION = type("control_destination");
    public static final ProgramValueType WORLD_POSITION = type("world_position");
    public static final ProgramValueType BLOCK_POSITION = type("block_position");
    public static final ProgramValueType ENTITY_REFERENCE = type("entity_reference");
    public static final ProgramValueType STRUCTURE_REFERENCE = type("structure_reference");
    public static final ProgramValueType STRUCTURE_SET = type("structure_set");
    public static final ProgramValueType LIVING_ENTITY_REFERENCE = type("living_entity_reference");
    public static final ProgramValueType WORLD_POSITION_SET = type("world_position_set");
    public static final ProgramValueType BLOCK_POSITION_SET = type("block_position_set");
    public static final ProgramValueType ENTITY_SET = type("entity_set");
    public static final ProgramValueType LIVING_ENTITY_SET = type("living_entity_set");
    public static final ProgramValueType ACTION_RESULT = type("action_result");
    public static final ProgramValueType STRUCTURE_CONTROL = type("structure_control");
    public static final ProgramValueType STRUCTURE_OPERATION_RESULT =
            type("structure_operation_result");
    public static final ProgramValueType STRUCTURE_ANCHOR = type("structure_anchor");
    public static final ProgramValueType STRUCTURE_POSE = type("structure_pose");
    public static final ProgramValueType FACTOR = type("factor");
    public static final ProgramValueType FACTOR_COLLECTION = type("factor_collection");

    private ProgramValueTypes() {
    }

    /**
     * Returns whether an output of {@code source} can be connected to an input of {@code target}.
     * Potentially lossy world conversions intentionally require explicit graph nodes.
     */
    public static boolean canConnect(ProgramValueType source, ProgramValueType target) {
        if (source.equals(target)) return true;
        if (source.equals(FACTOR_COLLECTION) && target.equals(FACTOR)) return true;
        if (target.equals(FACTOR) && isFactorScalar(source)) return true;
        if (source.equals(FACTOR) && (isFactorScalar(target) || target.equals(FACTOR_COLLECTION))) return true;
        if (source.equals(INTEGER) && target.equals(FLOAT)) return true;
        if (source.equals(TAG) && target.equals(TEXT)) return true;
        if (source.equals(LIVING_ENTITY_REFERENCE) && target.equals(ENTITY_REFERENCE)) return true;
        if (target.equals(CONTROL_DESTINATION)) {
            return source.equals(WORLD_POSITION)
                    || source.equals(BLOCK_POSITION)
                    || source.equals(ENTITY_REFERENCE)
                    || source.equals(LIVING_ENTITY_REFERENCE);
        }
        return source.equals(LIVING_ENTITY_SET) && target.equals(ENTITY_SET);
    }

    private static boolean isFactorScalar(ProgramValueType type) {
        return type.equals(FLOAT) || type.equals(BOOLEAN) || type.equals(TEXT) || type.equals(VECTOR);
    }

    /** Binds a value to its receiving factor or scalar port, including compatible legacy scalars. */
    public static ProgramValue<?> bindFactor(ProgramValue<?> value, ProgramValueType target) {
        if (value.type().equals(target)) return value;
        if (value.type().equals(INTEGER) && target.equals(FLOAT)) {
            return new ProgramValue<>(FLOAT, ((Number) value.value()).doubleValue());
        }
        if (value.type().equals(TAG) && target.equals(TEXT)) {
            return new ProgramValue<>(TEXT, ((ProgramTag) value.value()).toString());
        }
        if (value.type().equals(FACTOR_COLLECTION) && target.equals(FACTOR)) {
            return new ProgramValue<>(FACTOR, (ProgramFactor.Collection) value.value());
        }
        if (target.equals(FACTOR) && isFactorScalar(value.type())) {
            ProgramFactor factor = switch (value.value()) {
                case Double number -> new ProgramFactor.Numeric(number);
                case Number number -> new ProgramFactor.Numeric(number.doubleValue());
                case Boolean logical -> new ProgramFactor.Logical(logical);
                case String text -> new ProgramFactor.Text(text);
                case ProgramVector vector -> new ProgramFactor.Vector(vector);
                default -> throw new IllegalArgumentException("Invalid scalar factor payload");
            };
            return new ProgramValue<>(FACTOR, factor);
        }
        if (value.type().equals(FACTOR)) {
            var factor = value.value();
            if (target.equals(FLOAT) && factor instanceof ProgramFactor.Numeric number) return new ProgramValue<>(FLOAT, number.value());
            if (target.equals(BOOLEAN) && factor instanceof ProgramFactor.Logical logical) return new ProgramValue<>(BOOLEAN, logical.value());
            if (target.equals(TEXT) && factor instanceof ProgramFactor.Text text) return new ProgramValue<>(TEXT, text.value());
            if (target.equals(VECTOR) && factor instanceof ProgramFactor.Vector vector) return new ProgramValue<>(VECTOR, vector.value());
            if (target.equals(VECTOR) && factor instanceof ProgramFactor.Projection phase && phase.entity().isEmpty()) {
                return new ProgramValue<>(VECTOR, ProgramVector.addressed(phase.address()));
            }
            if (target.equals(FACTOR_COLLECTION) && factor instanceof ProgramFactor.Collection collection) {
                return new ProgramValue<>(FACTOR_COLLECTION, collection);
            }
            if (canConnect(FACTOR, target)) throw new IllegalArgumentException("Factor does not match the input type");
        }
        return value;
    }

    private static ProgramValueType type(String path) {
        return new ProgramValueType(AcademyCraft.academy("program_type/" + path));
    }
}
