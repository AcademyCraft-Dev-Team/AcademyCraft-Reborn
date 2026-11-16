package org.academy.internal.coremod.transform;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.AbstractInsnNode;

import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/** Applies the same field-write boundary to auxiliary health pools from any artifact. */
final class VectorHealthFieldTransformer {
    private static final String GUARD = "org/academy/internal/common/ability/accelerator/reflection/VectorHealthFields";

    private VectorHealthFieldTransformer() {}

    static int apply(ClassNode owner, Predicate<FieldInsnNode> selected) {
        return apply(owner, selected, field -> 0);
    }

    static int apply(ClassNode owner, Predicate<FieldInsnNode> selected, ToIntFunction<FieldInsnNode> direction) {
        int changed = 0;
        for (var method : owner.methods) {
            // Initializers establish the baseline before the storage has a complete owner.
            if (method.name.startsWith("<")) continue;
            method.maxLocals = localCapacity(method);
            for (var instruction : method.instructions.toArray()) {
                if (!(instruction instanceof FieldInsnNode field) || field.getOpcode() != Opcodes.PUTFIELD
                        || !selected.test(field)) continue;
                if (previousCode(field) instanceof MethodInsnNode call && call.owner.equals(GUARD)) {
                    if (previousCode(call) instanceof LdcInsnNode policy
                            && !Integer.valueOf(direction.applyAsInt(field)).equals(policy.cst)) {
                        policy.cst = direction.applyAsInt(field);
                        changed++;
                    }
                    continue;
                }
                var type = Type.getType(field.desc);
                var requested = method.maxLocals;
                var receiver = requested + type.getSize();
                method.maxLocals = receiver + 1;
                var guard = new InsnList();
                guard.add(new VarInsnNode(type.getOpcode(Opcodes.ISTORE), requested));
                guard.add(new VarInsnNode(Opcodes.ASTORE, receiver));
                guard.add(new VarInsnNode(Opcodes.ALOAD, receiver));
                guard.add(new VarInsnNode(Opcodes.ALOAD, receiver));
                guard.add(new VarInsnNode(Opcodes.ALOAD, receiver));
                guard.add(new FieldInsnNode(Opcodes.GETFIELD, field.owner, field.name, field.desc));
                guard.add(new VarInsnNode(type.getOpcode(Opcodes.ILOAD), requested));
                guard.add(new LdcInsnNode(direction.applyAsInt(field)));
                var helper = switch (field.desc) {
                    case "F" -> "guardFloat";
                    case "D" -> "guardDouble";
                    case "I" -> "guardInt";
                    case "J" -> "guardLong";
                    case "B" -> "guardByte";
                    case "S" -> "guardShort";
                    case "C" -> "guardChar";
                    default -> throw new IllegalStateException(field.desc);
                };
                var callType = type.getSize() == 1 && !field.desc.equals("F") ? "I" : field.desc;
                guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, GUARD, helper,
                        "(Ljava/lang/Object;" + callType + callType + "I)" + callType, false));
                method.instructions.insertBefore(field, guard);
                changed++;
            }
        }
        return changed;
    }

    private static AbstractInsnNode previousCode(AbstractInsnNode instruction) {
        var previous = instruction.getPrevious();
        while (previous != null && previous.getOpcode() < 0) previous = previous.getPrevious();
        return previous;
    }

    private static int localCapacity(MethodNode method) {
        int capacity = (method.access & Opcodes.ACC_STATIC) == 0 ? 1 : 0;
        for (var argument : Type.getArgumentTypes(method.desc)) capacity += argument.getSize();
        capacity = Math.max(capacity, method.maxLocals);
        for (var instruction : method.instructions) {
            if (instruction instanceof VarInsnNode variable) {
                int opcode = variable.getOpcode();
                int width = opcode == Opcodes.LLOAD || opcode == Opcodes.DLOAD
                        || opcode == Opcodes.LSTORE || opcode == Opcodes.DSTORE ? 2 : 1;
                capacity = Math.max(capacity, variable.var + width);
            } else if (instruction instanceof IincInsnNode increment) capacity = Math.max(capacity, increment.var + 1);
        }
        return capacity;
    }

}
