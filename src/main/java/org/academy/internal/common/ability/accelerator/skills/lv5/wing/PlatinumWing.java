package org.academy.internal.common.ability.accelerator.skills.lv5.wing;

import io.netty.buffer.ByteBuf;
import org.academy.api.common.ability.WingControlIntent;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.server.ability.AbilityCastPresentation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.sounds.SoundSource;
import org.academy.internal.common.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.academy.AcademyCraft;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.config.WingFlightConfig;
import org.academy.internal.client.ability.WingFlightClient;
import org.academy.internal.common.ability.accelerator.flight.WingFlightRuntime;
import org.academy.api.client.hud.ability.ToggleStatusHud;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.resources.R;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.DevCondition;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.damage.DamageComposition;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.entity.EntityExecutionService;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.client.render.vfx.PlatinumExecutionVfxClient;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv4.StormWing;
import org.academy.internal.common.ability.aeromanip.targeting.AeromanipTargeting;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.world.damagesource.CtaFriendlyFireWhitelist;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;
import org.slf4j.Logger;

import java.util.List;
import java.util.UUID;

import static org.lwjgl.glfw.GLFW.*;

public final class PlatinumWing extends Skill {
    private static final Logger LOGGER = AcademyCraft.getLogger();
    private static final double EXECUTION_REACH = 128.0;

    public PlatinumWing() {
        super(Builder.of(AbilityCategories.ACCELERATOR.get())
                .damage()
                .level(AbilityLevel.LEVEL5)
                .energyCost(100_000)
                .passive()
                .initiallyDisabled()
                .hidden()
                .maintenanceCost(160)
                .iterationTicks(10)
                .maxStacks(NO_STACK_LIMIT)
                .dependsOn(Skills.WHITE_WING)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL5))
                .devCondition(new DevCondition.DependencyCondition("White Wing", "academy:white_wing")));
    }

    @Override
    public void initClient() {
        AdvancedWingSweepPacket.initClient();
        PlatinumExecutionVfxClient.register();
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        Client.CONFIG.register(this);
        InputSystem.addKeyBinding(Client.KEY_NAME_TOGGLE, Client.CONFIG.getKeyBinding(
                Client.KEY_NAME_TOGGLE,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, GLFW_KEY_U, GLFW_RELEASE, GLFW_MOD_ALT)
        ), _ -> Client.toggle());
        ToggleStatusHud.Companion.registerStateProvider(Skills.PLATINUM_WING.get(), () -> {
            var player = Minecraft.getInstance().player;
            return player != null && player.getData(AttachmentTypes.ACTIVATED_PLATINUM_WING.get());
        });
        MisakaNetworkClient.NETWORK_MANAGER.register(Client.class);
        NeoForge.EVENT_BUS.register(Client.class);
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Client {
        public static final AbilitySystemClient.SkillInfo SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AbilityCategories.ACCELERATOR.get(),
                new AbilitySystemClient.SkillInfo(
                        Skills.PLATINUM_WING.get(),
                        List.of(WhiteWing.Client.SKILL_INFO),
                        R.textures.platinum_wing_icon,
                        205, 20
                )
        );
        public static final String KEY_NAME_TOGGLE = SkillNames.PLATINUM_WING + "_toggle";
        public static Config CONFIG = new Config();
        private static final WingControlIntent.Sender CONTROL_SENDER = new WingControlIntent.Sender();

        private Client() {
        }

        @SubscribeEvent
        public static void tick(ClientTickEvent.Post event) {
            var mc = Minecraft.getInstance();
            var player = mc.player;
            if (player == null || !player.getData(AttachmentTypes.ACTIVATED_PLATINUM_WING.get()) || mc.isPaused()) {
                CONTROL_SENDER.reset();
                return;
            }
            var input = WingFlightClient.readControl();
            input = new WingControlIntent(input.buttons(), input.yaw(), input.pitch(), CONFIG.getRemainingMomentum());
            if (CONTROL_SENDER.shouldSend(input, System.nanoTime())) MisakaNetworkClient.send(new ControlPacket(input));
        }

        @SubscribePacket
        public static void handleExecutionVisual(ExecutionVisualPacket packet) {
            PlatinumExecutionVfxClient.enqueue(
                    packet.executionId,
                    packet.entityId,
                    packet.x,
                    packet.y,
                    packet.z,
                    packet.yRot,
                    packet.width,
                    packet.height,
                    packet.durationTicks
            );
        }

        private static void toggle() {
            if (!AbilitySystemClient.beginToggleRequest(Skills.PLATINUM_WING.get())) return;
            MisakaNetworkClient.send(TogglePacket.INSTANCE);
        }

        public static class Config extends WingFlightConfig {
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
        public static void handleToggle(TogglePacket packet) {
            var player = packet.getPacketListener().getPlayer();
            var skill = Skills.PLATINUM_WING.get();
            if (!skill.isEnabled(player)) {
                if (!skill.enableReplacingMaintenance(player, List.of(
                        Skills.STORM_WING.get(), Skills.BLACK_WING.get(), Skills.WHITE_WING.get()))) return;
                StormWing.Server.forceDeactivate(player);
                BlackWing.Server.forceDeactivate(player);
                WhiteWing.Server.forceDeactivate(player);
                WingFlightSupport.playDeploySound(player);
                AbilityCastPresentation.triggerPose(player, SkillCastPoseId.VECTOR_WING_SURGE, 13);
            } else skill.toggle(player);
            WingFlightSupport.sync(player, AttachmentTypes.ACTIVATED_PLATINUM_WING.get(),
                    skill.isEnabled(player));
        }

        @SubscribePacket
        public static void handleControl(ControlPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            if (isActive(player)) WingFlightRuntime.accept(player, Skills.PLATINUM_WING.get(), packet.input);
        }

        public static boolean isActive(ServerPlayer player) {
            return Skills.PLATINUM_WING.get().isEnabled(player)
                    && player.getData(AttachmentTypes.ACTIVATED_PLATINUM_WING.get());
        }

        public static void forceDeactivate(ServerPlayer player) {
            if (player == null) return;
            WingFlightSupport.forceDeactivateSkill(player, Skills.PLATINUM_WING.get());
            WingFlightRuntime.clear(player, Skills.PLATINUM_WING.get());
            WingFlightSupport.sync(player, AttachmentTypes.ACTIVATED_PLATINUM_WING.get(), false);
        }

        public static void onLeftClickSwing(ServerPlayer player) {
            if (!isActive(player)) return;
            if (!WingFlightSupport.trySweepCost(player, Skills.PLATINUM_WING.get())) return;
            try {
                WingFlightSupport.broadcastSweep(player, AdvancedWingSweepPacket.WingKind.PLATINUM);
                if (player.isShiftKeyDown()) executeCrosshairTarget(player);
                else {
                    WingFlightSupport.fanAttack(player, Skills.PLATINUM_WING.get());
                    AbilityCastPresentation.triggerPose(player, SkillCastPoseId.DARKMATTER_SLASH_SWEEP, 8);
                }
            } catch (Throwable throwable) {
                LOGGER.error(
                        "[PlatinumWing] execution attack failed for {}",
                        player.getName().getString(),
                        throwable
                );
            }
        }

        private static void executeCrosshairTarget(ServerPlayer player) {
            var target = pickTarget(player);
            if (!(target instanceof LivingEntity living)
                    || target instanceof Player
                    || CtaFriendlyFireWhitelist.shouldProtect(player, living)) {
                return;
            }
            var level = player.level();
            var skill = Skills.PLATINUM_WING.get();
            if (skill.hasProficiencyMilestone(player, 3)
                    && AeromanipTargeting.isBoss(target)) {
                var trueMaxHealth = EntityControlApi.getTrueMaxHealth(living);
                if (!Float.isFinite(trueMaxHealth) || trueMaxHealth <= 0.0f) {
                    trueMaxHealth = living.getMaxHealth();
                }
                var damage = trueMaxHealth * 0.15f
                        * AbilitySystemServer.getSystem(player)
                        .getPlayerDamageMultiplier(player.getUUID());
                var bossSource = SkillDamageSource.of(player, skill, DamageTypes.VEC);
                // Declare the max-health portion so the pipeline's plain damage multiplier skips it.
                var applied = DamageComposition.withMaximumHealthPart(
                        living, bossSource, damage,
                        () -> SkillDamageUtil.applyVerifiedTrueHealth(living, bossSource, damage));
                if (applied) {
                    level.playSound(null, target, SoundEvents.WING_SLASH.get(), SoundSource.PLAYERS, 1.15f, 0.65f);
                    AbilityCastPresentation.triggerPose(player, SkillCastPoseId.DARKMATTER_SLASH_SWEEP, 8);
                }
                return;
            }
            var execution = EntityExecutionService.authorize(player, living,
                    SkillDamageSource.of(player, skill, DamageTypes.CTA), skill.getKey(), 20,
                    () -> isActive(player) && player.distanceToSqr(living)
                            <= Math.pow(skill.scaledRange(player, EXECUTION_REACH), 2));
            if (execution != null) {
                level.playSound(null, target, SoundEvents.WING_SLASH.get(), SoundSource.PLAYERS, 1.15f, 0.65f);
                AbilityCastPresentation.triggerPose(player, SkillCastPoseId.DARKMATTER_SLASH_SWEEP, 8);
            }
        }

        private static Entity pickTarget(ServerPlayer player) {
            var reach = Skills.PLATINUM_WING.get().scaledRange(player, EXECUTION_REACH);
            var start = player.getEyePosition();
            var end = start.add(player.getLookAngle().scale(reach));
            var search = player.getBoundingBox().expandTowards(player.getLookAngle().scale(reach)).inflate(1.0);
            var hit = ProjectileUtil.getEntityHitResult(
                    player.level(), player, start, end, search,
                    entity -> entity != player && entity.isAlive() && entity.isPickable(),
                    0.3f
            );
            return hit == null ? null : hit.getEntity();
        }

        private static void tick(ServerPlayer player) {
            WingFlightSupport.tick(player, Skills.PLATINUM_WING.get(),
                    AttachmentTypes.ACTIVATED_PLATINUM_WING.get());
        }

    }

    @EventBusSubscriber(modid = AcademyCraft.MOD_ID)
    public static final class Events {
        private Events() {
        }

        @SubscribeEvent
        public static void onPlayerTick(PlayerTickEvent.Post event) {
            if (event.getEntity() instanceof ServerPlayer player) Server.tick(player);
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
            return PacketTypes.PLATINUM_WING_TOGGLE.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class ControlPacket extends Packet<ServerGamePacketListenerImpl, ControlPacket> {
        public static final StreamCodec<ByteBuf, ControlPacket> CODEC = StreamCodec.of(
                (buf, packet) -> WingControlIntent.CODEC.encode(buf, packet.input),
                buf -> new ControlPacket(WingControlIntent.CODEC.decode(buf)));
        private final WingControlIntent input;

        public ControlPacket(WingControlIntent input) {
            this.input = input;
        }
        @Override
        public PacketType<ServerGamePacketListenerImpl, ControlPacket> getPacketType() {
            return PacketTypes.PLATINUM_WING_CONTROL.get();
        }
    }

    @PacketTarget(ThreadType.CLIENT)
    public static final class ExecutionVisualPacket extends Packet<ClientPacketListener, ExecutionVisualPacket> {
        public static final StreamCodec<ByteBuf, ExecutionVisualPacket> CODEC = StreamCodec.of(
                (buf, packet) -> {
                    buf.writeLong(packet.executionId.getMostSignificantBits());
                    buf.writeLong(packet.executionId.getLeastSignificantBits());
                    ByteBufCodecs.VAR_INT.encode(buf, packet.entityId);
                    buf.writeDouble(packet.x);
                    buf.writeDouble(packet.y);
                    buf.writeDouble(packet.z);
                    ByteBufCodecs.FLOAT.encode(buf, packet.yRot);
                    ByteBufCodecs.FLOAT.encode(buf, packet.width);
                    ByteBufCodecs.FLOAT.encode(buf, packet.height);
                    ByteBufCodecs.VAR_INT.encode(buf, packet.durationTicks);
                },
                buf -> new ExecutionVisualPacket(
                        new UUID(buf.readLong(), buf.readLong()),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        buf.readDouble(),
                        buf.readDouble(),
                        buf.readDouble(),
                        ByteBufCodecs.FLOAT.decode(buf),
                        ByteBufCodecs.FLOAT.decode(buf),
                        ByteBufCodecs.FLOAT.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf)
                )
        );
        private final UUID executionId;
        private final int entityId;
        private final double x;
        private final double y;
        private final double z;
        private final float yRot;
        private final float width;
        private final float height;
        private final int durationTicks;

        public ExecutionVisualPacket(UUID executionId, int entityId, double x, double y, double z,
                                     float yRot, float width, float height, int durationTicks) {
            this.executionId = executionId;
            this.entityId = entityId;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yRot = yRot;
            this.width = width;
            this.height = height;
            this.durationTicks = durationTicks;
        }

        @Override
        public PacketType<ClientPacketListener, ExecutionVisualPacket> getPacketType() {
            return PacketTypes.PLATINUM_WING_EXECUTION_VISUAL.get();
        }
    }
}
