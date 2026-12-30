package org.academy.internal.common.ability.accelerator.skills.lv5.wing;

import io.netty.buffer.ByteBuf;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.WingControlIntent;
import net.minecraft.client.Minecraft;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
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
import org.academy.api.common.ability.event.AbilityOverloadEvent;
import org.academy.api.common.data.AbilityData;
import org.academy.api.server.util.ServerPlayerUtil;
import org.academy.internal.client.ability.WingFlightClient;
import org.academy.internal.client.render.vfx.WhiteWingVfxClient;
import org.academy.internal.common.ability.accelerator.flight.WingFlightRuntime;
import org.academy.api.client.hud.ability.ToggleStatusHud;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.resources.R;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.DevCondition;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv4.StormWing;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.world.damagesource.CategoryDamageRuntime;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.List;
import java.util.function.Predicate;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.ability.WhiteWingAction;
import org.academy.api.server.ability.*;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import static org.lwjgl.glfw.GLFW.*;

public final class WhiteWing extends Skill {
    public WhiteWing() {
        super(Builder.of(AbilityCategories.ACCELERATOR.get())
                .damage()
                .level(AbilityLevel.LEVEL5)
                .energyCost(100_000)
                .passive()
                .initiallyDisabled()
                .maintenanceCost(80)
                .iterationTicks(10)
                .maxStacks(NO_STACK_LIMIT)
                .dependsOn(Skills.BLACK_WING)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL5))
                .devCondition(new DevCondition.DependencyCondition("Black Wing", "academy:black_wing")));
    }

    @Override
    public void initClient() {
        AdvancedWingSweepPacket.initClient();
        AdvancedWingTransitionPacket.initClient();
        WhiteWingStatePacket.initClient();
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        Client.CONFIG.register(this);
        InputSystem.addKeyBinding(Client.KEY_NAME_TOGGLE, Client.CONFIG.getKeyBinding(
                Client.KEY_NAME_TOGGLE,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, GLFW_KEY_B, GLFW_RELEASE, GLFW_MOD_SHIFT)
        ), _ -> Client.toggle());
        InputSystem.addKeyBinding(Client.KEY_NAME_DASH, Client.CONFIG.getKeyBinding(Client.KEY_NAME_DASH,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, GLFW_KEY_V, GLFW_PRESS, GLFW_MOD_SHIFT)),
                _ -> Client.action(WhiteWingAction.DASH));
        InputSystem.addKeyBinding(Client.KEY_NAME_GUARD, Client.CONFIG.getKeyBinding(Client.KEY_NAME_GUARD,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, GLFW_KEY_G, GLFW_PRESS, GLFW_MOD_SHIFT)),
                _ -> Client.action(WhiteWingAction.GUARD));
        ToggleStatusHud.Companion.registerStateProvider(Skills.WHITE_WING.get(), () -> {
            var player = Minecraft.getInstance().player;
            return player != null && player.getData(AttachmentTypes.ACTIVATED_WHITE_WING.get());
        });
        NeoForge.EVENT_BUS.register(Client.class);
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
        EntityAbilityService.register(new AbilitySkillExecutor() {
            public Skill skill() { return Skills.WHITE_WING.get(); }
            public int minimumLevel() { return 5; }
            public int cooldownTicks() { return 0; }
            public double range() { return 12; }
            public boolean requiresTarget() { return false; }
            public boolean permanent() { return true; }
            public AbilityExecutionHandle start(AbilityActorContext actor, AbilityCastRequest request,
                    Predicate<LivingEntity> permitted) {
                WhiteWingActionsRuntime.activate(actor.subject());
                return new AbilityExecutionHandle() {
                    public boolean tick() {
                        if (!WhiteWingActionsRuntime.active(actor.subject())) return false;
                        WhiteWingActionsRuntime.tick(actor.subject());
                        actor.subject().resetFallDistance();
                        return true;
                    }
                    public void stop() { WhiteWingActionsRuntime.stop(actor.subject()); }
                };
            }
            public AbilityCastResult tryAction(AbilityActorContext actor, Identifier id,
                    AbilityCastRequest request, Predicate<LivingEntity> permitted) {
                var action = WhiteWingAction.fromId(id);
                if (action == null) return AbilityCastResult.UNSUPPORTED;
                var result = WhiteWingActionsRuntime.check(actor, action, request.target(), 1);
                if (result != AbilityCastResult.ACCEPTED) return result;
                return WhiteWingActionsRuntime.tryAction(actor, action, request.target(), permitted, 1) != null
                        ? AbilityCastResult.ACCEPTED : AbilityCastResult.INSUFFICIENT_CP;
            }
        });
    }

    public static final class Client {
        public static final AbilitySystemClient.SkillInfo SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AbilityCategories.ACCELERATOR.get(),
                new AbilitySystemClient.SkillInfo(
                        Skills.WHITE_WING.get(),
                        List.of(BlackWing.Client.SKILL_INFO),
                        R.textures.white_wing_icon,
                        180, 20
                )
        );
        public static final String KEY_NAME_TOGGLE = SkillNames.WHITE_WING + "_toggle";
        public static final String KEY_NAME_DASH = SkillNames.WHITE_WING + "_dash";
        public static final String KEY_NAME_GUARD = SkillNames.WHITE_WING + "_guard";
        public static Config CONFIG = new Config();
        private static final WingControlIntent.Sender CONTROL_SENDER = new WingControlIntent.Sender();
        private static long controlSequence;

        private Client() {
        }

        @SubscribeEvent
        public static void tick(ClientTickEvent.Post ignored) {
            var mc = Minecraft.getInstance();
            var player = mc.player;
            if (player == null || !player.getData(AttachmentTypes.ACTIVATED_WHITE_WING.get()) || mc.isPaused()) {
                CONTROL_SENDER.reset();
                return;
            }
            var input = WingFlightClient.readControl();
            input = new WingControlIntent(input.buttons(), input.yaw(), input.pitch(), CONFIG.getRemainingMomentum());
            if (CONTROL_SENDER.shouldSend(input, System.nanoTime())) MisakaNetworkClient.send(new ControlPacket(input,
                    WhiteWingVfxClient.epoch(player.getId()), ++controlSequence));
        }

        private static void action(WhiteWingAction action) {
            var player = Minecraft.getInstance().player;
            if (player != null && player.getData(AttachmentTypes.ACTIVATED_WHITE_WING.get()))
                MisakaNetworkClient.send(new ActionPacket(action,
                        WhiteWingVfxClient.epoch(player.getId())));
        }

        private static void toggle() {
            if (!AbilitySystemClient.beginToggleRequest(Skills.WHITE_WING.get())) return;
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
            var skill = Skills.WHITE_WING.get();
            var enabling = !skill.isEnabled(player);
            var upgradingFromBlack = enabling
                    && player.getData(AttachmentTypes.ACTIVATED_BLACK_WING.get());
            // Exchange only the old forms' maintenance; independently paid attacks keep their receipts.
            if (enabling) skill.enableReplacingMaintenance(player,
                    List.of(Skills.STORM_WING.get(), Skills.BLACK_WING.get(), Skills.PLATINUM_WING.get()));
            else skill.toggle(player);
            if (enabling && skill.isEnabled(player)) {
                StormWing.Server.forceDeactivate(player);
                BlackWing.Server.forceDeactivate(player);
                PlatinumWing.Server.forceDeactivate(player);
                AbilityCastPresentation.triggerPose(player, SkillCastPoseId.VECTOR_WING_SURGE, 13);
            }
            WingFlightSupport.sync(player, AttachmentTypes.ACTIVATED_WHITE_WING.get(),
                    skill.isEnabled(player));
            if (skill.isEnabled(player)) WhiteWingActionsRuntime.activate(player);
            else WhiteWingActionsRuntime.stop(player);
            if (upgradingFromBlack && skill.isEnabled(player)) {
                WingFlightSupport.broadcastBlackToWhiteTransition(player);
            }
        }

        @SubscribePacket
        public static void handleAction(ActionPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            if (!isActive(player) || packet.epoch != WhiteWingActionsRuntime.epoch(player)) return;
            WhiteWingActionsRuntime.tryAction(player, packet.action, null, 1);
        }

        @SubscribePacket
        public static void handleControl(ControlPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            if (isActive(player)) WhiteWingActionsRuntime.control(player, packet.epoch, packet.sequence, packet.input);
        }

        public static boolean isActive(ServerPlayer player) {
            return Skills.WHITE_WING.get().isEnabled(player)
                    && player.getData(AttachmentTypes.ACTIVATED_WHITE_WING.get());
        }

        public static void forceDeactivate(@Nullable ServerPlayer player) {
            if (player == null) return;
            WingFlightSupport.forceDeactivateSkill(player, Skills.WHITE_WING.get());
            WingFlightRuntime.clear(player, Skills.WHITE_WING.get());
            WingFlightSupport.sync(player, AttachmentTypes.ACTIVATED_WHITE_WING.get(), false);
            WhiteWingActionsRuntime.stop(player);
        }

        private static void suspend(ServerPlayer player) {
            WhiteWingActionsRuntime.close(player);
            WingFlightRuntime.clear(player, Skills.WHITE_WING.get());
            WingFlightSupport.sync(player, AttachmentTypes.ACTIVATED_WHITE_WING.get(), false);
            AbilitySystemServer.getSystem(player).releaseMaintenanceOccupation(
                    player.getUUID(), Skills.WHITE_WING.get().getKeyString());
        }

        public static void onLeftClickSwing(ServerPlayer player) {
            if (!isActive(player)) return;
            WhiteWingActionsRuntime.tryAction(player, WhiteWingAction.SWEEP, null, 1);
        }

        private static void tick(ServerPlayer player) {
            if (player.hasDisconnected()) { suspend(player); return; }
            WhiteWingActionsRuntime.tickGuard(player);
            var skill = Skills.WHITE_WING.get();
            boolean active = skill.isEnabled(player) && player.isAlive() && !player.hasDisconnected()
                    && !player.isSpectator() && !player.isPassenger()
                    && AbilitySystemServer.getSystem(player).getPlayerStatus(player.getUUID())
                    != AbilityData.Status.OVERLOAD
                    && CategoryDamageRuntime.electricalInterruptionTicks(player) == 0
                    && AbilitySystemServer.getSystem(player)
                    .ensurePermanentOccupation(player.getUUID(), skill.getMaintenanceCost(player), skill);
            if (!active) { forceDeactivate(player); return; }
            WingFlightSupport.sync(player, AttachmentTypes.ACTIVATED_WHITE_WING.get(), true);
            WhiteWingActionsRuntime.tick(player);
        }
    }

    @EventBusSubscriber(modid = AcademyCraft.MOD_ID)
    public static final class Events {
        private Events() {
        }

        @SubscribeEvent public static void onTracking(PlayerEvent.StartTracking event) {
            if (event.getEntity() instanceof ServerPlayer observer && event.getTarget() instanceof LivingEntity subject)
                WhiteWingActionsRuntime.sendSnapshot(observer, subject);
        }
        @SubscribeEvent public static void onLeave(EntityLeaveLevelEvent event) {
            if (!event.getLevel().isClientSide() && event.getEntity() instanceof LivingEntity subject)
                WhiteWingActionsRuntime.close(subject);
        }
        @SubscribeEvent public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) Server.suspend(player);
        }
        @SubscribeEvent public static void onOverload(AbilityOverloadEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) {
                WhiteWingActionsRuntime.close(player);
                Server.forceDeactivate(player);
            }
        }
        @SubscribeEvent public static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) {
                Server.suspend(player);
                Server.tick(player);
            }
        }
        @SubscribeEvent public static void onStop(ServerStoppedEvent ignored) { WhiteWingActionsRuntime.clear(); }

        @SubscribeEvent
        public static void onPlayerTick(PlayerTickEvent.Post event) {
            if (event.getEntity() instanceof ServerPlayer player && ServerPlayerUtil.isOnline(player)) {
                Server.tick(player);
            }
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class ActionPacket extends Packet<ServerGamePacketListenerImpl, ActionPacket> {
        public static final StreamCodec<ByteBuf, ActionPacket> CODEC = StreamCodec.of(
                (buf, packet) -> { buf.writeByte(packet.action.ordinal()); buf.writeLong(packet.epoch); }, buf -> {
                    int id = buf.readUnsignedByte();
                    if (id >= WhiteWingAction.values().length) throw new IllegalArgumentException("Unknown white-wing action");
                    return new ActionPacket(WhiteWingAction.values()[id], buf.readLong());
                });
        final WhiteWingAction action;
        final long epoch;
        public ActionPacket(WhiteWingAction action, long epoch) { this.action = action; this.epoch = epoch; }
        public PacketType<ServerGamePacketListenerImpl, ActionPacket> getPacketType() { return PacketTypes.WHITE_WING_ACTION.get(); }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class TogglePacket extends Packet<ServerGamePacketListenerImpl, TogglePacket> {
        public static final TogglePacket INSTANCE = new TogglePacket();
        public static final StreamCodec<ByteBuf, TogglePacket> CODEC = StreamCodec.unit(INSTANCE);

        private TogglePacket() {
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, TogglePacket> getPacketType() {
            return PacketTypes.WHITE_WING_TOGGLE.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class ControlPacket extends Packet<ServerGamePacketListenerImpl, ControlPacket> {
        public static final StreamCodec<ByteBuf, ControlPacket> CODEC = StreamCodec.of(
                (buf, packet) -> { WingControlIntent.CODEC.encode(buf, packet.input); buf.writeLong(packet.epoch); buf.writeLong(packet.sequence); },
                buf -> new ControlPacket(WingControlIntent.CODEC.decode(buf), buf.readLong(), buf.readLong()));
        private final WingControlIntent input;
        private final long epoch, sequence;

        public ControlPacket(WingControlIntent input, long epoch, long sequence) {
            this.input = input;
            this.epoch = epoch;
            this.sequence = sequence;
        }
        @Override
        public PacketType<ServerGamePacketListenerImpl, ControlPacket> getPacketType() {
            return PacketTypes.WHITE_WING_CONTROL.get();
        }
    }
}
