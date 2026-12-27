package org.academy.api.common.util;

import net.minecraft.world.level.block.Block;

public final class BlockUpdateFlags {
    public static final int UPDATE_SKIP_ON_PLACE = 128;
    public static final int UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS = 256;
    public static final int UPDATE_SKIP_ALL_SIDEEFFECTS = UPDATE_SKIP_ON_PLACE | UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS
            | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    public static final ScopedBinding<Integer> CURRENT = ScopedBinding.newInstance();

    private BlockUpdateFlags() {
    }

    public static int current(boolean movedByPiston) {
        if (CURRENT.isBound()) return CURRENT.get();
        return movedByPiston ? Block.UPDATE_MOVE_BY_PISTON : 0;
    }
}
