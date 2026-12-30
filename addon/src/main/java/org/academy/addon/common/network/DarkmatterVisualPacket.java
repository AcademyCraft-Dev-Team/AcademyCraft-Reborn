package org.academy.addon.common.network;

import org.academy.api.common.network.AcademyStreamCodecs;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.academy.addon.common.darkmatter.Darkmatter;
import org.academy.addon.common.darkmatter.RepairVisualParts;
import org.academy.addon.registry.AddonPacketTypes;
import org.academy.api.common.util.DirectionalArea;
import org.academy.api.server.util.ServerPlayerUtil;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

@PacketTarget(ThreadType.CLIENT)
public final class DarkmatterVisualPacket extends Packet<ClientPacketListener, DarkmatterVisualPacket> {

    public record SurfaceContact(Vec3 localOffset, Vec3 normal) {
        public SurfaceContact {
            if (localOffset == null || !Double.isFinite(localOffset.lengthSqr())
                    || localOffset.lengthSqr() > 128 * 128) throw new IllegalArgumentException("Invalid surface contact");
            normal = normalizedDirection(normal);
        }
    }

    public enum Kind {
        INTERFERENCE("darkmatter_interference", 12), CONTACT("darkmatter_light_contact", 4),
        REPAIR("darkmatter_repair", 8), DISASSEMBLE("darkmatter_disassemble", 13),
        GENERATION("darkmatter_generation", 8), ELIMINATION("darkmatter_elimination", 8),
        SHAPING("darkmatter_shaping", 13), PHASE_TUNING("darkmatter_phase_tuning", 8),
        SUMMON("darkmatter_creation_summon", 13), DISMISS("darkmatter_creation_dismiss", 13),
        CREATURE_CONTACT("darkmatter_creation_contact", 5), CUT("darkmatter_cut", 7),
        WING_STRIKE("darkmatter_wing_strike", 7);
        public final String graph;
        public final int leaseTicks;
        Kind(String graph, int leaseTicks) { this.graph = graph; this.leaseTicks = leaseTicks; }
    }
    private static final Kind[] KINDS = Kind.values();

    public static final StreamCodec<ByteBuf, DarkmatterVisualPacket> CODEC = StreamCodec.of((b, p) -> {
        ResourceLocation.STREAM_CODEC.encode(b, p.dimension);
        b.writeByte(p.kind.ordinal());
        ByteBufCodecs.VAR_INT.encode(b, p.entityId);
        b.writeBoolean(p.active);
        AcademyStreamCodecs.VEC3.encode(b, p.position);
        b.writeFloat(p.width); b.writeFloat(p.height); b.writeFloat(p.range);
        b.writeByte(p.parts); b.writeBoolean(p.finished); b.writeLong(p.seed);
        b.writeBoolean(p.area != null);
        if (p.area != null) {
            AcademyStreamCodecs.VEC3.encode(b, p.area.direction());
            b.writeDouble(p.area.first().radius()); b.writeDouble(p.area.first().minimumDot());
            b.writeDouble(p.area.second().radius()); b.writeDouble(p.area.second().minimumDot());
        }
        b.writeFloat(p.alpha); b.writeFloat(p.beta); b.writeFloat(p.gamma);
        ByteBufCodecs.VAR_INT.encode(b, p.variant);
        AcademyStreamCodecs.VEC3.encode(b, p.direction);
        if (p.kind == Kind.CUT || p.kind == Kind.WING_STRIKE) b.writeFloat(p.roll);
        if (p.kind == Kind.DISASSEMBLE) {
            b.writeBoolean(p.surfaceContact != null);
            if (p.surfaceContact != null) {
                AcademyStreamCodecs.VEC3.encode(b, p.surfaceContact.localOffset());
                AcademyStreamCodecs.VEC3.encode(b, p.surfaceContact.normal());
            }
        }
    }, b -> {
        var dimension = ResourceLocation.STREAM_CODEC.decode(b);
        int kind = b.readUnsignedByte();
        if (kind >= KINDS.length) throw new IllegalArgumentException("Invalid matter effect kind");
        int entity = ByteBufCodecs.VAR_INT.decode(b);
        boolean active = b.readBoolean();
        var position = AcademyStreamCodecs.VEC3.decode(b);
        float width = b.readFloat(), height = b.readFloat(), range = b.readFloat();
        int parts = b.readUnsignedByte(); boolean finished = b.readBoolean(); long seed = b.readLong();
        var area = b.readBoolean() ? new DirectionalArea(position, AcademyStreamCodecs.VEC3.decode(b),
                new DirectionalArea.Cone(b.readDouble(), b.readDouble()), new DirectionalArea.Cone(b.readDouble(), b.readDouble())) : null;
        float alpha = b.readFloat(), beta = b.readFloat(), gamma = b.readFloat();
        int variant = ByteBufCodecs.VAR_INT.decode(b);
        var direction = AcademyStreamCodecs.VEC3.decode(b);
        float roll = KINDS[kind] == Kind.CUT || KINDS[kind] == Kind.WING_STRIKE ? b.readFloat() : 0.0f;
        var contact = KINDS[kind] == Kind.DISASSEMBLE && b.readBoolean()
                ? new SurfaceContact(AcademyStreamCodecs.VEC3.decode(b), AcademyStreamCodecs.VEC3.decode(b)) : null;
        return new DarkmatterVisualPacket(dimension, KINDS[kind], entity, active, position,
                width, height, range, parts, finished, seed, area, alpha, beta, gamma, variant, direction, contact, roll);
    });

    public final ResourceLocation dimension;
    public final Kind kind;
    public final int entityId;
    public final boolean active, finished;
    public final Vec3 position;
    public final float width, height, range;
    public final int parts;
    public final long seed;
    public final @Nullable DirectionalArea area;
    public final float alpha, beta, gamma;
    public final int variant;
    public final Vec3 direction;
    public final float roll;
    public final @Nullable SurfaceContact surfaceContact;

    public DarkmatterVisualPacket(ResourceLocation dimension, Kind kind, int entityId, boolean active, Vec3 position,
                                  float width, float height, float range, int parts, boolean finished, long seed) {
        this(dimension, kind, entityId, active, position, width, height, range, parts, finished, seed, null);
    }

    public DarkmatterVisualPacket(ResourceLocation dimension, Kind kind, int entityId, boolean active, Vec3 position,
                                  float width, float height, float range, int parts, boolean finished, long seed,
                                  @Nullable DirectionalArea area) {
        this(dimension, kind, entityId, active, position, width, height, range, parts, finished, seed,
                area, 0.5f, 0.5f, 0, 0, new Vec3(0, 0, 1));
    }

    public DarkmatterVisualPacket(ResourceLocation dimension, Kind kind, int entityId, boolean active, Vec3 position,
                                  float width, float height, float range, int parts, boolean finished, long seed,
                                  @Nullable DirectionalArea area,
                                  float alpha, float beta, float gamma, int variant, Vec3 direction) {
        this(dimension, kind, entityId, active, position, width, height, range, parts, finished, seed,
                area, alpha, beta, gamma, variant, direction, null);
    }

    public DarkmatterVisualPacket(ResourceLocation dimension, Kind kind, int entityId, boolean active, Vec3 position,
                                  float width, float height, float range, int parts, boolean finished, long seed,
                                  @Nullable DirectionalArea area,
                                  float alpha, float beta, float gamma, int variant, Vec3 direction,
                                  @Nullable SurfaceContact surfaceContact) {
        this(dimension, kind, entityId, active, position, width, height, range, parts, finished, seed,
                area, alpha, beta, gamma, variant, direction, surfaceContact, 0.0f);
    }

    public DarkmatterVisualPacket(ResourceLocation dimension, Kind kind, int entityId, boolean active, Vec3 position,
                                  float width, float height, float range, int parts, boolean finished, long seed,
                                  @Nullable DirectionalArea area,
                                  float alpha, float beta, float gamma, int variant, Vec3 direction,
                                  @Nullable SurfaceContact surfaceContact, float roll) {
        if (entityId < -1 || !Double.isFinite(position.lengthSqr()) || outOfBounds(width, 32)
                || outOfBounds(height, 64) || outOfBounds(range, 512) || (parts & ~RepairVisualParts.ALL) != 0
                || outOfBounds(alpha, 16) || outOfBounds(beta, 16) || outOfBounds(gamma, 16)
                || variant < -1 || variant > 32
                || !Float.isFinite(roll)) {
            throw new IllegalArgumentException("Invalid matter visual state");
        }
        this.dimension = dimension; this.kind = kind; this.entityId = entityId; this.active = active;
        this.position = position; this.width = width; this.height = height; this.range = range;
        this.parts = parts; this.finished = finished; this.seed = seed;
        if (area != null && (kind != Kind.INTERFERENCE || !area.origin().equals(position)))
            throw new IllegalArgumentException("Area does not match visual state");
        this.area = area;
        this.alpha = alpha; this.beta = beta; this.gamma = gamma; this.variant = variant;
        this.direction = normalizedDirection(direction);
        if (surfaceContact != null && kind != Kind.DISASSEMBLE)
            throw new IllegalArgumentException("Surface contact is only valid for disassembly");
        this.surfaceContact = surfaceContact;
        this.roll = kind == Kind.CUT || kind == Kind.WING_STRIKE ? roll : 0.0f;
    }

    private static boolean outOfBounds(float value, float max) { return !Float.isFinite(value) || value < 0 || value > max; }

    private static Vec3 normalizedDirection(Vec3 vector) {
        if (vector == null || !Double.isFinite(vector.x) || !Double.isFinite(vector.y) || !Double.isFinite(vector.z)) {
            throw new IllegalArgumentException("Invalid matter visual direction");
        }
        double max = Math.max(Math.abs(vector.x), Math.max(Math.abs(vector.y), Math.abs(vector.z)));
        if (max == 0.0) throw new IllegalArgumentException("Matter visual direction must be nonzero");
        if (max >= 1.0e-4 && max <= 1.0e4) {
            double lenSq = vector.lengthSqr();
            if (Math.abs(lenSq - 1.0) <= 1.0e-12) return vector;
            var normalized = vector.normalize();
            if (normalized.lengthSqr() == 0.0) {
                throw new IllegalArgumentException("Matter visual direction is too small");
            }
            return normalized;
        }
        var scaled = new Vec3(vector.x / max, vector.y / max, vector.z / max);

        if (max < 1.0e-5f && max * scaled.length() < 1.0e-5f) {
            throw new IllegalArgumentException("Matter visual direction is too small");
        }
        return scaled.normalize();
    }

    public void broadcast(ServerLevel level) {
        double visibleDistance = 128 + (area == null ? 0 : area.radius());
        double visibleDistanceSquared = visibleDistance * visibleDistance;
        boolean globalStop = kind == Kind.INTERFERENCE && !active;
        for (var observer : level.players()) {
            if (!ServerPlayerUtil.isOnline(observer)) continue;
            if (globalStop || observer.position().distanceToSqr(position) <= visibleDistanceSquared)
                MisakaNetworkServer.send(observer, this);
        }
    }

    @Override public PacketType<ClientPacketListener, DarkmatterVisualPacket> getPacketType() { return AddonPacketTypes.DARKMATTER_VISUAL.get(); }
    public static void initClient() {
        MisakaNetworkClient.NETWORK_MANAGER.register(Client.class);
    }

    public static final class Client {
        @SubscribePacket
        public static void handle(DarkmatterVisualPacket packet) {
            Darkmatter.Client.DarkmatterVfxClient.accept(packet);
        }
    }
}
