package org.academy.internal.common.compatibility;

import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.transfer.item.ItemResource;
import org.academy.AcademyCraft;
import org.jspecify.annotations.Nullable;

import java.util.function.ToLongBiFunction;

public final class BeyondDimensionsSpatialCompat {
    private static boolean unavailable;

    private BeyondDimensionsSpatialCompat() {
    }

    public static @Nullable ToLongBiFunction<ItemResource, Long> destination(ServerPlayer player) {
        if (unavailable) return null;
        try {
            var net = DimensionsNet.getNetFromPlayer(player);
            if (net == null) return null;
            var storage = net.getUnifiedStorage();
            return (resource, count) -> {
                if (unavailable) return 0L;
                try {
                    var key = new ItemStackKey(resource.toStack());
                    var remainder = storage.insert(key, count, false).amount();
                    if (remainder < 0 || remainder > count)
                        throw new IllegalStateException("Invalid storage remainder");
                    return count - remainder;
                } catch (LinkageError | RuntimeException failure) {
                    disable(failure);
                    return 0L;
                }
            };
        } catch (LinkageError | RuntimeException failure) {
            disable(failure);
            return null;
        }
    }

    private static void disable(Throwable failure) {
        unavailable = true;
        AcademyCraft.LOGGER.error("Disabling incompatible Beyond Dimensions storage transfer", failure);
    }
}
