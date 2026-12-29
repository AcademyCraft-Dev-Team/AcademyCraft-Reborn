package org.academy.internal.common.ability.meltdowner.skills.lv5;

import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.common.vfx.SkillVfxState;
import org.academy.api.server.ability.AbilityCastPresentation;

import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.input.InputSystem;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.effect.CutPlane;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.common.util.ViewTargetScanner;
import org.academy.api.server.ability.CoordinatedEmpowermentQuery;
import org.academy.api.server.ability.WorldBlockTargets;
import org.academy.api.server.damage.LivingDamageIntentEvent;
import org.academy.api.server.effect.EntityCutEffects;
import org.academy.api.server.entity.VitalSuppressionService;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.client.ability.meltdowner.ZeroDimensionTransferClient;
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferServer;
import org.academy.internal.common.ability.meltdowner.targeting.MeltdownerTargeting;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.world.damagesource.CTAEntityActuallyHurt;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;
import org.academy.internal.server.vfx.SkillVfxRuntime;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

/** Entity cutting entry point shared by the key binding and server-side program callers. */
public final class ZeroDimensionPoint extends Skill {
    public static final double RANGE = 32;
    public static final int CP_COST = 200;
    public static final int ITERATION_POINTS = 50;
    public static final int SUPPRESSION_TICKS = 1200;

    public static float calculateDamage(float currentHealth) {
        return calculateDamage(currentHealth, 1.0f);
    }

    public static float calculateDamage(float currentHealth, float multiplier) {
        return Float.isFinite(currentHealth) && currentHealth >= 0 && Float.isFinite(multiplier)
                ? 20 * Math.max(0, multiplier) + currentHealth * .5f : 0;
    }

    public ZeroDimensionPoint() {
        super(Builder.of(AbilityCategories.MELTDOWNER.get()).damage().level(AbilityLevel.LEVEL5)
                .energyCost(150_000).cpCost(CP_COST).longIterationTicks(ITERATION_POINTS).maxStacks(NO_STACK_LIMIT)
                .damageType(DamageTypes.ZERO_DIMENSION_POINT)
                .icon(AcademyCraft.academy("textures/ability/meltdowner/skill/zero_dimension_point/icon.png"))
                .dependsOn(Skills.DISINTEGRATE));
    }

    @Override public void initClient() {
        AcademyCraftConfig.registerTypeHandler(getKey(), Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(getKey());
        ZeroDimensionTransferClient.init();
        InputSystem.addMaintainedKeyBinding(Client.KEY, Client.CONFIG.getKeyBinding(Client.KEY,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_V,
                        InputConstants.PRESS, InputConstants.MOD_ALT | InputConstants.MOD_SHIFT)),
                ignored -> ZeroDimensionTransferClient.press(), ignored -> ZeroDimensionTransferClient.release(),
                () -> Minecraft.getInstance().gui.screen() == null
                        && (ZeroDimensionTransferClient.picking() || AbilitySystemClient.canUseSkill(this)));
        InputSystem.addKeyBinding(Client.SETTINGS, Client.CONFIG.getKeyBinding(Client.SETTINGS,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_M,
                        InputConstants.PRESS, InputConstants.MOD_ALT | InputConstants.MOD_SHIFT)),
                ignored -> ZeroDimensionTransferClient.open());
    }

    @Override public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
        ZeroDimensionTransferServer.init();
    }

    public static final class Client {
        public static final String KEY = SkillNames.ZERO_DIMENSION_POINT + "_use";
        public static final String SETTINGS = SkillNames.ZERO_DIMENSION_POINT + "_settings";
        public static Config CONFIG = new Config();

        public static class Config extends KeyBindingConfig {
            public static final class Action implements TypeHandler<Config> {
                public static final Action INSTANCE = new Action();
                @Override public Config getDefault() { return new Config(); }
                @Override public Class<Config> getTypeClass() { return Config.class; }
            }
        }
    }

    public static final class Server {
        private Server() {}

        @SubscribePacket public static void handle(UsePacket packet) {
            var player = packet.getPacketListener().getPlayer();
            ZeroDimensionTransferServer.press(player);
        }

        /** Direction is admitted server-side, with the caster's eye position as origin. */
        public static boolean tryCast(ServerPlayer player, Vec3 direction) {
            return tryCast(player, direction, null, 1.0f);
        }

        /** A supplied normal sets blade roll around the firing axis. A parallel normal cannot define a cut. */
        public static boolean tryCast(ServerPlayer player, Vec3 direction, @Nullable Vec3 planeNormal, float costMultiplier) {
            return tryCast(player, direction, planeNormal, costMultiplier, 1.0f);
        }

        public static boolean tryCast(ServerPlayer player, @Nullable Vec3 direction, @Nullable Vec3 planeNormal,
                                      float costMultiplier, float damageMultiplier) {
            if (direction == null || !Double.isFinite(direction.lengthSqr())
                    || direction.lengthSqr() < 1.0e-8 || !Float.isFinite(costMultiplier) || costMultiplier <= 0
                    || !Float.isFinite(damageMultiplier) || damageMultiplier <= 0) return false;
            var forward = direction.normalize();
            var across = bladeAcross(forward, planeNormal, player.getYRot());
            if (across == null) return false;
            var skill = Skills.ZERO_DIMENSION_POINT.get();
            return skill.executeActive(player, context -> skill.getCpCost(context.level()) * costMultiplier, (context, cost) -> {
                var level = player.level();
                var origin = player.getEyePosition();
                boolean coordinated = CoordinatedEmpowermentQuery.isCoordinated(player);
                var range = coordinated ? 128.0 : skill.scaledRange(player, RANGE);
                var plane = new CutPlane(origin, forward.cross(across));
                var end = WorldBlockTargets.clip(level, player, origin,
                        origin.add(forward.scale(range)), ClipContext.Block.COLLIDER).position();
                var target = ViewTargetScanner.findFirst(level, LivingEntity.class, origin, forward,
                        Math.min(range, origin.distanceTo(end)), ViewTargetScanner.inflatedAabbSegment(0),
                        living -> living.isAlive() && MeltdownerTargeting.canAffectNegatively(player, living));
                if (target != null) {
                    var health = CTAEntityActuallyHurt.readTrueHealth(target);
                    var damage = calculateDamage(health,
                            context.system().getPlayerDamageMultiplier(player.getUUID()) * damageMultiplier);
                    EntityCutEffects.apply(target, plane, () -> SkillDamageUtil.apply(
                            player, target, skill, DamageTypes.ZERO_DIMENSION_POINT, damage, health * .5f));
                    end = origin.add(forward.scale(origin.distanceTo(target.getBoundingBox().getCenter())));
                    SkillSounds.ZERO_DIMENSION_POINT_SEVER.play(target);
                }
                SkillVfxRuntime.emit(level,
                        new SkillVfxState.DimensionCut(end, origin, across, 18));
                var neutralAcross = bladeAcross(forward, null, player.getYRot());
                var roll = neutralAcross == null ? 0f : (float) Math.atan2(
                        forward.dot(neutralAcross.cross(across)), neutralAcross.dot(across));
                AbilityCastPresentation.triggerPose(player, SkillCastPoseId.MELT_ZERO_POINT_CUT, 12, roll, false);
                SkillSounds.ZERO_DIMENSION_POINT_SLICE.play(player);
            });
        }

        static @Nullable Vec3 bladeAcross(Vec3 forward, @Nullable Vec3 planeNormal, float yaw) {
            if (planeNormal != null) {
                var across = planeNormal.normalize().cross(forward);
                return Double.isFinite(across.lengthSqr()) && across.lengthSqr() >= 1.0e-8 ? across.normalize() : null;
            }
            var across = forward.cross(new Vec3(0, 1, 0));
            return across.lengthSqr() < 1.0e-8 ? Vec3.directionFromRotation(0, yaw + 90) : across.normalize();
        }
    }

    @EventBusSubscriber(modid = AcademyCraft.MOD_ID)
    public static final class Events {
        private Events() {}

        @SubscribeEvent
        public static void onDamageIntent(LivingDamageIntentEvent event) {
            if (!event.source().is(DamageTypes.ZERO_DIMENSION_POINT)
                    || !(event.source().getEntity() instanceof ServerPlayer actor)) return;
            var target = event.getEntity();
            if (target.level() != actor.level() || target.isRemoved()
                    || !MeltdownerTargeting.canAffectNegatively(actor, target)) return;
            VitalSuppressionService.suppressDamageIntent(event,
                    AcademyCraft.academy("zero_dimension_point/" + actor.getUUID()),
                    SUPPRESSION_TICKS, actor, () -> actor.isAlive() && target.level() == actor.level()
                            && MeltdownerTargeting.canAffectNegatively(actor, target));
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class UsePacket extends Packet<ServerGamePacketListenerImpl, UsePacket> {
        public static final UsePacket INSTANCE = new UsePacket();
        public static final StreamCodec<ByteBuf, UsePacket> CODEC = StreamCodec.unit(INSTANCE);
        private UsePacket() {}
        @Override public PacketType<ServerGamePacketListenerImpl, UsePacket> getPacketType() {
            return PacketTypes.ZERO_DIMENSION_POINT_USE.get();
        }
    }
}
