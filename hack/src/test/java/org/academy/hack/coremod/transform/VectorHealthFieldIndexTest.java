package org.academy.hack.coremod.transform;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.FieldInsnNode;

import static org.junit.jupiter.api.Assertions.*;

class VectorHealthFieldIndexTest {
    private static VectorHealthFieldIndex index(Class<?>... fixtures) throws Exception {
        var index = new VectorHealthFieldIndex();
        for (var fixture : fixtures) {
            try (var input = fixture.getResourceAsStream("/" + Type.getInternalName(fixture) + ".class")) {
                assertNotNull(input);
                index.inspect(input.readAllBytes());
            }
        }
        index.finish();
        return index;
    }

    private static byte[] emptyClass(Class<?> original) {
        var writer = new ClassWriter(0);
        writer.visit(Opcodes.V25, Opcodes.ACC_PUBLIC, Type.getInternalName(original), null, "java/lang/Object", null);
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static boolean selected(VectorHealthFieldIndex index, String field, String descriptor) {
        return index.protects(field(field, descriptor));
    }

    private static FieldInsnNode field(String field, String descriptor) {
        return new FieldInsnNode(Opcodes.PUTFIELD, Type.getInternalName(Pools.class), field, descriptor);
    }

    @Test
    void selectsAnArbitrarilyNamedPoolThroughInterfaceAccessAndDepletionDeath() throws Exception {
        var index = index(Pools.class, Pool.class, Attacks.class);
        assertTrue(selected(index, "reserve", "D"));
        assertTrue(index.targets().contains(Type.getInternalName(Pools.class)));
    }

    @Test
    void excludesMaximumHistoryDisplayAndEnergyFields() throws Exception {
        var index = index(Pools.class, Pool.class, Attacks.class);
        assertFalse(selected(index, "maxHealth", "D"));
        assertFalse(selected(index, "lastHealth", "D"));
        assertFalse(selected(index, "displayHealth", "D"));
        assertFalse(selected(index, "energy", "D"));
    }

    @Test
    void selectsTheDeathConditionWithoutRequiringADamageWrite() throws Exception {
        var index = index(Pools.class, Pool.class, UnrelatedDeath.class);
        assertFalse(selected(index, "reserve", "D"));
        assertTrue(selected(index, "displayHealth", "D"));
    }

    @Test
    void acceptsArbitraryThresholdsAndBothProgressionDirections() throws Exception {
        var index = index(Pools.class, Thresholds.class);
        assertTrue(selected(index, "increasing", "I"));
        assertEquals(1, index.direction(field("increasing", "I")));
        assertTrue(selected(index, "negative", "D"));
        assertEquals(-1, index.direction(field("negative", "D")));
        assertTrue(selected(index, "exact", "J"));
        assertEquals(0, index.direction(field("exact", "J")));
    }

    @Test
    void excludesBranchesWhichRejoinBeforeAnUnconditionalDeath() throws Exception {
        var index = index(Pools.class, UnconditionalDeath.class);
        assertFalse(selected(index, "reserve", "D"));
    }

    @Test
    void acceptsSwitchAndArithmeticDeathConditions() throws Exception {
        var index = index(Pools.class, ComplexThresholds.class);
        assertTrue(selected(index, "switchValue", "I"));
        assertTrue(selected(index, "arithmetic", "D"));
        assertTrue(selected(index, "castState", "I"));
        assertEquals(0, index.direction(field("arithmetic", "D")));
    }

    @Test
    void followsBooleanQueriesWithMultipleDeathInputs() throws Exception {
        var index = index(Pools.class, BooleanDeath.class);
        assertTrue(selected(index, "increasing", "I"));
        assertTrue(selected(index, "negative", "D"));
        assertEquals(0, index.direction(field("increasing", "I")));
    }

    @Test
    void excludesOnlyTheVanillaClientLoadTimeoutFromDeathDependencies() {
        var listener = "net/minecraft/server/network/ServerGamePacketListenerImpl";
        var timer = "clientLoadedTimeoutTimer";
        var pool = "auxiliaryPool";
        var living = Type.getInternalName(LivingEntity.class);
        var listenerClass = new ClassWriter(0);
        listenerClass.visit(Opcodes.V25, Opcodes.ACC_PUBLIC, listener, null, "java/lang/Object", null);
        listenerClass.visitField(Opcodes.ACC_PRIVATE, timer, "I", null, null).visitEnd();
        listenerClass.visitField(Opcodes.ACC_PRIVATE, pool, "I", null, null).visitEnd();
        var ready = listenerClass.visitMethod(Opcodes.ACC_PUBLIC, "hasClientLoaded", "()Z", null, null);
        var pending = new Label();
        ready.visitVarInsn(Opcodes.ALOAD, 0);
        ready.visitFieldInsn(Opcodes.GETFIELD, listener, timer, "I");
        ready.visitJumpInsn(Opcodes.IFNE, pending);
        ready.visitInsn(Opcodes.ICONST_1);
        ready.visitInsn(Opcodes.IRETURN);
        ready.visitLabel(pending);
        ready.visitInsn(Opcodes.ICONST_0);
        ready.visitInsn(Opcodes.IRETURN);
        ready.visitMaxs(1, 1);
        ready.visitEnd();
        var check = listenerClass.visitMethod(Opcodes.ACC_PUBLIC, "apply", "(L" + living + ";)V", null, null);
        var done = new Label();
        check.visitVarInsn(Opcodes.ALOAD, 0);
        check.visitMethodInsn(Opcodes.INVOKEVIRTUAL, listener, "hasClientLoaded", "()Z", false);
        check.visitJumpInsn(Opcodes.IFEQ, done);
        check.visitVarInsn(Opcodes.ALOAD, 0);
        check.visitFieldInsn(Opcodes.GETFIELD, listener, pool, "I");
        check.visitJumpInsn(Opcodes.IFGT, done);
        check.visitVarInsn(Opcodes.ALOAD, 1);
        check.visitInsn(Opcodes.ACONST_NULL);
        check.visitMethodInsn(Opcodes.INVOKEVIRTUAL, living, "die", "(Lnet/minecraft/world/damagesource/DamageSource;)V", false);
        check.visitLabel(done);
        check.visitInsn(Opcodes.RETURN);
        check.visitMaxs(2, 2);
        check.visitEnd();
        listenerClass.visitEnd();

        var index = new VectorHealthFieldIndex();
        index.inspect(listenerClass.toByteArray());
        index.finish();
        assertFalse(index.protects(new FieldInsnNode(Opcodes.PUTFIELD, listener, timer, "I")));
        assertTrue(index.protects(new FieldInsnNode(Opcodes.PUTFIELD, listener, pool, "I")));
    }

    @Test
    void followsNumericArgumentsThroughBooleanPredicates() throws Exception {
        var index = index(Pools.class, ParameterizedDeath.class);
        assertTrue(selected(index, "increasing", "I"));
        assertTrue(selected(index, "negative", "D"));
        assertFalse(selected(index, "energy", "D"));
    }

    @Test
    void followsComputedInterfacePoolsWithoutGuardingSharedAttributeStorage() throws Exception {
        var index = index(AttributeInstance.class, Pools.class, Balance.class, CombinedPool.class, BalanceDeath.class);
        assertEquals(-1, index.direction(field("reserve", "D")));
        assertEquals(-1, index.direction(field("energy", "D")));
        assertEquals(1, index.direction(field("negative", "D")));
        assertFalse(index.targets().contains(Type.getInternalName(AttributeInstance.class)));
        assertFalse(index.protects(new FieldInsnNode(Opcodes.PUTFIELD, Type.getInternalName(AttributeInstance.class),
                "cachedValue", "D")));
    }

    @Test
    void lateCaptureMetadataIsIsolatedFromTheLoadTimeIndex() throws Exception {
        var original = index(Pools.class, Thresholds.class);
        var session = original.copy();
        try (var input = UnrelatedDeath.class.getResourceAsStream("/" + Type.getInternalName(UnrelatedDeath.class) + ".class")) {
            assertNotNull(input);
            session.inspect(input.readAllBytes());
        }
        session.finish();
        assertTrue(selected(session, "displayHealth", "D"));
        assertFalse(selected(original, "displayHealth", "D"));
    }

    @Test
    void replacesAllMetadataForARecapturedClass() throws Exception {
        var original = index(Pools.class, Pool.class, Attacks.class);
        var session = original.copy();
        session.inspect(emptyClass(Pools.class));
        session.finish();

        assertFalse(selected(session, "reserve", "D"));
        assertTrue(selected(session, "integerPool", "I"));
        assertFalse(session.targets().contains(Type.getInternalName(Pools.class)));

        session.inspect(emptyClass(Attacks.class));
        session.finish();

        assertFalse(selected(session, "integerPool", "I"));
        assertTrue(selected(original, "reserve", "D"));
        assertTrue(selected(original, "integerPool", "I"));
        assertTrue(original.targets().contains(Type.getInternalName(Pools.class)));
    }

    @Test
    void discoversNativeAliveOverridesBeforeAnyDeathCallOrWriteExists() {
        var bytes = new ClassWriter(0);
        bytes.visit(Opcodes.V25, Opcodes.ACC_PUBLIC, "fixture/NativeCounter", null,
                "net/minecraft/world/entity/LivingEntity", null);
        bytes.visitField(Opcodes.ACC_PUBLIC, "state", "I", null, null).visitEnd();
        var alive = bytes.visitMethod(Opcodes.ACC_PUBLIC, "isAlive", "()Z", null, null);
        var healthy = new Label();
        alive.visitVarInsn(Opcodes.ALOAD, 0);
        alive.visitFieldInsn(Opcodes.GETFIELD, "fixture/NativeCounter", "state", "I");
        alive.visitIntInsn(Opcodes.BIPUSH, 100);
        alive.visitJumpInsn(Opcodes.IF_ICMPLT, healthy);
        alive.visitInsn(Opcodes.ICONST_0);
        alive.visitInsn(Opcodes.IRETURN);
        alive.visitLabel(healthy);
        alive.visitInsn(Opcodes.ICONST_1);
        alive.visitInsn(Opcodes.IRETURN);
        alive.visitMaxs(2, 1);
        alive.visitEnd();
        bytes.visitEnd();
        var index = new VectorHealthFieldIndex();
        index.inspect(bytes.toByteArray());
        index.finish();
        var field = new FieldInsnNode(Opcodes.PUTFIELD, "fixture/NativeCounter", "state", "I");
        assertTrue(index.protects(field));
        assertEquals(1, index.direction(field));
    }

    @Test
    void supportsDirectIntegerAndLongDepletion() throws Exception {
        var index = index(Pools.class, Pool.class, Attacks.class);
        assertTrue(selected(index, "integerPool", "I"));
        assertTrue(selected(index, "longPool", "J"));
        assertTrue(selected(index, "floatPool", "F"));
        assertTrue(selected(index, "bytePool", "B"));
        assertTrue(selected(index, "shortPool", "S"));
        assertTrue(selected(index, "charPool", "C"));
    }

    @Test
    void skipsAmbiguousInterfaceStorage() throws Exception {
        var index = index(Pools.class, OtherPool.class, Pool.class, Attacks.class);
        assertFalse(selected(index, "reserve", "D"));
    }

    interface Pool {
        double read();

        void write(double value);
    }

    interface Balance {
        double remaining();
    }

    static class Pools implements Pool {
        double reserve, maxHealth, lastHealth, displayHealth, energy;
        int integerPool;
        long longPool;
        float floatPool;
        byte bytePool;
        short shortPool;
        char charPool;
        int increasing = 0, switchValue, castState;
        double negative = 10, arithmetic;
        long exact;

        public double read() {
            return reserve;
        }

        public void write(double value) {
            reserve = value;
        }

        boolean expired() {
            return increasing >= 100 || negative <= -100;
        }

        void update(double amount) {
            maxHealth -= amount;
            lastHealth -= amount;
            displayHealth -= amount;
            energy -= amount;
        }
    }

    static class OtherPool implements Pool {
        double energy;

        public double read() {
            return energy;
        }

        public void write(double value) {
            energy = value;
        }
    }

    static class Attacks {
        static void apply(Pool pool, LivingEntity victim, double amount) {
            pool.write(Math.max(0, pool.read() - amount));
            if (pool.read() <= 0) victim.die(victim.damageSources().generic());
        }

        static void applyInt(Pools pool, LivingEntity victim, int amount) {
            pool.integerPool -= amount;
            if (pool.integerPool <= 0) victim.die(victim.damageSources().generic());
        }

        static void applyLong(Pools pool, LivingEntity victim, long amount) {
            pool.longPool -= amount;
            if (pool.longPool <= 0) victim.die(victim.damageSources().generic());
        }

        static void applyFloat(Pools pool, LivingEntity victim, float amount) {
            pool.floatPool -= amount;
            if (pool.floatPool <= 0) victim.die(victim.damageSources().generic());
        }

        static void narrow(Pools pool, LivingEntity victim) {
            if (pool.bytePool >= 100 || pool.shortPool <= -100 || pool.charPool == 500)
                victim.die(victim.damageSources().generic());
        }
    }

    static class UnrelatedDeath {
        static void apply(Pools pool, LivingEntity victim, double amount) {
            pool.write(Math.max(0, pool.read() - amount));
            if (pool.displayHealth <= 0) victim.die(victim.damageSources().generic());
        }
    }

    static class Thresholds {
        static void increasing(Pools pool, LivingEntity victim) {
            if (pool.increasing >= 100) victim.die(victim.damageSources().generic());
        }

        static void negative(Pools pool, LivingEntity victim) {
            if (pool.negative < -100) victim.die(victim.damageSources().generic());
        }

        static void exact(Pools pool, LivingEntity victim) {
            if (pool.exact == 37) victim.die(victim.damageSources().generic());
        }
    }

    static class UnconditionalDeath {
        static void apply(Pools pool, LivingEntity victim) {
            if (pool.reserve > 90) pool.energy = 1;
            else pool.energy = 2;
            victim.die(victim.damageSources().generic());
        }
    }

    static class BooleanDeath {
        static void apply(Pools pool, LivingEntity victim) {
            if (pool.expired()) victim.die(victim.damageSources().generic());
        }
    }

    static class ParameterizedDeath {
        static boolean high(int state, int threshold) {
            return ++state >= threshold;
        }

        static boolean low(double state, double threshold) {
            return state <= threshold;
        }

        static void apply(Pools pool, LivingEntity victim) {
            if (high(pool.increasing, 100) || low(pool.negative, -100)) victim.die(victim.damageSources().generic());
        }
    }

    static class CombinedPool implements Balance {
        private final Pools pools = new Pools();

        public double remaining() {
            double available = pools.reserve + pools.energy;
            return available - pools.negative;
        }
    }

    static class BalanceDeath {
        static void inspect(Balance pool, AttributeInstance capacity, LivingEntity victim) {
            if (pool.remaining() <= 0 || capacity.getValue() <= 0) {
                victim.die(victim.damageSources().generic());
            }
        }
    }

    static class ComplexThresholds {
        static void switchValue(Pools pool, LivingEntity victim) {
            switch (pool.switchValue) {
                case -7, 31, 100 -> victim.die(victim.damageSources().generic());
                default -> pool.energy = 9;
            }
        }

        static void arithmetic(Pools pool, LivingEntity victim) {
            if (Math.abs(pool.arithmetic * -3 + 17) >= 999) victim.die(victim.damageSources().generic());
        }

        static void narrowed(Pools pool, LivingEntity victim) {
            if ((byte) (pool.castState >>> 2) >= 100) victim.die(victim.damageSources().generic());
        }
    }
}
