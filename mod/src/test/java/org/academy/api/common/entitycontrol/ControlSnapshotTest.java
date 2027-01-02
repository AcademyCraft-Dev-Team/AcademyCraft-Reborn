package org.academy.api.common.entitycontrol;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

final class ControlSnapshotTest {
    private final UUID subject = UUID.randomUUID();
    private final ControlInspection view = new ControlInspection(
            ControlCapability.VIEW_CONTROL, UUID.randomUUID(), UUID.randomUUID(),
            ResourceLocation.fromNamespaceAndPath("academy", "snapshot_test"), UUID.randomUUID(),
            1, 20, new ControlDirective.LookAt(UUID.randomUUID()));

    @Test
    void snapshotPreservesTheScopeAndOnlyExposesTheGrantedCapability() {
        var controls = new EnumMap<ControlCapability, ControlInspection>(ControlCapability.class);
        controls.put(view.capability(), view);
        var snapshot = new ControlSnapshot(subject, 19, controls);
        controls.clear();
        assertEquals(view, snapshot.control(ControlCapability.VIEW_CONTROL).orElseThrow());
        assertTrue(snapshot.control(ControlCapability.DIRECT_CONTROL).isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.controls().clear());
    }

    @Test
    void inspectionMustAgreeWithTheCapabilityKey() {
        assertThrows(IllegalArgumentException.class, () ->
                new ControlSnapshot(subject, 19, Map.of(ControlCapability.DIRECT_CONTROL, view)));
    }

    @Test
    void expiryIsExclusiveAndEmptySnapshotsRemainValid() {
        var controls = Map.of(view.capability(), view);
        assertThrows(IllegalArgumentException.class, () -> new ControlSnapshot(subject, 20, controls));
        assertThrows(IllegalArgumentException.class, () -> new ControlSnapshot(subject, 21, controls));
        assertTrue(new ControlSnapshot(subject, 20, Map.of()).controls().isEmpty());
    }
}
