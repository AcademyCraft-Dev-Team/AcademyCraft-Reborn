package org.academy.hack.coremod.transform;

import org.jspecify.annotations.Nullable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.UnaryOperator;

public final class VectorVitalityInstrumentation {
    private static volatile @Nullable VectorHealthFieldIndex index;

    private VectorVitalityInstrumentation() {
    }

    static void publish(VectorHealthFieldIndex value) {
        index = value;
    }

    public static Map<String, Object> newSession() {
        var current = index;
        if (current == null) throw new IllegalStateException("Load-time vitality analysis is not ready");
        var session = new Session(current.copy());
        return Map.of("discover", (Function<Map<String, byte[]>, Map<String, Set<String>>>) session::discover,
                "transform", (UnaryOperator<byte[]>) session::transform);
    }

    private static byte @Nullable [] rewrite(byte[] bytes, Map<VectorHealthFieldIndex.FieldKey, Integer> policies) {
        var node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        int changed = VectorHealthFieldTransformer.apply(node,
                field -> policies.containsKey(new VectorHealthFieldIndex.FieldKey(field.owner, field.name, field.desc)),
                field -> policies.getOrDefault(new VectorHealthFieldIndex.FieldKey(field.owner, field.name, field.desc), 0));
        if (changed == 0) return null;
        var writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    private record Session(VectorHealthFieldIndex metadata) {
        synchronized Map<String, Set<String>> discover(Map<String, byte[]> captured) {
            for (var bytes : captured.values()) metadata.inspect(bytes);
            if (!captured.isEmpty()) metadata.finish();
            return Map.of("targets", metadata.targets(), "known", metadata.knownTypes());
        }

        byte @Nullable [] transform(byte[] bytes) {
            return rewrite(bytes, metadata.policies());
        }
    }
}
