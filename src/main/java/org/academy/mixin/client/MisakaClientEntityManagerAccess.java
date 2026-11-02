package org.academy.mixin.client;

import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityLookup;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.TransientEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(TransientEntitySectionManager.class)
public interface MisakaClientEntityManagerAccess {
    @Accessor("entityStorage") EntityLookup<Entity> academy$sisterLookup();
    @Accessor("sectionStorage") EntitySectionStorage<Entity> academy$sisterSections();
    @Accessor("tickingChunks") LongSet academy$sisterTickingChunks();
}
