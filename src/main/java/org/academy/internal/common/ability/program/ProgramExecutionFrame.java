package org.academy.internal.common.ability.program;

import net.minecraft.server.level.ServerPlayer;
import org.academy.api.common.ability.program.ProgramTargetResolver;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Per-invocation server execution frame shared by node executors.
 *
 * <p>Action nodes pass compensatable world mutations to the transaction. A sequential transaction
 * applies them immediately in flow order; a deferred transaction retains them until commit. The
 * environment remains runtime-specific, allowing each ability category to expose only the
 * services its nodes are permitted to use.</p>
 */
public final class ProgramExecutionFrame {
    private final ProgramActionTransaction transaction;
    private @Nullable UUID executionId;
    private ProgramProjection.@Nullable Handles projections;

    ProgramProjection.Handles projections() {
        if (projections == null) projections = new ProgramProjection.Handles();
        return projections;
    }
    private @Nullable ExtensionProgramActions extensionActions;

    ExtensionProgramActions extensionActions() {
        if (extensionActions == null) extensionActions = new ExtensionProgramActions(this);
        return extensionActions;
    }
    private final @Nullable Object environment;
    private final @Nullable ProgramInvocationContext invocation;
    private final @Nullable LongSupplier gameTime;
    private boolean soundsMuted;
    private final java.util.Set<java.util.UUID> pendingWorkOrders = new java.util.HashSet<>();

    void markWorkPending(java.util.UUID order) {
        pendingWorkOrders.add(order);
    }

    boolean isWorkPending(java.util.UUID order) {
        return pendingWorkOrders.contains(order);
    }

    public ProgramExecutionFrame(
            ProgramActionTransaction transaction,
            @Nullable Object environment
    ) {
        this(transaction, environment, null, null);
    }

    public ProgramExecutionFrame(
            ProgramActionTransaction transaction,
            @Nullable Object environment,
            @Nullable ProgramInvocationContext invocation,
            @Nullable LongSupplier gameTime
    ) {
        this.transaction = Objects.requireNonNull(transaction, "transaction");
        this.environment = environment;
        this.invocation = invocation;
        this.gameTime = gameTime;
    }

    public ProgramActionTransaction transaction() {
        return transaction;
    }

    void muteSounds() {
        soundsMuted = true;
    }

    boolean soundsMuted() {
        return soundsMuted;
    }

    public void stage(
            ProgramVmContext context,
            ProgramActionTransaction.ProgramAction action
    ) {
        if (ProgramSpacePolicy.installed() && environment instanceof ProgramTargetResolver resolver
                && resolver.caster() instanceof ServerPlayer actor) {
            if (executionId == null) executionId = UUID.randomUUID();
            action = ProgramDamage.bind(action, actor, executionId, context.nodeId(), context.nodeType());
        }
        transaction.stage(context.nodeId(), action);
    }

    public <T> Optional<T> environment(Class<T> type) {
        return type.isInstance(environment)
                ? Optional.of(type.cast(environment))
                : Optional.empty();
    }

    public Optional<ProgramInvocationContext> invocation() {
        return Optional.ofNullable(invocation);
    }

    public OptionalLong gameTime() {
        return gameTime == null
                ? OptionalLong.empty()
                : OptionalLong.of(gameTime.getAsLong());
    }
}
