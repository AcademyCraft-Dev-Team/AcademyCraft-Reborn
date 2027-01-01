package org.academy.api.common.ability.program;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.resources.Identifier;
import org.academy.api.common.structure.StructureRef;

import java.util.ArrayList;
import java.util.UUID;

public final class ProgramFactorStorage {
    public static final int MAX_LENGTH = 16_384;
    private static final String VERSION = "1:";

    private ProgramFactorStorage() {
    }

    public static String encode(ProgramFactor factor) {
        var encoded = VERSION + write(factor);
        if (encoded.length() > MAX_LENGTH) throw new IllegalArgumentException("Stored factor is too large");
        return encoded;
    }

    public static ProgramFactor decode(String encoded) {
        if (encoded.length() > MAX_LENGTH || !encoded.startsWith(VERSION)) {
            throw new IllegalArgumentException("Unsupported stored factor");
        }
        return read(JsonParser.parseString(encoded.substring(VERSION.length())), 0);
    }

    private static JsonArray write(ProgramFactor factor) {
        var result = new JsonArray();
        switch (factor) {
            case ProgramFactor.Empty ignored -> result.add("empty");
            case ProgramFactor.Projection ignored ->
                    throw new IllegalArgumentException("A phase handle belongs to its invocation");
            case ProgramFactor.Numeric number -> {
                result.add("number");
                result.add(number.value());
            }
            case ProgramFactor.Logical logical -> {
                result.add("boolean");
                result.add(logical.value());
            }
            case ProgramFactor.Text text -> {
                if (text.value().length() > MAX_LENGTH)
                    throw new IllegalArgumentException("Stored factor is too large");
                result.add("text");
                result.add(text.value());
            }
            case ProgramFactor.Vector vector -> {
                result.add("vector");
                result.add(vector.value().x());
                result.add(vector.value().y());
                result.add(vector.value().z());
                if (vector.value().dimension() != null) result.add(vector.value().dimension().toString());
            }
            case ProgramFactor.Entity entity -> {
                result.add("entity");
                result.add(entity.id().toString());
            }
            case ProgramFactor.Structure structure -> {
                var reference = structure.value().reference();
                result.add("structure");
                result.add(reference.id().toString());
                result.add(reference.dimension().toString());
                result.add(reference.backend().toString());
                result.add(reference.generation());
                result.add(structure.value().runtimeId().toString());
            }
            case ProgramFactor.PackageReference reference -> {
                result.add("package");
                result.add(reference.name());
            }
            case ProgramFactor.Collection collection -> {
                if (collection.values().size() > ProgramFactor.Collection.MAX_MEMBERS) {
                    throw new IllegalArgumentException("Too many stored factor members");
                }
                result.add("collection");
                var members = new JsonArray();
                collection.values().forEach(value -> members.add(write(value)));
                result.add(members);
            }
        }
        return result;
    }

    private static ProgramFactor read(JsonElement element, int depth) {
        if (depth > ProgramFactor.Collection.MAX_DEPTH) throw new IllegalArgumentException("Factor nesting limit");
        var array = element.getAsJsonArray();
        return switch (text(array, 0)) {
            case "empty" -> {
                requireSize(array, 1);
                yield ProgramFactor.Empty.INSTANCE;
            }
            case "number" -> {
                requireSize(array, 2);
                yield new ProgramFactor.Numeric(number(array, 1));
            }
            case "boolean" -> {
                requireSize(array, 2);
                var value = array.get(1).getAsJsonPrimitive();
                if (!value.isBoolean()) throw new IllegalArgumentException("Expected factor boolean");
                yield new ProgramFactor.Logical(value.getAsBoolean());
            }
            case "text" -> {
                requireSize(array, 2);
                yield new ProgramFactor.Text(text(array, 1));
            }
            case "entity" -> {
                requireSize(array, 2);
                yield new ProgramFactor.Entity(uuid(array, 1));
            }
            case "package" -> {
                requireSize(array, 2);
                yield new ProgramFactor.PackageReference(text(array, 1));
            }
            case "vector" -> {
                if (array.size() != 5) requireSize(array, 4);
                yield new ProgramFactor.Vector(new ProgramVector(number(array, 1), number(array, 2), number(array, 3),
                        array.size() == 5 ? Identifier.parse(text(array, 4)) : null));
            }
            case "structure" -> {
                requireSize(array, 6);
                var generation = array.get(4).getAsJsonPrimitive();
                if (!generation.isNumber()) throw new IllegalArgumentException("Expected structure generation");
                yield new ProgramFactor.Structure(new ProgramStructureReference(new StructureRef(uuid(array, 1),
                        Identifier.parse(text(array, 2)), Identifier.parse(text(array, 3)),
                        generation.getAsBigDecimal().longValueExact()), uuid(array, 5)));
            }
            case "collection" -> {
                requireSize(array, 2);
                var members = array.get(1).getAsJsonArray();
                if (members.size() > ProgramFactor.Collection.MAX_MEMBERS) {
                    throw new IllegalArgumentException("Too many stored factor members");
                }
                var result = new ArrayList<ProgramFactor>(members.size());
                for (var member : members) result.add(read(member, depth + 1));
                yield new ProgramFactor.Collection(result);
            }
            default -> throw new IllegalArgumentException("Unknown stored factor kind");
        };
    }

    private static void requireSize(JsonArray array, int size) {
        if (array.size() != size) throw new IllegalArgumentException("Invalid stored factor shape");
    }

    private static String text(JsonArray array, int index) {
        var value = array.get(index).getAsJsonPrimitive();
        if (!value.isString()) throw new IllegalArgumentException("Expected stored factor text");
        return value.getAsString();
    }

    private static double number(JsonArray array, int index) {
        var value = array.get(index).getAsJsonPrimitive();
        if (!value.isNumber()) throw new IllegalArgumentException("Expected stored factor number");
        return value.getAsDouble();
    }

    private static UUID uuid(JsonArray array, int index) {
        return UUID.fromString(text(array, index));
    }
}
