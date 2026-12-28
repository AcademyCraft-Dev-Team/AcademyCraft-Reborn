package org.academy.internal.common.ability.program;

import net.minecraft.resources.ResourceLocation;
import org.academy.api.common.ability.program.ProgramPackage;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinition;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class ProgramPackageValidation {
    private ProgramPackageValidation() {
    }

    static boolean valid(Map<String, ProgramPackage> packages, AbilityProgramDefinition definition,
                         Set<ResourceLocation> capabilities) {
        for (var entry : packages.values()) {
            if (invalidBody(entry, definition, capabilities)) return false;
        }
        var checked = new HashSet<String>();
        for (var entry : packages.values()) {
            if (!acyclic(entry, packages, new HashSet<>(), checked)) return false;
        }
        return true;
    }

    public static boolean validReplacement(ProgramPackage item, Map<String, ProgramPackage> packages,
                                           AbilityProgramDefinition definition, Set<ResourceLocation> capabilities) {
        var original = packages.get(item.name());
        if (original == null || !ProgramPackageNodes.Signature.of(item).equals(ProgramPackageNodes.Signature.of(original))
                || invalidBody(item, definition, capabilities)) return false;
        var updated = new HashMap<>(packages);
        updated.put(item.name(), item);
        return acyclic(item, updated, new HashSet<>(), new HashSet<>());
    }

    private static boolean invalidBody(ProgramPackage item, AbilityProgramDefinition definition,
                                     Set<ResourceLocation> capabilities) {
        try {
            if (!item.program().category().equals(definition.category())) return true;
            var expected = ProgramPackageNodes.signatureConfig(ProgramPackageNodes.Signature.of(item));
            int arguments = 0;
            int returns = 0;
            int routes = 0;
            for (var node : item.program().graph().nodes()) {
                if (!ProgramPackageNodes.isBoundary(node.type())) continue;
                if (!node.configuration().equals(expected)) return true;
                if (node.type().equals(ProgramPackageNodes.ARGUMENTS)) arguments++;
                else if (node.type().equals(ProgramPackageNodes.RETURN)) returns++;
                else routes++;
            }
            var namedInput = item.inputs().stream().anyMatch(port -> port.type().equals(ProgramValueTypes.FLOW));
            return arguments != 1 || returns != 1 || routes != (namedInput ? 1 : 0)
                    || !definition.compile(item.program(), capabilities).valid();
        } catch (IllegalArgumentException invalid) {
            return true;
        }
    }

    private static boolean acyclic(ProgramPackage item, Map<String, ProgramPackage> packages,
                                   Set<String> visiting, Set<String> checked) {
        if (checked.contains(item.name())) return true;
        if (!visiting.add(item.name())) return false;
        for (var node : item.program().graph().nodes()) {
            var call = ProgramPackageNodes.decodeCall(node);
            if (call == null) continue;
            var target = packages.get(call.name());
            if (target != null && !acyclic(target, packages, visiting, checked)) return false;
        }
        visiting.remove(item.name());
        checked.add(item.name());
        return true;
    }
}
