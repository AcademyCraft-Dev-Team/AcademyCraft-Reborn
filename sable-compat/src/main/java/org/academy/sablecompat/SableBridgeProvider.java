package org.academy.sablecompat;

import net.minecraft.server.MinecraftServer;
import net.neoforged.fml.ModList;
import org.academy.internal.common.structure.StructureBackendRouter;
import org.academy.internal.common.structure.sable.SableStructureBridge;

public final class SableBridgeProvider implements StructureBackendRouter.BridgeProvider {
    public static final SableBridgeProvider INSTANCE = new SableBridgeProvider();

    public SableBridgeProvider() {}

    @Override
    public boolean isApplicable() {
        var mods = ModList.get();
        return mods != null && mods.getModFileById("sable") != null;
    }

    @Override
    public StructureBackendRouter.Bridge createBridge(MinecraftServer server) {
        var mods = ModList.get();
        if (mods == null) {
            throw new IllegalStateException("missing_sable_dependency:mod_list_unavailable");
        }
        requireDependency(mods, "sable");
        requireDependency(mods, "sablecompanion");
        requireDependency(mods, "veil");
        return new SableStructureBridge();
    }

    private static void requireDependency(ModList mods, String id) {
        if (mods.getModFileById(id) == null) {
            throw new IllegalStateException("missing_sable_dependency:" + id);
        }
    }
}
