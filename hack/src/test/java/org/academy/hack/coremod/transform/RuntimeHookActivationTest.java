package org.academy.hack.coremod.transform;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.io.IOException;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class RuntimeHookActivationTest {
    @Test
    void processorsSignalTheirRuntimeOnlyOnceInTheGameLayer() throws IOException {
        check(TemporalInputTransformer.RUNTIME, "markInputHookActive", TemporalInputTransformer::apply);
        check("org/academy/internal/server/time/TemporalBoundaryProtection", "markBoundaryHookActive",
                TemporalBoundaryTransformer::apply);
        check(ExternalAttachmentFieldTransformer.GUARD, "markBytecodeHookActive",
                node -> ExternalAttachmentFieldTransformer.apply(node, new ExternalAttachmentFieldIndex()));
    }

    private static void check(String name, String marker, Consumer<ClassNode> apply) throws IOException {
        var node = new ClassNode();
        try (var stream = RuntimeHookActivationTest.class.getResourceAsStream("/" + name + ".class")) {
            assertNotNull(stream);
            new ClassReader(stream).accept(node, 0);
        }
        apply.accept(node);
        apply.accept(node);
        int calls = 0;
        for (var method : node.methods) {
            for (var instruction : method.instructions) {
                if (instruction instanceof MethodInsnNode call && call.owner.equals(name) && call.name.equals(marker)) {
                    assertEquals("<clinit>", method.name);
                    calls++;
                }
            }
        }
        assertEquals(1, calls, name);
    }
}
