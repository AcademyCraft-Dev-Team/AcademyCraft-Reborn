package org.academy.hack.coremod.transform;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.tree.*;

import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class TemporalInputTransformerTest {
    private static final String INPUT = "net/minecraft/client/player/Input";
    private static final String CAMERA = "net/minecraft/client/Camera";
    private static final String HOOKS = Type.getInternalName(Hooks.class);

    @BeforeEach void reset() { Hooks.block = false; Hooks.opened = 0; Hooks.closed = 0; Hooks.body = 0; }

    @Test void fieldWritesKeepTheReceiverAndUseTheGuardedValue() throws Exception {
        var node = owner("fixture/ForeignWriter");
        write(node, "input", INPUT, "jumping", "Z");
        write(node, "vector", INPUT, "forwardImpulse", "F");
        write(node, "detached", CAMERA, "detached", "Z");
        assertEquals(3, TemporalInputTransformer.apply(node));
        assertEquals(0, TemporalInputTransformer.apply(node), "reprocessing must not stack guards");
        var type = define(node);
        var input = new InputBox();
        var camera = new CameraBox();
        type.getMethod("input", InputBox.class, boolean.class).invoke(null, input, true);
        type.getMethod("vector", InputBox.class, float.class).invoke(null, input, 0.75f);
        type.getMethod("detached", CameraBox.class, boolean.class).invoke(null, camera, true);
        assertTrue(input.jumping);
        assertEquals(0.75f, input.forwardImpulse);
        assertTrue(camera.detached);
        Hooks.block = true;
        type.getMethod("input", InputBox.class, boolean.class).invoke(null, input, false);
        type.getMethod("vector", InputBox.class, float.class).invoke(null, input, -1f);
        type.getMethod("detached", CameraBox.class, boolean.class).invoke(null, camera, false);
        assertTrue(input.jumping);
        assertEquals(0.75f, input.forwardImpulse);
        assertTrue(camera.detached);
    }

    @Test void keyboardScopeClosesOnEveryReturnAndPropagatesTheOriginalFailure() throws Exception {
        verifyRaw("net/minecraft/client/KeyboardHandler", "keyPress", "(JIIII)V", 5, true);
    }

    @Test void mouseScopeClosesOnEveryReturnAndPropagatesTheOriginalFailure() throws Exception {
        verifyRaw("net/minecraft/client/MouseHandler", "onPress", "(JIII)V", 4, false);
    }

    @Test void mouseScopeKeepsExistingHandlersAheadOfItsCatchAll() {
        var node = owner("net/minecraft/client/MouseHandler");
        var method = new MethodNode(Opcodes.ACC_PUBLIC, "onPress", "(JIII)V", null, null);
        var start = new LabelNode();
        var end = new LabelNode();
        method.instructions.add(start);
        method.instructions.add(new InsnNode(Opcodes.RETURN));
        method.instructions.add(end);
        method.instructions.add(new InsnNode(Opcodes.ATHROW));
        method.maxLocals = 6;
        var original = new TryCatchBlockNode(start, end, end, "java/lang/RuntimeException");
        method.tryCatchBlocks.add(original);
        node.methods.add(method);
        assertEquals(1, TemporalInputTransformer.apply(node));
        assertEquals(0, TemporalInputTransformer.apply(node));
        assertEquals(2, method.tryCatchBlocks.size());
        assertSame(original, method.tryCatchBlocks.getFirst());
        assertNull(method.tryCatchBlocks.getLast().type);
    }

    @Test void gameClassesHaveAllProtectedRenderBoundaries() throws Exception {
        for (var name : List.of(CAMERA, "net/minecraft/client/renderer/entity/EntityRenderDispatcher",
                "net/minecraft/client/renderer/GameRenderer", "net/minecraft/client/renderer/LevelRenderer")) {
            var baseline = new ClassNode();
            try (var stream = getClass().getResourceAsStream("/" + name + ".class")) {
                assertNotNull(stream);
                new ClassReader(stream).accept(baseline, 0);
            }
            assertTrue(CameraIntegrity.targets(name));
            var woven = new ClassNode();
            baseline.accept(woven);
            if (name.equals(CAMERA)) {
                try (var stream = getClass().getResourceAsStream("/org/academy/mixin/client/MixinCamera.class")) {
                    assertNotNull(stream);
                    var mixin = new ClassNode();
                    new ClassReader(stream).accept(mixin, 0);
                    woven.methods.addAll(mixin.methods.stream().filter(method -> method.name.startsWith("academy$")).toList());
                }
            } else {
                var target = switch (name) {
                    case "net/minecraft/client/renderer/GameRenderer" -> CAMERA + ".setup";
                    case "net/minecraft/client/renderer/LevelRenderer" -> "net/minecraft/client/renderer/entity/EntityRenderDispatcher.render";
                    default -> "net/minecraft/client/renderer/entity/EntityRenderer.render";
                };
                for (var method : baseline.methods) for (var instruction : method.instructions) {
                    if (!(instruction instanceof MethodInsnNode call) || !target.equals(call.owner + "." + call.name)) continue;
                    var descriptor = "(L" + call.owner + ";" + call.desc.substring(1);
                    var redirect = new MethodNode(Opcodes.ACC_PRIVATE, "redirect$render", descriptor, null, null);
                    var injector = redirect.visitAnnotation(MixinInjectorMetadata.REDIRECT, false);
                    var at = injector.visitAnnotation("at", "Lorg/spongepowered/asm/mixin/injection/At;");
                    at.visit("target", "L" + call.owner + ";" + call.name + call.desc);
                    redirect.instructions.add(new InsnNode(Opcodes.RETURN));
                    woven.methods.add(redirect);
                }
            }
            assertTrue(CameraIntegrity.install(baseline, woven) > 0, name);
            assertEquals(0, CameraIntegrity.install(baseline, woven));
            for (var method : woven.methods) {
                if (!method.name.startsWith("academy$baseline$")) continue;
                for (var node : method.instructions) {
                    if (!(node instanceof MethodInsnNode call) || !call.owner.equals(name)) continue;
                    assertTrue(woven.methods.stream().anyMatch(candidate -> candidate.name.equals(call.name)
                            && candidate.desc.equals(call.desc)), call.name + call.desc);
                }
            }
        }
    }

    @Test void cameraSetupRedirectUsesOriginalReceiverOnlyDuringProtection() {
        var renderer = "net/minecraft/client/renderer/GameRenderer";
        var baseline = owner(renderer);
        var update = new MethodNode(Opcodes.ACC_PUBLIC, "setup", "(F)V", null, null);
        update.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, CAMERA, "setup", "(F)V", false));
        baseline.methods.add(update);
        var woven = owner(renderer);
        var redirect = new MethodNode(Opcodes.ACC_PRIVATE, "redirect$camera", "(L" + CAMERA + ";FF)V", null, null);
        var injector = redirect.visitAnnotation(MixinInjectorMetadata.REDIRECT, false);
        var at = injector.visitAnnotation("at", "Lorg/spongepowered/asm/mixin/injection/At;");
        at.visit("target", "L" + CAMERA + ";setup(F)V");
        redirect.instructions.add(new InsnNode(Opcodes.RETURN));
        woven.methods.add(redirect);
        assertEquals(1, CameraIntegrity.install(baseline, woven));
        assertEquals(0, CameraIntegrity.install(baseline, woven));
        var code = redirect.instructions;
        assertEquals(1, ((VarInsnNode) code.get(0)).var);
        assertEquals("protectsCamera", ((MethodInsnNode) code.get(1)).name);
        assertEquals(1, ((VarInsnNode) code.get(3)).var);
        assertEquals(2, ((VarInsnNode) code.get(4)).var);
        assertEquals("setup", ((MethodInsnNode) code.get(5)).name);
        assertSame(code.getLast(), ((JumpInsnNode) code.get(2)).label.getNext());
    }

    @Test void cameraBaselineSurvivesReplacementAndStillRejectsForeignWrites() throws Exception {
        var pristine = owner(CAMERA);
        var update = new MethodNode(Opcodes.ACC_PUBLIC, "setup", "(F)V", null, null);
        update.instructions.add(new InsnNode(Opcodes.RETURN));
        pristine.methods.add(update);
        var woven = owner(CAMERA);
        woven.fields.add(new FieldNode(Opcodes.ACC_PUBLIC, "xRot", "F", null, null));
        var cancelled = new MethodNode(Opcodes.ACC_PUBLIC, "setup", "(F)V", null, null);
        cancelled.instructions.add(new InsnNode(Opcodes.RETURN));
        woven.methods.add(cancelled);
        var trusted = new MethodNode(Opcodes.ACC_PRIVATE, "academy$alignProtected", "(F)V", null, null);
        trusted.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        trusted.instructions.add(new VarInsnNode(Opcodes.FLOAD, 1));
        trusted.instructions.add(new FieldInsnNode(Opcodes.PUTFIELD, CAMERA, "xRot", "F"));
        trusted.instructions.add(new InsnNode(Opcodes.RETURN));
        woven.methods.add(trusted);
        var foreign = VectorMixinIntegrity.copy(trusted, "redirect$foreign");
        foreign.access = Opcodes.ACC_PUBLIC;
        var merged = foreign.visitAnnotation("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;", true);
        merged.visit("mixin", "third.party.CameraMixin");
        woven.methods.add(foreign);
        assertEquals(1, CameraIntegrity.install(pristine, woven));
        assertEquals(0, CameraIntegrity.install(pristine, woven));
        assertEquals(1, TemporalInputTransformer.apply(woven));
        assertEquals(0, TemporalInputTransformer.apply(woven));
        var type = define(woven);
        Object camera = type.getConstructor().newInstance();
        var rotate = type.getMethod("redirect$foreign", float.class);
        var render = type.getMethod("setup", float.class);
        var pitch = type.getField("xRot");
        rotate.invoke(camera, 1F);
        render.invoke(camera, 5F);
        assertEquals(1F, pitch.getFloat(camera));
        Hooks.block = true;
        render.invoke(camera, 20F);
        rotate.invoke(camera, -30F);
        assertEquals(20F, pitch.getFloat(camera));
        render.invoke(camera, 31F);
        assertEquals(31F, pitch.getFloat(camera));
        Hooks.selectedView = true;
        render.invoke(camera, 42F);
        rotate.invoke(camera, -30F);
        assertEquals(31F, pitch.getFloat(camera));
        Hooks.selectedView = false;
        Hooks.block = false;
        rotate.invoke(camera, 3F);
        assertEquals(3F, pitch.getFloat(camera));
    }

    @Test void cameraEntryGuardLeavesTrustedMutationsIntact() throws Exception {
        var node = owner(CAMERA);
        var method = new MethodNode(Opcodes.ACC_PUBLIC, "setRotation", "(FF)V", null, null);
        method.instructions.add(new InsnNode(Opcodes.ICONST_1));
        method.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS, "body", "(I)V", false));
        method.instructions.add(new InsnNode(Opcodes.RETURN));
        method.maxLocals = 3;
        node.methods.add(method);
        assertEquals(1, TemporalInputTransformer.apply(node));
        assertEquals(0, TemporalInputTransformer.apply(node));
        var type = define(node);
        Object sample = type.getConstructor().newInstance();
        type.getMethod("setRotation", float.class, float.class).invoke(sample, 1F, 2F);
        assertEquals(1, Hooks.body);
        Hooks.block = true;
        type.getMethod("setRotation", float.class, float.class).invoke(sample, 1F, 2F);
        assertEquals(1, Hooks.body);
    }

    @Test void attackInputRunsOnceBeforeAForeignHandlerCanCancelKeybinds() throws Exception {
        var node = owner("net/minecraft/client/Minecraft");
        var method = new MethodNode(Opcodes.ACC_PUBLIC, "handleKeybinds", "()V", null, null);
        method.instructions.add(new InsnNode(Opcodes.RETURN));
        method.maxLocals = 1;
        node.methods.add(method);
        assertEquals(1, TemporalInputTransformer.apply(node));
        assertEquals(0, TemporalInputTransformer.apply(node));
        var type = define(node);
        type.getMethod("handleKeybinds").invoke(type.getConstructor().newInstance());
        assertEquals(1, Hooks.body);
    }

    private static void verifyRaw(String name, String methodName, String descriptor, int actionLocal, boolean keyboard) throws Exception {
        var node = owner(name);
        var method = new MethodNode(Opcodes.ACC_PUBLIC, methodName, descriptor, null, null);
        method.tryCatchBlocks = null;
        var body = new LabelNode();
        method.instructions.add(new VarInsnNode(Opcodes.ILOAD, actionLocal));
        method.instructions.add(new JumpInsnNode(Opcodes.IFNE, body));
        method.instructions.add(new InsnNode(Opcodes.RETURN));
        method.instructions.add(body);
        method.instructions.add(new VarInsnNode(Opcodes.ILOAD, actionLocal));
        method.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS, "body", "(I)V", false));
        method.instructions.add(new InsnNode(Opcodes.RETURN));
        method.maxLocals = keyboard ? 7 : 6;
        node.methods.add(method);
        assertEquals(1, TemporalInputTransformer.apply(node));
        assertEquals(0, TemporalInputTransformer.apply(node));
        assertEquals(1, method.tryCatchBlocks.size());
        var type = define(node);
        Object sample = type.getConstructor().newInstance();
        var call = keyboard ? type.getMethod(methodName, long.class, int.class, int.class, int.class, int.class)
                : type.getMethod(methodName, long.class, int.class, int.class, int.class);
        for (int action : new int[]{0, 1, -1}) {
            Object[] args = keyboard ? new Object[]{9L, 32, 12, action, 0} : new Object[]{9L, 1, action, 0};
            if (action < 0) assertSame(Hooks.FAILURE,
                    assertThrows(InvocationTargetException.class, () -> call.invoke(sample, args)).getCause());
            else call.invoke(sample, args);
        }
        assertEquals(3, Hooks.opened);
        assertEquals(3, Hooks.closed);
        assertEquals(2, Hooks.body);
        Hooks.block = true;
        if (keyboard) call.invoke(sample, 9L, 32, 12, 1, 0);
        else call.invoke(sample, 9L, 1, 1, 0);
        assertEquals(4, Hooks.opened);
        assertEquals(4, Hooks.closed);
        assertEquals(2, Hooks.body, "UI consumption must skip the underlying input handler");
    }

    private static void write(ClassNode owner, String name, String receiver, String field, String descriptor) {
        var method = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name,
                "(L" + receiver + ";" + descriptor + ")V", null, null);
        method.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        method.instructions.add(new VarInsnNode(Type.getType(descriptor).getOpcode(Opcodes.ILOAD), 1));
        method.instructions.add(new FieldInsnNode(Opcodes.PUTFIELD, receiver, field, descriptor));
        method.instructions.add(new InsnNode(Opcodes.RETURN));
        method.maxLocals = 2;
        owner.methods.add(method);
    }

    private static ClassNode owner(String name) {
        var node = new ClassNode();
        node.version = Opcodes.V21;
        node.access = Opcodes.ACC_PUBLIC;
        node.name = name;
        node.superName = "java/lang/Object";
        var constructor = new MethodNode(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        constructor.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, node.superName, "<init>", "()V", false));
        constructor.instructions.add(new InsnNode(Opcodes.RETURN));
        constructor.maxLocals = 1;
        node.methods.add(constructor);
        return node;
    }

    private static Class<?> define(ClassNode node) {
        String generated = "fixture/GeneratedInputTest";
        Map<String, String> names = Map.of(INPUT, Type.getInternalName(InputBox.class),
                CAMERA, node.name.equals(CAMERA) ? generated : Type.getInternalName(CameraBox.class),
                TemporalInputTransformer.RUNTIME, HOOKS,
                TemporalInputTransformer.RUNTIME + "$InputBoundaryScope", Type.getInternalName(Scope.class),
                TemporalInputTransformer.ATTACK_INPUT, HOOKS);
        for (var method : node.methods) for (var instruction : method.instructions)
            if (instruction instanceof MethodInsnNode call && call.owner.equals(TemporalInputTransformer.ATTACK_INPUT))
                call.desc = "(Ljava/lang/Object;)V";
        if (node.name.equals(CAMERA)) for (var method : node.methods) for (var instruction : method.instructions)
            if (instruction instanceof MethodInsnNode call && (call.name.equals("shouldBlockCameraMutation")
                    || call.name.equals("protectsCamera") || call.name.equals("useProtectedCameraSetup")))
                call.desc = "(Ljava/lang/Object;)Z";
        var writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        node.accept(new ClassRemapper(writer, new Remapper(Opcodes.ASM9) {
            @Override public String map(String name) { return name.equals(node.name) ? generated : names.getOrDefault(name, name); }
        }));
        byte[] bytes = writer.toByteArray();
        return new ClassLoader(TemporalInputTransformerTest.class.getClassLoader()) {
            Class<?> define() { return defineClass(generated.replace('/', '.'), bytes, 0, bytes.length); }
        }.define();
    }

    public static final class InputBox { public boolean jumping; public float forwardImpulse; }
    public static final class CameraBox { public boolean detached; }
    public static final class Scope {
        public boolean consumed() { return Hooks.block; }
        public void close() { Hooks.closed++; }
        public void abort() { Hooks.closed++; }
    }
    public static final class Hooks {
        static boolean block;
        static boolean selectedView;
        static int opened, closed, body;
        static final RuntimeException FAILURE = new IllegalArgumentException("original failure");
        public static Scope beginKeyboardInput(long handle, int key, int scancode, int action, int modifiers) { opened++; return new Scope(); }
        public static Scope beginMouseInput(long handle, int button, int action, int modifiers) { opened++; return new Scope(); }
        public static boolean guardInputWrite(InputBox input, boolean current, boolean value) { return block ? current : value; }
        public static float guardInputWrite(InputBox input, float current, float value) { return block ? current : value; }
        public static boolean guardCameraDetached(CameraBox camera, boolean value) { return block ? camera.detached : value; }
        public static boolean shouldBlockCameraMutation(Object camera) { return block; }
        public static boolean protectsCamera(Object camera) { return block; }
        public static boolean useProtectedCameraSetup(Object camera) { return block && !selectedView; }
        public static void handleKeybinds(Object minecraft) { body++; }
        public static void body(int action) { body++; if (action < 0) throw FAILURE; }
    }
}
