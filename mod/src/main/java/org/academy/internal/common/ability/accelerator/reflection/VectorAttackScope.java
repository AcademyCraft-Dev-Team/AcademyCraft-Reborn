package org.academy.internal.common.ability.accelerator.reflection;

import org.academy.api.common.util.ScopedBinding;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.world.damagesource.TrueDamageCompatibility;
import org.academy.internal.common.world.damagesource.VectorRedirectedDamageSourceInfo;
import org.apache.commons.lang3.tuple.Pair;
import org.jspecify.annotations.Nullable;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

public final class VectorAttackScope {
    private static final ScopedBinding<VectorAttackScope> ACTIVE = ScopedBinding.newInstance();
    private final ServerPlayer victim;
    private final DamageSource source;
    private final boolean query;
    private boolean resolving;
    private @Nullable Pair<Boolean, Float> result;

    private VectorAttackScope(ServerPlayer victim, DamageSource source, boolean query) {
        this.victim = victim;
        this.source = source;
        this.query = query;
    }

    public static boolean attack(ServerPlayer victim, DamageSource source, BooleanSupplier operation) {
        return ScopedBinding.where(ACTIVE, new VectorAttackScope(victim, source, false)).call(operation::getAsBoolean);
    }

    public static boolean query(ServerPlayer victim, DamageSource source, BooleanSupplier operation) {
        return ScopedBinding.where(ACTIVE, new VectorAttackScope(victim, source, true)).call(operation::getAsBoolean);
    }

    private static @Nullable VectorAttackScope current() {
        return ACTIVE.isBound() ? ACTIVE.get() : null;
    }

    private static @Nullable VectorAttackScope matching(ServerPlayer victim, DamageSource source) {
        var frame = current();
        return frame != null && frame.victim == victim && frame.source == source ? frame : null;
    }

    public static boolean blockRejectedHit(ServerPlayer victim, ServerPlayer attacker, DamageSource source) {
        var frame = matching(victim, source);
        return frame != null && frame.query && victim != attacker && source.getEntity() == attacker
                && victim.serverLevel().getServer().isSameThread() && !VectorRedirectedDamageSourceInfo.isRedirected(source)
                && VectorReflection.Server.shouldReflection(victim, source);
    }

    public static boolean blockExternalIncrease(ServerPlayer victim, int previous, int increment, int requested) {
        if (increment <= 0 || previous < 0 || requested <= 0 || requested < previous
                || !victim.serverLevel().getServer().isSameThread()) return false;
        var frame = current();
        if (frame != null && frame.victim == victim) {
            if ((frame.result != null && frame.result.getRight() > 0)
                    || VectorRedirectedDamageSourceInfo.isRedirected(frame.source)
                    || !VectorReflection.Server.canReflectSource(victim, frame.source)) return false;
        }
        return VectorReflection.Server.isActive(victim);
    }

    public static boolean readOnly(ServerPlayer victim, DamageSource source) {
        if (TrueDamageCompatibility.isHurtProbe(victim, source)) return true;
        var frame = matching(victim, source);
        return frame != null && (frame.query || frame.resolving);
    }

    public static Pair<Boolean, Float> resolve(ServerPlayer victim, DamageSource source, float damage,
                                               Supplier<Pair<Boolean, Float>> operation) {
        if (readOnly(victim, source)) return Pair.of(false, damage);
        var frame = matching(victim, source);
        if (frame == null) return operation.get();
        if (frame.result != null) return frame.result;
        frame.resolving = true;
        try {
            frame.result = operation.get();
            return frame.result;
        } finally {
            frame.resolving = false;
        }
    }
}
