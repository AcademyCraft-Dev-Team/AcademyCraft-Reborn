package org.academy.internal.client.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import snownee.jade.api.JadeIds;
import snownee.jade.api.ui.JadeUI;
import snownee.jade.api.ui.TextElement;
import snownee.jade.impl.WailaClientRegistration;

final class DarkmatterJadeSmoke {
    static String name(Minecraft client, BlockPos pos) {
        var registration = WailaClientRegistration.instance();
        var state = client.level.getBlockState(pos);
        var accessor = registration.blockAccessor().level(client.level).player(client.player).blockState(state)
                .blockEntity(client.level.getBlockEntity(pos))
                .hit(new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false)).build();
        var tooltip = JadeUI.tooltip();
        tooltip.add(state.getBlock().getName(), JadeIds.CORE_OBJECT_NAME);
        registration.getBlockProviders(state.getBlock(), provider ->
                provider.getUid().equals(AcademyCraft.academy("darkmatter_disguise")))
                .forEach(provider -> provider.appendTooltip(tooltip, accessor, null));
        return ((TextElement) tooltip.get(JadeIds.CORE_OBJECT_NAME).getFirst()).getString();
    }
}
