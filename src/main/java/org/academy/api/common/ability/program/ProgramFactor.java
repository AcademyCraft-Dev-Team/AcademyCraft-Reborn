package org.academy.api.common.ability.program;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Immutable values used by precision operation graphs. Projection handles are invocation-local. */
public sealed interface ProgramFactor {
    /** Only the issuing server frame can resolve the opaque token. It is not a persistent bookmark. */
    record Projection(UUID token, ProgramWorldPosition address, Optional<UUID> entity) implements ProgramFactor {
        public Projection {
            Objects.requireNonNull(token, "token");
            Objects.requireNonNull(address, "address");
            Objects.requireNonNull(entity, "entity");
        }
    }

    record Entity(UUID id) implements ProgramFactor {
        public Entity {
            Objects.requireNonNull(id, "id");
        }
    }

    record Vector(ProgramVector value) implements ProgramFactor {
        public Vector {
            Objects.requireNonNull(value, "value");
            value = new ProgramVector(canonical(value.x()), canonical(value.y()), canonical(value.z()), value.dimension());
        }

        private static double canonical(double value) {
            return value == 0 ? 0 : value;
        }
    }

    record Structure(ProgramStructureReference value) implements ProgramFactor {
        public Structure {
            Objects.requireNonNull(value, "value");
        }
    }

    record Numeric(double value) implements ProgramFactor {
        public Numeric {
            if (!Double.isFinite(value)) throw new IllegalArgumentException("Factor number must be finite");
            if (value == 0) value = 0;
        }

        public int floorToInt(int minimum, int maximum) {
            var rounded = Math.floor(value);
            if (rounded < minimum || rounded > maximum) {
                throw new IllegalArgumentException("Factor number is out of range");
            }
            return (int) rounded;
        }
    }

    record Logical(boolean value) implements ProgramFactor {
    }

    record Text(String value) implements ProgramFactor {
        public Text {
            Objects.requireNonNull(value, "value");
        }
    }

    record Collection(List<ProgramFactor> values) implements ProgramFactor {
        /** Default selection and action budget. */
        public static final int MAX_MEMBERS = 1_024;
        /** Larger flat selections of block centers, including filtered nearby-block results. */
        public static final int MAX_BLOCK_POSITIONS = 16_384;
        public static final int MAX_DEPTH = 8;
        private static final int MAX_VALUES = 4_096;

        public Collection {
            if (values.size() > MAX_BLOCK_POSITIONS) throw new IllegalArgumentException("Too many factor members");
            boolean large = values.size() > MAX_MEMBERS;
            // Check before hashing: large block results cannot themselves be nested.
            for (var member : values) {
                if (member instanceof Collection(var nestedValues) && nestedValues.size() > MAX_MEMBERS) {
                    throw new IllegalArgumentException("Too many nested factor members");
                }
                if (large && (!(member instanceof Vector(var point))
                        || offCenter(point.x()) || offCenter(point.y()) || offCenter(point.z()))) {
                    throw new IllegalArgumentException("Too many factor members");
                }
            }
            values = List.copyOf(new LinkedHashSet<>(values));
            if (!large) {
                int remaining = MAX_VALUES - 1;
                for (var value : values) remaining = count(value, 1, remaining);
            }
        }

        private static boolean offCenter(double coordinate) {
            return coordinate - Math.floor(coordinate) != 0.5;
        }

        public ProgramFactor at(Numeric index) {
            if (values.isEmpty() || index.value() < 1 || index.value() >= values.size() + 1.0) {
                return Empty.INSTANCE;
            }
            return values.get(index.floorToInt(1, values.size()) - 1);
        }

        public Collection union(Collection other) {
            var result = new LinkedHashSet<>(values);
            result.addAll(other.values);
            return new Collection(List.copyOf(result));
        }

        public Collection intersection(Collection other) {
            var members = new LinkedHashSet<>(other.values);
            return new Collection(values.stream().filter(members::contains).toList());
        }

        public Collection difference(Collection other) {
            var members = new LinkedHashSet<>(other.values);
            return new Collection(values.stream().filter(value -> !members.contains(value)).toList());
        }

        private static int count(ProgramFactor value, int depth, int remaining) {
            if (depth > MAX_DEPTH || remaining == 0) {
                throw new IllegalArgumentException("Factor collection exceeds its nesting or value limit");
            }
            remaining--;
            if (value instanceof Collection(var members)) {
                for (var member : members) remaining = count(member, depth + 1, remaining);
            }
            return remaining;
        }
    }

    enum Empty implements ProgramFactor {
        INSTANCE
    }

    /** Library name scoped to the executing owner and ability category. */
    record PackageReference(String name) implements ProgramFactor {
        public PackageReference {
            Objects.requireNonNull(name, "name");
            if (name.isBlank() || !name.equals(name.strip()) || name.codePointCount(0, name.length()) > 64
                    || name.codePoints().anyMatch(Character::isISOControl)) {
                throw new IllegalArgumentException("Invalid factor package name");
            }
        }
    }
}
