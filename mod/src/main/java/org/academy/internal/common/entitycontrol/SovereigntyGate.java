package org.academy.internal.common.entitycontrol;

import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.academy.api.common.ability.sovereignty.ControlSovereignty;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

public final class SovereigntyGate {
    private SovereigntyGate() {
    }

    public static boolean permitCancel(CallbackInfo callback, String source, String site, Object self) {
        if (!callback.isCancelled()) return false;
        try {
            if (ControlSovereignty.trusted(source)) return true;
            if (self instanceof ServerPlayerGameMode mode) return !ControlSovereignty.serverRecheck(mode.player);
            if (self instanceof Entity entity)
                return !(entity instanceof Player player) || !ControlSovereignty.inputGuard(player);
            return !site.startsWith("net/minecraft/client/") || !Client.protectedSite(site);
        } catch (RuntimeException | LinkageError failure) {
            ControlSovereignty.warn(site, failure);
            return true;
        }
    }

    private static final class Client {
        private static boolean protectedSite(String site) {
            var mc = Minecraft.getInstance();
            if (mc == null || mc.player == null || mc.gui.screen() != null) return false;
            return site.startsWith("net/minecraft/client/Minecraft.")
                    ? ControlSovereignty.actionReplay(mc.player) : ControlSovereignty.inputGuard(mc.player);
        }
    }
}
