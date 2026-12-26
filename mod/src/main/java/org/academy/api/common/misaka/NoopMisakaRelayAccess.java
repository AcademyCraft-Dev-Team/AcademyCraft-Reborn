package org.academy.api.common.misaka;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

public final class NoopMisakaRelayAccess implements MisakaRelayAccess {
    public static final NoopMisakaRelayAccess INSTANCE = new NoopMisakaRelayAccess();

    private NoopMisakaRelayAccess() {
    }

    @Override
    public boolean grantsAccess(@Nullable ServerLevel level, BlockPos samplePos, UUID networkId) {
        return false;
    }
}
