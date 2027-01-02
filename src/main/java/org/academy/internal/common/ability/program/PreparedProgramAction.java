package org.academy.internal.common.ability.program;

import org.academy.internal.common.ability.program.ProgramActionTransaction;
import org.jspecify.annotations.Nullable;

public abstract class PreparedProgramAction<T> implements ProgramActionTransaction.ProgramAction {
    private @Nullable T prepared;

    @Override
    public final void validate() {
        prepared = null;
        prepared = prepare();
    }

    protected abstract T prepare();

    protected final T prepared() {
        if (prepared == null) throw new IllegalStateException("Program action has not passed validation");
        return prepared;
    }
}
