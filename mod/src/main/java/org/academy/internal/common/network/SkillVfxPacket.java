package org.academy.internal.common.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.network.AcademyStreamCodecs;
import org.academy.internal.client.ability.SkillVfxStates;
import org.academy.internal.common.ability.accelerator.PlasmaChargeVisuals;
import org.misaka.MisakaNetworkClient;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Clientbound;
import java.util.Optional;

public final class SkillVfxPacket implements Clientbound {
    public static final StreamCodec<ByteBuf, SkillVfxPacket> CODEC = StreamCodec.of(
            (buffer, packet) -> packet.write(buffer), SkillVfxPacket::read);
    private static boolean clientInitialized;
    public final ResourceLocation dimension;
    public final long id;
    public final long revision;
    public final SkillVfxState state;

    public SkillVfxPacket(ResourceLocation dimension, long id, long revision, SkillVfxState state) {
        this.dimension = dimension;
        this.id = id;
        this.revision = revision;
        this.state = state;
    }

    private static SkillVfxPacket read(ByteBuf b) {
        var dimension = ResourceLocation.STREAM_CODEC.decode(b);
        long id = ByteBufCodecs.VAR_LONG.decode(b), revision = ByteBufCodecs.VAR_LONG.decode(b);
        int type = b.readUnsignedByte();
        var pos = vector(b);
        SkillVfxState state = switch (type) {
            case 7 -> new SkillVfxState.DimensionCut(pos, vector(b), vector(b), ticks(b));
            case 0 -> {
                float xRot = finite(b), yRot = finite(b), length = range(b, 0, 4096);
                float scale = range(b, 0, 128), side = range(b, -128, 128);
                int charge = ticks(b), delay = ticks(b), remaining = ticks(b), flags = b.readUnsignedByte();
                if (flags > 31) throw new IllegalArgumentException("Invalid beam flags");
                int ownerEntityId = -1, orbitIndex = 0, orbitCount = 0;
                if ((flags & 16) != 0) {
                    ownerEntityId = owner(b);
                    orbitIndex = ByteBufCodecs.VAR_INT.decode(b);
                    orbitCount = ByteBufCodecs.VAR_INT.decode(b);
                    if (orbitCount > 64 || orbitIndex < 0 || orbitIndex >= orbitCount) {
                        throw new IllegalArgumentException("Invalid beam orbit attachment");
                    }
                }
                float distance = 0, returnLength = 0;
                var direction = Vec3.ZERO;
                if ((flags & 8) != 0) {
                    distance = range(b, 0, 4096);
                    returnLength = range(b, 0, 4096);
                    direction = vector(b);
                }
                var rate = range(b, 0, 64);
                Optional<SkillVfxState.BeamAnchor> anchor = Optional.empty();
                if ((flags & 2) != 0 && b.isReadable()) {
                    anchor = Optional.of(new SkillVfxState.BeamAnchor(UUIDUtil.STREAM_CODEC.decode(b),
                            range(b, 0, 4), range(b, 0, 4), range(b, -4, 4), range(b, 0, 4096)));
                }
                yield new SkillVfxState.Beam(pos, xRot, yRot, length, scale, side, charge, delay,
                        remaining, flags, distance, returnLength, direction, rate,
                        ownerEntityId, orbitIndex, orbitCount, anchor);
            }
            case 1 -> {
                var launched = b.readBoolean();
                Vec3 origin = pos, target = pos;
                float speed = 0, progress = 1, chargeRate = 0, launchScale = 0;
                var delay = 0;
                if (launched) {
                    target = vector(b);
                    speed = range(b, 0, 256);
                    delay = ticks(b);
                    launchScale = range(b, 0, 1);
                } else {
                    origin = vector(b);
                    progress = range(b, 0, 1);
                    chargeRate = range(b, 0, 1);
                }
                yield new SkillVfxState.Plasma(pos, origin, target, progress, speed, delay,
                        launched, range(b, 0, 64), chargeRate, launched ? launchScale
                        : PlasmaChargeVisuals.formation(progress));
            }
            case 2 -> {
                var impact = b.readBoolean();
                var direction = impact ? Vec3.ZERO : vector(b);
                yield new SkillVfxState.Burst(pos, direction, range(b, 0, 256), range(b, 0, 128), ticks(b), impact);
            }
            case 3 -> new SkillVfxState.End(pos, b.readBoolean());
            case 4 -> {
                float size = range(b, 0.01f, 16), life = range(b, 0.5f, 0.7f);
                int frame = b.readUnsignedByte(), duration = ticks(b);
                if (frame > 3 || duration < 1 || duration > 80)
                    throw new IllegalArgumentException("Invalid smoke parameters");
                yield new SkillVfxState.Smoke(pos, size, life, frame, duration);
            }
            case 5 -> {
                float xRot = finite(b), yRot = finite(b), scale = range(b, 0.1f, 32);
                int direction = b.readBoolean() ? -1 : 1, duration = ticks(b);
                if (duration < 1 || duration > 200) throw new IllegalArgumentException("Invalid slash lifetime");
                yield new SkillVfxState.Slash(pos, xRot, yRot, scale, direction, duration);
            }
            case 6 -> {
                float xRot = finite(b), yRot = finite(b);
                int ownerEntityId = ByteBufCodecs.VAR_INT.decode(b), duration = ticks(b);
                if (ownerEntityId < -1 || duration < 1 || duration > 200) {
                    throw new IllegalArgumentException("Invalid distortion ring parameters");
                }
                yield new SkillVfxState.DistortionRing(pos, xRot, yRot, ownerEntityId, duration);
            }
            default -> throw new IllegalArgumentException("Unknown skill VFX type");
        };
        return new SkillVfxPacket(dimension, id, revision, state);
    }

    private static int ticks(ByteBuf b) {
        int value = ByteBufCodecs.VAR_INT.decode(b);
        if (value < 0 || value > 72000) throw new IllegalArgumentException("Invalid VFX age");
        return value;
    }

    private static int owner(ByteBuf b) {
        int value = ByteBufCodecs.VAR_INT.decode(b);
        if (value < 0) throw new IllegalArgumentException("Invalid VFX owner");
        return value;
    }

    private static float finite(ByteBuf b) {
        var value = b.readFloat();
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Non-finite VFX parameter");
        return value;
    }

    private static float range(ByteBuf b, float min, float max) {
        var value = finite(b);
        if (value < min || value > max) throw new IllegalArgumentException("Invalid VFX parameter");
        return value;
    }

    private static Vec3 vector(ByteBuf b) {
        var v = AcademyStreamCodecs.VEC3.decode(b);
        if (!Double.isFinite(v.lengthSqr())) throw new IllegalArgumentException("Non-finite VFX position");
        return v;
    }

    public static void initClient() {
        if (clientInitialized) return;
        clientInitialized = true;
        MisakaNetworkClient.NETWORK_MANAGER.register(Client.class);
    }

    private void write(ByteBuf b) {
        ResourceLocation.STREAM_CODEC.encode(b, dimension);
        ByteBufCodecs.VAR_LONG.encode(b, id);
        ByteBufCodecs.VAR_LONG.encode(b, revision);
        b.writeByte(switch (state) {
            case SkillVfxState.Beam ignored -> 0;
            case SkillVfxState.Plasma ignored -> 1;
            case SkillVfxState.Burst ignored -> 2;
            case SkillVfxState.End ignored -> 3;
            case SkillVfxState.Smoke ignored -> 4;
            case SkillVfxState.Slash ignored -> 5;
            case SkillVfxState.DistortionRing ignored -> 6;
            case SkillVfxState.DimensionCut ignored -> 7;
        });
        AcademyStreamCodecs.VEC3.encode(b, state.position());
        switch (state) {
            case SkillVfxState.DimensionCut s -> {
                AcademyStreamCodecs.VEC3.encode(b, s.origin());
                AcademyStreamCodecs.VEC3.encode(b, s.across());
                ByteBufCodecs.VAR_INT.encode(b, s.lifetimeTicks());
            }
            case SkillVfxState.Beam s -> {
                b.writeFloat(s.xRot());
                b.writeFloat(s.yRot());
                b.writeFloat(s.length());
                b.writeFloat(s.scale());
                b.writeFloat(s.sideOffset());
                ByteBufCodecs.VAR_INT.encode(b, s.chargeTicks());
                ByteBufCodecs.VAR_INT.encode(b, s.delayTicks());
                ByteBufCodecs.VAR_INT.encode(b, s.remainingTicks());
                b.writeByte(s.flags());
                if (s.attached()) {
                    ByteBufCodecs.VAR_INT.encode(b, s.ownerEntityId());
                    ByteBufCodecs.VAR_INT.encode(b, s.orbitIndex());
                    ByteBufCodecs.VAR_INT.encode(b, s.orbitCount());
                }
                if (s.reflected()) {
                    b.writeFloat(s.reflectionDistance());
                    b.writeFloat(s.returnLength());
                    AcademyStreamCodecs.VEC3.encode(b, s.returnDirection());
                }
                b.writeFloat(s.tickRate());
                s.anchor().ifPresent(anchor -> {
                    UUIDUtil.STREAM_CODEC.encode(b, anchor.owner());
                    b.writeFloat(anchor.forward());
                    b.writeFloat(anchor.drop());
                    b.writeFloat(anchor.side());
                    b.writeFloat(anchor.focusDistance());
                });
            }
            case SkillVfxState.Plasma s -> {
                b.writeBoolean(s.launched());
                if (s.launched()) {
                    AcademyStreamCodecs.VEC3.encode(b, s.target());
                    b.writeFloat(s.speed());
                    ByteBufCodecs.VAR_INT.encode(b, s.launchDelay());
                    b.writeFloat(s.launchScale());
                } else {
                    AcademyStreamCodecs.VEC3.encode(b, s.chargeOrigin());
                    b.writeFloat(s.progress());
                    b.writeFloat(s.chargeRate());
                }
                b.writeFloat(s.tickRate());
            }
            case SkillVfxState.Burst s -> {
                b.writeBoolean(s.plasmaImpact());
                if (!s.plasmaImpact()) AcademyStreamCodecs.VEC3.encode(b, s.direction());
                b.writeFloat(s.radius());
                b.writeFloat(s.intensity());
                ByteBufCodecs.VAR_INT.encode(b, s.lifetimeTicks());
            }
            case SkillVfxState.End s -> b.writeBoolean(s.hidden());
            case SkillVfxState.Smoke s -> {
                b.writeFloat(s.size());
                b.writeFloat(s.lifeModifier());
                b.writeByte(s.frame());
                ByteBufCodecs.VAR_INT.encode(b, s.lifetimeTicks());
            }
            case SkillVfxState.Slash s -> {
                b.writeFloat(s.xRot());
                b.writeFloat(s.yRot());
                b.writeFloat(s.scale());
                b.writeBoolean(s.direction() < 0);
                ByteBufCodecs.VAR_INT.encode(b, s.lifetimeTicks());
            }
            case SkillVfxState.DistortionRing s -> {
                b.writeFloat(s.xRot());
                b.writeFloat(s.yRot());
                ByteBufCodecs.VAR_INT.encode(b, s.ownerEntityId());
                ByteBufCodecs.VAR_INT.encode(b, s.lifetimeTicks());
            }
        }
    }

    public static final class Client {
        private Client() {
        }

        @SubscribePacket
        public static void handle(SkillVfxPacket packet) {
            SkillVfxStates.accept(packet.dimension, packet.id, packet.revision, packet.state);
        }
    }
}
