package org.academy.internal.common.ability.meltdowner.skills.lv5;

import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.resources.R;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.DevCondition;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.common.damage.DamageComposition;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.server.ability.AbilityCastPresentation;
import org.academy.api.server.ability.meltdowner.BeamMeltEffects;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.meltdowner.beam.MeltdownerBeamDamage;
import org.academy.internal.common.ability.meltdowner.skills.lv1.RadiationIntensify;
import org.academy.internal.common.ability.meltdowner.skills.lv1.SingleHighSpeedElectronBeam;
import org.academy.internal.common.ability.meltdowner.skills.lv2.ScatterBomb;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.server.ability.SkillVfxRuntime;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.academy.internal.server.ability.HostileTargets;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.*;

public final class AutoCruiseBeamCannon extends Skill {
    static final int DETECT_INTERVAL_TICKS = 10;
    static final int FIRE_INTERVAL_TICKS = 2;
    static final double SCAN_RADIUS = 16.0;
    static final float BASE_DAMAGE = 10.0f;
    static final float MAX_HEALTH_DAMAGE_RATIO = 0.01f;

    public AutoCruiseBeamCannon() {
        super(Builder
                .of(AbilityCategories.MELTDOWNER.get())
                .damage()
                .level(AbilityLevel.LEVEL5)
                .energyCost(100_000)
                .cpCost(10)
                .iterationTicks(5)
                .maxStacks(Skill.NO_STACK_LIMIT)
                .initiallyDisabled()
                .maintenanceCost(50)
                .dependsOn(Skills.SCATTER_BOMB)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL5))
                .devCondition(new DevCondition.DependencyCondition(
                        "Scatter Bomb",
                        "academy:scatter_bomb"
                ))
        );
    }

    static int attackDelay(int configuredDelay, int milestone) {
        return Math.max(1, milestone >= 2 ? Math.round(configuredDelay * 0.75f) : configuredDelay);
    }

    @Override
    public void initClient() {
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        InputSystem.addKeyBinding(Client.KEY_NAME_TOGGLE, Client.CONFIG.getKeyBinding(
                Client.KEY_NAME_TOGGLE,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_Y, InputConstants.RELEASE, 0)
        ), unused -> Client.toggle());
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Client {
        public static final AbilitySystemClient.SkillInfo SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AbilityCategories.MELTDOWNER.get(),
                new AbilitySystemClient.SkillInfo(
                        Skills.AUTO_CRUISE_BEAM_CANNON.get(),
                        List.of(ScatterBomb.Client.SKILL_INFO),
                        R.textures.auto_cruise_beam_cannon_icon,
                        75,
                        45
                )
        );
        public static final String KEY_NAME_TOGGLE = SkillNames.AUTO_CRUISE_BEAM_CANNON + "_toggle";
        public static Config CONFIG = new Config();

        private static void toggle() {
            if (!AbilitySystemClient.beginToggleRequest(Skills.AUTO_CRUISE_BEAM_CANNON.get())) return;
            MisakaNetworkClient.send(TogglePacket.INSTANCE);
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
        @SubscribePacket
        public static void handleToggle(TogglePacket packet) {
            var player = packet.getPacketListener().getPlayer();
            var skill = Skills.AUTO_CRUISE_BEAM_CANNON.get();
            var wasEnabled = skill.isEnabled(player);
            skill.toggle(player);
            if (wasEnabled != skill.isEnabled(player)) (wasEnabled ? SkillSounds.AUTO_CRUISE_BEAM_CANNON_STOP : SkillSounds.AUTO_CRUISE_BEAM_CANNON_DEPLOY).play(player);
            if (!skill.isEnabled(player)) Events.STATES.remove(player);
        }
    }

    @EventBusSubscriber
    public static final class Events {
        private static final Map<Player, State> STATES = new WeakHashMap<>();
        private static final Map<Player, List<PendingShot>> PENDING = new WeakHashMap<>();

        private Events() {
        }

        @SubscribeEvent
        public static void onPlayerTick(PlayerTickEvent.Post event) {
            if (!(event.getEntity() instanceof ServerPlayer player)) return;
            if (!player.isAlive() || player.hasDisconnected()) {
                STATES.remove(player);
                PENDING.remove(player);
                return;
            }
            applyPending(player);

            var skill = Skills.AUTO_CRUISE_BEAM_CANNON.get();
            if (!skill.isEnabled(player)) {
                STATES.remove(player);
                return;
            }
            var system = AbilitySystemServer.getSystem(player);
            if (!system.ensurePermanentOccupation(
                    player.getUUID(),
                    skill.getMaintenanceCost(player),
                    skill
            )) {
                if (skill.isEnabled(player)) skill.toggle(player);
                STATES.remove(player);
                return;
            }
            var state = STATES.computeIfAbsent(player, ignored -> new State());
            state.tick(player, skill);
        }

        private static void applyPending(ServerPlayer owner) {
            var pending = PENDING.get(owner);
            if (pending == null || pending.isEmpty()) return;
            var level = owner.serverLevel();
            var now = level.getGameTime();
            pending.removeIf(shot -> {
                if (!level.dimension().equals(shot.dimension)) return true;
                if (now < shot.applyAtTick) return false;
                if (level.getEntity(shot.targetId) instanceof LivingEntity target
                        && target.isAlive() && !target.isRemoved() && isDetectable(owner, target)) {
                    applyShot(owner, target, shot.playerMultiplier, shot.damageScale, shot.milestone);
                }
                return true;
            });
            if (pending.isEmpty()) PENDING.remove(owner);
        }

        private static void applyShot(ServerPlayer owner, LivingEntity target, float playerMultiplier,
                                      float damageScale, int milestone) {
            var level = owner.serverLevel();
            var marked = Skills.RADIATION_INTENSIFY.get().isEnabled(owner)
                    && RadiationIntensify.isMarked(target, level.getGameTime());
            var damage = MeltdownerBeamDamage.calculate(
                    BASE_DAMAGE,
                    MAX_HEALTH_DAMAGE_RATIO,
                    target.getMaxHealth(),
                    playerMultiplier,
                    marked,
                    milestone >= 2 ? 1.6f : RadiationIntensify.MARK_DAMAGE_MULTIPLIER
            ) * damageScale;
            var maxHealthPart = target.getMaxHealth() * MAX_HEALTH_DAMAGE_RATIO * damageScale;
            var source = SkillDamageSource.of(owner, Skills.AUTO_CRUISE_BEAM_CANNON.get());
            if (target.isInvulnerableTo(source)) return;
            var eye = owner.getEyePosition().add(0, -0.3, 0);
            var center = target.getBoundingBox().getCenter();
            if (!DamageComposition.hurt(target, level, source, damage, maxHealthPart)) return;

            var delta = center.subtract(eye);
            var direction = delta.normalize();
            var origin = eye.add(direction.scale(Math.min(1, delta.length() * 0.5)));
            SkillVfxRuntime.emitBeamFlash(level, origin, center);
            level.playSound(null, owner.blockPosition(), SkillSounds.AUTO_CRUISE_BEAM_CANNON_FIRE.event(),
                    SoundSource.PLAYERS, 0.28f, 1.35f);
            var state = STATES.get(owner);
            var now = level.getGameTime();
            if (state != null && now - state.lastPose >= State.POSE_INTERVAL_TICKS) {
                AbilityCastPresentation.triggerPose(owner, SkillCastPoseId.MELT_PALM_BEAM, 10);
                state.lastPose = now;
            }
            if (Skills.RADIATION_INTENSIFY.get().isEnabled(owner)) {
                RadiationIntensify.mark(owner, target, now);
            }
            var axis = direction.scale(Math.max(target.getBbWidth(), target.getBbHeight()) + 1);
            BeamMeltEffects.meltHit(level, target, center.subtract(axis), center.add(axis), 2f / 16);
        }

        private static void lockTarget(ServerPlayer owner, LivingEntity target, float playerMultiplier,
                                       float damageScale, int milestone) {
            var delay = attackDelay(SingleHighSpeedElectronBeam.getConfiguredAttackDelayTicks(owner), milestone);
            var shot = new PendingShot(target.getUUID(), owner.level().dimension(), playerMultiplier, damageScale,
                    milestone, owner.level().getGameTime() + delay);
            PENDING.computeIfAbsent(owner, ignored -> new ArrayList<>()).add(shot);
        }

        private static final class State {
            private static final int POSE_INTERVAL_TICKS = 10;
            private long lastDetect = Long.MIN_VALUE / 2;
            private long lastFire = Long.MIN_VALUE / 2;
            private long lastPose = Long.MIN_VALUE / 2;
            private final List<UUID> detected = new ArrayList<>();
            private @Nullable UUID consecutiveTarget;
            private int consecutiveShots;

            private void tick(ServerPlayer player, AutoCruiseBeamCannon skill) {
                skill.reportActivity(player, false);
                var level = player.serverLevel();
                var now = level.getGameTime();
                var milestone = skill.getEffectiveProficiencyMilestone(player);
                var scanRadius = skill.scaledRange(player, milestone >= 2 ? 20.0 : SCAN_RADIUS);
                if (now - lastDetect >= DETECT_INTERVAL_TICKS) {
                    detected.clear();
                    var targets = level.getEntitiesOfClass(
                            LivingEntity.class,
                            player.getBoundingBox().inflate(scanRadius),
                            target -> isDetectable(player, target)
                                    && target.distanceToSqr(player) <= scanRadius * scanRadius
                    );
                    for (var target : targets) detected.add(target.getUUID());
                    lastDetect = now;
                }
                if (now - lastFire < FIRE_INTERVAL_TICKS) return;
                var target = pollTarget(level, player, detected, scanRadius, milestone);
                if (target == null) return;
                var multiplier = AbilitySystemServer.getSystem(player)
                        .getPlayerDamageMultiplier(player.getUUID());
                if (skill.executeContinuous(player, (unused, unused2) -> {
                    lockTarget(player, target, multiplier, 1.0f, milestone);
                    SkillSounds.AUTO_CRUISE_BEAM_CANNON_LOCK.play(player);
                    if (milestone >= 3) {
                        if (target.getUUID().equals(consecutiveTarget)) consecutiveShots++;
                        else {
                            consecutiveTarget = target.getUUID();
                            consecutiveShots = 1;
                        }
                        if (consecutiveShots >= 4) {
                            var alternate = findAlternate(level, player, target, scanRadius);
                            if (alternate != null) lockTarget(player, alternate, multiplier, 0.5f, milestone);
                            consecutiveShots = 0;
                        }
                    }
                }, true)) {
                    lastFire = now;
                }
            }
        }

        static boolean isDetectable(ServerPlayer player, LivingEntity target) {
            return HostileTargets.isDetectable(player, target);
        }

        private static @Nullable LivingEntity pollTarget(
                ServerLevel level,
                ServerPlayer player,
                List<UUID> detected,
                double scanRadius,
                int milestone
        ) {
            if (milestone >= 3) {
                return detected.stream().map(level::getEntity)
                        .filter(LivingEntity.class::isInstance)
                        .map(LivingEntity.class::cast)
                        .filter(living -> isDetectable(player, living)
                                && living.distanceToSqr(player) <= scanRadius * scanRadius)
                        .min(Comparator
                                .comparing((LivingEntity living) -> !RadiationIntensify.isMarked(living, level.getGameTime()))
                                .thenComparingDouble(LivingEntity::getHealth))
                        .orElse(null);
            }
            while (!detected.isEmpty()) {
                var index = level.getRandom().nextInt(detected.size());
                var entity = level.getEntity(detected.remove(index));
                if (entity instanceof LivingEntity living
                        && isDetectable(player, living)
                        && living.distanceToSqr(player) <= scanRadius * scanRadius) {
                    return living;
                }
            }
            return null;
        }

        private static @Nullable LivingEntity findAlternate(ServerLevel level, ServerPlayer player,
                                                            LivingEntity primary, double scanRadius) {
            return level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(scanRadius),
                            target -> target != primary && isDetectable(player, target)
                                    && target.distanceToSqr(player) <= scanRadius * scanRadius)
                    .stream().min(Comparator.comparingDouble(LivingEntity::getHealth)).orElse(null);
        }

        private record PendingShot(UUID targetId, ResourceKey<Level> dimension, float playerMultiplier,
                                   float damageScale, int milestone, long applyAtTick) {
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class TogglePacket extends Packet<ServerGamePacketListenerImpl, TogglePacket> {
        public static final TogglePacket INSTANCE = new TogglePacket();
        public static final StreamCodec<ByteBuf, TogglePacket> CODEC = StreamCodec.unit(INSTANCE);

        private TogglePacket() {
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, TogglePacket> getPacketType() {
            return PacketTypes.AUTO_CRUISE_BEAM_CANNON_TOGGLE.get();
        }
    }
}
