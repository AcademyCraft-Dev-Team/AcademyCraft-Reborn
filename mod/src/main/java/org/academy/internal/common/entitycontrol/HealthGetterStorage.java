package org.academy.internal.common.entitycontrol;

import java.util.Arrays;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.ClassReader;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.world.entity.LivingEntity;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;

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
            var model = new ClassNode();
            new ClassReader(stream).accept(model, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            var code = instructions(model, "getHealth");
            if (code.size() == 2 && constantFloat(code.getFirst()) && code.getLast().getOpcode() == Opcodes.FRETURN) {
                return new Shape(true, null);
            }
            if (code.size() == 3 && loadsThis(code.getFirst()) && code.get(1) instanceof MethodInsnNode call
                    && (call.getOpcode() == Opcodes.INVOKESPECIAL || call.getOpcode() == Opcodes.INVOKEVIRTUAL)
                    && call.owner.equals(model.name)
                    && call.desc.equals("()F") && code.getLast().getOpcode() == Opcodes.FRETURN) {
                if (!Modifier.isPrivate(owner.getDeclaredMethod(call.name).getModifiers())) return UNKNOWN;
                code = instructions(model, call.name);
            }
            if ((code.size() != 4 && code.size() != 7) || !loadsThis(code.getFirst())
                    || !invokes(code.get(code.size() - 2), Opcodes.INVOKESTATIC, "Ljava/lang/Float;",
                    "parseFloat", "(Ljava/lang/String;)F") || code.getLast().getOpcode() != Opcodes.FRETURN) return UNKNOWN;

            if (code.size() == 4 && code.get(1) instanceof FieldInsnNode field
                    && field.getOpcode() == Opcodes.GETFIELD && field.desc.equals(STRING)) {
                var storage = field(owner, field);
                if (storage.getType() == String.class && !Modifier.isStatic(storage.getModifiers())
                        && storage.trySetAccessible()) return new Shape(false, new StringSlot(storage, null));
            }
            if (code.size() == 7 && code.get(1) instanceof MethodInsnNode data
                    && data.getOpcode() == Opcodes.INVOKEVIRTUAL && data.name.equals("getEntityData")
                    && data.desc.equals("()" + ENTITY_DATA)
                    && code.get(2) instanceof FieldInsnNode key && key.getOpcode() == Opcodes.GETSTATIC
                    && key.desc.equals(ACCESSOR)
                    && invokes(code.get(3), Opcodes.INVOKEVIRTUAL, ENTITY_DATA, "get",
                    "(" + ACCESSOR + ")Ljava/lang/Object;")
                    && code.get(4) instanceof TypeInsnNode cast && cast.getOpcode() == Opcodes.CHECKCAST
                    && ("L" + cast.desc + ";").equals(STRING)) {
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

    private static boolean constantFloat(AbstractInsnNode instruction) {
        return instruction instanceof LdcInsnNode constant && constant.cst instanceof Float
                || instruction.getOpcode() >= Opcodes.FCONST_0 && instruction.getOpcode() <= Opcodes.FCONST_2;
    }

    private static List<AbstractInsnNode> instructions(ClassNode model, String name) {
        return model.methods.stream()
                .filter(method -> method.name.equals(name) && method.desc.equals("()F"))
                .findFirst().stream().flatMap(method -> Arrays.stream(method.instructions.toArray()))
                .filter(instruction -> instruction.getOpcode() >= 0).toList();
    }

    private static Field field(Class<?> type, FieldInsnNode reference) throws NoSuchFieldException {
        for (var owner = type; owner != null; owner = owner.getSuperclass()) {
            if (owner.getName().replace('.', '/').equals(reference.owner)) {
                return owner.getDeclaredField(reference.name);
            }
        }
        throw new NoSuchFieldException(reference.name);
    }

    private static boolean loadsThis(AbstractInsnNode instruction) {
        return instruction instanceof VarInsnNode load && load.getOpcode() == Opcodes.ALOAD && load.var == 0;
    }

    private static boolean invokes(AbstractInsnNode instruction, int opcode, String owner, String name, String type) {
        return instruction instanceof MethodInsnNode call && call.getOpcode() == opcode
                && ("L" + call.owner + ";").equals(owner)
                && call.name.equals(name) && call.desc.equals(type);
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
