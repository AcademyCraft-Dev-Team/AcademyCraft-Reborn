package org.academy.internal.compat.jade;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.academy.AcademyCraft;
import org.academy.internal.common.world.level.block.DarkmatterConfigurableBlock;
import org.academy.internal.common.world.level.block.entity.DarkmatterBlockEntity;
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
        registration.registerBlockComponent(Name.INSTANCE, DarkmatterConfigurableBlock.class);
    }

    private enum Name implements IBlockComponentProvider {
        INSTANCE;

        @Override
        public Identifier getUid() {
            return AcademyCraft.academy("darkmatter_disguise");
        }

        @Override
        public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
            if (!(accessor.getBlockEntity() instanceof DarkmatterBlockEntity block)) return;
            var behavior = block.profile().behavior();
            if (!behavior.jadeDisguise() || !behavior.visibility().permits(accessor.getPlayer().getUUID())) return;
            behavior.template().flatMap(DarkmatterConfigurableBlock::resolveTemplate).ifPresent(template ->
                    tooltip.replace(JadeIds.CORE_OBJECT_NAME,
                            Component.translatable("jade.academy.darkmatter_disguise", template.getBlock().getName())));
        }
    }
}
