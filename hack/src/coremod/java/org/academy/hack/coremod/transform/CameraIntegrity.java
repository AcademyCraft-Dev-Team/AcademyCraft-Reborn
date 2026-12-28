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
    private static final String LEVEL_RENDERER = "net/minecraft/client/renderer/LevelRenderer";
    private static final String ENTITY = "Lnet/minecraft/world/entity/Entity;";
    private static final String RENDERER = "net/minecraft/client/renderer/entity/EntityRenderer";
    private static final String PREFIX = "academy$baseline$";
    private static final Set<String> METHODS = Set.of(
            "setup", "tick", "getMaxZoom", "setPosition", "setRotation", "move", "isDetached",
            "getPosition", "getBlockPosition", "rotation", "getEntity", "getXRot", "getYRot", "getRoll",
            "getLookVector", "getUpVector", "getLeftVector", "getPartialTickTime");

    private CameraIntegrity() {}

    static boolean targets(String owner) {
        return owner.equals(CAMERA) || owner.equals(GAME_RENDERER) || owner.equals(DISPATCHER) || owner.equals(LEVEL_RENDERER);
    }

    static int install(ClassNode baseline, ClassNode owner) {
        if (!owner.name.equals(CAMERA)) return protectRedirects(baseline, owner);
        int count = 0;
        var methods = new HashMap<String, MethodNode>();
        for (var method : owner.methods) methods.put(method.name + method.desc, method);
        if (!methods.containsKey("academy$alignProtected(F)V")) return 0;
        for (var original : baseline.methods) {
            if ((original.access & Opcodes.ACC_STATIC) != 0 || !METHODS.contains(original.name)) continue;
            var target = methods.get(original.name + original.desc);
            if (target == null || methods.containsKey(PREFIX + original.name + original.desc)) continue;
            var clean = VectorMixinIntegrity.copy(original, PREFIX + original.name);
            clean.access = Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC;
            if (original.name.equals("setup")) align(clean);
            owner.methods.add(clean);
            route(target, new MethodInsnNode(Opcodes.INVOKESPECIAL, owner.name, clean.name, clean.desc, false), 0);
            count++;
        }
        return count;
    }

    private static int protectRedirects(ClassNode baseline, ClassNode owner) {
        var metadata = new MixinInjectorMetadata();
        int count = 0;
        for (var handler : owner.methods) {
            if (!handler.desc.startsWith("(L" + CAMERA + ";")
                    && !handler.desc.startsWith("(L" + LEVEL_RENDERER + ";" + ENTITY)
                    && !handler.desc.startsWith("(L" + DISPATCHER + ";" + ENTITY)
                    && !handler.desc.startsWith("(L" + RENDERER + ";" + ENTITY)) continue;
            if (handler.instructions.getFirst() instanceof VarInsnNode first
                    && first.getNext() instanceof MethodInsnNode guard && guard.owner.equals(TemporalInputTransformer.RUNTIME)) continue;
            var injector = metadata.find(owner, handler);
            if (injector == null || !injector.desc.equals(MixinInjectorMetadata.REDIRECT)) continue;
            var operation = VectorMixinNeutralizer.redirectOperation(baseline, handler, injector);
            if (!(operation instanceof MethodInsnNode call) || call.getOpcode() == Opcodes.INVOKESTATIC) continue;
            boolean camera = call.owner.equals(CAMERA) && (call.name.equals("setup") || call.name.equals("tick"));
            boolean player = call.owner.equals(LEVEL_RENDERER) && call.name.equals("renderEntity")
                    || (call.owner.equals(DISPATCHER) || call.owner.equals(RENDERER)) && call.name.equals("render");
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
        String guard = camera ? "protectsCamera" : "protectsLocalRender";
        if (call.name.equals(PREFIX + "setup")) guard = "useProtectedCameraSetup";
        code.add(new VarInsnNode(Opcodes.ALOAD, camera ? receiver : receiver + 1));
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, TemporalInputTransformer.RUNTIME,
                guard, camera ? "(L" + CAMERA + ";)Z" : "(" + ENTITY + ")Z", false));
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

    private static void align(MethodNode setup) {
        int phase = (Type.getArgumentsAndReturnSizes(setup.desc) >> 2) - 1;
        for (var node : setup.instructions.toArray()) {
            if (node.getOpcode() != Opcodes.RETURN) continue;
            var code = new InsnList();
            code.add(new VarInsnNode(Opcodes.ALOAD, 0));
            code.add(new VarInsnNode(Opcodes.FLOAD, phase));
            code.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, CAMERA, "academy$alignProtected", "(F)V", false));
            setup.instructions.insertBefore(node, code);
        }
    }
}
