package org.academy.api.common.ability.program;

import java.util.Optional;

public interface ProgramNodeExtension<C> extends ProgramNodeType<C> {

    ProgramNodeExecution<C> execution();

    ProgramNodeEditorMetadata editorMetadata();

    default Optional<String> paletteFamilyTranslationKey() {
        return Optional.empty();
    }

    default boolean requiresMigration() {
        return false;
    }

    default int compatibilityVersion() {
        return schemaVersion();
    }
}
