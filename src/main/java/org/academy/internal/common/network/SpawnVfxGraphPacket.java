package org.academy.internal.common.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.client.render.graph.type.Value;
import org.academy.api.client.render.vfxgraph.runtime.ActiveEffect;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.api.server.util.ServerPlayerUtil;
import org.academy.api.client.render.vfx.VfxContexts;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.client.network.ClientReceiveContext;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Clientbound;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntFunction;
import java.util.function.Predicate;

public final class SpawnVfxGraphPacket implements Clientbound {
    private static final StreamCodec<ByteBuf, Map<String, Float>> PARAM_CODEC =
            ByteBufCodecs.map((IntFunction<Map<String, Float>>) HashMap::new,
                    ByteBufCodecs.STRING_UTF8, ByteBufCodecs.FLOAT, 16);
    public static final StreamCodec<ByteBuf, SpawnVfxGraphPacket> CODEC = StreamCodec.of(
            (buffer, packet) -> {
                Identifier.STREAM_CODEC.encode(buffer, packet.assetId);
                Vec3.STREAM_CODEC.encode(buffer, packet.position);
                Vec3.STREAM_CODEC.encode(buffer, packet.direction);
                Vec3.STREAM_CODEC.encode(buffer, packet.localXDirection);
                ByteBufCodecs.VAR_INT.encode(buffer, packet.followEntityId);
                ByteBufCodecs.FLOAT.encode(buffer, packet.scale);
                ByteBufCodecs.FLOAT.encode(buffer, packet.lifetimeSeconds);
                PARAM_CODEC.encode(buffer, packet.floatParams);
                packet.source.ifPresent(source -> source.write(buffer));
            },
            buffer -> new SpawnVfxGraphPacket(
                    Identifier.STREAM_CODEC.decode(buffer),
                    Vec3.STREAM_CODEC.decode(buffer),
                    Vec3.STREAM_CODEC.decode(buffer),
                    Vec3.STREAM_CODEC.decode(buffer),
                    ByteBufCodecs.VAR_INT.decode(buffer),
                    ByteBufCodecs.FLOAT.decode(buffer),
                    ByteBufCodecs.FLOAT.decode(buffer),
                    PARAM_CODEC.decode(buffer), GraphPlayback.read(buffer)
            )
    );
    private static final Logger LOGGER = AcademyCraft.getLogger();
    private static final double BROADCAST_RANGE = 96.0;
    private static boolean clientInitialized;

    private final Identifier assetId;
    private final Vec3 position;
    private final Vec3 direction;
    private final Vec3 localXDirection;
    private final int followEntityId;
    private final float scale;
    private final float lifetimeSeconds;
    private final Map<String, Float> floatParams;
    private final Optional<GraphPlayback> source;

    SpawnVfxGraphPacket(Identifier assetId, Vec3 position, Vec3 direction, int followEntityId,
                        float scale, float lifetimeSeconds, Map<String, Float> floatParams) {
        this(assetId, position, direction, Vec3.ZERO, followEntityId,
                scale, lifetimeSeconds, floatParams);
    }

    SpawnVfxGraphPacket(Identifier assetId, Vec3 position, Vec3 direction, Vec3 localXDirection,
                        int followEntityId, float scale, float lifetimeSeconds, Map<String, Float> floatParams) {
        this(assetId, position, direction, localXDirection, followEntityId, scale, lifetimeSeconds, floatParams, Optional.empty());
    }

    private SpawnVfxGraphPacket(Identifier assetId, Vec3 position, Vec3 direction, Vec3 localXDirection,
                                int followEntityId, float scale, float lifetimeSeconds,
                                Map<String, Float> floatParams, Optional<GraphPlayback> source) {
        this.source = source;
        this.assetId = assetId;
        this.position = position;
        this.direction = direction;
        this.localXDirection = localXDirection;
        this.followEntityId = followEntityId;
        this.scale = scale;
        this.lifetimeSeconds = lifetimeSeconds;
        this.floatParams = Map.copyOf(floatParams);
    }

    public static void initClient() {
        if (clientInitialized) return;
        clientInitialized = true;
        MisakaNetworkClient.NETWORK_MANAGER.register(Client.class);
        VfxContexts.onWorldReset(Client.REVISIONS::clear);
    }

    public static void broadcast(ServerLevel level, Identifier assetId, Vec3 position) {
        broadcast(level, assetId, position, new Vec3(0, 1, 0), -1, 1f, 3f, Map.of());
    }

    public static void broadcast(ServerLevel level, Identifier assetId, Vec3 position,
                                 int followEntityId, float scale, Map<String, Float> floatParams) {
        broadcast(level, assetId, position, new Vec3(0, 1, 0),
                followEntityId, scale, 3f, floatParams);
    }

    public static void broadcast(ServerLevel level, Identifier assetId, Vec3 position,
                                 Vec3 direction, int followEntityId, float scale, float lifetimeSeconds,
                                 Map<String, Float> floatParams) {
        broadcast(level, assetId, position, direction, Vec3.ZERO,
                followEntityId, scale, lifetimeSeconds, floatParams);
    }

    public static void broadcast(ServerLevel level, Identifier assetId, Vec3 position,
                                 Vec3 direction, Vec3 localXDirection, int followEntityId, float scale,
                                 float lifetimeSeconds, Map<String, Float> floatParams) {
        broadcast(level, assetId, position, direction, localXDirection, followEntityId, scale,
                lifetimeSeconds, floatParams, observer -> true);
    }

    public static void broadcast(ServerLevel level, Identifier assetId, Vec3 position,
                                 Vec3 direction, Vec3 localXDirection, int followEntityId, float scale,
                                 float lifetimeSeconds, Map<String, Float> floatParams, Predicate<ServerPlayer> canSee) {
        broadcast(level, new SpawnVfxGraphPacket(assetId, position, direction, localXDirection,
                followEntityId, scale, lifetimeSeconds, floatParams), Optional.empty(), canSee);
    }

    public static void broadcastRefresh(ServerLevel level, Identifier assetId, Vec3 position, Vec3 direction,
                                        int followEntityId, float scale, float lifetimeSeconds,
                                        Map<String, Float> floatParams, long cast, long revision) {
        var expiresAt = level.getGameTime() + Math.max(1L, (long) Math.ceil(lifetimeSeconds * 20f));
        var refresh = new GraphPlayback.Refresh(cast, revision, expiresAt);
        broadcast(level, new SpawnVfxGraphPacket(assetId, position, direction, followEntityId,
                scale, lifetimeSeconds, floatParams), Optional.of(refresh), observer -> true);
    }

    private static void broadcast(ServerLevel level, SpawnVfxGraphPacket request,
                                  Optional<GraphPlayback.Refresh> refresh, Predicate<ServerPlayer> canSee) {
        var follow = request.followEntityId < 0 ? null : level.getEntity(request.followEntityId);
        if (request.followEntityId >= 0 && (follow == null || follow.isRemoved())) return;
        var packet = request.from(new GraphPlayback(level.dimension().identifier(),
                Optional.ofNullable(follow).map(Entity::getUUID), refresh));
        var broadcastRange = BROADCAST_RANGE + Math.clamp(packet.scale, 0.0, 128.0);
        var rangeSquared = broadcastRange * broadcastRange;
        MisakaNetworkServer.broadcast(level.players(), observer -> ServerPlayerUtil.isOnline(observer)
                && packet.distanceToEffectSquared(observer.position()) <= rangeSquared && canSee.test(observer), packet);
    }

    public static void send(ServerPlayer observer, Identifier assetId, Vec3 position,
                            Vec3 direction, float scale, float lifetimeSeconds, Map<String, Float> floatParams) {
        MisakaNetworkServer.send(observer, new SpawnVfxGraphPacket(assetId, position, direction,
                -1, scale, lifetimeSeconds, floatParams).from(new GraphPlayback(
                observer.level().dimension().identifier(), Optional.empty(), Optional.empty())));
    }

    private static boolean valid(SpawnVfxGraphPacket packet) {
        if (packet.assetId == null || packet.position == null || packet.direction == null
                || packet.localXDirection == null) return false;
        if (!Double.isFinite(packet.position.x) || !Double.isFinite(packet.position.y)
                || !Double.isFinite(packet.position.z)) {
            return false;
        }
        if (!Double.isFinite(packet.direction.x) || !Double.isFinite(packet.direction.y)
                || !Double.isFinite(packet.direction.z)) {
            return false;
        }
        if (!Double.isFinite(packet.localXDirection.x) || !Double.isFinite(packet.localXDirection.y)
                || !Double.isFinite(packet.localXDirection.z)) {
            return false;
        }
        if (!Float.isFinite(packet.scale) || packet.scale <= 0f) return false;
        if (!Float.isFinite(packet.lifetimeSeconds) || packet.lifetimeSeconds <= 0f) return false;
        for (var v : packet.floatParams.values()) {
            if (!Float.isFinite(v)) return false;
        }
        return true;
    }

    static Quaternionf orientedRotation(Vec3 direction, @Nullable Vec3 localXDirection) {
        var forward = new Vector3f((float) direction.x, (float) direction.y, (float) direction.z);
        if (forward.lengthSquared() < 1.0e-6f) forward.set(0f, 1f, 0f);
        forward.normalize();
        var rotation = new Quaternionf().rotationTo(new Vector3f(0f, 1f, 0f), forward);
        if (localXDirection == null || localXDirection.lengthSqr() < 1.0e-8) return rotation;

        var targetRight = new Vector3f((float) localXDirection.x,
                (float) localXDirection.y, (float) localXDirection.z);
        targetRight.sub(new Vector3f(forward).mul(targetRight.dot(forward)));
        if (targetRight.lengthSquared() < 1.0e-6f) return rotation;
        targetRight.normalize();

        var baseRight = rotation.transform(new Vector3f(1f, 0f, 0f));
        var cross = new Vector3f(baseRight).cross(targetRight);
        var angle = (float) Math.atan2(forward.dot(cross), baseRight.dot(targetRight));
        return new Quaternionf().fromAxisAngleRad(forward, angle).mul(rotation).normalize();
    }

    Optional<GraphPlayback> source() {
        return source;
    }

    SpawnVfxGraphPacket from(GraphPlayback source) {
        return new SpawnVfxGraphPacket(assetId, position, direction, localXDirection, followEntityId, scale,
                lifetimeSeconds, floatParams, Optional.of(source));
    }

    public Identifier assetId() {
        return assetId;
    }

    public Vec3 position() {
        return position;
    }

    public Vec3 direction() {
        return direction;
    }

    public Vec3 localXDirection() {
        return localXDirection;
    }

    public int followEntityId() {
        return followEntityId;
    }

    public float scale() {
        return scale;
    }

    public float lifetimeSeconds() {
        return lifetimeSeconds;
    }

    public Map<String, Float> floatParams() {
        return floatParams;
    }

    double distanceToEffectSquared(Vec3 observer) {
        var length = floatParams.getOrDefault("length", 0f) * (double) scale;
        if (!Double.isFinite(length) || length <= 0 || direction.lengthSqr() < 1.0e-8)
            return observer.distanceToSqr(position);
        var axis = direction.normalize();
        var along = Math.clamp(observer.subtract(position).dot(axis), 0, length);
        return observer.distanceToSqr(position.add(axis.scale(along)));
    }

    public static final class Client {
        private static final GraphPlayback.Tracker REVISIONS = new GraphPlayback.Tracker(16384);

        private Client() {
        }

        public static void spawn(Identifier assetId, Vec3 position, Vec3 direction, float scale, float lifetime,
                                 Map<String, Float> parameters) {
            play(new SpawnVfxGraphPacket(assetId, position, direction, -1, scale, lifetime, parameters));
        }

        @SubscribePacket
        public static void handle(SpawnVfxGraphPacket packet, ClientReceiveContext received) {
            if (received.listener() == Minecraft.getInstance().getConnection()) play(packet);
        }

        private static void play(SpawnVfxGraphPacket packet) {
            if (!valid(packet)) return;
            var minecraft = Minecraft.getInstance();
            if (minecraft.level == null) return;
            try {
                var manager = VfxGraphManager.INSTANCE;
                var follow = packet.followEntityId >= 0 ? minecraft.level.getEntity(packet.followEntityId) : null;
                if (packet.followEntityId >= 0 && (follow == null || follow.isRemoved())) return;
                var dimension = minecraft.level.dimension().identifier();
                var subject = Optional.ofNullable(follow).map(Entity::getUUID);
                var refresh = packet.source.flatMap(GraphPlayback::refresh);
                var instance = packet.floatParams.get("instance_id");
                if (refresh.isEmpty() && instance != null
                        && (instance < 0 || instance > 0xFFFFFF || instance != instance.intValue())) return;
                if (packet.source.isPresent() && !REVISIONS.accept(packet.assetId, packet.source.orElseThrow(),
                        dimension, subject, minecraft.level.getGameTime())) return;
                ActiveEffect effect;
                if (refresh.isPresent() || instance != null) {
                    var owner = subject.map(Object::toString).orElse("world");
                    var id = refresh.isPresent() ? "cast:" + refresh.orElseThrow().cast() : "legacy:" + instance.intValue();
                    var refreshKey = dimension + ":" + owner + ":" + id;
                    effect = manager.spawnOrRefresh(packet.assetId, packet.position.toVector3f(), refreshKey);
                    effect.follow(follow);
                } else if (follow != null) {
                    effect = manager.spawnFollow(packet.assetId, follow);
                } else {
                    effect = manager.spawn(packet.assetId,
                            new Vector3f((float) packet.position.x, (float) packet.position.y, (float) packet.position.z));
                }
                effect.setScale(packet.scale);
                if (packet.scale >= 8f) effect.setAlwaysVisible(true);
                var boundsRadius = packet.floatParams.getOrDefault("bounds_radius", 0f) * packet.scale;
                if (boundsRadius > 0) {

                    effect.bindFrame((active, camera, partialTick) -> {
                        active.setCullingSphere(active.position(), boundsRadius);
                        return follow == null || follow.isAlive();
                    });
                }
                effect.setRotation(orientedRotation(packet.direction, packet.localXDirection));
                effect.setGameTimeLifetimeSeconds(packet.lifetimeSeconds);
                if (!packet.floatParams.containsKey("time")) effect.bindGameTime("time");
                var length = packet.floatParams.getOrDefault("length", 0f) * packet.scale;
                if (length > 0 && packet.direction.lengthSqr() > 1.0e-8) {
                    var center = packet.position.add(packet.direction.normalize().scale(length * 0.5f));
                    effect.setCullingSphere(center.toVector3f(), length * 0.5f + 8 * packet.scale);
                    effect.setMinimumFarPlane(Math.max(256, length + 64));
                }
                for (var entry : packet.floatParams.entrySet()) {
                    var value = entry.getValue();
                    effect.bind(entry.getKey(), () -> Value.of(value));
                }

                effect.bind("view_first_person", () -> Value.of(minecraft.options.getCameraType().isFirstPerson() ? 1f : 0f));
            } catch (Exception e) {

                LOGGER.debug("Unable to spawn vfx graph {}", packet.assetId, e);
            }
        }
    }
}
