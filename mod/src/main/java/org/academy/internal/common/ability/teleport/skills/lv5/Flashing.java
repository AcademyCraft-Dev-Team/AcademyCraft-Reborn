package org.academy.internal.common.ability.teleport.skills.lv5;

import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.academy.AcademyCraft;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.api.client.resources.R;
import org.academy.api.client.util.ClientUtil;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.DevCondition;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.common.ability.sovereignty.ControlSovereignty;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.server.ability.AbilityCastPresentation;
import org.academy.api.server.ability.CoordinatedEmpowermentQuery;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.proficiency.ProficiencySkillSettings;
import org.academy.internal.common.ability.teleport.Teleport;
import org.academy.internal.common.ability.teleport.skills.lv3.LocationTeleport;
import org.academy.internal.common.ability.teleport.targeting.TeleportSafety;
import org.academy.internal.common.ability.teleport.targeting.TeleportSync;
import org.academy.internal.common.ability.teleport.targeting.TeleportTargeting;
import org.academy.internal.common.attribute.PlayerAttributeRuntime;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.sounds.SoundEvents;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.lang.ref.WeakReference;
import java.util.*;

public final class Flashing extends Skill {
    static final double DASH_DISTANCE = 8.0;
    static final int REPEAT_TICKS = 6;
    static final int DASH_INVULNERABILITY_TICKS = 4;
    static final double DASH_TRUE_RESISTANCE = 8.0;
    private static final ResourceLocation DASH_RESISTANCE_ID =
            AcademyCraft.academy("flashing_true_resistance");
    static final int AUTO_ESCAPE_COOLDOWN_TICKS = 200;
    static final int COORDINATED_AUTO_ESCAPE_COOLDOWN_TICKS = 100;
    private static final double[] AUTO_ESCAPE_ANGLE_OFFSETS = {
            0.0,
            Math.PI / 4.0, -Math.PI / 4.0,
            Math.PI / 2.0, -Math.PI / 2.0,
            Math.PI * 3.0 / 4.0, -Math.PI * 3.0 / 4.0,
            Math.PI
    };

    public Flashing() {
        super(Builder
                .of(AbilityCategories.TELEPORT.get())
                .level(AbilityLevel.LEVEL5)
                .energyCost(100_000)
                .passive()
                .initiallyDisabled()
                .maintenanceCost(50)
                .cpCost(5)
                .iterationTicks(5)
                .maxStacks(NO_STACK_LIMIT)
                .dependsOn(Skills.LOCATION_TELEPORT)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL5))
                .devCondition(new DevCondition.DependencyCondition(
                        "Location Teleport", "academy:location_teleport"))
        );
    }

    @Override
    public void initClient() {
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        InputSystem.addKeyBinding(Client.KEY_NAME_TOGGLE, Client.CONFIG.getKeyBinding(
                Client.KEY_NAME_TOGGLE,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_H,
                        InputConstants.PRESS, 0)
        ), context -> Client.toggle());
        NeoForge.EVENT_BUS.register(Client.class);
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public enum Direction {
        FORWARD,
        BACK,
        LEFT,
        RIGHT
    }

    static @Nullable Vec3 findDashDestination(
            LivingEntity player,
            Vec3 eyePosition,
            Vec3 direction
    ) {
        var targetCenter = TeleportTargeting.findSelfTeleportCenter(
                player,
                eyePosition,
                direction,
                DASH_DISTANCE
        );
        if (targetCenter == null) return null;
        var dimensions = player.getDimensions(Pose.STANDING);
        return targetCenter.add(0.0, -dimensions.height() / 2.0, 0.0);
    }

    public static final class Client {
        public static final AbilitySystemClient.SkillInfo SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AbilityCategories.TELEPORT.get(),
                new AbilitySystemClient.SkillInfo(
                        Skills.FLASHING.get(),
                        List.of(LocationTeleport.Client.SKILL_INFO),
                        R.textures.flashing_icon,
                        220,
                        20
                )
        );
        public static final String KEY_NAME_TOGGLE = SkillNames.FLASHING + "_toggle";
        private static final int[] HOLD_TICKS = new int[Direction.values().length];
        public static Config CONFIG = new Config();

        private Client() {
        }

        private static void toggle() {
            if (ClientUtil.hasScreen() || Minecraft.getInstance().player == null) return;
            if (!AbilitySystemClient.beginToggleRequest(Skills.FLASHING.get())) return;
            MisakaNetworkClient.send(TogglePacket.INSTANCE);
        }

        @SubscribeEvent
        public static void onClientTick(ClientTickEvent.Post event) {
            var minecraft = Minecraft.getInstance();
            if (minecraft.player == null || minecraft.screen != null
                    || !AbilitySystemClient.canUseSkill(Skills.FLASHING.get())) {
                resetHolds();
                return;
            }

            for (var direction : Direction.values()) {
                update(direction, isDirectionKeyDown(direction));
            }
        }

        @SubscribeEvent
        public static void onLevelRender(LevelRenderEvent event) {
            var minecraft = Minecraft.getInstance();
            var player = minecraft.player;
            if (player == null || minecraft.screen != null
                    || !AbilitySystemClient.canUseSkillSilently(Skills.FLASHING.get())) return;

            var partialTick = event.getPartialTick();
            var look = player.getViewVector(partialTick);
            var eyePosition = player.getEyePosition(partialTick);
            for (var direction : Direction.values()) {
                if (!isDirectionKeyDown(direction)) continue;
                var dashDirection = Server.directionFromLook(look, player.getYRot(), direction);
                if (dashDirection.lengthSqr() < 1.0e-6) continue;
                var destination = findDashDestination(player, eyePosition, dashDirection);
                if (destination != null) Teleport.Client.TeleportCursorRenderer.render(event, destination, true);
            }
        }

        private static void update(Direction direction, boolean down) {
            var index = direction.ordinal();
            if (!down) {
                HOLD_TICKS[index] = 0;
                return;
            }
            var previous = HOLD_TICKS[index]++;
            var repeatTicks = AbilitySystemClient.getSkillProficiencyMilestone(Skills.FLASHING.get()) >= 2
                    ? 4 : REPEAT_TICKS;
            if (previous == 0 || HOLD_TICKS[index] % repeatTicks == 0) {
                MisakaNetworkClient.send(new DashPacket(direction));
            }
        }

        private static void resetHolds() {
            Arrays.fill(HOLD_TICKS, 0);
        }

        private static boolean isDirectionKeyDown(Direction direction) {
            var key = switch (direction) {
                case FORWARD -> InputConstants.KEY_W;
                case BACK -> InputConstants.KEY_S;
                case LEFT -> InputConstants.KEY_A;
                case RIGHT -> InputConstants.KEY_D;
            };
            return InputSystem.rawDown(InputSystem.InputType.KEYBOARD, key);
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
        private static final Map<UUID, Long> LAST_DASH = new WeakHashMap<>();
        private static final Map<UUID, Long> LAST_AUTO_ESCAPE = new HashMap<>();
        private static final Map<UUID, ArrayDeque<Direction>> DASH_QUEUES = new WeakHashMap<>();
        private static final Map<UUID, DashInvulnerabilityState> DASH_INVULNERABILITY = new HashMap<>();

        private Server() {
        }

        @SubscribePacket
        public static void handleToggle(TogglePacket packet) {
            var player = packet.getPacketListener().getPlayer();
            var skill = Skills.FLASHING.get();
            skill.toggle(player);
            ControlSovereignty.maintain(player, skill.getKey(), skill.isEnabled(player));
            if (!skill.isEnabled(player)) {
                LAST_DASH.remove(player.getUUID());
                DASH_QUEUES.remove(player.getUUID());
                cancelPendingDashInvulnerability(player.getUUID(), player.serverLevel().getGameTime());
            }
        }

        @SubscribePacket
        public static void handleDash(DashPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            var skill = Skills.FLASHING.get();
            if (!skill.isEnabled(player)) return;
            if (skill.hasProficiencyMilestone(player, 3)) {
                var queue = DASH_QUEUES.computeIfAbsent(player.getUUID(), ignored -> new ArrayDeque<>());
                if (queue.size() < 3) {
                    beginDashInvulnerability(player);
                    queue.addLast(packet.direction);
                }
                return;
            }
            performDash(player, packet.direction, false);
        }

        private static void performDash(
                ServerPlayer player,
                Direction requestedDirection,
                boolean protectionStarted
        ) {
            var skill = Skills.FLASHING.get();
            var playerId = player.getUUID();
            var now = player.serverLevel().getGameTime();
            var last = LAST_DASH.get(playerId);
            if (last != null && now - last < 2) {
                if (protectionStarted) cancelDashInvulnerability(playerId, now);
                return;
            }

            if (!protectionStarted) beginDashInvulnerability(player);
            var completed = new boolean[1];
            try {
                var direction = directionFromLook(player.getLookAngle(), player.getYRot(), requestedDirection);
                if (direction.lengthSqr() < 1.0e-6) return;
                var destination = findDashDestination(player, player.getEyePosition(), direction);
                if (destination == null) return;

                skill.executeActive(player, (context, actualCost) -> {
                    if (!TeleportSync.teleportInstantly(player, destination)) return;
                    completed[0] = true;
                    completeDashInvulnerability(playerId, player.serverLevel().getGameTime());
                    AbilityCastPresentation.triggerPose(player, SkillCastPoseId.TELEPORT_SNAP_BLINK, 7);
                    player.resetFallDistance();
                    player.setDeltaMovement(0, 0.15, 0);
                    player.connection.send(new ClientboundSetEntityMotionPacket(player));
                    player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.FLASHING.get(),
                            SoundSource.PLAYERS, 1.0f, 1.0f);
                });
                if (completed[0]) LAST_DASH.put(playerId, now);
            } finally {
                if (!completed[0]) cancelDashInvulnerability(playerId, now);
            }
        }

        public static boolean isDashInvulnerable(ServerPlayer player) {
            return isDashInvulnerable(player.getUUID(), player.serverLevel().getGameTime());
        }

        public static boolean blocksNegativeHealthWrite(ServerPlayer player, float requestedHealth) {
            return blocksNegativeHealthWrite(
                    player.getUUID(),
                    player.serverLevel().getGameTime(),
                    player.getHealth(),
                    requestedHealth
            );
        }

        static boolean blocksNegativeHealthWrite(
                UUID playerId,
                long now,
                float currentHealth,
                float requestedHealth
        ) {
            return isDashInvulnerable(playerId, now) && requestedHealth < currentHealth;
        }

        static boolean tryAutoEscape(ServerPlayer player, @Nullable DamageSource source) {
            if (source == null || !player.isAlive() || player.hasDisconnected()) return false;
            var attacker = source.getEntity();
            var directAttacker = source.getDirectEntity();
            if ((attacker == null && directAttacker == null)
                    || attacker == player || directAttacker == player) return false;

            var skill = Skills.FLASHING.get();
            boolean ownEnabled = skill.isEnabled(player)
                    && ProficiencySkillSettings.isEnabled(player, ProficiencySkillSettings.FLASHING_AUTO_ESCAPE);
            boolean sharedFromCoordinated = false;
            if (!ownEnabled) {
                var linked = CoordinatedEmpowermentQuery.coordinatedTargetOf(player);
                if (linked instanceof ServerPlayer teleportPlayer && skill.isEnabled(teleportPlayer)
                        && ProficiencySkillSettings.isEnabled(teleportPlayer, ProficiencySkillSettings.FLASHING_AUTO_ESCAPE)) {
                    sharedFromCoordinated = true;
                }
            }
            if (!ownEnabled && !sharedFromCoordinated) return false;

            var playerId = player.getUUID();
            var now = player.serverLevel().getGameTime();
            long cooldown = (sharedFromCoordinated || CoordinatedEmpowermentQuery.isCoordinated(player))
                    ? COORDINATED_AUTO_ESCAPE_COOLDOWN_TICKS
                    : AUTO_ESCAPE_COOLDOWN_TICKS;
            if (!isAutoEscapeReady(playerId, now, cooldown)) return false;
            var sourcePosition = attacker != null ? attacker.position() : source.getSourcePosition();
            if (sourcePosition == null) {
                sourcePosition = directAttacker.position();
            }
            var destination = findAutoEscapeDestination(player, sourcePosition);
            if (destination == null) return false;

            beginDashInvulnerability(player);
            var completed = new boolean[1];
            try {
                Runnable performEscape = () -> {
                    if (!TeleportSync.teleportInstantly(player, destination)) return;
                    completed[0] = true;
                    var completionTick = player.serverLevel().getGameTime();
                    completeDashInvulnerability(playerId, completionTick);
                    markAutoEscapeTriggered(playerId, completionTick);
                    AbilityCastPresentation.triggerPose(player, SkillCastPoseId.TELEPORT_SNAP_BLINK, 7);
                    LAST_DASH.put(playerId, completionTick);
                    player.resetFallDistance();
                    player.setDeltaMovement(0, 0.15, 0);
                    player.connection.send(new ClientboundSetEntityMotionPacket(player));
                    player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.FLASHING.get(),
                            SoundSource.PLAYERS, 1.0f, 1.0f);
                };
                if (sharedFromCoordinated) {
                    performEscape.run();
                } else {
                    skill.executeActive(player, (context, actualCost) -> performEscape.run());
                }
                return completed[0];
            } finally {
                if (!completed[0]) cancelDashInvulnerability(playerId, now);
            }
        }

        private static @Nullable Vec3 findAutoEscapeDestination(ServerPlayer player, Vec3 sourcePosition) {
            var origin = player.position();
            var fallbackAngle = player.getRandom().nextDouble() * Mth.TWO_PI;
            var away = autoEscapeDirection(origin, sourcePosition, fallbackAngle);
            var baseAngle = Math.atan2(away.z, away.x);
            var fullDistance = DASH_DISTANCE;
            var distances = new double[]{fullDistance, fullDistance * 0.75, 4.0};
            for (var distance : distances) {
                for (var angleOffset : AUTO_ESCAPE_ANGLE_OFFSETS) {
                    var angle = baseAngle + angleOffset;
                    var desired = origin.add(
                            Math.cos(angle) * distance,
                            0.0,
                            Math.sin(angle) * distance
                    );
                    var safe = TeleportSafety.findSafe(player, desired);
                    if (safe != null && safe.distanceToSqr(origin) >= 4.0) return safe;
                }
            }
            return null;
        }

        static Vec3 autoEscapeDirection(Vec3 origin, Vec3 sourcePosition, double fallbackAngle) {
            var away = origin.subtract(sourcePosition).multiply(1.0, 0.0, 1.0);
            if (away.lengthSqr() >= 1.0e-6) return away.normalize();
            return new Vec3(Math.cos(fallbackAngle), 0.0, Math.sin(fallbackAngle));
        }

        static boolean isAutoEscapeReady(UUID playerId, long now) {
            return isAutoEscapeReady(playerId, now, AUTO_ESCAPE_COOLDOWN_TICKS);
        }

        static boolean isAutoEscapeReady(UUID playerId, long now, long cooldownTicks) {
            var lastTrigger = LAST_AUTO_ESCAPE.get(playerId);
            return lastTrigger == null || now - lastTrigger >= cooldownTicks;
        }

        static void markAutoEscapeTriggered(UUID playerId, long now) {
            LAST_AUTO_ESCAPE.put(playerId, now);
        }

        static void clearAutoEscapeCooldown(UUID playerId) {
            LAST_AUTO_ESCAPE.remove(playerId);
        }

        public static void beginDashInvulnerability(ServerPlayer player) {
            beginDashInvulnerability(player.getUUID());
            var state = DASH_INVULNERABILITY.get(player.getUUID());
            state.player = new WeakReference<>(player);
            syncDashResistance(state);
        }

        private static void syncDashResistance(DashInvulnerabilityState state) {
            var player = state.player == null ? null : state.player.get();
            if (player == null) return;
            PlayerAttributeRuntime.syncTrueResistanceModifier(
                    player, DASH_RESISTANCE_ID, DASH_TRUE_RESISTANCE,
                    isDashInvulnerable(player.getUUID(), player.serverLevel().getGameTime()));
        }

        static void beginDashInvulnerability(UUID playerId) {
            DASH_INVULNERABILITY.computeIfAbsent(
                    playerId,
                    ignored -> new DashInvulnerabilityState()
            ).pendingDashes++;
        }

        static void completeDashInvulnerability(UUID playerId, long completionTick) {
            var state = DASH_INVULNERABILITY.computeIfAbsent(
                    playerId,
                    ignored -> new DashInvulnerabilityState()
            );
            if (state.pendingDashes > 0) state.pendingDashes--;
            state.graceEndTick = Math.max(
                    state.graceEndTick,
                    completionTick + DASH_INVULNERABILITY_TICKS
            );
            syncDashResistance(state);
        }

        static boolean isDashInvulnerable(UUID playerId, long now) {
            var state = DASH_INVULNERABILITY.get(playerId);
            return state != null && (state.pendingDashes > 0 || now < state.graceEndTick);
        }

        static void cancelDashInvulnerability(UUID playerId, long now) {
            var state = DASH_INVULNERABILITY.get(playerId);
            if (state == null) return;
            if (state.pendingDashes > 0) state.pendingDashes--;
            removeExpiredDashInvulnerability(playerId, state, now);
        }

        private static void cancelPendingDashInvulnerability(UUID playerId, long now) {
            var state = DASH_INVULNERABILITY.get(playerId);
            if (state == null) return;
            state.pendingDashes = 0;
            removeExpiredDashInvulnerability(playerId, state, now);
        }

        static void clearDashInvulnerability(UUID playerId) {
            var state = DASH_INVULNERABILITY.remove(playerId);
            if (state != null) syncDashResistance(state);
        }

        private static void clearExpiredDashInvulnerability(UUID playerId, long now) {
            var state = DASH_INVULNERABILITY.get(playerId);
            if (state != null) removeExpiredDashInvulnerability(playerId, state, now);
        }

        private static void removeExpiredDashInvulnerability(
                UUID playerId,
                DashInvulnerabilityState state,
                long now
        ) {
            if (state.pendingDashes == 0 && now >= state.graceEndTick) {
                clearDashInvulnerability(playerId);
            } else {
                syncDashResistance(state);
            }
        }

        private static void processQueue(ServerPlayer player) {
            var queue = DASH_QUEUES.get(player.getUUID());
            if (queue == null || queue.isEmpty()) return;
            performDash(player, queue.removeFirst(), true);
            if (queue.isEmpty()) DASH_QUEUES.remove(player.getUUID());
        }

        private static final class DashInvulnerabilityState {
            private @Nullable WeakReference<ServerPlayer> player;
            private int pendingDashes;
            private long graceEndTick = Long.MIN_VALUE;
        }

        static Vec3 directionFromLook(Vec3 look, float yaw, Direction direction) {
            var forward = look.lengthSqr() < 1.0e-6
                    ? Vec3.directionFromRotation(0, yaw)
                    : look.normalize();
            var right = new Vec3(-forward.z, 0, forward.x);
            if (right.lengthSqr() < 1.0e-6) {
                var yawForward = Vec3.directionFromRotation(0, yaw).normalize();
                right = new Vec3(-yawForward.z, 0, yawForward.x);
            }
            right = right.normalize();
            return switch (direction) {
                case FORWARD -> forward;
                case BACK -> forward.scale(-1);
                case LEFT -> right.scale(-1);
                case RIGHT -> right;
            };
        }
    }

    @EventBusSubscriber
    public static final class Events {
        private Events() {
        }

        @SubscribeEvent
        public static void onPlayerTickPre(PlayerTickEvent.Pre event) {
            if (event.getEntity() instanceof ServerPlayer player) {
                Server.clearExpiredDashInvulnerability(player.getUUID(), player.serverLevel().getGameTime());
            }
        }

        @SubscribeEvent
        public static void onPlayerTick(PlayerTickEvent.Post event) {
            if (!(event.getEntity() instanceof ServerPlayer player)) return;
            Server.clearExpiredDashInvulnerability(player.getUUID(), player.serverLevel().getGameTime());
            var skill = Skills.FLASHING.get();
            if (!skill.isEnabled(player)) {
                ControlSovereignty.maintain(player, skill.getKey(), false);
                return;
            }
            Server.processQueue(player);
            var system = AbilitySystemServer.getSystem(player);
            if (!player.isAlive() || player.hasDisconnected()
                    || !system.ensurePermanentOccupation(
                    player.getUUID(),
                    skill.getMaintenanceCost(player),
                    skill
            )) {
                if (skill.isEnabled(player)) skill.toggle(player);
                Server.LAST_DASH.remove(player.getUUID());
                Server.DASH_QUEUES.remove(player.getUUID());
                Server.cancelPendingDashInvulnerability(
                        player.getUUID(),
                        player.serverLevel().getGameTime()
                );
            }
            ControlSovereignty.maintain(player, skill.getKey(), skill.isEnabled(player));
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
        public static void onIncomingDamage(LivingIncomingDamageEvent event) {
            if (!(event.getEntity() instanceof ServerPlayer player)) return;
            if (Server.isDashInvulnerable(player)) {
                event.setCanceled(true);
                return;
            }
            if (!event.isCanceled() && Server.tryAutoEscape(player, event.getSource())) {
                event.setCanceled(true);
            }
        }

        @SubscribeEvent(priority = EventPriority.LOWEST)
        public static void onDrops(LivingDropsEvent event) {
            var source = event.getSource();
            if (!(source instanceof SkillDamageSource skillSource)
                    || skillSource.getSkill().getCategory() != AbilityCategories.TELEPORT.get()) return;
            var target = event.getEntity();
            if (!(target.level() instanceof ServerLevel)
                    || target.getRandom().nextFloat() >= 0.25f) return;
            var head = headFor(target);
            if (head.isEmpty() || event.getDrops().stream().anyMatch(drop -> drop.getItem().is(head.getItem()))) return;
            event.getDrops().add(new ItemEntity(target.level(), target.getX(), target.getY(), target.getZ(), head));
        }

        public static ItemStack headFor(LivingEntity target) {
            if (target instanceof Player player) {
                var head = new ItemStack(Items.PLAYER_HEAD);
                head.set(DataComponents.PROFILE, new ResolvableProfile(player.getGameProfile()));
                return head;
            }
            var type = target.getType();
            if (type == EntityType.SKELETON) return new ItemStack(Items.SKELETON_SKULL);
            if (type == EntityType.WITHER_SKELETON) return new ItemStack(Items.WITHER_SKELETON_SKULL);
            if (type == EntityType.ZOMBIE) return new ItemStack(Items.ZOMBIE_HEAD);
            if (type == EntityType.CREEPER) return new ItemStack(Items.CREEPER_HEAD);
            if (type == EntityType.PIGLIN) return new ItemStack(Items.PIGLIN_HEAD);
            if (type == EntityType.ENDER_DRAGON) return new ItemStack(Items.DRAGON_HEAD);
            return ItemStack.EMPTY;
        }

        @SubscribeEvent
        public static void onDeath(LivingDeathEvent event) {
            if (!(event.getEntity() instanceof ServerPlayer player)) return;
            Server.clearDashInvulnerability(player.getUUID());
            Server.DASH_QUEUES.remove(player.getUUID());
        }

        @SubscribeEvent
        public static void onClone(PlayerEvent.Clone event) {
            Server.clearDashInvulnerability(event.getEntity().getUUID());
            Server.DASH_QUEUES.remove(event.getEntity().getUUID());
        }

        @SubscribeEvent
        public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
            var playerId = event.getEntity().getUUID();
            Server.clearDashInvulnerability(playerId);
            Server.clearAutoEscapeCooldown(playerId);
            Server.DASH_QUEUES.remove(playerId);
            Server.LAST_DASH.remove(playerId);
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
            return PacketTypes.FLASHING_TOGGLE.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class DashPacket extends Packet<ServerGamePacketListenerImpl, DashPacket> {
        public static final StreamCodec<ByteBuf, DashPacket> CODEC = ByteBufCodecs.VAR_INT.map(
                ordinal -> new DashPacket(Direction.values()[Mth.clamp(
                        ordinal, 0, Direction.values().length - 1)]),
                packet -> packet.direction.ordinal()
        );
        private final Direction direction;

        public DashPacket(Direction direction) {
            this.direction = direction;
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, DashPacket> getPacketType() {
            return PacketTypes.FLASHING_DASH.get();
        }
    }
}
