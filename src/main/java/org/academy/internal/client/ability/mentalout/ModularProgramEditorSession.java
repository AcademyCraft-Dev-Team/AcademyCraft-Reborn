package org.academy.internal.client.ability.mentalout;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.AbilityProgram;
import org.academy.api.common.ability.program.ProgramRunStatus;
import org.academy.api.common.ability.program.ProgramPackage;
import org.academy.internal.common.ability.mentalout.precision.PrecisionGraph;
import org.academy.internal.common.ability.program.ProgramRunTrace;
import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.List;
import java.util.Map;

/**
 * Category-specific storage and policy adapter for the shared modular program editor.
 */
public interface ModularProgramEditorSession {
    Component title();

    int slotCount();

    int selectedSlot();

    long revision();

    AbilityProgram editableProgram(int slot);

    AbilityProgram emptyProgram(int slot);

    @Nullable AbilityProgram restoredProgram(int slot);

    Set<Identifier> capabilities();

    void updateLocalProgram(int slot, AbilityProgram program);

    void selectSlot(int slot);

    void saveProgram(int slot, @Nullable AbilityProgram program, long expectedRevision);

    default boolean supportsPackages() { return false; }

    default Map<String, ProgramPackage> packages() { return Map.of(); }

    default void updatePackages(Map<String, ProgramPackage> packages) {}

    default void saveProgram(int slot, @Nullable AbilityProgram program, long expectedRevision,
                             Map<String, ProgramPackage> packages) {
        saveProgram(slot, program, expectedRevision);
    }

    void closed(ModularProgramScreen screen);

    default void observeRunStatus(ModularProgramScreen screen, int slot, boolean visible) {}

    default @Nullable ProgramRunStatus runStatus(int slot) { return null; }

    default boolean showStarter() {
        return true;
    }

    default void dismissStarterForWorld() {
    }

    default boolean usesPrecisionChrome() {
        return precisionRules();
    }

    default boolean precisionRules() {
        return false;
    }

    default PrecisionGraph.Diagnostic diagnostic(int slot) {
        return PrecisionGraph.Diagnostic.OK;
    }

    default int diagnosticNode(int slot) {
        return -1;
    }

    default void restoreDiagnostic(ModularProgramScreen screen, int slot) {
    }

    default void clearDiagnostic(int slot) {
    }

    default List<ProgramRunTrace.Step> lastRunTrace(int slot) {
        return List.of();
    }

    default boolean lastRunTraceTruncated(int slot) {
        return false;
    }
}
