package org.academy.internal.common.ability.program;

import org.academy.api.common.ability.program.ProgramPortDefinition;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeCatalog;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;
import org.academy.api.common.ability.program.ProgramConfigurationPorts;
import org.academy.api.common.ability.program.ProgramInputView;
import org.academy.api.common.ability.program.ProgramNodeRole;
import org.academy.api.common.ability.program.ProgramNodeSchema;
import org.academy.api.common.ability.program.ProgramTag;
import org.academy.api.common.ability.program.ProgramValue;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeCatalog;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ProgramConfigurationPortsTest {
    @Test
    void inferredPortsAreOptionalAndUnconnectedFieldsRetainConfiguration() {
        var configuration = new TestConfiguration("fallback", 2, 0.5);
        var ports = ProgramConfigurationPorts.infer(
                TestConfiguration.CODEC, configuration, ProgramNodeRole.VALUE);
        var schema = ProgramConfigurationPorts.attach(ProgramNodeSchema.EMPTY, ports);

        assertEquals(List.of("text", "count", "amount"),
                schema.inputs().stream().map(ProgramPortDefinition::name).toList());
        assertTrue(schema.inputs().stream().noneMatch(ProgramPortDefinition::required));
        assertSame(configuration, ProgramConfigurationPorts.resolve(
                TestConfiguration.CODEC, configuration, ports, new ProgramInputView(Map.of())));
    }

    @Test
    void connectedTextTagAndNumbersOverrideConfigurationThroughCodec() {
        var configuration = new TestConfiguration("fallback", 2, 0.5);
        var ports = ProgramConfigurationPorts.infer(
                TestConfiguration.CODEC, configuration, ProgramNodeRole.VALUE);
        var inputs = new ProgramInputView(Map.of(
                "text", List.of(new ProgramValue<>(
                        ProgramValueTypes.TAG,
                        new ProgramTag(ResourceLocation.parse("minecraft:mineable/pickaxe"))
                )),
                "count", List.of(new ProgramValue<>(ProgramValueTypes.INTEGER, 7)),
                "amount", List.of(new ProgramValue<>(ProgramValueTypes.INTEGER, 3))
        ));

        var resolved = ProgramConfigurationPorts.resolve(
                TestConfiguration.CODEC, configuration, ports, inputs);

        assertEquals(new TestConfiguration("#minecraft:mineable/pickaxe", 7, 3.0), resolved);
    }

    @Test
    void rejectedStrengthOverrideIdentifiesTheConnectedField() {
        var configuration = new AcceleratorProgramNodeCatalog.StrengthConfiguration(0);
        var codec = AcceleratorProgramNodeCatalog.StrengthConfiguration.CODEC;
        var ports = ProgramConfigurationPorts.infer(codec, configuration, ProgramNodeRole.ACTION);
        var inputs = new ProgramInputView(Map.of("strength", List.of(new ProgramValue<>(ProgramValueTypes.INTEGER, 10))));
        var failure = assertThrows(ProgramConfigurationPorts.InvalidOverrideException.class,
                () -> ProgramConfigurationPorts.resolve(codec, configuration, ports, inputs));
        assertEquals("strength", failure.field());
        assertEquals("Value 10 outside of range [0:2]", failure.getMessage());
    }

    @Test
    void entryConfigurationDoesNotExposeRuntimePorts() {
        assertTrue(ProgramConfigurationPorts.infer(
                TestConfiguration.CODEC,
                new TestConfiguration("entry", 1, 1.0),
                ProgramNodeRole.ENTRY
        ).isEmpty());
    }

    @Test
    void numericStringsFollowTheirConfiguredScalarKind() {
        var configuration = new CommonProgramNodeCatalog.ScalarConfiguration(
                CommonProgramNodeCatalog.ScalarKind.BIG_INTEGER,
                "42"
        );

        var ports = ProgramConfigurationPorts.infer(
                CommonProgramNodeCatalog.ScalarConfiguration.CODEC,
                configuration,
                ProgramNodeRole.VALUE
        );

        assertEquals(1, ports.size());
        assertEquals("value", ports.getFirst().field());
        assertEquals(ProgramValueTypes.BIG_INTEGER, ports.getFirst().type());
    }

    private record TestConfiguration(String text, int count, double amount) {
        private static final Codec<TestConfiguration> CODEC = RecordCodecBuilder.create(instance ->
                instance.group(
                        Codec.STRING.fieldOf("text").forGetter(TestConfiguration::text),
                        Codec.INT.fieldOf("count").forGetter(TestConfiguration::count),
                        Codec.DOUBLE.fieldOf("amount").forGetter(TestConfiguration::amount)
                ).apply(instance, TestConfiguration::new));
    }
}
