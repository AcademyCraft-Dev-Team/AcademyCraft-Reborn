package org.academy.internal.common.ability.accelerator.reflection;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.io.IOException;
import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.*;

class VectorHealthFallbackTest {
    @Test
    void unownedStoragePassesThroughWithoutHack() {
        var storage = new Object();
        assertEquals(3F, VectorHealthFields.guardFloat(storage, 10F, 3F, -1));
        assertEquals(1D, VectorHealthFields.guardDouble(storage, 10D, 1D, -1));
        assertEquals(2, VectorHealthFields.guardInt(storage, 10, 2, -1));
        assertEquals(1L, VectorHealthFields.guardLong(storage, 10L, 1L, -1));
    }

    @Test
    void mainMixinsSupplyTheReadWriteAndOwnerGuardsWithoutCoremodClasses() throws IOException {
        var calls = new HashSet<String>();
        for (var name : new String[]{"MixinLivingEntity", "MixinHealthDataItem", "MixinSynchedHealthOwner",
                "MixinTrueHealthOffset"}) {
            var node = new ClassNode();
            new ClassReader("org.academy.mixin.common." + name).accept(node, 0);
            for (var method : node.methods) {
                for (var instruction : method.instructions) {
                    if (!(instruction instanceof MethodInsnNode call)) continue;
                    assertFalse(call.owner.startsWith("org/academy/hack/"));
                    calls.add(name + ":" + call.name);
                }
            }
        }
        assertTrue(calls.contains("MixinLivingEntity:guardParentRead"));
        assertTrue(calls.contains("MixinLivingEntity:guardWrite"));
        assertTrue(calls.contains("MixinHealthDataItem:guardWrite"));
        assertTrue(calls.contains("MixinHealthDataItem:recordWrite"));
        assertTrue(calls.contains("MixinSynchedHealthOwner:academy$bindHealthOwner"));
        assertTrue(calls.contains("MixinTrueHealthOffset:longBitsToDouble"));
    }
}
