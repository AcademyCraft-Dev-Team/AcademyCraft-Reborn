package org.academy.api.common.ability.program;

import java.util.Optional;

/**
 * A registry-backed ability-program node supplied by another mod.
 *
 * <p>Register implementations in {@code Registries.Keys.PROGRAM_NODE_TYPES}. AcademyCraft freezes
 * the registered extension set after normal mod registration, then uses the same node instance for
 * compilation, execution, editor presentation, and client/server compatibility fingerprints.</p>
 *
 * @param <C> immutable node configuration decoded by the node type
 */
public interface ProgramNodeExtension<C> extends ProgramNodeType<C> {
    /**
     * Returns the executor invoked through the read-only extension boundary.
     */
    ProgramNodeExecution<C> execution();

    /**
     * Returns immutable palette, inspector, and default-configuration metadata.
     */
    ProgramNodeEditorMetadata editorMetadata();

    /**
     * Opts this node into a family on the editor's common palette. The client groups eligible
     * entries by registry namespace, editor group and this stable, non-blank translation key.
     * The family description uses the same key with {@code .description} appended.
     *
     * <p>Empty retains the advanced and search-only presentation. This display hint does not
     * affect access checks, graph compatibility or execution.</p>
     */
    default Optional<String> paletteFamilyTranslationKey() {
        return Optional.empty();
    }

    /**
     * Keeps the original id, schema and connections readable, but excludes the node from new
     * programs and blocks execution of the entire graph until the owner replaces it.
     * This is distinct from hiding a still-executable node via editor metadata.
     */
    default boolean requiresMigration() {
        return false;
    }

    /**
     * Compatibility revision included in the deterministic extension fingerprint.
     *
     * <p>Increment this value when execution semantics change without changing the graph schema
     * version.</p>
     */
    default int compatibilityVersion() {
        return schemaVersion();
    }
}
