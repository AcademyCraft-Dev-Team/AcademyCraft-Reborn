package org.academy.internal.coremod.transform;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.tree.*;

import java.lang.reflect.InvocationTargetException;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Executes the rewritten bytecode with small runtime doubles, without starting Minecraft. */
public class TemporalInputTransformerTest {
    private static final String INPUT = "net/minecraft/client/player/ClientInput";
    private static final String CAMERA = "net/minecraft/client/Camera";
    private static final String KEYS = "net/minecraft/world/entity/player/Input";
    private static final String VECTOR = "net/minecraft/world/phys/Vec2";
    private static final String KEY_EVENT = "net/minecraft/client/input/KeyEvent";
    private static final String BUTTON = "net/minecraft/client/input/MouseButtonInfo";
    private static final String HOOKS = Type.getInternalName(Hooks.class);

    @BeforeEach void reset() { Hooks.block = false; Hooks.opened = 0; Hooks.closed = 0; Hooks.body = 0; }

    @Test void fieldWritesKeepTheReceiverAndUseTheGuardedValue() throws Exception {
        var node = owner("fixture/ForeignWriter");
        write(node, "input", INPUT, "keyPresses", "L" + KEYS + ";");
        write(node, "vector", INPUT, "moveVector", "L" + VECTOR + ";");
        write(node, "detached", CAMERA, "detached", "Z");
        assertEquals(3, TemporalInputTransformer.apply(node));
        assertEquals(0, TemporalInputTransformer.apply(node), "reprocessing must not stack guards");
        var type = define(node);
        var input = new InputBox();
        var camera = new CameraBox();
        Object first = new Object(), second = new Object();
        type.getMethod("input", InputBox.class, Object.class).invoke(null, input, first);
        type.getMethod("vector", InputBox.class, Object.class).invoke(null, input, second);
        type.getMethod("detached", CameraBox.class, boolean.class).invoke(null, camera, true);
        assertSame(first, input.keyPresses);
        assertSame(second, input.moveVector);
        assertTrue(camera.detached);
        Hooks.block = true;
        type.getMethod("input", InputBox.class, Object.class).invoke(null, input, second);
        type.getMethod("vector", InputBox.class, Object.class).invoke(null, input, first);
        type.getMethod("detached", CameraBox.class, boolean.class).invoke(null, camera, false);
        assertSame(first, input.keyPresses);
        assertSame(second, input.moveVector);
        assertTrue(camera.detached);
    }

    @Test void keyboardScopeClosesOnEveryReturnAndPropagatesTheOriginalFailure() throws Exception {
        verifyRaw("net/minecraft/client/KeyboardHandler", "keyPress", "(JIL" + KEY_EVENT + ";)V", 3, true);
    }

    @Test void mouseScopeClosesOnEveryReturnAndPropagatesTheOriginalFailure() throws Exception {
        verifyRaw("net/minecraft/client/MouseHandler", "onButton", "(JL" + BUTTON + ";I)V", 4, false);
    }

    @Test void mouseScopeKeepsExistingHandlersAheadOfItsCatchAll() {
        var node = owner("net/minecraft/client/MouseHandler");
        var method = new MethodNode(Opcodes.ACC_PUBLIC, "onButton", "(JL" + BUTTON + ";I)V", null, null);
        var start = new LabelNode();
        var end = new LabelNode();
        method.instructions.add(start);
        method.instructions.add(new InsnNode(Opcodes.RETURN));
        method.instructions.add(end);
        method.instructions.add(new InsnNode(Opcodes.ATHROW));
        method.maxLocals = 5;
        var original = new TryCatchBlockNode(start, end, end, "java/lang/RuntimeException");
        method.tryCatchBlocks.add(original);
        node.methods.add(method);
        assertEquals(1, TemporalInputTransformer.apply(node));
        assertEquals(0, TemporalInputTransformer.apply(node));
        assertEquals(2, method.tryCatchBlocks.size());
        assertSame(original, method.tryCatchBlocks.getFirst());
        assertNull(method.tryCatchBlocks.getLast().type);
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
        // A replacement combat system exits without reaching any vanilla attack or swing.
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
        method.maxLocals = 5;
        node.methods.add(method);
        assertEquals(1, TemporalInputTransformer.apply(node));
        assertEquals(0, TemporalInputTransformer.apply(node));
        assertEquals(1, method.tryCatchBlocks.size());
        var type = define(node);
        Object sample = type.getConstructor().newInstance();
        var call = keyboard ? type.getMethod(methodName, long.class, int.class, Object.class)
                : type.getMethod(methodName, long.class, Object.class, int.class);
        for (int action : new int[]{0, 1, -1}) {
            Object[] args = keyboard ? new Object[]{9L, action, new Object()} : new Object[]{9L, new Object(), action};
            if (action < 0) assertSame(Hooks.FAILURE,
                    assertThrows(InvocationTargetException.class, () -> call.invoke(sample, args)).getCause());
            else call.invoke(sample, args);
        }
        assertEquals(3, Hooks.opened);
        assertEquals(3, Hooks.closed);
        assertEquals(2, Hooks.body);
        Hooks.block = true;
        if (keyboard) call.invoke(sample, 9L, 1, new Object());
        else call.invoke(sample, 9L, new Object(), 1);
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
        node.version = Opcodes.V25;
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
        // Camera itself is the generated class, while guard accepts Object for this entry-only check.
        String generated = "fixture/GeneratedInputTest";
        Map<String, String> names = Map.of(INPUT, Type.getInternalName(InputBox.class),
                CAMERA, node.name.equals(CAMERA) ? generated : Type.getInternalName(CameraBox.class),
                KEYS, "java/lang/Object", VECTOR, "java/lang/Object", KEY_EVENT, "java/lang/Object",
                BUTTON, "java/lang/Object", TemporalInputTransformer.RUNTIME, HOOKS,
                TemporalInputTransformer.RUNTIME + "$InputBoundaryScope", Type.getInternalName(Scope.class),
                TemporalInputTransformer.ATTACK_INPUT, HOOKS);
        for (var method : node.methods) for (var instruction : method.instructions)
            if (instruction instanceof MethodInsnNode call && call.owner.equals(TemporalInputTransformer.ATTACK_INPUT))
                call.desc = "(Ljava/lang/Object;)V";
        if (node.name.equals(CAMERA)) for (var method : node.methods) for (var instruction : method.instructions)
            if (instruction instanceof MethodInsnNode call && call.name.equals("shouldBlockCameraMutation"))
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

    public static final class InputBox { public Object keyPresses; public Object moveVector; }
    public static final class CameraBox { public boolean detached; }
    public static final class Scope {
        public boolean consumed() { return Hooks.block; }
        public void close() { Hooks.closed++; }
        public void abort() { Hooks.closed++; }
    }
    public static final class Hooks {
        static boolean block;
        static int opened, closed, body;
        static final RuntimeException FAILURE = new IllegalArgumentException("original failure");
        public static Scope beginKeyboardInput(long handle, int action, Object event) { opened++; return new Scope(); }
        public static Scope beginMouseInput(long handle, Object event, int action) { opened++; return new Scope(); }
        public static Object guardInputWrite(InputBox input, Object value) { return block ? input.keyPresses : value; }
        public static Object guardMoveVectorWrite(InputBox input, Object value) { return block ? input.moveVector : value; }
        public static boolean guardCameraDetached(CameraBox camera, boolean value) { return block ? camera.detached : value; }
        public static boolean shouldBlockCameraMutation(Object camera) { return block; }
        public static void handleKeybinds(Object minecraft) { body++; }
        public static void body(int action) { body++; if (action < 0) throw FAILURE; }
    }
}
