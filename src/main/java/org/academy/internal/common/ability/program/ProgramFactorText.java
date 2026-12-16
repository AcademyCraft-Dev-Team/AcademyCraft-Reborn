package org.academy.internal.common.ability.program;

import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramTextOperations;
import org.academy.api.common.ability.program.ProgramValue;

import java.util.List;
import java.util.Optional;

final class ProgramFactorText {
    private ProgramFactorText() {
    }

    static String format(ProgramFactor factor) {
        var result = new StringBuilder();
        appendFactor(result, factor);
        return result.toString();
    }

    static String join(List<ProgramValue<?>> texts, Optional<ProgramValue<?>> collection, String separator) {
        var result = new StringBuilder();
        var needsSeparator = false;
        for (var text : texts) {
            if (needsSeparator) append(result, separator);
            append(result, (String) text.value());
            needsSeparator = true;
        }
        if (collection.isPresent()) {
            for (var factor : ((ProgramFactor.Collection) collection.get().value()).values()) {
                if (needsSeparator) append(result, separator);
                appendFactor(result, factor);
                needsSeparator = true;
            }
        }
        return result.toString();
    }

    private static void appendFactor(StringBuilder result, ProgramFactor factor) {
        switch (factor) {
            case ProgramFactor.Text text -> append(result, text.value());
            case ProgramFactor.Numeric number -> append(result, Double.toString(number.value()));
            case ProgramFactor.Logical logical -> append(result, Boolean.toString(logical.value()));
            case ProgramFactor.PackageReference reference -> append(result, reference.name());
            case ProgramFactor.Entity entity -> append(result, entity.id().toString());
            case ProgramFactor.Projection phase -> {
                if (phase.entity().isPresent()) {
                    append(result, phase.entity().get().toString());
                } else {
                    var address = phase.address();
                    appendVector(result, address.x(), address.y(), address.z());
                }
            }
            case ProgramFactor.Vector vector -> {
                var point = vector.value();
                appendVector(result, point.x(), point.y(), point.z());
            }
            case ProgramFactor.Structure structure -> {
                // Match the five-part identity accepted by the text-to-target node.
                var target = structure.value();
                var reference = target.reference();
                append(result, reference.id() + "|" + reference.dimension() + "|" + reference.backend()
                        + "|" + reference.generation() + "|" + target.runtimeId());
            }
            case ProgramFactor.Collection collection -> {
                append(result, "[");
                var first = true;
                for (var member : collection.values()) {
                    if (!first) append(result, ", ");
                    appendFactor(result, member);
                    first = false;
                }
                append(result, "]");
            }
            case ProgramFactor.Empty ignored -> {
            }
        }
    }

    private static void appendVector(StringBuilder result, double x, double y, double z) {
        append(result, canonical(x) + " " + canonical(y) + " " + canonical(z));
    }

    private static double canonical(double value) {
        return value == 0 ? 0 : value;
    }

    private static void append(StringBuilder result, String value) {
        if (value.length() > ProgramTextOperations.MAX_TEXT_LENGTH - result.length()) {
            throw new IllegalArgumentException("Text exceeds the program text limit");
        }
        result.append(value);
    }
}
