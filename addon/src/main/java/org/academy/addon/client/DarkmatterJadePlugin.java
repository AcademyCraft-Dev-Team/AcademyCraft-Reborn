package org.academy.addon.client;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import org.academy.AcademyCraft;
import org.academy.addon.common.world.level.block.DarkmatterConfigurableBlock;
import org.academy.addon.common.world.level.block.entity.DarkmatterBlockEntity;
import org.academy.addon.common.world.level.block.entity.RealShapingOrigins;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.JadeIds;
import snownee.jade.api.WailaPlugin;
import snownee.jade.api.config.IPluginConfig;

@WailaPlugin
public final class DarkmatterJadePlugin implements IWailaPlugin {
    @Override
    public void registerClient(IWailaClientRegistration registration) {
        registration.registerBlockComponent(Name.INSTANCE, Block.class);
    }

    private enum Name implements IBlockComponentProvider {
        INSTANCE;

        @Override
        public ResourceLocation getUid() {
            return AcademyCraft.academy("darkmatter_disguise");
        }

        @Override
        public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
            var origin = RealShapingOrigins.get(accessor.getLevel(), accessor.getPosition());
            var profile = origin != null ? origin.profile()
                    : accessor.getBlockEntity() instanceof DarkmatterBlockEntity block ? block.profile() : null;
            if (profile == null) return;
            var behavior = profile.behavior();
            if (!behavior.jadeDisguise() || !behavior.visibility().permits(accessor.getPlayer().getUUID())) return;
            behavior.template().flatMap(DarkmatterConfigurableBlock::resolveTemplate).ifPresent(template ->
                    tooltip.replace(JadeIds.CORE_OBJECT_NAME,
                            Component.translatable("jade.academy.darkmatter_disguise", template.getBlock().getName())));
        }
    }
}
