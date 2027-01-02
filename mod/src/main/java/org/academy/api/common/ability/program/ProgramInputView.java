package org.academy.api.common.ability.program;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class ProgramInputView {
    private final Map<String, List<ProgramValue<?>>> values;

    public ProgramInputView(Map<String, ? extends List<? extends ProgramValue<?>>> values) {
        var snapshot = new HashMap<String, List<ProgramValue<?>>>();
        values.forEach((port, inputs) -> snapshot.put(port, List.copyOf(inputs)));
        this.values = Map.copyOf(snapshot);
    }

    public List<ProgramValue<?>> all(String port) {
        return values.getOrDefault(port, List.of());
    }

    public Optional<ProgramValue<?>> first(String port) {
        var candidates = all(port);
        return candidates.isEmpty() ? Optional.empty() : Optional.of(candidates.getFirst());
    }

    public ProgramValue<?> require(String port, ProgramValueType type) {
        var value = first(port).orElseThrow(() ->
                new IllegalArgumentException("Missing program input " + port));
        if (!value.type().equals(type)) {
            throw new IllegalArgumentException("Unexpected program input type for " + port);
        }
        return value;
    }

    public ProgramValue<?> requireCompatible(String port, ProgramValueType targetType) {
        var value = first(port).orElseThrow(() ->
                new IllegalArgumentException("Missing program input " + port));
        if (!ProgramValueTypes.canConnect(value.type(), targetType)) {
            throw new IllegalArgumentException("Incompatible program input type for " + port);
        }
        return value;
    }
}
