package org.academy.mixin.plugin;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TemporalMixinCallbacksTest {
    private static final String CALLBACK = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;";

    @Test
    void onlyForeignCallbacksReceiveTheCorrectEntityOnce() {
        for (var name : List.of("tickNonPassenger", "tickPassenger")) {
            var method = boundary(name, "academy$temporalTickFallback", "Lnet/minecraft/world/entity/Entity;");
            assertEquals(4, method.instructions.size());
            var entity = assertInstanceOf(VarInsnNode.class, method.instructions.get(1));
            assertEquals(name.equals("tickPassenger") ? 2 : 1, entity.var);
            assertEquals("academy$temporalTickFallback",
                    assertInstanceOf(MethodInsnNode.class, method.instructions.get(2)).name);
        }
    }

    @Test
    void wrappedAndOrdinaryInputCallbacksAreBoundWithoutAnEntity() {
        for (var name : List.of("keyPress$mixinextras$wrapped", "onButton", "onScroll", "turnPlayer",
                "handleKey", "handleMouseButton", "handleMouseScroll")) {
            var method = boundary(name, "academy$temporalInputFallback", "");
            assertEquals(3, method.instructions.size());
            assertEquals("academy$temporalInputFallback",
                    assertInstanceOf(MethodInsnNode.class, method.instructions.get(1)).name);
        }
        assertEquals(2, boundary("unrelated", "academy$temporalInputFallback", "").instructions.size());
    }

    private static MethodNode boundary(String name, String guard, String entity) {
        var target = new ClassNode();
        target.name = "fixture/Level";
        target.methods.add(new MethodNode(Opcodes.ACC_STATIC, guard, "(" + CALLBACK + entity + ")" + CALLBACK, null, null));
        var method = new MethodNode(0, name, "()V", null, null);
        target.methods.add(method);
        for (var mixin : List.of("org.academy.mixin.common.Own", "other.Mod")) {
            var handler = new MethodNode(0, "handler" + target.methods.size(), "(" + CALLBACK + ")V", null, null);
            var merged = new AnnotationNode("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;");
            merged.visit("mixin", mixin);
            handler.visibleAnnotations = List.of(merged);
            target.methods.add(handler);
            method.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, target.name, handler.name, handler.desc));
        }
        MixinPlugin.bindTemporalCallbacks(target);
        MixinPlugin.bindTemporalCallbacks(target);
        return method;
    }
}
