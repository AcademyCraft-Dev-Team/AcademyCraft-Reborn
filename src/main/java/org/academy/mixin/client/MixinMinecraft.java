package org.academy.mixin.client;

import org.academy.internal.client.sublevel.SubLevelPrediction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionHand;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import org.academy.api.client.hud.HudManager;
import org.academy.api.client.gui.frame.UiFrame;
import org.academy.api.client.gui.screen.ScreenDispatcher;
import net.minecraft.client.renderer.GameRenderer;
import org.academy.internal.client.gui.UiFailures;
import org.academy.AcademyCraftClient;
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
import org.academy.internal.client.structure.NativeStructureClientInteraction;
import org.academy.internal.client.structure.NativeStructureMiningClient;
import org.academy.internal.client.sublevel.SubLevelClientInteraction;
import org.academy.internal.client.sublevel.SubLevelClientState;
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
    @WrapOperation(method = "renderFrame", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;extract(Lnet/minecraft/client/DeltaTracker;Z)V"))
    private void academy$extractUiFrame(GameRenderer renderer, DeltaTracker tracker, boolean advanceGameTime, Operation<Void> original) {
        UiFrame.INSTANCE.onGameFrame();
        HudManager.INSTANCE.beginFrame();
        original.call(renderer, tracker, advanceGameTime);
        HudManager.INSTANCE.extract((Minecraft) (Object) this);
    }

    @Shadow @Final private DeltaTracker.Timer deltaTracker;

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

    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void academy$blockMentalIntrusionAttack(CallbackInfoReturnable<Boolean> cir) {
        if (TerminalHud.Companion.blocksWorldAction(Minecraft.class.cast(this).options.keyAttack)
                || MentalIntrusionClientState.blocksWorldInteraction()
                || PlayerControlClientState.blocksWorldInteraction(true)) {
            NativeStructureMiningClient.abort(Minecraft.class.cast(this));
            cir.setReturnValue(false);
            return;
        }
        if (SubLevelClientInteraction.attack(Minecraft.class.cast(this), missTime)) {
            ActionReplay.markAttack();
            cir.setReturnValue(false);
            return;
        }
        if (NativeStructureMiningClient.startAttack(Minecraft.class.cast(this), missTime)) cir.setReturnValue(false);
    }

    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void academy$blockMentalIntrusionMining(boolean down, CallbackInfo ci) {
        if (MentalIntrusionClientState.blocksWorldInteraction()
                || PlayerControlClientState.blocksWorldInteraction(down)) {
            NativeStructureMiningClient.abort(Minecraft.class.cast(this));
            ci.cancel();
            return;
        }
        if (SubLevelClientInteraction.continueAttack(Minecraft.class.cast(this), down, missTime)) {
            ci.cancel();
            return;
        }
        if (NativeStructureMiningClient.continueAttack(Minecraft.class.cast(this), down, missTime)) ci.cancel();
    }

    @WrapMethod(method = "startUseItem")
    private void academy$useStructure(Operation<Void> original) {
        var mc = Minecraft.class.cast(this);
        if (TerminalHud.Companion.blocksWorldAction(mc.options.keyUse)
                || NativeStructureMiningClient.isActive() || SubLevelClientInteraction.isMining()
                || MentalIntrusionClientState.blocksWorldInteraction()
                || PlayerControlClientState.blocksWorldInteraction(true)) return;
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

    @Inject(method = "runTick", at = @At("HEAD"))
    private void runTick(CallbackInfo ignoredInfo) {
        AbilityAttackInput.tick(Minecraft.class.cast(this));
        NeoForge.EVENT_BUS.post(new MainLoopEvent());
        VectorReflectionClientRuntime.tick(Minecraft.class.cast(this));
        SubLevelClientInteraction.tick(Minecraft.class.cast(this));
        MentalIntrusionClientState.tick();
        MentalResistanceClientState.tick();
        PlayerControlClientState.tick();
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void academy$tickSubLevelContact(CallbackInfo ignoredCi) {
        SubLevelClientState.tick();
    }

    @Inject(method = "close", at = @At("HEAD"), require = 0)
    private void close(CallbackInfo ignoredCi) {
        VectorReflectionClientRuntime.shutdown();
        AcademyCraftClient.closeClientResources();
        MentalIntrusionClientState.clearLocal();
        MentalResistanceClientState.clearLocal();
        PlayerControlClientState.clearLocal();
    }

    /**
     * For ResizeDisplayEvent
     */
    @Inject(method = "resizeGui", at = @At("TAIL"))
    private void resize(CallbackInfo ignoredCi) {
        var event = new ResizeDisplayEvent(window.getWidth(), window.getHeight());
        NeoForge.EVENT_BUS.post(event);
    }
}
