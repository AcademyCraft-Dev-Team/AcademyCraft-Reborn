package org.academy.api.common.ability.program;

import com.mojang.serialization.Codec;

import java.util.List;

public interface ProgramNodeType<C> {
    Codec<C> configurationCodec();

    int schemaVersion();

    ProgramNodeSchema schema(C configuration);

    default List<ProgramConfigurationPort> configurationPorts(C configuration) {
        return ProgramConfigurationPorts.infer(configurationCodec(), configuration, role());
    }

    default ProgramNodeSchema resolvedSchema(C configuration) {
        return ProgramConfigurationPorts.attach(
                schema(configuration),
                configurationPorts(configuration)
        );
    }

    default C resolveConfiguration(C configuration, ProgramInputView inputs) {
        var resolved = ProgramConfigurationPorts.resolve(
                configurationCodec(),
                configuration,
                configurationPorts(configuration),
                inputs
        );
        schema(resolved);
        return resolved;
    }

    ProgramNodeRole role();

    ProgramNodePurity purity();

    ProgramNodeScope scope();
}
