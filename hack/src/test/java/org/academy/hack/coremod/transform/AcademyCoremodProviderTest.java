package org.academy.hack.coremod.transform;

import cpw.mods.modlauncher.api.ITransformer;
import cpw.mods.modlauncher.api.TargetType;
import net.neoforged.neoforgespi.coremod.ICoreMod;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.ServiceLoader;

import static org.junit.jupiter.api.Assertions.*;

class AcademyCoremodProviderTest {
    @Test
    void serviceRegistersTargetedClassTransformer() {
        var provider = ServiceLoader.load(ICoreMod.class).stream()
                .filter(candidate -> candidate.type() == AcademyCoremodProvider.class)
                .map(ServiceLoader.Provider::get)
                .findFirst().orElseThrow();
        var transformers = provider.getTransformers().iterator();
        var processor = transformers.next();
        assertFalse(transformers.hasNext());
        assertEquals(TargetType.CLASS, processor.getTargetType());
        assertFalse(processor.targets().contains(ITransformer.Target.targetClass("example.Unrelated")));
        for (var target : List.of("net/minecraft/world/entity/LivingEntity", "net/minecraft/world/entity/Entity",
                "net/minecraft/world/entity/Mob", "net/minecraft/server/level/ServerLevel",
                "net/minecraft/client/multiplayer/ClientLevel", "net/minecraft/client/KeyboardHandler",
                "net/minecraft/client/MouseHandler", "org/academy/api/client/input/InputSystem",
                ExternalAttachmentFieldTransformer.GUARD, DeathCallbackDispatcherTransformer.NOTIFICATIONS,
                VectorHealthReadTransformer.LEDGER)) {
            assertTrue(processor.targets().contains(ITransformer.Target.targetClass(target.replace('/', '.'))), target);
        }
    }
}
