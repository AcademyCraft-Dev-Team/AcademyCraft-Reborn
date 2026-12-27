package org.academy.addon.common.darkmatter.skills.lv3;

import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.addon.client.AddonResources;
import org.academy.addon.common.darkmatter.Darkmatter;
import org.academy.addon.common.darkmatter.damage.DarkmatterLawMark;
import org.academy.addon.common.darkmatter.resource.DarkmatterPhase;
import org.academy.addon.common.darkmatter.skills.lv2.DarkmatterPhaseTuning;
import org.academy.addon.common.darkmatter.skills.lv5.DarkmatterSixWings;
import org.academy.addon.common.darkmatter.targeting.DarkmatterTargeting;
import org.academy.addon.common.world.entity.projectile.DarkmatterFeatherProjectile;
import org.academy.addon.registry.*;
import org.academy.addon.server.ability.DarkmatterGraphEffects;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.util.ClientUtil;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.DevCondition;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.common.damage.LawDetonationDamageSource;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.common.util.DirectionalArea;
import org.academy.api.common.util.ViewTargetScanner;
import org.academy.api.server.ability.AbilityCastPresentation;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import static org.academy.AcademyServices.*;

public final class DarkmatterRadiation extends Skill {
    static final double RANGE = 32.0;
    static final int EXPOSURE_PULSE_TICKS = 20;
    static final int EXPOSURE_GRACE_TICKS = 10;
    private static final int INACTIVE_EXPOSURE = -2;
    static final float MATTER_COST_PER_SECOND = 1.5f;

    public DarkmatterRadiation() {
        super(Builder
                .of(AddonAbilityCategories.DARKMATTER.get())
                .damage()
                .level(AbilityLevel.LEVEL3)
                .energyCost(30_000)
                .cpCost(0)
                .iterationTicks(10)
                .maxStacks(NO_STACK_LIMIT)
                .dependsOn(AddonSkills.DARKMATTER_PHASE_TUNING)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL3))
                .devCondition(new DevCondition.DependencyCondition(
                        "Phase Tuning", "academy:darkmatter_phase_tuning"))
        );
    }

    @Override
    public void initClient() {
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        var defaultBinding = InputSystem.combo(
                InputSystem.InputType.KEYBOARD, InputConstants.KEY_N,
                InputSystem.ANY_ACTION, 0
        );
        Client.CONFIG.getMaintainedKeyBinding(
                Client.KEY_NAME_CAST,
                defaultBinding,
                Client.LEGACY_KEY_NAME_CAST,
                Client.LEGACY_KEY_NAME_START,
                Client.LEGACY_KEY_NAME_END,
                Client.LEGACY_CANONICAL_START,
                Client.LEGACY_CANONICAL_END
        );
        var obsoleteDefault = InputSystem.combo(
                InputSystem.InputType.KEYBOARD, InputConstants.KEY_X,
                InputSystem.ANY_ACTION, 0
        );
        var binding = Client.CONFIG.getKeyBindingMigratingDefaults(
                Client.KEY_NAME_CAST, defaultBinding, obsoleteDefault);
        InputSystem.addMaintainedKeyBinding(
                Client.KEY_NAME_CAST,
                binding,
                unused -> Client.start(),
                unused -> Client.stop(),
                unused -> Client.heartbeat(),
                () -> AbilitySystemClient.canUseSkill(AddonSkills.DARKMATTER_RADIATION.get())
        );
        InputSystem.addKeyBinding(Client.KEY_NAME_TOGGLE, Client.CONFIG.getKeyBinding(Client.KEY_NAME_TOGGLE,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_N,
                        InputConstants.PRESS, GLFW.GLFW_MOD_CONTROL)), unused -> Client.toggle());
        AcademyCraftClient.Config.INSTANCE.save();
        MisakaNetworkClient.NETWORK_MANAGER.register(Client.class);
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Client {
        public static final AbilitySystemClient.SkillInfo SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AddonAbilityCategories.DARKMATTER.get(),
                new AbilitySystemClient.SkillInfo(
                        AddonSkills.DARKMATTER_RADIATION.get(),
                        List.of(DarkmatterPhaseTuning.Client.SKILL_INFO),
                        AddonResources.textures.darkmatter_radiation_icon,
                        140,
                        40
                )
        );
        public static final String KEY_NAME_CAST = AddonSkillNames.DARKMATTER_RADIATION + "_cast";
        public static final String KEY_NAME_TOGGLE = AddonSkillNames.DARKMATTER_RADIATION + "_channel";
        private static final String LEGACY_KEY_NAME_CAST = "darkmatter_radiation_cast";
        private static final String LEGACY_KEY_NAME_START = "darkmatter_radiation_start";
        private static final String LEGACY_KEY_NAME_END = "darkmatter_radiation_end";
        private static final String LEGACY_CANONICAL_START = "darkmatter_interference_start";
        private static final String LEGACY_CANONICAL_END = "darkmatter_interference_end";
        public static Config CONFIG = new Config();
        private static boolean active;
        private static WeakReference<@Nullable ClientLevel> exposureLevel = new WeakReference<>(null);
        private static int exposurePercent = INACTIVE_EXPOSURE;

        private Client() {
        }

        private static void start() {
            if (active || ClientUtil.hasScreen()
                    || !AbilitySystemClient.canUseSkill(AddonSkills.DARKMATTER_RADIATION.get())) return;
            active = true;
            MisakaNetworkClient.send(StartPacket.INSTANCE);
        }

        private static void stop() {
            if (!active) return;
            active = false;
            MisakaNetworkClient.send(StopPacket.INSTANCE);
        }

        private static void heartbeat() {
            if (active) MisakaNetworkClient.send(StartPacket.INSTANCE);
        }

        private static void toggle() {
            if (!active && !ClientUtil.hasScreen() && AbilitySystemClient.canUseSkill(AddonSkills.DARKMATTER_RADIATION.get())) {
                MisakaNetworkClient.send(TogglePacket.INSTANCE);
            }
        }

        @SubscribePacket
        public static void receiveExposure(ExposurePacket packet) {
            exposureLevel = new WeakReference<>(Minecraft.getInstance().level);
            exposurePercent = packet.percent;
        }

        public static int aimedExposure() {
            return channelActive() ? exposurePercent : -1;
        }

        public static boolean channelActive() {
            var level = Minecraft.getInstance().level;
            return level != null && exposureLevel.get() == level
                    && exposurePercent != INACTIVE_EXPOSURE;
        }

        public static class Config extends KeyBindingConfig {
            public static final class Action implements TypeHandler<Config> {
                public static final TypeHandler<Config> INSTANCE = new Action();

                private Action() {
                }

                @Override
                public Config getDefault() {
                    return new Config();
                }

                @Override
                public Class<Config> getTypeClass() {
                    return Config.class;
                }
            }
        }
    }

    public static final class Server {
        private static final Map<UUID, RadiationState> ACTIVE = new ConcurrentHashMap<>();
        private static final Map<ServerPlayer, Long> LAST_PULSE = new WeakHashMap<>();
        private static final Map<ServerPlayer, Map<UUID, Exposure>> EXPOSURES = new WeakHashMap<>();
        private static final Map<LivingEntity, Integer> LAST_EXPOSURE_BONUS = new WeakHashMap<>();

        private Server() {
        }

        @SubscribePacket
        public static void handle(StartPacket packet) {
            beginChannel(packet.getPacketListener().getPlayer());
        }

        public static boolean beginChannel(ServerPlayer player) {
            if (player == null) return false;
            var skill = AddonSkills.DARKMATTER_RADIATION.get();
            if (!skill.isEnabled(player)) return false;
            var now = player.level().getGameTime();
            var existing = ACTIVE.get(player.getUUID());
            if (existing != null) {
                if (existing.direction != null || existing.toggled) return false;
                existing.leaseExpiresAt = now + RadiationState.LEASE_TICKS;
                return true;
            }
            if (ACTIVE.putIfAbsent(player.getUUID(), new RadiationState(
                    now, skill.getEffectiveProficiencyMilestone(player), null, Long.MAX_VALUE)) == null) {
                skill.reportTrigger(player);
                return true;
            }
            return false;
        }

        @SubscribePacket
        public static void toggle(TogglePacket packet) {
            var player = packet.getPacketListener().getPlayer();
            var existing = ACTIVE.get(player.getUUID());
            if (existing != null) {
                if (existing.toggled) endChannel(player, existing);
                return;
            }
            if (beginChannel(player)) {
                var state = ACTIVE.get(player.getUUID());
                state.toggled = true;
                state.leaseExpiresAt = Long.MAX_VALUE;
            }
        }

        public static @Nullable Runnable startDirected(ServerPlayer player, Vec3 direction, int durationTicks) {
            var skill = AddonSkills.DARKMATTER_RADIATION.get();
            if (!skill.isEnabled(player) || durationTicks < 20 || durationTicks > 60
                    || !Double.isFinite(direction.lengthSqr()) || direction.lengthSqr() < 1.0e-12) return null;
            var now = player.level().getGameTime();
            var state = new RadiationState(now, skill.getEffectiveProficiencyMilestone(player),
                    direction.normalize(), now + durationTicks);
            if (ACTIVE.putIfAbsent(player.getUUID(), state) != null) return null;
            if (!payMaintenance(player, skill)) {
                endChannel(player, state);
                return null;
            }
            state.nextCostTick = now + 20;
            AbilityCastPresentation.setLoopPose(player, SkillCastPoseId.MATTER_WEAVE, DarkmatterRadiation.class, true);
            skill.reportTrigger(player);
            return () -> endChannel(player, state);
        }

        @SubscribePacket
        public static void handle(StopPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            var state = ACTIVE.get(player.getUUID());
            if (state != null && state.direction == null && !state.toggled) endChannel(player, state);
        }

        private static void endChannel(ServerPlayer player, RadiationState state) {
            if (ACTIVE.remove(player.getUUID(), state)) {
                AbilityCastPresentation.setLoopPose(player, SkillCastPoseId.MATTER_WEAVE, DarkmatterRadiation.class, false);
                DarkmatterGraphEffects.stopInterference(player);
                if (state.soundActive) {
                        (state.alphaSound ? AddonSkillSounds.DARKMATTER_INTERFERENCE_WIND : AddonSkillSounds.DARKMATTER_INTERFERENCE_VEIL).stop(player);
                        AddonSkillSounds.DARKMATTER_INTERFERENCE_END.play(player);
                    }
                if (!player.hasDisconnected()) updateExposure(player, state, INACTIVE_EXPOSURE);
            }
        }

        public static void endChannel(ServerPlayer player) {
            var state = player == null ? null : ACTIVE.get(player.getUUID());
            if (state != null) endChannel(player, state);
        }

        public static boolean isChanneling(ServerPlayer player) {
            return player != null && ACTIVE.containsKey(player.getUUID());
        }

        public static int getExposureTicks(ServerPlayer player, LivingEntity target) {
            if (player == null || target == null || player.level() != target.level()) return 0;
            var exposure = EXPOSURES.getOrDefault(player, Map.of()).get(target.getUUID());
            return exposure == null || exposure.expired(target.level().getGameTime()) ? 0 : exposure.ticks();
        }

        public static void addDisassemblyExposure(ServerPlayer player, LivingEntity target, float beta) {
            if (!target.isAlive() || player.level() != target.level()) return;
            var now = player.level().getGameTime();
            var exposures = exposures(player, now);
            var milestone = AddonSkills.DARKMATTER_RADIATION.get().getEffectiveProficiencyMilestone(player);
            var progress = Exposure.contact(exposures.get(target.getUUID()), now, pulseInterval(milestone));
            exposures.put(target.getUUID(), new Exposure(Math.min(progress.ticks(), exposurePulseTicks(milestone) - 1), now));
            applyExposureEffects(target, beta);
        }

        private static Map<UUID, Exposure> exposures(ServerPlayer player, long now) {
            var exposures = EXPOSURES.computeIfAbsent(player, ignored -> new HashMap<>());
            exposures.values().removeIf(exposure -> exposure.expired(now));
            return exposures;
        }

        private static void applyExposureEffects(LivingEntity target, float beta) {
            var duration = 40 + Math.round(beta * 20);
            target.addEffect(new MobEffectInstance(MobEffects.GLOWING, duration, 0));
            target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, duration, 0));
        }
        static boolean insideFrontHemisphere(Vec3 eye, Vec3 look, Vec3 target) {
            return insideFrontHemisphere(eye, look, target, RANGE);
        }

        static boolean insideFrontHemisphere(Vec3 eye, Vec3 look, Vec3 target, double range) {
            return ViewTargetScanner.matches(
                    eye,
                    look,
                    range,
                    ViewTargetScanner.cone(range, 0.0),
                    new AABB(target, target)
            );
        }

        private static boolean isHostileTarget(ServerPlayer player, LivingEntity target) {
            return DarkmatterTargeting.isEnemyTarget(player, target);
        }

        private static void pulse(ServerLevel level, ServerPlayer player, RadiationState state) {
            var eye = player.getEyePosition();
            var look = state.direction == null ? player.getLookAngle().normalize() : state.direction;
            var phase = DarkmatterPhase.weights(player);
            var alphaRange = alphaRange(phase.alpha(), state.milestone);
            var betaRange = betaRange(phase.beta(), state.milestone);
            var sixMilestone = AddonSkills.DARKMATTER_SIX_WINGS.get()
                    .getEffectiveProficiencyMilestone(player);
            var skill = AddonSkills.DARKMATTER_RADIATION.get();
            if (phase.gamma() > 0.0f) {
                var area = DarkmatterSixWings.Server.areaMultiplier(sixMilestone);
                alphaRange *= area;
                betaRange *= area;
            }
            alphaRange = skill.scaledRange(player, alphaRange);
            betaRange = skill.scaledRange(player, betaRange);
            var queryRange = Math.max(alphaRange, betaRange);
            var alphaMinimumDot = Math.cos(Math.toRadians(alphaHalfAngle(phase.alpha())));
            var betaMinimumDot = Math.cos(Math.toRadians(betaHalfAngle(phase.beta())));
            var volume = new DirectionalArea(eye, look,
                    new DirectionalArea.Cone(alphaRange, alphaMinimumDot),
                    new DirectionalArea.Cone(betaRange, betaMinimumDot));
            DarkmatterGraphEffects.interference(player, volume);
            boolean alphaSound = phase.alpha() >= phase.beta();
                if (!state.soundActive) {
                    AddonSkillSounds.DARKMATTER_INTERFERENCE_OPEN.play(player);
                    state.soundActive = true;
                } else if (state.alphaSound != alphaSound) {
                    (state.alphaSound ? AddonSkillSounds.DARKMATTER_INTERFERENCE_WIND : AddonSkillSounds.DARKMATTER_INTERFERENCE_VEIL).stop(player);
                }
                state.alphaSound = alphaSound;
                (alphaSound ? AddonSkillSounds.DARKMATTER_INTERFERENCE_WIND : AddonSkillSounds.DARKMATTER_INTERFERENCE_VEIL).loop(player);
            var alphaArea = volume.first().shape();
            var betaArea = volume.second().shape();
            var phaseArea = volume.shape();
            var targets = ViewTargetScanner.scan(
                    level,
                    LivingEntity.class,
                    eye,
                    look,
                    queryRange,
                    phaseArea,
                    target -> isHostileTarget(player, target)
            );
            var now = level.getGameTime();
            var exposures = exposures(player, now);
            if (targets.isEmpty()) {
                updateExposure(player, state, -1);
                return;
            }

            var system = ABILITIES.system(player);
            var power = system.getPlayerAbilityPowerMultiplier(player.getUUID());
            var damageMultiplier = system.getPlayerDamageMultiplier(player.getUUID());
            var gammaMagnitude = DarkmatterSixWings.Server.gammaMagnitudeMultiplier(player);
            var darkmatterSource = SkillDamageSource.of(player, skill);
            var lawSource = new LawDetonationDamageSource(darkmatterSource);
            var phaseTotal = phase.alpha() + phase.beta();
            var alphaTargets = new ArrayList<LivingEntity>();
            var aimEnd = eye.add(look.scale(queryRange));
            var closestAim = Double.POSITIVE_INFINITY;
            var aimedExposure = -1;
            for (var target : targets) {
                var center = target.getBoundingBox().getCenter();
                var targetBounds = target.getBoundingBox();
                var inAlpha = ViewTargetScanner.matches(
                        eye, look, queryRange, alphaArea, targetBounds);
                var inBeta = ViewTargetScanner.matches(
                        eye, look, queryRange, betaArea, targetBounds);
                if (!inAlpha && !inBeta) continue;
                target.invulnerableTime = 0;
                var hit = false;
                if (inAlpha) {
                    hit = DarkmatterTargeting.hurt(level, target, darkmatterSource,
                            alphaPulseDamage(phase.alpha()) * power * damageMultiplier);
                    var push = center.subtract(eye);
                    if (push.lengthSqr() > 1.0e-6) {
                        push = push.normalize().scale(0.05f + 0.04f * phase.alpha());
                        target.push(push.x, Math.max(0.02, push.y), push.z);
                    }
                }
                if (inBeta && target.isAlive()) {
                    target.invulnerableTime = 0;
                    hit |= DarkmatterTargeting.hurt(
                            level,
                            target,
                            darkmatterSource,
                            betaPulseDamage(phase.beta()) * power * damageMultiplier
                    );
                }
                if (hit) {
                    if (inAlpha) alphaTargets.add(target);
                    var detonation = DarkmatterLawMark.detonate(player, target);
                    if (detonation > 0.0f) {
                        target.invulnerableTime = 0;
                        DarkmatterLawMark.damageDetonation(target, darkmatterSource, detonation);
                        target.invulnerableTime = 0;
                        target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 40, 0));
                    }
                }
                var betaContact = inBeta && phase.beta() > 0.0f && target.isAlive()
                        && !target.isInvulnerableTo(lawSource)
                        && !(target instanceof Player victim
                        && COMBAT.isImmunePlayer(victim));
                if (betaContact) {
                    applyExposureEffects(target, phase.beta());
                    AddonSkillSounds.DARKMATTER_INTERFERENCE_PULSE.pulse(player, center, 20);
                    var exposure = Exposure.contact(exposures.get(target.getUUID()), now,
                            pulseInterval(state.milestone));
                    if (exposure.ticks() >= exposurePulseTicks(state.milestone)) {
                        exposure = new Exposure(0, now);
                        AddonSkillSounds.DARKMATTER_INTERFERENCE_BURST.pulse(player, center, 5);
                        target.invulnerableTime = 0;
                        var bonus = claimExposureBonus(target, phase.beta() / phaseTotal);
                        DarkmatterLawMark.damageDetonation(target, darkmatterSource,
                                exposureBurstDamage(phase.beta()) + bonus, bonus);
                    }
                    exposures.put(target.getUUID(), exposure);
                    var aimHit = targetBounds.inflate(0.2).clip(eye, aimEnd).orElse(null);
                    if (aimHit != null && player.hasLineOfSight(target)) {
                        var distance = aimHit.distanceToSqr(eye);
                        if (distance < closestAim) {
                            closestAim = distance;
                            aimedExposure = 100 * exposure.ticks() / exposurePulseTicks(state.milestone);
                        }
                    }
                }
                if (hit || betaContact) DarkmatterGraphEffects.lightContact(target);
            }

            updateExposure(player, state, aimedExposure);
            if (phase.alpha() > 0.0f && !alphaTargets.isEmpty()
                    && now >= state.nextAlphaFeatherTick) {
                spawnFeathers(
                        level,
                        player,
                        alphaTargets,
                        alphaFeatherCount(phase.alpha()),
                        alphaFeatherDamage(phase.alpha()) * power * damageMultiplier,
                        0.0f,
                        alphaRange);
                state.nextAlphaFeatherTick = now + 20;
            }

            if (phase.gamma() > 0.0f && now >= state.nextGammaTick) {
                gammaFeatherPulse(level, player, targets, phase.gamma(), phase.beta(),
                        state.milestone, power,
                        damageMultiplier * gammaMagnitude);
                state.nextGammaTick = now + 20;
            }
        }

        static double alphaRange(float alpha, int milestone) {
            var range = 12.0 + Math.max(0.0f, alpha) * 2.0;
            return Math.clamp(milestone, 0, 3) >= 2 ? range * 1.15 : range;
        }

        static double betaRange(float beta, int milestone) {
            var range = 10.0 + Math.max(0.0f, beta) * 2.0;
            return Math.clamp(milestone, 0, 3) >= 2 ? range * 1.15 : range;
        }

        static double alphaHalfAngle(float alpha) {
            return Math.max(12.0, 32.0 - Math.max(0.0f, alpha) * 3.0);
        }

        static double betaHalfAngle(float beta) {
            return Math.min(80.0, 40.0 + Math.max(0.0f, beta) * 8.0);
        }

        static float alphaPulseDamage(float alpha) {
            return 0.5f + 0.4f * Math.max(0.0f, alpha);
        }

        static float betaPulseDamage(float beta) {
            return 0.25f + 0.25f * Math.max(0.0f, beta);
        }

        static float exposureBurstDamage(float beta) {
            return 1.0f + Math.max(0.0f, beta);
        }

        static float exposureHealthBonus(float maximumHealth, float betaRatio) {
            return Math.clamp(maximumHealth * 0.015f, 0.0f, 15.0f)
                    * Math.clamp(betaRatio, 0.0f, 1.0f);
        }

        private static void updateExposure(ServerPlayer player, RadiationState state, int percent) {
            if (state.lastAimedExposure == percent) return;
            state.lastAimedExposure = percent;
            MisakaNetworkServer.send(player, new ExposurePacket(percent));
        }

        private static float claimExposureBonus(LivingEntity target, float betaRatio) {
            if (target instanceof Player || target instanceof TamableAnimal pet && pet.isTame()) return 0.0f;
            var last = LAST_EXPOSURE_BONUS.get(target);
            if (last != null && target.tickCount - last < 20) return 0.0f;
            LAST_EXPOSURE_BONUS.put(target, target.tickCount);
            return exposureHealthBonus(target.getMaxHealth(), betaRatio);
        }

        static int exposurePulseTicks(int milestone) {
            return Math.clamp(milestone, 0, 3) >= 3 ? 15 : EXPOSURE_PULSE_TICKS;
        }

        static int pulseInterval(int milestone) {
            return Math.clamp(milestone, 0, 3) >= 2 ? 4 : 5;
        }

        static int gammaFeatherCount(float gamma, int milestone) {
            if (!(gamma > 0.0f)) return 0;
            return 2 + Math.round(gamma) + (Math.clamp(milestone, 0, 3) >= 3 ? 2 : 0);
        }

        static int alphaFeatherCount(float alpha) {
            return Math.max(0, 1 + (int) Math.floor(Math.max(0.0f, alpha) / 2.0f));
        }

        static float alphaFeatherDamage(float alpha) {
            return 0.75f + 0.35f * Math.max(0.0f, alpha);
        }

        static float maintenanceCost(int milestone) {
            return MATTER_COST_PER_SECOND
                    * (Math.clamp(milestone, 0, 3) >= 1 ? 0.9f : 1.0f);
        }

        private static void gammaFeatherPulse(
                ServerLevel level, ServerPlayer player, List<LivingEntity> candidates,
                float gamma, float beta, int milestone,
                float power, float damageMultiplier
        ) {
            var count = gammaFeatherCount(gamma, milestone);
            var radius = AddonSkills.DARKMATTER_RADIATION.get().scaledRange(player, 4.0 + 2.0 * gamma);
            var nearby = candidates.stream()
                    .filter(target -> target.distanceToSqr(player) <= radius * radius)
                    .sorted(Comparator.comparingDouble(target -> target.distanceToSqr(player)))
                    .toList();
            spawnFeathers(
                    level,
                    player,
                    nearby,
                    count,
                    (0.5f + 0.2f * gamma) * power * damageMultiplier,
                    exposureBurstDamage(beta) * power * damageMultiplier,
                    radius);
        }

        private static void spawnFeathers(
                ServerLevel level,
                ServerPlayer player,
                List<LivingEntity> candidates,
                int count,
                float damage,
                float exposureBurstDamage,
                double range
        ) {
            if (count <= 0) return;
            var targets = candidates.stream()
                    .filter(target -> isHostileTarget(player, target)
                            && target.distanceToSqr(player) <= range * range)
                    .sorted(Comparator.comparingDouble(
                            target -> target.distanceToSqr(player)))
                    .toList();
            var spawned = false;
            for (var index = 0; index < count; index++) {
                var target = targets.isEmpty() ? null : targets.get(index % targets.size());
                var angle = Math.PI * 2.0 * index / Math.max(1, count);
                var direction = target == null
                        ? new Vec3(Math.cos(angle), 0.05, Math.sin(angle))
                        : target.getBoundingBox().getCenter().subtract(player.getEyePosition());
                var feather = new DarkmatterFeatherProjectile(
                        AddonEntityTypes.DARKMATTER_FEATHER_PROJECTILE.get(), level);
                feather.configure(player, target, direction, damage, exposureBurstDamage);
                spawned |= level.addFreshEntity(feather);
            }
            if (spawned) AddonSkillSounds.DARKMATTER_INTERFERENCE_EDGE.pulse(player, player.position(), 10);
        }

        public static void tick(ServerPlayer player) {
            var state = ACTIVE.get(player.getUUID());
            if (state == null) return;
            var skill = AddonSkills.DARKMATTER_RADIATION.get();
            if (!player.isAlive() || player.hasDisconnected() || !skill.isEnabled(player)
                    || !(player.level() instanceof ServerLevel level)) {
                endChannel(player, state);
                return;
            }
            var now = level.getGameTime();
            if (now > state.leaseExpiresAt || now >= state.deadline) {
                endChannel(player, state);
                return;
            }
            skill.reportActivity(player, false);
            if (now >= state.nextCostTick) {
                if (!payMaintenance(player, skill)) {
                    endChannel(player, state);
                    return;
                }
                skill.reportActivity(player, true);
                state.nextCostTick = now + 20;
                AbilityCastPresentation.setLoopPose(player, SkillCastPoseId.MATTER_WEAVE, DarkmatterRadiation.class, true);
            }
            if (now < state.nextDamageTick) return;
            var interval = pulseInterval(state.milestone);
            var last = LAST_PULSE.get(player);
            if (last != null && now >= last && now - last < interval) return;
            LAST_PULSE.put(player, now);
            if (state.direction == null) pulse(level, player, state);
            else SKILL_ACTIONS.runWithoutOutputAdjustment(() -> pulse(level, player, state));
            state.nextDamageTick = now + interval;
        }

        private static boolean payMaintenance(ServerPlayer player, DarkmatterRadiation skill) {
            var manager = Darkmatter.resourceService();
            var paid = new boolean[1];
            var executed = skill.executeContinuous(player, unused -> 0.0f, (context, unused) -> {
                paid[0] = manager.consume(player, maintenanceCost(context.milestone()),
                        skill, skill.getIterationTicks(player));
            }, true);
            return executed && paid[0];
        }

        record Exposure(int ticks, long lastContact) {
            boolean expired(long now) {
                return now - lastContact > EXPOSURE_GRACE_TICKS;
            }

            static Exposure contact(@Nullable Exposure previous, long now, int pulseTicks) {
                var progress = previous == null || previous.expired(now) ? 0 : previous.ticks();
                return new Exposure(progress + pulseTicks, now);
            }
        }

        private static final class RadiationState {
            private static final long LEASE_TICKS = 60;
            private final int milestone;
            private final @Nullable Vec3 direction;
            private final long deadline;
            private long nextDamageTick;
            private long nextCostTick;
            private long nextAlphaFeatherTick;
            private long nextGammaTick;
            private long leaseExpiresAt;
            private boolean soundActive;
            private boolean alphaSound;
            private boolean toggled;
            private int lastAimedExposure = INACTIVE_EXPOSURE;

            private RadiationState(long now, int milestone, @Nullable Vec3 direction, long deadline) {
                this.milestone = milestone;
                this.direction = direction;
                this.deadline = deadline;
                nextDamageTick = now;
                nextCostTick = now;
                nextAlphaFeatherTick = now;
                nextGammaTick = now;
                leaseExpiresAt = now + LEASE_TICKS;
            }
        }
    }

    @EventBusSubscriber
    public static final class Events {
        private Events() {
        }

        @SubscribeEvent
        public static void onPlayerTick(PlayerTickEvent.Post event) {
            if (event.getEntity() instanceof ServerPlayer player) Server.tick(player);
        }

        @SubscribeEvent
        public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) Server.endChannel(player);
        }

        @SubscribeEvent
        public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) Server.endChannel(player);
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class TogglePacket extends Packet<ServerGamePacketListenerImpl, TogglePacket> {
        public static final TogglePacket INSTANCE = new TogglePacket();
        public static final StreamCodec<ByteBuf, TogglePacket> CODEC = StreamCodec.unit(INSTANCE);

        private TogglePacket() {}

        @Override
        public PacketType<ServerGamePacketListenerImpl, TogglePacket> getPacketType() {
            return AddonPacketTypes.DARKMATTER_RADIATION_TOGGLE.get();
        }
    }

    @PacketTarget(ThreadType.CLIENT)
    public static final class ExposurePacket extends Packet<ClientPacketListener, ExposurePacket> {
        public static final StreamCodec<ByteBuf, ExposurePacket> CODEC =
                ByteBufCodecs.VAR_INT.map(ExposurePacket::new, packet -> packet.percent);
        private final int percent;

        private ExposurePacket(int percent) {
            this.percent = percent;
        }

        @Override
        public PacketType<ClientPacketListener, ExposurePacket> getPacketType() {
            return AddonPacketTypes.DARKMATTER_RADIATION_EXPOSURE.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class StartPacket extends Packet<ServerGamePacketListenerImpl, StartPacket> {
        public static final StartPacket INSTANCE = new StartPacket();
        public static final StreamCodec<ByteBuf, StartPacket> CODEC = StreamCodec.unit(INSTANCE);

        private StartPacket() {
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, StartPacket> getPacketType() {
            return AddonPacketTypes.DARKMATTER_RADIATION_START.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class StopPacket extends Packet<ServerGamePacketListenerImpl, StopPacket> {
        public static final StopPacket INSTANCE = new StopPacket();
        public static final StreamCodec<ByteBuf, StopPacket> CODEC = StreamCodec.unit(INSTANCE);

        private StopPacket() {
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, StopPacket> getPacketType() {
            return AddonPacketTypes.DARKMATTER_RADIATION_STOP.get();
        }
    }
}
