package org.academy.hack.coremod.transform;

import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.neoforged.neoforgespi.transformation.ClassProcessorIds;
import net.neoforged.neoforgespi.transformation.ClassProcessorProvider;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.Type;

import java.util.ArrayList;
import java.util.ServiceLoader;

import static org.junit.jupiter.api.Assertions.*;

class AcademyCoremodProviderTest {
    @Test
    void serviceRegistersTargetedProcessorsAfterMixin() {
        var provider = ServiceLoader.load(ClassProcessorProvider.class).stream()
                .map(ServiceLoader.Provider::get)
                .filter(AcademyCoremodProvider.class::isInstance)
                .findFirst().orElseThrow();
        var processors = new ArrayList<ClassProcessor>();
        provider.createProcessors(new ClassProcessorProvider.Context(), processors::add);

        assertEquals(java.util.List.of("vector_baseline", "vector_integrity", "health_read_inliner",
                        "misaka_entity_protection", "auxiliary_health_fields", "committed_death_callbacks",
                        "input_mutation_boundary", "temporal_boundary", "external_attachment_fields"),
                processors.stream().map(processor -> processor.name().path()).toList());
        for (var processor : processors) {
            assertEquals("academy_hack", processor.name().namespace());
            if (processor.name().equals(VectorMixinIntegrity.CAPTURE)) {
                assertTrue(processor.runsBefore().contains(ClassProcessorIds.MIXIN));
            } else assertTrue(processor.runsAfter().contains(ClassProcessorIds.MIXIN));
            assertFalse(processor.handlesClass(new ClassProcessor.SelectionContext(
                    Type.getObjectType("example/Unrelated"), false)));
        }
        for (var target : java.util.List.of("net/minecraft/world/entity/LivingEntity",
                "net/minecraft/server/level/ServerLevel", "net/minecraft/client/multiplayer/ClientLevel",
                "net/minecraft/client/KeyboardHandler", "net/minecraft/client/MouseHandler",
                "org/academy/api/client/input/InputSystem", ExternalAttachmentFieldTransformer.GUARD)) {
            assertTrue(processors.stream().anyMatch(processor -> processor.handlesClass(
                    new ClassProcessor.SelectionContext(Type.getObjectType(target), false))), target);
        }
        var attachment = processors.getLast();
        assertTrue(processors.stream().anyMatch(processor -> processor.name().path().equals("auxiliary_health_fields")
                && processor.runsBefore().contains(attachment.name())));
        for (var type : java.util.List.of("Entity", "Mob")) {
            var target = new ClassProcessor.SelectionContext(Type.getObjectType("net/minecraft/world/entity/" + type), false);
            assertTrue(processors.stream().anyMatch(processor -> processor.name().path().equals("misaka_entity_protection")
                    && processor.handlesClass(target)));
        }
    }
}
