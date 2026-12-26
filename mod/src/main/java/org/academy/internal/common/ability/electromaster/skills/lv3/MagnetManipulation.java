package org.academy.internal.common.ability.electromaster.skills.lv3;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.HitResult;
import org.academy.api.client.render.vfxgraph.curve.CurveEmission;
import org.academy.api.client.render.vfxgraph.runtime.ActiveEffect;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.api.server.ability.SkillAvailability;
import org.academy.internal.client.hud.ability.ToggleStatusHud;
import org.academy.internal.client.render.vfxgraph.arc.ArcCurve;
import org.academy.internal.client.render.vfxgraph.arc.BlueWhiteArcStyle;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.academy.internal.common.ability.electromaster.MagneticFieldTuning;
import org.academy.internal.common.ability.electromaster.MagneticTargets;
import org.academy.internal.common.ability.electromaster.field.MagneticFieldRuntime;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.network.MagneticSupportPacket;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.server.ability.AbilityCastPresentation;

import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.input.MouseScrollEvent;
import org.academy.api.client.resources.R;
import org.academy.api.client.resources.sounds.LoopingPlayerSoundInstance;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.DevCondition;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.SkillProficiencyProfile;
import org.academy.internal.common.ability.electromaster.MagneticMovement;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.common.structure.StructureRef;
import org.academy.api.common.structure.StructureHit;
import org.academy.api.common.structure.StructureQueries;
import org.academy.api.server.ability.WorldBlockTargets;
import org.academy.internal.common.world.entity.structure.NativeStructureProjectionEntity;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.ServerContext;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.electromaster.magnet.MagneticStructureService;
import org.academy.internal.common.ability.electromaster.skills.lv1.ArcGenerate;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.common.sounds.SoundEvents;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;

public class MagnetManipulation extends Skill {
    static final double MOVE_RANGE = 48.0;
    static final double MOVE_SPEED_PER_TICK = 36.0 / 20.0;
    static final double TARGET_PULL_SPEED_PER_TICK = 2.3;
    static final double PLAYER_STOP_DISTANCE = 1.35;
    static final double TARGET_STOP_DISTANCE = 0.65;
    static final double TARGET_FRONT_DISTANCE = 2.5;
    static final double HOLD_DISTANCE_MIN = 1.2;
    static final double HOLD_DISTANCE_MAX = 6.0;

    static final double HOLD_DISTANCE_STEP = 1.0;
    static final float MOVE_CP_COST = 10.0f;
    static final int MOVE_CP_INTERVAL_TICKS = 20;
    public MagnetManipulation() {
        super(Builder
                .of(AbilityCategories.ELECTROMASTER.get())
                .level(AbilityLevel.LEVEL3)
                .energyCost(30_000)
                .iterationTicks(10)
                .maxStacks(NO_STACK_LIMIT)
                .dependsOn(Skills.ARC_GENERATE)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL3))
        );
    }

    static Vec3 calculateMoveVelocity(Vec3 origin, Vec3 target, Vec3 fallbackDirection) {
        var direction = target.subtract(origin);
        if (direction.lengthSqr() <= 1.0e-6) direction = fallbackDirection;
        if (direction.lengthSqr() <= 1.0e-6) return Vec3.ZERO;
        return direction.normalize().scale(MOVE_SPEED_PER_TICK);
    }

    static Vec3 calculatePullVelocity(Vec3 current, Vec3 origin, Vec3 target,
                                      Vec3 fallback, double maxSpeed, double stopDistance) {
        return MagneticMovement.calculatePullVelocity(current, origin, target, fallback, maxSpeed, stopDistance);
    }

    static double resolveHoldDistance(double current, double scrollOffset) {
        if (!Double.isFinite(current) || !Double.isFinite(scrollOffset)) return TARGET_FRONT_DISTANCE;
        return Math.clamp(current + Math.clamp(scrollOffset, -1, 1) * HOLD_DISTANCE_STEP,
                HOLD_DISTANCE_MIN, HOLD_DISTANCE_MAX);
    }

    public static Vec3 calculateControlledBlockVelocity(
            Vec3 currentVelocity,
            Vec3 origin,
            Vec3 target,
            Vec3 fallbackDirection,
            double maxSpeed,
            double stopDistance
    ) {
        return calculatePullVelocity(
                currentVelocity,
                origin,
                target,
                fallbackDirection,
                maxSpeed,
                stopDistance
        );
    }

    private static boolean isFinite(Vec3 value) {
        return Double.isFinite(value.x) && Double.isFinite(value.y) && Double.isFinite(value.z);
    }

    public static boolean isIronRelatedPath(String path) { return org.academy.internal.common.ability.electromaster.MagneticTargets.isIronRelatedPath(path); }
    public static boolean hasMagneticKeyword(String path) { return org.academy.internal.common.ability.electromaster.MagneticTargets.hasMagneticKeyword(path); }
    public static boolean isMagneticTagPath(String path) { return org.academy.internal.common.ability.electromaster.MagneticTargets.isMagneticTagPath(path); }
    public static boolean isMagnetic(BlockState state) { return org.academy.internal.common.ability.electromaster.MagneticTargets.isMagnetic(state); }
    public static boolean isMagnetic(ItemStack stack) { return org.academy.internal.common.ability.electromaster.MagneticTargets.isMagnetic(stack); }
    public static boolean isMagnetic(Entity entity) { return org.academy.internal.common.ability.electromaster.MagneticTargets.isMagnetic(entity); }

    @Override
    public void initClient() {
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        var oldSelf = Client.CONFIG.getKeyBinding(Client.KEY_NAME_START);
        if (oldSelf == null) oldSelf = Client.CONFIG.getKeyBinding(Client.OLD_KEY_NAME_MOVE_START);
        var oldSelfDefault = InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_R, InputConstants.PRESS, 0);
        if (!Client.CONFIG.containsKeyBinding(Client.KEY_NAME_LEVITATION) && oldSelf != null && !oldSelf.equals(oldSelfDefault)) {
            Client.CONFIG.setKeyBinding(Client.KEY_NAME_LEVITATION, InputSystem.withAction(oldSelf, InputConstants.PRESS));
        }
        for (var obsolete : List.of(Client.KEY_NAME_START, Client.KEY_NAME_STOP,
                Client.OLD_KEY_NAME_MOVE_START, Client.OLD_KEY_NAME_MOVE_STOP, Client.KEY_NAME_TARGET_STOP)) Client.CONFIG.removeKeyBinding(obsolete);
        InputSystem.addMaintainedKeyBinding(Client.KEY_NAME_TARGET_START,
                Client.CONFIG.getKeyBindingMigratingDefaults(Client.KEY_NAME_TARGET_START,
                        InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_R, InputConstants.PRESS, 0),
                        InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_N, InputConstants.PRESS, 0),
                        InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_X, InputConstants.PRESS, 0)),
                _ -> Client.onMoveStart(PullMode.TARGET_TO_PLAYER),
                _ -> Client.onMoveStop(PullMode.TARGET_TO_PLAYER),

                _ -> { if (Client.activeMode != null) MisakaNetworkClient.send(MoveStartPacket.TARGET_TO_PLAYER); },
                () -> AbilitySystemClient.canUseSkill(this) && Minecraft.getInstance().player != null
                        && Minecraft.getInstance().player.isAlive() && Minecraft.getInstance().gui.screen() == null);
        InputSystem.addKeyBinding(Client.KEY_NAME_LEVITATION,
                Client.CONFIG.getKeyBinding(Client.KEY_NAME_LEVITATION,
                        InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_R, InputConstants.PRESS, InputConstants.MOD_SHIFT)),
                _ -> { if (AbilitySystemClient.canUseSkill(this)) MisakaNetworkClient.send(MoveStartPacket.PLAYER_TO_TARGET); });
        org.academy.internal.client.hud.ability.ToggleStatusHud.Companion.registerStateProvider(this,
                () -> Minecraft.getInstance().player != null && Minecraft.getInstance().player.getData(AttachmentTypes.MAGNETIC_LEVITATION_REQUESTED));
        org.academy.internal.client.hud.ability.ToggleStatusHud.Companion.registerDetailProvider(this, () -> {
            var player = Minecraft.getInstance().player;
            if (player == null) return "";
            if (player.getData(AttachmentTypes.MAGNETIC_LEVITATION_ACTIVE)) {
                return net.minecraft.network.chat.Component.translatable("hud.academy.magnetic_field.hovering").getString();
            }
            if (player.getData(AttachmentTypes.MAGNETIC_LEVITATION_DEGRADED)) {
                return net.minecraft.network.chat.Component.translatable("hud.academy.magnetic_field.losing_support").getString();
            }
            return net.minecraft.network.chat.Component.translatable("hud.academy.magnetic_field.no_support").getString();
        });
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    enum PullMode {
        PLAYER_TO_TARGET,
        TARGET_TO_PLAYER
    }

    public static final class Client {
        @EventBusSubscriber(Dist.CLIENT)
        public static final class MagneticLevitationVfxClient {
            private static final Map<Integer, SupportEffect> EFFECTS = new HashMap<>();
            private static @Nullable ClientLevel world;

            private MagneticLevitationVfxClient() {
            }

            public static void accept(MagneticSupportPacket packet) {
                var minecraft = Minecraft.getInstance();
                if (!minecraft.isSameThread()) {
                    minecraft.execute(() -> accept(packet));
                    return;
                }
                resetWorld();
                if (world == null || !world.dimension().identifier().equals(packet.dimension)) return;
                if (!packet.active) {
                    remove(packet.entityId);
                    return;
                }
                if (!(world.getEntity(packet.entityId) instanceof LivingEntity subject)) return;
                var current = EFFECTS.get(packet.entityId);
                if (current != null && current.subject != subject) {
                    remove(packet.entityId);
                    current = null;
                }
                if (current == null) {
                    try {
                        current = new SupportEffect(subject);
                        EFFECTS.put(packet.entityId, current);
                    } catch (RuntimeException exception) {
                        AcademyCraft.getLogger().error("Unable to spawn magnetic support VFX", exception);
                        return;
                    }
                }
                current.point = packet.point.add(Vec3.atLowerCornerOf(packet.face.getUnitVec3i()).scale(0.015));
                current.updated = world.getGameTime();
            }

            @SubscribeEvent
            public static void tick(ClientTickEvent.Post event) {
                resetWorld();
                var iterator = EFFECTS.values().iterator();
                while (iterator.hasNext()) {
                    var effect = iterator.next();
                    if (effect.invalid()) {
                        VfxGraphManager.INSTANCE.stop(effect.effect);
                        iterator.remove();
                    }
                }
            }

            private static void resetWorld() {
                var next = Minecraft.getInstance().level;
                if (world == next) return;
                EFFECTS.values().forEach(e -> VfxGraphManager.INSTANCE.stop(e.effect));
                EFFECTS.clear();
                world = next;
            }

            private static void remove(int id) {
                var effect = EFFECTS.remove(id);
                if (effect != null) VfxGraphManager.INSTANCE.stop(effect.effect);
            }

            static void emitSupport(CurveEmission out, Vec3 end, float yaw, float width, long seed) {
                var radians = Math.toRadians(yaw);
                var right = new Vec3(Math.cos(radians), 0, Math.sin(radians)).scale(width * 0.24);
                for (var side = -1; side <= 1; side += 2) {
                    var start = right.scale(side).add(0, 0.18, 0);
                    var distance = start.distanceTo(end);
                    if (distance < 1.0E-6) continue;
                    var segments = Math.max(1, (int) (distance * 1.5));
                    var points = new ArrayList<Vec3>(segments * 8 + 1);
                    points.add(start);
                    var random = new Random(seed + side);
                    for (var segment = 1; segment <= segments; segment++) {
                        var next = start.lerp(end, (double) segment / segments);
                        subdivide(points, points.getLast(), next, 3, 0.42, random);
                    }
                    var count = Math.min(points.size(), out.maxPoints());
                    for (var shell = 0; shell < 2; shell++) {
                        if (!(out.add() instanceof ArcCurve arc)) return;
                        BlueWhiteArcStyle.configure(arc, seed + side, 1, shell);
                        var radius = 0.024f * BlueWhiteArcStyle.widthScale(shell);
                        for (var i = 0; i < count; i++) {
                            var point = points.get(Math.round(i * (points.size() - 1f) / (count - 1)));
                            arc.addPoint((float) point.x, (float) point.y, (float) point.z, radius, 0);
                        }
                    }
                }
            }

            private static void subdivide(List<Vec3> points, Vec3 start, Vec3 end, int depth,
                                          double jaggedness, Random random) {
                if (depth == 0) {
                    points.add(end);
                    return;
                }
                var delta = end.subtract(start);
                var direction = new Vec3(random.nextFloat() - 0.5, random.nextFloat() - 0.5,
                        random.nextFloat() - 0.5).normalize();
                var sideways = delta.cross(direction);
                if (sideways.lengthSqr() < 1.0E-6) sideways = new Vec3(1, 0, 0);
                var offset = delta.length() * jaggedness * (random.nextFloat() - 0.5);
                var middle = start.lerp(end, 0.5).add(sideways.normalize().scale(offset));
                subdivide(points, start, middle, depth - 1, jaggedness * 0.5, random);
                subdivide(points, middle, end, depth - 1, jaggedness * 0.5, random);
            }

            private static final class SupportEffect {
                final LivingEntity subject;
                final ActiveEffect effect;
                Vec3 point;
                @Nullable Vec3 end;
                float yaw;
                long updated;

                SupportEffect(LivingEntity subject) {
                    this.subject = subject;
                    point = subject.position();
                    updated = subject.level().getGameTime();
                    effect = VfxGraphManager.INSTANCE.spawn(AcademyCraft.academy("vfxgraph/magnetic_levitation_support"),
                            subject.position().toVector3f());
                    effect.setRenderDistance(96);
                    effect.bindReplaySubject(subject);
                    effect.bindGameTime("time");
                    effect.bindArcs("paths", (out, time) -> {
                        if (end == null) return;
                        var seed = subject.getId() * 31L + (subject.tickCount / 2) * 101L + (int) (time * 18);
                        emitSupport(out, end, yaw, subject.getBbWidth(), seed);
                    });
                    effect.bindFrame((active, camera, partialTick) -> {
                        if (invalid()) return false;
                        var phase = TemporalEntityPresentation.samplePhase(subject, partialTick);
                        var origin = TemporalEntityPresentation.samplePosition(subject, partialTick, phase);
                        yaw = Mth.rotLerp(phase, subject.yRotO, subject.getYRot());
                        end = point.subtract(origin);
                        if (end.lengthSqr() > 64 * 64) return false;
                        active.setPosition(origin.toVector3f());
                        active.setCullingSphere(origin.add(point).scale(0.5).toVector3f(), (float) end.length() * 0.5f + 1f);
                        return true;
                    });
                }

                boolean invalid() {
                    return world == null || subject.level() != world || !subject.isAlive() || subject.isRemoved()
                            || world.getGameTime() - updated > 6;
                }
            }
        }

        public static final AbilitySystemClient.SkillInfo SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AbilityCategories.ELECTROMASTER.get(),
                new AbilitySystemClient.SkillInfo(
                        Skills.MAGNET_MANIPULATION.get(),
                        List.of(ArcGenerate.Client.SKILL_INFO),
                        R.textures.magnet_manipulation_icon,
                        64,
                        46
                )
        );
        public static final String KEY_NAME_LEVITATION = SkillNames.MAGNET_MANIPULATION + "_levitation";
        public static final String KEY_NAME_START = SkillNames.MAGNET_MANIPULATION + "_start";
        public static final String KEY_NAME_STOP = SkillNames.MAGNET_MANIPULATION + "_stop";
        public static final String KEY_NAME_TARGET_START = SkillNames.MAGNET_MANIPULATION + "_target_start";
        public static final String KEY_NAME_TARGET_STOP = SkillNames.MAGNET_MANIPULATION + "_target_stop";
        private static final String OLD_KEY_NAME_MOVE_START = SkillNames.MAGNET_MANIPULATION + "_move_start";
        private static final String OLD_KEY_NAME_MOVE_STOP = SkillNames.MAGNET_MANIPULATION + "_move_stop";
        public static Config CONFIG = new Config();
        private static @Nullable SoundInstance loopSound;
        private static @Nullable PullMode activeMode;
        private static int activeTicks;

        public static void onMoveStart(PullMode mode) {
            if (!AbilitySystemClient.canUseSkill(Skills.MAGNET_MANIPULATION.get())) return;
            var player = Minecraft.getInstance().player;
            if (player == null || Minecraft.getInstance().gui.screen() != null) return;
            if (activeMode != null && activeMode != mode) {
                MisakaNetworkClient.send(MoveStopPacket.INSTANCE);
            }
            activeMode = mode;
            activeTicks = 0;
            stopLoopSound();
            loopSound = new LoopingPlayerSoundInstance(
                    player, SoundEvents.MAGNET_MOVE_LOOP.get(), 1.0f, 1.0f,
                    () -> activeMode != null && Minecraft.getInstance().player == player);
            Minecraft.getInstance().getSoundManager().play(loopSound);
            MisakaNetworkClient.send(mode == PullMode.TARGET_TO_PLAYER
                    ? MoveStartPacket.TARGET_TO_PLAYER
                    : MoveStartPacket.PLAYER_TO_TARGET);
        }

        public static void onMoveStop(PullMode mode) {
            if (activeMode != mode) return;
            activeMode = null;
            stopLoopSound();
            if (Minecraft.getInstance().player != null) MisakaNetworkClient.send(MoveStopPacket.INSTANCE);
        }

        private static void stopLoopSound() {
            if (loopSound == null) return;
            Minecraft.getInstance().getSoundManager().stop(loopSound);
            loopSound = null;
        }

        public static class Config extends KeyBindingConfig {
            public static final class Action implements TypeHandler<Config> {
                public static final TypeHandler<Config> INSTANCE = new Action();

                private Action() {
                }

                @Override
                public MagnetManipulation.Client.Config getDefault() {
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
        private static final Map<Player, MoveContext> ACTIVE_MOVEMENT = createContextMap();

        public static boolean isControllingSelfMovement(ServerPlayer player) {
            return org.academy.internal.common.ability.electromaster.field.MagneticFieldRuntime.isHovering(player);
        }

        public record Diagnostic(MagneticStructureService.Stage stage,
                                 @Nullable StructureRef reference, int blockCount, boolean controlActive) {}

        public static Optional<Diagnostic> diagnostic(ServerPlayer player) {
            requireThread(player);
            var context = ACTIVE_MOVEMENT.get(player);
            return context == null ? Optional.empty() : context.diagnostic();
        }

        @SubscribePacket
        public static void handleMoveStart(MoveStartPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            if (!Skills.MAGNET_MANIPULATION.get().isEnabled(player)) {
                return;
            }

            if (packet.getMode() == PullMode.PLAYER_TO_TARGET) {
                org.academy.internal.common.ability.electromaster.field.MagneticFieldRuntime.toggle(player);
                return;
            }
            startTargetPull(player);
        }

        public static boolean startTargetPull(ServerPlayer player) {
            requireThread(player);
            if (!Skills.MAGNET_MANIPULATION.get().isEnabled(player)) return false;
            var previous = ACTIVE_MOVEMENT.get(player);
            if (previous != null) {
                previous.heartbeat = player.level().getServer().getTickCount();
                return true;
            }
            if (!org.academy.api.server.ability.SkillAvailability.requestExecution(
                    player, Skills.MAGNET_MANIPULATION.get(), false)) return false;

            var context = new MoveContext(player);
            ACTIVE_MOVEMENT.put(player, context);
            setVisualState(player, true);
            AbilitySystemServer.registerContext(context);
            return true;
        }

        @SubscribePacket
        public static void handleMoveStop(MoveStopPacket packet) {
            stopTargetPull(packet.getPacketListener().getPlayer());
        }

        public static boolean stopTargetPull(ServerPlayer player) {
            requireThread(player);
            var context = ACTIVE_MOVEMENT.get(player);
            if (context == null) return false;
            context.end();
            return true;
        }

        @SubscribePacket
        public static void handleMoveDistance(MoveDistancePacket packet) {
            var context = ACTIVE_MOVEMENT.get(packet.getPacketListener().getPlayer());
            if (context != null) context.adjustHoldDistance(packet.getScrollOffset());
        }

        private static void setVisualState(ServerPlayer player, boolean active) {
            player.setData(AttachmentTypes.MAGNET_MANIPULATION_ACTIVE.get(), active);
            player.syncData(AttachmentTypes.MAGNET_MANIPULATION_ACTIVE.get());
        }

        private static void clear(ServerPlayer player) {
            var context = ACTIVE_MOVEMENT.get(player);
            if (context == null) return;
            context.releaseControlledTarget();
        }

        private static void clearAll() {
            for (var context : List.copyOf(ACTIVE_MOVEMENT.values())) {
                try {
                    context.releaseControlledTarget();
                } catch (RuntimeException failure) {
                    AcademyCraft.LOGGER.warn("Magnetic pull shutdown cleanup failed", failure);
                }
            }
            ACTIVE_MOVEMENT.clear();
        }

        private static void requireThread(ServerPlayer player) {
            Objects.requireNonNull(player, "player");
            if (!player.level().getServer().isSameThread()) {
                throw new IllegalStateException("Magnetic manipulation requires the owning server thread");
            }
        }
    }

    public static final class MoveContext extends ServerContext {
        private final ResourceKey<Level> dimension;
        private long heartbeat;
        private @Nullable Entity controlledTarget;
        private MagneticStructureService.@Nullable Session structure;
        private int movingTicks;
        private double holdDistance = TARGET_FRONT_DISTANCE;
        private boolean ended;

        private MoveContext(ServerPlayer player) {
            super(player);
            dimension = player.level().dimension();
            heartbeat = player.level().getServer().getTickCount();
        }

        @SubscribeEvent
        public void onTick(ServerTickEvent.Pre event) {
            if (ended) return;
            if (player.level().getServer().getTickCount() - heartbeat > 40) { end(); return; }
            var skill = Skills.MAGNET_MANIPULATION.get();
            if (player.hasDisconnected()
                    || !player.isAlive()
                    || player.isSpectator()
                    || player.isPassenger()
                    || !player.level().dimension().equals(dimension)
                    || !skill.isEnabled(player)
                    || !org.academy.api.server.ability.SkillAvailability.requestExecution(player, skill, true)) {
                end();
                return;
            }

            var system = AbilitySystemServer.getSystem(player);
            var uuid = player.getUUID();
            if (movingTicks % MOVE_CP_INTERVAL_TICKS == 0
                    && !system.tryTimedOccupation(uuid, skill.adjustProficiencyCost(player,
                    SkillProficiencyProfile.CostKind.CONTINUOUS, MOVE_CP_COST), skill, 10)) {
                end();
                return;
            }
            var moved = pullTargetToPlayer();
            if (!moved) {
                end();
                return;
            }
            if (movingTicks == 0) {
                skill.reportTrigger(player);
                AbilityCastPresentation.triggerPose(player, SkillCastPoseId.ELECTRO_MAGNET_CHANNEL, 12);
            }
            skill.reportActivity(player, true);
            movingTicks++;
        }

        private boolean pullTargetToPlayer() {
            if (structure != null) return tickStructureControl();
            if (controlledTarget == null || !controlledTarget.isAlive() || !isMagnetic(controlledTarget)) {
                releaseControlledTarget();
                var target = findCrosshairTarget();
                if (target == null) return false;
                if (target.entity() != null) {
                    controlledTarget = target.entity();
                } else {
                    if (target.structureHit() != null) {
                        structure = MagneticStructureService.begin(level(), player, target.structureHit(),
                                ClipContext.Block.COLLIDER).orElse(null);
                        if (structure == null) return false;
                    } else if (!beginStructureTarget(target.blockPos())) return false;
                    return tickStructureControl();
                }
            }

            var look = player.getLookAngle();
            var destination = player.getEyePosition().add(look.scale(holdDistance));
            var targetOrigin = controlledTarget.getBoundingBox().getCenter();
            var range = Skills.MAGNET_MANIPULATION.get().scaledRange(player,
                    org.academy.internal.common.ability.electromaster.MagneticFieldTuning.targetPullRange(skillMilestone()));
            if (controlledTarget.level() != level() || player.distanceToSqr(controlledTarget) > range * range
                    || !org.academy.internal.common.entitycontrol.EntityMotionGuard.canApplyMotionFrom(player, controlledTarget)) return false;
            var velocity = calculatePullVelocity(
                    controlledTarget.getDeltaMovement(),
                    targetOrigin,
                    destination,
                    look,
                    org.academy.internal.common.ability.electromaster.MagneticFieldTuning.targetPullSpeed(skillMilestone()),
                    TARGET_STOP_DISTANCE
            );
            org.academy.internal.common.entitycontrol.EntityMotionGuard.runWithMotionSource(player,
                    () -> controlledTarget.setDeltaMovement(velocity));
            controlledTarget.syncVelocity = true;
            controlledTarget.resetFallDistance();
            if (controlledTarget instanceof ServerPlayer targetPlayer) {
                targetPlayer.connection.send(new ClientboundSetEntityMotionPacket(targetPlayer));
            }
            return true;
        }

        private boolean beginStructureTarget(@Nullable BlockPos pos) {
            if (pos == null) return false;
            structure = MagneticStructureService.begin(level(), player, List.of(pos)).orElse(null);
            return structure != null;
        }

        private boolean tickStructureControl() {
            var session = structure;
            if (session == null) return false;
            var look = player.getLookAngle();
            var destination = player.getEyePosition().add(look.scale(holdDistance));
            var milestone = skillMilestone();
            var range = Skills.MAGNET_MANIPULATION.get().scaledRange(player,
                    org.academy.internal.common.ability.electromaster.MagneticFieldTuning.targetPullRange(milestone));
            var alive = session.tick(player, destination, look,
                    org.academy.internal.common.ability.electromaster.MagneticFieldTuning.targetPullSpeed(milestone),
                    TARGET_STOP_DISTANCE, range, milestone);
            if (!alive) structure = null;
            return alive;
        }

        private Optional<Server.Diagnostic> diagnostic() {
            var session = structure;
            return session == null ? Optional.empty()
                    : Optional.of(new Server.Diagnostic(session.stage(), session.reference(), session.blockCount(),
                    session.controlActive()));
        }

        private @Nullable MagneticTarget findCrosshairTarget() {
            var eye = player.getEyePosition();
            var look = player.getLookAngle();
            if (look.lengthSqr() <= 1.0e-6) return null;
            look = look.normalize();
            var range = Skills.MAGNET_MANIPULATION.get().scaledRange(player,
                    org.academy.internal.common.ability.electromaster.MagneticFieldTuning.targetPullRange(skillMilestone()));
            var end = eye.add(look.scale(range));
            var blockHit = WorldBlockTargets.clip(player, eye, end, ClipContext.Block.COLLIDER);
            var rayEnd = blockHit.hit() ? blockHit.position() : end;
            var blockDistance = eye.distanceToSqr(rayEnd);
            var entityHit = ProjectileUtil.getEntityHitResult(
                    level(),
                    player,
                    eye,
                    rayEnd,
                    player.getBoundingBox().expandTowards(look.scale(range)).inflate(1.0),
                    entity -> entity != player && entity.isAlive() && !entity.isSpectator()
                            && !(entity instanceof NativeStructureProjectionEntity)
                            && isMagnetic(entity)
                            && !PvpSetting.shouldPrevent(player, entity),
                    0.3f
            );
            if (entityHit != null && eye.distanceToSqr(entityHit.getLocation()) < blockDistance) {
                var entity = entityHit.getEntity();
                return new MagneticTarget(entity, null, entity.getBoundingBox().getCenter(), Direction.UP);
            }
            if (!blockHit.hit()) return null;
            if (blockHit.source() == WorldBlockTargets.Source.STRUCTURE) {
                var hit = StructureQueries.raycast(level(), eye, end, ClipContext.Block.COLLIDER).orElse(null);
                return hit == null ? null : new MagneticTarget(null, null, hit.worldPoint(), hit.localFace(), hit);
            }
            var pos = blockHit.terrainBlock();
            return pos != null && level().hasChunkAt(pos) && isMagnetic(level().getBlockState(pos))
                    ? new MagneticTarget(null, pos, blockHit.position(), Direction.UP)
                    : null;
        }

        private void releaseControlledTarget() {
            controlledTarget = null;
            if (structure != null) {
                structure.close();
                structure = null;
            }
        }

        private int skillMilestone() {
            return Skills.MAGNET_MANIPULATION.get().getEffectiveProficiencyMilestone(player);
        }

        private void adjustHoldDistance(double scrollOffset) {
            holdDistance = resolveHoldDistance(holdDistance, scrollOffset);
        }

        private void end() {
            if (ended) return;
            ended = true;
            unregister();
        }

        @Override
        protected void onUnregistered() {
            ended = true;
            releaseControlledTarget();
            Server.ACTIVE_MOVEMENT.remove(player, this);
            Server.setVisualState(player, false);
        }
    }

    @EventBusSubscriber
    public static final class Events {
        private Events() {
        }

        @SubscribeEvent
        public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) Server.clear(player);
        }

        @SubscribeEvent
        public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) Server.clear(player);
        }

        @SubscribeEvent
        public static void onLivingDeath(LivingDeathEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) Server.clear(player);
        }

        @SubscribeEvent
        public static void onServerStopped(ServerStoppedEvent event) {
            Server.clearAll();
        }
    }

    private record MagneticTarget(@Nullable Entity entity, @Nullable BlockPos blockPos,
                                  Vec3 location, Direction face, @Nullable StructureHit structureHit) {
        private MagneticTarget(@Nullable Entity entity, @Nullable BlockPos blockPos, Vec3 location, Direction face) {
            this(entity, blockPos, location, face, null);
        }
    }

    @EventBusSubscriber(Dist.CLIENT)
    public static final class ClientEvents {
        private ClientEvents() {
        }

        @SubscribeEvent
        public static void onClientTick(ClientTickEvent.Post event) {
            if (Client.activeMode == null) return;
            var minecraft = Minecraft.getInstance();
            var player = minecraft.player;
            if (player == null || !player.isAlive() || minecraft.gui.screen() != null
                    || (++Client.activeTicks > 10
                    && !player.getData(AttachmentTypes.MAGNET_MANIPULATION_ACTIVE.get()))) {
                Client.onMoveStop(Client.activeMode);
            }
        }

        @SubscribeEvent
        public static void onScroll(MouseScrollEvent event) {
            if (event.yOffset == 0) return;
            var minecraft = Minecraft.getInstance();
            var player = minecraft.player;
            if (player == null || !player.isAlive() || minecraft.gui.screen() != null
                    || !player.getData(AttachmentTypes.MAGNET_MANIPULATION_ACTIVE)
                    || !AbilitySystemClient.canUseSkill(Skills.MAGNET_MANIPULATION.get())) return;

            MisakaNetworkClient.send(new MoveDistancePacket(event.yOffset));
            event.setCanceled(true);
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class MoveStartPacket extends Packet<ServerGamePacketListenerImpl, MoveStartPacket> {
        public static final MoveStartPacket PLAYER_TO_TARGET = new MoveStartPacket(PullMode.PLAYER_TO_TARGET);
        public static final MoveStartPacket TARGET_TO_PLAYER = new MoveStartPacket(PullMode.TARGET_TO_PLAYER);
        public static final StreamCodec<ByteBuf, MoveStartPacket> CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL,
                packet -> packet.mode == PullMode.TARGET_TO_PLAYER,
                pullTarget -> pullTarget ? TARGET_TO_PLAYER : PLAYER_TO_TARGET
        );
        private final PullMode mode;

        private MoveStartPacket(PullMode mode) {
            this.mode = mode;
        }

        private PullMode getMode() {
            return mode;
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, MoveStartPacket> getPacketType() {
            return PacketTypes.MAGNET_MANIPULATION_MOVE_START.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class MoveDistancePacket extends Packet<ServerGamePacketListenerImpl, MoveDistancePacket> {
        public static final StreamCodec<ByteBuf, MoveDistancePacket> CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, packet -> packet.scrollOffset, MoveDistancePacket::new);
        private final double scrollOffset;

        public MoveDistancePacket(double scrollOffset) {
            this.scrollOffset = scrollOffset;
        }

        public double getScrollOffset() {
            return scrollOffset;
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, MoveDistancePacket> getPacketType() {
            return PacketTypes.MAGNET_MANIPULATION_MOVE_DISTANCE.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class MoveStopPacket extends Packet<ServerGamePacketListenerImpl, MoveStopPacket> {
        public static final MoveStopPacket INSTANCE = new MoveStopPacket();
        public static final StreamCodec<ByteBuf, MoveStopPacket> CODEC = StreamCodec.unit(INSTANCE);

        private MoveStopPacket() {
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, MoveStopPacket> getPacketType() {
            return PacketTypes.MAGNET_MANIPULATION_MOVE_STOP.get();
        }
    }
}
