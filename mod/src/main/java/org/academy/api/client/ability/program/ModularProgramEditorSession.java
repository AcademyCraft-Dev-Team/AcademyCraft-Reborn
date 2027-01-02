package org.academy.api.client.ability.program;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.AbilityProgram;
import org.academy.api.common.ability.program.ProgramPackage;
import org.academy.api.common.ability.program.ProgramRunStatus;
import org.academy.api.common.ability.program.ProgramRunTrace;
import org.academy.api.common.ability.program.precision.PrecisionGraph;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Set;

public interface ModularProgramEditorSession<S extends ProgramWindow> {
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

    default boolean supportsPackages() {
        return false;
    }

    default Map<String, ProgramPackage> packages() {
        return Map.of();
    }

    default void updatePackages(Map<String, ProgramPackage> packages) {
    }

    default void saveProgram(int slot, @Nullable AbilityProgram program, long expectedRevision,
                             Map<String, ProgramPackage> packages) {
        saveProgram(slot, program, expectedRevision);
    }

    void closed(S screen);

    default void observeRunStatus(S screen, int slot, boolean visible) {
    }

    default @Nullable ProgramRunStatus runStatus(int slot) {
        return null;
    }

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

    default void restoreDiagnostic(S screen, int slot) {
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
