package org.academy.mixin.client;

import net.minecraft.world.level.entity.EntitySection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.minecraft.world.level.entity.TransientEntitySectionManager$Callback")
public interface MisakaClientSectionCallbackAccess {
    @Accessor("currentSectionKey") void academy$sisterSectionKey(long key);
    @Accessor("currentSection") void academy$sisterSection(EntitySection<?> section);
}
