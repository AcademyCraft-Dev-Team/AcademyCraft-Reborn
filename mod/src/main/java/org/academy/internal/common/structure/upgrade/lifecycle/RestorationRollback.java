package org.academy.internal.common.structure.upgrade.lifecycle;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

final class RestorationRollback {
    private RestorationRollback() {
    }

    static <T> boolean clear(List<T> cells, Predicate<T> exactImage, Predicate<T> clearCell,
                             BooleanSupplier save) {

        for (var cell : cells) if (!exactImage.test(cell)) return false;
        for (var cell : cells) if (!clearCell.test(cell)) return false;
        return save.getAsBoolean();
    }
}
