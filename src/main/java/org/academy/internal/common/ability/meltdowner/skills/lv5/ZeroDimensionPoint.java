package org.academy.internal.common.ability.meltdowner.skills.lv5;

import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;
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
import org.academy.api.server.ability.WorldBlockTargets;
import org.academy.api.server.effect.EntityCutEffects;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.effect.TimedSkillEffectRuntime;
import org.academy.internal.common.ability.meltdowner.targeting.MeltdownerTargeting;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

/** Entity cutting entry point shared by the key binding and server-side program callers. */
public final class ZeroDimensionPoint extends Skill {
    public static final double RANGE = 32;
    public static final float DAMAGE = 40;

    public ZeroDimensionPoint() {
        super(Builder.of(AbilityCategories.MELTDOWNER.get()).damage().level(AbilityLevel.LEVEL5)
                .energyCost(150_000).cpCost(100).iterationTicks(40).maxStacks(1)
                .icon(AbilityCategories.MELTDOWNER.get().getDeveloperIcon())
                .dependsOn(Skills.DISINTEGRATE));
    }

    @Override public void initClient() {
        AcademyCraftConfig.registerTypeHandler(getKey(), Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(getKey());
        InputSystem.addKeyBinding(Client.KEY, Client.CONFIG.getKeyBinding(Client.KEY,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_V,
                        InputConstants.PRESS, InputConstants.MOD_ALT | InputConstants.MOD_SHIFT)),
                ignored -> {
                    if (AbilitySystemClient.canUseSkill(this)) MisakaNetworkClient.send(UsePacket.INSTANCE);
                });
    }

    @Override public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Client {
        public static final String KEY = SkillNames.ZERO_DIMENSION_POINT + "_use";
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
            tryCast(player, player.getLookAngle());
        }

        /** Direction is admitted server-side, with the caster's eye position as origin. */
        public static boolean tryCast(ServerPlayer player, Vec3 direction) {
            if (direction == null || !Double.isFinite(direction.lengthSqr())
                    || direction.lengthSqr() < 1.0e-8) return false;
            var forward = direction.normalize();
            var right = forward.cross(new Vec3(0, 1, 0));
            if (right.lengthSqr() < 1.0e-8) right = Vec3.directionFromRotation(0, player.getYRot() + 90);
            var across = right.normalize();
            var skill = Skills.ZERO_DIMENSION_POINT.get();
            var owner = player.getUUID();
            if (TimedSkillEffectRuntime.get(owner, owner, skill, "cast_cooldown", player.level().getGameTime()).isPresent()) return false;
            if (!TimedSkillEffectRuntime.put(player, owner, skill, "cast_cooldown", 40, 1)) return false;
            boolean executed = false;
            try {
                executed = skill.executeActive(player, (context, cost) -> {
                    var level = player.level();
                    var origin = player.getEyePosition();
                    var range = skill.scaledRange(player, RANGE);
                    var plane = new CutPlane(origin, forward.cross(across));
                    var end = WorldBlockTargets.clip(level, player, origin,
                            origin.add(forward.scale(range)), ClipContext.Block.COLLIDER).position();
                    var target = ViewTargetScanner.findFirst(level, LivingEntity.class, origin, forward,
                            Math.min(range, origin.distanceTo(end)), ViewTargetScanner.inflatedAabbSegment(0),
                            living -> living.isAlive() && MeltdownerTargeting.canAffectNegatively(player, living));
                    if (target != null) {
                        var damage = DAMAGE * context.system().getPlayerAbilityPowerMultiplier(player.getUUID())
                                * context.system().getPlayerDamageMultiplier(player.getUUID());
                        EntityCutEffects.apply(target, plane, () -> SkillDamageUtil.apply(
                                player, target, skill, DamageTypes.SPACE_DAMAGE, damage));
                        end = origin.add(forward.scale(origin.distanceTo(target.getBoundingBox().getCenter())));
                    }
                    org.academy.internal.server.vfx.SkillVfxRuntime.emit(level,
                            new org.academy.api.common.vfx.SkillVfxState.DimensionCut(end, origin, across, 18));
                });
                return executed;
            } finally {
                if (!executed) TimedSkillEffectRuntime.consume(owner, owner, skill, "cast_cooldown", player.level().getGameTime());
            }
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
