package org.academy.internal.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.LocalPlayer;
import org.academy.api.client.render.state.SubmitNodeCollector;
import org.academy.internal.common.ability.accelerator.Accelerator.Client.WingVfx;

public final class WingFirstPersonBridge {
    private WingFirstPersonBridge() {
    }

    public static void renderFirstPerson(PoseStack poses, SubmitNodeCollector output, LocalPlayer player,
                                         int light, float partialTick, boolean hidden) {
        if (!hidden || WingVfx.renderFirstPersonWhenHudHidden()) {
            WingVfx.submitFirstPerson(poses, output, player, light, partialTick);
        }
    }
}
