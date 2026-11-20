package org.academy.internal.common.compat;

import net.neoforged.fml.loading.FMLLoader;

/**
 * Early-loader presence gate for the maintained Sable fork. Optional mod classes stay unlinked
 * here; required mixin injections check their targets when Sable loads.
 */
public final class SableContainerMixinGate {
    private static volatile State state;

    private SableContainerMixinGate() {}

    public static State state() {
        var current = state;
        if (current != null) return current;
        synchronized (SableContainerMixinGate.class) {
            if (state == null) state = inspect();
            return state;
        }
    }

    private static State inspect() {
        var mods = FMLLoader.getCurrent().getLoadingModList();
        return mods.getModFileById("sable") == null ? State.ABSENT : State.VERIFIED;
    }

    public enum State { ABSENT, VERIFIED }
}
