package org.academy.api.server.ability.program;

import org.academy.AcademySpatialServices;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;

public final class ProgramSpacePolicy {
    private static final List<Policy> POLICIES = new CopyOnWriteArrayList<>();

    private ProgramSpacePolicy() {}

    public static synchronized void register(ResourceLocation id, Predicate<ServerPlayer> canProject,
                                             Predicate<ServerPlayer> deepDamage, ToLongFunction<ServerPlayer> epoch) {
        install(id, canProject, deepDamage, epoch, null);
    }

    public static synchronized void register(ResourceLocation id, Predicate<ServerPlayer> canProject,
                                             Predicate<ServerPlayer> deepDamage, ToLongFunction<ServerPlayer> epoch,
                                             Predicate<ServerPlayer> hasCrossed) {
        install(id, canProject, deepDamage, epoch, Objects.requireNonNull(hasCrossed));
    }

    private static void install(ResourceLocation id, Predicate<ServerPlayer> canProject,
                                Predicate<ServerPlayer> deepDamage, ToLongFunction<ServerPlayer> epoch,
                                @Nullable Predicate<ServerPlayer> hasCrossed) {
        var authorityId = Objects.requireNonNull(id);
        for (var existing : POLICIES) {
            if (existing.id.equals(authorityId)) {
                throw new IllegalStateException("Program space authority already registered: " + authorityId);
            }
        }
        POLICIES.add(new Policy(authorityId, Objects.requireNonNull(canProject),
                Objects.requireNonNull(deepDamage), Objects.requireNonNull(epoch), hasCrossed));
    }

    static synchronized void unregisterForTest(ResourceLocation id) {
        POLICIES.removeIf(policy -> policy.id.equals(id));
    }

    public static boolean installed() {
        return !POLICIES.isEmpty();
    }

    public static List<ResourceLocation> registeredAuthorities() {
        return POLICIES.stream().map(Policy::id).toList();
    }

    public static Optional<ResourceLocation> crossingSkill() {
        for (var authority : POLICIES) {
            if (authority.crossed != null) return Optional.of(authority.id);
        }
        return Optional.empty();
    }

    private static boolean inactive(ServerPlayer player) {
        return !player.serverLevel().getServer().isSameThread() || player.isRemoved()
                || player.hasDisconnected() || !player.isAlive() || player.isSpectator();
    }

    public static boolean hasCrossed(ServerPlayer player) {
        if (inactive(player)) return false;
        for (var authority : POLICIES) {
            if (authority.crossed != null && authority.crossed.test(player)) return true;
        }
        return false;
    }

    public static boolean canProject(ServerPlayer player) {
        if (inactive(player)) return false;
        for (var authority : POLICIES) {
            if (authority.project.test(player)) return true;
        }
        return false;
    }

    public static @Nullable Mode capture(ServerPlayer player) {
        if (inactive(player)) return null;
        Policy fallback = null;
        for (var authority : POLICIES) {
            if (!authority.project.test(player)) continue;
            if (authority.damage.test(player)) {
                return modeFor(authority, player, true);
            }
            if (fallback == null) fallback = authority;
        }
        return fallback == null ? null : modeFor(fallback, player, false);
    }

    private static Mode modeFor(Policy authority, ServerPlayer player, boolean enabled) {
        return new Mode(ResourceLocation.fromNamespaceAndPath(authority.id.getNamespace(),
                authority.id.getPath() + "/" + player.getUUID()), enabled,
                authority.epoch.applyAsLong(player));
    }

    private static boolean matchesMode(Mode mode, ServerPlayer player) {
        if (!mode.enabled || inactive(player)) return false;
        var suffix = "/" + player.getUUID();
        var path = mode.source.getPath();
        if (!path.endsWith(suffix)) return false;
        var authorityPath = path.substring(0, path.length() - suffix.length());
        var authorityId = ResourceLocation.fromNamespaceAndPath(mode.source.getNamespace(), authorityPath);
        for (var authority : POLICIES) {
            if (!authority.id.equals(authorityId)) continue;
            return authority.project.test(player)
                    && authority.damage.test(player)
                    && authority.epoch.applyAsLong(player) == mode.epoch;
        }
        return false;
    }

    public static int suppressedTargets(ServerPlayer player) {
        return AcademySpatialServices.suppressedTargets(player);
    }

    public static void release(ServerPlayer player) {
        AcademySpatialServices.release(player);
    }

    public record Mode(ResourceLocation source, boolean enabled, long epoch) {
        public boolean stillEnabled(ServerPlayer player) {
            return matchesMode(this, player);
        }
    }

    private record Policy(ResourceLocation id, Predicate<ServerPlayer> project, Predicate<ServerPlayer> damage,
                          ToLongFunction<ServerPlayer> epoch, @Nullable Predicate<ServerPlayer> crossed) {}
}
