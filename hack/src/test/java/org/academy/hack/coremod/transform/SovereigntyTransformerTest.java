package org.academy.hack.coremod.transform;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SovereigntyTransformerTest {
    private static final String CI = "org/spongepowered/asm/mixin/injection/callback/CallbackInfo";
    private static final String ENTITY = "net/minecraft/world/entity/Entity";
    private static final String LIVING = "net/minecraft/world/entity/LivingEntity";
    private static final String CLIENT_INPUT = "net/minecraft/client/player/ClientInput";
    private static final String MAPPING = "net/minecraft/client/KeyMapping";
    private final InputFieldOwnership fields = new InputFieldOwnership(name -> {
        throw new ClassNotFoundException(name);
    });

    private static ClassNode owner(String name) {
        var node = new ClassNode();
        node.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        return node;
    }

    private static MethodNode merged(ClassNode owner, String source, String desc) {
        var method = new MethodNode(Opcodes.ACC_PRIVATE, "handler$test", desc, null, null);
        method.visitAnnotation("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;", true).visit("mixin", source);
        owner.methods.add(method);
        return method;
    }

    private static boolean calls(MethodNode method, String owner, String name) {
        for (var node : method.instructions)
            if (node instanceof MethodInsnNode call
                    && call.owner.equals(owner) && call.name.equals(name)) return true;
        return false;
    }

    @Test
    void matchesPatchedMinecraft() throws IOException {
        var sites = SovereigntySettings.defaults().methods();
        assertEquals(17, sites.size());
        for (String site : sites) {
            String owner = site.substring(0, site.indexOf('.'));
            var node = new ClassNode();
            try (var stream = getClass().getResourceAsStream("/" + owner + ".class")) {
                assertNotNull(stream, site);
                new ClassReader(stream).accept(node, ClassReader.SKIP_CODE);
            }
            assertTrue(node.methods.stream().anyMatch(m -> site.equals(owner + "." + m.name + m.desc)), site);
        }
    }

    @Test
    void parseAndFallback(@TempDir Path directory) throws IOException {
        var path = directory.resolve("settings.json");
        var defaults = SovereigntySettings.defaults();
        assertEquals(defaults, SovereigntySettings.load(path));
        Files.writeString(path, "{\"sovereignty\":{\"protectedMethods\":[\"invalid\"]}}");
        assertEquals(defaults, SovereigntySettings.load(path));
        Files.writeString(path, "{\"sovereignty\":{\"protectedMethods\":[\"" + ENTITY + ".tick()V\"],\"trustedNamespaces\":[\"example\"]}}");
        var settings = SovereigntySettings.load(path);
        assertEquals(Set.of(ENTITY + ".tick()V"), settings.methods());
        assertTrue(settings.trusts("example/Allowed"));
        assertFalse(settings.trusts("examples/Other"));
    }

    @Test
    void guardsExternalCallbackOnly() {
        for (var type : List.of(CI, CI + "Returnable")) {
            for (var source : List.of("org.academy.Trusted", "example.Injection")) {
                boolean returning = !type.equals(CI);
                var node = owner(returning ? MAPPING : ENTITY);
                var handler = merged(node, source, "(L" + type + ";)V");
                var target = new MethodNode(Opcodes.ACC_PUBLIC, returning ? "isDown" : "tick", returning ? "()Z" : "()V", null, null);
                node.methods.add(target);
                var tail = new LabelNode();
                target.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, node.name, handler.name, handler.desc, false));
                target.instructions.add(new VarInsnNode(Opcodes.ALOAD, 1));
                target.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, type, "isCancelled", "()Z", false));
                target.instructions.add(new JumpInsnNode(Opcodes.IFEQ, tail));
                if (returning) {
                    target.instructions.add(new VarInsnNode(Opcodes.ALOAD, 1));
                    target.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, type, "getReturnValueZ", "()Z", false));
                }
                target.instructions.add(new InsnNode(returning ? Opcodes.IRETURN : Opcodes.RETURN));
                target.instructions.add(tail);
                boolean external = source.startsWith("example.");
                assertEquals(external ? 1 : 0, SovereigntyTransformer.apply(node, SovereigntySettings.defaults(), fields));
                assertEquals(external, calls(target, SovereigntyTransformer.GATE, "permitCancel"));
                assertEquals(0, SovereigntyTransformer.apply(node, SovereigntySettings.defaults(), fields));
            }
        }
    }

    @Test
    void filtersInheritedAndMergedWritesWithoutTouchingUnrelatedFields() {
        var node = owner(CLIENT_INPUT);
        var method = merged(node, "example.Setter", "()V");
        method.visitFieldInsn(Opcodes.PUTFIELD, CLIENT_INPUT, "keyPresses", "Lnet/minecraft/world/entity/player/Input;");
        method.visitFieldInsn(Opcodes.PUTFIELD, CLIENT_INPUT, "moveVector", "Lnet/minecraft/world/phys/Vec2;");
        method.visitFieldInsn(Opcodes.PUTFIELD, MAPPING, "clickCount", "I");
        method.visitFieldInsn(Opcodes.PUTFIELD, MAPPING, "isDown", "Z");
        method.visitFieldInsn(Opcodes.PUTFIELD, "example/Other", "clickCount", "I");
        assertEquals(4, SovereigntyTransformer.apply(node, SovereigntySettings.defaults(), fields));
        assertTrue(calls(method, SovereigntyTransformer.INPUT, "filterWrite"));
        assertEquals(0, SovereigntyTransformer.apply(node, SovereigntySettings.defaults(), fields));
    }

    @Test
    void indexesAndRedirectsExternalStateCalls() {
        var node = owner("example/Effect");
        var method = new MethodNode(Opcodes.ACC_PUBLIC, "apply", "()V", null, null);
        node.methods.add(method);
        method.visitFieldInsn(Opcodes.PUTFIELD, LIVING, "hurtTime", "I");
        method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, ENTITY, "setDeltaMovement", "(DDD)V", false);
        method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, ENTITY, "setDeltaMovement", "(Lnet/minecraft/world/phys/Vec3;)V", false);
        method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, LIVING, "stopUsingItem", "()V", false);
        var writer = new ClassWriter(0);
        node.accept(writer);
        var bytes = writer.toByteArray();
        var targets = new HashSet<String>();
        InputMutationIndex.inspect(bytes, new String(bytes, StandardCharsets.ISO_8859_1), targets);
        assertTrue(targets.contains(node.name));
        assertEquals(4, SovereigntyTransformer.apply(node, SovereigntySettings.defaults(), fields));
        for (var name : List.of("filterVelocity", "filterStop", "filterHurt"))
            assertTrue(calls(method, SovereigntyTransformer.MOTION, name));
    }
}
