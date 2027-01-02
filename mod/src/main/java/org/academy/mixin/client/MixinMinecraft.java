package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.NeoForge;
import org.academy.AcademyCraftClient;
import org.academy.api.client.ability.ClientAddonHooks;
import org.academy.api.client.gui.UiFailures;
import org.academy.api.client.gui.frame.UiFrame;
import org.academy.api.client.gui.screen.ScreenDispatcher;
import org.academy.api.client.hud.terminal.TerminalHud;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.vanilla.MainLoopEvent;
import org.academy.api.client.vanilla.ResizeDisplayEvent;
import org.academy.internal.client.ability.AbilityAttackInput;
import org.academy.internal.client.ability.ActionReplay;
import org.academy.internal.client.ability.InputSovereignty;
import org.academy.internal.client.ability.VectorReflectionClientRuntime;
import org.academy.internal.client.hud.HudManager;
import org.academy.internal.client.structure.NativeStructureClientInteraction;
import org.academy.internal.client.structure.NativeStructureMiningClient;
import org.academy.internal.client.sublevel.SubLevelClientInteraction;
import org.academy.internal.client.sublevel.SubLevelClientState;
import org.academy.internal.client.sublevel.SubLevelPrediction;
import org.academy.internal.client.time.TemporalClientClocks;
import org.academy.internal.client.time.TemporalClientRuntime;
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
    protected int missTime;
    @Shadow
    @Final
    private DeltaTracker.Timer deltaTracker;
    @Shadow
    @Final
    private Window window;

    @WrapMethod(method = "renderFrame")
    private void academy$withRenderClock(boolean advanceGameTime, Operation<Void> original) {
        TemporalClientClocks.beginFrame(Minecraft.class.cast(this), deltaTracker, advanceGameTime);
        var failures = new UiFailures();
        failures.attempt(() -> original.call(advanceGameTime));
        failures.attempt(ScreenDispatcher::finishFrame);
        if (AcademyCraftClient.isRenderInitialized()) failures.attempt(HudManager.INSTANCE::finishFrame);
        failures.attempt(TemporalClientClocks::endFrame);
        failures.throwIfAny();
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

    @WrapOperation(method = "renderFrame", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;extract(Lnet/minecraft/client/DeltaTracker;Z)V"))
    private void academy$extractUiFrame(GameRenderer renderer, DeltaTracker tracker, boolean advanceGameTime, Operation<Void> original) {
        UiFrame.INSTANCE.onGameFrame();
        HudManager.INSTANCE.beginFrame();
        original.call(renderer, tracker, advanceGameTime);
        HudManager.INSTANCE.extract((Minecraft) (Object) this);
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

    @Inject(method = "resizeGui", at = @At("TAIL"))
    private void resize(CallbackInfo ignoredCi) {
        var event = new ResizeDisplayEvent(window.getWidth(), window.getHeight());
        NeoForge.EVENT_BUS.post(event);
    }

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

    @Inject(method = "startAttack", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/client/ClientHooks;onClickInput(ILnet/minecraft/client/KeyMapping;Lnet/minecraft/world/InteractionHand;)Lnet/neoforged/neoforge/client/event/InputEvent$InteractionKeyMappingTriggered;"))
    private void academy$attackReached(CallbackInfoReturnable<Boolean> ignoredCir) {
        ActionReplay.markAttack();
    }

    @Inject(method = "continueAttack", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/client/ClientHooks;onClickInput(ILnet/minecraft/client/KeyMapping;Lnet/minecraft/world/InteractionHand;)Lnet/neoforged/neoforge/client/event/InputEvent$InteractionKeyMappingTriggered;"))
    private void academy$mineReached(CallbackInfo ignoredCi) {
        ActionReplay.markAttack();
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
        if (!NativeStructureClientInteraction.tryUse(mc)) original.call();
    }

    @WrapOperation(method = "startUseItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;useItemOn(Lnet/minecraft/client/player/LocalPlayer;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/InteractionResult;"))
    private InteractionResult academy$predictStructure(MultiPlayerGameMode mode, LocalPlayer player, InteractionHand hand,
                                                       BlockHitResult hit, Operation<InteractionResult> original) {
        return hit instanceof SubLevelPrediction.Target target ? target.use(hand) : original.call(mode, player, hand, hit);
    }

    @Inject(method = "pickBlockOrEntity", at = @At("HEAD"), cancellable = true)
    private void academy$pickStructure(CallbackInfo callback) {
        if (SubLevelClientInteraction.pick(Minecraft.class.cast(this))) callback.cancel();
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void academy$tickSubLevelContact(CallbackInfo ignoredCi) {
        SubLevelClientState.tick();
    }
}
