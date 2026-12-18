package org.academy.internal.common.world.entity.misaka.protection;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

class MisakaProtectionRuntimeTest {
    @Test
    void standaloneGuardsEnforceFiniteFloors() {
        assertTrue(MisakaProtectionRuntime.fallback());
        for (var floor : new float[]{1, 20}) {
            for (var raw : new float[]{Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY, -100, 0, .5f, 1, 19, 20, 80}) {
                assertEquals(Float.isFinite(raw) ? Math.max(raw, floor) : floor, MisakaProtectionRuntime.floor(raw, floor));
            }
        }
    }

    @Test
    void onlyRedundantGuardsAreConditional() throws IOException {
        assertEquals(3, calls("Protection", "fallback"));
        assertEquals(1, calls("DimensionExit", "fallback"));
        assertEquals(4, calls("LifecycleEntity", "fallback"));
        assertEquals(4, calls("VitalWrites", "fallback"));
        assertEquals(3, calls("VitalWrites", "vanillaWrite"));
    }

    private static int calls(String mixin, String name) throws IOException {
        var node = new ClassNode();
        try (var input = MisakaProtectionRuntimeTest.class.getResourceAsStream("/org/academy/mixin/common/MixinMisaka" + mixin + ".class")) {
            assertNotNull(input);
            new ClassReader(input).accept(node, ClassReader.SKIP_FRAMES);
        }
        int total = 0;
        for (var method : node.methods) {
            boolean gated = false;
            boolean write = false;
            for (var insn : method.instructions) {
                if (!(insn instanceof MethodInsnNode call)) continue;
                if (call.name.equals("fallback") && call.owner.endsWith("/MisakaProtectionRuntime")) gated = true;
                if (call.name.equals("vanillaWrite") && call.owner.endsWith("/MisakaVitalState")) write = true;
                if (call.name.equals(name)) total++;
            }
            assertFalse(gated && write, method.name);
        }
        return total;
    }
}
