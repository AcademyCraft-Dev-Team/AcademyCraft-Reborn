package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import org.academy.internal.common.ability.accelerator.reflection.VectorHealthSnapshot;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.academy.api.client.hud.terminal.TerminalHud;
import org.academy.internal.common.gui.AcademyTextStyle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
public abstract class MixinHud {
    @WrapOperation(method = "extractHealthLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Player;getHealth()F"))
    private float academy$ownerHealth(Player player, Operation<Float> original) {
        var snapshot = VectorHealthSnapshot.current(player);
        return snapshot.active() ? snapshot.health() : original.call(player);
    }

    @WrapOperation(method = "extractHealthLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Player;getAttributeValue(Lnet/minecraft/core/Holder;)D"))
    private double academy$ownerMaximum(Player player, Holder<Attribute> attribute, Operation<Double> original) {
        var snapshot = VectorHealthSnapshot.current(player);
        return attribute == Attributes.MAX_HEALTH && snapshot.active() ? snapshot.maximum() : original.call(player, attribute);
    }

    @ModifyVariable(method = "setOverlayMessage", at = @At("HEAD"), argsOnly = true)
    private Component academy$styleModOverlay(Component message) {
        return message.getContents() instanceof TranslatableContents translated
                && translated.getKey().startsWith("message.academy.") ? AcademyTextStyle.apply(message) : message;
    }

    @Inject(method = "extractCrosshair", at = @At("HEAD"), cancellable = true)
    private void extractCrosshair(GuiGraphicsExtractor ignoredGraphics, DeltaTracker ignoredDeltaTracker, CallbackInfo ci) {
        if (TerminalHud.Companion.isActive()) ci.cancel();
    }
}
