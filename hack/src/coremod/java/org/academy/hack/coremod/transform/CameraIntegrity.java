package org.academy.hack.coremod.transform;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

import java.util.HashMap;
import java.util.Set;

final class CameraIntegrity {
    private static final String CAMERA = "net/minecraft/client/Camera";
    private static final String GAME_RENDERER = "net/minecraft/client/renderer/GameRenderer";
    private static final String DISPATCHER = "net/minecraft/client/renderer/entity/EntityRenderDispatcher";
    private static final String EXTRACTOR = "net/minecraft/client/renderer/extract/LevelExtractor";
    private static final String ENTITY = "Lnet/minecraft/world/entity/Entity;";
    private static final String STATE = "Lnet/minecraft/client/renderer/entity/state/EntityRenderState;";
    private static final String RENDERER = "net/minecraft/client/renderer/entity/EntityRenderer";
    private static final String PREFIX = "academy$baseline$";
    private static final Set<String> METHODS = Set.of(
            "update", "extractRenderState", "getCameraEntityPartialTicks", "getMaxZoom",
            "setPosition", "setRotation", "move", "setEntity", "isDetached",
            "position", "blockPosition", "rotation", "entity", "xRot", "yRot", "getRoll",
            "getViewRotationMatrix", "prepareCullFrustum");

    private CameraIntegrity() {
    }

    static boolean targets(String owner) {
        return owner.equals(CAMERA) || owner.equals(GAME_RENDERER) || owner.equals(DISPATCHER) || owner.equals(EXTRACTOR);
    }

    static int install(ClassNode baseline, ClassNode owner) {
        int count = 0;
        if (owner.name.equals(GAME_RENDERER) || owner.name.equals(EXTRACTOR)) {
            count = protectRedirects(baseline, owner);
            if (owner.name.equals(GAME_RENDERER)) return count;
        }
        var methods = new HashMap<String, MethodNode>();
        for (var method : owner.methods) methods.put(method.name + method.desc, method);
        boolean camera = owner.name.equals(CAMERA);
        if (camera && !methods.containsKey("academy$alignProtected(F)V")) return 0;
        if (owner.name.equals(DISPATCHER) && !methods.containsKey("academy$renderLocal(L" + RENDERER + ";" + ENTITY + ")" + STATE))
            return 0;
        for (var original : baseline.methods) {
            if ((original.access & Opcodes.ACC_STATIC) != 0) continue;
            if (camera ? !METHODS.contains(original.name)
                    : !original.name.equals("extractEntity") || !original.desc.equals("(" + ENTITY + "F)" + STATE))
                continue;
            var target = methods.get(original.name + original.desc);
            if (target == null || methods.containsKey(PREFIX + original.name + original.desc)) continue;
            var clean = VectorMixinIntegrity.copy(original, PREFIX + original.name);
            clean.access = Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC;
            if (original.name.equals("update")) align(clean);
            if (original.name.equals("extractRenderState")) finishExtraction(clean);
            if (original.name.equals("getCameraEntityPartialTicks")) samplePhase(clean);
            if (owner.name.equals(DISPATCHER)) renderPlayer(clean);
            owner.methods.add(clean);
            route(target, new MethodInsnNode(Opcodes.INVOKESPECIAL, owner.name, clean.name, clean.desc, false), 0);
            count++;
        }
        return count;
    }

    private static void renderPlayer(MethodNode method) {
        for (var node : method.instructions) {
            if (node instanceof MethodInsnNode call && call.owner.equals(RENDERER)
                    && call.name.equals("createRenderState") && call.desc.equals("(" + ENTITY + "F)" + STATE)) {
                method.instructions.insertBefore(call, new InsnNode(Opcodes.POP));
                method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, DISPATCHER,
                        "academy$renderLocal", "(L" + RENDERER + ";" + ENTITY + ")" + STATE, false));
                return;
            }
        }
        throw new IllegalStateException("Missing entity render extraction in " + method.desc);
    }

    private static int protectRedirects(ClassNode baseline, ClassNode owner) {
        var metadata = new MixinInjectorMetadata();
        int count = 0;
        for (var handler : owner.methods) {
            if (!handler.desc.startsWith("(L" + CAMERA + ";") && !handler.desc.startsWith("(L" + EXTRACTOR + ";" + ENTITY))
                continue;
            if (handler.instructions.getFirst() instanceof VarInsnNode first
                    && first.getNext() instanceof MethodInsnNode guard && guard.owner.equals(TemporalInputTransformer.RUNTIME))
                continue;
            var injector = metadata.find(owner, handler);
            if (injector == null || !injector.desc.equals(MixinInjectorMetadata.REDIRECT)) continue;
            var operation = VectorMixinNeutralizer.redirectOperation(baseline, handler, injector);
            if (!(operation instanceof MethodInsnNode call) || call.getOpcode() == Opcodes.INVOKESTATIC) continue;
            boolean camera = call.owner.equals(CAMERA) && (call.name.equals("update") || call.name.equals("extractRenderState"));
            boolean player = call.owner.equals(EXTRACTOR) && call.name.equals("extractEntity");
            if (!camera && !player) continue;
            route(handler, (MethodInsnNode) call.clone(new HashMap<>()), (handler.access & Opcodes.ACC_STATIC) == 0 ? 1 : 0);
            count++;
        }
        return count;
    }

    private static void route(MethodNode target, MethodInsnNode call, int receiver) {
        var normal = new LabelNode();
        var code = new InsnList();
        boolean camera = call.owner.equals(CAMERA);
        code.add(new VarInsnNode(Opcodes.ALOAD, camera ? receiver : receiver + 1));
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, TemporalInputTransformer.RUNTIME,
                camera ? "protectsCamera" : "protectsLocalRender", camera ? "(L" + CAMERA + ";)Z" : "(" + ENTITY + ")Z", false));
        code.add(new JumpInsnNode(Opcodes.IFEQ, normal));
        code.add(new VarInsnNode(Opcodes.ALOAD, receiver));
        int local = receiver + 1;
        for (var argument : Type.getArgumentTypes(call.desc)) {
            code.add(new VarInsnNode(argument.getOpcode(Opcodes.ILOAD), local));
            local += argument.getSize();
        }
        code.add(call);
        code.add(new InsnNode(Type.getReturnType(call.desc).getOpcode(Opcodes.IRETURN)));
        code.add(normal);
        target.instructions.insert(code);
    }

    private static void align(MethodNode update) {
        for (var node : update.instructions) {
            if (node instanceof MethodInsnNode call && call.owner.equals(CAMERA)
                    && call.name.equals("alignWithEntity") && call.desc.equals("(F)V")) {
                call.name = "academy$alignProtected";
                call.setOpcode(Opcodes.INVOKESPECIAL);
                return;
            }
        }
        throw new IllegalStateException("Missing camera alignment in " + update.desc);
    }

    private static void finishExtraction(MethodNode method) {
        for (var node : method.instructions.toArray()) {
            if (node.getOpcode() != Opcodes.RETURN) continue;
            var code = new InsnList();
            code.add(new VarInsnNode(Opcodes.ALOAD, 0));
            code.add(new VarInsnNode(Opcodes.ALOAD, 1));
            code.add(new VarInsnNode(Type.getArgumentTypes(method.desc)[1].getOpcode(Opcodes.ILOAD), 2));
            code.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, CAMERA, "academy$finishProtected", method.desc, false));
            method.instructions.insertBefore(node, code);
        }
    }

    private static void samplePhase(MethodNode method) {
        for (var node : method.instructions.toArray()) {
            if (node.getOpcode() != Opcodes.FRETURN) continue;
            var code = new InsnList();
            code.add(new VarInsnNode(Opcodes.ALOAD, 0));
            code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, TemporalInputTransformer.RUNTIME,
                    "cameraPhase", "(FL" + CAMERA + ";)F", false));
            method.instructions.insertBefore(node, code);
        }
    }
}
