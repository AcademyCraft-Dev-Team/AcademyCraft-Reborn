package org.academy.internal.common.ability.program;

import org.academy.internal.common.ability.program.registry.AbilityProgramDefinition;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;

import org.academy.internal.common.ability.program.ExtensionExecutionView;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.ProgramNodeEditorMetadata;
import org.academy.api.common.ability.program.ProgramNodeExtension;
import org.academy.api.common.ability.program.ProgramNodeType;
import org.academy.api.common.ability.program.ProgramPortDefinition;
import org.academy.api.common.registries.Registries;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class ProgramNodeExtensionIndex {
    private static volatile @Nullable Map<ResourceLocation, Snapshot> frozenSnapshots;

    private ProgramNodeExtensionIndex() {
    }

    public static synchronized void freeze() {
        if (frozenSnapshots != null) return;
        var candidates = registryCandidates();
        var declarationFailures = new ArrayList<String>();
        candidates.forEach((id, type) -> {
            if (!(type instanceof ProgramNodeExtension<?> extension)) return;
            for (var category : extension.scope().allowedCategories()) {
                if (AbilityProgramDefinitions.find(category) == null) declarationFailures.add(id + " has no program category " + category);
            }
            for (var skill : extension.scope().requiredCapabilities()) {
                if (Registries.SKILLS.getHolder(skill).isEmpty()) declarationFailures.add(id + " requires missing skill " + skill);
            }
        });
        if (!declarationFailures.isEmpty()) throw new IllegalStateException(String.join("; ", declarationFailures));
        var snapshots = new LinkedHashMap<ResourceLocation, Snapshot>();
        AbilityProgramDefinitions.all().stream()
                .map(AbilityProgramDefinition::category)
                .sorted(Comparator.comparing(ResourceLocation::toString))
                .forEach(category -> snapshots.put(category, build(category, candidates)));
        frozenSnapshots = Map.copyOf(snapshots);
        var extensionCount = snapshots.values().stream()
                .flatMap(snapshot -> snapshot.registrations().stream())
                .map(Registration::id)
                .distinct()
                .count();
        var categoryCount = snapshots.values().stream()
                .filter(snapshot -> !snapshot.registrations().isEmpty())
                .count();
        AcademyCraft.LOGGER.info(
                "Frozen {} program-node extensions across {} ability categories.",
                extensionCount,
                categoryCount
        );
    }

    public static Snapshot snapshot(ResourceLocation category) {
        Objects.requireNonNull(category, "category");
        var frozen = frozenSnapshots;
        if (frozen != null) {
            var snapshot = frozen.get(category);
            if (snapshot != null) return snapshot;
            if (AbilityProgramDefinitions.find(category) == null) return Snapshot.empty(category);
            return includeLateCategory(category);
        }
        return build(category, registryCandidates());
    }

    private static synchronized Snapshot includeLateCategory(ResourceLocation category) {
        var snapshots = new LinkedHashMap<>(Objects.requireNonNull(frozenSnapshots));
        var snapshot = snapshots.computeIfAbsent(category, id -> build(id, registryCandidates()));
        frozenSnapshots = Map.copyOf(snapshots);
        return snapshot;
    }

    static Snapshot build(
            ResourceLocation category,
            Map<ResourceLocation, ProgramNodeType<?>> candidates
    ) {
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(candidates, "candidates");
        var registrations = new ArrayList<Registration>();
        var failures = new ArrayList<String>();
        candidates.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(Comparator.comparing(ResourceLocation::toString)))
                .forEach(entry -> {
                    if (!(entry.getValue() instanceof ProgramNodeExtension<?> extension)
                            || !extension.scope().allowsCategory(category)) {
                        return;
                    }
                    try {
                        registrations.add(validate(entry.getKey(), category, extension));
                    } catch (RuntimeException exception) {
                        failures.add(entry.getKey() + " for " + category + ": " + exception.getMessage());
                    }
                });
        if (!failures.isEmpty()) {
            throw new IllegalStateException("Invalid program-node registrations: " + String.join("; ", failures));
        }
        return new Snapshot(category, registrations, fingerprint(category, registrations));
    }

    private static Map<ResourceLocation, ProgramNodeType<?>> registryCandidates() {
        var result = new HashMap<ResourceLocation, ProgramNodeType<?>>();
        Registries.PROGRAM_NODE_TYPES.keySet().stream()
                .sorted(Comparator.comparing(ResourceLocation::toString))
                .forEach(id -> Registries.PROGRAM_NODE_TYPES.getHolder(id)
                        .ifPresent(reference -> result.put(id, reference.value())));
        return Map.copyOf(result);
    }

    private static <C> Registration validate(
            ResourceLocation id,
            ResourceLocation category,
            ProgramNodeExtension<C> extension
    ) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(extension, "extension");
        if (!extension.scope().allowsCategory(category)) {
            throw new IllegalArgumentException("Extension scope rejects category " + category);
        }
        if (extension.schemaVersion() < 1) throw new IllegalArgumentException("Extension schema version must be positive");
        if (extension.compatibilityVersion() < 1) {
            throw new IllegalArgumentException("Extension compatibility version must be positive");
        }
        if (extension.execution() == null) {
            throw new IllegalArgumentException("Extension executor cannot be null");
        }
        var metadata = Objects.requireNonNull(extension.editorMetadata(), "editorMetadata");
        var configuration = extension.configurationCodec()
                .parse(JsonOps.INSTANCE, metadata.defaultConfiguration())
                .result()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Extension editor default cannot be decoded"));
        Objects.requireNonNull(extension.resolvedSchema(configuration), "extension schema");
        return new Registration(id, extension, metadata, adapt(extension));
    }

    private static <C> ProgramNodeExecutor<C> adapt(ProgramNodeExtension<C> extension) {
        var execution = extension.execution();
        return (context, configuration, inputs) -> {
            var view = new ExtensionExecutionView(context, extension);
            try {
                return execution.execute(view, configuration, inputs);
            } finally {
                view.close();
            }
        };
    }

    private static String fingerprint(
            ResourceLocation category,
            Collection<Registration> registrations
    ) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            update(digest, "academy-program-extensions-v2\n");
            update(digest, category + "\n");
            for (var registration : registrations) {
                var extension = registration.extension();
                var metadata = registration.editorMetadata();
                update(digest, registration.id() + "\n");
                update(digest, extension.getClass().getName() + "\n");
                update(digest, extension.schemaVersion() + ":"
                        + extension.compatibilityVersion() + "\n");
                if (extension.requiresMigration()) update(digest, "migration-required\n");
                update(digest, extension.role() + ":" + extension.purity() + "\n");
                extension.scope().allowedCategories().stream()
                        .sorted(Comparator.comparing(ResourceLocation::toString))
                        .forEach(value -> update(digest, "category=" + value + "\n"));
                extension.scope().requiredCapabilities().stream()
                        .sorted(Comparator.comparing(ResourceLocation::toString))
                        .forEach(value -> update(digest, "capability=" + value + "\n"));
                update(digest, canonicalJson(metadata.defaultConfiguration()) + "\n");
                updateSchema(digest, extension, metadata);
                metadata.configurationOptions().entrySet().stream()
                        .sorted(Map.Entry.comparingByKey())
                        .forEach(entry -> {
                            update(digest, "field=" + entry.getKey() + "\n");
                            for (var option : entry.getValue()) {
                                update(digest, canonicalJson(option.value()) + "\n");
                            }
                        });
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static <C> void updateSchema(MessageDigest digest, ProgramNodeExtension<C> extension,
                                          ProgramNodeEditorMetadata metadata) {
        var configuration = extension.configurationCodec().parse(JsonOps.INSTANCE, metadata.defaultConfiguration()).getOrThrow();
        var schema = extension.resolvedSchema(configuration);
        updatePorts(digest, "input", schema.inputs());
        updatePorts(digest, "output", schema.outputs());
    }

    private static void updatePorts(MessageDigest digest, String direction,
                                    List<ProgramPortDefinition> ports) {
        ports.stream().sorted(Comparator.comparing(ProgramPortDefinition::name))
                .forEach(port -> {
                    var value = new JsonObject();
                    value.addProperty("direction", direction);
                    value.addProperty("name", port.name());
                    value.addProperty("type", port.type().id().toString());
                    value.addProperty("required", port.required());
                    value.addProperty("connections", port.maxConnections());
                    update(digest, canonicalJson(value) + "\n");
                });
    }

    private static void update(MessageDigest digest, String value) {
        digest.update(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String canonicalJson(JsonElement element) {
        if (element.isJsonObject()) {
            var source = element.getAsJsonObject();
            var sorted = new JsonObject();
            source.keySet().stream().sorted()
                    .forEach(key -> sorted.add(key, canonicalized(source.get(key))));
            return sorted.toString();
        }
        return canonicalized(element).toString();
    }

    private static JsonElement canonicalized(JsonElement element) {
        if (element.isJsonObject()) {
            var result = new JsonObject();
            element.getAsJsonObject().keySet().stream().sorted()
                    .forEach(key -> result.add(
                            key, canonicalized(element.getAsJsonObject().get(key))));
            return result;
        }
        if (element.isJsonArray()) {
            var result = new JsonArray();
            element.getAsJsonArray().forEach(value -> result.add(canonicalized(value)));
            return result;
        }
        return element.deepCopy();
    }

    public record Registration(
            ResourceLocation id,
            ProgramNodeExtension<?> extension,
            ProgramNodeEditorMetadata editorMetadata,
            ProgramNodeExecutor<?> executor
    ) {
    }

    public record Snapshot(
            ResourceLocation category,
            List<Registration> registrations,
            String fingerprint
    ) {
        public Snapshot {
            registrations = List.copyOf(registrations);
        }

        public @Nullable Registration find(ResourceLocation id) {
            return registrations.stream()
                    .filter(registration -> registration.id().equals(id))
                    .findFirst()
                    .orElse(null);
        }

        private static Snapshot empty(ResourceLocation category) {
            return new Snapshot(
                    category,
                    List.of(),
                    ProgramNodeExtensionIndex.fingerprint(category, List.of())
            );
        }
    }
}
