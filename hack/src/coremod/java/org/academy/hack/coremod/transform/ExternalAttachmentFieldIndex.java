package org.academy.hack.coremod.transform;

import org.jspecify.annotations.Nullable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

final class ExternalAttachmentFieldIndex {
    static final Set<String> NUMERIC = Set.of("B", "S", "I", "J", "F", "D");
    private static final String ATTACHMENT = "net/neoforged/neoforge/attachment/AttachmentType";
    private static final Pattern STORAGE = Pattern.compile(ATTACHMENT + "<L([^;<]+);>");
    private final Set<String> storage = new HashSet<>();
    private final Map<String, Set<String>> accesses = new HashMap<>();

    void inspect(byte[] bytes, String constants) {
        if (constants.contains(ATTACHMENT)) {
            var matcher = STORAGE.matcher(constants);
            while (matcher.find()) {
                var type = matcher.group(1);
                if (type.indexOf('/') >= 0 && !type.startsWith("net/minecraft/")
                        && !type.startsWith("java/") && !type.startsWith("org/academy/")) {
                    storage.add(type);
                }
            }
        }
        if (!constants.contains("/")) return;
        var reader = new ClassReader(bytes);
        if (reader.getClassName().startsWith("org/academy/") || reader.getClassName().startsWith("net/minecraft/"))
            return;
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public @Nullable MethodVisitor visitMethod(int access, String name, String descriptor,
                                                       String signature, String[] exceptions) {
                if (name.startsWith("<")) return null;
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override
                    public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
                        if ((opcode == Opcodes.PUTFIELD || opcode == Opcodes.GETFIELD) && NUMERIC.contains(descriptor)) {
                            accesses.computeIfAbsent(reader.getClassName(), ignored -> new HashSet<>())
                                    .add(owner);
                        }
                    }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    Set<String> targets() {
        var result = new HashSet<>(storage);
        accesses.forEach((accessor, fields) -> {
            if (fields.stream().anyMatch(storage::contains)) result.add(accessor);
        });
        return Set.copyOf(result);
    }

    boolean storage(ClassNode node) {
        return storage.contains(node.name)
                && (node.access & (Opcodes.ACC_INTERFACE | Opcodes.ACC_ENUM | Opcodes.ACC_RECORD)) == 0
                && node.fields.stream().anyMatch(field -> (field.access
                & (Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_SYNTHETIC)) == 0 && NUMERIC.contains(field.desc));
    }

    boolean accessesStorage(FieldInsnNode field) {
        return storage.contains(field.owner) && NUMERIC.contains(field.desc);
    }
}
