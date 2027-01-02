package org.academy.internal.coremod.transform;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class ExternalDamageCapBypassTransformerTest {

    private static byte[] buildSyntheticBossBytes() {
        var cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "com/example/SyntheticBoss", null,
                "net/minecraft/world/entity/LivingEntity", null);
        cw.visitField(Opcodes.ACC_PRIVATE, "totalDamageTaken", "F", null, null).visitEnd();

        // getHealth()F -> return 100.0f - this.totalDamageTaken
        var gh = cw.visitMethod(Opcodes.ACC_PUBLIC, "getHealth", "()F", null, null);
        gh.visitCode();
        gh.visitLdcInsn(100.0f);
        gh.visitVarInsn(Opcodes.ALOAD, 0);
        gh.visitFieldInsn(Opcodes.GETFIELD, "com/example/SyntheticBoss", "totalDamageTaken", "F");
        gh.visitInsn(Opcodes.FSUB);
        gh.visitInsn(Opcodes.FRETURN);
        gh.visitMaxs(0, 0);
        gh.visitEnd();

        // addDamage(FLnet/minecraft/world/damagesource/DamageSource;)V -> Math.min(amount, 21.0f)
        var ad = cw.visitMethod(Opcodes.ACC_PUBLIC, "addDamage",
                "(FLnet/minecraft/world/damagesource/DamageSource;)V", null, null);
        ad.visitCode();
        ad.visitVarInsn(Opcodes.ALOAD, 0);
        ad.visitVarInsn(Opcodes.ALOAD, 0);
        ad.visitFieldInsn(Opcodes.GETFIELD, "com/example/SyntheticBoss", "totalDamageTaken", "F");
        ad.visitVarInsn(Opcodes.FLOAD, 1);
        ad.visitLdcInsn(21.0f);
        ad.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Math", "min", "(FF)F", false);
        ad.visitInsn(Opcodes.FADD);
        ad.visitFieldInsn(Opcodes.PUTFIELD, "com/example/SyntheticBoss", "totalDamageTaken", "F");
        ad.visitInsn(Opcodes.RETURN);
        ad.visitMaxs(0, 0);
        ad.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    @Test
    void indexesAndTransformsCustomHealthBossAndDamageCap() {
        byte[] bossBytes = buildSyntheticBossBytes();
        var index = new CustomHealthEntityIndex();
        index.inspect(bossBytes);
        index.finish();

        assertTrue(index.healthReadTargets().contains("com/example/SyntheticBoss"));
        assertTrue(index.damageCapTargets().contains("com/example/SyntheticBoss"));

        var node = new ClassNode();
        new ClassReader(bossBytes).accept(node, 0);

        int readGuarded = VectorHealthReadTransformer.applyOverride(node);
        assertEquals(1, readGuarded);

        int capsBypassed = ExternalDamageCapBypassTransformer.apply(node);
        assertEquals(1, capsBypassed);

        boolean hasBypassCall = node.methods.stream()
                .filter(m -> m.name.equals("addDamage"))
                .flatMap(m -> Arrays.stream(m.instructions.toArray()))
                .anyMatch(i -> i instanceof MethodInsnNode c
                        && "org/academy/api/server/damage/HealthDamageObservations".equals(c.owner)
                        && "bypassDamageCap".equals(c.name));
        assertTrue(hasBypassCall, "addDamage must invoke HealthDamageObservations.bypassDamageCap");
    }

    @Test
    void hackAllDamageVitalSuppressionDefaultsFalseAndReadsServerConfig(@TempDir Path tempDir) throws Exception {
        var missing = tempDir.resolve("missing.json");
        assertFalse(CustomHealthEntityIndex.loadHackAllDamageVitalSuppression(missing));

        var config = tempDir.resolve("academy-server.json");
        Files.writeString(config, "{\"generic\":{\"general\":{\"hackAllDamageVitalSuppression\":true}}}");
        assertTrue(CustomHealthEntityIndex.loadHackAllDamageVitalSuppression(config));

        Files.writeString(config, "{\"generic\":{\"general\":{\"hackAllDamageVitalSuppression\":false}}}");
        assertFalse(CustomHealthEntityIndex.loadHackAllDamageVitalSuppression(config));
    }
}
