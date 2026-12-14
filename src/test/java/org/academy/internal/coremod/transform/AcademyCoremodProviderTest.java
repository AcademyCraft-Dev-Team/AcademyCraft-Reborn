package org.academy.internal.coremod.transform;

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

        assertEquals(9, processors.size());
        assertFalse(processors.stream().anyMatch(processor ->
                processor.name().path().equals("world_weaver_config")));
        assertTrue(processors.stream().anyMatch(processor ->
                processor.name().path().equals("external_attachment_fields")));
        for (var processor : processors) {
            assertEquals("academy", processor.name().namespace());
            if (processor.name().equals(VectorMixinIntegrity.CAPTURE)) {
                assertTrue(processor.runsBefore().contains(ClassProcessorIds.MIXIN));
            } else assertTrue(processor.runsAfter().contains(ClassProcessorIds.MIXIN));
            if (!processor.name().path().equals("input_mutation_boundary")) assertFalse(processor.handlesClass(new ClassProcessor.SelectionContext(
                    Type.getObjectType("example/Unrelated"), false)));
        }
        assertTrue(processors.stream().anyMatch(processor -> processor.handlesClass(
                new ClassProcessor.SelectionContext(Type.getObjectType(
                        "net/minecraft/world/entity/LivingEntity"), false))));
        assertTrue(processors.stream().anyMatch(processor -> processor.handlesClass(
                new ClassProcessor.SelectionContext(Type.getObjectType(
                        "net/minecraft/world/entity/Mob"), false))));
    }
}
