package org.academy.hack.coremod.transform;

import org.jspecify.annotations.Nullable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

import java.util.Set;

import static org.objectweb.asm.Opcodes.*;

final class DeathCallbackDispatcherTransformer {
    static final String NOTIFICATIONS = "org/academy/internal/server/entity/CommittedDeathNotifications";
    private static final String ENTITY = "Lnet/minecraft/world/entity/Entity;";
    private static final String LIVING_ENTITY = "Lnet/minecraft/world/entity/LivingEntity;";
    private static final String DAMAGE_SOURCE = "Lnet/minecraft/world/damagesource/DamageSource;";
    private static final String CALLBACK_METHOD = "Ljava/lang/reflect/Method;";
    private static final String ARGUMENTS = "[Ljava/lang/Object;";

    private DeathCallbackDispatcherTransformer() {
    }

    static void indexTarget(byte[] bytes, String constants, Set<String> targets) {
        if (!constants.contains("java/util/Iterator")
                || !(constants.contains(DAMAGE_SOURCE)
                || constants.contains(CALLBACK_METHOD) && constants.contains(ARGUMENTS))) return;
        var node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (inspect(node, false) != 0) targets.add(node.name);
    }

    static int apply(ClassNode node) {
        if (node.name.equals(NOTIFICATIONS)) {
            for (var method : node.methods) {
                if (!method.name.equals("<clinit>")) continue;
                for (var instruction : method.instructions) {
                    if (instruction.getOpcode() != RETURN) continue;
                    if (previousCode(instruction) instanceof MethodInsnNode call
                            && call.owner.equals(NOTIFICATIONS) && call.name.equals("registerEnhancedDispatcher"))
                        return 0;
                    method.instructions.insertBefore(instruction, new MethodInsnNode(INVOKESTATIC, NOTIFICATIONS,
                            "registerEnhancedDispatcher", "()V", false));
                    return 1;
                }
            }
            return 0;
        }
        return inspect(node, true);
    }

    private static int inspect(ClassNode node, boolean rewrite) {
        int changes = 0;
        for (var method : node.methods) {
            var payload = Payload.from(method);
            if (payload == null || method.instructions.size() == 0) continue;
            for (var instruction : method.instructions.toArray()) {
                if (!(instruction instanceof JumpInsnNode branch)) continue;
                var stopOnTrue = stopOnTrue(method, branch, payload);
                if (stopOnTrue == null) continue;
                if (rewrite) method.instructions.insertBefore(branch, payload.guard(stopOnTrue));
                changes++;
            }
        }
        return changes;
    }

    private static @Nullable Boolean stopOnTrue(MethodNode method, JumpInsnNode branch, Payload payload) {
        int opcode = branch.getOpcode();
        if (opcode != IFEQ && opcode != IFNE) return null;
        var taken = codeAtOrAfter(branch.label);
        var fallThrough = nextCode(branch);
        boolean stopWhenTaken = fallThrough instanceof JumpInsnNode jump && jump.getOpcode() == GOTO;
        var continuing = stopWhenTaken ? fallThrough : taken;
        var stopping = stopWhenTaken ? taken : fallThrough;
        if (!(continuing instanceof JumpInsnNode loop) || loop.getOpcode() != GOTO
                || method.instructions.indexOf(loop.label) >= method.instructions.indexOf(branch)) return null;

        var resultTest = previousCode(branch);
        if (!(resultTest instanceof MethodInsnNode resultCall)) return null;
        var callback = resultCall;
        String decisionType = "Z";
        int stopValue;
        if (isInstanceCall(resultCall) && resultCall.desc.equals("()Z")
                && previousCode(resultCall) instanceof VarInsnNode load && load.getOpcode() == ALOAD
                && previousCode(load) instanceof VarInsnNode store && store.getOpcode() == ASTORE
                && store.var == load.var) {
            if (!loads(stopping, load.var) || opcode(nextCode(stopping)) != ARETURN) return null;
            var result = previousCode(store);
            if (result instanceof TypeInsnNode cast && cast.getOpcode() == CHECKCAST) result = previousCode(cast);
            if (result instanceof MethodInsnNode check && check.getOpcode() == INVOKESTATIC
                    && check.owner.equals("java/util/Objects") && check.name.equals("requireNonNull")
                    && check.desc.equals("(Ljava/lang/Object;)Ljava/lang/Object;")) result = previousCode(check);
            if (!(result instanceof MethodInsnNode call)) return null;
            callback = call;
            decisionType = "L" + resultCall.owner + ";";
            stopValue = -1;
        } else {
            if (stopping == null || (stopping.getOpcode() != ICONST_0 && stopping.getOpcode() != ICONST_1)
                    || opcode(nextCode(stopping)) != IRETURN) return null;
            stopValue = stopping.getOpcode();
        }
        int listener = payload.listenerSlot(callback, decisionType);
        if (listener < 0 || method.instructions.indexOf(loop.label) >= method.instructions.indexOf(callback)
                || !hasExhaustionExit(method, loop, callback, listener, decisionType, stopValue)) {
            return null;
        }
        return (opcode == IFNE) == stopWhenTaken;
    }

    private static boolean hasExhaustionExit(MethodNode method, JumpInsnNode backEdge, MethodInsnNode callback,
                                             int listener, String decisionType, int stopValue) {
        int loopIterator = -1;
        for (AbstractInsnNode instruction = backEdge.label; instruction != null && instruction != callback;
             instruction = instruction.getNext()) {
            if (!(instruction instanceof MethodInsnNode iterator) || iterator.getOpcode() != INVOKEINTERFACE
                    || !iterator.owner.equals("java/util/Iterator")
                    || !(previousCode(iterator) instanceof VarInsnNode receiver) || receiver.getOpcode() != ALOAD)
                continue;
            if (receiver.var == loopIterator && iterator.name.equals("next") && iterator.desc.equals("()Ljava/lang/Object;")) {
                var element = nextCode(iterator);
                if (opcode(element) == CHECKCAST) element = nextCode(element);
                if (element instanceof VarInsnNode store && store.getOpcode() == ASTORE && store.var == listener) {
                    return true;
                }
            }
            if (iterator.name.equals("hasNext") && iterator.desc.equals("()Z")
                    && nextCode(iterator) instanceof JumpInsnNode end && end.getOpcode() == IFEQ
                    && method.instructions.indexOf(end.label) > method.instructions.indexOf(backEdge)) {
                var value = codeAtOrAfter(end.label);
                int returnOpcode = opcode(nextCode(value));
                boolean exhaustion;
                if (stopValue >= 0) {
                    int continuingValue = stopValue == ICONST_0 ? ICONST_1 : ICONST_0;
                    exhaustion = returnOpcode == IRETURN && opcode(value) == continuingValue;
                } else {
                    exhaustion = returnOpcode == ARETURN
                            && (value instanceof FieldInsnNode field && field.getOpcode() == GETSTATIC && field.desc.equals(decisionType)
                            || value instanceof MethodInsnNode factory && factory.getOpcode() == INVOKESTATIC
                            && factory.desc.equals("()" + decisionType));
                }
                if (exhaustion) loopIterator = receiver.var;
            }
        }
        return false;
    }

    private static boolean isInstanceCall(MethodInsnNode call) {
        return call.getOpcode() == INVOKEVIRTUAL || call.getOpcode() == INVOKEINTERFACE;
    }

    private static @Nullable AbstractInsnNode nextCode(@Nullable AbstractInsnNode node) {
        return node == null ? null : codeAtOrAfter(node.getNext());
    }

    private static @Nullable AbstractInsnNode codeAtOrAfter(AbstractInsnNode node) {
        while (node != null && node.getOpcode() < 0) node = node.getNext();
        return node;
    }

    private static @Nullable AbstractInsnNode previousCode(@Nullable AbstractInsnNode node) {
        if (node == null) return null;
        var previous = node.getPrevious();
        while (previous != null && previous.getOpcode() < 0) previous = previous.getPrevious();
        return previous;
    }

    private static boolean loads(@Nullable AbstractInsnNode node, int slot) {
        return node instanceof VarInsnNode load && load.getOpcode() == ALOAD && load.var == slot;
    }

    private static int opcode(@Nullable AbstractInsnNode node) {
        return node == null ? -1 : node.getOpcode();
    }

    private record Payload(int first, int second, boolean reflective) {
        static @Nullable Payload from(MethodNode method) {
            int entity = -1, source = -1, callback = -1, arguments = -1;
            int slot = (method.access & ACC_STATIC) == 0 ? 1 : 0;
            for (var type : Type.getArgumentTypes(method.desc)) {
                switch (type.getDescriptor()) {
                    case ENTITY, LIVING_ENTITY -> entity = slot;
                    case DAMAGE_SOURCE -> source = slot;
                    case CALLBACK_METHOD -> callback = slot;
                    case ARGUMENTS -> arguments = slot;
                    default -> {
                    }
                }
                slot += type.getSize();
            }
            if (entity >= 0 && source >= 0) return new Payload(entity, source, false);
            if (callback >= 0 && arguments >= 0) return new Payload(callback, arguments, true);
            return null;
        }

        private static boolean isEntity(String descriptor) {
            return descriptor.equals(ENTITY) || descriptor.equals(LIVING_ENTITY);
        }

        private static void invert(InsnList instructions) {
            instructions.add(new InsnNode(ICONST_1));
            instructions.add(new InsnNode(IXOR));
        }

        int listenerSlot(MethodInsnNode call, String decisionType) {
            var last = previousCode(call);
            var beforeLast = previousCode(last);
            if (!(previousCode(beforeLast) instanceof VarInsnNode listener) || listener.getOpcode() != ALOAD) return -1;
            if (reflective) {
                return call.getOpcode() == INVOKESTATIC
                        && call.desc.equals("(Ljava/lang/Object;" + CALLBACK_METHOD + ARGUMENTS + ")Ljava/lang/Object;")
                        && loads(beforeLast, first) && loads(last, second) ? listener.var : -1;
            }
            if (!isInstanceCall(call) || !Type.getReturnType(call.desc).getDescriptor().equals(decisionType)) return -1;
            var types = Type.getArgumentTypes(call.desc);
            if (types.length != 2) return -1;
            var left = types[0].getDescriptor();
            var right = types[1].getDescriptor();
            if (isEntity(left) && right.equals(DAMAGE_SOURCE)
                    && loads(beforeLast, first) && loads(last, second)) return listener.var;
            if (isEntity(right) && left.equals(DAMAGE_SOURCE)
                    && loads(beforeLast, second) && loads(last, first)) return listener.var;
            return -1;
        }

        InsnList guard(boolean stopOnTrue) {
            var instructions = new InsnList();
            if (!stopOnTrue) invert(instructions);
            if (!reflective) instructions.add(new VarInsnNode(ALOAD, first));
            instructions.add(new VarInsnNode(ALOAD, second));
            instructions.add(new MethodInsnNode(INVOKESTATIC, NOTIFICATIONS, "stopDispatch",
                    reflective ? "(Z" + ARGUMENTS + ")Z" : "(Z" + ENTITY + DAMAGE_SOURCE + ")Z", false));
            if (!stopOnTrue) invert(instructions);
            return instructions;
        }
    }
}
