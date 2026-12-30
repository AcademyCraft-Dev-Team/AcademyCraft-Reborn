package org.academy.internal.server.time;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.academy.AcademyCraft;
import org.academy.api.server.time.TemporalChannel;
import org.academy.api.server.time.TemporalField;
import org.academy.api.server.time.TemporalScope;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.network.TemporalEntityState;
import org.academy.internal.common.network.TemporalEntityState.Anchor;
import org.academy.internal.common.network.TemporalEntityState.Sample;
import org.academy.internal.common.network.TemporalClockState;
import org.academy.internal.common.network.TemporalVisualFields;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class TemporalEntityTracking {
    private final TemporalRuntime runtime;
    private final Map<Entity, TemporalEntityState.Anchor> frozen = new IdentityHashMap<>();
    private final Map<Entity, Double> scaled = new IdentityHashMap<>();
    private final Map<Entity, Sample> samples = new IdentityHashMap<>();
    private Map<ResourceKey<Level>, List<TemporalField>> boundaries = Map.of();
    private List<TemporalField> visualFields = List.of();
    private List<TemporalField> clockFields = List.of();
    private boolean visualFieldsDirty;
    private boolean clockFieldsDirty;
    private boolean refreshScaled;

    TemporalEntityTracking(TemporalRuntime runtime) {
        this.runtime = runtime;
    }

    void fieldsChanged(Iterable<TemporalField> fields) {
        var dimensions = new HashMap<ResourceKey<Level>, List<TemporalField>>();
        var visual = new ArrayList<TemporalField>();
        var clocks = new ArrayList<TemporalField>();
        for (var field : fields) {
            if (field.scale() == 0.0D && field.channels().contains(TemporalChannel.ENTITY)
                    && field.scope() instanceof TemporalScope.Sphere sphere) {
                dimensions.computeIfAbsent(sphere.dimension(), ignored -> new ArrayList<>()).add(field);
            }
            if (visualChannels(field) != 0 && !(field.scope() instanceof TemporalScope.Entities) && field.scale() != 1.0D) {
                visual.add(field);
            }
            if ((field.scope() instanceof TemporalScope.Save || field.scope() instanceof TemporalScope.Dimension)
                    && (field.channels().contains(TemporalChannel.LEVEL_CLOCK)
                    || field.channels().contains(TemporalChannel.SERVER_CLOCK)
                    || field.channels().contains(TemporalChannel.CLIENT_CLOCK))) {
                clocks.add(field);
            }
        }
        boundaries = dimensions;
        refreshScaled = true;
        if (!clockFields.equals(clocks)) {
            clockFields = List.copyOf(clocks);
            clockFieldsDirty = true;
        }
        if (!visualFields.equals(visual)) {
            visualFields = List.copyOf(visual);
            visualFieldsDirty = true;
        }
    }

    static boolean canSend(ServerPlayer player, CustomPacketPayload.Type<?> type) {
        var connection = player.connection;
        return connection != null && connection.isAcceptingMessages() && connection.hasChannel(type);
    }

    void flushClocks(List<ServerPlayer> players, boolean periodic) {
        if (!periodic && !clockFieldsDirty) return;
        clockFieldsDirty = false;
        var packets = new HashMap<ServerLevel, TemporalClockState>();
        for (var player : players) {
            if (canSend(player, TemporalClockState.TYPE)) {
                PacketDistributor.sendToPlayer(player, packets.computeIfAbsent(player.level(), this::clockPacket));
            }
        }
    }

    private TemporalClockState clockPacket(ServerLevel level) {
        return new TemporalClockState(level.dimension().identifier(), level.getGameTime(),
                runtime.serverClockTime(level.getServer().overworld().getGameTime()),
                runtime.effectiveScale(level, TemporalChannel.LEVEL_CLOCK),
                runtime.effectiveScale(level, TemporalChannel.SERVER_CLOCK),
                runtime.effectiveScale(level, TemporalChannel.CLIENT_CLOCK));
    }

    void flushVisualFields(List<ServerPlayer> players) {
        if (!visualFieldsDirty) return;
        visualFieldsDirty = false;
        var packets = new HashMap<ResourceKey<Level>, TemporalVisualFields>();
        for (var player : players) {
            if (canSend(player, TemporalVisualFields.TYPE)) {
                PacketDistributor.sendToPlayer(player, packets.computeIfAbsent(player.level().dimension(), this::visualPacket));
            }
        }
    }

    private TemporalVisualFields visualPacket(ResourceKey<Level> dimension) {
        var fields = new ArrayList<TemporalVisualFields.Field>();
        for (var field : visualFields) {
            int channels = visualChannels(field);
            switch (field.scope()) {
                case TemporalScope.Save ignored -> fields.add(new TemporalVisualFields.Field(channels, field.scale(), 0, 0, 0, 0));
                case TemporalScope.Dimension scoped -> {
                    if (scoped.dimension().equals(dimension)) {
                        fields.add(new TemporalVisualFields.Field(channels, field.scale(), 0, 0, 0, 0));
                    }
                }
                case TemporalScope.Sphere sphere -> {
                    if (sphere.dimension().equals(dimension)) fields.add(new TemporalVisualFields.Field(
                            channels, field.scale(), sphere.center().x, sphere.center().y, sphere.center().z, sphere.radius()));
                }
                case TemporalScope.Entities ignored -> {}
            }
        }
        return new TemporalVisualFields(dimension.identifier(), List.copyOf(fields));
    }

    private static int visualChannels(TemporalField field) {
        var channels = field.channels();
        int mask = channels.contains(TemporalChannel.ENTITY) || channels.contains(TemporalChannel.CLIENT_VISUAL)
                ? TemporalVisualFields.PARTICLE : 0;
        if (channels.contains(TemporalChannel.BLOCK_ENTITY)) mask |= TemporalVisualFields.BLOCK_ENTITY;
        if (channels.contains(TemporalChannel.WEATHER_AND_RAID)) mask |= TemporalVisualFields.WEATHER;
        return mask;
    }

    boolean isFrozen(Entity entity) {
        return !frozen.isEmpty() && frozen.containsKey(entity);
    }

    void update(Entity entity, double scale) {
        if (scale != 0.0D) {
            if (scale == 1.0D && frozen.isEmpty() && scaled.isEmpty()) return;
            var previousAnchor = frozen.remove(entity);
            if (scale == 1.0D) {
                samples.remove(entity);
                if (scaled.remove(entity) != null || previousAnchor != null) publish(entity, scale, null, null);
            } else {
                var previousRate = scaled.get(entity);
                if (previousRate == null || previousRate != scale) {
                    scaled.put(entity, scale);
                    publish(entity, scale, null, updateSample(entity, scale));
                }
            }
            return;
        }
        scaled.remove(entity);
        samples.remove(entity);
        var previous = frozen.get(entity);
        if (previous != null && previous.position().equals(entity.position())
                && previous.yaw() == entity.getYRot() && previous.pitch() == entity.getXRot()
                && previous.headYaw() == entity.getYHeadRot()
                && (!(entity instanceof LivingEntity living) || previous.bodyYaw() == living.yBodyRot)) return;
        var anchor = capture(entity);
        frozen.put(entity, anchor);
        publish(entity, scale, anchor, null);
    }

    private @Nullable Sample updateSample(Entity entity, double scale) {
        var sample = TemporalEntityState.capture(entity, scale);
        if (sample == null) samples.remove(entity);
        else samples.put(entity, sample);
        return sample;
    }

    void flushSamples() {
        for (var entry : scaled.entrySet()) {
            var entity = entry.getKey();
            double scale = entry.getValue();
            if (entity.isRemoved()) continue;
            var previous = samples.get(entity);
            var sample = updateSample(entity, scale);
            if (!Objects.equals(previous, sample)) publish(entity, scale, null, sample);
        }
    }

    void refreshFrozen() {
        if (refreshScaled) {
            refreshScaled = false;
            for (var entity : List.copyOf(scaled.keySet())) {
                if (entity.isRemoved()) {
                    scaled.remove(entity);
                    samples.remove(entity);
                } else {
                    update(entity, runtime.effectiveScale(entity, TemporalChannel.ENTITY));
                }
            }
        }
        if (frozen.isEmpty()) return;
        // A frozen entity may be outside the entity-ticking distance when its field expires.
        var iterator = frozen.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var entity = entry.getKey();
            if (entity.isRemoved()) {
                iterator.remove();
            } else {
                var scale = runtime.effectiveScale(entity, TemporalChannel.ENTITY);
                if (scale != 0.0D) {
                    iterator.remove();
                    update(entity, scale);
                    if (scale == 1.0D) publish(entity, scale, null, null);
                } else if (!entry.getValue().position().equals(entity.position())) {
                    var anchor = capture(entity);
                    entry.setValue(anchor);
                    publish(entity, scale, anchor, null);
                }
            }
        }
    }

    void clear() {
        frozen.clear();
        scaled.clear();
        samples.clear();
        boundaries = Map.of();
    }

    private static TemporalEntityState.Anchor capture(Entity entity) {
        return new TemporalEntityState.Anchor(entity.position(), entity.getYRot(), entity.getXRot(),
                entity instanceof LivingEntity living ? living.yBodyRot : entity.getYRot(), entity.getYHeadRot());
    }

    private static void publish(Entity entity, double scale, @Nullable Anchor anchor, @Nullable Sample sample) {
        var packet = TemporalEntityState.of(entity, scale, anchor, sample);
        PacketDistributor.sendToPlayersTrackingEntity(entity, packet);
        if (entity instanceof ServerPlayer player && canSend(player, TemporalEntityState.TYPE)) {
            PacketDistributor.sendToPlayer(player, packet);
        }
    }

    private static @Nullable TemporalEntityTracking get(Entity entity) {
        if (!(entity.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) return null;
        var context = (MinecraftServerContext) level.getServer();
        return context.hasAcademyCraftServer()
                ? ((TemporalRuntime) context.getAcademyCraftServer().getTemporalService()).entityTracking()
                : null;
    }

    public static boolean blockMotion(Entity entity) {
        var tracking = get(entity);
        return tracking != null && tracking.isFrozen(entity)
                && tracking.runtime.effectiveScale(entity, TemporalChannel.ENTITY) == 0.0D;
    }

    public static Vec3 clipMotion(Entity entity, Vec3 delta) {
        var tracking = get(entity);
        if (tracking == null || tracking.boundaries.isEmpty()) return delta;
        var fields = tracking.boundaries.get(entity.level().dimension());
        if (fields == null) return delta;
        double first = 1.0D;
        for (var field : fields) {
            var sphere = (TemporalScope.Sphere) field.scope();
            double entry = TemporalBoundaryMath.entry(entity.position(), delta, sphere.center(), sphere.radius());
            if (entry < first
                    && !tracking.runtime.isImmune(entity, field.pauseSource())
                    && !tracking.runtime.isRateImmune(entity, field.pauseSource())) {
                first = entry;
            }
        }
        return first == 1.0D ? delta : delta.scale(first);
    }

    public static void afterMove(Entity entity) {
        var tracking = get(entity);
        if (tracking == null || entity.isRemoved() || !tracking.boundaries.containsKey(entity.level().dimension())) return;
        tracking.update(entity, tracking.runtime.effectiveScale(entity, TemporalChannel.ENTITY));
    }

    public static boolean pausePassenger(Entity entity) {
        var tracking = get(entity);
        if (tracking == null) return false;
        var scale = tracking.runtime.effectiveScale(entity, TemporalChannel.ENTITY);
        tracking.update(entity, scale);
        return scale == 0.0D;
    }

    @SubscribeEvent
    public static void startTracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer viewer)
                || !canSend(viewer, TemporalEntityState.TYPE)) return;
        var entity = event.getTarget();
        var tracking = get(entity);
        if (tracking == null) return;
        double scale = tracking.runtime.effectiveScale(entity, TemporalChannel.ENTITY);
        tracking.update(entity, scale);
        if (scale == 1.0D) return;
        var anchor = tracking.frozen.get(entity);
        PacketDistributor.sendToPlayer(viewer, TemporalEntityState.of(entity, scale, anchor,
                TemporalEntityState.capture(entity, scale)));
    }

    @SubscribeEvent
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) sendVisualFields(player);
    }

    @SubscribeEvent
    public static void changeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) sendVisualFields(player);
    }

    private static void sendVisualFields(ServerPlayer player) {
        var tracking = get(player);
        if (tracking == null) return;
        if (canSend(player, TemporalClockState.TYPE)) {
            PacketDistributor.sendToPlayer(player, tracking.clockPacket(player.level()));
        }
        if (!tracking.visualFields.isEmpty() && canSend(player, TemporalVisualFields.TYPE)) {
            PacketDistributor.sendToPlayer(player, tracking.visualPacket(player.level().dimension()));
        }
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        var tracking = get(event.getEntity());
        if (tracking != null) {
            tracking.frozen.remove(event.getEntity());
            tracking.scaled.remove(event.getEntity());
            tracking.samples.remove(event.getEntity());
        }
    }
}
