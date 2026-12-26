package org.academy.internal.server.terminal;

import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.academy.AcademyCraft;
import org.academy.internal.common.entitycontrol.ImagineBreakerHealthAccess;
import org.academy.api.common.entitycontrol.ControlApplyException;
import org.academy.api.common.entitycontrol.ControlDirective;
import org.academy.api.common.entitycontrol.ControlRejectionReason;
import org.academy.api.common.entitycontrol.ControlRequest;
import org.academy.api.common.entitycontrol.MentalControlApi;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalChannel;
import org.academy.api.server.time.TemporalField;
import org.academy.api.server.time.TemporalFieldLease;
import org.academy.api.server.time.TemporalPauseSource;
import org.academy.api.server.time.TemporalScale;
import org.academy.api.server.time.TemporalScope;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.academy.internal.common.network.ControlTerminalPackets.Action;
import org.academy.internal.common.network.ControlTerminalPackets.Ai;
import org.academy.internal.common.network.ControlTerminalPackets.Mode;
import org.academy.internal.common.network.ControlTerminalPackets.Request;
import org.academy.internal.common.network.ControlTerminalPackets.RewindRequest;
import org.academy.internal.common.network.ControlTerminalPackets.State;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.entity.misaka.protection.MisakaLifecycleGuard;
import org.academy.internal.common.world.item.Items;
import org.academy.internal.server.entity.EntityExecutionRuntime;
import org.academy.internal.server.entity.EntityExecutionWorldCleanup;
import org.academy.internal.server.entity.EntityExecutionWorldCleanup.IndexedTarget;
import org.academy.internal.server.world.level.storage.MisakaSisterRoster;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@EventBusSubscriber
public final class ControlTerminal {
    static final int NORMAL_RATE = 100;
    static final int MAX_RATE = (int) (TemporalScale.DEFAULT_MAX_SCALE * NORMAL_RATE);
    private static final double RANGE = 48;
    private static final Identifier STUPOR = AcademyCraft.academy("control_terminal_stupor");
    private static final Identifier IMPRESSION = AcademyCraft.academy("control_terminal_impression");
    private static final Identifier HOSTILITY = AcademyCraft.academy("control_terminal_hostility");
    private static final Set<TemporalChannel> ENTITY_CHANNELS =
            Set.of(TemporalChannel.ENTITY, TemporalChannel.ACADEMY_SCHEDULER, TemporalChannel.CLIENT_VISUAL);
    private static final Map<MinecraftServer, RuntimeState> SERVERS = new IdentityHashMap<>();
    private static final ThreadLocal<@Nullable Removal> REMOVAL = new ThreadLocal<>();

    private ControlTerminal() {}

    public static boolean canUse(ServerPlayer player) {
        return player.isAlive()
                && hasPermission(player)
                && (player.getMainHandItem().is(Items.ACADEMY_CONTROL_TERMINAL)
                    || player.getOffhandItem().is(Items.ACADEMY_CONTROL_TERMINAL));
    }

    private static boolean hasPermission(ServerPlayer player) {
        return Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS).test(player.createCommandSourceStack());
    }

    public static boolean bypassesMentalProtection(ServerPlayer actor, Identifier source) {
        if (!STUPOR.equals(source) && !IMPRESSION.equals(source) && !HOSTILITY.equals(source)) return false;
        var state = SERVERS.get(actor.level().getServer());
        var setting = state == null ? null : state.players.get(actor.getUUID());
        return setting != null && setting.bypassProtection && hasPermission(actor);
    }

    public static void handle(ServerPlayer player, Request packet) {
        if (!canUse(player)) {
            message(player, "permission");
            return;
        }
        var server = player.level().getServer();
        var state = SERVERS.computeIfAbsent(server, RuntimeState::new);
        var setting = state.players.computeIfAbsent(player.getUUID(), id -> new Settings());
        switch (packet.action()) {
            case OPEN -> send(player, setting, state, true);
            case CONFIGURE -> {
                var faction = packet.faction().strip();
                if (setting.mode != packet.mode() || setting.ai != packet.ai()
                        || setting.group != packet.group()) setting.first = null;
                setting.mode = packet.mode();
                setting.ai = packet.ai();
                setting.drops = packet.drops();
                setting.group = packet.group();
                setting.bypassProtection = packet.bypassProtection();
                setting.faction = state.data.hasFaction(faction) ? faction : "";
                int step = Math.clamp(packet.step(), 1, MAX_RATE);
                if (setting.mode == Mode.DIMENSION_TIME) setting.dimensionStep = step;
                if (setting.mode == Mode.ENTITY_TIME) setting.entityStep = step;
                send(player, setting, state, false);
            }
            case LEFT, RIGHT -> {
                int tick = server.getTickCount();
                if (setting.lastClick == tick) return;
                setting.lastClick = tick;
                click(player, setting, state, packet.action() == Action.LEFT);
            }
            case RESET -> {
                if (setting.mode == Mode.DIMENSION_TIME) {
                    state.setDimension(player.level().dimension().identifier(), NORMAL_RATE);
                    send(player, setting, state, false);
                    message(player, "rate", player.level().dimension().identifier().toString(), formatRate(NORMAL_RATE));
                }
            }
            case REMOVE -> {
                if (setting.mode != Mode.REMOVE || packet.target().isBlank()) return;
                var target = findRemovalTarget(server, packet.target());
                if (target == null) message(player, "missing");
                else remove(player, target, setting.drops);
            }
            case TELEPORT, FOLLOW -> {
                if (setting.mode == Mode.TELEPORT) teleport(player, packet);
            }
            case ADD_FACTION, DELETE_FACTION -> {
                if (setting.mode != Mode.AI || setting.ai != Ai.FACTION) return;
                String name = packet.faction().strip();
                boolean added = packet.action() == Action.ADD_FACTION;
                boolean done = added ? state.data.addFaction(name) : state.data.deleteFaction(name);
                if (done) setting.faction = added ? name : "";
                send(player, setting, state, false);
                message(player, done ? "saved" : "invalid_faction");
            }
        }
    }

    public static void handle(ServerPlayer player, RewindRequest packet) {
        if (!canUse(player)) return;
        var state = SERVERS.get(player.level().getServer());
        var setting = state == null ? null : state.players.get(player.getUUID());
        if (setting != null && setting.mode == Mode.REWIND) setting.rewind.handle(player, packet);
    }

    private static void click(ServerPlayer player, Settings setting, RuntimeState state, boolean left) {
        if (setting.mode == Mode.REWIND) {
            setting.rewind.click(player, left);
            return;
        }
        if (setting.mode == Mode.DIMENSION_TIME) {
            var dimension = player.level().dimension().identifier();
            int rate = adjustedRate(state.data.rate(dimension), setting.dimensionStep, left);
            state.setDimension(dimension, rate);
            message(player, "rate", dimension.toString(), formatRate(rate));
            return;
        }
        if (setting.mode == Mode.TELEPORT || left && setting.mode != Mode.ENTITY_TIME) return;
        var target = aimed(player, setting.mode == Mode.REMOVE);
        if (target == null) {
            message(player, "missing");
            return;
        }
        var entity = target.entity();
        switch (setting.mode) {
            case ENTITY_TIME -> {
                var id = entity.getUUID();
                var current = state.entityRates.remove(id);
                int rate = adjustedRate(current == null ? NORMAL_RATE : current.rate, setting.entityStep, left);
                if (current != null) current.lease.close();
                if (rate != NORMAL_RATE) {
                    var field = TemporalField.scale(TemporalScope.entities(Set.of(id)), ENTITY_CHANNELS, scale(rate));
                    state.entityRates.put(id, new RateLease(rate, TemporalApi.get(player).acquireField(field)));
                }
                message(player, "rate", entity.getDisplayName(), formatRate(rate));
            }
            case AI -> {
                if (entity instanceof LivingEntity living) control(player, living, setting, state.data);
                else message(player, "unsupported");
            }
            case REMOVE -> remove(player, target, setting.drops);
            default -> { }
        }
    }

    static int adjustedRate(int current, int step, boolean lower) {
        return Math.clamp(current + (lower ? -step : step), 0, MAX_RATE);
    }

    public static boolean shareFaction(Entity first, Entity second) {
        if (!(first.level() instanceof ServerLevel level) || second.level() != level) return false;
        var state = SERVERS.get(level.getServer());
        if (state == null) return false;
        var faction = state.data.faction(first.getUUID());
        return !faction.isEmpty() && faction.equals(state.data.faction(second.getUUID()));
    }

    private static double scale(int rate) {
        return (double) rate / NORMAL_RATE;
    }

    private static String formatRate(int rate) {
        return String.format(Locale.ROOT, "%.2f", scale(rate));
    }

    private static void control(ServerPlayer actor, LivingEntity subject, Settings setting, ControlTerminalData data) {
        var server = actor.level().getServer();
        switch (setting.ai) {
            case STUPOR -> reportControl(actor, subject, apply(actor, subject, STUPOR, new ControlDirective.FreezeAi()));
            case IMPRESSION -> reportControl(actor, subject,
                    apply(actor, subject, IMPRESSION, new ControlDirective.ImpressionAlliance()));
            case FACTION -> {
                String faction = data.hasFaction(setting.faction) ? setting.faction : "";
                data.assign(subject.getUUID(), faction);
                message(actor, "faction", subject.getDisplayName(),
                        faction.isEmpty() ? Component.translatable("screen.academy.control_terminal.no_faction") : faction);
            }
            case RELEASE -> {
                for (var source : List.of(STUPOR, IMPRESSION, HOSTILITY)) {
                    MentalControlApi.releaseByControllerSourceAndSubject(server, actor.getUUID(), source, subject.getUUID());
                }
                setting.first = null;
                message(actor, "applied", subject.getDisplayName());
            }
            case MISIDENTIFICATION -> {
                if (setting.first == null) {
                    setting.first = subject.getUUID();
                    message(actor, "first", subject.getDisplayName());
                    return;
                }
                var first = actor.level().getEntity(setting.first);
                setting.first = null;
                if (!(first instanceof LivingEntity a) || !a.isAlive() || a == subject) {
                    message(actor, "missing");
                    return;
                }
                var left = group(actor.level(), a, setting.group, data);
                var right = group(actor.level(), subject, setting.group, data);
                if (left.contains(subject) || right.contains(a)) {
                    message(actor, "same_faction");
                    return;
                }
                int affected = antagonize(actor, left, right) + antagonize(actor, right, left);
                if (affected == 0) message(actor, "unsupported");
                else message(actor, "hostile", affected);
            }
        }
    }

    private static boolean apply(ServerPlayer actor, LivingEntity subject, Identifier source, ControlDirective directive) {
        try {
            return MentalControlApi.apply(ControlRequest.permanent(actor, subject, source, Integer.MAX_VALUE, directive))
                    .isEffective();
        } catch (ControlApplyException rejected) {
            if (rejected.reason() == ControlRejectionReason.ADAPTER_ERROR) {
                AcademyCraft.LOGGER.warn("Control terminal adapter failed for {}", subject.getUUID(), rejected);
            }
            return false;
        }
    }

    private static void reportControl(ServerPlayer player, LivingEntity entity, boolean applied) {
        message(player, applied ? "applied" : "unsupported", entity.getDisplayName());
    }

    private static List<LivingEntity> group(ServerLevel level, LivingEntity picked, boolean expand, ControlTerminalData data) {
        String name = data.faction(picked.getUUID());
        if (!expand || name.isEmpty()) return List.of(picked);
        var group = new ArrayList<LivingEntity>();
        for (var entity : level.getAllEntities()) {
            if (entity instanceof LivingEntity living && living.isAlive()
                    && name.equals(data.faction(living.getUUID()))) group.add(living);
        }
        return group;
    }

    private static int antagonize(ServerPlayer actor, List<LivingEntity> subjects, List<LivingEntity> opponents) {
        int count = 0;
        for (var subject : subjects) {
            for (var opponent : opponents.stream()
                    .sorted(Comparator.comparingDouble(subject::distanceToSqr)).toList()) {
                if (apply(actor, subject, HOSTILITY, new ControlDirective.ForceTarget(opponent.getUUID()))) {
                    count++;
                    break;
                }
            }
        }
        return count;
    }

    private static void remove(ServerPlayer actor, IndexedTarget picked, boolean drops) {
        var target = picked.entity();
        var level = (ServerLevel) target.level();
        var title = target.getDisplayName();
        var originalScope = REMOVAL.get();
        REMOVAL.set(new Removal(actor, target, level, drops));
        boolean success;
        try {
            boolean reflected = target instanceof ServerPlayer player && VectorReflection.Server.isActive(player)
                    || target instanceof LivingEntity living && org.academy.internal.common.ability.accelerator.reflection.ActorVectorReflection.active(living);
            attemptStage(target, () -> target.kill(level));
            if (target instanceof LivingEntity living) {
                attemptStage(target, () -> EntityControlApi.forceSetTrueHealth(living, 0));
                if (reflected && target instanceof ImagineBreakerHealthAccess access) {
                    attemptStage(target, () -> access.imaginebreaker(Float.MAX_VALUE));
                }
                success = EntityExecutionRuntime.completeTerminalRemoval(actor, living, level.damageSources().genericKill(),
                        picked.indexedId());
                if (success && living instanceof MisakaSisterEntity sister) {
                    MisakaLifecycleGuard.retireAfterTerminalRemoval(actor, sister);
                    MisakaSisterRoster.get(level.getServer()).release(sister.getMisakaUuid());
                }
            } else {
                success = EntityExecutionWorldCleanup.clean(level, target, picked.indexedId());
            }
        } finally {
            if (originalScope == null) REMOVAL.remove();
            else REMOVAL.set(originalScope);
        }
        message(actor, success ? "removed" : "remove_failed", title);
    }

    public static boolean authorizesRemoval(ServerPlayer actor, Entity target) {
        var removal = REMOVAL.get();
        return removal != null && removal.actor() == actor && removal.target() == target;
    }

    private static void attemptStage(Entity target, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException failure) {
            AcademyCraft.LOGGER.debug("Control terminal removal stage failed for {}", target.getUUID(), failure);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void suppressItemSpawns(EntityJoinLevelEvent event) {
        var removal = REMOVAL.get();
        if (removal != null && !removal.drops() && event.getLevel() == removal.level()
                && (event.getEntity() instanceof ItemEntity || event.getEntity() instanceof ExperienceOrb)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void suppressLivingDrops(LivingDropsEvent event) {
        var removal = REMOVAL.get();
        if (removal != null && !removal.drops() && event.getEntity() == removal.target()) event.setCanceled(true);
    }

    private static void teleport(ServerPlayer actor, Request request) {
        var server = actor.level().getServer();
        if (request.action() == Action.FOLLOW) {
            var destination = findTeleportTarget(server, request.target());
            if (destination == null) message(actor, "missing");
            else teleport(actor, actor, (ServerLevel) destination.level(), destination.position());
            return;
        }
        var id = Identifier.tryParse(request.dimension());
        var level = id == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
        var position = new Vec3(request.x(), request.y(), request.z());
        if (level == null || !validPosition(level, position)) {
            message(actor, "invalid_position");
            return;
        }
        var subject = request.target().isBlank() ? actor : findTeleportTarget(server, request.target());
        if (subject == null) message(actor, "missing");
        else teleport(actor, subject, level, position);
    }

    private static boolean validPosition(ServerLevel level, Vec3 position) {
        if (!Double.isFinite(position.x) || !Double.isFinite(position.y) || !Double.isFinite(position.z)
                || Math.abs(position.x) >= 30_000_000 || Math.abs(position.z) >= 30_000_000
                || Math.abs(position.y) >= 20_000_000) return false;
        return level.getWorldBorder().isWithinBounds(BlockPos.containing(position));
    }

    private static void teleport(ServerPlayer actor, Entity entity, ServerLevel level, Vec3 pos) {
        var moved = entity.teleport(new TeleportTransition(level, pos, Vec3.ZERO, entity.getYRot(),
                entity.getXRot(), Set.of(), TeleportTransition.PLACE_PORTAL_TICKET));
        if (moved == null) message(actor, "teleport_failed");
        else message(actor, "teleported", moved.getDisplayName(), level.dimension().identifier().toString());
    }

    static @Nullable IndexedTarget aimed(ServerPlayer player, boolean includeInactive) {
        var level = player.level();
        var start = player.getEyePosition();
        var end = level.clip(new ClipContext(start, start.add(player.getLookAngle().scale(RANGE)),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).getLocation();
        var bounds = new AABB(start, end).inflate(1.0);
        var candidates = includeInactive ? EntityExecutionWorldCleanup.scanLoadedBoxes(level, bounds)
                : level.getEntities(player, bounds, entity -> entity.isAlive() && !entity.isSpectator())
                        .stream().map(entity -> new IndexedTarget(entity, entity.getUUID())).toList();
        IndexedTarget best = null;
        double nearest = start.distanceToSqr(end);
        for (var candidate : candidates) {
            var entity = candidate.entity();
            if (entity == player) continue;
            var box = entity.getBoundingBox().inflate(0.15);
            var intersection = box.contains(start) ? start : box.clip(start, end).orElse(null);
            if (intersection != null && start.distanceToSqr(intersection) < nearest) {
                best = candidate;
                nearest = start.distanceToSqr(intersection);
            }
        }
        return best;
    }

    private static @Nullable IndexedTarget findRemovalTarget(MinecraftServer server, String selector) {
        var name = selector.strip();
        var uuid = parseUuid(name);
        IndexedTarget found = null;
        for (var level : server.getAllLevels()) {
            for (var candidate : EntityExecutionWorldCleanup.scanLoadedBoxes(level, null)) {
                var entity = candidate.entity();
                boolean matches = uuid != null
                        ? uuid.equals(candidate.indexedId()) || uuid.equals(entity.getUUID())
                        : entity.getName().getString().equalsIgnoreCase(name);
                if (!matches) continue;
                if (found != null) return null;
                found = candidate;
            }
        }
        return found;
    }

    private static @Nullable Entity findTeleportTarget(MinecraftServer server, String selector) {
        var name = selector.strip();
        if (name.isEmpty()) return null;
        var player = server.getPlayerList().getPlayerByName(name);
        if (player != null && player.isAlive()) return player;
        var uuid = parseUuid(name);
        Entity found = null;
        for (var level : server.getAllLevels()) {
            if (uuid != null) {
                var entity = level.getEntity(uuid);
                if (entity != null && entity.isAlive()) return entity;
                continue;
            }
            for (var entity : level.getAllEntities()) {
                if (!entity.isAlive() || !entity.getName().getString().equalsIgnoreCase(name)) continue;
                if (found != null) return null;
                found = entity;
            }
        }
        return found;
    }

    private static @Nullable UUID parseUuid(String input) {
        try {
            return UUID.fromString(input);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static void message(ServerPlayer player, String key, Object... arguments) {
        player.sendOverlayMessage(Component.translatable("message.academy.control_terminal." + key, arguments));
    }

    private static void send(ServerPlayer player, Settings setting, RuntimeState state, boolean open) {
        var server = player.level().getServer();
        var dimensions = server.levelKeys().stream().map(ResourceKey::identifier).sorted().toList();
        var dimension = player.level().dimension().identifier();
        PacketDistributor.sendToPlayer(player, new State(setting.mode, setting.ai, setting.dimensionStep,
                setting.entityStep, setting.drops, setting.group, setting.bypassProtection, setting.faction, state.data.factions(),
                dimensions, dimension, scale(state.data.rate(dimension)), player.getX(), player.getY(), player.getZ(), open));
        if (setting.mode == Mode.REWIND) setting.rewind.sync(player);
    }

    @SubscribeEvent
    public static void restoreRates(ServerTickEvent.Pre event) {
        SERVERS.computeIfAbsent(event.getServer(), RuntimeState::new);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            var state = SERVERS.get(player.level().getServer());
            if (state != null) state.players.remove(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        SERVERS.remove(event.getServer());
    }

    private record Removal(ServerPlayer actor, Entity target, ServerLevel level, boolean drops) {}
    private record RateLease(int rate, TemporalFieldLease lease) {}

    private static final class Settings {
        private Mode mode = Mode.DIMENSION_TIME;
        private final ControlTerminalRewind rewind = new ControlTerminalRewind();
        private Ai ai = Ai.STUPOR;
        private int dimensionStep = 10;
        private int entityStep = 10;
        private boolean drops = true;
        private boolean group;
        private boolean bypassProtection;
        private String faction = "";
        private @Nullable UUID first;
        private int lastClick = Integer.MIN_VALUE;
    }

    private static final class RuntimeState {
        private final MinecraftServer server;
        private final ControlTerminalData data;
        private final Map<UUID, Settings> players = new HashMap<>();
        private final Map<UUID, RateLease> entityRates = new HashMap<>();
        private final Map<Identifier, TemporalFieldLease> dimensionRates = new LinkedHashMap<>();

        private RuntimeState(MinecraftServer server) {
            this.server = server;
            data = ControlTerminalData.get(server);
            data.rates().forEach(this::replaceDimensionField);
        }

        private void setDimension(Identifier id, int rate) {
            replaceDimensionField(id, rate);
            data.setRate(id, rate);
        }

        private void replaceDimensionField(Identifier id, int rate) {
            var previous = dimensionRates.remove(id);
            if (previous != null) previous.close();
            if (rate == NORMAL_RATE) return;
            var scope = TemporalScope.dimension(ResourceKey.create(Registries.DIMENSION, id));
            var channels = java.util.EnumSet.copyOf(TemporalChannel.worldSimulation());
            channels.add(TemporalChannel.CLIENT_CLOCK);
            var field = new TemporalField(scope, channels, scale(rate),
                    TemporalPauseSource.CONTROL_TERMINAL_DIMENSION);
            dimensionRates.put(id, TemporalApi.get(server).acquireField(field));
        }
    }
}
