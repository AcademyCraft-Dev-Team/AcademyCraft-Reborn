package org.academy.internal.common.ability.teleport.targeting;

import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.academy.mixin.common.PersistentEntitySectionManagerAccessor;
import org.academy.mixin.common.ServerLevelEntityManagerAccessor;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

/** Includes admitted entities whose newly loaded section is not yet client-visible. Never loads sections. */
public final class TeleportEntityLookup {
    // SectionPos packs signed X/Z into 22 bits and Y into 20 bits.
    private static final int HORIZONTAL_SECTION_BITS = 22;
    private static final int VERTICAL_SECTION_BITS = 20;
    private TeleportEntityLookup() {}

    public static boolean owns(ServerLevel level, UUID id) {
        return ((ServerLevelEntityManagerAccessor) level).academy$getEntityManager().isLoaded(id);
    }

    /** Exact identity within one block of an expected feet position; at most eight existing sections. */
    @SuppressWarnings("unchecked")
    public static @Nullable Entity near(ServerLevel level, UUID id, Vec3 expected) {
        var window = sectionWindow(expected);
        if (window == null) return null;
        var visible = level.getEntity(id);
        if (visible != null) return eligible(visible, level, expected) ? visible : null;
        var manager = ((ServerLevelEntityManagerAccessor) level).academy$getEntityManager();
        if (!manager.isLoaded(id)) return null;
        var sections = ((PersistentEntitySectionManagerAccessor<Entity>) (Object) manager).academy$getSectionStorage();
        for (int dx = 0; dx < window.x().count(); dx++) {
            for (int dy = 0; dy < window.y().count(); dy++) {
                for (int dz = 0; dz < window.z().count(); dz++) {
                    var section = sections.getSection(SectionPos.asLong(window.x().minimum() + dx,
                            window.y().minimum() + dy, window.z().minimum() + dz));
                    if (section == null) continue;
                    var found = section.getEntities().filter(entity -> entity.getUUID().equals(id)
                            && eligible(entity, level, expected)).findFirst();
                    if (found.isPresent()) return found.get();
                }
            }
        }
        return null;
    }

    private static boolean eligible(Entity entity, ServerLevel level, Vec3 expected) {
        return !entity.isRemoved() && entity.isAddedToLevel() && entity.level() == level
                && entity.position().distanceToSqr(expected) <= 1.0;
    }

    /** Pure numeric admission, before a world lookup or any narrowing conversion. */
    static @Nullable SectionWindow sectionWindow(Vec3 expected) {
        var x = axisWindow(expected.x, HORIZONTAL_SECTION_BITS);
        var y = axisWindow(expected.y, VERTICAL_SECTION_BITS);
        var z = axisWindow(expected.z, HORIZONTAL_SECTION_BITS);
        return x == null || y == null || z == null ? null : new SectionWindow(x, y, z);
    }

    private static @Nullable AxisWindow axisWindow(double coordinate, int packedBits) {
        if (!Double.isFinite(coordinate)) return null;
        double first = Math.floor((coordinate - 1.0) / 16.0);
        double last = Math.floor((coordinate + 1.0) / 16.0);
        int limit = 1 << (packedBits - 1);
        if (first < -limit || last >= limit || last < first || last - first > 1) return null;
        return new AxisWindow((int) first, (int) (last - first) + 1);
    }

    record AxisWindow(int minimum, int count) {}
    record SectionWindow(AxisWindow x, AxisWindow y, AxisWindow z) {}
}
