package org.academy.api.common.entitycontrol;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class MentalControlApiStandaloneTest {
    @Test
    void standaloneFallbacksDoNotThrowWhenAddonBackendIsAbsent() {
        if (MentalControlApi.isBackendRegistered()) {
            return;
        }
        assertFalse(MentalControlApi.isBackendRegistered());

        assertTrue(MentalControlApi.findAdapter(null).isEmpty());
        assertEquals(ControlSupport.UNSUPPORTED,
                MentalControlApi.evaluate(null, ControlCapability.DIRECT_CONTROL).support());
        assertTrue(MentalControlApi.effectiveDirective(null, ControlCapability.DIRECT_CONTROL).isEmpty());
        assertEquals(AttackDecision.PASS, MentalControlApi.attackDecision(null, null));
        assertEquals(AttackDecision.PASS, MentalControlApi.allianceDecision(null, null));
        assertTrue(MentalControlApi.isHostilityAllowed(null, null));
        assertFalse(MentalControlApi.isBossCost(null));
        assertEquals(0L, MentalControlApi.resistanceRemainingTicks(null));
        assertFalse(MentalControlApi.hasActiveControl(null));
        assertFalse(MentalControlApi.hasAiTakeover(null));
        assertDoesNotThrow(() -> MentalControlApi.releaseBySubject(null, UUID.randomUUID()));
        assertDoesNotThrow(() -> MentalControlApi.clearResistance(null));
        assertDoesNotThrow(() -> MentalControlApi.releaseByControllerSourceAndSubject(
                null, UUID.randomUUID(), ResourceLocation.fromNamespaceAndPath("academy", "test"), UUID.randomUUID()));

        assertTrue(GroupControlApi.inspect(null).isEmpty());
        assertDoesNotThrow(() -> GroupControlApi.cancelByControllerAndSource(
                UUID.randomUUID(), ResourceLocation.fromNamespaceAndPath("academy", "test")));
        assertTrue(MentalControlRosterApi.subjects(null).isEmpty());
        assertEquals(0, MentalControlRosterApi.release(null, Set.of(UUID.randomUUID())));
        assertEquals(0, MentalControlRosterApi.enroll(null, List.of()).added());
    }
}
