package org.academy.internal.common.ability.accelerator.program;

import org.academy.internal.common.ability.program.migrate.ProgramGraphMigrator;

public final class AcceleratorProgramGraphMigrations {
    private AcceleratorProgramGraphMigrations() {
    }

    public static ProgramGraphMigrator create() {
        return ProgramGraphMigrator.EMPTY;
    }
}
