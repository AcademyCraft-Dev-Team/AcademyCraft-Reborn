package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Window;
import org.academy.internal.client.sublevel.SubLevelPrediction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionHand;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.common.NeoForge;
import org.academy.AcademyCraftClient;
import org.academy.api.client.ability.ClientAddonHooks;
import org.academy.api.client.hud.terminal.TerminalHud;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.vanilla.MainLoopEvent;
import org.academy.api.client.vanilla.ResizeDisplayEvent;
import org.academy.internal.client.ability.AbilityAttackInput;
import org.academy.internal.client.ability.ActionReplay;
import org.academy.internal.client.ability.InputSovereignty;
import org.academy.internal.client.ability.VectorReflectionClientRuntime;
import org.academy.internal.client.structure.NativeStructureClientInteraction;
import org.academy.internal.client.structure.NativeStructureMiningClient;
import org.academy.internal.client.sublevel.SubLevelClientInteraction;
import org.academy.internal.client.sublevel.SubLevelClientState;
import org.academy.internal.client.time.TemporalClientClocks;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
public abstract class MixinMinecraft {
    @Shadow @Final private DeltaTracker.Timer timer;

    @WrapMethod(method = "runTick")
    private void academy$withRenderClock(boolean advanceGameTime, Operation<Void> original) {
        TemporalClientClocks.beginFrame(Minecraft.class.cast(this), timer, advanceGameTime);
        try {
            original.call(advanceGameTime);
        } finally {
            TemporalClientClocks.endFrame();
        }
    }

    @Inject(method = "getTimer", at = @At("RETURN"), cancellable = true)
    private void academy$getRenderClock(CallbackInfoReturnable<DeltaTracker> cir) {
        var vanilla = cir.getReturnValue();
        var tracker = TemporalClientClocks.frameTracker(vanilla);
        if (tracker != vanilla) cir.setReturnValue(tracker);
    }

    @ModifyArg(method = "runTick", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/client/ClientHooks;fireRenderFramePre(Lnet/minecraft/client/DeltaTracker;)V"))
    private DeltaTracker academy$publishPreRenderClock(DeltaTracker tracker) {
        return TemporalClientClocks.frameTracker(tracker);
    }

    @ModifyArg(method = "runTick", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/client/ClientHooks;fireRenderFramePost(Lnet/minecraft/client/DeltaTracker;)V"))
    private DeltaTracker academy$publishPostRenderClock(DeltaTracker tracker) {
        return TemporalClientClocks.frameTracker(tracker);
    }

    @Shadow
    @Final
    private Window window;

    @Inject(method = "setWindowActive", at = @At("HEAD"))
    private void academy$cancelUnfocusedTaps(boolean active, CallbackInfo ignoredCi) {
        if (!active) InputSystem.cancelPendingTaps();
    }

    @Inject(method = "onResourceLoadFinished", at = @At("RETURN"))
    private void academy$onResourceLoadFinished(CallbackInfo ignoredCi) {
        AcademyCraftClient.onResourceLoadFinished();
    }

    @Inject(method = "runTick", at = @At("HEAD"))
    private void runTick(CallbackInfo ignoredInfo) {
        AbilityAttackInput.tick(Minecraft.class.cast(this));
        NeoForge.EVENT_BUS.post(new MainLoopEvent());
        SubLevelClientInteraction.tick(Minecraft.class.cast(this));
        VectorReflectionClientRuntime.tick(Minecraft.class.cast(this));
        InputSystem.updateImGuiMouseCapture(Minecraft.class.cast(this));
    }

    @Inject(method = "close", at = @At("HEAD"), require = 0)
    private void close(CallbackInfo ignoredCi) {
        VectorReflectionClientRuntime.shutdown();
        AcademyCraftClient.closeClientResources();
    }

    @Inject(method = "resizeDisplay", at = @At("TAIL"))
    private void resize(CallbackInfo ignoredCi) {
        var event = new ResizeDisplayEvent(window.getWidth(), window.getHeight());
        NeoForge.EVENT_BUS.post(event);
    }

    @Shadow public int missTime;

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
    private void academy$attackReached(CallbackInfoReturnable<Boolean> ignoredCir) {
        ActionReplay.markAttack();
    }

    @Inject(method = "continueAttack", at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/client/ClientHooks;onClickInput"))
    private void academy$mineReached(CallbackInfo ignoredCi) {
        ActionReplay.markAttack();
    }

    @Inject(method = "startUseItem", at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/client/ClientHooks;onClickInput"))
    private void academy$useReached(CallbackInfo ignoredCi) {
        ActionReplay.markUse();
    }

    @Inject(method = "handleKeybinds", at = @At("HEAD"))
    private void academy$dispatchAttackInput(CallbackInfo ignoredCi) {
        var minecraft = Minecraft.class.cast(this);
        TemporalClientRuntime.runInputFallback(() -> AbilityAttackInput.handleKeybinds(minecraft));
        if (!TemporalClientRuntime.worldInputFrozen(minecraft)) return;
        var options = minecraft.options;
        academy$discardClicks(options.keyTogglePerspective);
        academy$discardClicks(options.keySmoothCamera);
        academy$discardClicks(options.keySwapOffhand);
        academy$discardClicks(options.keyDrop);
        academy$discardClicks(options.keyPickItem);
        for (var key : options.keyHotbarSlots) academy$discardClicks(key);
    }

    @Unique
    private static void academy$discardClicks(KeyMapping mapping) {
        while (mapping.consumeClick()) {
        }
    }

    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void academy$routeStructureAttack(CallbackInfoReturnable<Boolean> cir) {
        var minecraft = Minecraft.class.cast(this);
        if (TerminalHud.Companion.blocksWorldAction(minecraft.options.keyAttack)
                || TemporalClientRuntime.worldInputFrozen(minecraft)
                || ClientAddonHooks.blocksWorldInteraction(true)) {
            SubLevelClientInteraction.abort(minecraft);
            NativeStructureMiningClient.abort(minecraft);
            cir.setReturnValue(false);
            return;
        }
        if (SubLevelClientInteraction.attack(minecraft, missTime)) {
            NativeStructureMiningClient.abort(minecraft);
        } else if (!NativeStructureMiningClient.startAttack(minecraft, missTime)) {
            return;
        }
        ActionReplay.markAttack();
        cir.setReturnValue(false);
    }

    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void academy$routeStructureMining(boolean down, CallbackInfo ci) {
        var minecraft = Minecraft.class.cast(this);
        if (TerminalHud.Companion.blocksWorldAction(minecraft.options.keyAttack)
                || TemporalClientRuntime.worldInputFrozen(minecraft)
                || ClientAddonHooks.blocksWorldInteraction(down)) {
            SubLevelClientInteraction.abort(minecraft);
            NativeStructureMiningClient.abort(minecraft);
            ci.cancel();
            return;
        }
        if (SubLevelClientInteraction.continueAttack(minecraft, down, missTime)) {
            NativeStructureMiningClient.abort(minecraft);
        } else if (!NativeStructureMiningClient.continueAttack(minecraft, down, missTime)) {
            return;
        }
        ActionReplay.markAttack();
        ci.cancel();
    }

    @WrapMethod(method = "startUseItem")
    private void academy$useStructure(Operation<Void> original) {
        var mc = Minecraft.class.cast(this);
        if (TerminalHud.Companion.blocksWorldAction(mc.options.keyUse)
                || NativeStructureMiningClient.isActive() || SubLevelClientInteraction.isMining()
                || TemporalClientRuntime.worldInputFrozen(mc) || ClientAddonHooks.blocksWorldInteraction(true)) return;
        if (SubLevelClientInteraction.use(mc, () -> original.call())) {
            ActionReplay.markUse();
            return;
        }
        if (!NativeStructureClientInteraction.tryUse(mc)) {
            original.call();
        } else {
            mc.rightClickDelay = 4;
            ActionReplay.markUse();
        }
    }

    @WrapOperation(method = "startUseItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;useItemOn(Lnet/minecraft/client/player/LocalPlayer;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/InteractionResult;"))
    private InteractionResult academy$predictStructure(MultiPlayerGameMode mode, LocalPlayer player, InteractionHand hand,
                                                       BlockHitResult hit, Operation<InteractionResult> original) {
        return hit instanceof SubLevelPrediction.Target target ? target.use(hand) : original.call(mode, player, hand, hit);
    }

    @Inject(method = "pickBlock", at = @At("HEAD"), cancellable = true)
    private void academy$pickStructure(CallbackInfo callback) {
        if (SubLevelClientInteraction.pick(Minecraft.class.cast(this))) callback.cancel();
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void academy$tickSubLevelContact(CallbackInfo ignoredCi) {
        SubLevelClientState.tick();
    }
}
