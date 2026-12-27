package org.academy.addon.common.mentalout.skills.lv5;

import org.academy.api.common.network.AcademyStreamCodecs;
import org.lwjgl.glfw.GLFW;
import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.addon.common.mentalout.control.MentalControlRuntime;
import org.academy.addon.common.mentalout.control.MentaloutControlContext;
import org.academy.addon.common.mentalout.control.MentaloutRequestGuard;
import org.academy.addon.common.mentalout.resistance.MentalResistanceManager;
import org.academy.addon.common.mentalout.skills.lv2.SensoryDistortion;
import org.academy.addon.common.mentalout.targeting.MentaloutTargeting;
import org.academy.addon.registry.*;
import org.academy.addon.server.ability.MentaloutVisualEffects;
import org.academy.addon.server.ability.mentalout.MentaloutEffects;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.util.ClientUtil;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.DevCondition;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.common.damage.ReactionSlowdown;
import org.academy.api.common.entitycontrol.ControlDirective;
import org.academy.api.common.entitycontrol.ControlHandle;
import org.academy.api.common.entitycontrol.ControlRequest;
import org.academy.api.common.entitycontrol.MentalControlApi;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.server.ability.AbilityCastPresentation;
import org.academy.api.server.ability.CoordinatedEmpowermentQuery;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.*;
import java.util.function.Supplier;

import static org.academy.AcademyServices.COMBAT;

public final class MindDestruction extends Skill {
    public static final double RANGE = 64.0;
    public static final double AREA_FALLBACK_DISTANCE = 12.0;
    public static final double AREA_RADIUS = 16.0;
    public static final int MAX_AREA_TARGETS = 32;
    public static final int MAX_DOT_STACKS = 3;
    public static final int DURATION_TICKS = 200;
    public static final int DAMAGE_INTERVAL_TICKS = 20;
    private static final int VISUAL_INTERVAL_TICKS = 10;
    public static final float MAX_HEALTH_DAMAGE_RATIO = 0.01f;
    public static final float BASE_DAMAGE = 10.0f;
    public static final float PROTECTED_HEALTH = 1.0f;
    private static final int STUPOR_PRIORITY = 250;
    private static final Map<EffectKey, ActiveEffect> ACTIVE = new HashMap<>();

    public MindDestruction() {
        super(Builder
                .of(AddonAbilityCategories.MENTALOUT.get())
                .damage()
                .level(AbilityLevel.LEVEL5)
                .energyCost(100_000)
                .cpCost(100)
                .iterationTicks(20)
                .maxStacks(1)
                .dependsOn(AddonSkills.SENSORY_DISTORTION)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL5))
                .devCondition(new DevCondition.DependencyCondition(
                        "Sensory Distortion", "academy:sensory_distortion"))
        );
    }

    @Override
    public void initClient() {
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        InputSystem.addKeyBinding(Client.KEY_NAME_USE, Client.CONFIG.getKeyBinding(
                Client.KEY_NAME_USE,
                InputSystem.combo(
                        InputSystem.InputType.KEYBOARD,
                        InputConstants.KEY_G,
                        InputConstants.PRESS,
                        0
                )
        ), unused -> Client.use());
        InputSystem.addKeyBinding(Client.KEY_NAME_AREA_TOGGLE, Client.CONFIG.getKeyBinding(
                Client.KEY_NAME_AREA_TOGGLE,
                InputSystem.combo(
                        InputSystem.InputType.KEYBOARD,
                        InputConstants.KEY_G,
                        InputConstants.PRESS,
                        GLFW.GLFW_MOD_ALT
                )
        ), unused -> Client.toggleAreaMode());
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static float damagePerPulse(float maximumHealth) {
        return Math.max(0.0f, maximumHealth) * MAX_HEALTH_DAMAGE_RATIO + BASE_DAMAGE;
    }

    static boolean shouldApplyStupor(boolean targetInRoster) {
        return targetInRoster;
    }

    public static void tick(MinecraftServer server) {
        var now = (long) server.getTickCount();
        for (var effect : List.copyOf(ACTIVE.values())) {
            var controller = server.getPlayerList().getPlayer(effect.key.controllerId);
            var target = findLivingEntity(server, effect.key.targetId);
            if (controller == null || target == null || !target.isAlive() || target.isRemoved()
                    || controller.level() != target.level() || now > effect.expiresAt
                    || MentalResistanceManager.isAutomaticallyResistant(target)) {
                if (target != null) AddonSkillSounds.MIND_DESTRUCTION_PRESSURE.stop(target);
                    if (controller != null && !controller.hasDisconnected()) AddonSkillSounds.MIND_DESTRUCTION_END.pulse(controller, controller.position(), 4);
                close(effect);
                continue;
            }
            AddonSkillSounds.MIND_DESTRUCTION_PRESSURE.loop(target);
            MentalResistanceManager.markTaggedAffected(controller, target);
            if (target instanceof ServerPlayer subject
                    && effect.stupor != null && !effect.stupor.isClosed()) {
                MentalResistanceManager.markAffected(controller, subject, false);
            }
            if (now < effect.nextDamageTick || effect.pulsesRemaining <= 0) {
                emitPulseIfDue(effect, controller, target, now);
                continue;
            }
            effect.nextDamageTick += DAMAGE_INTERVAL_TICKS;
            effect.pulsesRemaining--;
            var healthBeforePulse = target.getHealth();
            float pulseDamage = damagePerPulse(target.getMaxHealth()) * effect.stacks;
            if (CoordinatedEmpowermentQuery.isCoordinated(controller)) {
                pulseDamage *= 1.35f;
            }
            float finalPulseDamage = pulseDamage;
            float maxHealthPart = target.getMaxHealth() * MAX_HEALTH_DAMAGE_RATIO * effect.stacks;
            Supplier<Boolean> pulse = () -> COMBAT.apply(
                    controller,
                    target,
                    AddonSkills.MIND_DESTRUCTION.get(),
                    COMBAT.mentalDamage(),
                    finalPulseDamage,
                    maxHealthPart
            );
            var result = MentaloutEffects.resolveMentalHit(controller, target, true, pulse);
            if (result.preventedDeath()) {
                AddonSkillSounds.MIND_DESTRUCTION_COLLAPSE.play(target);
                AddonSkillSounds.MIND_DESTRUCTION_PRESSURE.stop(target);
                close(effect);
                continue;
            }
            var damaged = result.value();
            if (damaged) {
                AddonSkillSounds.MIND_DESTRUCTION_PULSE.pulse(controller, target.position(), 10);
            }
            if (damaged && target.getHealth() < healthBeforePulse && target.isAlive() && effect.reaction == null) {
                effect.reaction = ReactionSlowdown.acquire(target);
            }
            emitPulseIfDue(effect, controller, target, now);
            if (effect.pulsesRemaining <= 0) {
                    AddonSkillSounds.MIND_DESTRUCTION_PRESSURE.stop(target);
                    AddonSkillSounds.MIND_DESTRUCTION_END.play(target);
                    close(effect);
                }
        }
    }

    private static void emitPulseIfDue(ActiveEffect effect, ServerPlayer controller, LivingEntity target, long now) {
        if (now < effect.nextVisualTick) return;
        effect.nextVisualTick = now + VISUAL_INTERVAL_TICKS;
        MentaloutVisualEffects.mindDestruction(controller, target, false);
    }

    public static void releaseTarget(UUID targetId) {
        for (var effect : List.copyOf(ACTIVE.values())) {
            if (effect.key.targetId.equals(targetId)) close(effect);
        }
    }

    public static void releaseEntity(UUID entityId) {
        if (entityId == null) return;
        for (var effect : List.copyOf(ACTIVE.values())) {
            if (effect.key.controllerId.equals(entityId) || effect.key.targetId.equals(entityId)) {
                close(effect);
            }
        }
    }

    public static void clear() {
        List.copyOf(ACTIVE.values()).forEach(MindDestruction::close);
        ACTIVE.clear();
    }

    private static void start(ServerPlayer controller, LivingEntity target, boolean applyStupor) {
        if (MentalResistanceManager.isAutomaticallyResistant(target)) return;
        var now = (long) controller.level().getServer().getTickCount();
        var key = new EffectKey(controller.getUUID(), target.getUUID());
        var previous = ACTIVE.remove(key);
        int stacks = 1;
        if (previous != null) {
            if (now <= previous.expiresAt) {
                stacks = Math.min(MAX_DOT_STACKS, previous.stacks + 1);
            }
            close(previous);
        }
        ControlHandle stupor = null;
        if (applyStupor && !MentalControlRuntime.isProtectedTarget(target)) {
            try {
                stupor = MentalControlApi.apply(new ControlRequest(
                        controller,
                        target,
                        AddonSkills.MIND_DESTRUCTION.get().getKey(),
                        STUPOR_PRIORITY,
                        controller.level().getGameTime() + DURATION_TICKS,
                        List.of(new ControlDirective.FreezeAi())
                ));
            } catch (RuntimeException ignored) {

            }
        } else if (applyStupor) {
            MentalControlRuntime.notifyProtectionBlocked(controller, target);
        }
        var effect = new ActiveEffect(
                key,
                controller,
                now + DURATION_TICKS,
                now + DAMAGE_INTERVAL_TICKS,
                DURATION_TICKS / DAMAGE_INTERVAL_TICKS,
                stupor,
                stacks
        );
        ACTIVE.put(key, effect);
        effect.nextVisualTick = now + VISUAL_INTERVAL_TICKS;
        MentaloutVisualEffects.mindDestruction(controller, target, false);
        AbilityCastPresentation.triggerPose(controller, SkillCastPoseId.MENTAL_QUEEN_SHATTER, 12);
        controller.level().playSound(null, target.blockPosition(),
                AddonSoundEvents.MENTAL_MIND_DESTRUCTION.get(), SoundSource.PLAYERS, 0.9f, 0.65f);
    }

    private static void close(ActiveEffect effect) {
        if (effect == null) return;
        ACTIVE.remove(effect.key, effect);
        if (effect.stupor != null) effect.stupor.close();
        if (effect.reaction != null) effect.reaction.close();
    }

    private static @Nullable LivingEntity findLivingEntity(MinecraftServer server, UUID entityId) {
        for (var level : server.getAllLevels()) {
            var entity = level.getEntity(entityId);
            if (entity instanceof LivingEntity living) return living;
        }
        return null;
    }

    public static final class Client {
        public static final AbilitySystemClient.SkillInfo SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AddonAbilityCategories.MENTALOUT.get(),
                new AbilitySystemClient.SkillInfo(
                        AddonSkills.MIND_DESTRUCTION.get(),
                        List.of(SensoryDistortion.Client.SKILL_INFO),
                        AcademyCraft.academy("textures/ability/mentalout/skill/mind_destruction/icon.png"),
                        200,
                        100
                )
        );
        public static final String KEY_NAME_USE = AddonSkillNames.MIND_DESTRUCTION + "_use";
        public static final String KEY_NAME_AREA_TOGGLE = AddonSkillNames.MIND_DESTRUCTION + "_area_toggle";
        public static Config CONFIG = new Config();
        private static boolean areaMode;

        private Client() {
        }

        public static boolean isAreaMode() {
            return areaMode;
        }

        private static void toggleAreaMode() {
            if (ClientUtil.hasScreen()
                    || !AbilitySystemClient.canToggleSkill(AddonSkills.MIND_DESTRUCTION.get())) return;
            var player = Minecraft.getInstance().player;
            if (player == null) return;
            areaMode = !areaMode;
            player.displayClientMessage(Component.literal(
                    areaMode ? "心智破坏：范围模式 (16格敌意目标)" : "心智破坏：单体模式"), true);
        }

        private static void use() {
            if (ClientUtil.hasScreen()
                    || !AbilitySystemClient.canUseSkill(AddonSkills.MIND_DESTRUCTION.get())) return;
            MisakaNetworkClient.send(new UsePacket(MentaloutRequestGuard.nextClientSequence(), areaMode));
        }

        public static final class Config extends KeyBindingConfig {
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
        private Server() {
        }

        @SubscribePacket
        public static void use(UsePacket packet) {
            if (!MentaloutRequestGuard.acceptSkillUse(
                    packet.getPacketListener(),
                    MentaloutRequestGuard.SkillUse.MIND_DESTRUCTION,
                    packet.sequence
            )) return;
            var player = packet.getPacketListener().getPlayer();
            var skill = AddonSkills.MIND_DESTRUCTION.get();
            if (!skill.isEnabled(player)) {
                feedback(player, "message.academy.mentalout.skill_unavailable");
                return;
            }
            if (packet.areaMode) {
                var center = resolveAreaCenter(player);
                var targets = collectHostileAreaTargets(player, center, AREA_RADIUS);
                if (targets.isEmpty()) {
                    feedback(player, "message.academy.mentalout.invalid_target");
                    return;
                }
                var roster = MentaloutControlContext.get(player);
                if (!skill.executeActive(player, (unused, unused2) -> {
                    for (var victim : targets) {
                        var applyStupor = shouldApplyStupor(roster != null && roster.contains(victim.getUUID()));
                        start(player, victim, applyStupor);
                    }
                })) {
                    feedback(player, "message.academy.mentalout.insufficient_cp");
                }
                return;
            }
            var target = MentaloutTargeting.findLookedAtLiving(player, RANGE);
            if (target != null && COMBAT.preventsPvp(player, target)) return;
            if (target == null || COMBAT.preventsFriendlyFire(player, target)) {
                feedback(player, "message.academy.mentalout.invalid_target");
                return;
            }
            if (MentalResistanceManager.isAutomaticallyResistant(target)) {
                MentalControlRuntime.notifyProtectionBlocked(player, target);
                return;
            }
            var roster = MentaloutControlContext.get(player);
            var applyStupor = shouldApplyStupor(
                    roster != null && roster.contains(target.getUUID()));
            if (!skill.executeActive(player, (unused, unused2) -> start(player, target, applyStupor))) {
                feedback(player, "message.academy.mentalout.insufficient_cp");
            }
        }

        private static Vec3 resolveAreaCenter(ServerPlayer player) {
            var lookedEntity = MentaloutTargeting.findLookedAtLiving(player, RANGE);
            if (lookedEntity != null) return lookedEntity.getBoundingBox().getCenter();
            var eye = player.getEyePosition();
            var look = player.getLookAngle();
            var end = eye.add(look.scale(RANGE));
            var hit = player.level().clip(new ClipContext(
                    eye, end,
                    ClipContext.Block.OUTLINE,
                    ClipContext.Fluid.NONE,
                    player
            ));
            if (hit.getType() == HitResult.Type.BLOCK) {
                return hit.getLocation();
            }
            return eye.add(look.scale(AREA_FALLBACK_DISTANCE));
        }

        private static List<LivingEntity> collectHostileAreaTargets(ServerPlayer player,
                                                                    Vec3 center,
                                                                    double radius) {
            var box = AABB.ofSize(center, radius * 2.0, radius * 2.0, radius * 2.0);
            var radiusSq = radius * radius;
            var roster = MentaloutControlContext.get(player);
            var candidates = player.level().getEntitiesOfClass(LivingEntity.class, box, entity ->
                    entity != player && entity.isAlive() && !entity.isRemoved()
                            && entity.getBoundingBox().getCenter().distanceToSqr(center) <= radiusSq
                            && !COMBAT.preventsPvp(player, entity)
                            && !COMBAT.preventsFriendlyFire(player, entity)
                            && !MentalResistanceManager.isAutomaticallyResistant(entity)
                            && (roster == null || !roster.contains(entity.getUUID()))
                            && isHostileTarget(player, entity)
            );
            candidates.sort(Comparator.comparingDouble(
                    e -> e.getBoundingBox().getCenter().distanceToSqr(center)));
            return candidates.size() > MAX_AREA_TARGETS ? candidates.subList(0, MAX_AREA_TARGETS) : candidates;
        }

        public static boolean isHostileTarget(ServerPlayer player, LivingEntity candidate) {
            if (candidate == null || candidate == player || !candidate.isAlive()) return false;
            if (candidate instanceof Mob mob) {
                var target = mob.getTarget();
                if (target == player) return true;
                var roster = MentaloutControlContext.get(player);
                if (target != null && roster != null && roster.contains(target.getUUID())) return true;
            }
            if (candidate.getLastHurtByMob() == player || player.getLastHurtByMob() == candidate) return true;
            return candidate instanceof Enemy;
        }

        private static void feedback(ServerPlayer player, String key) {
            player.displayClientMessage(Component.translatable(key), true);
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class UsePacket extends Packet<ServerGamePacketListenerImpl, UsePacket> {
        public static final StreamCodec<ByteBuf, UsePacket> CODEC = StreamCodec.composite(
                AcademyStreamCodecs.LONG, packet -> packet.sequence,
                ByteBufCodecs.BOOL, packet -> packet.areaMode,
                UsePacket::new
        );
        private final long sequence;
        private final boolean areaMode;

        public UsePacket(long sequence) {
            this(sequence, false);
        }

        public UsePacket(long sequence, boolean areaMode) {
            this.sequence = sequence;
            this.areaMode = areaMode;
        }

        public long sequence() {
            return sequence;
        }

        public boolean areaMode() {
            return areaMode;
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, UsePacket> getPacketType() {
            return AddonPacketTypes.MIND_DESTRUCTION_USE.get();
        }
    }

    private record EffectKey(UUID controllerId, UUID targetId) {
    }

    private static final class ActiveEffect {
        private final EffectKey key;
        private final ServerPlayer controller;
        private final long expiresAt;
        private long nextDamageTick;
        private long nextVisualTick;
        private int pulsesRemaining;
        private final int stacks;
        private final @Nullable ControlHandle stupor;
        private @Nullable ReactionSlowdown reaction;

        private ActiveEffect(
                EffectKey key,
                ServerPlayer controller,
                long expiresAt,
                long nextDamageTick,
                int pulsesRemaining,
                @Nullable ControlHandle stupor,
                int stacks
        ) {
            this.key = key;
            this.controller = controller;
            this.expiresAt = expiresAt;
            this.nextDamageTick = nextDamageTick;
            this.pulsesRemaining = pulsesRemaining;
            this.stupor = stupor;
            this.stacks = Math.max(1, Math.min(MAX_DOT_STACKS, stacks));
        }
    }
}
