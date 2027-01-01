package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.ScrollWheelHandler;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.util.SmoothDouble;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.client.ClientHooks;
import org.academy.api.client.input.InputSystem;
import org.academy.api.common.ability.sovereignty.ControlSovereignty;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class MixinMouseHandler {
    @Shadow
    private double accumulatedDX;
    @Shadow
    private double accumulatedDY;
    @Shadow
    @Final
    private SmoothDouble smoothTurnX;
    @Shadow
    @Final
    private SmoothDouble smoothTurnY;
    @Shadow
    @Final
    private ScrollWheelHandler scrollWheelHandler;
    @Unique
    private boolean academy$turned;
    @Unique
    private boolean academy$scrolled;
    @Unique
    private boolean academy$routedScroll;

    @Unique
    private static boolean academy$recoverMouse(Minecraft mc) {
        return mc.player != null && ControlSovereignty.inputGuard(mc.player) && mc.gui.screen() == null
                && mc.gui.overlay() == null && mc.isWindowActive() && mc.mouseHandler.isMouseGrabbed()
                && !TemporalClientRuntime.worldInputFrozen(mc);
    }

    @Inject(method = "turnPlayer", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/client/ClientHooks;getTurnPlayerValues(DZ)Lnet/neoforged/neoforge/client/event/CalculatePlayerTurnEvent;"))
    private void academy$turnReached(CallbackInfo ignoredCi) {
        academy$turned = true;
    }

    @WrapMethod(method = "turnPlayer")
    private void academy$turn(double delta, Operation<Void> original) {
        academy$turned = false;
        original.call(delta);
        if (academy$turned) return;
        try {
            var mc = Minecraft.getInstance();
            if (!academy$recoverMouse(mc)) return;
            var options = mc.options;
            var event = ClientHooks.getTurnPlayerValues(options.sensitivity().get(), options.smoothCamera);
            if (mc.player == null) return;
            double base = event.getMouseSensitivity() * .6F + .2F;
            double scale = base * base * base * 8;
            double x = accumulatedDX * scale;
            double y = accumulatedDY * scale;
            if (event.getCinematicCameraEnabled()) {
                x = smoothTurnX.getNewDeltaValue(x, delta * scale);
                y = smoothTurnY.getNewDeltaValue(y, delta * scale);
            } else {
                smoothTurnX.reset();
                smoothTurnY.reset();
                if (options.getCameraType().isFirstPerson() && mc.player.isScoping()) {
                    x /= 8;
                    y /= 8;
                }
            }
            mc.getTutorial().onMouse(x, y);
            mc.player.turn(options.invertMouseX().get() ? -x : x, options.invertMouseY().get() ? -y : y);
        } catch (RuntimeException | LinkageError failure) {
            ControlSovereignty.warn("mouse turn", failure);
        }
    }

    @Inject(method = "onScroll", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/ScrollWheelHandler;onMouseScroll(DD)Lorg/joml/Vector2i;"))
    private void academy$scrollReached(CallbackInfo ignoredCi) {
        academy$scrolled = true;
    }

    @WrapMethod(method = "onScroll")
    private void academy$scroll(long handle, double dx, double dy, Operation<Void> original) {
        academy$scrolled = academy$routedScroll = false;
        original.call(handle, dx, dy);
        if (academy$scrolled) return;
        try {
            var mc = Minecraft.getInstance();
            if (!academy$recoverMouse(mc) || handle != mc.getWindow().handle()) return;
            if (!academy$routedScroll) {
                var callback = new CallbackInfo("onScroll", true);
                InputSystem.handleMouseScroll(dx, dy, callback);
                if (callback.isCancelled()) return;
            }
            boolean discrete = mc.options.discreteMouseScroll().get();
            double scale = mc.options.mouseWheelSensitivity().get();
            double x = (discrete ? Math.signum(dx) : dx) * scale;
            double y = (discrete ? Math.signum(dy) : dy) * scale;
            var wheel = scrollWheelHandler.onMouseScroll(x, y);
            if (wheel.x == 0 && wheel.y == 0 || ClientHooks.onMouseScroll(mc.mouseHandler, x, y, wheel)
                    || mc.player == null || mc.player.isSpectator()) return;
            var inventory = mc.player.getInventory();
            inventory.setSelectedSlot(ScrollWheelHandler.getNextScrollWheelSelection(
                    wheel.y == 0 ? -wheel.x : wheel.y, inventory.getSelectedSlot(), Inventory.getSelectionSize()));
        } catch (RuntimeException | LinkageError failure) {
            ControlSovereignty.warn("mouse scroll", failure);
        }
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void onScroll(long ignoredHandle, double xoffset, double yoffset, CallbackInfo ci) {
        InputSystem.handleMouseScroll(xoffset, yoffset, ci);
        academy$routedScroll = true;
        if (ci.isCancelled()) academy$scrolled = true;
        var minecraft = Minecraft.getInstance();
        if (TemporalClientRuntime.worldInputFrozen(minecraft) && minecraft.gui.screen() == null) ci.cancel();
    }

    @Inject(method = "turnPlayer", at = @At("HEAD"), cancellable = true)
    private void academy$guardFrozenCamera(CallbackInfo ci) {
        if (TemporalClientRuntime.worldInputFrozen(Minecraft.getInstance())) ci.cancel();
    }

    @WrapMethod(method = "onButton")
    private void academy$routeButton(long handle, MouseButtonInfo button, int action, Operation<Void> original) {
        TemporalClientRuntime.routeInputFallback(() -> TemporalClientRuntime.beginMouseInput(handle, button, action),
                () -> original.call(handle, button, action));
    }

    @Inject(method = "onMove", at = @At("HEAD"), cancellable = true)
    private void onMove(long handle, double xpos, double ypos, double ignoredRelativeX, double ignoredRelativeY, CallbackInfo ci) {
        if (handle == Minecraft.getInstance().getWindow().handle()) {
            InputSystem.handleMouseMove(xpos, ypos, ci);
        }
    }
}
