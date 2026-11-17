package org.academy.internal.coremod.transform;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Label;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SyncedShieldAnalysisTest {
    @Test
    void matchesUnrelatedClassAndMemberNamesByStorageAndRemovalFlow() {
        for (String owner : new String[]{"example/Barrier", "independent/DefenseObject"}) {
            var match = SyncedShieldAnalysis.findStorage(Map.of(owner, fixture(owner, true, false)));
            assertEquals(Map.of("owner", owner.replace('/', '.'), "field", "arbitraryStorage"), match);
        }
    }

    @Test
    void followsAnUnconditionallyTerminatingHelperUsingTheVanillaKillBoundary() {
        assertFalse(SyncedShieldAnalysis.findStorage(Map.of("example/Barrier", fixture("example/Barrier", true, true))).isEmpty());
    }

    @Test
    void ignoresNumericStorageWhichDoesNotControlRemoval() {
        assertTrue(SyncedShieldAnalysis.findStorage(Map.of("example/Display", fixture("example/Display", false, false))).isEmpty());
    }

    @Test
    void rejectsAmbiguousMultipleStorageAuthorities() {
        assertTrue(SyncedShieldAnalysis.findStorage(Map.of(
                "example/First", fixture("example/First", true, false),
                "example/Second", fixture("example/Second", true, false))).isEmpty());
    }

    @Test
    void resolvesAnInheritedLifecycleAgainstTheActualGetterOverride() {
        var child = new ClassNode();
        new ClassReader(fixture("example/Child", false, false)).accept(child, 0);
        child.methods.removeIf(method -> method.name.equals("updateState"));
        child.superName = "example/Base";
        var writer = new ClassWriter(0);
        child.accept(writer);
        var hierarchy = new LinkedHashMap<String, byte[]>();
        hierarchy.put("example/Child", writer.toByteArray());
        hierarchy.put("example/Base", fixture("example/Base", true, false));
        assertEquals(Map.of("owner", "example.Child", "field", "arbitraryStorage"),
                SyncedShieldAnalysis.findStorage(hierarchy));
    }

    @Test
    void ignoresAParentLifecycleReplacedByANonRemovingOverride() {
        var child = new ClassNode();
        new ClassReader(fixture("example/Child", false, false)).accept(child, 0);
        child.superName = "example/Base";
        var writer = new ClassWriter(0);
        child.accept(writer);
        var hierarchy = new LinkedHashMap<String, byte[]>();
        hierarchy.put("example/Child", writer.toByteArray());
        hierarchy.put("example/Base", fixture("example/Base", true, false));
        assertTrue(SyncedShieldAnalysis.findStorage(hierarchy).isEmpty());
    }

    private static byte[] fixture(String owner, boolean removesWhenDepleted, boolean helper) {
        var writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "net/minecraft/world/entity/Entity", null);
        var accessor = "Lnet/minecraft/network/syncher/EntityDataAccessor;";
        writer.visitField(Opcodes.ACC_STATIC, "arbitraryStorage", accessor, null, null).visitEnd();
        var getter = writer.visitMethod(Opcodes.ACC_PUBLIC, "remainingResource", "()F", null, null);
        getter.visitCode();
        getter.visitVarInsn(Opcodes.ALOAD, 0);
        getter.visitFieldInsn(Opcodes.GETFIELD, owner, "entityData", "Lnet/minecraft/network/syncher/SynchedEntityData;");
        getter.visitFieldInsn(Opcodes.GETSTATIC, owner, "arbitraryStorage", accessor);
        getter.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/network/syncher/SynchedEntityData", "get", "(" + accessor + ")Ljava/lang/Object;", false);
        getter.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/Float");
        getter.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Float", "floatValue", "()F", false);
        getter.visitInsn(Opcodes.FRETURN);
        getter.visitMaxs(0, 0);
        getter.visitEnd();
        var tick = writer.visitMethod(Opcodes.ACC_PUBLIC, "updateState", "()V", null, null);
        tick.visitCode();
        tick.visitVarInsn(Opcodes.ALOAD, 0);
        tick.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, "remainingResource", "()F", false);
        tick.visitInsn(Opcodes.FCONST_0);
        tick.visitInsn(Opcodes.FCMPG);
        var alive = new Label();
        tick.visitJumpInsn(Opcodes.IFGT, alive);
        if (removesWhenDepleted) {
            tick.visitVarInsn(Opcodes.ALOAD, 0);
            tick.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, helper ? "finish" : "discard", "()V", false);
        }
        tick.visitLabel(alive);
        tick.visitInsn(Opcodes.RETURN);
        tick.visitMaxs(0, 0);
        tick.visitEnd();
        if (helper) {
            var finish = writer.visitMethod(Opcodes.ACC_PUBLIC, "finish", "()V", null, null);
            finish.visitCode();
            finish.visitVarInsn(Opcodes.ALOAD, 0);
            finish.visitInsn(Opcodes.ACONST_NULL);
            finish.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, "kill", "(Lnet/minecraft/server/level/ServerLevel;)V", false);
            finish.visitInsn(Opcodes.RETURN);
            finish.visitMaxs(0, 0);
            finish.visitEnd();
        }
        writer.visitEnd();
        return writer.toByteArray();
    }
}
