package org.academy.hack.coremod.transform;

import com.google.gson.JsonParser;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Startup index of third-party {@code LivingEntity} subclasses that override {@code getHealth()F}
 * or clamp incoming damage via {@code Math.min} inside {@code DamageSource}-bearing methods.
 */
final class CustomHealthEntityIndex {
    private static final String LIVING_ENTITY = "net/minecraft/world/entity/LivingEntity";
    private static final String DAMAGE_SOURCE = "Lnet/minecraft/world/damagesource/DamageSource;";

    private final Map<String, String> superNames = new HashMap<>();
    private final Set<String> rawHealthOverrides = new HashSet<>();
    private final Set<String> rawDamageCapCandidates = new HashSet<>();
    private volatile Set<String> healthReadTargets = Set.of();
    private volatile Set<String> damageCapTargets = Set.of();
    private volatile Set<String> allTargets = Set.of();

    static boolean isDamageMethod(MethodNode method) {
        if ((method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) return false;
        String desc = method.desc;
        return desc.contains(DAMAGE_SOURCE) && (desc.contains("F)") || desc.contains("(F") || desc.contains(";F"));
    }

    private static boolean containsMathMin(MethodNode method) {
        for (var insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKESTATIC
                    && "java/lang/Math".equals(call.owner) && "min".equals(call.name)
                    && ("(FF)F".equals(call.desc) || "(DD)D".equals(call.desc))) {
                return true;
            }
        }
        return false;
    }

    static boolean loadHackAllDamageVitalSuppression(Path file) {
        if (file == null || !Files.isRegularFile(file)) return false;
        try (var reader = Files.newBufferedReader(file)) {
            var root = JsonParser.parseReader(reader).getAsJsonObject();
            if (!root.has("generic") || !root.get("generic").isJsonObject()) return false;
            var generic = root.getAsJsonObject("generic");
            if (!generic.has("general") || !generic.get("general").isJsonObject()) return false;
            var general = generic.getAsJsonObject("general");
            return general.has("hackAllDamageVitalSuppression")
                    && general.get("hackAllDamageVitalSuppression").isJsonPrimitive()
                    && general.get("hackAllDamageVitalSuppression").getAsBoolean();
        } catch (Throwable ignored) {
            return false;
        }
    }

    void inspect(byte[] bytes) {
        var node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        inspect(node);
    }

    void inspect(ClassNode node) {
        if (node.name == null || node.superName == null) return;
        superNames.put(node.name, node.superName);
        if (node.name.equals(LIVING_ENTITY) || node.name.startsWith("org/academy/")
                || node.name.startsWith("net/minecraft/") || (node.access & Opcodes.ACC_INTERFACE) != 0) {
            return;
        }
        for (MethodNode method : node.methods) {
            if ((method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) continue;
            if ("getHealth".equals(method.name) && "()F".equals(method.desc)) {
                rawHealthOverrides.add(node.name);
            }
            if (isDamageMethod(method) && containsMathMin(method)) {
                rawDamageCapCandidates.add(node.name);
            }
        }
    }

    void finish() {
        var readSet = new HashSet<String>();
        var capSet = new HashSet<String>();
        var cache = new HashMap<String, Boolean>();
        for (String name : rawHealthOverrides) {
            if (isLivingSubclass(name, cache, new HashSet<>())) readSet.add(name);
        }
        for (String name : rawDamageCapCandidates) {
            if (isLivingSubclass(name, cache, new HashSet<>())) capSet.add(name);
        }
        var union = new HashSet<>(readSet);
        union.addAll(capSet);
        healthReadTargets = Set.copyOf(readSet);
        damageCapTargets = Set.copyOf(capSet);
        allTargets = Set.copyOf(union);
    }

    Set<String> healthReadTargets() {
        return healthReadTargets;
    }

    Set<String> damageCapTargets() {
        return damageCapTargets;
    }

    Set<String> targets() {
        return allTargets;
    }

    private boolean isLivingSubclass(String internalName, Map<String, Boolean> cache, Set<String> visiting) {
        if (LIVING_ENTITY.equals(internalName)) return true;
        Boolean cached = cache.get(internalName);
        if (cached != null) return cached;
        if (!visiting.add(internalName)) return false;
        String parent = superNames.get(internalName);
        boolean result = parent != null && isLivingSubclass(parent, cache, visiting);
        cache.put(internalName, result);
        return result;
    }
}
