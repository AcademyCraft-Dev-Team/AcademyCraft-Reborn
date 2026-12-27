package org.academy.hack.coremod.transform;

import org.jspecify.annotations.Nullable;
import org.objectweb.asm.*;

import java.util.HashSet;
import java.util.Set;

final class InputMutationIndex {
    private static final Set<String> BOUNDARIES = Set.of("net/minecraft/client/KeyboardHandler",
            "net/minecraft/client/MouseHandler", "net/minecraft/client/Camera", "net/minecraft/client/Minecraft",
            "net/minecraft/client/KeyMapping", TemporalInputTransformer.RUNTIME,
            "net/minecraft/client/player/Input", "net/minecraft/client/player/KeyboardInput");

    private static final Set<String> INPUT_FIELDS = new HashSet<>();
    private static final Set<String> INPUT_CONSTANTS = new HashSet<>();
    private static final Set<String> INPUT_SETTERS = new HashSet<>();

    static {
        INPUT_FIELDS.add("detached");
        INPUT_FIELDS.addAll(TemporalInputTransformer.INPUT_KEYS);
        INPUT_FIELDS.addAll(TemporalInputTransformer.INPUT_MOVEMENT);
        for (var name : INPUT_FIELDS) {
            INPUT_SETTERS.add("set" + Character.toUpperCase(name.charAt(0)) + name.substring(1));
            INPUT_CONSTANTS.add(String.valueOf((char) name.length()) + name);
        }
    }

    private InputMutationIndex() {}

    static Set<String> initialTargets() {
        return new HashSet<>(BOUNDARIES);
    }

    private static boolean containsInputField(String constants) {
        for (var constant : INPUT_CONSTANTS) {
            if (constants.contains(constant)) return true;
        }
        return false;
    }

    static void inspect(byte[] bytes, String constants, Set<String> targets) {
        if (!constants.contains("net/minecraft/client/Camera")
                && !constants.contains("org/spongepowered/asm/mixin/gen/Accessor")
                && !containsInputField(constants)
                && !constants.contains("clickCount") && !constants.contains("isDown") && !constants.contains("hurtTime")
                && !constants.contains("setDeltaMovement") && !constants.contains("stopUsingItem")) return;
        var reader = new ClassReader(bytes);
        var mixinTargets = new HashSet<String>();
        var writes = new boolean[1];
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override public @Nullable AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                if (!descriptor.equals("Lorg/spongepowered/asm/mixin/Mixin;")) return null;
                return new AnnotationVisitor(Opcodes.ASM9) {
                    @Override public @Nullable AnnotationVisitor visitArray(String name) {
                        if (!name.equals("value") && !name.equals("targets")) return null;
                        return new AnnotationVisitor(Opcodes.ASM9) {
                            @Override public void visit(String ignored, Object value) {
                                if (value instanceof Type type) mixinTargets.add(type.getInternalName());
                                else if (value instanceof String target) mixinTargets.add(target.replace('.', '/'));
                            }
                        };
                    }
                };
            }

            @Override public MethodVisitor visitMethod(int access, String name, String descriptor,
                                                       String signature, String[] exceptions) {
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
                        if (opcode != Opcodes.PUTFIELD) return;
                        if (TemporalInputTransformer.cameraField(owner, name)) writes[0] = true;
                        if (TemporalInputTransformer.inputField(name, descriptor)
                                || (name.equals("clickCount") || name.equals("hurtTime")) && descriptor.equals("I")
                                || name.equals("isDown") && descriptor.equals("Z")
                                || owner.equals("net/minecraft/client/Camera") && name.equals("detached") && descriptor.equals("Z"))
                            writes[0] = true;
                    }

                    @Override public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean itf) {
                        if (opcode == Opcodes.INVOKEVIRTUAL && (name.equals("setDeltaMovement") || name.equals("stopUsingItem")))
                            writes[0] = true;
                    }

                    @Override public @Nullable AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                        if (!descriptor.equals("Lorg/spongepowered/asm/mixin/gen/Accessor;")) return null;
                        if (INPUT_SETTERS.contains(name)) writes[0] = true;
                        return new AnnotationVisitor(Opcodes.ASM9) {
                            @Override public void visit(String key, Object value) {
                                if (key.equals("value") && INPUT_FIELDS.contains(value)) writes[0] = true;
                            }
                        };
                    }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (writes[0]) {
            if (mixinTargets.isEmpty()) targets.add(reader.getClassName());
            else targets.addAll(mixinTargets);
        }
    }
}
