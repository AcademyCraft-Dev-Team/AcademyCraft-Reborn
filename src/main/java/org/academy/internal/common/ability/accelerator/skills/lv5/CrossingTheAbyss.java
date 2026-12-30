package org.academy.internal.common.ability.accelerator.skills.lv5;

import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.server.ability.AbilityCastPresentation;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.hud.ability.ToggleStatusHud;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.resources.R;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.DevCondition;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.common.structure.StructureQueries;
import org.academy.api.server.ability.AbilitySoundFeedback;
import org.academy.api.server.ability.AcceleratorVisualEffects;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.program.PrecisionTarget;
import org.academy.api.server.damage.HealthDamageObservations;
import org.academy.api.server.damage.LivingDamageIntentEvent;
import org.academy.api.server.damage.LivingHealthCommitEvent;
import org.academy.api.server.damage.ShieldDamageCommitEvent;
import org.academy.api.server.damage.ShieldDamageIntentEvent;
import org.academy.api.server.util.ServerPlayerUtil;
import org.academy.internal.common.ability.program.ProgramDamage;
import org.academy.internal.common.ability.program.ProgramReach;
import org.academy.internal.common.skilldata.SkillData;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.sounds.SoundEvents;
import org.academy.api.server.ability.AbilityActorContext;
import org.academy.api.server.ability.AbilityCastRequest;
import org.academy.api.server.ability.AbilityExecutionHandle;
import org.academy.api.server.ability.AbilitySkillExecutor;
import org.academy.api.server.ability.EntityAbilityService;
import org.academy.api.server.ability.SkillTuning;
import org.academy.api.server.ability.WorldBlockTargets;
import org.academy.api.server.entity.EntityExecutionHandle;
import org.academy.api.server.entity.EntityExecutionState;
import org.academy.api.server.entity.EntityExecutionService;
import org.academy.api.server.entity.ShieldSuppressionLease;
import org.academy.api.server.entity.ShieldSuppressionService;
import org.academy.api.server.entity.VitalSuppressionLease;
import org.academy.api.server.entity.VitalSuppressionService;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.WhiteWing;
import org.academy.internal.common.ability.effect.TimedSkillEffectRuntime;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.world.damagesource.CtaFriendlyFireWhitelist;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.common.world.entity.misaka.protection.MisakaVitalState;
import org.academy.internal.server.entity.EntityVitalTransferRuntime;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Predicate;

import static org.lwjgl.glfw.GLFW.*;

public final class CrossingTheAbyss extends Skill {
    private static final float RESERVED_CP = 100.0f;
    public static final int SEPARATION_CP = 240;
    public static final int SEPARATION_DELAY_TICKS = 20;
    public static final int SEPARATION_ITERATION_POINTS = 80;
    public static final double SEPARATION_RANGE = 32.0;

    public CrossingTheAbyss() {
        super(Builder.of(AbilityCategories.ACCELERATOR.get())
                .damage()
                .level(AbilityLevel.LEVEL5)
                .energyCost(100_000)
                .passive()
                .initiallyDisabled()
                .allowHiddenDependencies()
                .maintenanceCost(RESERVED_CP)
                .cpCost(SEPARATION_CP)
                .longIterationTicks(SEPARATION_ITERATION_POINTS)
                .maxStacks(NO_STACK_LIMIT)
                .dependsOn(Skills.WHITE_WING)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL5))
                .devCondition(new DevCondition.DependencyCondition("White Wing", "academy:white_wing")));
    }

    @Override
    public void initClient() {
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        InputSystem.addKeyBinding(Client.KEY_NAME_TOGGLE, Client.CONFIG.getKeyBinding(
                Client.KEY_NAME_TOGGLE,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, GLFW_KEY_L, GLFW_RELEASE, GLFW_MOD_ALT)
        ), _ -> Client.toggle());
        InputSystem.addKeyBinding(Client.KEY_NAME_SEPARATE, Client.CONFIG.getKeyBinding(
                Client.KEY_NAME_SEPARATE,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, GLFW_KEY_L, GLFW_RELEASE,
                        GLFW_MOD_ALT | GLFW_MOD_CONTROL)
        ), _ -> Client.separate());
        ToggleStatusHud.Companion.registerStateProvider(Skills.CROSSING_THE_ABYSS.get(), () -> {
            var player = Minecraft.getInstance().player;
            return player != null && player.getData(AttachmentTypes.CROSSING_THE_ABYSS_ACTIVE.get());
        });
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
        EntityAbilityService.register(new AbilitySkillExecutor() {
            @Override public Skill skill() { return CrossingTheAbyss.this; }
            @Override public int minimumLevel() { return 5; }
            @Override public int cooldownTicks() { return 0; }
            @Override public double range() { return SEPARATION_RANGE; }
            @Override
            public @Nullable AbilityExecutionHandle start(AbilityActorContext actor, AbilityCastRequest request,
                                                Predicate<LivingEntity> permittedTarget) {
                var target = request.target();
                if (target == null || MisakaVitalState.protects(target) || !permittedTarget.test(target)) return null;
                var handle = EntityExecutionService.authorize(actor.subject(), target,
                        SkillDamageSource.of(actor.subject(), skill(), DamageTypes.CTA),
                        skill().getKey(), SEPARATION_DELAY_TICKS,
                        () -> permittedTarget.test(target) && EntityAbilityService.canAct(actor.subject())
                                && actor.subject().distanceToSqr(target) <= Math.pow(SEPARATION_RANGE
                                * SkillTuning.rangeMultiplier(actor.subject().level(), skill()), 2)
                                && StructureQueries.clearSightline((ServerLevel) actor.subject().level(),
                                actor.subject().getEyePosition(), target.getBoundingBox().getCenter()));
                if (handle != null) Server.playSeparationLock(actor.subject(), target, handle);
                return handle;
            }
        });
    }

    public static final class Client {
        public static final AbilitySystemClient.SkillInfo SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AbilityCategories.ACCELERATOR.get(),
                new AbilitySystemClient.SkillInfo(Skills.CROSSING_THE_ABYSS.get(),
                        List.of(WhiteWing.Client.SKILL_INFO), R.textures.crossing_the_abyss_icon, 180, 50));
        public static final String KEY_NAME_TOGGLE = SkillNames.CROSSING_THE_ABYSS + "_toggle";
        public static final String KEY_NAME_SEPARATE = SkillNames.CROSSING_THE_ABYSS + "_separate";
        public static Config CONFIG = new Config();

        private Client() {}

        private static void toggle() {
            if (!AbilitySystemClient.beginToggleRequest(Skills.CROSSING_THE_ABYSS.get())) return;
            MisakaNetworkClient.send(TogglePacket.INSTANCE);
        }

        private static void separate() {
            var player = Minecraft.getInstance().player;
            if (player != null && player.getData(AttachmentTypes.CROSSING_THE_ABYSS_ACTIVE.get())) {
                MisakaNetworkClient.send(SeparatePacket.INSTANCE);
            }
        }

        public static class Config extends KeyBindingConfig {
            public static final class Action implements TypeHandler<Config> {
                public static final TypeHandler<Config> INSTANCE = new Action();
                private Action() {}
                @Override public Config getDefault() { return new Config(); }
                @Override public Class<Config> getTypeClass() { return Config.class; }
            }
        }
    }

    public static final class Server {
        private static final Map<ServerPlayer, Long> DAMAGE_EPOCHS = new WeakHashMap<>();
        private static final int MAX_SUPPRESSIONS = 4096;
        private static final List<SeparationPresentation> SEPARATION_POSES = new ArrayList<>();

        private record SeparationPresentation(LivingEntity actor, ServerLevel level, EntityExecutionHandle handle) {}
        private static final Map<SuppressionKey, Suppression> SUPPRESSIONS = new HashMap<>();
        private static final Map<ShieldKey, ShieldSuppression> SHIELD_SUPPRESSIONS = new HashMap<>();

        private Server() {}

        @SubscribePacket
        public static void handleToggle(TogglePacket packet) {
            var player = packet.getPacketListener().getPlayer();
            var skill = Skills.CROSSING_THE_ABYSS.get();
            var wasEnabled = skill.isEnabled(player);
            skill.toggle(player);
            if (!wasEnabled && skill.isEnabled(player)) {
                SkillSounds.CROSSING_THE_ABYSS_LOCK.play(player);
            }
            sync(player, skill.isEnabled(player));
            if (wasEnabled && !skill.isEnabled(player)) SkillSounds.CROSSING_THE_ABYSS_END.play(player);
            if (!skill.isEnabled(player)) clearForAttacker(player);
        }

        @SubscribePacket
        public static void handleSeparate(SeparatePacket packet) {
            var player = packet.getPacketListener().getPlayer();
            var target = pickTarget(player);
            if (target != null) trySeparate(player, target, 1.0f);
        }

        public static boolean isActive(@Nullable ServerPlayer player) {
            return player != null && player.isAlive() && !player.hasDisconnected()
                    && Skills.CROSSING_THE_ABYSS.get().isEnabled(player)
                    && player.getData(AttachmentTypes.CROSSING_THE_ABYSS_ACTIVE.get());
        }

        /** Player and precision-operation entry point. The common execution service owns no CP. */
        public static @Nullable EntityExecutionHandle trySeparate(ServerPlayer player, LivingEntity target, float costMultiplier) {
            return trySeparate(player, target, costMultiplier, false);
        }

        public static @Nullable EntityExecutionHandle tryProgramSeparation(ServerPlayer player, LivingEntity target, float costMultiplier) {
            return trySeparate(player, target, costMultiplier, true);
        }

        private static @Nullable EntityExecutionHandle trySeparate(ServerPlayer player, LivingEntity target,
                float costMultiplier, boolean precision) {
            var skill = Skills.CROSSING_THE_ABYSS.get();
            if (!Float.isFinite(costMultiplier) || costMultiplier <= 0 || !canSeparate(player, target, precision)) return null;
            var accepted = new EntityExecutionHandle[1];
            var binding = precision ? PrecisionTarget.current(player) : null;
            SkillAction action = (context, actualCost) -> {
                if (!canSeparate(player, target, precision)) return;
                var source = SkillDamageSource.of(player, skill, DamageTypes.CTA);
                accepted[0] = EntityExecutionService.authorize(
                        player, target, source, skill.getKey(), SEPARATION_DELAY_TICKS,
                        () -> binding == null ? permittedSeparation(player, target, precision)
                                : binding.valid() && binding.within(() -> permittedSeparation(player, target, true)));
            };
            if (precision) skill.executeLearnedProgramActive(player, context -> SEPARATION_CP * costMultiplier, action);
            else skill.executeActive(player, context -> SEPARATION_CP * costMultiplier, action);
            if (accepted[0] != null) playSeparationLock(player, target, accepted[0]);
            return accepted[0];
        }

        private static void playSeparationLock(LivingEntity actor, LivingEntity target, EntityExecutionHandle handle) {
            if (actor.level() instanceof ServerLevel level) {
                SEPARATION_POSES.add(new SeparationPresentation(actor, level, handle));
                AbilityCastPresentation.triggerPose(actor, SkillCastPoseId.VECTOR_CHARGE_BRACE, SEPARATION_DELAY_TICKS);
            }
            AbilitySoundFeedback.play(target, SoundEvents.CROSSING_THE_ABYSS.get(), SoundSource.PLAYERS, 0.8f, 1.0f);
            if (actor.level() == target.level()) AcceleratorVisualEffects.abyssSeparateLock(actor, target);
        }

        public static boolean canSeparate(ServerPlayer player, LivingEntity target) {
            return canSeparate(player, target, false);
        }

        public static boolean canSeparate(ServerPlayer player, LivingEntity target, boolean precision) {
            return permittedSeparation(player, target, precision)
                    && !EntityExecutionService.isPreparing(target) && !EntityExecutionService.isTerminal(target);
        }

        private static boolean permittedSeparation(@Nullable ServerPlayer player, @Nullable LivingEntity target, boolean precision) {
            if (player == null || !player.isAlive() || player.hasDisconnected()
                    || (precision ? Skills.CROSSING_THE_ABYSS.get().getRuntimeData(player).isEmpty() : !isActive(player))
                    || player.isSpectator() || target == null || target == player
                    || MisakaVitalState.protects(target)
                    || target.isRemoved() || !target.isAlive()
                    || target.isSpectator() || CtaFriendlyFireWhitelist.shouldProtect(player, target)
                    || PvpSetting.shouldPrevent(player, target)) return false;
            if (precision) {
                var binding = PrecisionTarget.current(player);
                if (binding != null) return binding.entity() == target && binding.valid();
                return target.level() == player.level()
                        && ProgramReach.action(player).contains(target.position());
            }
            if (target.level() != player.level()) return false;
            var range = Skills.CROSSING_THE_ABYSS.get().scaledRange(player, SEPARATION_RANGE);
            return player.distanceToSqr(target) <= range * range
                    && StructureQueries.clearSightline(player.level(), player.getEyePosition(),
                    target.getBoundingBox().getCenter());
        }

        private static @Nullable LivingEntity pickTarget(ServerPlayer player) {
            if (!isActive(player)) return null;
            var range = Skills.CROSSING_THE_ABYSS.get().scaledRange(player, SEPARATION_RANGE);
            var origin = player.getEyePosition();
            var direction = player.getLookAngle();
            var end = WorldBlockTargets.clip(player, origin, origin.add(direction.scale(range)),
                    ClipContext.Block.COLLIDER).position();
            var hit = ProjectileUtil.getEntityHitResult(player.level(), player, origin, end,
                    player.getBoundingBox().expandTowards(direction.scale(range)).inflate(1),
                    entity -> entity instanceof LivingEntity living && living != player && living.isAlive(), 0.3f);
            return hit != null && hit.getEntity() instanceof LivingEntity living ? living : null;
        }

        public static void forceDeactivate(@Nullable ServerPlayer player) {
            if (player == null) return;
            var skill = Skills.CROSSING_THE_ABYSS.get();
            var data = skill.getRuntimeData(player).orElse(null);
            if (data != null && data.isEnabled()) {
                var system = AbilitySystemServer.getSystem(player);
                system.toggleSkill(player.getUUID(), skill.getKeyString());
                system.releaseMaintenanceOccupation(player.getUUID(), skill.getKeyString());
            }
            sync(player, false);
            clearForAttacker(player);
        }

        private static void tick(ServerPlayer player) {
            var skill = Skills.CROSSING_THE_ABYSS.get();
            var active = skill.isEnabled(player) && player.isAlive() && !player.hasDisconnected();
            if (active) {
                active = AbilitySystemServer.getSystem(player).ensurePermanentOccupation(
                        player.getUUID(), skill.getMaintenanceCost(player), skill);
                if (!active) forceDeactivate(player);
            } else if (skill.getRuntimeData(player).map(SkillData::isEnabled).orElse(false)) {
                forceDeactivate(player);
            }
            sync(player, active);
        }

        public static long damageEpoch(ServerPlayer player) {
            return DAMAGE_EPOCHS.getOrDefault(player, 0L);
        }

        private static void sync(ServerPlayer player, boolean active) {
            var attachment = AttachmentTypes.CROSSING_THE_ABYSS_ACTIVE.get();
            if (player.getData(attachment) != active) {
                DAMAGE_EPOCHS.merge(player, 1L, Long::sum);
                player.setData(attachment, active);
                player.syncData(attachment);
            }
        }

        private static void commitDamage(LivingDamageEvent.Post event) {
            var target = event.getEntity();
            if (!(target.level() instanceof ServerLevel) || !(event.getHealthDamage() > 0)) return;
            float committedHealth = HealthDamageObservations
                    .committedDamageHealth(target, event.getSource());
            suppressCommittedDamage(target, event.getSource(), committedHealth);
        }

        private static void suppressCommittedDamage(LivingEntity target, DamageSource source, float committedHealth) {
            if (!Float.isFinite(committedHealth)) return;
            if (!(HealthDamageObservations.admittedDamage(target, source, 1.0f) > 0)) return;
            var attacker = resolvePlayer(source);
            if (!(target.level() instanceof ServerLevel) || !isActive(attacker) || target == attacker || target.isRemoved()
                    || CtaFriendlyFireWhitelist.shouldProtect(attacker, target)) return;
            Skills.CROSSING_THE_ABYSS.get();
            var duration = VitalSuppressionService.UNTIL_RELEASED;
            var key = new SuppressionKey(attacker.getUUID(), target.getUUID());
            var existing = SUPPRESSIONS.get(key);
            if (existing != null && existing.target() == target && existing.lease.refresh(duration)) {
                VitalSuppressionService.recordCommittedHealth(target, committedHealth);
                return;
            }
            {
                if (existing != null) {
                    existing.lease.close();
                    SUPPRESSIONS.remove(key);
                }
                if (SUPPRESSIONS.size() >= MAX_SUPPRESSIONS) return;
                var lease = VitalSuppressionService.acquireCommitted(target,
                        Identifier.fromNamespaceAndPath("academy", "crossing_the_abyss/" + attacker.getUUID()),
                        duration, committedHealth);
                SUPPRESSIONS.put(key, new Suppression(attacker, target, lease));
            }
        }

        private static @Nullable ServerPlayer resolvePlayer(DamageSource source) {
            return PvpSetting.resolveAttacker(source);
        }

        private static void suppressCommittedShield(ShieldDamageCommitEvent event) {
            var target = event.getEntity();
            if (target instanceof LivingEntity living && !(HealthDamageObservations
                    .admittedDamage(living, event.source(), event.before() - event.remaining()) > 0)) return;
            var attacker = resolvePlayer(event.source());
            if (!(target.level() instanceof ServerLevel) || !isActive(attacker) || target == attacker
                    || target.isRemoved() || !(event.before() > event.remaining())
                    || target instanceof LivingEntity living && CtaFriendlyFireWhitelist.shouldProtect(attacker, living)) return;
            var duration = VitalSuppressionService.UNTIL_RELEASED;
            var key = new ShieldKey(attacker.getUUID(), target.getUUID(), event.pool());
            var existing = SHIELD_SUPPRESSIONS.get(key);
            if (existing == null && SHIELD_SUPPRESSIONS.size() >= MAX_SUPPRESSIONS) return;
            var lease = ShieldSuppressionService.acquireCommitted(target,
                    Identifier.fromNamespaceAndPath("academy", "crossing_the_abyss/" + attacker.getUUID()),
                    duration, event.pool(), event.remaining());
            if (existing != null) existing.lease.close();
            if (lease.isActive()) SHIELD_SUPPRESSIONS.put(key, new ShieldSuppression(attacker, target, lease));
            else SHIELD_SUPPRESSIONS.remove(key);
        }

        private static void suppressIntendedDamage(LivingDamageIntentEvent event) {
            var target = event.getEntity();
            var attacker = resolvePlayer(event.source());
            if (!(target.level() instanceof ServerLevel) || !isActive(attacker) || target == attacker || target.isRemoved()
                    || CtaFriendlyFireWhitelist.shouldProtect(attacker, target) || PvpSetting.shouldPrevent(attacker, target)) return;
            float absorbed = event.bypassAbsorption() ? 0 : Math.min(event.beforeAbsorption(), event.damage());
            if (absorbed > 0) suppressIntendedShield(new ShieldDamageIntentEvent(
                    target, ShieldSuppressionService.ABSORPTION,
                    event.source(), event.beforeAbsorption(), absorbed));
            float healthDamage = Math.max(0, event.damage() - absorbed);
            if (!(healthDamage > 0)) return;
            var duration = VitalSuppressionService.UNTIL_RELEASED;
            var key = new SuppressionKey(attacker.getUUID(), target.getUUID());
            var previous = SUPPRESSIONS.get(key);
            if (previous == null && SUPPRESSIONS.size() >= MAX_SUPPRESSIONS) return;
            var lease = VitalSuppressionService.suppressDamageIntent(event,
                    Identifier.fromNamespaceAndPath("academy", "crossing_the_abyss/" + attacker.getUUID()),
                    duration, attacker, () -> isActive(attacker) && target.level() == attacker.level()
                            && !CtaFriendlyFireWhitelist.shouldProtect(attacker, target)
                            && !PvpSetting.shouldPrevent(attacker, target));
            if (lease == null) return;
            if (previous != null) previous.lease.close();
            SUPPRESSIONS.put(key, new Suppression(attacker, target, lease));
        }

        private static void suppressIntendedShield(ShieldDamageIntentEvent event) {
            var target = event.getEntity();
            var attacker = resolvePlayer(event.source());
            if (!(target.level() instanceof ServerLevel) || !isActive(attacker) || target == attacker || target.isRemoved()
                    || !Float.isFinite(event.damage()) || !(event.damage() > 0) || !Float.isFinite(event.before())
                    || target instanceof LivingEntity living && (CtaFriendlyFireWhitelist.shouldProtect(attacker, living)
                    || PvpSetting.shouldPrevent(attacker, living))) return;
            var duration = VitalSuppressionService.UNTIL_RELEASED;
            var key = new ShieldKey(attacker.getUUID(), target.getUUID(), event.pool());
            var previous = SHIELD_SUPPRESSIONS.get(key);
            if (previous == null && SHIELD_SUPPRESSIONS.size() >= MAX_SUPPRESSIONS) return;
            float damage = target instanceof LivingEntity living
                    ? HealthDamageObservations.admittedDamage(living, event.source(), event.damage())
                    : event.damage();
            if (!(damage > 0)) return;
            var lease = ShieldSuppressionService.acquireExpected(target,
                    Identifier.fromNamespaceAndPath("academy", "crossing_the_abyss/" + attacker.getUUID()),
                    duration, event.pool(), Math.max(0, event.before() - damage));
            if (previous != null) previous.lease.close();
            if (lease.isActive()) SHIELD_SUPPRESSIONS.put(key, new ShieldSuppression(attacker, target, lease));
            else SHIELD_SUPPRESSIONS.remove(key);
        }

        private static void clearForAttacker(ServerPlayer attacker) {
            ProgramDamage.releaseInactive(attacker);
            SHIELD_SUPPRESSIONS.entrySet().removeIf(entry -> {
                if (!entry.getKey().attacker.equals(attacker.getUUID())) return false;
                entry.getValue().lease.close();
                return true;
            });
            SUPPRESSIONS.entrySet().removeIf(entry -> {
                if (!entry.getKey().attacker.equals(attacker.getUUID())) return false;
                entry.getValue().lease.close();
                return true;
            });
        }

        private static void cleanup() {
            SEPARATION_POSES.removeIf(presentation -> {
                var actor = presentation.actor();
                var handle = presentation.handle();
                if (actor.level() != presentation.level() || !actor.isAlive() || actor.isRemoved()
                        || actor instanceof ServerPlayer player && player.hasDisconnected()) return true;
                if (handle.state() == EntityExecutionState.PREPARING) return false;
                var receipt = handle.receipt();
                if (receipt != null && receipt.deathSettled()) {
                    AbilityCastPresentation.triggerPose(actor, SkillCastPoseId.VECTOR_ABYSS_SEVER, 11);
                    SkillSounds.CROSSING_THE_ABYSS_FINISH.play(actor);
                }
                return true;
            });
            SHIELD_SUPPRESSIONS.entrySet().removeIf(entry -> {
                var state = entry.getValue();
                if (isActive(state.attacker)
                        && retainedTarget(state.target()) && state.lease.isActive()) return false;
                state.lease.close();
                return true;
            });
            SUPPRESSIONS.entrySet().removeIf(entry -> {
                var state = entry.getValue();
                if (isActive(state.attacker)
                        && retainedTarget(state.target()) && state.lease.isActive()) return false;
                state.lease.close();
                return true;
            });
        }

        private static void clearAll() {
            SEPARATION_POSES.clear();
            SHIELD_SUPPRESSIONS.values().forEach(state -> state.lease.close());
            SHIELD_SUPPRESSIONS.clear();
            SUPPRESSIONS.values().forEach(state -> state.lease.close());
            SUPPRESSIONS.clear();
        }

        private static boolean retainedTarget(Entity target) {
            return !target.isRemoved() || EntityVitalTransferRuntime.retainedOnUnload(target);
        }

        private static void spreadHealingReduction(LivingDeathEvent event) {
            var attacker = resolvePlayer(event.getSource());
            var skill = Skills.CROSSING_THE_ABYSS.get();
            if (!isActive(attacker) || !skill.hasProficiencyMilestone(attacker, 3)) return;
            var target = event.getEntity();
            var range = skill.scaledRange(attacker, 6.0f);
            for (var nearby : target.level().getEntitiesOfClass(LivingEntity.class,
                    target.getBoundingBox().inflate(range), entity -> entity != attacker && entity != target
                            && entity.isAlive() && !CtaFriendlyFireWhitelist.shouldProtect(attacker, entity))) {
                TimedSkillEffectRuntime.put(attacker, nearby.getUUID(), skill, "healing_reduction", 100, 0.25f);
            }
        }

        private record SuppressionKey(UUID attacker, UUID target) {}
        private record Suppression(ServerPlayer attacker, LivingEntity originalTarget, VitalSuppressionLease lease) {
            LivingEntity target() {
                return lease.subject() instanceof LivingEntity current ? current : originalTarget;
            }
        }
        private record ShieldKey(UUID attacker, UUID target, Identifier pool) {}
        private record ShieldSuppression(ServerPlayer attacker, Entity originalTarget,
                                         ShieldSuppressionLease lease) {
            Entity target() {
                var current = lease.subject();
                return current != null ? current : originalTarget;
            }
        }
    }

    @EventBusSubscriber(modid = AcademyCraft.MOD_ID)
    public static final class Events {
        private Events() {}

        @SubscribeEvent
        public static void onPlayerTick(PlayerTickEvent.Post event) {
            if (event.getEntity() instanceof ServerPlayer player && ServerPlayerUtil.isOnline(player)) {
                Server.tick(player);
            }
        }

        @SubscribeEvent
        public static void onDamageApplied(LivingDamageEvent.Post event) { Server.commitDamage(event); }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void onHealthCommitted(LivingHealthCommitEvent event) {
            Server.suppressCommittedDamage(event.getEntity(), event.source(), event.health());
        }

        @SubscribeEvent
        public static void onShieldCommitted(ShieldDamageCommitEvent event) {
            Server.suppressCommittedShield(event);
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void onIntendedDamage(LivingDamageIntentEvent event) {
            Server.suppressIntendedDamage(event);
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void onIntendedShieldDamage(ShieldDamageIntentEvent event) {
            Server.suppressIntendedShield(event);
        }

        @SubscribeEvent
        public static void onDeath(LivingDeathEvent event) { Server.spreadHealingReduction(event); }

        @SubscribeEvent
        public static void onServerTick(ServerTickEvent.Post event) { Server.cleanup(); }

        @SubscribeEvent
        public static void onServerStopped(ServerStoppedEvent event) { Server.clearAll(); }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class SeparatePacket extends Packet<ServerGamePacketListenerImpl, SeparatePacket> {
        public static final SeparatePacket INSTANCE = new SeparatePacket();
        public static final StreamCodec<ByteBuf, SeparatePacket> CODEC = StreamCodec.unit(INSTANCE);
        private SeparatePacket() {}
        @Override public PacketType<ServerGamePacketListenerImpl, SeparatePacket> getPacketType() {
            return PacketTypes.CROSSING_THE_ABYSS_SEPARATE.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class TogglePacket extends Packet<ServerGamePacketListenerImpl, TogglePacket> {
        public static final TogglePacket INSTANCE = new TogglePacket();
        public static final StreamCodec<ByteBuf, TogglePacket> CODEC = StreamCodec.unit(INSTANCE);
        private TogglePacket() {}
        @Override public PacketType<ServerGamePacketListenerImpl, TogglePacket> getPacketType() {
            return PacketTypes.CROSSING_THE_ABYSS_TOGGLE.get();
        }
    }
}
