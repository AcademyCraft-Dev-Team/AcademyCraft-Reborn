package org.academy.sablecompat.access;

import net.neoforged.fml.loading.FMLLoader;

public final class SableStaffMixinGate {
    private static volatile State state;

    private SableStaffMixinGate() {}

    public static State state() {
        var current = state;
        if (current != null) return current;
        synchronized (SableStaffMixinGate.class) {
            if (state == null) state = inspect();
            return state;
        }
    }

    private static State inspect() {
        var mods = FMLLoader.getLoadingModList();
        return inspect(mods.getModFileById("simulated") != null,
                mods.getModFileById("sable") != null, mods.getModFileById("sablecompanion") != null);
    }

    static State inspect(boolean simulatedPresent, boolean sablePresent, boolean companionPresent) {
        if (!simulatedPresent) return State.ABSENT;
        return sablePresent && companionPresent ? State.VERIFIED : State.UNSUPPORTED;
    }

    public enum State { ABSENT, VERIFIED, UNSUPPORTED }
}
