package org.academy.hack.coremod.transform;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class DeathCallbackDispatcherTransformerTest {
    @Test
    void registersOnceInTheRuntimeBridgeAfterItsFieldsAreInitialized() throws IOException {
        var node = new ClassNode();
        new ClassReader(DeathCallbackDispatcherTransformer.NOTIFICATIONS).accept(node, 0);
        assertEquals(1, DeathCallbackDispatcherTransformer.apply(node));
        assertEquals(0, DeathCallbackDispatcherTransformer.apply(node));
        var initializer = node.methods.stream().filter(method -> method.name.equals("<clinit>")).findFirst().orElseThrow();
        var registration = (MethodInsnNode) initializer.instructions.getLast().getPrevious();
        assertEquals("registerEnhancedDispatcher", registration.name);
        assertEquals("()V", registration.desc);
    }

    @Test
    void onlyRewritesCallbacksOnTheListenerTakenFromTheLoop() throws IOException {
        var node = new ClassNode();
        var name = Type.getInternalName(DispatchLoops.class);
        byte[] bytes;
        try (var input = DispatchLoops.class.getResourceAsStream("/" + name + ".class")) {
            assertNotNull(input);
            bytes = input.readAllBytes();
        }
        var targets = new HashSet<String>();
        DeathCallbackDispatcherTransformer.indexTarget(bytes, new String(bytes, StandardCharsets.ISO_8859_1), targets);
        assertEquals(Set.of(name), targets);
        new ClassReader(bytes).accept(node, 0);
        assertEquals(1, DeathCallbackDispatcherTransformer.apply(node));
        var guards = node.methods.stream().filter(method -> {
            for (var instruction : method.instructions) {
                if (instruction instanceof MethodInsnNode call && call.name.equals("stopDispatch")) return true;
            }
            return false;
        }).map(method -> method.name).toList();
        assertEquals(List.of("notifyListeners"), guards);
    }

    private interface Callback {
        boolean accept(LivingEntity target, DamageSource source);
    }

    private static final class DispatchLoops {
        static boolean notifyListeners(List<Callback> listeners, LivingEntity target, DamageSource source) {
            for (var listener : listeners) {
                if (!listener.accept(target, source)) return false;
            }
            return true;
        }

        static boolean queryGate(List<Callback> listeners, Callback gate, LivingEntity target, DamageSource source) {
            for (var ignoredListener : listeners) {
                if (!gate.accept(target, source)) return false;
            }
            return true;
        }
    }
}
