package org.academy.internal.coremod.transform;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DeathCallbackDispatcherTransformerTest {
    @Test
    void onlyRewritesCallbacksOnTheListenerTakenFromTheLoop() throws IOException {
        var node = new ClassNode();
        var name = Type.getInternalName(DispatchLoops.class);
        try (var bytes = DispatchLoops.class.getResourceAsStream("/" + name + ".class")) {
            new ClassReader(bytes).accept(node, 0);
        }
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
            for (var listener : listeners) {
                if (!gate.accept(target, source)) return false;
            }
            return true;
        }
    }
}
