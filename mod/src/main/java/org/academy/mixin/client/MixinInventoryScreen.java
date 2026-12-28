package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.entity.LivingEntity;
import org.academy.internal.client.animation.EntityRenderContext;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(InventoryScreen.class)
public abstract class MixinInventoryScreen {
    @WrapMethod(method = "renderEntityInInventory")
    private static void academy$renderInventoryPreview(GuiGraphics graphics, float x, float y, float scale,
                                                       Vector3f translation, Quaternionf rotation,
                                                       @Nullable Quaternionf camera, LivingEntity entity,
                                                       Operation<Void> original) {
        try (var ignoredPreview = EntityRenderContext.inventoryPreview(entity)) {
            original.call(graphics, x, y, scale, translation, rotation, camera, entity);
        }
    }
}
