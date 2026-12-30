package org.academy.internal.common.ability.program;

import org.academy.internal.common.ability.program.registry.CommonProgramNodeCatalog;


import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.Projectile;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.event.SkillExecutionFinishEvent;
import org.academy.api.server.ability.program.ProgramSkillCasting;
import org.academy.api.server.ability.AbilitySystemServer;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

import java.util.*;

/**
 * Server-authoritative automatic entry dispatch for every programmable ability category.
 */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class AbilityProgramTriggerRuntime {
    private static final Map<UUID, MovementState> MOVEMENT = new HashMap<>();
    private static final Map<UUID, Object> PENDING_MELEE = new HashMap<>();
    private static final Set<UUID> EXECUTING = new HashSet<>();
    private static final Map<UUID, Object> DAMAGE_ATTACKERS = new HashMap<>();
    private static final Map<UUID, Float> DAMAGE_AMOUNTS = new HashMap<>();
    private static final Map<UUID, Object> MELEE_TARGETS = new HashMap<>();
    private static final Map<UUID, String> CHAT_MESSAGES = new HashMap<>();
    private static final Map<UUID, UUID> CHAT_SENDERS = new HashMap<>();
    private static final Map<UUID, Identifier> TRIGGER_SKILLS = new HashMap<>();
    private static final ScopedValue<Launch> LAUNCH = ScopedValue.newInstance();

    private AbilityProgramTriggerRuntime() {
    }

    static boolean executing(ServerPlayer player) {
        return EXECUTING.contains(player.getUUID());
    }

    static void launch(ServerPlayer player, Projectile shot) {
        var launch = new Launch(player, shot.getUUID());
        ScopedValue.where(LAUNCH, launch).run(() -> dispatch(player, ProgramTriggers.Type.OWNED_PROJECTILE, null));
    }

    static Optional<UUID> currentLaunch(Object caster) {
        return LAUNCH.isBound() && LAUNCH.get().player() == caster
                ? Optional.of(LAUNCH.get().projectile()) : Optional.empty();
    }

    private record Launch(ServerPlayer player, UUID projectile) {}

    @SubscribeEvent
    public static void onSkillFinished(SkillExecutionFinishEvent event) {
        if (event.continuous() || !event.successful()) return;
        var player = event.context().player();
        var id = player.getUUID();
        if (EXECUTING.contains(id) || ProgramSkillCasting.isProgramCast(player)) return;
        var previous = TRIGGER_SKILLS.put(id, event.context().skill().getKey());
        try {
            dispatch(player, ProgramTriggers.Type.SKILL, null);
        } finally {
            if (previous == null) TRIGGER_SKILLS.remove(id);
            else TRIGGER_SKILLS.put(id, previous);
        }
    }

    static @Nullable Identifier currentTriggerSkill(UUID player) {
        return TRIGGER_SKILLS.get(player);
    }

    @SubscribeEvent
    public static void onAttack(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer player
                && AbilitySystemServer.getSystem(player).findPlayerData(player.getUUID()).isPresent()) {
            PENDING_MELEE.put(player.getUUID(), event.getTarget());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onChat(ServerChatEvent event) {
        var player = event.getPlayer();
        var message = ProgramChatHistory.slice(event.getRawText(), 0,
                ProgramChatHistory.MAX_CODE_POINTS);
        var privateMessage = ProgramChatActions.privateForSender(player.getUUID(), message);
        var recipients = privateMessage ? List.of(player)
                : List.copyOf(player.level().getServer().getPlayerList().getPlayers());
        if (privateMessage) {
            event.setCanceled(true);
            player.sendSystemMessage(event.getMessage());
        }
        ProgramChatHistory.recordSentCoordinates(player.getUUID(), message);
        recipients.forEach(recipient -> ProgramChatHistory.record(recipient, message));
        for (var recipient : recipients) {
            var id = recipient.getUUID();
            var previous = CHAT_MESSAGES.put(id, message);
            var previousSender = CHAT_SENDERS.put(id, player.getUUID());
            try {
                dispatch(recipient, ProgramTriggers.Type.CHAT, null);
            } finally {
                if (previous == null) CHAT_MESSAGES.remove(id);
                else CHAT_MESSAGES.put(id, previous);
                if (previousSender == null) CHAT_SENDERS.remove(id);
                else CHAT_SENDERS.put(id, previousSender);
            }
        }
    }

    @SubscribeEvent
    public static void onJump(LivingEvent.LivingJumpEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            dispatch(player, ProgramTriggers.Type.MOVEMENT,
                    CommonProgramNodeCatalog.MovementCondition.JUMP);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            var attacker = event.getSource().getEntity();
            if (attacker == null) attacker = event.getSource().getDirectEntity();
            var id = player.getUUID();
            var previous = DAMAGE_ATTACKERS.get(id);
            var previousAmount = DAMAGE_AMOUNTS.put(id, event.getAmount());
            if (attacker == null) DAMAGE_ATTACKERS.remove(id);
            else DAMAGE_ATTACKERS.put(id, attacker);
            try {
                dispatch(player, ProgramTriggers.Type.HURT, null);
            } finally {
                if (previous == null) DAMAGE_ATTACKERS.remove(id);
                else DAMAGE_ATTACKERS.put(id, previous);
                if (previousAmount == null) DAMAGE_AMOUNTS.remove(id);
                else DAMAGE_AMOUNTS.put(id, previousAmount);
            }
        }
    }

    static Optional<Object> currentDamageAttacker(Object entity) {
        if (!(entity instanceof ServerPlayer player)) return Optional.empty();
        return Optional.ofNullable(DAMAGE_ATTACKERS.get(player.getUUID()));
    }

    static String currentChatMessage(UUID playerId) {
        return CHAT_MESSAGES.get(playerId);
    }

    static UUID currentChatSender(UUID playerId) {
        return CHAT_SENDERS.get(playerId);
    }

    static OptionalDouble currentDamageAmount(Object entity) {
        if (!(entity instanceof ServerPlayer player)) return OptionalDouble.empty();
        var amount = DAMAGE_AMOUNTS.get(player.getUUID());
        return amount == null ? OptionalDouble.empty() : OptionalDouble.of(amount);
    }

    static Optional<Object> currentMeleeTarget(Object entity) {
        if (!(entity instanceof ServerPlayer player)) return Optional.empty();
        return Optional.ofNullable(MELEE_TARGETS.get(player.getUUID()));
    }

    static ProgramInvocationContext invocation(
            ServerPlayer player,
            UUID programId,
            int slot,
            ProgramTriggers.Type trigger,
            CommonProgramNodeCatalog.@Nullable MovementCondition movement,
            long loopIndex
    ) {
        var id = player.getUUID();
        var invocation = new ProgramInvocationContext(
                programId,
                slot,
                trigger,
                movement,
                loopIndex,
                DAMAGE_ATTACKERS.get(id),
                DAMAGE_AMOUNTS.get(id),
                MELEE_TARGETS.get(id),
                CHAT_MESSAGES.get(id)
        );
        if (trigger == ProgramTriggers.Type.OWNED_PROJECTILE) {
            currentLaunch(player).ifPresent(invocation::bindLaunch);
        }
        return invocation;
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var id = player.getUUID();
        if (AbilitySystemServer.getSystem(player).findPlayerData(id).isEmpty()) return;
        var current = MovementState.capture(player);
        var previous = MOVEMENT.put(id, current);
        if (previous != null) {
            if (previous.sneaking != current.sneaking) {
                dispatch(player, ProgramTriggers.Type.MOVEMENT,
                        CommonProgramNodeCatalog.MovementCondition.SNEAK);
            }
            if (previous.sprinting != current.sprinting) {
                dispatch(player, ProgramTriggers.Type.MOVEMENT,
                        CommonProgramNodeCatalog.MovementCondition.SPRINT);
            }
            if (previous.elytra != current.elytra) {
                dispatch(player, ProgramTriggers.Type.MOVEMENT,
                        CommonProgramNodeCatalog.MovementCondition.ELYTRA);
            }
            if (previous.swimming != current.swimming) {
                dispatch(player, ProgramTriggers.Type.MOVEMENT,
                        CommonProgramNodeCatalog.MovementCondition.SWIM);
            }
        }
        var meleeTarget = PENDING_MELEE.remove(id);
        if (meleeTarget != null) {
            var previousTarget = MELEE_TARGETS.put(id, meleeTarget);
            try {
                dispatch(player, ProgramTriggers.Type.MELEE, null);
            } finally {
                if (previousTarget == null) MELEE_TARGETS.remove(id);
                else MELEE_TARGETS.put(id, previousTarget);
            }
        }
        dispatch(player, ProgramTriggers.Type.LOOP, null);
        dispatch(player, ProgramTriggers.Type.HEALTH, null);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        var id = event.getEntity().getUUID();
        MOVEMENT.remove(id);
        PENDING_MELEE.remove(id);
        EXECUTING.remove(id);
        DAMAGE_ATTACKERS.remove(id);
        DAMAGE_AMOUNTS.remove(id);
        MELEE_TARGETS.remove(id);
        CHAT_MESSAGES.remove(id);
        CHAT_SENDERS.remove(id);
        ProgramChatHistory.clear(id);
        ProgramChatActions.clear(id);
        ProgramTriggers.clear(id);
    }

    private static void dispatch(
            ServerPlayer player,
            ProgramTriggers.Type type,
            CommonProgramNodeCatalog.@Nullable MovementCondition movement
    ) {
        var id = player.getUUID();
        if (!EXECUTING.add(id)) return;
        try {
            AbilityProgramManager.executeTriggered(player, type, movement);
        } finally {
            EXECUTING.remove(id);
        }
    }

    private record MovementState(
            boolean sneaking,
            boolean sprinting,
            boolean elytra,
            boolean swimming
    ) {
        private static MovementState capture(ServerPlayer player) {
            return new MovementState(
                    player.isShiftKeyDown(),
                    player.isSprinting(),
                    player.isFallFlying(),
                    player.isSwimming()
            );
        }
    }
}
