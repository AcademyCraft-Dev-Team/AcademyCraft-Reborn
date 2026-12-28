package org.academy.api.common.ability.program;

import net.minecraft.resources.Identifier;
import org.academy.api.server.ability.program.PrecisionTarget;

import java.util.Optional;
import java.util.UUID;

/**
 * Read-only information exposed to an externally registered program-node executor.
 *
 * <p>The VM deliberately does not expose its variable table, continuation state, attachment,
 * action transaction, or executor-local storage through this boundary.</p>
 */
public interface ProgramExecutionContext {
    long gameTime();

    int nodeId();

    /** Stage a world action from an ACTION node; unavailable in offline evaluation. */
    default void submit(ProgramAction action) {
        throw new IllegalStateException("This context does not accept world actions");
    }

    Identifier nodeType();

    /**
     * Returns the runtime's restricted, read-only target resolver when one is available.
     *
     * <p>This is the stable route for external query nodes to identify their caster and convert
     * typed world references. The VM attachment, action transaction, and mutable executor state
     * remain inaccessible.</p>
     */
    default Optional<ProgramTargetResolver> targetResolver() {
        return Optional.empty();
    }

    /** Resolve a current invocation's projection for a same-world extension. Not a durable permission. */
    default Optional<ProgramFactor> localProjection(ProgramFactor.Projection handle) {
        return Optional.empty();
    }

    /** Resolve a spatial input in this execution only. Recheck the result before delayed effects. */
    default Optional<PrecisionTarget> precisionTarget(ProgramFactor factor) {
        return Optional.empty();
    }

    /**
     * Exact shot of a server-authorized launch, only during its synchronous dispatch.
     * A saved factor can outlive this permission. Always recheck ownership before acting.
     */
    default Optional<UUID> launchedProjectile() {
        return Optional.empty();
    }
}
