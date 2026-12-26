package org.academy.internal.common.authority;

import org.academy.AcademyCraft;
import org.jspecify.annotations.NonNull;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.transformer.meta.MixinMerged;

import java.lang.invoke.MethodType;
import java.net.JarURLConnection;
import java.net.URL;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** Artifact ownership for runtime mutations; merged handlers retain their original Mixin owner. */
public final class CallerAuthority {
    private static final StackWalker WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private static final Origin UNKNOWN = new Origin("");
    private static final Origin ACADEMY = new Origin("academy-owned-artifact");
    private static final Set<String> ACADEMY_ROOTS = academyRoots();
    private static final Set<String> ACADEMY_ARTIFACTS = academyArtifacts();
    private static final Map<String, Long> LAST_REJECTIONS = new ConcurrentHashMap<>();
    private static final ClassValue<Map<String, String>> MERGED_METHODS = new ClassValue<>() {
        @Override protected Map<String, String> computeValue(Class<?> type) {
            var result = new HashMap<String, String>();
            try {
                for (var method : type.getDeclaredMethods()) {
                    var merged = method.getDeclaredAnnotation(MixinMerged.class);
                    if (merged == null) continue;
                    result.put(method.getName() + MethodType.methodType(method.getReturnType(),
                            method.getParameterTypes()).descriptorString(), merged.mixin());
                }
            } catch (LinkageError | SecurityException error) {
                // An unreadable signature must not silently make merged code look native.
                return Map.of("*", "");
            }
            return Map.copyOf(result);
        }
    };
    private static final ClassValue<Map<String, Origin>> MERGED_ORIGINS = new ClassValue<>() {
        @Override protected Map<String, Origin> computeValue(@NonNull Class<?> type) {
            var result = new HashMap<String, Origin>();
            MERGED_METHODS.get(type).values().forEach(name ->
                    result.computeIfAbsent(name, ignored -> mixinOrigin(type, name)));
            return Map.copyOf(result);
        }
    };
    private static final ClassValue<Origin> CLASS_ORIGINS = new ClassValue<>() {
        @Override protected Origin computeValue(Class<?> type) {
            try {
                var domain = type.getProtectionDomain();
                var source = domain == null ? null : domain.getCodeSource();
                var location = source == null ? null : source.getLocation();
                var sourceKey = normalize(location);
                if (!sourceKey.isEmpty() && ACADEMY_ARTIFACTS.contains(sourceKey)) return ACADEMY;
                return sourceKey.isEmpty() ? UNKNOWN : new Origin(sourceKey);
            } catch (SecurityException error) {
                return UNKNOWN;
            }
        }
    };
    private static final ClassValue<Map<String, Set<String>>> MERGED_REDIRECTS = new ClassValue<>() {
        @Override protected Map<String, Set<String>> computeValue(@NonNull Class<?> type) {
            var result = new HashMap<String, Set<String>>();
            MERGED_METHODS.get(type).forEach((signature, mixin) -> {
                if (mixin.isEmpty()) return;
                var path = mixin.replace('.', '/') + ".class";
                var loader = type.getClassLoader();
                try (var stream = loader == null ? ClassLoader.getSystemResourceAsStream(path)
                        : loader.getResourceAsStream(path)) {
                    if (stream == null) return;
                    var node = new ClassNode();
                    new ClassReader(stream).accept(node,
                            ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                    for (var method : node.methods) {
                        if (!signature.equals(method.name + method.desc)
                                && !signature.endsWith("$" + method.name + method.desc)) continue;
                        if (method.visibleAnnotations != null) indexRedirects(signature, method.visibleAnnotations, result);
                        if (method.invisibleAnnotations != null) indexRedirects(signature, method.invisibleAnnotations, result);
                    }
                } catch (Exception | LinkageError ignored) {
                    // Unreadable metadata keeps the caller classified as external.
                }
            });
            return Map.copyOf(result);
        }
    };
    private record MethodCallers(Caller unique, Map<String, Caller> signatures) {}

    private static final ClassValue<Map<String, MethodCallers>> CALLERS = new ClassValue<>() {
        @Override protected Map<String, MethodCallers> computeValue(Class<?> type) {
            var methods = new HashMap<String, Map<String, Caller>>();
            try {
                for (var method : type.getDeclaredMethods()) {
                    var name = method.getName();
                    var descriptor = MethodType.methodType(method.getReturnType(),
                            method.getParameterTypes()).descriptorString();
                    methods.computeIfAbsent(name, ignored -> new HashMap<>())
                            .put(descriptor, caller(type, name, descriptor));
                }
                for (var constructor : type.getDeclaredConstructors()) {
                    var descriptor = MethodType.methodType(void.class, constructor.getParameterTypes()).descriptorString();
                    methods.computeIfAbsent("<init>", ignored -> new HashMap<>())
                            .put(descriptor, caller(type, "<init>", descriptor));
                }
                methods.put("<clinit>", Map.of("()V", caller(type, "<clinit>", "()V")));
            } catch (LinkageError | SecurityException error) {
                return Map.of();
            }
            var result = new HashMap<String, MethodCallers>();
            methods.forEach((name, signatures) -> result.put(name, new MethodCallers(
                    signatures.size() == 1 ? signatures.values().iterator().next() : null, Map.copyOf(signatures))));
            return Map.copyOf(result);
        }
    };
    private static final ClassValue<Map<String, Function<Stream<StackWalker.StackFrame>, Caller>>> BOUNDARIES = new ClassValue<>() {
        @Override protected Map<String, Function<Stream<StackWalker.StackFrame>, Caller>> computeValue(@NonNull Class<?> type) {
            var result = new HashMap<String, Function<Stream<StackWalker.StackFrame>, Caller>>();
            CALLERS.get(type).keySet().forEach(method -> result.put(method, boundaryWalk(type, method, NO_BRIDGES)));
            return Map.copyOf(result);
        }
    };
    private static final Class<?>[] NO_BRIDGES = new Class<?>[0];
    private static final Caller UNKNOWN_CALLER = new Caller(null, "", "", false, UNKNOWN);

    private CallerAuthority() {}

    /** Immutable lease ownership; no constructor or public factory accepts a claimed owner. */
    public static final class Origin {
        private final String artifact;
        private Origin(String artifact) { this.artifact = artifact; }
    }

    public record Caller(Class<?> declaringClass, String method, String descriptor, boolean merged, Origin origin) {
        public boolean isAcademy() { return origin == ACADEMY; }
        public boolean isOriginalClass(Class<?> type) { return !merged && declaringClass == type; }
    }

    public static String sourceName(StackWalker.StackFrame frame) {
        var type = frame.getDeclaringClass();
        if (!type.getName().startsWith("net.minecraft.")) return type.getName();
        return MERGED_METHODS.get(type).getOrDefault(frame.getMethodName() + frame.getDescriptor(), type.getName());
    }

    public static Caller frame(StackWalker.StackFrame frame) {
        var type = frame.getDeclaringClass();
        var method = frame.getMethodName();
        var cached = CALLERS.get(type).get(method);
        if (cached != null) {
            if (cached.unique != null) return cached.unique;
            var exact = cached.signatures.get(frame.getDescriptor());
            if (exact != null) return exact;
        }
        return caller(type, method, frame.getDescriptor());
    }

    private static Caller caller(Class<?> type, String method, String descriptor) {
        var methods = MERGED_METHODS.get(type);
        var name = methods.get(method + descriptor);
        if (name != null || methods.containsKey("*")) {
            return new Caller(type, method, descriptor, true,
                    name == null ? UNKNOWN : MERGED_ORIGINS.get(type).getOrDefault(name, UNKNOWN));
        }
        return new Caller(type, method, descriptor, false, CLASS_ORIGINS.get(type));
    }

    public static Caller first(Predicate<StackWalker.StackFrame> skip) {
        return WALKER.walk(frames -> frames.filter(frame -> frame.getDeclaringClass() != CallerAuthority.class)
                .filter(frame -> !skip.test(frame)).findFirst().map(CallerAuthority::frame).orElse(unknownCaller()));
    }

    public static Caller current() {
        return first(ignored -> false);
    }

    /** Skip only exact native API forwarding frames, never handlers merged into those classes. */
    public static Caller after(Class<?> boundary, String method) {
        var walks = BOUNDARIES.get(boundary);
        var walk = walks.get(method);
        if (walk == null) walk = boundaryWalk(boundary, method, NO_BRIDGES);
        return WALKER.walk(walk);
    }

    public static Caller after(Class<?> boundary, String method, Class<?>... bridges) {
        return WALKER.walk(boundaryWalk(boundary, method, bridges));
    }

    private static Function<Stream<StackWalker.StackFrame>, Caller> boundaryWalk(
            Class<?> boundary, String method, Class<?>[] bridges) {
        return frames -> {
            var iterator = frames.iterator();
            boolean foundBoundary = false;
            while (iterator.hasNext()) {
                var candidate = iterator.next();
                var type = candidate.getDeclaringClass();
                boolean boundaryMethod = type == boundary && candidate.getMethodName().equals(method);
                if (!foundBoundary) {
                    foundBoundary = boundaryMethod;
                    continue;
                }
                boolean forwarding = boundaryMethod;
                for (var bridge : bridges) forwarding |= type == bridge;
                if (forwarding) {
                    var merged = MERGED_METHODS.get(type);
                    if (!merged.containsKey("*") && (merged.isEmpty()
                            || !merged.containsKey(candidate.getMethodName() + candidate.getDescriptor()))) continue;
                }
                return frame(candidate);
            }
            return unknownCaller();
        };
    }

    public static boolean sameOwner(Caller caller, Origin owner) {
        return caller != null && owner != null && !owner.artifact.isEmpty()
                && owner.artifact.equals(caller.origin().artifact);
    }

    public static boolean isAcademyClass(Class<?> type) {
        return CLASS_ORIGINS.get(type) == ACADEMY;
    }

    public static boolean sameArtifact(Caller caller, Class<?> type) {
        return sameOwner(caller, CLASS_ORIGINS.get(type));
    }

    /** Matches a merged handler only after its original Mixin resource and target were verified. */
    public static boolean isMergedFrom(Caller caller, String mixinName) {
        return caller != null && caller.merged() && !caller.origin().artifact.isEmpty()
                && mixinName.equals(MERGED_METHODS.get(caller.declaringClass())
                .get(caller.method() + caller.descriptor()));
    }

    /** Recognizes a verified Mixin redirect by its original invocation target. */
    public static boolean isMergedRedirectTo(Caller caller, String target) {
        return caller != null && caller.merged() && !caller.origin().artifact.isEmpty()
                && MERGED_REDIRECTS.get(caller.declaringClass())
                .getOrDefault(caller.method() + caller.descriptor(), Set.of()).contains(target);
    }

    private static void indexRedirects(String signature, java.util.List<AnnotationNode> annotations,
                                       Map<String, Set<String>> result) {
        for (var annotation : annotations) {
            if (!annotation.desc.equals("Lorg/spongepowered/asm/mixin/injection/Redirect;")) continue;
            var at = annotationValue(annotation, "at");
            if (!(at instanceof AnnotationNode invocation)) continue;
            if (!"INVOKE".equals(annotationValue(invocation, "value"))) continue;
            if (annotationValue(invocation, "target") instanceof String target) {
                result.computeIfAbsent(signature, ignored -> new HashSet<>()).add(target);
            }
        }
    }

    private static Object annotationValue(AnnotationNode annotation, String key) {
        if (annotation.values == null) return null;
        for (int index = 0; index < annotation.values.size(); index += 2) {
            if (key.equals(annotation.values.get(index))) return annotation.values.get(index + 1);
        }
        return null;
    }

    /** Denied foreign lifecycle requests preserve state and never escape into a world tick. */
    public static void rejected(String operation, Caller caller) {
        var key = operation + ":" + caller.origin().artifact;
        if (LAST_REJECTIONS.size() >= 256 && !LAST_REJECTIONS.containsKey(key)) return;
        long now = System.nanoTime();
        var previous = LAST_REJECTIONS.putIfAbsent(key, now);
        if (previous != null && (now - previous < 60_000_000_000L
                || !LAST_REJECTIONS.replace(key, previous, now))) return;
        AcademyCraft.getLogger().warn("Ignored unauthorized {} from {}.{} (origin={})", operation,
                caller.declaringClass() == null ? "unknown" : caller.declaringClass().getName(),
                caller.method(), caller.origin().artifact.isEmpty() ? "unknown" : caller.origin().artifact);
    }

    private static Caller unknownCaller() {
        return UNKNOWN_CALLER;
    }

    private static Origin mixinOrigin(Class<?> target, String mixinName) {
        if (mixinName.isEmpty()) return UNKNOWN;
        var path = mixinName.replace('.', '/') + ".class";
        try {
            var loader = target.getClassLoader();
            var resources = loader == null ? ClassLoader.getSystemResources(path) : loader.getResources(path);
            Origin result = null;
            while (resources.hasMoreElements()) {
                var resource = resources.nextElement();
                if (!targets(resource, target.getName())) return UNKNOWN;
                var root = resourceRoot(resource, path);
                var origin = ACADEMY_ROOTS.contains(root) ? ACADEMY : new Origin(artifact(resource, root));
                if (origin.artifact.isEmpty() || result != null && !result.artifact.equals(origin.artifact)) return UNKNOWN;
                result = origin;
            }
            return result == null ? UNKNOWN : result;
        } catch (Exception | LinkageError error) {
            return UNKNOWN;
        }
    }

    private static boolean targets(URL resource, String target) throws java.io.IOException {
        var found = new boolean[1];
        var connection = resource.openConnection();
        connection.setUseCaches(false);
        try (var stream = connection.getInputStream()) {
            new ClassReader(stream).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                    if (!descriptor.equals("Lorg/spongepowered/asm/mixin/Mixin;")) return null;
                    return new AnnotationVisitor(Opcodes.ASM9) {
                        @Override public AnnotationVisitor visitArray(String name) {
                            if (!name.equals("value") && !name.equals("targets")) return null;
                            return new AnnotationVisitor(Opcodes.ASM9) {
                                @Override public void visit(String ignored, Object value) {
                                    var typeName = value instanceof Type type ? type.getClassName() : String.valueOf(value);
                                    if (target.equals(typeName)) found[0] = true;
                                }
                            };
                        }
                    };
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        return found[0];
    }

    private static Set<String> academyRoots() {
        var roots = new HashSet<String>();
        var path = AcademyCraft.class.getName().replace('.', '/') + ".class";
        var resource = AcademyCraft.class.getResource("/" + path);
        var root = resourceRoot(resource, path);
        if (!root.isEmpty()) roots.add(root);
        // The checked-in Gradle project splits this one mod's Java/Kotlin outputs in development.
        if (root.startsWith("file:") && root.endsWith("/build/classes/java/main/")) {
            var base = root.substring(0, root.length() - "classes/java/main/".length());
            roots.add(base + "classes/kotlin/main/");
            roots.add(base + "classes/java/coremod/");
        }
        return Set.copyOf(roots);
    }

    private static Set<String> academyArtifacts() {
        var artifacts = new HashSet<String>();
        try {
            artifacts.add(normalize(AcademyCraft.class.getProtectionDomain().getCodeSource().getLocation()));
            for (var root : ACADEMY_ROOTS) {
                var url = new URL(root);
                artifacts.add(artifact(url, root));
            }
        } catch (Exception ignored) { }
        artifacts.remove("");
        return Set.copyOf(artifacts);
    }

    static String resourceRoot(URL resource, String classPath) {
        if (resource == null) return "";
        var value = resource.toExternalForm();
        return value.endsWith(classPath) ? value.substring(0, value.length() - classPath.length()) : "";
    }

    private static String artifact(URL resource, String root) {
        try {
            if (resource.openConnection() instanceof JarURLConnection jar) return normalize(jar.getJarFileURL());
            if (root.startsWith("file:")) return normalize(new URL(root));
        } catch (Exception ignored) { }
        return root;
    }

    private static String normalize(URL url) {
        if (url == null) return "";
        try {
            if (url.getProtocol().equals("file")) return Path.of(url.toURI()).toAbsolutePath().normalize().toUri().toString();
        } catch (Exception ignored) { }
        return url.toExternalForm();
    }
}
