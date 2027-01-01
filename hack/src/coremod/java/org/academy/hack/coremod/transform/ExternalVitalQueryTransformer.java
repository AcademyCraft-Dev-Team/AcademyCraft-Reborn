package org.academy.hack.coremod.transform;

import org.jspecify.annotations.Nullable;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicVerifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashSet;
import java.util.Set;

import static org.objectweb.asm.Opcodes.*;

final class ExternalVitalQueryTransformer {
    private static final Logger LOGGER = LoggerFactory.getLogger(ExternalVitalQueryTransformer.class);
    private static final String CALLBACK = "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable";
    private static final String QUERY_ARGS = "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;";
    private static final String HANDLER = QUERY_ARGS + "L" + CALLBACK + ";)V";
    private static final String SCOPE = "org/academy/internal/common/ability/accelerator/reflection/VectorAttackScope";
    private static final Set<String> TARGETS = Set.of("net/minecraft/world/entity/player/Player",
            "net/minecraft/server/level/ServerPlayer", "net/minecraft/world/entity/LivingEntity");

    private ExternalVitalQueryTransformer() {
    }

    static boolean target(String name) {
        return TARGETS.contains(name);
    }

    static int apply(ClassNode owner, ExternalVitalFlowIndex index) {
        if (!target(owner.name)) return 0;
        var callbacks = new HashSet<String>();
        for (var method : owner.methods) {
            if (!method.name.equals("isInvulnerableTo") || !method.desc.equals(QUERY_ARGS + ")Z")) continue;
            for (var instruction : method.instructions) {
                if (instruction instanceof MethodInsnNode call && call.owner.equals(owner.name)
                        && call.desc.equals(HANDLER) && call.getOpcode() != INVOKESTATIC) callbacks.add(call.name);
            }
        }
        if (callbacks.isEmpty()) return 0;
        int changed = 0;
        for (var it = owner.methods.listIterator(); it.hasNext(); ) {
            var method = it.next();
            if (!callbacks.contains(method.name) || !method.desc.equals(HANDLER) || !eligible(method)) continue;
            try {
                var copy = new MethodNode(method.access, method.name, method.desc, method.signature,
                        method.exceptions.toArray(String[]::new));
                method.accept(copy);
                int sites = protect(copy, index);
                if (sites == 0) continue;
                new Analyzer<>(new BasicVerifier()).analyze(owner.name, copy);
                it.set(copy);
                LOGGER.info("Guarded {} rejected vitality operations in {}.{}", sites, owner.name, method.name);
                changed += sites;
            } catch (AnalyzerException | RuntimeException | LinkageError failure) {
                LOGGER.warn("Could not verify vitality query in {}.{}; preserving original callback", owner.name, method.name, failure);
            }
        }
        return changed;
    }

    private static boolean eligible(MethodNode method) {
        if ((method.access & (ACC_STATIC | ACC_SYNCHRONIZED)) != 0 || !method.tryCatchBlocks.isEmpty()
                || method.instructions.size() > 2048 || method.maxLocals > 512) return false;
        for (var instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call && call.owner.equals(SCOPE)) return false;
            if (instruction instanceof VarInsnNode store && store.var == 3 && store.getOpcode() == ASTORE) return false;
            if (instruction.getOpcode() == MONITORENTER || instruction.getOpcode() == MONITOREXIT) return false;
        }
        return true;
    }

    private static int protect(MethodNode method, ExternalVitalFlowIndex index) {
        int base = VectorHealthFieldTransformer.localCapacity(method);
        int sites = 0;
        for (var instruction : method.instructions.toArray()) {
            if (!(instruction instanceof MethodInsnNode hit) || hit.getOpcode() != INVOKESTATIC
                    || !index.matches(hit.owner, hit.name, hit.desc)) continue;
            if (!rejectsAfter(hit)) {
                LOGGER.debug("Unresolved admission after {}.{}; preserving original call", hit.owner, hit.name);
                continue;
            }
            var guard = new InsnList();
            for (int slot = 2; slot >= 0; slot--) guard.add(new VarInsnNode(ASTORE, base + slot));
            for (int slot = 0; slot < 3; slot++) guard.add(new VarInsnNode(ALOAD, base + slot));
            guard.add(new MethodInsnNode(INVOKESTATIC, SCOPE, "blockRejectedHit",
                    hit.desc.substring(0, hit.desc.length() - 1) + "Z", false));
            var skip = new LabelNode();
            guard.add(new JumpInsnNode(IFNE, skip));
            for (int slot = 0; slot < 3; slot++) guard.add(new VarInsnNode(ALOAD, base + slot));
            method.instructions.insertBefore(hit, guard);
            method.instructions.insert(hit, skip);
            method.maxLocals = base + 3;
            sites++;
        }
        return sites;
    }

    private static boolean rejectsAfter(MethodInsnNode hit) {
        if (!(next(hit) instanceof VarInsnNode info) || info.getOpcode() != ALOAD || info.var != 3) return false;
        var constant = next(info);
        if (constant == null) return false;
        AbstractInsnNode boxed = constant;
        if (constant.getOpcode() == ICONST_1) {
            if (!(next(constant) instanceof MethodInsnNode box) || box.getOpcode() != INVOKESTATIC
                    || !box.owner.equals("java/lang/Boolean") || !box.name.equals("valueOf")
                    || !box.desc.equals("(Z)Ljava/lang/Boolean;")) return false;
            boxed = box;
        } else if (!(constant instanceof FieldInsnNode field) || field.getOpcode() != GETSTATIC
                || !field.owner.equals("java/lang/Boolean") || !field.name.equals("TRUE")) return false;
        if (!(next(boxed) instanceof MethodInsnNode setter) || setter.getOpcode() != INVOKEVIRTUAL
                || !setter.owner.equals(CALLBACK) || !setter.name.equals("setReturnValue")
                || !setter.desc.equals("(Ljava/lang/Object;)V")) return false;
        var end = next(setter);
        return end != null && end.getOpcode() == RETURN;
    }

    private static @Nullable AbstractInsnNode next(AbstractInsnNode instruction) {
        do instruction = instruction.getNext(); while (instruction != null && instruction.getOpcode() < 0);
        return instruction;
    }
}
