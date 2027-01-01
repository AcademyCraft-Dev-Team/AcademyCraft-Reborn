package org.academy.api.server.ability.program;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import org.academy.AcademySpatialServices;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;

public final class ProgramSpacePolicy {
    private static volatile @Nullable Policy policy;

    private ProgramSpacePolicy() {
    }

    public static synchronized void register(Identifier id, Predicate<ServerPlayer> canProject,
                                             Predicate<ServerPlayer> deepDamage, ToLongFunction<ServerPlayer> epoch) {
        install(id, canProject, deepDamage, epoch, null);
    }

    public static synchronized void register(Identifier id, Predicate<ServerPlayer> canProject,
                                             Predicate<ServerPlayer> deepDamage, ToLongFunction<ServerPlayer> epoch,
                                             Predicate<ServerPlayer> hasCrossed) {
        install(id, canProject, deepDamage, epoch, Objects.requireNonNull(hasCrossed));
    }

    private static void install(Identifier id, Predicate<ServerPlayer> canProject,
                                Predicate<ServerPlayer> deepDamage, ToLongFunction<ServerPlayer> epoch,
                                @Nullable Predicate<ServerPlayer> hasCrossed) {
        var authority = policy;
        if (authority != null)
            throw new IllegalStateException("Program space authority already registered: " + authority.id);
        policy = new Policy(Objects.requireNonNull(id), Objects.requireNonNull(canProject),
                Objects.requireNonNull(deepDamage), Objects.requireNonNull(epoch), hasCrossed);
    }

    static synchronized void unregisterForTest(Identifier id) {
        var authority = policy;
        if (authority != null && authority.id.equals(id)) policy = null;
    }

    public static List<Identifier> registeredAuthorities() {
        var authority = policy;
        return authority == null ? List.of() : List.of(authority.id);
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

    public static @Nullable Mode capture(ServerPlayer player) {
        var authority = policy;
        if (authority == null || !active(player) || !authority.project.test(player)) return null;
        return new Mode(Identifier.fromNamespaceAndPath(authority.id.getNamespace(),
                authority.id.getPath() + "/" + player.getUUID()), authority.damage.test(player),
                authority.epoch.applyAsLong(player));
    }

    public static int suppressedTargets(ServerPlayer player) {
        return AcademySpatialServices.suppressedTargets(player);
    }

    public static void release(ServerPlayer player) {
        AcademySpatialServices.release(player);
    }

    public record Mode(Identifier source, boolean enabled, long epoch) {
        public boolean stillEnabled(ServerPlayer player) {
            return enabled && equals(capture(player));
        }
    }

    private record Policy(Identifier id, Predicate<ServerPlayer> project, Predicate<ServerPlayer> damage,
                          ToLongFunction<ServerPlayer> epoch, @Nullable Predicate<ServerPlayer> crossed) {
    }
}
