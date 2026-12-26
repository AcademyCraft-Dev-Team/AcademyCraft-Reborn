package org.academy.mixin.client;

import org.academy.internal.client.ability.ActionReplay;
import org.academy.internal.client.ability.InputSovereignty;
import net.minecraft.client.KeyMapping;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Window;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.common.NeoForge;
import org.academy.api.client.hud.terminal.TerminalHud;
import org.academy.api.client.vanilla.MainLoopEvent;
import org.academy.api.client.vanilla.ResizeDisplayEvent;
import org.academy.internal.client.ability.VectorReflectionClientRuntime;
import org.academy.internal.client.ability.AbilityAttackInput;
import org.academy.internal.client.ability.mentalout.MentalIntrusionClientState;
import org.academy.internal.client.ability.mentalout.MentalResistanceClientState;
import org.academy.internal.client.ability.mentalout.PlayerControlClientState;
import org.academy.internal.client.structure.NativeStructureMiningClient;
import org.academy.internal.client.sublevel.SubLevelClientInteraction;
import org.academy.internal.client.time.TemporalClientClocks;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
public abstract class MixinMinecraft {
    @Shadow
    @Final
    private Window window;

    @Shadow protected int missTime;

    @WrapOperation(method = "handleKeybinds", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;isDown()Z"))
    private boolean academy$heldInput(KeyMapping key, Operation<Boolean> original) {
        return InputSovereignty.held(key, original.call(key));
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;handleKeybinds()V"))
    private void academy$probeKeybinds(Minecraft mc, Operation<Void> original) {
        ActionReplay.begin(mc);
        original.call(mc);
        ActionReplay.finish(mc);
    }

    @Inject(method = "startAttack", at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/client/ClientHooks;onClickInput"))
    private void academy$attackReached(CallbackInfoReturnable<Boolean> cir) {
        ActionReplay.markAttack();
    }

    @Inject(method = "continueAttack", at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/client/ClientHooks;onClickInput"))
    private void academy$mineReached(CallbackInfo ci) {
        ActionReplay.markAttack();
    }

    @Inject(method = "startUseItem", at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/client/ClientHooks;onClickInput"))
    private void academy$useReached(CallbackInfo ci) {
        ActionReplay.markUse();
    }
    @Shadow @Final private DeltaTracker.Timer deltaTracker;

    @WrapMethod(method = "renderFrame")
    private void academy$withRenderClock(boolean advanceGameTime, Operation<Void> original) {
        TemporalClientClocks.beginFrame((Minecraft) (Object) this, deltaTracker, advanceGameTime);
        try {
            original.call(advanceGameTime);
        } finally {
            TemporalClientClocks.endFrame();
        }
    }

    @Inject(method = "getDeltaTracker", at = @At("RETURN"), cancellable = true)
    private void academy$getRenderClock(CallbackInfoReturnable<DeltaTracker> cir) {
        var vanilla = cir.getReturnValue();
        var tracker = TemporalClientClocks.frameTracker(vanilla);
        if (tracker != vanilla) cir.setReturnValue(tracker);
    }

    @ModifyArg(method = "renderFrame", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/client/ClientHooks;fireRenderFramePre(Lnet/minecraft/client/DeltaTracker;)V"))
    private DeltaTracker academy$publishPreRenderClock(DeltaTracker tracker) {
        return TemporalClientClocks.frameTracker(tracker);
    }

    @ModifyArg(method = "renderFrame", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/client/ClientHooks;fireRenderFramePost(Lnet/minecraft/client/DeltaTracker;)V"))
    private DeltaTracker academy$publishPostRenderClock(DeltaTracker tracker) {
        return TemporalClientClocks.frameTracker(tracker);
    }

    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void academy$blockMentalIntrusionAttack(CallbackInfoReturnable<Boolean> cir) {
        if (TerminalHud.Companion.blocksWorldAction(((Minecraft) (Object) this).options.keyAttack)
                || MentalIntrusionClientState.blocksWorldInteraction()
                || PlayerControlClientState.blocksWorldInteraction(true)) {
            NativeStructureMiningClient.abort((Minecraft) (Object) this);
            cir.setReturnValue(false);
            return;
        }
        if (SubLevelClientInteraction.attack((Minecraft) (Object) this)) {
            ActionReplay.markAttack();
            cir.setReturnValue(false);
            return;
        }
        if (NativeStructureMiningClient.startAttack((Minecraft) (Object) this, missTime)) cir.setReturnValue(false);
    }

    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void academy$blockMentalIntrusionMining(boolean down, CallbackInfo ci) {
        if (MentalIntrusionClientState.blocksWorldInteraction()
                || PlayerControlClientState.blocksWorldInteraction(down)) {
            NativeStructureMiningClient.abort((Minecraft) (Object) this);
            ci.cancel();
            return;
        }
        if (SubLevelClientInteraction.continueAttack((Minecraft) (Object) this, down)) {
            ci.cancel();
            return;
        }
        if (NativeStructureMiningClient.continueAttack((Minecraft) (Object) this, down, missTime)) ci.cancel();
    }

    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void startUseItem(CallbackInfo ci) {
        if (TerminalHud.Companion.blocksWorldAction(((Minecraft) (Object) this).options.keyUse)
                || NativeStructureMiningClient.isActive() || SubLevelClientInteraction.isMining()) {
            ci.cancel();
            return;
        }
        if (MentalIntrusionClientState.blocksWorldInteraction()
                || PlayerControlClientState.blocksWorldInteraction(true)) {
            ci.cancel();
            return;
        }
        if (SubLevelClientInteraction.use((Minecraft) (Object) this)) {
            ActionReplay.markUse();
            ci.cancel();
            return;
        }
        if (org.academy.internal.client.structure.NativeStructureClientInteraction.tryUse(
                (Minecraft) (Object) this)) ci.cancel();
    }

    @Inject(method = "runTick", at = @At("HEAD"))
    private void runTick(CallbackInfo info) {
        AbilityAttackInput.tick((Minecraft) (Object) this);
        NeoForge.EVENT_BUS.post(new MainLoopEvent());
        VectorReflectionClientRuntime.tick((Minecraft) (Object) this);
        SubLevelClientInteraction.tick((Minecraft) (Object) this);
        MentalIntrusionClientState.tick();
        MentalResistanceClientState.tick();
        PlayerControlClientState.tick();
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void academy$tickSubLevelContact(CallbackInfo ci) {
        org.academy.internal.client.sublevel.SubLevelClientState.tick();
    }

    @Inject(method = "close", at = @At("HEAD"), require = 0)
    private void close(CallbackInfo ci) {
        VectorReflectionClientRuntime.shutdown();
        org.academy.AcademyCraftClient.closeClientResources();
        MentalIntrusionClientState.clearLocal();
        MentalResistanceClientState.clearLocal();
        PlayerControlClientState.clearLocal();
    }

    /**
     * For ResizeDisplayEvent
     */
    @Inject(method = "resizeGui", at = @At("TAIL"))
    private void resize(CallbackInfo ci) {
        var event = new ResizeDisplayEvent(window.getWidth(), window.getHeight());
        NeoForge.EVENT_BUS.post(event);
    }
}
