package org.academy.api.server.ability.program;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import org.academy.internal.common.ability.program.ProgramDamage;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;

/**
 * Optional server authority for loaded-space precision operations. Register on both sides from the
 * mod constructor, before the node registry event. Registration alone never changes hand casts.
 */
public final class ProgramSpacePolicy {
    private static volatile @Nullable Policy policy;

    private ProgramSpacePolicy() {}

    /** The epoch must advance every time the damage setting changes, including off then on. */
    public static synchronized void register(Identifier id, Predicate<ServerPlayer> canProject,
                                             Predicate<ServerPlayer> deepDamage, ToLongFunction<ServerPlayer> epoch) {
        install(id, canProject, deepDamage, epoch, null);
    }

    /**
     * Enables the temporary chunk action as well. The id must be the skill granted on crossing:
     * it filters the editor, but only the server's hasCrossed check can grant or retain a lease.
     * All predicates are called on the server thread and must be free of side effects.
     */
    public static synchronized void register(Identifier id, Predicate<ServerPlayer> canProject,
                                             Predicate<ServerPlayer> deepDamage, ToLongFunction<ServerPlayer> epoch,
                                             Predicate<ServerPlayer> hasCrossed) {
        install(id, canProject, deepDamage, epoch, Objects.requireNonNull(hasCrossed));
    }

    private static void install(Identifier id, Predicate<ServerPlayer> canProject,
                                Predicate<ServerPlayer> deepDamage, ToLongFunction<ServerPlayer> epoch,
                                @Nullable Predicate<ServerPlayer> hasCrossed) {
        var authority = policy;
        if (authority != null) throw new IllegalStateException("Program space authority already registered: " + authority.id);
        policy = new Policy(Objects.requireNonNull(id), Objects.requireNonNull(canProject),
                Objects.requireNonNull(deepDamage), Objects.requireNonNull(epoch), hasCrossed);
    }

    public static boolean installed() {
        return policy != null;
    }

    public static Optional<Identifier> crossingSkill() {
        var authority = policy;
        return authority == null || authority.crossed == null ? Optional.empty() : Optional.of(authority.id);
    }

    private static boolean active(ServerPlayer player) {
        return player.level().getServer().isSameThread() && !player.isRemoved()
                && !player.hasDisconnected() && player.isAlive() && !player.isSpectator();
    }

    public static boolean hasCrossed(ServerPlayer player) {
        var authority = policy;
        return authority != null && authority.crossed != null && active(player) && authority.crossed.test(player);
    }

    public static boolean canProject(ServerPlayer player) {
        var authority = policy;
        return authority != null && active(player) && authority.project.test(player);
    }

    /** Capture at action creation; a snapshot is not a bearer credential. */
    public static @Nullable Mode capture(ServerPlayer player) {
        if (!canProject(player)) return null;
        var authority = Objects.requireNonNull(policy);
        return new Mode(Identifier.fromNamespaceAndPath(authority.id.getNamespace(),
                authority.id.getPath() + "/" + player.getUUID()), authority.damage.test(player),
                authority.epoch.applyAsLong(player));
    }

    public static int suppressedTargets(ServerPlayer player) {
        return ProgramDamage.suppressedTargets(player);
    }

    public static void release(ServerPlayer player) {
        ProgramDamage.release(player);
    }

    public record Mode(Identifier source, boolean enabled, long epoch) {
        public boolean stillEnabled(ServerPlayer player) {
            return enabled && equals(capture(player));
        }
    }

    private record Policy(Identifier id, Predicate<ServerPlayer> project, Predicate<ServerPlayer> damage,
                          ToLongFunction<ServerPlayer> epoch, @Nullable Predicate<ServerPlayer> crossed) {}
}
