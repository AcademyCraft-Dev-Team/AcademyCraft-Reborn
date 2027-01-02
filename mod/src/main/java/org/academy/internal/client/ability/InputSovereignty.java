package org.academy.internal.client.ability;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import org.academy.api.client.hud.terminal.TerminalHud;
import org.academy.api.client.input.InputSystem;
import org.academy.api.common.ability.sovereignty.ControlSovereignty;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.academy.internal.common.ability.accelerator.flight.WingFlightPose;
import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;

@EventBusSubscriber(Dist.CLIENT)
public final class InputSovereignty {
    private static boolean base;
    private static boolean body;
    private static boolean step;
    private static boolean compensated;

    private InputSovereignty() {
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void begin(ClientTickEvent.Pre ignored) {
        base = body = step = compensated = false;
    }

    public static void baseTick(LocalPlayer player) {
        if (Minecraft.getInstance().player == player) base = true;
    }

    public static void beforeStep(LocalPlayer player) {
        if (Minecraft.getInstance().player == player) body = true;
    }

    public static void stepped(LocalPlayer player) {
        if (Minecraft.getInstance().player == player) step = true;
    }

    public static void recover(LocalPlayer player, Runnable vanillaStep) {
        if (compensated || base && body && step) return;
        try {
            var mc = Minecraft.getInstance();
            if (mc.player != player || mc.isPaused() || !player.connection.isAcceptingMessages()
                    || !hasChunkAt(player.level(), player.blockPosition())
                    || player.isRemoved() || !player.isAlive() || TemporalClientRuntime.worldInputFrozen(mc)) return;
            compensated = true;
            if (!ControlSovereignty.inputGuard(player)) {
                if (!step && WingFlightPose.hasActiveWing(player)) WingFlightClient.travel(player);
                return;
            }
            if (!base) player.baseTick();
            if (!body) player.updatingUsingItem();
            if (!body && !step) player.aiStep();
            if (!step) {
                step = true;
                player.input.tick(player.isMovingSlowly(), (float) player.getAttributeValue(Attributes.SNEAKING_SPEED));
                ClientHooks.onMovementInputUpdate(player, player.input);
                vanillaStep.run();
            }
        } catch (RuntimeException | LinkageError failure) {
            ControlSovereignty.warn("local tick", failure);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void update(MovementInputUpdateEvent event) {
        try {
            var mc = Minecraft.getInstance();
            if (mc.player != event.getEntity() || !protectedInput(mc)) return;
            var options = mc.options;
            var input = event.getInput();
            boolean up = down(options.keyUp);
            boolean down = down(options.keyDown);
            boolean left = down(options.keyLeft);
            boolean right = down(options.keyRight);
            boolean jump = down(options.keyJump);
            boolean shift = down(options.keyShift);
            boolean missing = up && !input.up || down && !input.down || left && !input.left
                    || right && !input.right || jump && !input.jumping || shift && !input.shiftKeyDown;
            if (missing) {
                input.up = up;
                input.down = down;
                input.left = left;
                input.right = right;
                input.jumping = jump;
                input.shiftKeyDown = shift;
            }
            if (missing || input.leftImpulse == 0 && input.forwardImpulse == 0) {
                var speed = mc.player.isMovingSlowly() ? (float) mc.player.getAttributeValue(Attributes.SNEAKING_SPEED) : 1.0F;
                input.leftImpulse = Boolean.compare(left, right) * speed;
                input.forwardImpulse = Boolean.compare(up, down) * speed;
            }
        } catch (RuntimeException | LinkageError failure) {
            ControlSovereignty.warn("movement", failure);
        }
    }

    private static boolean down(KeyMapping key) {
        return InputSystem.isPhysicalDown(key) && key.isConflictContextAndModifierActive();
    }

    public static boolean held(KeyMapping key, boolean vanilla) {
        try {
            var mc = Minecraft.getInstance();
            if (key != mc.options.keyUse && key != mc.options.keyAttack) return vanilla;
            if (TerminalHud.Companion.blocksWorldAction(key)) return false;
            return vanilla || protectedInput(mc) && down(key);
        } catch (RuntimeException | LinkageError failure) {
            ControlSovereignty.warn("held key", failure);
            return vanilla;
        }
    }

    private static boolean protectedInput(Minecraft mc) {
        return mc.player != null && ControlSovereignty.inputGuard(mc.player) && mc.isWindowActive()
                && mc.screen == null && mc.getOverlay() == null && !TemporalClientRuntime.worldInputFrozen(mc);
    }

    private static boolean protect(Object receiver) {
        try {
            var mc = Minecraft.getInstance();
            var player = mc == null ? null : mc.player;
            return player != null && protectedInput(mc) && (receiver == player.input || receiver instanceof KeyMapping);
        } catch (RuntimeException | LinkageError failure) {
            ControlSovereignty.warn("input write", failure);
            return false;
        }
    }

    public static boolean filterWrite(Input input, boolean current, boolean requested) {
        return !requested && protect(input) ? current : requested;
    }

    public static float filterWrite(Input input, float current, float requested) {
        return requested == 0 && protect(input) ? current : requested;
    }

    public static int filterWrite(KeyMapping key, int value) {
        return value == 0 && protect(key) ? key.clickCount : value;
    }

    public static boolean filterWrite(KeyMapping key, boolean value) {
        return !value && protect(key) ? key.isDown : value;
    }
}
