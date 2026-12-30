package org.academy.api.server.damage;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiPredicate;
import java.util.function.Consumer;

public final class DamageRuleExtensions {
    public enum IncomingStage {
        BEFORE_VECTOR_BOUNDARY,
        AFTER_VECTOR_BOUNDARY,
        AFTER_PROGRAM_TRIGGER,
        AFTER_CROSSING_ABYSS
    }

    public interface DamageLifecycleHook {
        default void onIncoming(LivingEntity target) {
        }

        default void beforeDamage(LivingEntity target, DamageContainer container) {
        }

        default void afterDamage(LivingEntity target, DamageContainer container) {
        }

        default void onResistanceApplied(LivingEntity target) {
        }
    }

    private static final Map<IncomingStage, List<Consumer<LivingIncomingDamageEvent>>> INCOMING =
            new EnumMap<>(IncomingStage.class);
    private static final List<Consumer<LivingDamageEvent.Pre>> APPLIED_PRE = new CopyOnWriteArrayList<>();
    private static final List<DamageLifecycleHook> LIFECYCLE_HOOKS = new CopyOnWriteArrayList<>();
    private static final List<BiPredicate<ServerPlayer, Player>> PVP_BYPASSES = new CopyOnWriteArrayList<>();

    static {
        for (var stage : IncomingStage.values()) {
            INCOMING.put(stage, new CopyOnWriteArrayList<>());
        }
    }

    private DamageRuleExtensions() {
    }

    public static void registerIncoming(IncomingStage stage, Consumer<LivingIncomingDamageEvent> rule) {
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(rule, "rule");
        var list = Objects.requireNonNull(INCOMING.get(stage));
        if (!list.contains(rule)) list.add(rule);
    }

    public static void registerAppliedPre(Consumer<LivingDamageEvent.Pre> rule) {
        Objects.requireNonNull(rule, "rule");
        if (!APPLIED_PRE.contains(rule)) APPLIED_PRE.add(rule);
    }

    public static void registerLifecycle(DamageLifecycleHook hook) {
        Objects.requireNonNull(hook, "hook");
        if (!LIFECYCLE_HOOKS.contains(hook)) LIFECYCLE_HOOKS.add(hook);
    }

    public static void registerPvpBypass(BiPredicate<ServerPlayer, Player> predicate) {
        Objects.requireNonNull(predicate, "predicate");
        if (!PVP_BYPASSES.contains(predicate)) PVP_BYPASSES.add(predicate);
    }

    public static List<Consumer<LivingIncomingDamageEvent>> incomingRules(IncomingStage stage) {
        Objects.requireNonNull(stage, "stage");
        return Objects.requireNonNull(INCOMING.get(stage));
    }

    public static void fireAppliedPre(LivingDamageEvent.Pre event) {
        Objects.requireNonNull(event, "event");
        for (var rule : APPLIED_PRE) {
            rule.accept(event);
        }
    }

    public static void fireIncomingLifecycle(LivingEntity target) {
        Objects.requireNonNull(target, "target");
        for (var hook : LIFECYCLE_HOOKS) {
            hook.onIncoming(target);
        }
    }

    public static void fireBeforeDamage(LivingEntity target, DamageContainer container) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(container, "container");
        for (var hook : LIFECYCLE_HOOKS) {
            hook.beforeDamage(target, container);
        }
    }

    public static void fireAfterDamage(LivingEntity target, DamageContainer container) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(container, "container");
        for (var hook : LIFECYCLE_HOOKS) {
            hook.afterDamage(target, container);
        }
    }

    public static void fireResistanceApplied(LivingEntity target) {
        Objects.requireNonNull(target, "target");
        for (var hook : LIFECYCLE_HOOKS) {
            hook.onResistanceApplied(target);
        }
    }

    public static boolean shouldBypassPvp(ServerPlayer victim, Player attacker) {
        Objects.requireNonNull(victim, "victim");
        Objects.requireNonNull(attacker, "attacker");
        for (var predicate : PVP_BYPASSES) {
            if (predicate.test(victim, attacker)) return true;
        }
        return false;
    }
}
