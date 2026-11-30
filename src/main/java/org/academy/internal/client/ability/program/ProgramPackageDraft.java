package org.academy.internal.client.ability.program;

import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.ProgramPackage;
import org.academy.internal.common.ability.program.compile.ProgramBookCodec;
import org.jspecify.annotations.Nullable;

import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** An unacknowledged library edit, scoped to one player's world and ability. */
record ProgramPackageDraft(Map<String, ProgramPackage> base, Map<String, ProgramPackage> target,
                           Map<String, ProgramPackage> submitted) {
    ProgramPackageDraft {
        base = Map.copyOf(base);
        target = Map.copyOf(target);
        submitted = Map.copyOf(submitted);
    }

    @Nullable Map<String, ProgramPackage> rebase(Map<String, ProgramPackage> server) {
        var merged = new HashMap<>(server);
        var names = new HashSet<>(base.keySet());
        names.addAll(target.keySet());
        names.addAll(submitted.keySet());
        for (var name : names) {
            var before = base.get(name);
            var wanted = target.get(name);
            var sent = submitted.get(name);
            if (Objects.equals(before, wanted) && Objects.equals(before, sent)) continue;
            var current = server.get(name);
            if (!Objects.equals(current, before) && !Objects.equals(current, sent) && !Objects.equals(current, wanted)) {
                return null;
            }
            if (wanted == null) merged.remove(name);
            else merged.put(name, wanted);
        }
        return Map.copyOf(merged);
    }

    List<String> encode() {
        return List.of(encode(base), encode(target), encode(submitted));
    }

    static @Nullable ProgramPackageDraft decode(List<String> values, Identifier category) {
        if (values.size() != 3) return null;
        try {
            return new ProgramPackageDraft(decode(values.get(0), category), decode(values.get(1), category),
                    decode(values.get(2), category));
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static String encode(Map<String, ProgramPackage> packages) {
        return Base64.getEncoder().encodeToString(ProgramBookCodec.encodePackageEdit(null, packages));
    }

    private static Map<String, ProgramPackage> decode(String value, Identifier category) {
        if (value.length() > ((ProgramBookCodec.MAX_BOOK_ENCODED_BYTES + 2) / 3) * 4) {
            throw new IllegalArgumentException("Package draft exceeds storage limit");
        }
        var decoded = ProgramBookCodec.decodePackageLibrary(Base64.getDecoder().decode(value));
        if (!decoded.valid() || decoded.book().packages().values().stream()
                .anyMatch(item -> !item.program().category().equals(category))) {
            throw new IllegalArgumentException("Invalid package draft");
        }
        return decoded.book().packages();
    }
}
