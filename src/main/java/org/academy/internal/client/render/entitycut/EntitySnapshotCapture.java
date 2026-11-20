package org.academy.internal.client.render.entitycut;

import net.minecraft.world.entity.LivingEntity;
import org.academy.AcademyCraft;
import org.academy.api.client.render.entitycut.EntityVisualSnapshot;
import org.academy.api.client.render.entitycut.EntityVisualSnapshotProvider;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class EntitySnapshotCapture {
    private static final List<EntityVisualSnapshotProvider> PROVIDERS = new ArrayList<>();
    private static final VanillaEntitySnapshot VANILLA = new VanillaEntitySnapshot();
    private EntitySnapshotCapture() {}

    public static void register(EntityVisualSnapshotProvider provider) { PROVIDERS.add(Objects.requireNonNull(provider)); }

    public static Optional<EntityVisualSnapshot> capture(LivingEntity entity, float partialTick) {
        for (var provider : PROVIDERS) {
            try {
                var snapshot = provider.capture(entity, partialTick);
                if (snapshot.isPresent() && !snapshot.get().mesh().isEmpty()) return snapshot;
            } catch (RuntimeException | LinkageError failure) {
                AcademyCraft.LOGGER.debug("Entity visual provider declined {}", entity.getType(), failure);
            }
        }
        try { return VANILLA.capture(entity, partialTick); }
        catch (RuntimeException | LinkageError failure) {
            AcademyCraft.LOGGER.debug("Entity visual capture unavailable for {}", entity.getType(), failure);
            return Optional.empty();
        }
    }
}
