package org.academy.internal.common.network;

import io.netty.buffer.Unpooled;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class SpawnVfxGraphPacketTest {
    private static SpawnVfxGraphPacket roundTrip(SpawnVfxGraphPacket packet) {
        var buf = Unpooled.buffer();
        try {
            SpawnVfxGraphPacket.CODEC.encode(buf, packet);
            var decoded = SpawnVfxGraphPacket.CODEC.decode(buf);
            assertFalse(buf.isReadable());
            return decoded;
        } finally {
            buf.release();
        }
    }

    @Test
    void codecRoundTripsAllFields() {
        var packet = new SpawnVfxGraphPacket(
                ResourceLocation.fromNamespaceAndPath("academy", "vfxgraph/minimal_burst"),
                new Vec3(1.5, -2.0, 3.25), new Vec3(0.25, 0.5, -1.0),
                new Vec3(1.0, 0.0, 0.0), -1, 1.5f, 2.25f,
                Map.of("size", 0.35f, "radius", 8f)
        );

        var decoded = roundTrip(packet);

        assertEquals(packet.assetId(), decoded.assetId());
        assertEquals(packet.position().x, decoded.position().x, 1e-6f);
        assertEquals(packet.position().y, decoded.position().y, 1e-6f);
        assertEquals(packet.position().z, decoded.position().z, 1e-6f);
        assertEquals(packet.direction().x, decoded.direction().x, 1e-6f);
        assertEquals(packet.direction().y, decoded.direction().y, 1e-6f);
        assertEquals(packet.direction().z, decoded.direction().z, 1e-6f);
        assertEquals(packet.localXDirection().x, decoded.localXDirection().x, 1e-6f);
        assertEquals(packet.localXDirection().y, decoded.localXDirection().y, 1e-6f);
        assertEquals(packet.localXDirection().z, decoded.localXDirection().z, 1e-6f);
        assertEquals(packet.followEntityId(), decoded.followEntityId());
        assertEquals(packet.scale(), decoded.scale(), 1e-6f);
        assertEquals(packet.lifetimeSeconds(), decoded.lifetimeSeconds(), 1e-6f);
        assertEquals(packet.floatParams(), decoded.floatParams());
    }

    @Test
    void codecRoundTripsFollowEntityAndEmptyParams() {
        var packet = new SpawnVfxGraphPacket(
                ResourceLocation.fromNamespaceAndPath("academy", "vfxgraph/demo_burst"),
                new Vec3(0, 64, 0), new Vec3(0, 1, 0), 42, 1f, 3f, Map.of()
        );

        var decoded = roundTrip(packet);

        assertEquals(42, decoded.followEntityId());
        assertEquals(Vec3.ZERO, decoded.localXDirection());
        assertEquals(Map.of(), decoded.floatParams());
    }

    @Test
    void orientedRotationKeepsBladeWidthHorizontal() {
        var rotation = SpawnVfxGraphPacket.orientedRotation(
                new Vec3(1.0, 0.0, 0.0), new Vec3(0.0, 0.0, 1.0));

        var forward = rotation.transform(new Vector3f(0f, 1f, 0f));
        var right = rotation.transform(new Vector3f(1f, 0f, 0f));

        assertEquals(1.0f, forward.x, 1.0e-5f);
        assertEquals(0.0f, forward.y, 1.0e-5f);
        assertEquals(0.0f, forward.z, 1.0e-5f);
        assertEquals(0.0f, right.x, 1.0e-5f);
        assertEquals(0.0f, right.y, 1.0e-5f);
        assertEquals(1.0f, right.z, 1.0e-5f);
    }

    @Test
    void longBoltsReachObserversNearTheMiddleAndEndWithoutBroadcastingBeyondTheSegment() {
        var packet = new SpawnVfxGraphPacket(ResourceLocation.fromNamespaceAndPath("academy", "vfxgraph/arc_generate"),
                new Vec3(0, 80, 0), new Vec3(0, 0, 1), -1, 2, 1.25f, Map.of("length", 256f));
        assertEquals(9, packet.distanceToEffectSquared(new Vec3(3, 80, 256)), 0.0001);
        assertEquals(25, packet.distanceToEffectSquared(new Vec3(0, 85, 512)), 0.0001);
        assertEquals(10000, packet.distanceToEffectSquared(new Vec3(0, 80, 612)), 0.0001);
        assertEquals(100, packet.distanceToEffectSquared(new Vec3(0, 80, -10)), 0.0001);
    }

    @Test
    void clientHandlerInitializationIsIdempotent() throws ReflectiveOperationException {
        SpawnVfxGraphPacket.initClient();
        SpawnVfxGraphPacket.initClient();

        var initialized = SpawnVfxGraphPacket.class.getDeclaredField("clientInitialized");
        initialized.setAccessible(true);
        assertTrue(initialized.getBoolean(null));
    }

    @Test
    void legacyBytesCannotDistinguishWorldSubjectOrCastAndRevision() {
        var graph = ResourceLocation.parse("academy:vfxgraph/lightning_nova");
        var first = new SpawnVfxGraphPacket(graph, Vec3.ZERO, Vec3.ZERO, 42, 1f, 1f, Map.of("instance_id", 1f));
        var wrapped = new SpawnVfxGraphPacket(graph, Vec3.ZERO, Vec3.ZERO, 42, 1f, 1f,
                Map.of("instance_id", (float) ((1L + (1L << 24)) & 0xffffff)));
        var a = Unpooled.buffer();
        var b = Unpooled.buffer();
        try {
            SpawnVfxGraphPacket.CODEC.encode(a, first);
            SpawnVfxGraphPacket.CODEC.encode(b, wrapped);
            assertEquals(a, b);
            assertTrue(SpawnVfxGraphPacket.CODEC.decode(a).source().isEmpty());
        } finally {
            a.release();
            b.release();
        }
    }

    @Test
    void scopedRefreshSurvivesWrapAndRejectsWrongWorldReusedIdsAndLateUpdates() {
        var graph = ResourceLocation.parse("academy:vfxgraph/lightning_nova");
        var world = ResourceLocation.parse("minecraft:overworld");
        var subject = Optional.of(UUID.randomUUID());
        var packet = new SpawnVfxGraphPacket(graph, Vec3.ZERO, Vec3.ZERO, 42, 1f, 1f, Map.of("instance_id", 1f));
        var a = new GraphPlayback.Tracker(4);
        var b = new GraphPlayback.Tracker(4);
        var cast = (1L << 48) + 1;
        var source = new GraphPlayback(world, subject, Optional.of(new GraphPlayback.Refresh(cast, 3, 100)));
        var decoded = roundTrip(packet.from(source)).source().orElseThrow();
        assertEquals(source, decoded);
        assertFalse(a.accept(graph, decoded, ResourceLocation.parse("minecraft:the_nether"), subject, 88));
        assertFalse(a.accept(graph, decoded, world, Optional.of(UUID.randomUUID()), 88));
        assertFalse(a.accept(graph, decoded, world, Optional.empty(), 88));
        assertTrue(a.accept(graph, decoded, world, subject, 88));
        assertFalse(a.accept(graph, decoded, world, subject, 88));
        var older = new GraphPlayback(world, subject, Optional.of(new GraphPlayback.Refresh(cast, 2, 100)));
        assertFalse(a.accept(graph, older, world, subject, 89));
        assertTrue(b.accept(graph, older, world, subject, 89));
        assertTrue(b.accept(graph, decoded, world, subject, 89));
        assertTrue(a.accept(graph, new GraphPlayback(world, subject, Optional.of(new GraphPlayback.Refresh(1, 1, 100))),
                world, subject, 89));
        a.clear();
        assertFalse(a.accept(graph, decoded, world, subject, 100));
        assertTrue(a.accept(graph, older, world, subject, 95));
    }

    @Test
    void untrackedOneShotsKeepDimensionAndSubjectChecksWithoutDeduplication() {
        var graph = ResourceLocation.parse("academy:vfxgraph/arc_generate");
        var world = ResourceLocation.parse("minecraft:overworld");
        var packet = new SpawnVfxGraphPacket(graph, Vec3.ZERO, Vec3.ZERO, -1, 1f, 1f, Map.of());
        var source = new GraphPlayback(world, Optional.empty(), Optional.empty());
        var decoded = roundTrip(packet.from(source)).source().orElseThrow();
        assertEquals(source, decoded);
        var tracker = new GraphPlayback.Tracker(1);
        assertFalse(tracker.accept(graph, decoded, ResourceLocation.parse("minecraft:the_end"), Optional.empty(), 88));
        assertTrue(tracker.accept(graph, decoded, world, Optional.empty(), 88));
        assertTrue(tracker.accept(graph, decoded, world, Optional.empty(), 88));
    }

    @Test
    void revisionHistoryRetainsRecentlyRefreshedCastsUnderPressure() {
        var graph = ResourceLocation.parse("academy:vfxgraph/lightning_nova");
        var world = ResourceLocation.parse("minecraft:overworld");
        var tracker = new GraphPlayback.Tracker(2);
        var owner = Optional.of(UUID.randomUUID());
        var first = new GraphPlayback(world, owner, Optional.of(new GraphPlayback.Refresh(1, 1, 100)));
        var second = new GraphPlayback(world, owner, Optional.of(new GraphPlayback.Refresh(2, 1, 100)));
        var third = new GraphPlayback(world, owner, Optional.of(new GraphPlayback.Refresh(3, 1, 100)));
        var update = new GraphPlayback(world, owner, Optional.of(new GraphPlayback.Refresh(1, 2, 100)));
        assertTrue(tracker.accept(graph, first, world, owner, 90));
        assertTrue(tracker.accept(graph, second, world, owner, 91));
        assertTrue(tracker.accept(graph, update, world, owner, 92));
        assertTrue(tracker.accept(graph, third, world, owner, 93));
        assertFalse(tracker.accept(graph, first, world, owner, 94));
        assertTrue(tracker.accept(graph, second, world, owner, 95));
    }
}
