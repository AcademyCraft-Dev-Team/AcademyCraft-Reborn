package org.academy.internal.coremod.transform;

import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/** One startup resource index; unrelated classes never enter the input transformer. */
final class InputMutationIndex {
    private static final Logger LOGGER = LoggerFactory.getLogger(InputMutationIndex.class);
    private static final Set<String> BOUNDARIES = Set.of("net/minecraft/client/KeyboardHandler",
            "net/minecraft/client/MouseHandler", "net/minecraft/client/Camera", "net/minecraft/client/Minecraft",
            "net/minecraft/client/KeyMapping",
            "net/minecraft/client/player/ClientInput", "net/minecraft/client/player/KeyboardInput");

    private InputMutationIndex() {}

    static Set<String> load() {
        var targets = new HashSet<>(BOUNDARIES);
        long started = System.nanoTime();
        for (var file : FMLLoader.getCurrent().getLoadingModList().getModFiles()) {
            file.getFile().getContents().visitContent((path, resource) -> {
                if (!path.endsWith(".class") || !TemporalInputTransformer.candidate(path)) return;
                try { inspect(resource.readAllBytes(), targets); }
                catch (java.io.IOException | IllegalArgumentException unavailable) {
                    LOGGER.warn("Could not index input operations in {}", path, unavailable);
                }
            });
        }
        LOGGER.info("Indexed {} input mutation classes at startup in {} ms", targets.size(),
                (System.nanoTime() - started) / 1_000_000L);
        return Set.copyOf(targets);
    }

    static void inspect(byte[] bytes, Set<String> targets) {
        // Avoid visiting method bodies when their constant pool cannot contain a relevant field.
        var constants = new String(bytes, StandardCharsets.ISO_8859_1);
        if (!constants.contains("keyPresses") && !constants.contains("moveVector") && !constants.contains("detached")
                && !constants.contains("setKeyPresses") && !constants.contains("setMoveVector") && !constants.contains("setDetached")) return;
        var reader = new ClassReader(bytes);
        var mixinTargets = new HashSet<String>();
        var writes = new boolean[1];
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                if (!descriptor.equals("Lorg/spongepowered/asm/mixin/Mixin;")) return null;
                return new AnnotationVisitor(Opcodes.ASM9) {
                    @Override public AnnotationVisitor visitArray(String name) {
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
                        if (name.equals("keyPresses") && descriptor.equals("Lnet/minecraft/world/entity/player/Input;")
                                || name.equals("moveVector") && descriptor.equals("Lnet/minecraft/world/phys/Vec2;")
                                || owner.equals("net/minecraft/client/Camera") && name.equals("detached") && descriptor.equals("Z"))
                            writes[0] = true;
                    }

                    @Override public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                        if (!descriptor.equals("Lorg/spongepowered/asm/mixin/gen/Accessor;")) return null;
                        if (Set.of("setKeyPresses", "setMoveVector", "setDetached").contains(name)) writes[0] = true;
                        return new AnnotationVisitor(Opcodes.ASM9) {
                            @Override public void visit(String key, Object value) {
                                if (key.equals("value") && Set.of("keyPresses", "moveVector", "detached").contains(value)) writes[0] = true;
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
