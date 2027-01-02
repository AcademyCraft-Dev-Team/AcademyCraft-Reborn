package org.academy.internal.common.ability.accelerator.skills.lv5.wing;

import org.misaka.api.server.network.ServerReceiveContext;
import org.misaka.api.common.network.packet.Serverbound;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.academy.api.server.ability.WorldBlockTargets;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.server.ability.AbilityCastPresentation;
import org.academy.api.common.ability.VortexAttackPattern;
import org.academy.api.common.ability.WingControlIntent;
import org.academy.api.common.ability.VortexAttackTargets;
import org.academy.api.common.ability.VortexAttackSequence;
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
import org.academy.api.server.util.ServerPlayerUtil;
import org.academy.internal.client.ability.WingFlightClient;
import org.academy.internal.common.ability.accelerator.flight.WingFlightRuntime;
import org.academy.api.client.hud.ability.ToggleStatusHud;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.resources.R;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.DevCondition;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.client.render.vfx.WingVfx;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv4.StormWing;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.sounds.SkillSounds;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;

import static org.lwjgl.glfw.GLFW.*;

public final class BlackWing extends Skill {
    public BlackWing() {
        super(Builder.of(AbilityCategories.ACCELERATOR.get())
                .damage()
                .level(AbilityLevel.LEVEL5)
                .energyCost(100_000)
                .passive()
                .initiallyDisabled()
                .maintenanceCost(60)
                .iterationTicks(10)
                .maxStacks(NO_STACK_LIMIT)
                .dependsOn(Skills.STORM_WING)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL5))
                .devCondition(new DevCondition.DependencyCondition("Storm Wing", "academy:storm_wing")));
    }

    @Override
    public void initClient() {
        AdvancedWingSweepPacket.initClient();
        BlackWingAttackPacket.initClient();
        BlackWingStatePacket.initClient();
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        Client.CONFIG.register(this);
        InputSystem.addKeyBinding(Client.KEY_NAME_TOGGLE, Client.CONFIG.getKeyBinding(
                Client.KEY_NAME_TOGGLE,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, GLFW_KEY_B, GLFW_RELEASE, GLFW_MOD_ALT)
        ), _ -> Client.toggle());
        ToggleStatusHud.Companion.registerStateProvider(Skills.BLACK_WING.get(), () -> {
            var player = Minecraft.getInstance().player;
            return player != null && player.getData(AttachmentTypes.ACTIVATED_BLACK_WING.get());
        });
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
                        Skills.BLACK_WING.get(),
                        List.of(StormWing.Client.SKILL_INFO),
                        R.textures.black_wing_icon,
                        155, 20
                )
        );
        public static final String KEY_NAME_TOGGLE = SkillNames.BLACK_WING + "_toggle";
        public static Config CONFIG = new Config();
        private static final WingControlIntent.Sender CONTROL_SENDER = new WingControlIntent.Sender();
        private static long controlEpoch = -1, controlSequence;
        private static @Nullable ClientLevel controlLevel;

        private Client() {
        }

        @SubscribeEvent
        public static void tick(ClientTickEvent.Post ignored) {
            var player = Minecraft.getInstance().player;
            long epoch = player == null ? -1 : WingVfx.blackActivationEpoch(player.getId());
            if (Minecraft.getInstance().isPaused()) {
                // Pausing keeps the server activation and sequence alive; do not restart at sequence zero.
                CONTROL_SENDER.reset();
                return;
            }
            if (player == null || !player.getData(AttachmentTypes.ACTIVATED_BLACK_WING.get()) || epoch < 0) {
                CONTROL_SENDER.reset(); controlEpoch = -1; controlLevel = null; return;
            }
            if (controlEpoch != epoch || controlLevel != Minecraft.getInstance().level) {
                CONTROL_SENDER.reset(); controlEpoch = epoch; controlSequence = 0;
                controlLevel = Minecraft.getInstance().level;
            }
            var input = WingFlightClient.readControl();
            input = new WingControlIntent(input.buttons(), input.yaw(), input.pitch(), CONFIG.getRemainingMomentum());
            if (CONTROL_SENDER.shouldSend(input, System.nanoTime()))
                MisakaNetworkClient.send(new ControlPacket(epoch, ++controlSequence, input));
        }

        private static void toggle() {
            if (!AbilitySystemClient.beginToggleRequest(Skills.BLACK_WING.get())) return;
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
        private static final Map<ServerPlayer, AttackSession> ATTACK_SESSIONS = new WeakHashMap<>();
        private static final Map<ServerPlayer, Set<ServerPlayer>> OBSERVERS = new WeakHashMap<>();
        private static long nextEpoch;

        private static final class AttackSession {
            final long epoch = ++nextEpoch;
            final VortexAttackSequence attacks = new VortexAttackSequence();
            final ServerLevel level;
            long sequence;
            final WingControlIntent.Mailbox controls = new WingControlIntent.Mailbox();
            @Nullable BlackWingAttackPacket lastAttack;
            AttackSession(ServerPlayer player) { level = player.level(); }
        }

        private static void sendObservers(ServerPlayer player, Consumer<ServerPlayer> send) {
            send.accept(player);
            var observers = OBSERVERS.get(player);
            if (observers == null) return;
            for (var observer : observers) {
                if (observer != player && !observer.hasDisconnected() && observer.level() == player.level()
                        && observer.distanceToSqr(player) <= 128.0 * 128.0) send.accept(observer);
            }
        }

        private static @Nullable AttackSession refreshSession(ServerPlayer player) {
            var session = ATTACK_SESSIONS.get(player);
            boolean active = isActive(player) && player.isAlive() && !player.hasDisconnected();
            if (session != null && (!active || session.level != player.level())) {
                var ended = new BlackWingStatePacket(player.getId(), session.epoch, session.sequence, false);
                sendObservers(player, observer -> MisakaNetworkServer.send(observer, ended));
                ATTACK_SESSIONS.remove(player);
                session = null;
            }
            if (active && session == null) {
                session = new AttackSession(player);
                ATTACK_SESSIONS.put(player, session);
                var started = new BlackWingStatePacket(player.getId(), session.epoch, 0, true);
                sendObservers(player, observer -> MisakaNetworkServer.send(observer, started));
            }
            return session;
        }

        private static void startTracking(ServerPlayer observer, ServerPlayer target) {
            OBSERVERS.computeIfAbsent(target, _ -> Collections.newSetFromMap(new WeakHashMap<>())).add(observer);
            var session = refreshSession(target);
            if (session == null) return;
            var last = session.lastAttack;
            float progress = last == null ? 1f : last.pattern().progress(last.startTick(), target.level().getGameTime(), 0f);
            boolean snapshot = progress >= 0f && progress < 1f;
            MisakaNetworkServer.send(observer, new BlackWingStatePacket(target.getId(), session.epoch,
                    snapshot ? session.sequence - 1 : session.sequence, true));
            if (snapshot) MisakaNetworkServer.send(observer, new BlackWingAttackPacket(target.getId(), last.pattern(),
                    last.startTick(), last.targets(), session.epoch, session.sequence, progress));
        }

        private static void stopTracking(ServerPlayer observer, ServerPlayer target) {
            var observers = OBSERVERS.get(target);
            if (observers != null) observers.remove(observer);
            // Entity removal also clears the client state. Do not cancel the epoch: it may be tracked again.
        }

        private static void disconnected(ServerPlayer player) {
            ATTACK_SESSIONS.remove(player);
            OBSERVERS.remove(player);
            OBSERVERS.values().forEach(observers -> observers.remove(player));
        }

        private Server() {
        }

        @SubscribePacket
        public static void handleToggle(TogglePacket packet, ServerReceiveContext received) {
            var player = received.player();
            if (WingSurvivalRuntime.isBerserk(player)) return;
            var skill = Skills.BLACK_WING.get();
            if (!skill.isEnabled(player)) {
                if (!skill.enableReplacingMaintenance(player, List.of(
                        Skills.STORM_WING.get(), Skills.WHITE_WING.get(), Skills.PLATINUM_WING.get()))) return;
                StormWing.Server.forceDeactivate(player);
                WhiteWing.Server.forceDeactivate(player);
                PlatinumWing.Server.forceDeactivate(player);
                SkillSounds.BLACK_WING_OPEN.play(player);
                AbilityCastPresentation.triggerPose(player, SkillCastPoseId.VECTOR_WING_SURGE, 13);
            } else skill.toggle(player);
            WingFlightSupport.sync(player, AttachmentTypes.ACTIVATED_BLACK_WING.get(),
                    skill.isEnabled(player));
            refreshSession(player);
        }

        @SubscribePacket
        public static void handleControl(ControlPacket packet, ServerReceiveContext received) {
            var player = received.player();
            if (!isActive(player) || WingSurvivalRuntime.isBerserk(player)) return;
            var session = refreshSession(player);
            if (session == null || session.epoch != packet.epoch) return;
            if (session.controls.accept(packet.sequence, packet.input, System.nanoTime())) {
                WingFlightRuntime.accept(player, Skills.BLACK_WING.get(), packet.input);
            }
        }

        public static boolean isActive(ServerPlayer player) {
            return WingSurvivalRuntime.isBerserk(player)
                    || (Skills.BLACK_WING.get().isEnabled(player)
                    && player.getData(AttachmentTypes.ACTIVATED_BLACK_WING.get()));
        }

        public static void forceActivateBerserk(ServerPlayer player) {
            StormWing.Server.forceDeactivate(player);
            WhiteWing.Server.forceDeactivate(player);
            PlatinumWing.Server.forceDeactivate(player);
            var skill = Skills.BLACK_WING.get();
            if (!skill.isEnabled(player)) {
                skill.enableReplacingMaintenance(player, List.of(
                        Skills.STORM_WING.get(), Skills.WHITE_WING.get(), Skills.PLATINUM_WING.get()));
            }
            WingFlightSupport.sync(player, AttachmentTypes.ACTIVATED_BLACK_WING.get(), true);
            SkillSounds.BLACK_WING_OPEN.play(player);
            AbilityCastPresentation.triggerPose(player, SkillCastPoseId.VECTOR_WING_SURGE, 13);
            refreshSession(player);
        }

        public static void ensureBerserkActive(ServerPlayer player) {
            if (!player.getData(AttachmentTypes.ACTIVATED_BLACK_WING.get())) {
                WingFlightSupport.sync(player, AttachmentTypes.ACTIVATED_BLACK_WING.get(), true);
            }
            refreshSession(player);
        }

        public static void performBerserkOmnidirectionalAttack(ServerPlayer player) {
            var session = refreshSession(player);
            if (session == null) return;
            var range = Skills.BLACK_WING.get().scaledRange(player, WingFlightSupport.ATTACK_RANGE);
            var box = player.getBoundingBox().inflate(range);
            var origin = player.getEyePosition();
            var rangeSq = range * range;
            var targets = player.level().getEntitiesOfClass(
                    LivingEntity.class,
                    box,
                    entity -> entity != player
                            && entity.isAlive()
                            && !WingSurvivalRuntime.isFriendlyTarget(player, entity)
                            && entity.getBoundingBox().getCenter().distanceToSqr(origin) <= rangeSq
            );
            if (targets.isEmpty()) return;
            var points = targets.stream()
                    .limit(4)
                    .map(entity -> entity.getBoundingBox().getCenter())
                    .toList();
            var pattern = points.size() >= 4 ? VortexAttackPattern.FOURFOLD_SLAM : VortexAttackPattern.LEFT_WHIP;
            var packet = new BlackWingAttackPacket(player.getId(), pattern,
                    player.level().getGameTime(), points, session.epoch, ++session.sequence, 0f);
            session.lastAttack = packet;
            sendObservers(player, observer -> MisakaNetworkServer.send(observer, packet));
            WingFlightSupport.omnidirectionalBlackAttack(player, targets);
            AbilityCastPresentation.triggerPose(player, SkillCastPoseId.DARKMATTER_SLASH_SWEEP, 8);
        }

        public static void forceDeactivate(@Nullable ServerPlayer player) {
            if (player == null) return;
            WingFlightSupport.forceDeactivateSkill(player, Skills.BLACK_WING.get());
            WingFlightRuntime.clear(player, Skills.BLACK_WING.get());
            WingFlightSupport.sync(player, AttachmentTypes.ACTIVATED_BLACK_WING.get(), false);
            refreshSession(player);
        }

        public static void onLeftClickSwing(ServerPlayer player) {
            if (!isActive(player)) return;
            var session = refreshSession(player);
            if (session == null) return;
            var pattern = session.attacks.tryBegin(player.level().getGameTime(),
                    () -> WingFlightSupport.trySweepCost(player, Skills.BLACK_WING.get()));
            if (pattern == null) return;
            var packet = new BlackWingAttackPacket(player.getId(), pattern,
                    player.level().getGameTime(), attackTargets(player, pattern), session.epoch, ++session.sequence, 0f);
            session.lastAttack = packet;
            sendObservers(player, observer -> MisakaNetworkServer.send(observer, packet));
            WingFlightSupport.fanAttack(player, Skills.BLACK_WING.get());
            AbilityCastPresentation.triggerPose(player, SkillCastPoseId.DARKMATTER_SLASH_SWEEP, 8);
        }

        private static List<Vec3> attackTargets(ServerPlayer player, VortexAttackPattern pattern) {
            if (pattern == VortexAttackPattern.FOURFOLD_SLAM) {
                // Freeze the four corners at cast time, each projected onto its own terrain column.
                return VortexAttackTargets.quadrilateral(player.position(),
                                Vec3.directionFromRotation(0f, player.getYRot()), 6.0, 6.0)
                        .stream().map(corner -> groundTarget(player, corner)).toList();
            }
            return List.of(aimTarget(player));
        }

        private static Vec3 groundTarget(ServerPlayer player, Vec3 corner) {
            var top = corner.add(0, 16, 0);
            var ground = WorldBlockTargets.clip(player, top,
                    new Vec3(corner.x, player.level().getMinY(), corner.z), ClipContext.Block.COLLIDER);
            return ground.hit() ? ground.position().add(0, 0.05, 0) : corner;
        }

        private static Vec3 aimTarget(ServerPlayer player) {
            var origin = player.getEyePosition();
            var target = WorldBlockTargets.aimedPoint(player,
                    Skills.BLACK_WING.get().scaledRange(player, WingFlightSupport.ATTACK_RANGE));
            double distance = origin.distanceToSqr(target);
            // Use the nearest entity along the aim ray, stopping at the first block.
            var rayBounds = player.getBoundingBox().expandTowards(target.subtract(origin)).inflate(1.0);
            for (var entity : player.level().getEntitiesOfClass(LivingEntity.class, rayBounds,
                    e -> e != player && e.isAlive())) {
                var intersection = entity.getBoundingBox().inflate(0.15).clip(origin, target);
                if (intersection.isPresent() && origin.distanceToSqr(intersection.get()) < distance) {
                    target = intersection.get();
                    distance = origin.distanceToSqr(target);
                }
            }
            return target;
        }

        private static void tick(ServerPlayer player) {
            WingFlightSupport.tick(player, Skills.BLACK_WING.get(),
                    AttachmentTypes.ACTIVATED_BLACK_WING.get());
            refreshSession(player);
        }
    }

    @EventBusSubscriber(modid = AcademyCraft.MOD_ID)
    public static final class Events {
        private Events() {
        }

        @SubscribeEvent
        public static void onStartTracking(PlayerEvent.StartTracking event) {
            if (event.getEntity() instanceof ServerPlayer observer && event.getTarget() instanceof ServerPlayer target)
                Server.startTracking(observer, target);
        }

        @SubscribeEvent
        public static void onStopTracking(PlayerEvent.StopTracking event) {
            if (event.getEntity() instanceof ServerPlayer observer && event.getTarget() instanceof ServerPlayer target)
                Server.stopTracking(observer, target);
        }

        @SubscribeEvent
        public static void onServerStopped(ServerStoppedEvent ignored) {
            Server.ATTACK_SESSIONS.clear();
            Server.OBSERVERS.clear();
        }

        @SubscribeEvent
        public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) Server.disconnected(player);
        }

        @SubscribeEvent
        public static void onPlayerTick(PlayerTickEvent.Post event) {
            if (event.getEntity() instanceof ServerPlayer player && ServerPlayerUtil.isOnline(player)) {
                Server.tick(player);
            }
        }
    }

    public static final class TogglePacket implements Serverbound {
        public static final TogglePacket INSTANCE = new TogglePacket();
        public static final StreamCodec<ByteBuf, TogglePacket> CODEC = StreamCodec.unit(INSTANCE);

        private TogglePacket() {
        }
    }

    public static final class ControlPacket implements Serverbound {
        public static final StreamCodec<ByteBuf, ControlPacket> CODEC = StreamCodec.of((buf, packet) -> {
            ByteBufCodecs.VAR_LONG.encode(buf, packet.epoch);
            ByteBufCodecs.VAR_LONG.encode(buf, packet.sequence);
            WingControlIntent.CODEC.encode(buf, packet.input);
        }, buf -> new ControlPacket(ByteBufCodecs.VAR_LONG.decode(buf), ByteBufCodecs.VAR_LONG.decode(buf),
                WingControlIntent.CODEC.decode(buf)));
        final long epoch, sequence;
        final WingControlIntent input;
        public ControlPacket(long epoch, long sequence, WingControlIntent input) {
            this.epoch = epoch; this.sequence = sequence; this.input = Objects.requireNonNull(input);
        }
    }
}
