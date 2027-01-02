package org.academy.internal.server.misaka;

import net.minecraft.resources.ResourceLocation;
import org.academy.internal.common.network.misaka.MisakaDeviceQuotaSyncPacket;
import org.academy.internal.common.network.misaka.MisakaEquipmentStatePacket;
import org.academy.internal.server.util.PlayerSnapshotSync;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class MisakaSnapshotSyncTest {
    private static MisakaEquipmentStatePacket unlocked(float rate) {
        var empty = new MisakaEquipmentStatePacket.Row(false, false, 0);
        var goggles = new MisakaEquipmentStatePacket.Row(rate > 0, rate > 0, rate);
        return new MisakaEquipmentStatePacket(List.of(empty, empty, goggles), -1, null);
    }

    private static MisakaDeviceQuotaSyncPacket quota(float budget, boolean present) {
        return new MisakaDeviceQuotaSyncPacket(budget, 100, List.of(
                new MisakaDeviceQuotaSyncPacket.DeviceQuotaRow(ResourceLocation.parse("fixture:device"), 0, 0, present)));
    }

    @Test
    void idleEquipmentAndQuotaRefreshOncePerThirtySecondsPerPlayer() {
        var equipment = new PlayerSnapshotSync<>(MisakaEquipmentRuntime::sameUnlockedState);
        var quotas = new PlayerSnapshotSync<>(MisakaDeviceQuotaSync::sameQuota);
        var player = UUID.randomUUID();
        var equipmentTicks = new ArrayList<Integer>();
        var quotaTicks = new ArrayList<Integer>();
        for (int i = 0; i < 1200; i += 5) {
            int tick = i;
            equipment.sync(player, tick, unlocked(0), false, unused -> equipmentTicks.add(tick));
            if (tick % 20 == 0) quotas.sync(player, tick, quota(0, false), false, unused -> quotaTicks.add(tick));
        }
        assertEquals(List.of(0, 600), equipmentTicks);
        assertEquals(List.of(0, 600), quotaTicks);
        var sent = new ArrayList<MisakaDeviceQuotaSyncPacket>();
        quotas.sync(player, 1200, quota(0, true), false, sent::add);
        quotas.sync(player, 1220, quota(1, true), false, sent::add);
        quotas.sync(player, 1220, quota(1, true), true, sent::add);
        quotas.sync(UUID.randomUUID(), 1220, quota(1, true), false, sent::add);
        quotas.remove(player);
        quotas.sync(player, 1221, quota(1, true), false, sent::add);
        assertEquals(5, sent.size());
    }

    @Test
    void keepsEveryLockHeartbeatAndSendsUnlockImmediately() {
        var sync = new PlayerSnapshotSync<>(MisakaEquipmentRuntime::sameUnlockedState);
        var player = UUID.randomUUID();
        var sent = new ArrayList<MisakaEquipmentStatePacket>();
        var goggles = unlocked(10);
        var lock = new MisakaEquipmentStatePacket(goggles.rows(), 21, UUID.randomUUID());
        sync.sync(player, 0, unlocked(0), false, sent::add);
        sync.sync(player, 5, goggles, false, sent::add);
        for (int tick = 10; tick <= 50; tick += 5) sync.sync(player, tick, lock, false, sent::add);
        sync.sync(player, 55, goggles, false, sent::add);
        sync.sync(player, 60, unlocked(10), false, sent::add);
        assertEquals(12, sent.size());
        assertSame(goggles, sent.getLast());
        assertThrows(IllegalStateException.class, () -> sync.sync(player, 65, unlocked(7), false, unused -> {
            throw new IllegalStateException();
        }));
        sync.sync(player, 70, unlocked(7), false, sent::add);
        assertEquals(13, sent.size());
    }
}
