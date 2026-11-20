package org.academy.internal.common.compat;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Runs without Sable: inspects class bytes without loading either optional mixin target. */
class SableStaffCompatibilityContractTest {
    @Test
    void maintainedStaffRequiresItsDependenciesButNoBuildFingerprint() {
        assertEquals(SableStaffMixinGate.State.VERIFIED, SableStaffMixinGate.inspect(true, true, true));
        assertEquals(SableStaffMixinGate.State.UNSUPPORTED, SableStaffMixinGate.inspect(true, false, true));
        assertEquals(SableStaffMixinGate.State.UNSUPPORTED, SableStaffMixinGate.inspect(true, true, false));
        assertEquals(SableStaffMixinGate.State.UNSUPPORTED, SableStaffMixinGate.inspect(true, false, false));
        for (var sable : new boolean[]{false, true}) {
            for (var companion : new boolean[]{false, true}) {
                assertEquals(SableStaffMixinGate.State.ABSENT, SableStaffMixinGate.inspect(false, sable, companion));
            }
        }
    }

    @Test
    void maintainedForkMixinsDoNotReadArtifactVersionsOrHashes() throws IOException {
        for (var name : new String[]{"SableStaffMixinGate", "SableContainerMixinGate"}) {
            var pool = new String(bytes("org.academy.internal.common.compat." + name), StandardCharsets.ISO_8859_1);
            assertFalse(pool.contains("getVersion"), name);
            assertFalse(pool.contains("getFilePath"), name);
            assertFalse(pool.contains("java/security/MessageDigest"), name);
        }
    }

    @Test
    void earlyLoaderAndNeutralViewsContainNoOptionalModTypeLinkage() throws IOException {
        for (var name : new String[]{"org.academy.internal.common.compat.SableStaffMixinGate",
                "org.academy.internal.common.compat.SableContainerMixinGate",
                "org.academy.internal.common.compat.PhysicsStaffHandlerAccess",
                "org.academy.internal.common.compat.PhysicsStaffDragAccess",
                "org.academy.mixin.plugin.MixinPlugin"}) {
            var bytes = bytes(name);
            var pool = new String(bytes, StandardCharsets.ISO_8859_1);
            assertFalse(pool.contains("dev/ryanhcode/"), name);
            assertFalse(pool.contains("dev/simulated_team/"), name);
            assertFalse(pool.contains("org/academy/internal/common/structure/StructureBackendRouter"), name);
        }
    }

    @Test
    void staffAdaptersNeverWriteShadowedStateOrWeakenRequiredInjectionMatching() throws IOException {
        var expected = Set.of(
                "get(Lnet/minecraft/server/level/ServerLevel;)Ldev/simulated_team/simulated/content/physics_staff/PhysicsStaffServerHandler;",
                "toggleLock(Ljava/util/UUID;)V",
                "applyLockIfNeeded(Ldev/ryanhcode/sable/sublevel/SubLevel;)V",
                "drag(Ljava/util/UUID;Ljava/util/UUID;Lorg/joml/Vector3dc;Lorg/joml/Vector3dc;Lorg/joml/Quaterniondc;)V");
        var actual = new HashSet<String>();
        for (var suffix : new String[]{"Handler", "DragSession"}) {
            var node = new ClassNode();
            new ClassReader(bytes("org.academy.mixin.common.compat.MixinSablePhysicsStaff" + suffix)).accept(node, 0);
            for (var method : node.methods) {
                for (var instruction : method.instructions) {
                    if (instruction instanceof FieldInsnNode field && field.getOpcode() == Opcodes.PUTFIELD) {
                        assertFalse(Set.of("locks", "draggingSessions", "level", "subLevel").contains(field.name),
                                "Staff arbitration must not mutate the target's fields: " + field.name);
                    }
                }
                if (method.visibleAnnotations == null) continue;
                for (var annotation : method.visibleAnnotations) {
                    if (!annotation.desc.equals("Lorg/spongepowered/asm/mixin/injection/Inject;")) continue;
                    boolean required = false;
                    for (int i = 0; i < annotation.values.size(); i += 2) {
                        if (annotation.values.get(i).equals("method")) {
                            for (var selector : (java.util.List<?>) annotation.values.get(i + 1)) actual.add((String) selector);
                        }
                        if (annotation.values.get(i).equals("require")) {
                            required = Integer.valueOf(1).equals(annotation.values.get(i + 1));
                        }
                    }
                    assertTrue(required, "Maintained compatibility must fail if its injection stops matching");
                }
            }
        }
        assertEquals(expected, actual);
    }

    private static byte[] bytes(String name) throws IOException {
        try (var input = SableStaffCompatibilityContractTest.class.getClassLoader()
                .getResourceAsStream(name.replace('.', '/') + ".class")) {
            assertNotNull(input, name);
            return input.readAllBytes();
        }
    }
}
