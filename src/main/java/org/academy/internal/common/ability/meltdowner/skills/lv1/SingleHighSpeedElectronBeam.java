package org.academy.internal.common.ability.meltdowner.skills.lv1;

import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.server.ability.AbilityCastPresentation;

import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.ability.WorldBlockTargets;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.resources.R;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.DevCondition;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.proficiency.ProficiencyPolicy;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.meltdowner.targeting.MeltdownerTargeting;
import org.academy.internal.common.entitycontrol.MultipartEntityTargeting;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.skilldata.SkillData;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.util.ServerHost;
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting;
import org.academy.internal.common.world.entity.EntityTypes;
import org.academy.internal.common.world.entity.skill.HighSpeedElectronBeam;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.List;
import java.util.Optional;

public final class SingleHighSpeedElectronBeam extends Skill {
    public static final String CONFIG_ATTACK_DELAY_TICKS = "attackDelayTicks";
    public static final int DEFAULT_ATTACK_DELAY_TICKS = 10;
    public static final float BASE_DAMAGE = 16.0f;
    public static final float MAX_HEALTH_DAMAGE_RATIO = 0.01f;
    static final float MIN_AIM_CORRECTION = 0.5f;
    static final double MAX_AIM_DEVIATION_DEGREES = 2.0;
    private static final double MIN_TARGET_LEAD_DISTANCE = 0.25;
    private static final double MAX_AIM_DEVIATION_TANGENT = Math.tan(
            Math.toRadians(MAX_AIM_DEVIATION_DEGREES));

    static float getAimCorrection(float proficiency) {
        var progress = Mth.clamp(
                proficiency / SkillData.MAX_PROFICIENCY,
                0.0f,
                1.0f
        );
        return Mth.lerp(progress, MIN_AIM_CORRECTION, 1.0f);
    }

    static Vec3 getCorrectedAimDirection(
            Vec3 originalDirection,
            @Nullable Vec3 spawnPosition,
            @Nullable Vec3 aimPoint,
            float proficiency
    ) {
        if (!isFiniteDirection(originalDirection)
                || spawnPosition == null
                || aimPoint == null) {
            return Vec3.ZERO;
        }
        var forward = originalDirection.normalize();
        var toAim = aimPoint.subtract(spawnPosition);
        if (!isFiniteDirection(toAim)) return forward;
        var perfectDirection = toAim.normalize();
        var correction = getAimCorrection(proficiency);
        var corrected = forward.scale(1.0f - correction)
                .add(perfectDirection.scale(correction));
        return isFiniteDirection(corrected) ? corrected.normalize() : perfectDirection;
    }

    /**
     * Preserves the existing randomized origin when it already produces a nearly forward shot.
     * Close targets progressively tighten the lateral origin spread and keep the origin before
     * the aim point, preventing full correction from turning block destruction sharply sideways.
     */
    static Vec3 constrainRandomSpawnPosition(
            Vec3 viewOrigin,
            Vec3 originalDirection,
            Vec3 randomSpawnPosition,
            Vec3 aimPoint
    ) {
        if (!isFinitePosition(viewOrigin)
                || !isFiniteDirection(originalDirection)
                || !isFinitePosition(randomSpawnPosition)
                || !isFinitePosition(aimPoint)) {
            return randomSpawnPosition == null ? Vec3.ZERO : randomSpawnPosition;
        }
        var forward = originalDirection.normalize();
        var aimOffset = aimPoint.subtract(viewOrigin);
        var aimForwardDistance = aimOffset.dot(forward);
        if (!Double.isFinite(aimForwardDistance) || aimForwardDistance <= 1.0E-6) {
            return randomSpawnPosition;
        }

        var randomOffset = randomSpawnPosition.subtract(viewOrigin);
        var randomForwardDistance = randomOffset.dot(forward);
        var spawnForwardDistance = Math.min(
                randomForwardDistance,
                aimForwardDistance - MIN_TARGET_LEAD_DISTANCE
        );
        var remainingForwardDistance = aimForwardDistance - spawnForwardDistance;

        var aimLateralOffset = aimOffset.subtract(forward.scale(aimForwardDistance));
        var randomLateralOffset = randomOffset.subtract(forward.scale(randomForwardDistance));
        var lateralDeviation = randomLateralOffset.subtract(aimLateralOffset);
        var maximumLateralDeviation = MAX_AIM_DEVIATION_TANGENT * remainingForwardDistance;
        if (lateralDeviation.lengthSqr()
                > maximumLateralDeviation * maximumLateralDeviation) {
            lateralDeviation = lateralDeviation.normalize().scale(maximumLateralDeviation);
        }

        return viewOrigin
                .add(forward.scale(spawnForwardDistance))
                .add(aimLateralOffset)
                .add(lateralDeviation);
    }

    private static boolean isFiniteDirection(Vec3 direction) {
        return isFinitePosition(direction)
                && direction.lengthSqr() > 1.0E-12;
    }

    private static boolean isFinitePosition(@Nullable Vec3 position) {
        return position != null
                && Double.isFinite(position.x)
                && Double.isFinite(position.y)
                && Double.isFinite(position.z);
    }

    public SingleHighSpeedElectronBeam() {
        super(Builder
                .of(AbilityCategories.MELTDOWNER.get())
                .damage()
                .level(AbilityLevel.LEVEL1)
                .programCast(Server::tryAutomatedAttack)
                .energyCost(5_000)
                .cpCost(15)
                .iterationTicks(10)
                .maxStacks(20)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL1))
        );
    }

    public static int getConfiguredAttackDelayTicks(ServerPlayer player) {
        var server = ServerHost.server(player.level());
        if (server == null || !server.hasAcademyCraftServer()) {
            return DEFAULT_ATTACK_DELAY_TICKS;
        }
        var settings = server.getAcademyCraftServer().getAbilityConfig()
                .skillSettings(SkillNames.SINGLE_HIGH_SPEED_ELECTRON_BEAM);
        var configuredDelay = settings == null
                ? DEFAULT_ATTACK_DELAY_TICKS
                : settings.floatMap.getOrDefault(
                CONFIG_ATTACK_DELAY_TICKS,
                (float) DEFAULT_ATTACK_DELAY_TICKS
        );
        return Mth.clamp(Math.round(configuredDelay), 0, 20 * 60);
    }

    @Override
    public void initClient() {
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Handler.INSTANCE);
        var skillKeyConfig = AcademyCraftClient.Config.INSTANCE.<Client.Config>getConfig(key);

        InputSystem.addKeyBinding(Client.KEY_NAME_SHOOT, skillKeyConfig.getKeyBinding(
                Client.KEY_NAME_SHOOT,
                InputSystem.combo(InputSystem.InputType.MOUSE, InputConstants.MOUSE_BUTTON_LEFT,
                        InputConstants.RELEASE, InputConstants.MOD_ALT)
        ), ctx -> Client.handleKey());
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Client {
        public static final AbilitySystemClient.SkillInfo SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AbilityCategories.MELTDOWNER.get(),
                new AbilitySystemClient.SkillInfo(
                        Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get(),
                        List.of(),
                        R.textures.single_high_speed_electron_beam_icon,
                        15,
                        45
                )
        );
        public static final String KEY_NAME_SHOOT = SkillNames.SINGLE_HIGH_SPEED_ELECTRON_BEAM + "_shoot";

        public static void handleKey() {
            if (!AbilitySystemClient.canUseSkill(Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get()))
                return;
            MisakaNetworkClient.send(ShootPacket.INSTANCE);
        }

        public static class Config extends KeyBindingConfig {
            public static final class Handler implements TypeHandler<Config> {
                public static final TypeHandler<Config> INSTANCE = new Handler();

                private Handler() {
                }

                @Override
                public SingleHighSpeedElectronBeam.Client.Config getDefault() {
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
        public static void handle(ShootPacket packet) {
            tryAutomatedAttack(packet.getPacketListener().getPlayer());
        }

        public static boolean tryAutomatedAttack(ServerPlayer player) {
            return Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get().executeActive(player, (context, _) -> {
                var level = player.level();
                var beam = new HighSpeedElectronBeam(EntityTypes.HIGH_SPEED_ELECTRON_BEAM.get(), level);
                var viewOrigin = player.getEyePosition();
                var eyePos = viewOrigin.add(0, -0.5, 0);
                var yaw = player.getYRot();
                var pitch = player.getXRot();
                var offsetFactor = 2.0;
                var random = player.getRandom();
                var randomOffsetX = (random.nextDouble() * 1.5 - 0.75) * offsetFactor;
                var randomOffsetZ = (random.nextDouble() * 1.5 - 0.75) * offsetFactor;
                var randomOffsetY = (random.nextDouble() * 0.5 - 0.25) * offsetFactor;
                var beamDistance = 1.75;
                var yawRad = (yaw) * Mth.DEG_TO_RAD;
                var pitchRad = (pitch) * Mth.DEG_TO_RAD;
                var randomSpawnPos = eyePos.add(
                        -Mth.sin(yawRad) * Mth.cos(pitchRad) * beamDistance,
                        -Mth.sin(pitchRad) * beamDistance,
                        Mth.cos(yawRad) * Mth.cos(pitchRad) * beamDistance
                ).add(randomOffsetX, randomOffsetY, randomOffsetZ);
                var beamLength = Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get()
                        .scaledRange(player, context.milestone() >= 2 ? 60.0f : 50.0f);
                var aimPoint = findAimPoint(player, beamLength);
                var lookDirection = player.getLookAngle();
                var spawnPos = constrainRandomSpawnPosition(
                        viewOrigin, lookDirection, randomSpawnPos, aimPoint);
                var effectiveProficiency = ProficiencyPolicy.server(player).enabled()
                        ? context.proficiency()
                        : 0.0f;
                var direction = getCorrectedAimDirection(
                        lookDirection, spawnPos, aimPoint, effectiveProficiency);
                var system = AbilitySystemServer.getSystem(player);
                beam.configure(
                        player,
                        Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get(),
                        BASE_DAMAGE,
                        MAX_HEALTH_DAMAGE_RATIO,
                        system.getPlayerDamageMultiplier(player.getUUID()),
                        Skills.RADIATION_INTENSIFY.get().isEnabled(player),
                        DestroyBlocksSetting.canDestroyBlocks(player, Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get()),
                        context.milestone()
                );
                var delay = getConfiguredAttackDelayTicks(player);
                if (context.milestone() >= 2) delay = Math.max(0, Math.round(delay * 0.75f));
                beam.setAttackDelayTicks(delay);
                if (getAimCorrection(effectiveProficiency) >= 1.0f) {
                    beamLength = Math.max(
                            beamLength,
                            (float) spawnPos.distanceTo(aimPoint) + 0.25f
                    );
                }
                beam.setBeamLength(beamLength);
                beam.setPos(spawnPos);
                beam.setYRot((float) (Mth.atan2(-direction.x, direction.z)) * Mth.RAD_TO_DEG);
                beam.setXRot((float) (Mth.atan2(-direction.y,
                        direction.horizontalDistance())) * Mth.RAD_TO_DEG);
                if (level.addFreshEntity(beam)) {
                    if (delay > 0) SkillSounds.SINGLE_HIGH_SPEED_ELECTRON_BEAM_FORM.start(beam);
                    AbilityCastPresentation.triggerPose(player, SkillCastPoseId.MELT_PALM_BEAM, 10);
                }
            });
        }

        private static Vec3 findAimPoint(ServerPlayer player, float range) {
            var level = player.level();
            var eye = player.getEyePosition();
            var look = player.getLookAngle();
            if (!isFiniteDirection(look)) return eye;
            var end = eye.add(look.normalize().scale(range));
            var entityRayEnd = WorldBlockTargets.clip(player, eye, end, ClipContext.Block.COLLIDER).position();
            var searchBox = new AABB(eye, entityRayEnd).inflate(1.0);
            Vec3 closestHit = null;
            double closestDistanceSqr = Double.MAX_VALUE;
            for (var entity : level.getEntities(player, searchBox,
                    candidate -> candidate.isPickable()
                            && MeltdownerTargeting.canAffectNegatively(
                            player, MultipartEntityTargeting.resolve(candidate)))) {
                var box = entity.getBoundingBox().inflate(0.125);
                var hit = box.contains(eye) ? Optional.of(eye) : box.clip(eye, entityRayEnd);
                if (hit.isEmpty()) continue;
                var hitPos = hit.get();
                var distanceSqr = eye.distanceToSqr(hitPos);
                if (distanceSqr < closestDistanceSqr) {
                    closestDistanceSqr = distanceSqr;
                    closestHit = hitPos;
                }
            }
            return closestHit == null ? entityRayEnd : closestHit;
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class ShootPacket extends Packet<ServerGamePacketListenerImpl, ShootPacket> {
        public static final ShootPacket INSTANCE = new ShootPacket();
        public static final StreamCodec<ByteBuf, ShootPacket> CODEC = StreamCodec.unit(INSTANCE);

        private ShootPacket() {
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, ShootPacket> getPacketType() {
            return PacketTypes.SINGLE_HIGH_SPEED_ELECTRON_BEAM_SHOOT.get();
        }
    }
}
