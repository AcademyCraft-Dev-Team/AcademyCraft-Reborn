package org.academy.internal.common.ability.program.migrate;

import net.minecraft.resources.ResourceLocation;
import org.academy.api.common.ability.program.AbilityProgram;
import org.academy.api.common.ability.program.ProgramBook;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramGraphMigrations;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeCatalog;
import org.academy.internal.common.ability.aeromanip.program.AeromanipProgramGraphMigrations;
import org.academy.internal.common.ability.aeromanip.program.AeromanipProgramNodeCatalog;
import org.academy.internal.common.ability.electromaster.program.ElectromasterProgramGraphMigrations;
import org.academy.internal.common.ability.electromaster.program.ElectromasterProgramNodeCatalog;
import org.academy.api.common.ability.program.registry.ProgramNodeLookup;
import org.academy.AcademyCraft;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

public final class ProgramGraphMigrations {
    private static final Map<ResourceLocation, ProgramGraphMigrator> MIGRATORS = new ConcurrentHashMap<>();

    private ProgramGraphMigrations() {
    }

    public static void register(ResourceLocation category, ProgramGraphMigrator migrator) {
        Objects.requireNonNull(migrator);
        MIGRATORS.compute(category, (key, current) -> {
            if (current != null && current != ProgramGraphMigrator.EMPTY && current != migrator)
                throw new IllegalStateException("Duplicate program graph migrator: " + key);
            return migrator;
        });
    }

    public static ProgramGraphMigrator forCategory(ResourceLocation category) {
        Objects.requireNonNull(category, "category");
        return MIGRATORS.computeIfAbsent(category, ProgramGraphMigrations::create);
    }

    public static ProgramGraphMigrator.Result migrate(
            AbilityProgram program,
            ProgramNodeLookup lookup
    ) {
        var repaired = program.schemaVersion() == AbilityProgram.CURRENT_SCHEMA_VERSION
                && program.category().equals(AeromanipProgramNodeCatalog.AEROMANIP)
                ? AeromanipProgramGraphMigrations.repairSplitLaunch(program, lookup) : program;
        var result = forCategory(program.category()).migrate(repaired, lookup);
        if (repaired != program && !result.changed()) {
            result = new ProgramGraphMigrator.Result(result.program(), true, result.diagnostics());
        }
        result.diagnostics().forEach(diagnostic -> AcademyCraft.LOGGER.info(
                "Program migration [{}] node {} {}: {}",
                program.category(), diagnostic.nodeId(), diagnostic.code(), diagnostic.detail()));
        return result;
    }

    public static ProgramBook migrateBook(
            ProgramBook book,
            ResourceLocation category,
            ProgramNodeLookup lookup
    ) {
        Objects.requireNonNull(book, "book");
        var slots = new ArrayList<ProgramBook.Slot>(book.slots().size());
        var changed = false;
        for (var slot : book.slots()) {
            var program = slot.program();
            if (program == null) {
                slots.add(slot);
                continue;
            }
            var result = migrate(program, lookup);
            slots.add(new ProgramBook.Slot(result.program()));
            changed |= result.changed();
        }
        return changed ? new ProgramBook(
                book.schemaVersion(), book.revision(), book.selectedSlot(), slots, book.packages()) : book;
    }

    private static ProgramGraphMigrator create(ResourceLocation category) {
        if (category.equals(AeromanipProgramNodeCatalog.AEROMANIP)) {
            return AeromanipProgramGraphMigrations.create();
        }
        if (category.equals(AcceleratorProgramNodeCatalog.ACCELERATOR)) {
            return AcceleratorProgramGraphMigrations.create();
        }
        if (category.equals(ElectromasterProgramNodeCatalog.ELECTROMASTER)) {
            return ElectromasterProgramGraphMigrations.create();
        }
        return ProgramGraphMigrator.EMPTY;
    }

    public static List<ResourceLocation> registeredCategories() {
        forCategory(AeromanipProgramNodeCatalog.AEROMANIP);
        forCategory(AcceleratorProgramNodeCatalog.ACCELERATOR);
        forCategory(ElectromasterProgramNodeCatalog.ELECTROMASTER);
        return List.copyOf(MIGRATORS.keySet());
    }
}
