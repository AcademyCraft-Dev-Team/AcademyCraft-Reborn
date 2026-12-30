package org.academy.internal.coremod.transform;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicVerifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Rewrites {@code Math.min(float, float)} and {@code Math.min(double, double)} damage-cap clamps
 * inside {@code DamageSource}-bearing methods of third-party {@code LivingEntity} subclasses so that
 * active Academy attacks bypass the cap without ever inflating damage that is already below the cap.
 */
final class ExternalDamageCapBypassTransformer {
    private static final Logger LOGGER = LoggerFactory.getLogger(ExternalDamageCapBypassTransformer.class);
    private static final String OBSERVATIONS = "org/academy/api/server/damage/HealthDamageObservations";
    private static final String DAMAGE_SOURCE = "net/minecraft/world/damagesource/DamageSource";

    private ExternalDamageCapBypassTransformer() {}

    static int apply(ClassNode owner) {
        int total = 0;
        for (var it = owner.methods.listIterator(); it.hasNext(); ) {
            MethodNode method = it.next();
            if (!CustomHealthEntityIndex.isDamageMethod(method)) continue;
            int amountSlot = findFloatAmountSlot(method);
            if (amountSlot < 0 || alreadyInstrumented(method)) continue;
            try {
                var copy = new MethodNode(method.access, method.name, method.desc, method.signature,
                        method.exceptions.toArray(String[]::new));
                method.accept(copy);
                int sites = rewriteCaps(copy, amountSlot);
                if (sites == 0) continue;
                new Analyzer<>(new BasicVerifier()).analyze(owner.name, copy);
                it.set(copy);
                total += sites;
            } catch (AnalyzerException | RuntimeException | LinkageError failure) {
                LOGGER.warn("Could not verify damage-cap bypass in {}.{}; preserving original method",
                        owner.name, method.name, failure);
            }
        }
        return total;
    }

    private static int findFloatAmountSlot(MethodNode method) {
        Type[] args = Type.getArgumentTypes(method.desc);
        boolean hasSource = false;
        int slot = 1; // instance method: 0 is this
        int floatSlot = -1;
        for (Type arg : args) {
            if (arg.getSort() == Type.OBJECT && DAMAGE_SOURCE.equals(arg.getInternalName())) {
                hasSource = true;
            } else if (arg.getSort() == Type.FLOAT && floatSlot < 0) {
                floatSlot = slot;
            }
            slot += arg.getSize();
        }
        return hasSource ? floatSlot : -1;
    }

    private static boolean alreadyInstrumented(MethodNode method) {
        for (var insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && OBSERVATIONS.equals(call.owner)
                    && "bypassDamageCap".equals(call.name)) {
                return true;
            }
        }
        return false;
    }

    private static int rewriteCaps(MethodNode method, int amountSlot) {
        int sites = 0;
        for (var insn : method.instructions.toArray()) {
            if (!(insn instanceof MethodInsnNode call) || call.getOpcode() != Opcodes.INVOKESTATIC
                    || !"java/lang/Math".equals(call.owner) || !"min".equals(call.name)) {
                continue;
            }
            if ("(FF)F".equals(call.desc)) {
                var replacement = new InsnList();
                replacement.add(new VarInsnNode(Opcodes.FLOAD, amountSlot));
                replacement.add(new MethodInsnNode(Opcodes.INVOKESTATIC, OBSERVATIONS, "bypassDamageCap", "(FFF)F", false));
                method.instructions.insertBefore(call, replacement);
                method.instructions.remove(call);
                method.maxStack = Math.max(method.maxStack + 1, 3);
                sites++;
            } else if ("(DD)D".equals(call.desc)) {
                var replacement = new InsnList();
                replacement.add(new VarInsnNode(Opcodes.FLOAD, amountSlot));
                replacement.add(new InsnNode(Opcodes.F2D));
                replacement.add(new MethodInsnNode(Opcodes.INVOKESTATIC, OBSERVATIONS, "bypassDamageCap", "(DDD)D", false));
                method.instructions.insertBefore(call, replacement);
                method.instructions.remove(call);
                method.maxStack = Math.max(method.maxStack + 2, 6);
                sites++;
            }
        }
        return sites;
    }
}
