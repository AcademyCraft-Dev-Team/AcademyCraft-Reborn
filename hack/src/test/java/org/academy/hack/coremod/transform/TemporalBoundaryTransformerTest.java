package org.academy.hack.coremod.transform;

import org.academy.internal.server.time.TemporalBoundaryProtection;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

public class TemporalBoundaryTransformerTest {
    public static boolean immune;

    private static void assertMissingSource(ClassNode node, MethodNode method) {
        assertEquals(0, TemporalBoundaryTransformer.rewrite(node, m -> true, "Guard", "protect", -1,
                source -> fail("Unexpected source: " + source)));
        assertTrue(MixinInjectorMetadata.mergedSource(method).isEmpty());
    }

    public static CallbackInfo protect(CallbackInfo original) {
        return Objects.requireNonNull(TemporalBoundaryProtection.protectCallback(original, immune));
    }

    @Test
    void incompleteMergedMetadataDoesNotIdentifyAForeignHandler() {
        var node = new ClassNode();
        var method = new MethodNode(Opcodes.ACC_PUBLIC, "handler", "()V", null, null);
        node.methods.add(method);
        var merged = new AnnotationNode("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;");
        method.visibleAnnotations = List.of(merged);
        assertMissingSource(node, method);
        merged.values = List.of("mixin");
        assertMissingSource(node, method);
    }

    @Test
    void externalCancellationCannotStopProtectedBodyButOwnCancellationAndUnprotectedTicksRemain() throws Throwable {
        var node = new ClassNode();
        try (var input = Objects.requireNonNull(Sample.class.getResourceAsStream("TemporalBoundaryTransformerTest$Sample.class"))) {
            new ClassReader(input).accept(node, 0);
        }
        for (var method : node.methods) {
            if (!method.name.equals("unknownAddonHook") && !method.name.equals("ownHook")) continue;
            var annotation = new AnnotationNode("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;");
            annotation.values = new ArrayList<>(List.of("mixin",
                    method.name.equals("ownHook") ? "org.academy.mixin.Own" : "arbitrary.fixture.Unknown"));
            if (method.visibleAnnotations == null) method.visibleAnnotations = new ArrayList<>();
            method.visibleAnnotations.add(annotation);
        }
        var guard = getClass().getName().replace('.', '/');
        assertEquals(1, TemporalBoundaryTransformer.rewrite(node, m -> m.name.equals("boundary"), guard, "protect", -1,
                "org.academy.mixin.Own"::equals));
        assertEquals(0, TemporalBoundaryTransformer.rewrite(node, m -> m.name.equals("boundary"), guard, "protect", -1,
                "org.academy.mixin.Own"::equals));
        var writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        var type = MethodHandles.lookup().defineHiddenClass(writer.toByteArray(), true).lookupClass();
        var sample = type.getConstructor().newInstance();
        var boundary = type.getMethod("boundary", boolean.class);
        immune = false;
        assertEquals(1, boundary.invoke(sample, false));
        immune = true;
        assertEquals(101, boundary.invoke(sample, false));
        assertEquals(0, boundary.invoke(sample, true));
        assertEquals(1, type.getMethod("unrelated").invoke(sample));
    }

    @Test
    void callbackIsolationDoesNotLeakCancelledStateToLaterOwnedHooks() {
        var original = new CallbackInfo("tick", true);
        var proxy = TemporalBoundaryProtection.protectCallback(original, true);
        assertNotNull(proxy);
        proxy.cancel();
        assertFalse(proxy.isCancelled());
        assertFalse(original.isCancelled());
        assertSame(original, TemporalBoundaryProtection.protectCallback(original, false));
        original.cancel();
        assertTrue(original.isCancelled());
    }

    @Test
    void existingMixinGuardIsUpgradedInPlaceInsteadOfWrappingTwice() {
        var node = new ClassNode();
        node.name = "net/minecraft/client/KeyboardHandler";
        var callback = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;";
        var method = new MethodNode(0, "keyPress$mixinextras$wrapped", "()V", null, null);
        var handler = new MethodNode(0, "foreign", "(" + callback + ")V", null, null);
        var merged = new AnnotationNode("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;");
        merged.visit("mixin", "fixture.Foreign");
        handler.visibleAnnotations = List.of(merged);
        node.methods.add(method);
        node.methods.add(handler);
        var guard = new MethodInsnNode(Opcodes.INVOKESTATIC, node.name, "academy$temporalInputFallback",
                "(" + callback + ")" + callback);
        method.instructions.add(guard);
        method.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, node.name, handler.name, handler.desc));
        for (int i = 0; i < 2; i++) {
            TemporalBoundaryTransformer.rewrite(node, candidate -> candidate == method,
                    TemporalInputTransformer.RUNTIME, "protectInputCallback", -1, ignored -> false);
        }
        assertEquals(2, method.instructions.size());
        assertEquals(TemporalInputTransformer.RUNTIME, guard.owner);
        assertEquals("protectInputCallback", guard.name);
    }

    public static class Sample {
        private int count;

        public Sample() {
        }

        public int boundary(boolean ownedCancellation) {
            count = 0;
            var ci = new CallbackInfo("boundary", true);
            ownHook(ownedCancellation, ci);
            if (ci.isCancelled()) return count;
            unknownAddonHook(ci);
            if (ci.isCancelled()) return count;
            count += 100;
            return count;
        }

        public int unrelated() {
            count = 0;
            var ci = new CallbackInfo("unrelated", true);
            unknownAddonHook(ci);
            if (ci.isCancelled()) return count;
            return count + 100;
        }

        private void ownHook(boolean cancel, CallbackInfo ci) {
            if (cancel) ci.cancel();
        }

        private void unknownAddonHook(CallbackInfo ci) {
            count++;
            ci.cancel();
        }
    }
}
