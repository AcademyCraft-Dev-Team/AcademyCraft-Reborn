package org.academy.internal.server.entity;

import net.minecraft.ChatFormatting;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.protocol.game.ClientboundPlayerCombatKillPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.scores.ScoreAccess;
import net.minecraft.world.scores.Team;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import org.academy.AcademyCraft;
import org.academy.internal.common.ability.accelerator.reflection.VectorHealthSnapshot;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.WingSurvivalRuntime;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.damage.HealthDamageObservations;
import org.academy.api.server.entity.EntityExecutionService;
import org.jspecify.annotations.Nullable;
import org.academy.api.server.damage.HealthLossGuards;
import org.academy.internal.common.ability.electromaster.skills.lv3.magneticweapon.MagneticWeaponAttackContext;
import org.academy.internal.common.authority.CallerAuthority;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.academy.internal.common.entitycontrol.TrueHealthOffsetRuntime;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.common.world.damagesource.ReflectedSkillDamageSource;
import org.academy.internal.server.effect.EntityCutEffectRuntime;
import org.academy.mixin.common.LivingEntityDamageInvoker;
import org.academy.mixin.common.PlayerDeathInvoker;
import org.academy.mixin.common.ServerPlayerDeathInvoker;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Optional;

/** Completes a committed lethal hit while retaining vanilla player and entity death semantics. */
public final class EntityDeathRuntime {
    private static final ThreadLocal<Attempt> ACTIVE = new ThreadLocal<>();
    private static final WeakIdentitySet<LivingEntity> COMPLETED = new WeakIdentitySet<>();
    private static final WeakIdentitySet<LivingEntity> VANILLA_DEATH_OBSERVED = new WeakIdentitySet<>();

    private EntityDeathRuntime() {}

    /** An accepted lethal receipt stays authoritative through callbacks and the dying animation. */
    public static boolean isLethal(LivingEntity target) {
        return attempt(target) != null || COMPLETED.contains(target);
    }

    static boolean hasCompletedDeath(LivingEntity target) {
        return COMPLETED.contains(target) || VANILLA_DEATH_OBSERVED.contains(target);
    }

    public static boolean complete(ServerLevel level, LivingEntity target, DamageSource source) {
        if (level == null || target == null || source == null) return false;
        if (target.level() != level || !level.getServer().isSameThread()) {
            throw new IllegalStateException("Lethal death settlement requires the owning server thread");
        }
        if (attempt(target) != null) return false;
        if (target instanceof ServerPlayer player
                && !EntityExecutionService.isTerminal(player)
                && WingSurvivalRuntime.tryInterceptLethal(player)) {
            return false;
        }
        if (COMPLETED.contains(target)) {
            enforceDepletedHealth(target);
            return true;
        }

        prepareAttribution(level, target, source);
        var previous = ACTIVE.get();
        var attempt = new Attempt(target, source, previous);
        ACTIVE.set(attempt);
        try {
            enforceDepletedHealth(target);
            boolean terminal = EntityExecutionService.isTerminal(target);
            if (!(target instanceof ServerPlayer) && !target.isRemoved()
                    && (terminal || !target.isDeadOrDying() || target.isAlive())) {
                triggerZeroHealthHurt(target, source);
                if (!terminal && !target.isRemoved()) {
                    float recovered = EntityControlApi.getAuthoritativeHealth(target);
                    if (Float.isFinite(recovered) && recovered > 0.05f) {
                        notifySkillKill(target, source);
                        HealthDamageObservations.recordDeathDeclaration(target, source);
                        CommittedDeathNotifications.post(target, source);
                        return true;
                    }
                }
            }
            try {
                target.die(source);
            } catch (RuntimeException error) {
                AcademyCraft.LOGGER.warn("Lethal death callback failed for {}; completing vanilla effects",
                        target.getUUID(), error);
            }
            if (!COMPLETED.contains(target)) {
                // A canceled callback may heal, replace credit or clear the combat tracker.
                // Keep the lethal receipt and its captured attribution authoritative.
                enforceDepletedHealth(target);
                attempt.simulating = true;
                ((LivingEntityDamageInvoker) target).academy$setDead(true);
                target.setPose(Pose.DYING);
                var deathLevel = (ServerLevel) target.level();
                try {
                    if (target instanceof ServerPlayer player) simulatePlayerDeath(deathLevel, player, attempt);
                    else simulateEntityDeath(deathLevel, target, attempt);
                } catch (RuntimeException error) {
                    AcademyCraft.LOGGER.warn("Committed death effects failed for {}", target.getUUID(), error);
                }
                onVanillaDeathCompleted(target);
            }
            ((LivingEntityDamageInvoker) target).academy$setDead(true);
            target.setPose(Pose.DYING);
            enforceDepletedHealth(target);
            HealthDamageObservations.recordDeathCompleted(target);
            notifySkillKill(target, source);
            HealthDamageObservations.recordDeathDeclaration(target, source);
            CommittedDeathNotifications.post(target, source);
            enforceDepletedHealth(target);
            if (!(target instanceof ServerPlayer) && !target.isRemoved()
                    && (terminal || !target.isDeadOrDying() || target.isAlive())) {
                forceRemoveBypassingGuards(target);
            }
            return COMPLETED.contains(target);
        } finally {
            if (previous == null) ACTIVE.remove();
            else ACTIVE.set(previous);
        }
    }

    /** The owning settlement publishes its death receipt after vanilla death effects finish. */
    public static boolean deferDeathNotification(LivingEntity target) {
        var attempt = attempt(target);
        if (attempt == null) return false;
        attempt.accepted = true;
        attempt.playerGameEvent = target instanceof ServerPlayer;
        return true;
    }

    /** Records acceptance at the actual NeoForge hook, including ServerPlayer's independent path. */
    public static void onVanillaDeathEvent(LivingEntity target, boolean cancelled) {
        var attempt = attempt(target);
        if (attempt != null) {
            attempt.accepted = !cancelled;
            // ServerPlayer emits its game event immediately before the death hook.
            attempt.playerGameEvent = target instanceof ServerPlayer;
        }
    }

    /** Called only at the final vanilla return, before a custom override can revive the target. */
    public static void onVanillaDeathCompleted(LivingEntity target) {
        if (!CallerAuthority
                .after(EntityDeathRuntime.class, "onVanillaDeathCompleted").isAcademy()) return;
        var attempt = attempt(target);
        if (attempt != null && !attempt.accepted && !attempt.simulating) return;
        if (((LivingEntityDamageInvoker) target).academy$isDead()) VANILLA_DEATH_OBSERVED.add(target);
        boolean projected = HealthDamageObservations.hasLethalDamageReceipt(target);
        if (attempt != null || projected) COMPLETED.add(target);
        HealthDamageObservations.recordDeathCompleted(target);
        if (attempt == null && projected) {
            var source = HealthDamageObservations.currentSource(target);
            if (source != null) notifySkillKill(target, source);
        }
        if (target instanceof ServerPlayer player) {
            EntityCutEffectRuntime.playerDeathAccepted(player);
        }
    }

    public static boolean tryBeginDeathLoot(LivingEntity target) {
        var attempt = attempt(target);
        if (attempt == null) return true;
        if (attempt.lootStarted) return false;
        attempt.lootStarted = true;
        return true;
    }

    public static void notifySkillKill(LivingEntity target, DamageSource source) {
        var attempt = attempt(target);
        boolean claimed = HealthDamageObservations.claimSkillKillNotification(target);
        if (attempt == null && COMPLETED.contains(target) && !claimed) return;
        if (attempt != null) {
            if (attempt.skillKillSent) return;
            attempt.skillKillSent = true;
        }
        try {
            if (MagneticWeaponAttackContext.onKill(source, target)) return;
            if (source instanceof SkillDamageSource skillSource
                    && skillSource.getEntity() instanceof ServerPlayer player) {
                if (skillSource instanceof ReflectedSkillDamageSource reflected
                        && !reflected.shouldTriggerSkillCallbacks()) return;
                skillSource.getSkill().onKill(player, target);
            }
        } catch (RuntimeException error) {
            AcademyCraft.LOGGER.warn("Completed skill kill notification failed for {}", target.getUUID(), error);
        }
    }

    private static void prepareAttribution(ServerLevel level, LivingEntity target, DamageSource source) {
        var player = PvpSetting.resolveAttacker(source);
        if (player != null) target.setLastHurtByPlayer(player, 100);
        if (source.getEntity() instanceof LivingEntity attacker) target.setLastHurtByMob(attacker);
        if (target.getLastDamageSource() != source) {
            target.getCombatTracker().recordDamage(source, Math.max(1, target.getMaxHealth()));
        }
        var invoker = (LivingEntityDamageInvoker) target;
        invoker.academy$setLastDamageSource(source);
        invoker.academy$setLastDamageStamp(level.getGameTime());
    }

    private static void simulateEntityDeath(ServerLevel level, LivingEntity target, Attempt attempt) {
        var source = attempt.source;
        var invoker = (LivingEntityDamageInvoker) target;
        if (attempt.credit != null) attempt.credit.awardKillScore(target, source);
        if (target.isSleeping()) target.stopSleeping();
        target.stopUsingItem();
        if (target.hasCustomName()) {
            AcademyCraft.LOGGER.info("Named entity {} died: {}", target, attempt.message.getString());
        }
        invoker.academy$handleKillingBlow();
        target.getCombatTracker().recheckStatus();
        var killer = source.getEntity();
        if (killer == null || killer.killedEntity(level, target, source)) {
            target.gameEvent(GameEvent.ENTITY_DIE);
            if (!attempt.lootStarted) invoker.academy$dropAllDeathLoot(level, source);
            invoker.academy$createWitherRose(attempt.credit);
        }
        level.broadcastEntityEvent(target, (byte) 3);
        target.setPose(Pose.DYING);
    }

    /** Mirrors ServerPlayer.die, including the client-unloaded handshake used by respawn. */
    private static void simulatePlayerDeath(ServerLevel level, ServerPlayer player, Attempt attempt) {
        if (!attempt.playerGameEvent) player.gameEvent(GameEvent.ENTITY_DIE);
        sendPlayerDeathMessage(level, player, attempt.message);
        ((PlayerDeathInvoker) player).academy$removeEntitiesOnShoulder();
        if (level.getGameRules().get(GameRules.FORGIVE_DEAD_PLAYERS)) {
            ((ServerPlayerDeathInvoker) player).academy$tellNeutralMobsThatIDied();
        }
        if (!player.isSpectator() && !attempt.lootStarted) {
            ((LivingEntityDamageInvoker) player).academy$dropAllDeathLoot(level, attempt.source);
        }
        level.getScoreboard().forAllObjectives(ObjectiveCriteria.DEATH_COUNT, player, ScoreAccess::increment);
        if (attempt.credit != null) {
            player.awardStat(Stats.ENTITY_KILLED_BY.get(attempt.credit.getType()));
            attempt.credit.awardKillScore(player, attempt.source);
            ((LivingEntityDamageInvoker) player).academy$createWitherRose(attempt.credit);
        }
        level.broadcastEntityEvent(player, (byte) 3);
        player.awardStat(Stats.DEATHS);
        player.resetStat(Stats.CUSTOM.get(Stats.TIME_SINCE_DEATH));
        player.resetStat(Stats.CUSTOM.get(Stats.TIME_SINCE_REST));
        player.clearFire();
        player.setTicksFrozen(0);
        player.setSharedFlagOnFire(false);
        player.getCombatTracker().recheckStatus();
        player.setLastDeathLocation(Optional.of(GlobalPos.of(level.dimension(), player.blockPosition())));
        if (player.connection != null) player.connection.markClientUnloadedAfterDeath();
    }

    private static void sendPlayerDeathMessage(ServerLevel level, ServerPlayer player, Component message) {
        VectorHealthSnapshot.endForDeath(player);
        if (player.connection == null) return;
        if (!level.getGameRules().get(GameRules.SHOW_DEATH_MESSAGES)) {
            player.connection.send(new ClientboundPlayerCombatKillPacket(player.getId(), CommonComponents.EMPTY));
            return;
        }
        player.connection.send(new ClientboundPlayerCombatKillPacket(player.getId(), message),
                PacketSendListener.exceptionallySend(() -> {
                    var explanation = Component.translatable("death.attack.message_too_long",
                            Component.literal(message.getString(256)).withStyle(ChatFormatting.YELLOW));
                    var fallback = Component.translatable("death.attack.even_more_magic", player.getDisplayName())
                            .withStyle(style -> style.withHoverEvent(new HoverEvent.ShowText(explanation)));
                    return new ClientboundPlayerCombatKillPacket(player.getId(), fallback);
                }));
        var players = level.getServer().getPlayerList();
        var team = player.getTeam();
        if (team == null || team.getDeathMessageVisibility() == Team.Visibility.ALWAYS) {
            players.broadcastSystemMessage(message, false);
        } else if (team.getDeathMessageVisibility() == Team.Visibility.HIDE_FOR_OTHER_TEAMS) {
            players.broadcastSystemToTeam(player, message);
        } else if (team.getDeathMessageVisibility() == Team.Visibility.HIDE_FOR_OWN_TEAM) {
            players.broadcastSystemToAllExceptTeam(player, message);
        }
    }

    private static void triggerZeroHealthHurt(LivingEntity target, DamageSource source) {
        try {
            target.invulnerableTime = 0;
            target.hurt(source, 0.01f);
        } catch (RuntimeException error) {
            AcademyCraft.LOGGER.warn("Zero-health hurt probe failed for {}", target.getUUID(), error);
        }
    }

    private static void forceRemoveBypassingGuards(LivingEntity target) {
        target.setRemoved(Entity.RemovalReason.KILLED);
        if (target.isRemoved()) return;
        EntityRemovalBridge.forceRemove(target, Entity.RemovalReason.KILLED);
    }

    private static void enforceDepletedHealth(LivingEntity target) {
        TrueHealthOffsetRuntime.commitDeath(target);
        HealthLossGuards.maintenance(target, () -> EntityControlApi.forceSetTrueHealth(target, 0));
    }

    private static Attempt attempt(LivingEntity target) {
        for (var attempt = ACTIVE.get(); attempt != null; attempt = attempt.previous) {
            if (attempt.target == target) return attempt;
        }
        return null;
    }

    private static final class Attempt {
        private final LivingEntity target;
        private final DamageSource source;
        private final LivingEntity credit;
        private final Component message;
        private final Attempt previous;
        private boolean accepted;
        private boolean simulating;
        private boolean lootStarted;
        private boolean skillKillSent;
        private boolean playerGameEvent;

        private Attempt(LivingEntity target, DamageSource source, Attempt previous) {
            this.target = target;
            this.source = source;
            this.credit = target.getKillCredit();
            this.message = target.getCombatTracker().getDeathMessage();
            this.previous = previous;
        }
    }

    private static final class EntityRemovalBridge {
        private static final @Nullable Field REMOVAL_REASON_FIELD = resolveField(Entity.RemovalReason.class);
        private static final @Nullable Field LEVEL_CALLBACK_FIELD = resolveField(EntityInLevelCallback.class);

        private static @Nullable Field resolveField(Class<?> fieldType) {
            for (Field field : Entity.class.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers()) && field.getType() == fieldType) {
                    if (field.trySetAccessible()) return field;
                }
            }
            return null;
        }

        static void forceRemove(Entity entity, Entity.RemovalReason reason) {
            if (REMOVAL_REASON_FIELD == null) return;
            try {
                if (REMOVAL_REASON_FIELD.get(entity) == null) {
                    REMOVAL_REASON_FIELD.set(entity, reason);
                }
                if (reason.shouldDestroy()) {
                    entity.stopRiding();
                }
                entity.getPassengers().forEach(Entity::stopRiding);
                if (LEVEL_CALLBACK_FIELD != null
                        && LEVEL_CALLBACK_FIELD.get(entity) instanceof EntityInLevelCallback callback) {
                    callback.onRemove(reason);
                }
            } catch (Throwable ignored) {
            }
        }
    }
}
