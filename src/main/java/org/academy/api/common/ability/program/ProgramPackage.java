package org.academy.api.common.ability.program;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** A named graph with a fixed, ordered call signature. */
public record ProgramPackage(
        String name,
        AbilityProgram program,
        List<Port> inputs,
        List<Port> outputs
) {
    public static final int MAX_PORTS = 32;
    public static final int MAX_PACKAGES = 32;

    public ProgramPackage {
        new ProgramFactor.PackageReference(name);
        Objects.requireNonNull(program, "program");
        inputs = checkedPorts(inputs);
        outputs = checkedPorts(outputs);
    }

    private static List<Port> checkedPorts(List<Port> ports) {
        if (ports.size() > MAX_PORTS) throw new IllegalArgumentException("Too many package ports");
        var names = new HashSet<String>();
        for (var port : ports) {
            if (!names.add(port.name())) throw new IllegalArgumentException("Duplicate package port " + port.name());
        }
        return List.copyOf(ports);
    }

    public record Port(String name, ProgramValueType type, boolean required) {
        public Port {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(type, "type");
            if (!name.matches("[a-z][a-z0-9_]{0,31}") || name.equals("package_name")) {
                throw new IllegalArgumentException("Invalid package port " + name);
            }
        }
    }
}
