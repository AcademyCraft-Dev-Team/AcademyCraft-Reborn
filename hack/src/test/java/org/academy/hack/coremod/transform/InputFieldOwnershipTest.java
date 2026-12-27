package org.academy.hack.coremod.transform;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;

import static org.junit.jupiter.api.Assertions.*;

class InputFieldOwnershipTest {
    private static final String INPUT = "net/minecraft/client/player/Input";
    private static final String DESC = "Z";

    @Test void resolvesCustomInheritedOwnerWithoutTreatingShadowedStorageAsVanillaInput() {
        var base = type("fixture/Base", INPUT);
        var resolver = new InputFieldOwnership(name -> {
            assertEquals("fixture.Base", name);
            var writer = new ClassWriter(0);
            base.accept(writer);
            return writer.toByteArray();
        });
        var subclass = type("fixture/CustomInput", base.name);
        assertTrue(resolver.isInputField(subclass, write(subclass.name)));
        var shadowed = type("fixture/ShadowedInput", INPUT);
        shadowed.fields.add(new FieldNode(Opcodes.ACC_PUBLIC, "jumping", DESC, null, null));
        assertFalse(resolver.isInputField(shadowed, write(shadowed.name)));
        assertTrue(resolver.isInputField(shadowed, write(INPUT)));
    }

    @Test void unavailableOwnerIsNotMistakenForInput() {
        var resolver = new InputFieldOwnership(name -> { throw new ClassNotFoundException(name); });
        assertFalse(resolver.isInputField(type("fixture/Other", "java/lang/Object"), write("missing/Input")));
    }

    private static FieldInsnNode write(String owner) { return new FieldInsnNode(Opcodes.PUTFIELD, owner, "jumping", DESC); }
    private static ClassNode type(String name, String parent) {
        var node = new ClassNode();
        node.version = Opcodes.V17;
        node.access = Opcodes.ACC_PUBLIC;
        node.name = name;
        node.superName = parent;
        return node;
    }
}
