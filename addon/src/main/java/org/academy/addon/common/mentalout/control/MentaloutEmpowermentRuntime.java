package org.academy.addon.common.mentalout.control;

import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.addon.common.mentalout.skills.lv5.MindDestruction;
import org.academy.addon.common.mentalout.skills.lv5.WideAreaInterference;
import org.academy.addon.registry.AddonAttachmentTypes;
import org.academy.addon.registry.AddonSkills;
import org.academy.api.common.ability.program.ProgramActionTransaction;
import org.academy.api.common.attribute.PlayerAttributes;
import org.academy.api.server.ability.AbilityResourceAccount;
import org.academy.api.server.ability.CoordinatedEmpowermentQuery;
import org.academy.api.server.ability.CpSponsorshipService;
import org.jspecify.annotations.Nullable;
import java.util.*;
import static org.academy.AcademyServices.ABILITIES;
import static org.academy.AcademyServices.COMBAT;

@EventBusSubscriber
public final class MentaloutEmpowermentRuntime {
    private static final int SYNC_INTERVAL_TICKS = 10;
    private static final int MIRRORED_EFFECT_TICKS = 35;
    private static final double MAX_LINK_RANGE = 128.0;

    private static final ResourceLocation ATTACK_MOD_ID = AcademyCraft.academy("mentalout_empowerment_attack");
    private static final ResourceLocation MUSCLE_MOD_ID = AcademyCraft.academy("mentalout_empowerment_muscle");
    private static final ResourceLocation RESISTANCE_MOD_ID = AcademyCraft.academy("mentalout_empowerment_true_resistance");

    private static final Set<Holder<MobEffect>> WIDE_AREA_EFFECTS = Set.of(
            MobEffects.DAMAGE_BOOST,
            MobEffects.MOVEMENT_SPEED,
            MobEffects.JUMP,
            MobEffects.DAMAGE_RESISTANCE
    );

    private static final Map<UUID, Session> BY_CONTROLLER = new HashMap<>();
    private static final Map<UUID, UUID> COORDINATED_TARGET_TO_CONTROLLER = new HashMap<>();
    private static boolean hooksInstalled;
    private static volatile @Nullable MinecraftServer currentServer;

    private MentaloutEmpowermentRuntime() {
    }

    public static synchronized void installHooks() {
        if (hooksInstalled) return;
        hooksInstalled = true;
        CoordinatedEmpowermentQuery.install(new QueryProvider());
        CpSponsorshipService.install(MentaloutEmpowermentRuntime::reserveCpShortfall);
    }

    public static Mode modeOf(ServerPlayer controller) {
        var session = BY_CONTROLLER.get(controller.getUUID());
        return session == null ? Mode.NONE : session.mode;
    }

    public static @Nullable UUID coordinatedTargetOf(ServerPlayer controller) {
        var session = BY_CONTROLLER.get(controller.getUUID());
        return session != null && session.mode == Mode.COORDINATED ? session.coordinatedTarget : null;
    }

    private static boolean eligible(ServerPlayer controller, @Nullable LivingEntity target, double range) {
        return target != null && target != controller && controller.isAlive() && !controller.hasDisconnected()
                && target.isAlive() && !target.isRemoved() && controller.level() == target.level()
                && controller.serverLevel().getEntity(target.getUUID()) == target
                && controller.distanceToSqr(target) <= range * range;
    }

    private static @Nullable Session coordinated(ServerPlayer controller, @Nullable LivingEntity target) {
        if (!eligible(controller, target, MAX_LINK_RANGE)) return null;
        return new Session(controller.getUUID(), Mode.COORDINATED, target.getUUID(), null);
    }

    private static @Nullable Session wideArea(ServerPlayer controller, @Nullable Collection<? extends LivingEntity> targets) {
        if (!controller.isAlive() || controller.hasDisconnected()) return null;
        Set<UUID> explicitIds = null;
        if (targets != null) {
            explicitIds = new LinkedHashSet<>();
            for (var target : targets) {
                if (eligible(controller, target, WideAreaInterference.MAX_COMMAND_RANGE)) {
                    explicitIds.add(target.getUUID());
                }
            }
            if (explicitIds.isEmpty()) return null;
        }
        return new Session(controller.getUUID(), Mode.WIDE_AREA, null, explicitIds);
    }

    public static boolean startCoordinated(@Nullable ServerPlayer controller, @Nullable LivingEntity target) {
        return controller != null && start(controller, coordinated(controller, target));
    }

    public static boolean startWideArea(@Nullable ServerPlayer controller, @Nullable Collection<? extends LivingEntity> explicitTargets) {
        return controller != null && start(controller, wideArea(controller, explicitTargets));
    }

    private static boolean start(ServerPlayer controller, @Nullable Session session) {
        if (session == null) return false;
        try (var change = replace(controller, session)) {
            change.released();
        }
        return true;
    }

    public static ProgramActionTransaction.ProgramAction coordinatedAction(ServerPlayer controller, LivingEntity target) {
        return () -> replace(controller, coordinated(controller, target));
    }

    public static ProgramActionTransaction.ProgramAction wideAreaAction(ServerPlayer controller, List<LivingEntity> targets) {
        var snapshot = List.copyOf(targets);
        return () -> replace(controller, wideArea(controller, snapshot));
    }

    private interface SessionChange extends ProgramActionTransaction.Undo {
        @Override
        void close();
    }

    private static SessionChange replace(ServerPlayer controller, @Nullable Session next) {
        if (next == null) throw new IllegalStateException("No valid empowerment target");
        installHooks();
        var server = controller.serverLevel().getServer();
        currentServer = server;
        var previous = BY_CONTROLLER.get(next.controllerId);
        var owner = next.coordinatedTarget == null ? null : COORDINATED_TARGET_TO_CONTROLLER.get(next.coordinatedTarget);
        var displaced = owner == null || owner.equals(next.controllerId) ? null : BY_CONTROLLER.get(owner);
        var modifiers = new HashMap<UUID, Modifiers>();
        var affected = new HashSet<UUID>();
        if (previous != null) affected.addAll(previous.appliedTargets);
        if (displaced != null) affected.addAll(displaced.appliedTargets);
        if (next.coordinatedTarget != null) affected.add(next.coordinatedTarget);
        if (next.explicitWideTargets != null) affected.addAll(next.explicitWideTargets);
        for (var id : affected) {
            var target = findLiving(server, id);
            if (target != null) modifiers.put(id, Modifiers.capture(target));
        }
        var undo = new SessionChange() {
            private boolean released;

            @Override
            public void close() {
                if (released || BY_CONTROLLER.get(next.controllerId) != next) return;
                stop(next.controllerId, server);
                restore(server, previous);
                restore(server, displaced);
                modifiers.forEach((id, snapshot) -> {
                    var target = findLiving(server, id);
                    if (target != null && target.isAlive() && BY_CONTROLLER.values().stream()
                            .anyMatch(session -> session.appliedTargets.contains(id))) {
                        snapshot.restore(target);
                    }
                });
            }

            @Override
            public void released() {
                if (released || BY_CONTROLLER.get(next.controllerId) != next) return;
                next.published = true;
                if (next.coordinatedTarget != null) {
                    var linked = findLiving(server, next.coordinatedTarget);
                    if (linked != null) {
                        controller.setData(AddonAttachmentTypes.COORDINATED_TARGET.get(), linked.getId());
                        if (linked instanceof ServerPlayer player
                                && (previous == null || !next.coordinatedTarget.equals(previous.coordinatedTarget))) {
                            player.displayClientMessage(Component.translatable(
                                    "message.academy.mentalout.coordinated_by", controller.getDisplayName()), true);
                        }
                    }
                }
                for (var id : next.appliedTargets) {
                    var target = findLiving(server, id);
                    if (target != null) mirrorEffects(controller, target, next);
                }
                released = true;
            }
        };
        stop(next.controllerId, server);
        if (displaced != null) stop(displaced.controllerId, server);
        try {
            activate(controller, next);
        } catch (RuntimeException failure) {
            undo.close();
            throw failure;
        }
        return undo;
    }

    private static void restore(MinecraftServer server, @Nullable Session previous) {
        if (previous == null || BY_CONTROLLER.containsKey(previous.controllerId)) return;
        var controller = server.getPlayerList().getPlayer(previous.controllerId);
        if (controller == null || !controller.isAlive() || controller.hasDisconnected()) return;
        if (previous.coordinatedTarget != null && (COORDINATED_TARGET_TO_CONTROLLER.containsKey(previous.coordinatedTarget)
                || !eligible(controller, findLiving(server, previous.coordinatedTarget), MAX_LINK_RANGE))) return;
        if (previous.coordinatedTarget != null) {
            COORDINATED_TARGET_TO_CONTROLLER.put(previous.coordinatedTarget, previous.controllerId);
            if (previous.published) {
                var linked = findLiving(server, previous.coordinatedTarget);
                if (linked != null) controller.setData(AddonAttachmentTypes.COORDINATED_TARGET.get(), linked.getId());
            }
        }
        if (previous.mode == Mode.WIDE_AREA) {
            previous.appliedTargets.removeIf(id -> !eligible(controller, findLiving(server, id),
                    WideAreaInterference.MAX_COMMAND_RANGE));
        }
        BY_CONTROLLER.put(previous.controllerId, previous);
    }

    private static void activate(ServerPlayer controller, Session session) {
        BY_CONTROLLER.put(session.controllerId, session);
        if (session.coordinatedTarget == null) {
            syncWideArea(controller, session);
        } else {
            COORDINATED_TARGET_TO_CONTROLLER.put(session.coordinatedTarget, session.controllerId);
            var target = findLiving(controller.serverLevel().getServer(), session.coordinatedTarget);
            if (target == null) throw new IllegalStateException("Empowerment target disappeared");
            applyCoordinatedToTarget(controller, target, session);
        }
    }

    public static void stop(@Nullable ServerPlayer controller) {
        if (controller == null) return;
        stop(controller.getUUID(), controller.serverLevel().getServer());
    }

    private static void stop(UUID controllerId, @Nullable MinecraftServer server) {
        var session = BY_CONTROLLER.remove(controllerId);
        if (session == null) return;
        if (session.coordinatedTarget != null) {
            COORDINATED_TARGET_TO_CONTROLLER.remove(session.coordinatedTarget, controllerId);
            if (session.published && server != null) {
                var controller = server.getPlayerList().getPlayer(controllerId);
                if (controller != null) controller.removeData(AddonAttachmentTypes.COORDINATED_TARGET.get());
            }
        }
        if (server != null) {
            for (var targetId : session.appliedTargets) {
                var entity = findLiving(server, targetId);
                if (entity != null) removeModifiers(entity);
            }
        }
    }

    private static AbilityResourceAccount.@Nullable Debit reserveCpShortfall(UUID targetPlayerId, float shortfall) {
        var server = currentServer;
        if (server == null || !server.isSameThread()) return null;
        var target = server.getPlayerList().getPlayer(targetPlayerId);
        if (target == null || target.hasDisconnected()) return null;
        var controller = CoordinatedEmpowermentQuery.coordinatorOf(target);
        if (controller == null || !eligible(controller, target, MAX_LINK_RANGE)) return null;
        var session = BY_CONTROLLER.get(controller.getUUID());
        if (session == null || !session.published || !targetPlayerId.equals(session.coordinatedTarget)) return null;
        return ABILITIES.system(controller).getPlayerCPManager()
                .resourceAccount(controller, AddonSkills.WIDE_AREA_INTERFERENCE.get(), 20).debit(shortfall);
    }

    private static void applyCoordinatedToTarget(ServerPlayer controller, LivingEntity target, Session session) {
        var system = ABILITIES.system(controller);
        var abilityPower = Math.max(
                system.getPlayerAbilityPowerMultiplier(controller.getUUID()),
                system.getPlayerDamageMultiplier(controller.getUUID()));
        double attackBonus = 5.0 * (1.0 + abilityPower);
        syncAddModifier(target.getAttribute(Attributes.ATTACK_DAMAGE), ATTACK_MOD_ID, attackBonus);

        double trueResistance = effectiveTrueResistance(controller);
        syncAddModifier(target.getAttribute(PlayerAttributes.TRUE_RESISTANCE), RESISTANCE_MOD_ID, trueResistance);

        if (!(target instanceof ServerPlayer)) {
            double muscle = controller.getAttributeValue(PlayerAttributes.MUSCLE_STRENGTH);
            syncAddModifier(target.getAttribute(PlayerAttributes.MUSCLE_STRENGTH), MUSCLE_MOD_ID, muscle);
        } else {
            removeModifier(target.getAttribute(PlayerAttributes.MUSCLE_STRENGTH), MUSCLE_MOD_ID);
        }
        session.appliedTargets.add(target.getUUID());
        if (session.published) mirrorEffects(controller, target, session);
    }

    private static void syncWideArea(ServerPlayer controller, Session session) {
        var server = controller.serverLevel().getServer();
        var system = ABILITIES.system(controller);
        var abilityPower = Math.max(
                system.getPlayerAbilityPowerMultiplier(controller.getUUID()),
                system.getPlayerDamageMultiplier(controller.getUUID()));
        double attackBonus = 2.0 * (1.0 + abilityPower);
        double trueResistance = effectiveTrueResistance(controller);

        List<LivingEntity> activeTargets = new ArrayList<>();
        if (session.explicitWideTargets != null) {
            for (var id : session.explicitWideTargets) {
                var living = findLiving(server, id);
                if (eligible(controller, living, WideAreaInterference.MAX_COMMAND_RANGE)) {
                    activeTargets.add(living);
                }
            }
        } else {
            for (var living : MentaloutControlContext.subjects(controller)) {
                if (eligible(controller, living, WideAreaInterference.MAX_COMMAND_RANGE)) {
                    activeTargets.add(living);
                }
            }
        }

        Set<UUID> currentIds = new HashSet<>();
        for (var target : activeTargets) {
            currentIds.add(target.getUUID());
            syncAddModifier(target.getAttribute(Attributes.ATTACK_DAMAGE), ATTACK_MOD_ID, attackBonus);
            syncAddModifier(target.getAttribute(PlayerAttributes.TRUE_RESISTANCE), RESISTANCE_MOD_ID, trueResistance);
            removeModifier(target.getAttribute(PlayerAttributes.MUSCLE_STRENGTH), MUSCLE_MOD_ID);
            if (session.published) mirrorEffects(controller, target, session);
        }

        for (var previousId : List.copyOf(session.appliedTargets)) {
            if (!currentIds.contains(previousId)) {
                var removed = findLiving(server, previousId);
                if (removed != null) removeModifiers(removed);
                session.appliedTargets.remove(previousId);
            }
        }
        session.appliedTargets.addAll(currentIds);
    }

    private static double effectiveTrueResistance(ServerPlayer controller) {
        var instance = controller.getAttribute(PlayerAttributes.TRUE_RESISTANCE);
        return instance == null ? 0.0 : Math.max(0.0, instance.getValue());
    }

    private static void mirrorEffects(ServerPlayer controller, LivingEntity target, Session session) {
        if (session.mode == Mode.COORDINATED && target instanceof ServerPlayer) return;
        for (var effect : controller.getActiveEffects()) {
            if (session.mode == Mode.WIDE_AREA ? WIDE_AREA_EFFECTS.contains(effect.getEffect())
                    : effect.getEffect().value().isBeneficial()) {
                mirrorEffect(target, effect);
            }
        }
    }

    private static void mirrorEffect(LivingEntity target, MobEffectInstance source) {
        var existing = target.getEffect(source.getEffect());
        if (existing != null && existing.getAmplifier() > source.getAmplifier()) return;
        target.addEffect(new MobEffectInstance(
                source.getEffect(),
                Math.min(source.getDuration(), MIRRORED_EFFECT_TICKS),
                source.getAmplifier(),
                true,
                false,
                true
        ));
    }

    private static void syncAddModifier(@Nullable AttributeInstance instance,
                                        ResourceLocation id, double value) {
        if (instance == null) return;
        if (!Double.isFinite(value) || value <= 0.0) {
            instance.removeModifier(id);
            return;
        }
        var current = instance.getModifier(id);
        if (current != null && Math.abs(current.amount() - value) < 1.0e-4) return;
        instance.removeModifier(id);
        instance.addTransientModifier(new AttributeModifier(id, value, AttributeModifier.Operation.ADD_VALUE));
    }

    private static void removeModifier(@Nullable AttributeInstance instance,
                                       ResourceLocation id) {
        if (instance != null) instance.removeModifier(id);
    }

    private static void removeModifiers(LivingEntity entity) {
        removeModifier(entity.getAttribute(Attributes.ATTACK_DAMAGE), ATTACK_MOD_ID);
        removeModifier(entity.getAttribute(PlayerAttributes.MUSCLE_STRENGTH), MUSCLE_MOD_ID);
        removeModifier(entity.getAttribute(PlayerAttributes.TRUE_RESISTANCE), RESISTANCE_MOD_ID);
    }

    private static @Nullable LivingEntity findLiving(MinecraftServer server, UUID id) {
        for (var level : server.getAllLevels()) {
            var entity = level.getEntity(id);
            if (entity instanceof LivingEntity living) return living;
        }
        return null;
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        var server = event.getServer();
        currentServer = server;
        if (BY_CONTROLLER.isEmpty() || server.getTickCount() % SYNC_INTERVAL_TICKS != 0) return;
        for (var controllerId : List.copyOf(BY_CONTROLLER.keySet())) {
            var session = BY_CONTROLLER.get(controllerId);
            if (session == null) continue;
            var controller = server.getPlayerList().getPlayer(controllerId);
            if (controller == null || !controller.isAlive() || controller.hasDisconnected()) {
                stop(controllerId, server);
                continue;
            }
            if (session.mode == Mode.COORDINATED) {
                var target = session.coordinatedTarget == null ? null : findLiving(server, session.coordinatedTarget);
                if (target == null || !target.isAlive() || target.isRemoved()
                        || target.level() != controller.level()
                        || target.distanceToSqr(controller) > MAX_LINK_RANGE * MAX_LINK_RANGE) {
                    stop(controllerId, server);
                    continue;
                }
                applyCoordinatedToTarget(controller, target, session);
            } else if (session.mode == Mode.WIDE_AREA) {
                syncWideArea(controller, session);
            }
        }
    }

    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event) {
        var id = event.getEntity().getUUID();
        var server = event.getEntity().level().getServer();
        if (BY_CONTROLLER.containsKey(id)) stop(id, server);
        var owner = COORDINATED_TARGET_TO_CONTROLLER.get(id);
        if (owner != null) stop(owner, server);
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            var server = player.serverLevel().getServer();
            stop(player.getUUID(), server);
            var owner = COORDINATED_TARGET_TO_CONTROLLER.get(player.getUUID());
            if (owner != null) stop(owner, server);
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent ignored) {
        BY_CONTROLLER.clear();
        COORDINATED_TARGET_TO_CONTROLLER.clear();
        currentServer = null;
    }

    public enum Mode {
        NONE,
        COORDINATED,
        WIDE_AREA
    }

    private record Modifiers(double attack, double muscle, double resistance) {
        static Modifiers capture(LivingEntity target) {
            return new Modifiers(amount(target.getAttribute(Attributes.ATTACK_DAMAGE), ATTACK_MOD_ID),
                    amount(target.getAttribute(PlayerAttributes.MUSCLE_STRENGTH), MUSCLE_MOD_ID),
                    amount(target.getAttribute(PlayerAttributes.TRUE_RESISTANCE), RESISTANCE_MOD_ID));
        }

        private static double amount(@Nullable AttributeInstance attribute, ResourceLocation id) {
            var modifier = attribute == null ? null : attribute.getModifier(id);
            return modifier == null ? 0 : modifier.amount();
        }

        void restore(LivingEntity target) {
            syncAddModifier(target.getAttribute(Attributes.ATTACK_DAMAGE), ATTACK_MOD_ID, attack);
            syncAddModifier(target.getAttribute(PlayerAttributes.MUSCLE_STRENGTH), MUSCLE_MOD_ID, muscle);
            syncAddModifier(target.getAttribute(PlayerAttributes.TRUE_RESISTANCE), RESISTANCE_MOD_ID, resistance);
        }
    }

    private static final class Session {
        private final UUID controllerId;
        private final Mode mode;
        private final @Nullable UUID coordinatedTarget;
        private final @Nullable Set<UUID> explicitWideTargets;
        private final Set<UUID> appliedTargets = new HashSet<>();
        private boolean published;

        private Session(UUID controllerId, Mode mode, @Nullable UUID coordinatedTarget,
                        @Nullable Set<UUID> explicitWideTargets) {
            this.controllerId = controllerId;
            this.mode = mode;
            this.coordinatedTarget = coordinatedTarget;
            this.explicitWideTargets = explicitWideTargets;
        }
    }

    private static final class QueryProvider implements CoordinatedEmpowermentQuery.Provider {
        @Override
        public @Nullable ServerPlayer coordinatorOf(LivingEntity target) {
            var server = currentServer;
            if (server == null) return null;
            var ownerId = COORDINATED_TARGET_TO_CONTROLLER.get(target.getUUID());
            if (ownerId == null) return null;
            var owner = server.getPlayerList().getPlayer(ownerId);
            if (owner == null || !owner.isAlive() || owner.hasDisconnected()
                    || owner.level() != target.level()
                    || owner.distanceToSqr(target) > MAX_LINK_RANGE * MAX_LINK_RANGE) {
                return null;
            }
            return owner;
        }

        @Override
        public @Nullable LivingEntity coordinatedTargetOf(ServerPlayer coordinator) {
            var server = currentServer;
            if (server == null) return null;
            var session = BY_CONTROLLER.get(coordinator.getUUID());
            if (session == null || session.mode != Mode.COORDINATED || session.coordinatedTarget == null) return null;
            var target = findLiving(server, session.coordinatedTarget);
            if (target == null || !target.isAlive() || target.isRemoved()
                    || target.level() != coordinator.level()
                    || target.distanceToSqr(coordinator) > MAX_LINK_RANGE * MAX_LINK_RANGE) {
                return null;
            }
            return target;
        }

        @Override
        public boolean isCoordinatedAlly(@Nullable ServerPlayer player, @Nullable LivingEntity candidate) {
            if (player == null || candidate == null) return false;
            var coordinator = coordinatorOf(player);
            if (coordinator != null) {
                if (candidate == coordinator) return true;
                var roster = MentaloutControlContext.get(coordinator);
                if (roster != null && roster.contains(candidate.getUUID())) return true;
                if (COMBAT.preventsFriendlyFire(coordinator, candidate)) return true;
            }
            var session = BY_CONTROLLER.get(player.getUUID());
            return session != null && session.mode == Mode.COORDINATED && session.coordinatedTarget != null
                    && session.coordinatedTarget.equals(candidate.getUUID());
        }

        @Override
        public boolean isHostileToCoordinatedPair(@Nullable ServerPlayer empoweredPlayer, @Nullable LivingEntity candidate) {
            if (empoweredPlayer == null || candidate == null || candidate == empoweredPlayer
                    || !candidate.isAlive() || candidate.isRemoved()) return false;
            if (isCoordinatedAlly(empoweredPlayer, candidate)) return false;
            if (COMBAT.preventsFriendlyFire(empoweredPlayer, candidate)
                    || COMBAT.preventsPvp(empoweredPlayer, candidate)) return false;
            var coordinator = coordinatorOf(empoweredPlayer);
            if (MindDestruction.Server.isHostileTarget(empoweredPlayer, candidate)) return true;
            return coordinator != null && MindDestruction.Server.isHostileTarget(coordinator, candidate);
        }

        @Override
        public List<LivingEntity> hostileTargetsForCoordinatedPair(@Nullable ServerPlayer empoweredPlayer, double range, int limit) {
            if (empoweredPlayer == null || range <= 0.0 || limit <= 0) {
                return List.of();
            }
            var level = empoweredPlayer.level();
            var center = empoweredPlayer.getEyePosition();
            var rangeSq = range * range;
            var box = empoweredPlayer.getBoundingBox().inflate(range);
            var list = level.getEntitiesOfClass(LivingEntity.class, box, entity ->
                    entity.getBoundingBox().getCenter().distanceToSqr(center) <= rangeSq
                            && isHostileToCoordinatedPair(empoweredPlayer, entity));
            list.sort(Comparator.comparingDouble(e -> e.getBoundingBox().getCenter().distanceToSqr(center)));
            return list.size() > limit ? list.subList(0, limit) : list;
        }

        @Override
        public boolean hasCoordinatorPainSuppression(@Nullable LivingEntity target) {
            if (target == null) return false;
            var mod = target.getAttribute(PlayerAttributes.TRUE_RESISTANCE);
            return mod != null && mod.getModifier(RESISTANCE_MOD_ID) != null;
        }

        @Override
        public boolean tryTriggerSharedFlashing(ServerPlayer coordinator, LivingEntity attacker) {
            return false;
        }
    }
}
