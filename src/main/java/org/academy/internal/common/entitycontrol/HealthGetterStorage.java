package org.academy.internal.common.entitycontrol;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.world.entity.LivingEntity;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeModel;
import java.lang.classfile.Instruction;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LoadInstruction;
import java.lang.classfile.instruction.TypeCheckInstruction;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;

/** Resolves the actual slot used by a simple decimal or hexadecimal floating-point health reader. */
final class HealthGetterStorage {
    private static final String ENTITY_DATA = "Lnet/minecraft/network/syncher/SynchedEntityData;";
    private static final String ACCESSOR = "Lnet/minecraft/network/syncher/EntityDataAccessor;";
    private static final String STRING = "Ljava/lang/String;";
    private static final Shape UNKNOWN = new Shape(false, null);
    private HealthGetterStorage() {}

    static Shape resolve(Class<?> type) {
        try {
            var owner = type.getMethod("getHealth").getDeclaringClass();
            return owner == LivingEntity.class ? UNKNOWN : inspect(owner);
        } catch (IOException | ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return UNKNOWN;
        }
    }

    private static Shape inspect(Class<?> owner) throws IOException, ReflectiveOperationException {
        String resource = "/" + owner.getName().replace('.', '/') + ".class";
        try (var stream = owner.getResourceAsStream(resource)) {
            if (stream == null) return UNKNOWN;
            var model = ClassFile.of().parse(stream.readAllBytes());
            var code = instructions(model, "getHealth");
            if (code.size() == 2 && code.getFirst() instanceof ConstantInstruction constant
                    && constant.constantValue() instanceof Float && code.getLast().opcode() == Opcode.FRETURN) {
                return new Shape(true, null);
            }
            if (code.size() == 3 && loadsThis(code.getFirst()) && code.get(1) instanceof InvokeInstruction call
                    && (call.opcode() == Opcode.INVOKESPECIAL || call.opcode() == Opcode.INVOKEVIRTUAL)
                    && call.owner().asInternalName().equals(model.thisClass().asInternalName())
                    && call.type().equalsString("()F") && code.getLast().opcode() == Opcode.FRETURN) {
                if (!Modifier.isPrivate(owner.getDeclaredMethod(call.name().stringValue()).getModifiers())) return UNKNOWN;
                code = instructions(model, call.name().stringValue());
            }
            if ((code.size() != 4 && code.size() != 7) || !loadsThis(code.getFirst())
                    || !invokes(code.get(code.size() - 2), Opcode.INVOKESTATIC, "Ljava/lang/Float;",
                    "parseFloat", "(Ljava/lang/String;)F") || code.getLast().opcode() != Opcode.FRETURN) return UNKNOWN;

            if (code.size() == 4 && code.get(1) instanceof FieldInstruction field
                    && field.opcode() == Opcode.GETFIELD && field.type().equalsString(STRING)) {
                var storage = field(owner, field);
                if (storage.getType() == String.class && !Modifier.isStatic(storage.getModifiers())
                        && storage.trySetAccessible()) return new Shape(false, new StringSlot(storage, null));
            }
            if (code.size() == 7 && code.get(1) instanceof InvokeInstruction data
                    && data.opcode() == Opcode.INVOKEVIRTUAL && data.name().equalsString("getEntityData")
                    && data.type().equalsString("()" + ENTITY_DATA)
                    && code.get(2) instanceof FieldInstruction key && key.opcode() == Opcode.GETSTATIC
                    && key.type().equalsString(ACCESSOR)
                    && invokes(code.get(3), Opcode.INVOKEVIRTUAL, ENTITY_DATA, "get",
                    "(" + ACCESSOR + ")Ljava/lang/Object;")
                    && code.get(4) instanceof TypeCheckInstruction cast && cast.opcode() == Opcode.CHECKCAST
                    && cast.type().asSymbol().descriptorString().equals(STRING)) {
                var storage = field(owner, key);
                if (Modifier.isStatic(storage.getModifiers()) && Modifier.isFinal(storage.getModifiers())
                        && storage.trySetAccessible()
                        && storage.get(null) instanceof EntityDataAccessor<?> accessor
                        && accessor.serializer() == EntityDataSerializers.STRING) {
                    @SuppressWarnings("unchecked") var text = (EntityDataAccessor<String>) accessor;
                    return new Shape(false, new StringSlot(storage, text));
                }
            }
            return UNKNOWN;
        }
    }

    private static List<Instruction> instructions(ClassModel model, String name) {
        return model.methods().stream()
                .filter(method -> method.methodName().equalsString(name) && method.methodType().equalsString("()F"))
                .findFirst().flatMap(MethodModel::code).stream()
                .flatMap(CodeModel::elementStream)
                .filter(Instruction.class::isInstance).map(Instruction.class::cast).toList();
    }

    private static Field field(Class<?> type, FieldInstruction reference) throws NoSuchFieldException {
        for (var owner = type; owner != null; owner = owner.getSuperclass()) {
            if (owner.getName().replace('.', '/').equals(reference.owner().asInternalName())) {
                return owner.getDeclaredField(reference.name().stringValue());
            }
        }
        throw new NoSuchFieldException(reference.name().stringValue());
    }

    private static boolean loadsThis(Instruction instruction) {
        return instruction instanceof LoadInstruction load && load.slot() == 0;
    }

    private static boolean invokes(Instruction instruction, Opcode opcode, String owner, String name, String type) {
        return instruction instanceof InvokeInstruction call && call.opcode() == opcode
                && call.owner().asSymbol().descriptorString().equals(owner)
                && call.name().equalsString(name) && call.type().equalsString(type);
    }

    record Shape(boolean constant, @Nullable StringSlot slot) {}

    record StringSlot(Field field, @Nullable EntityDataAccessor<String> accessor) {
        private @Nullable String stored(LivingEntity entity) throws IllegalAccessException {
            return accessor != null ? entity.getEntityData().get(accessor) : (String) field.get(entity);
        }

        float read(LivingEntity entity) {
            try {
                var value = stored(entity);
                return value == null ? Float.NaN : Float.parseFloat(value);
            } catch (IllegalAccessException | RuntimeException ignored) {
                return Float.NaN;
            }
        }

        boolean write(LivingEntity entity, float value) {
            try {
                var previous = stored(entity);
                if (previous == null || !Float.isFinite(Float.parseFloat(previous))) return false;
                boolean hexadecimal = previous.indexOf('x') >= 0 || previous.indexOf('X') >= 0;
                String encoded = hexadecimal ? Float.toHexString(value) : Float.toString(value);
                if (accessor != null) entity.getEntityData().set(accessor, encoded);
                else if (!Modifier.isFinal(field.getModifiers())) field.set(entity, encoded);
                else return false;
                return Float.compare(read(entity), value) == 0;
            } catch (IllegalAccessException | RuntimeException ignored) {
                return false;
            }
        }

        String description() {
            return field.getDeclaringClass().getName() + "#" + field.getName();
        }
    }
}
