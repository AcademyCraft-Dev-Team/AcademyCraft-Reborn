package org.academy.internal.server.ability;

import net.minecraft.resources.ResourceLocation;
import org.academy.api.server.ability.AbilitySubsystem;
import org.academy.internal.server.ability.AbilitySystemServer.SubsystemRegistry;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerBindingsTest {
    @Test
    void lateAndRepeatedReleaseCannotDropNewWorldOrOtherRoutes() {
        var type = ResourceLocation.parse("academy:test_session");
        var other = ResourceLocation.parse("academy:test_other");
        AbilitySubsystem first = unused -> {
        };
        AbilitySubsystem second = unused -> {
        };
        var closeFirst = SubsystemRegistry.bind(first, type);
        var closeOther = SubsystemRegistry.bind(first, other);
        var closeSecond = SubsystemRegistry.bind(second, type);
        try {
            closeFirst.run();
            closeFirst.run();
            assertSame(second, SubsystemRegistry.getHandler(type).orElseThrow());
            assertSame(first, SubsystemRegistry.getHandler(other).orElseThrow());
        } finally {
            closeOther.run();
            closeSecond.run();
        }
        assertTrue(SubsystemRegistry.getHandler(type).isEmpty());
        assertTrue(SubsystemRegistry.getHandler(other).isEmpty());
    }
}
