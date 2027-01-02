package org.academy.sablecompat.access;

import net.neoforged.fml.loading.FMLLoader;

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
        var mods = FMLLoader.getLoadingModList();
        return mods.getModFileById("sable") == null ? State.ABSENT : State.VERIFIED;
    }

    public enum State { ABSENT, VERIFIED }
}
