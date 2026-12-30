package org.academy.internal.common.ability.electromaster.skills.lv2;

import org.lwjgl.glfw.GLFW;
import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.resources.R;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.server.ability.AbilityCastPresentation;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.electromaster.arc.ElectromasterArcActions;
import org.academy.internal.common.ability.electromaster.arc.ElectromasterArcTargeting;
import org.academy.internal.common.ability.electromaster.skills.lv1.ArcGenerate;
import org.academy.internal.common.ability.shared.linear.LinearAttackExecutor;
import org.academy.internal.common.ability.shared.linear.LinearAttackPayload;
import org.academy.internal.common.ability.shared.linear.LinearReflectionResolver;
import org.academy.internal.common.ability.shared.linear.LinearSegment;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.academy.internal.server.ability.ElectromasterGraphEffects;
import org.academy.internal.server.team.TeamRelations;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;

public final class ThunderLance extends Skill {
    static final float QUICK_BASE_DAMAGE = 20.0f;
    static final float QUICK_RANGE = 32.0f;
    static final float QUICK_RADIUS = 2.0f;
    static final float QUICK_CP_COST = 20.0f;

    public ThunderLance() {
        super(Builder
                .of(AbilityCategories.ELECTROMASTER.get())
                .damage()
                .level(AbilityLevel.LEVEL2)
                .energyCost(10_000)
                .cpCost(20)
                .iterationTicks(10)
                .maxStacks(10)
                .dependsOn(Skills.ARC_GENERATE)
        );
    }

    static float calculateQuickDamage(float abilityPower, float damageMultiplier) {
        if (!Float.isFinite(abilityPower) || !Float.isFinite(damageMultiplier)) return 0;
        return QUICK_BASE_DAMAGE * Math.max(0, abilityPower) * Math.max(0, damageMultiplier);
    }

    static Vec3 calculateHandPosition(Vec3 playerPosition, Vec3 look) {
        var right = look.cross(new Vec3(0, 1, 0));
        if (right.lengthSqr() <= 1.0e-8) right = new Vec3(1, 0, 0);
        else right = right.normalize();
        return playerPosition.add(right.scale(0.4)).add(0, 1.2, 0).add(look.scale(0.5));
    }

    @Override
    public void initClient() {
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        Client.CONFIG.copyLegacyKeyBinding(Client.KEY_NAME_SPEAR, Client.OLD_KEY_NAME_QUICK);
        InputSystem.addKeyBinding(Client.KEY_NAME_SPEAR, Client.CONFIG.getKeyBinding(Client.KEY_NAME_SPEAR,
                InputSystem.combo(
                        InputSystem.InputType.MOUSE,
                        InputConstants.MOUSE_BUTTON_RIGHT,
                        InputConstants.RELEASE,
                        GLFW.GLFW_MOD_ALT
                )
        ), unused -> Client.onQuickUse());
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Client {
        public static final AbilitySystemClient.SkillInfo SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AbilityCategories.ELECTROMASTER.get(),
                new AbilitySystemClient.SkillInfo(
                        Skills.THUNDER_LANCE.get(),
                        List.of(ArcGenerate.Client.SKILL_INFO),
                        R.textures.thunder_lance_icon,
                        64,
                        86
                )
        );
        public static final String KEY_NAME_SPEAR = SkillNames.THUNDER_LANCE + "_spear";
        private static final String OLD_KEY_NAME_QUICK = SkillNames.THUNDER_LANCE + "_quick";
        public static Config CONFIG = new Config();

        public static void onQuickUse() {
            if (!AbilitySystemClient.canUseSkill(Skills.THUNDER_LANCE.get())) return;
            MisakaNetworkClient.send(QuickPacket.INSTANCE);
        }

        public static class Config extends KeyBindingConfig {
            public static final class Action implements TypeHandler<Config> {
                public static final TypeHandler<Config> INSTANCE = new Action();

                private Action() {
                }

                @Override
                public ThunderLance.Client.Config getDefault() {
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
        public static void handle(StartPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            Skills.THUNDER_LANCE.get().executeActive(player, (context, unused) -> fireQuick(player, context.milestone()));
        }

        @SubscribePacket
        public static void handle(QuickPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            Skills.THUNDER_LANCE.get().executeActive(player, unused -> QUICK_CP_COST,
                    (context, unused) -> fireQuick(player, context.milestone()));
        }

        private static void fireQuick(ServerPlayer player, int milestone) {
            var level = player.serverLevel();
            var look = player.getLookAngle();
            var handPos = calculateHandPosition(player.position(), look);
            var targetPos = player.getEyePosition().add(look.scale(Skills.THUNDER_LANCE.get()
                    .scaledRange(player, milestone >= 2 ? 40.0 : QUICK_RANGE)));

            var system = AbilitySystemServer.getSystem(player);
            var source = SkillDamageSource.of(player, Skills.THUNDER_LANCE.get());
            var damage = calculateQuickDamage(
                    system.getPlayerAbilityPowerMultiplier(player.getUUID()),
                    system.getPlayerDamageMultiplier(player.getUUID())
            );
            var payload = LinearAttackPayload.builder(
                            player,
                            Skills.THUNDER_LANCE.get(),
                            source,
                            milestone >= 2 ? QUICK_RADIUS * 1.2f : QUICK_RADIUS
                    )
                    .damage(unused -> damage)
                    .targetFilter(ElectromasterArcTargeting::canDamageAlongArc)
                    .build();
            var resolved = LinearReflectionResolver.resolve(
                    level,
                    new LinearSegment(handPos, targetPos),
                    payload
            );

            ElectromasterGraphEffects.spawnBolt(level, resolved.outbound().start(), resolved.outbound().end(),
                    ElectromasterGraphEffects.BoltStyle.LANCE);
            resolved.returnSegment().ifPresent(segment -> ElectromasterGraphEffects.spawnBolt(
                    level, segment.start(), segment.end(), ElectromasterGraphEffects.BoltStyle.LANCE));
            SkillSounds.THUNDER_LANCE_BOLT.play(level, handPos);

            var result = LinearAttackExecutor.execute(level, resolved, payload);
            if (milestone >= 3) branchDoubleHit(player, level, result, source, damage);
            AbilityCastPresentation.triggerPose(player, SkillCastPoseId.ELECTRO_SPEAR_THRUST, 10);
        }

        private static void branchDoubleHit(ServerPlayer player, ServerLevel level,
                                            LinearAttackExecutor.ExecutionResult result,
                                            SkillDamageSource source, float damage) {
            var hits = new LinkedHashSet<Entity>();
            hits.addAll(result.outboundHits());
            hits.addAll(result.returnHits());
            var origin = hits.stream().filter(LivingEntity.class::isInstance)
                    .map(LivingEntity.class::cast).findFirst().orElse(null);
            if (origin == null) return;
            var chainRadius = Skills.THUNDER_LANCE.get().scaledRange(player, 6.0f);
            level.getEntitiesOfClass(LivingEntity.class,
                            origin.getBoundingBox().inflate(chainRadius), candidate -> candidate != player
                                    && !hits.contains(candidate) && candidate.isAlive()
                                    && !TeamRelations.areAllied(player, candidate)
                                    && !PvpSetting.shouldPrevent(player, candidate))
                    .stream().min(Comparator.comparingDouble(origin::distanceToSqr))
                    .ifPresent(target -> {
                            if (ElectromasterArcActions.strikeChain(level, player, source, origin, target, damage * 0.4f)) {
                                SkillSounds.THUNDER_LANCE_BRANCH.play(target);
                            }
                        });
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
            return PacketTypes.THUNDER_LANCE_START.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class QuickPacket extends Packet<ServerGamePacketListenerImpl, QuickPacket> {
        public static final QuickPacket INSTANCE = new QuickPacket();
        public static final StreamCodec<ByteBuf, QuickPacket> CODEC = StreamCodec.unit(INSTANCE);

        private QuickPacket() {
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, QuickPacket> getPacketType() {
            return PacketTypes.THUNDER_LANCE_QUICK.get();
        }
    }
}
