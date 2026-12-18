package org.academy.addon.common.darkmatter.resource;

import net.minecraft.server.level.ServerPlayer;
import org.academy.addon.common.darkmatter.Darkmatter;
import org.academy.addon.common.darkmatter.DarkmatterPhaseSnapshot;

public final class DarkmatterPhase {
    private DarkmatterPhase() {
    }

    public static DarkmatterPhaseSnapshot snapshot(ServerPlayer player) {
        return Darkmatter.resourceService().getPhaseSnapshot(player);
    }

    public static float alpha(ServerPlayer player) {
        return snapshot(player).alphaPower();
    }

    public static float beta(ServerPlayer player) {
        return snapshot(player).betaPower();
    }

    public static float gamma(ServerPlayer player) {
        return snapshot(player).activeGammaPower();
    }

    public static Weights weights(ServerPlayer player) {
        var snapshot = snapshot(player);
        return new Weights(snapshot.alphaPower(), snapshot.betaPower(), snapshot.activeGammaPower());
    }

    public record Weights(float alpha, float beta, float gamma) {
    }
}
