package org.academy.internal.coremod.transform;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

import java.util.HashSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;

/** Code-only revocation helpers which preserve Mixin's added linkage structure. */
final class VectorMixinNeutralizer {
    private static final String OPERATION = "com/llamalad7/mixinextras/injector/wrapoperation/Operation";

    private VectorMixinNeutralizer() {}

    /** Reverse call closure, including lambda bridges used by nested WrapMethod operations. */
    static Set<String> reachable(ClassNode owner, Set<String> methods) {
        Set<String> result = new HashSet<>(methods);
        boolean added;
        do {
            added = false;
            for (var method : owner.methods) {
                String key = method.name + method.desc;
                if (result.contains(key)) continue;
                for (var instruction : method.instructions) {
                    if (instruction instanceof MethodInsnNode call && call.owner.equals(owner.name)
                            && result.contains(call.name + call.desc)) {
                        added |= result.add(key);
                        break;
                    }
                    if (instruction instanceof InvokeDynamicInsnNode dynamic) for (var argument : dynamic.bsmArgs) {
                        if (argument instanceof Handle handle && handle.getOwner().equals(owner.name)
                                && result.contains(handle.getName() + handle.getDesc())) {
                            added |= result.add(key);
                            break;
                        }
                    }
                }
            }
        } while (added);
        return result;
    }

    static void neutralize(MethodNode method) {
        neutralize(method, MixinInjectorMetadata.direct(method), null);
    }

    static void neutralize(MethodNode method, AnnotationNode injector, AbstractInsnNode redirectedOperation) {
        // Abstract/native declarations have no code to revoke. Keep their linkage contract intact.
        if ((method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) return;
        Type result = Type.getReturnType(method.desc);
        Type[] arguments = Type.getArgumentTypes(method.desc);
        method.instructions = new InsnList();
        if (method.tryCatchBlocks != null) method.tryCatchBlocks.clear();
        if (method.localVariables != null) method.localVariables.clear();
        method.visibleLocalVariableAnnotations = null;
        method.invisibleLocalVariableAnnotations = null;
        int firstLocal = (method.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
        int locals = firstLocal;
        int operation = -1;
        int operationLocal = -1;
        for (int i = 0; i < arguments.length; i++) {
            if (operation < 0 && arguments[i].equals(Type.getObjectType(OPERATION))) {
                operation = i;
                operationLocal = locals;
            }
            locals += arguments[i].getSize();
        }
        method.maxLocals = Math.max(method.maxLocals, locals);
        if (MixinInjectorMetadata.condition(injector) && result.equals(Type.BOOLEAN_TYPE)) {
            method.instructions.add(new InsnNode(Opcodes.ICONST_1));
            method.instructions.add(new InsnNode(Opcodes.IRETURN));
            method.maxStack = 1;
            return;
        }
        if (redirectedOperation != null) {
            int local = firstLocal;
            int stack = 0;
            for (var argument : operands(redirectedOperation)) {
                method.instructions.add(new VarInsnNode(argument.getOpcode(Opcodes.ILOAD), local));
                local += argument.getSize();
                stack += argument.getSize();
            }
            method.instructions.add(redirectedOperation.clone(new HashMap<>()));
            method.instructions.add(new InsnNode(result.getOpcode(Opcodes.IRETURN)));
            method.maxStack = Math.max(stack, result.getSize());
            return;
        }
        if (operation >= 0) {
            // Handler arguments before Operation are the original operation arguments; later ones
            // are captured target parameters or sugar and must not be forwarded to Operation.call.
            passOperation(method.instructions, arguments, operation, operationLocal, firstLocal, result);
            method.maxStack = 7;
            return;
        }
        // Value modifiers preserve their input. Plain callbacks and accessor writes become no-ops.
        if (result.getSort() != Type.VOID) {
            if (arguments.length > 0 && arguments[0].equals(result)) {
                method.instructions.add(new VarInsnNode(result.getOpcode(Opcodes.ILOAD), firstLocal));
            } else method.instructions.add(new InsnNode(switch (result.getSort()) {
                case Type.LONG -> Opcodes.LCONST_0;
                case Type.DOUBLE -> Opcodes.DCONST_0;
                case Type.FLOAT -> Opcodes.FCONST_0;
                case Type.OBJECT, Type.ARRAY -> Opcodes.ACONST_NULL;
                default -> Opcodes.ICONST_0;
            }));
        }
        method.instructions.add(new InsnNode(result.getOpcode(Opcodes.IRETURN)));
        method.maxStack = 2;
    }

    /** Only an explicit @At target present in the baseline and a compatible handler ABI is replayed. */
    static AbstractInsnNode redirectOperation(ClassNode baseline, MethodNode handler, AnnotationNode injector) {
        if (injector == null || !injector.desc.equals(MixinInjectorMetadata.REDIRECT)) return null;
        Object value = MixinInjectorMetadata.value(injector, "at");
        if (value instanceof List<?> values && values.size() == 1) value = values.getFirst();
        if (!(value instanceof AnnotationNode at)) return null;
        String target = MixinInjectorMetadata.string(at, "target");
        if (target == null) return null;
        Object opcode = MixinInjectorMetadata.value(at, "opcode");
        AbstractInsnNode selected = null;
        for (var method : baseline.methods) for (var instruction : method.instructions) {
            String candidate;
            if (instruction instanceof MethodInsnNode call && !call.name.equals("<init>")) {
                // A super special-invoke cannot be replayed on an arbitrary handler parameter.
                if (call.getOpcode() == Opcodes.INVOKESPECIAL && !call.owner.equals(baseline.name)) continue;
                candidate = "L" + call.owner + ";" + call.name + call.desc;
            } else if (instruction instanceof FieldInsnNode field)
                candidate = "L" + field.owner + ";" + field.name + ":" + field.desc;
            else continue;
            if (!candidate.equals(target) || opcode instanceof Integer specified && specified >= 0
                    && instruction.getOpcode() != specified || !compatible(handler, instruction)) continue;
            // Repeated identical operations are equivalent; get/put or invoke-kind ambiguity is not.
            if (selected != null && selected.getOpcode() != instruction.getOpcode()) return null;
            selected = instruction;
        }
        return selected;
    }

    private static boolean compatible(MethodNode handler, AbstractInsnNode operation) {
        var operands = operands(operation);
        var parameters = Type.getArgumentTypes(handler.desc);
        if (parameters.length < operands.size()) return false;
        for (int i = 0; i < operands.size(); i++) if (!parameters[i].equals(operands.get(i))) return false;
        Type result;
        if (operation instanceof MethodInsnNode method) result = Type.getReturnType(method.desc);
        else {
            var field = (FieldInsnNode) operation;
            result = field.getOpcode() == Opcodes.GETFIELD || field.getOpcode() == Opcodes.GETSTATIC
                    ? Type.getType(field.desc) : Type.VOID_TYPE;
        }
        return result.equals(Type.getReturnType(handler.desc));
    }

    private static List<Type> operands(AbstractInsnNode operation) {
        var result = new ArrayList<Type>();
        if (operation instanceof MethodInsnNode method) {
            if (method.getOpcode() != Opcodes.INVOKESTATIC) result.add(Type.getObjectType(method.owner));
            result.addAll(List.of(Type.getArgumentTypes(method.desc)));
        } else if (operation instanceof FieldInsnNode field) {
            if (field.getOpcode() == Opcodes.GETFIELD || field.getOpcode() == Opcodes.PUTFIELD)
                result.add(Type.getObjectType(field.owner));
            if (field.getOpcode() == Opcodes.PUTFIELD || field.getOpcode() == Opcodes.PUTSTATIC)
                result.add(Type.getType(field.desc));
        }
        return result;
    }

    private static void passOperation(InsnList code, Type[] arguments, int operation, int operationLocal,
                                      int firstLocal, Type result) {
        code.add(new VarInsnNode(Opcodes.ALOAD, operationLocal));
        code.add(new LdcInsnNode(operation));
        code.add(new TypeInsnNode(Opcodes.ANEWARRAY, "java/lang/Object"));
        int local = firstLocal;
        for (int i = 0; i < operation; i++) {
            Type argument = arguments[i];
            code.add(new InsnNode(Opcodes.DUP));
            code.add(new LdcInsnNode(i));
            code.add(new VarInsnNode(argument.getOpcode(Opcodes.ILOAD), local));
            String wrapper = wrapper(argument);
            if (wrapper != null) code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, wrapper, "valueOf",
                    "(" + argument.getDescriptor() + ")L" + wrapper + ";", false));
            code.add(new InsnNode(Opcodes.AASTORE));
            local += argument.getSize();
        }
        code.add(new MethodInsnNode(Opcodes.INVOKEINTERFACE, OPERATION, "call",
                "([Ljava/lang/Object;)Ljava/lang/Object;", true));
        if (result.getSort() == Type.VOID) {
            code.add(new InsnNode(Opcodes.POP));
        } else {
            String wrapper = wrapper(result);
            if (wrapper != null) {
                code.add(new TypeInsnNode(Opcodes.CHECKCAST, wrapper));
                code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, wrapper, result.getClassName() + "Value",
                        "()" + result.getDescriptor(), false));
            } else if (!result.equals(Type.getType(Object.class))) {
                code.add(new TypeInsnNode(Opcodes.CHECKCAST, result.getInternalName()));
            }
        }
        code.add(new InsnNode(result.getOpcode(Opcodes.IRETURN)));
    }

    private static String wrapper(Type type) {
        return switch (type.getSort()) {
            case Type.BOOLEAN -> "java/lang/Boolean";
            case Type.BYTE -> "java/lang/Byte";
            case Type.CHAR -> "java/lang/Character";
            case Type.SHORT -> "java/lang/Short";
            case Type.INT -> "java/lang/Integer";
            case Type.LONG -> "java/lang/Long";
            case Type.FLOAT -> "java/lang/Float";
            case Type.DOUBLE -> "java/lang/Double";
            default -> null;
        };
    }
}
