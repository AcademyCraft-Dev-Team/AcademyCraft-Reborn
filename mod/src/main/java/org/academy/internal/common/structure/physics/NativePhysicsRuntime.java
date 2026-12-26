package org.academy.internal.common.structure.physics;

import net.neoforged.fml.loading.FMLPaths;
import org.academy.nativebridge.physics.NativePhysicsArtifact;
import org.academy.nativebridge.physics.NativePhysicsLibrary;

import java.io.IOException;

public final class NativePhysicsRuntime {
    private NativePhysicsRuntime() {}

    public static NativePhysicsLibrary openConfigured() throws IOException {
        var game = FMLPaths.GAMEDIR.get();
        if (game == null) return NativePhysicsLibrary.openConfigured();
        return NativePhysicsLibrary.openConfigured(game.resolve(NativePhysicsArtifact.CONVENTIONAL_DIRECTORY));
    }
}
