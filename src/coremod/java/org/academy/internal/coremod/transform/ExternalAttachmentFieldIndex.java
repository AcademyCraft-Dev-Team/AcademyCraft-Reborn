package org.academy.internal.coremod.transform;

import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Indexes concrete mutable storage types appearing in NeoForge AttachmentType signatures. */
final class ExternalAttachmentFieldIndex {
    private static final Logger LOGGER = LoggerFactory.getLogger(ExternalAttachmentFieldIndex.class);
    private static final String ATTACHMENT = "net/neoforged/neoforge/attachment/AttachmentType";
    private static final Pattern STORAGE = Pattern.compile(ATTACHMENT + "<L([^;<]+);>");
    static final Set<String> NUMERIC = Set.of("B", "S", "I", "J", "F", "D");

    private final Set<String> storage = new HashSet<>();
    private final Map<String, Set<VectorHealthFieldIndex.FieldKey>> accesses = new HashMap<>();

    static ExternalAttachmentFieldIndex load() {
        var index = new ExternalAttachmentFieldIndex();
        for (var file : FMLLoader.getCurrent().getLoadingModList().getModFiles()) {
            file.getFile().getContents().visitContent((path, resource) -> {
                if (!path.endsWith(".class")) return;
                try {
                    var bytes = resource.readAllBytes();
                    index.inspect(bytes, new String(bytes, StandardCharsets.ISO_8859_1));
                } catch (IOException | IllegalArgumentException error) {
                    LOGGER.warn("Could not index external attachment fields in {}", path, error);
                }
            });
        }
        return index;
    }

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
        if (reader.getClassName().startsWith("org/academy/") || reader.getClassName().startsWith("net/minecraft/")) return;
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor,
                                                               String signature, String[] exceptions) {
                if (name.startsWith("<")) return null;
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override
                    public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
                        if ((opcode == Opcodes.PUTFIELD || opcode == Opcodes.GETFIELD) && NUMERIC.contains(descriptor)) {
                            accesses.computeIfAbsent(reader.getClassName(), ignored -> new HashSet<>())
                                    .add(new VectorHealthFieldIndex.FieldKey(owner, name, descriptor));
                        }
                    }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    Set<String> targets() {
        var result = new HashSet<>(storage);
        accesses.forEach((accessor, fields) -> {
            if (fields.stream().anyMatch(field -> storage.contains(field.owner()))) result.add(accessor);
        });
        return Set.copyOf(result);
    }

    boolean storage(ClassNode node) {
        return storage.contains(node.name)
                && (node.access & (Opcodes.ACC_INTERFACE | Opcodes.ACC_ENUM | Opcodes.ACC_RECORD)) == 0
                && node.fields.stream().anyMatch(field -> (field.access
                & (Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_SYNTHETIC)) == 0 && NUMERIC.contains(field.desc));
    }

    boolean writesStorage(FieldInsnNode field) {
        return accessesStorage(field);
    }

    boolean accessesStorage(FieldInsnNode field) {
        return storage.contains(field.owner) && NUMERIC.contains(field.desc);
    }
}
