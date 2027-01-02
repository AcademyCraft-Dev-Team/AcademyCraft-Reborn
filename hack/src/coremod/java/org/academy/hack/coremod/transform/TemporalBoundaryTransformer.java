package org.academy.hack.coremod.transform;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

public final class TemporalBoundaryTransformer {
    private static final String CALLBACK = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;";
    private static final String ENTITY = "Lnet/minecraft/world/entity/Entity;";
    private static final String SERVER = "org/academy/internal/server/time/TemporalBoundaryProtection";
    private static final String CLIENT = "org/academy/internal/client/time/TemporalClientRuntime";
    private static final Map<String, Set<String>> INPUT_BOUNDARIES = Map.of(
            "net/minecraft/client/KeyboardHandler", Set.of("keyPress"),
            "net/minecraft/client/MouseHandler", Set.of("onButton", "onScroll", "turnPlayer"),
            "org/academy/api/client/input/InputSystem", Set.of("handleKey", "handleMouseButton", "handleMouseScroll")
    );

    private TemporalBoundaryTransformer() {
    }

    public static void apply(ClassNode owner) {
        switch (owner.name) {
            case SERVER -> RuntimeHookActivation.install(owner, "markBoundaryHookActive");
            case "net/minecraft/server/level/ServerLevel" -> {
                rewrite(owner, method -> method.name.equals("tickNonPassenger"), SERVER, "protectTickCallback", 1);
                rewrite(owner, method -> method.name.equals("tickPassenger"), SERVER, "protectTickCallback", 2);
            }
            case "net/minecraft/client/multiplayer/ClientLevel" -> {
                rewrite(owner, method -> method.name.equals("tickNonPassenger"), CLIENT, "protectTickCallback", 1);
                rewrite(owner, method -> method.name.equals("tickPassenger"), CLIENT, "protectTickCallback", 2);
            }
            default -> {
                var boundaries = INPUT_BOUNDARIES.get(owner.name);
                if (boundaries != null) {
                    rewrite(owner, method -> boundaries.contains(method.name)
                                    || boundaries.stream().anyMatch(name -> method.name.startsWith(name + "$mixinextras$")),
                            CLIENT, "protectInputCallback", -1);
                }
            }
        }
    }

    static void rewrite(ClassNode owner, Predicate<MethodNode> boundary, String guardOwner,
                        String guardMethod, int entityLocal) {
        rewrite(owner, boundary, guardOwner, guardMethod, entityLocal, MixinArtifactAuthority::isAuthorized);
    }

    static int rewrite(ClassNode owner, Predicate<MethodNode> boundary, String guardOwner,
                       String guardMethod, int entityLocal, Predicate<String> authorized) {
        var foreignHandlers = new HashSet<String>();
        for (var method : owner.methods) {
            if (method.visibleAnnotations == null) continue;
            for (var annotation : method.visibleAnnotations) {
                if (!annotation.desc.equals("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;")) continue;
                var source = MixinInjectorMetadata.string(annotation, "mixin");
                if (source != null && !authorized.test(source)) foreignHandlers.add(method.name + method.desc);
            }
        }
        int changed = 0;
        for (var method : owner.methods) {
            if (!boundary.test(method)) continue;
            for (var instruction : method.instructions.toArray()) {
                if (!(instruction instanceof MethodInsnNode call) || !call.owner.equals(owner.name)
                        || !call.desc.endsWith(CALLBACK + ")V")
                        || !foreignHandlers.contains(call.name + call.desc)) continue;
                if (call.getPrevious() instanceof MethodInsnNode previous
                        && previous.owner.equals(guardOwner) && previous.name.equals(guardMethod)) continue;
                if (call.getPrevious() instanceof MethodInsnNode fallback && fallback.owner.equals(owner.name)
                        && fallback.name.equals(entityLocal < 0 ? "academy$temporalInputFallback" : "academy$temporalTickFallback")) {
                    fallback.owner = guardOwner;
                    fallback.name = guardMethod;
                    changed++;
                    continue;
                }
                var protection = new InsnList();
                if (entityLocal >= 0) protection.add(new VarInsnNode(Opcodes.ALOAD, entityLocal));
                protection.add(new MethodInsnNode(Opcodes.INVOKESTATIC, guardOwner, guardMethod,
                        "(" + CALLBACK + (entityLocal >= 0 ? ENTITY : "") + ")" + CALLBACK, false));
                method.instructions.insertBefore(call, protection);
                method.maxStack += entityLocal >= 0 ? 1 : 0;
                changed++;
            }
        }
        return changed;
    }
}
