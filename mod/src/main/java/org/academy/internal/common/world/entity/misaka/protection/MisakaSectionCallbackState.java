package org.academy.internal.common.world.entity.misaka.protection;

import net.minecraft.world.level.entity.EntitySection;

public interface MisakaSectionCallbackState {
    long academy$currentSectionKey();

    EntitySection<?> academy$currentSection();
}
