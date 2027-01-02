package org.academy.sablecompat;

import net.neoforged.fml.common.Mod;
import org.academy.internal.common.structure.StructureBackendRouter;
import org.academy.internal.server.commands.StructureDebugCommands;
import org.academy.sablecompat.commands.SableProvenanceCommands;

@Mod(AcademySableCompat.MOD_ID)
public final class AcademySableCompat {
    public static final String MOD_ID = "academy_sable_compat";

    public AcademySableCompat() {
        StructureBackendRouter.registerBridgeProvider(SableBridgeProvider.INSTANCE);
        StructureDebugCommands.registerExtension(SableProvenanceCommands::register);
    }
}
