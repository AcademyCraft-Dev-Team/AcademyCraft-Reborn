package org.academy.api.common.misaka;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.jspecify.annotations.Nullable;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

public interface MisakaRelayAccess {
    AtomicReference<@Nullable MisakaRelayAccess> INSTALLED = new AtomicReference<>();
    AtomicReference<@Nullable MisakaRelayAccess> TESTING_OVERRIDE = new AtomicReference<>();

    static MisakaRelayAccess get() {
        var override = TESTING_OVERRIDE.get();
        if (override != null) {
            return override;
        }
        var installed = INSTALLED.get();
        return installed != null ? installed : NoopMisakaRelayAccess.INSTANCE;
    }

    static void install(@Nullable MisakaRelayAccess access) {
        INSTALLED.set(access);
    }

    static void testingInstall(@Nullable MisakaRelayAccess access) {
        TESTING_OVERRIDE.set(access);
    }

    boolean grantsAccess(@Nullable ServerLevel level, BlockPos samplePos, UUID networkId);
}
