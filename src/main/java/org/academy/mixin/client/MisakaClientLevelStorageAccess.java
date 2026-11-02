package org.academy.mixin.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityTickList;
import net.minecraft.world.level.entity.TransientEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ClientLevel.class)
public interface MisakaClientLevelStorageAccess {
    @Accessor("entityStorage") TransientEntitySectionManager<Entity> academy$sisterEntityStorage();
    @Accessor("tickingEntities") EntityTickList academy$sisterTickingEntities();
}
