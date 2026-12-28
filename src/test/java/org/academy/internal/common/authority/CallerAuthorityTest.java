package org.academy.internal.common.authority;

import org.academy.AcademyCraft;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class CallerAuthorityTest {
    @Test
    void uniqueMethodReusesCallerWithoutResolvingFrameDescriptor() {
        var frame = frameOf("uniqueFixture", null);
        var caller = CallerAuthority.frame(frame);
        assertSame(caller, CallerAuthority.frame(frame));
        assertEquals("()V", caller.descriptor());
        assertTrue(caller.isOriginalClass(getClass()));
    }

    @Test
    void overloadedMethodsKeepTheirExactDescriptors() {
        var integerCaller = CallerAuthority.frame(frameOf("overloadedFixture", "(I)V"));
        var stringCaller = CallerAuthority.frame(frameOf("overloadedFixture", "(Ljava/lang/String;)V"));
        assertEquals("(I)V", integerCaller.descriptor());
        assertEquals("(Ljava/lang/String;)V", stringCaller.descriptor());
        assertSame(integerCaller, CallerAuthority.frame(frameOf("overloadedFixture", "(I)V")));
        assertSame(stringCaller, CallerAuthority.frame(frameOf("overloadedFixture", "(Ljava/lang/String;)V")));
    }

    private void uniqueFixture() {}
    private void overloadedFixture(int value) {}
    private void overloadedFixture(String value) {}

    private StackWalker.StackFrame frameOf(String name, String descriptor) {
        return (StackWalker.StackFrame) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{StackWalker.StackFrame.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "getDeclaringClass" -> getClass();
                    case "getMethodName" -> name;
                    case "getDescriptor" -> {
                        if (descriptor == null) throw new AssertionError("Descriptor resolved on cached path");
                        yield descriptor;
                    }
                    default -> throw new AssertionError("Unexpected frame access: " + method.getName());
                });
    }

    @Test
    void afterSkipsNativeBridges() {
        assertEquals(getClass(), Bridge.nativeCall().declaringClass());
    }

    @Test
    void cachedBoundaryStillChecksEachActualCaller() {
        assertEquals(getClass(), Boundary.direct().declaringClass());
        assertEquals(Bridge.class, Bridge.direct().declaringClass());
        assertEquals(getClass(), Boundary.direct().declaringClass());
        assertNull(CallerAuthority.after(Boundary.class, "absent").declaringClass());
    }

    private static final class Boundary {
        static CallerAuthority.Caller direct() {
            return CallerAuthority.after(Boundary.class, "direct");
        }
        static CallerAuthority.Caller forward() {
            return CallerAuthority.after(Boundary.class, "forward", Bridge.class);
        }
    }

    private static final class Bridge {
        static CallerAuthority.Caller direct() { return Boundary.direct(); }
        static CallerAuthority.Caller nativeCall() { return Boundary.forward(); }

    }

    @TempDir Path directory;
    private static final String HOST = "org/academy/fixture/ProtectedTarget";
    private static final String MIXIN = "org/academy/fixture/ForeignMixin";
    private static final String HELPER = "org/academy/internal/common/authority/CallerAuthority";
    private static final String CALLER = "L" + HELPER + "$Caller;";

    @Test
    void sourceIdentityDoesNotTrustAcademyPackageNames() throws Exception {
        var file = jar(false);
        try (var loader = new FixtureLoader(file.toUri().toURL())) {
            var type = loader.define(HOST.replace('/', '.'), hostBytes(),
                    new ProtectionDomain(new CodeSource(file.toUri().toURL(), (Certificate[]) null), null));
            var nativeCaller = (CallerAuthority.Caller) type.getMethod("nativeCall").invoke(null);
            assertFalse(nativeCaller.isAcademy());
            assertTrue(CallerAuthority.sameOwner(nativeCaller, nativeCaller.origin()));
            assertFalse(CallerAuthority.sameArtifact(nativeCaller, AcademyCraft.class));
        }
        assertTrue(CallerAuthority.isAcademyClass(CallerAuthority.class));
        assertFalse(CallerAuthority.isAcademyClass(getClass()));
    }

    @Test
    void mergedMethodUsesOriginalArtifactEvenWhenTargetHasAcademyCodeSource() throws Exception {
        var file = jar(true);
        try (var loader = new FixtureLoader(file.toUri().toURL())) {
            var type = loader.define(HOST.replace('/', '.'), hostBytes(), AcademyCraft.class.getProtectionDomain());
            var nativeCaller = (CallerAuthority.Caller) type.getMethod("nativeCall").invoke(null);
            var mergedCaller = (CallerAuthority.Caller) type.getMethod("mergedCall").invoke(null);
            assertTrue(nativeCaller.isAcademy());
            assertFalse(CallerAuthority.isMergedFrom(nativeCaller, MIXIN.replace('/', '.')));
            assertTrue(mergedCaller.merged());
            assertTrue(CallerAuthority.isMergedFrom(mergedCaller, MIXIN.replace('/', '.')));
            assertFalse(CallerAuthority.isMergedFrom(mergedCaller, "other.Mixin"));
            assertFalse(mergedCaller.isAcademy());
            assertFalse(CallerAuthority.sameOwner(mergedCaller, nativeCaller.origin()));
            assertFalse(mergedCaller.isOriginalClass(type));
        }
    }

    @Test
    void missingOriginalMixinFailsClosedWithoutLoadingItsClass() throws Exception {
        var file = jar(false);
        try (var loader = new FixtureLoader(file.toUri().toURL())) {
            var type = loader.define(HOST.replace('/', '.'), hostBytes(), AcademyCraft.class.getProtectionDomain());
            var caller = (CallerAuthority.Caller) type.getMethod("mergedCall").invoke(null);
            assertFalse(caller.isAcademy());
            assertFalse(CallerAuthority.isMergedFrom(caller, MIXIN.replace('/', '.')));
            assertFalse(CallerAuthority.sameOwner(caller, caller.origin()));
            assertEquals(0, loader.mixinLoads);
        }
    }

    @Test
    void redirectsRetainTheirInvocationTargetAfterMixinRenaming() throws Exception {
        var file = jar(true);
        try (var loader = new FixtureLoader(file.toUri().toURL())) {
            var type = loader.define(HOST.replace('/', '.'), hostBytes(), AcademyCraft.class.getProtectionDomain());
            var redirect = (CallerAuthority.Caller) type.getMethod("redirect$fixture$mergedCall").invoke(null);
            assertTrue(CallerAuthority.isMergedRedirectTo(redirect, "Lnet/minecraft/client/Camera;move(FFF)V"));
            assertFalse(CallerAuthority.isMergedRedirectTo(redirect, "Lnet/minecraft/client/Camera;setRotation(FF)V"));
            var nativeCaller = (CallerAuthority.Caller) type.getMethod("nativeCall").invoke(null);
            assertFalse(CallerAuthority.isMergedRedirectTo(nativeCaller, "Lnet/minecraft/client/Camera;move(FFF)V"));
            assertEquals(0, loader.mixinLoads);
        }
    }

    @Test
    void cachedOverloadsKeepNativeAndMergedOriginsSeparate() throws Exception {
        var file = jar(true);
        try (var loader = new FixtureLoader(file.toUri().toURL())) {
            var type = loader.define(HOST.replace('/', '.'), hostBytes(), AcademyCraft.class.getProtectionDomain());
            var nativeMethod = type.getMethod("overloadedCall", int.class);
            var mergedMethod = type.getMethod("overloadedCall", String.class);
            var nativeCaller = (CallerAuthority.Caller) nativeMethod.invoke(null, 1);
            var mergedCaller = (CallerAuthority.Caller) mergedMethod.invoke(null, "value");
            assertTrue(nativeCaller.isAcademy());
            assertFalse(nativeCaller.merged());
            assertFalse(mergedCaller.isAcademy());
            assertTrue(mergedCaller.merged());
            assertTrue(CallerAuthority.isMergedFrom(mergedCaller, MIXIN.replace('/', '.')));
            assertNotEquals(nativeCaller.descriptor(), mergedCaller.descriptor());
            assertSame(nativeCaller, nativeMethod.invoke(null, 2));
            assertSame(mergedCaller, mergedMethod.invoke(null, "other"));
        }
    }

    private Path jar(boolean includeMixin) throws Exception {
        var path = Files.createTempFile(directory, "external-", ".jar");
        try (var output = new JarOutputStream(Files.newOutputStream(path))) {
            if (includeMixin) {
                output.putNextEntry(new JarEntry(MIXIN + ".class"));
                var writer = new ClassWriter(0);
                writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, MIXIN, null, "java/lang/Object", null);
                var annotation = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
                var targets = annotation.visitArray("targets");
                targets.visit(null, HOST.replace('/', '.'));
                targets.visitEnd();
                annotation.visitEnd();
                var method = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_NATIVE,
                        "mergedCall", "()" + CALLER, null, null);
                var redirect = method.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Redirect;", true);
                var at = redirect.visitAnnotation("at", "Lorg/spongepowered/asm/mixin/injection/At;");
                at.visit("value", "INVOKE");
                at.visit("target", "Lnet/minecraft/client/Camera;move(FFF)V");
                at.visitEnd();
                redirect.visitEnd();
                method.visitEnd();
                writer.visitEnd();
                output.write(writer.toByteArray());
                output.closeEntry();
            }
        }
        return path;
    }

    private static byte[] hostBytes() {
        var writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, HOST, null, "java/lang/Object", null);
        for (var name : new String[]{"nativeCall", "mergedCall", "redirect$fixture$mergedCall"}) {
            var method = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name, "()" + CALLER, null, null);
            if (!name.equals("nativeCall")) {
                var annotation = method.visitAnnotation("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;", true);
                annotation.visit("mixin", MIXIN.replace('/', '.'));
                annotation.visit("priority", 1000);
                annotation.visit("sessionId", "fixture");
                annotation.visitEnd();
            }
            method.visitCode();
            method.visitMethodInsn(Opcodes.INVOKESTATIC, HOST, "forward", "()" + CALLER, false);
            method.visitInsn(Opcodes.ARETURN);
            method.visitMaxs(1, 0);
            method.visitEnd();
        }
        for (var parameter : new String[]{"I", "Ljava/lang/String;"}) {
            var method = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                    "overloadedCall", "(" + parameter + ")" + CALLER, null, null);
            if (parameter.equals("Ljava/lang/String;")) {
                var annotation = method.visitAnnotation("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;", true);
                annotation.visit("mixin", MIXIN.replace('/', '.'));
                annotation.visit("priority", 1000);
                annotation.visit("sessionId", "fixture");
                annotation.visitEnd();
            }
            method.visitCode();
            method.visitMethodInsn(Opcodes.INVOKESTATIC, HOST, "forward", "()" + CALLER, false);
            method.visitInsn(Opcodes.ARETURN);
            method.visitMaxs(1, 1);
            method.visitEnd();
        }
        var forward = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "forward", "()" + CALLER, null, null);
        forward.visitCode();
        forward.visitLdcInsn(Type.getObjectType(HOST));
        forward.visitLdcInsn("forward");
        forward.visitInsn(Opcodes.ICONST_0);
        forward.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/Class");
        forward.visitMethodInsn(Opcodes.INVOKESTATIC, HELPER, "after",
                "(Ljava/lang/Class;Ljava/lang/String;[Ljava/lang/Class;)" + CALLER, false);
        forward.visitInsn(Opcodes.ARETURN);
        forward.visitMaxs(3, 0);
        forward.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static final class FixtureLoader extends URLClassLoader {
        private int mixinLoads;
        FixtureLoader(URL url) { super(new URL[]{url}, CallerAuthority.class.getClassLoader()); }
        Class<?> define(String name, byte[] bytes, ProtectionDomain domain) {
            return defineClass(name, bytes, 0, bytes.length, domain);
        }
        @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (name.equals(MIXIN.replace('/', '.'))) {
                mixinLoads++;
                throw new ClassNotFoundException("Original Mixin classes must never be loaded");
            }
            return super.loadClass(name, resolve);
        }
    }
}
