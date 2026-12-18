package org.academy.hack.coremod.transform;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

class MisakaProtectionTransformerTest {
    @Test
    void enhancedClassesReplaceOnlyTheMergedFallbackBranch() throws IOException {
        for (var type : new String[]{"Entity", "LivingEntity", "Mob"}) {
            var owner = new ClassNode();
            try (var stream = getClass().getResourceAsStream("/net/minecraft/world/entity/" + type + ".class")) {
                assertNotNull(stream);
                new ClassReader(stream).accept(owner, ClassReader.EXPAND_FRAMES);
            }
            var bridge = new MethodNode(Opcodes.ACC_PRIVATE, "academy$guard", "()Z", null, null);
            var runtime = "org/academy/internal/common/world/entity/misaka/protection/MisakaProtectionRuntime";
            bridge.visitMethodInsn(Opcodes.INVOKESTATIC, runtime, "fallback", "()Z", false);
            bridge.visitInsn(Opcodes.IRETURN);
            owner.methods.add(bridge);
            var other = new MethodNode(Opcodes.ACC_PRIVATE, "academy$other", "()Z", null, null);
            other.visitMethodInsn(Opcodes.INVOKESTATIC, "another/Runtime", "fallback", "()Z", false);
            other.visitInsn(Opcodes.IRETURN);
            owner.methods.add(other);
            switch (type) {
                case "Entity" -> MisakaProtectionTransformer.applyEntity(owner);
                case "Mob" -> MisakaProtectionTransformer.applyMob(owner);
                case "LivingEntity" -> MisakaProtectionTransformer.applyLiving(owner);
                default -> fail(type);
            }
            assertEquals(Opcodes.ICONST_0, bridge.instructions.getFirst().getOpcode(), type);
            assertEquals(Opcodes.INVOKESTATIC, other.instructions.getFirst().getOpcode(), type);
        }
    }

    @Test
    void loadedMethodsEnforceBothFloorsEvenWhenTheLedgerReturnsInvalidValues() throws Exception {
        var loader = new FixtureLoader();
        var base = loader.loadClass(BaseFixture.class.getName());
        var protectedType = loader.loadClass(ProtectedFixture.class.getName());
        var sister = protectedType.getConstructor().newInstance();
        var ordinary = base.getConstructor().newInstance();
        var value = base.getField("value");
        for (float requested : new float[]{-100, 0, 0.5f, 1, 8, 19, 20, 50,
                Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY}) {
            value.setFloat(sister, requested);
            value.setFloat(ordinary, requested);
            float health = (float) base.getMethod("getHealth").invoke(sister);
            float maximum = (float) base.getMethod("getMaxHealth").invoke(sister);
            assertEquals(Float.isFinite(requested) ? Math.max(1, requested) : 1, health);
            assertEquals(Float.isFinite(requested) ? Math.max(20, requested) : 20, maximum);
            assertEquals(requested, (float) base.getMethod("getHealth").invoke(ordinary));
            assertEquals(requested, (float) base.getMethod("getMaxHealth").invoke(ordinary));
        }
    }

    @Test
    void missingMappedMethodsFailAtLoadTimeInsteadOfSilentlyDisablingProtection() {
        assertThrows(IllegalStateException.class, () -> MisakaProtectionTransformer.applyEntity(new ClassNode()));
        assertThrows(IllegalStateException.class, () -> MisakaProtectionTransformer.applyLiving(new ClassNode()));
        assertThrows(IllegalStateException.class, () -> MisakaProtectionTransformer.applyMob(new ClassNode()));
        assertThrows(IllegalStateException.class, () -> MisakaProtectionTransformer.protectHealth(
                new MethodNode(Opcodes.ACC_PUBLIC, "getHealth", "()F", null, null), "health", 1));
    }

    @Test
    void dimensionExitGuardPrecedesEquipmentLikeSideEffects() throws Exception {
        var fixture = new FixtureLoader().loadClass(BaseFixture.class.getName());
        var instance = fixture.getConstructor().newInstance();
        fixture.getMethod("removeAfterChangingDimensions").invoke(instance);
        assertEquals(0, fixture.getField("sideEffects").getInt(instance));
        fixture.getField("permitExit").setBoolean(instance, true);
        fixture.getMethod("removeAfterChangingDimensions").invoke(instance);
        assertEquals(1, fixture.getField("sideEffects").getInt(instance));
    }

    private static final class FixtureLoader extends ClassLoader {
        private FixtureLoader() { super(MisakaProtectionTransformerTest.class.getClassLoader()); }

        @Override
        protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (!name.equals(BaseFixture.class.getName()) && !name.equals(ProtectedFixture.class.getName())) {
                return super.loadClass(name, resolve);
            }
            var loaded = findLoadedClass(name);
            if (loaded == null) loaded = findClass(name);
            if (resolve) resolveClass(loaded);
            return loaded;
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            try (var stream = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                if (stream == null) throw new ClassNotFoundException(name);
                var node = new ClassNode();
                new ClassReader(stream).accept(node, ClassReader.EXPAND_FRAMES);
                if (name.equals(BaseFixture.class.getName())) {
                    for (var method : node.methods) {
                        if (method.name.equals("getHealth")) {
                            MisakaProtectionTransformer.protectHealth(method, "health", 1);
                        } else if (method.name.equals("getMaxHealth")) {
                            MisakaProtectionTransformer.protectHealth(method, "maximum", 20);
                        } else if (method.name.equals("removeAfterChangingDimensions")) {
                            MisakaProtectionTransformer.protectDimensionExit(method);
                        }
                        for (var instruction : method.instructions) {
                            if (instruction instanceof TypeInsnNode type
                                    && type.desc.equals(MisakaProtectionTransformer.SISTER)) {
                                type.desc = Type.getInternalName(ProtectedFixture.class);
                            } else if (instruction instanceof MethodInsnNode call
                                    && call.owner.equals(MisakaProtectionTransformer.VITAL)) {
                                call.owner = Type.getInternalName(FixtureLedger.class);
                                call.desc = "(Ljava/lang/Object;F)F";
                            } else if (instruction instanceof MethodInsnNode call
                                    && call.owner.equals(MisakaProtectionTransformer.LIFECYCLE)) {
                                call.owner = Type.getInternalName(FixtureLifecycle.class);
                                call.desc = "(Ljava/lang/Object;Ljava/lang/Object;)Z";
                            } else if (instruction instanceof FieldInsnNode field
                                    && field.owner.equals("net/minecraft/world/entity/Entity$RemovalReason")) {
                                field.owner = Type.getInternalName(FixtureReason.class);
                                field.desc = Type.getDescriptor(FixtureReason.class);
                            }
                        }
                    }
                }
                var writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
                node.accept(writer);
                var bytes = writer.toByteArray();
                return defineClass(name, bytes, 0, bytes.length);
            } catch (IOException error) {
                throw new ClassNotFoundException(name, error);
            }
        }
    }

    public static class BaseFixture {
        public float value;
        public boolean permitExit;
        public int sideEffects;

        public void removeAfterChangingDimensions() { sideEffects++; }

        public float getHealth() {
            if (value < 0) return value;
            return value;
        }

        public final float getMaxHealth() {
            if (value < 20) return value;
            return value;
        }
    }

    public static class ProtectedFixture extends BaseFixture {}

    public enum FixtureReason { CHANGED_DIMENSION }

    public static final class FixtureLifecycle {
        public static boolean allowRemoval(Object entity, Object reason) {
            try { return entity.getClass().getField("permitExit").getBoolean(entity); }
            catch (ReflectiveOperationException exception) { throw new AssertionError(exception); }
        }
    }

    public static final class FixtureLedger {
        public static float health(Object entity, float observed) { return accepted(entity); }
        public static float maximum(Object entity, float observed) { return accepted(entity); }
        private static float accepted(Object entity) {
            try { return entity.getClass().getField("value").getFloat(entity); }
            catch (ReflectiveOperationException exception) { throw new AssertionError(exception); }
        }
    }
}
