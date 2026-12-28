package org.academy.internal.coremod.transform;

import net.neoforged.neoforgespi.transformation.BytecodeProvider;
import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Mixin removes injector annotations after application; recover them from the original bytecode. */
final class MixinInjectorMetadata {
    static final String REDIRECT = "Lorg/spongepowered/asm/mixin/injection/Redirect;";
    private static final String MERGED = "Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;";
    private static final String RENAMED = "Lorg/spongepowered/asm/mixin/transformer/meta/MixinRenamed;";
    private final BytecodeProvider bytecode;
    private final Map<String, ClassNode> sources = new ConcurrentHashMap<>();

    MixinInjectorMetadata() { this(MixinInjectorMetadata::readSource); }
    MixinInjectorMetadata(BytecodeProvider bytecode) { this.bytecode = bytecode; }

    static Optional<String> mergedSource(MethodNode method) {
        var annotation = annotation(method.visibleAnnotations, MERGED);
        if (annotation == null) annotation = annotation(method.invisibleAnnotations, MERGED);
        return Optional.ofNullable(string(annotation, "mixin"));
    }

    private static byte[] readSource(String name) throws ClassNotFoundException {
        // The transformation BytecodeProvider rejects Mixin classes as runtime class loads.
        // Read the unique original mod resource directly instead of entering that pipeline.
        try {
            String path = name.replace('.', '/') + ".class";
            var files = FMLLoader.getCurrent().getLoadingModList().getModFiles().stream()
                    .filter(file -> file.getFile().getContents().containsFile(path)).toList();
            if (files.size() != 1) throw new ClassNotFoundException("Ambiguous or absent Mixin resource: " + name);
            try (var stream = files.getFirst().getFile().getContents().openFile(path)) {
                if (stream == null) throw new ClassNotFoundException(name);
                return stream.readAllBytes();
            }
        } catch (IOException | RuntimeException unavailable) {
            throw new ClassNotFoundException(name, unavailable);
        }
    }

    AnnotationNode find(ClassNode target, MethodNode handler) {
        var direct = direct(handler);
        if (direct != null) return direct;
        String source = string(annotation(handler.visibleAnnotations, MERGED), "mixin");
        if (source == null) return null;
        var original = sources.computeIfAbsent(source, name -> {
            var node = new ClassNode();
            try {
                new ClassReader(bytecode.getByteCode(name)).accept(node,
                        ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            } catch (ClassNotFoundException unavailable) { }
            return node;
        });
        String renamed = string(annotation(handler.visibleAnnotations, RENAMED), "originalName");
        var matches = new ArrayList<AnnotationNode>();
        for (var method : original.methods) {
            String descriptor = method.desc.replace("L" + source.replace('.', '/') + ";", "L" + target.name + ";");
            if (!descriptor.equals(handler.desc)) continue;
            if (renamed != null ? !renamed.equals(method.name)
                    : !handler.name.equals(method.name) && !handler.name.endsWith("$" + method.name)) continue;
            var candidate = direct(method);
            if (candidate != null) matches.add(candidate);
        }
        return matches.size() == 1 ? matches.getFirst() : null;
    }

    static boolean condition(AnnotationNode annotation) {
        return annotation != null && (annotation.desc.equals("Lcom/llamalad7/mixinextras/injector/WrapWithCondition;")
                || annotation.desc.equals("Lcom/llamalad7/mixinextras/injector/v2/WrapWithCondition;"));
    }

    static AnnotationNode direct(MethodNode method) {
        for (var annotations : List.of(method.visibleAnnotations == null ? List.<AnnotationNode>of() : method.visibleAnnotations,
                method.invisibleAnnotations == null ? List.<AnnotationNode>of() : method.invisibleAnnotations)) {
            for (var annotation : annotations) if (condition(annotation) || annotation.desc.equals(REDIRECT)) return annotation;
        }
        return null;
    }

    static Object value(AnnotationNode annotation, String key) {
        if (annotation != null && annotation.values != null) for (int i = 0; i + 1 < annotation.values.size(); i += 2)
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        return null;
    }

    static String string(AnnotationNode annotation, String key) {
        Object value = value(annotation, key);
        return value instanceof String string ? string : null;
    }

    private static AnnotationNode annotation(List<AnnotationNode> annotations, String descriptor) {
        if (annotations != null) for (var annotation : annotations) if (annotation.desc.equals(descriptor)) return annotation;
        return null;
    }
}
