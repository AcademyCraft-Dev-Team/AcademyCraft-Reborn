package org.academy.internal.client.ability;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;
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
import org.jspecify.annotations.Nullable;

@EventBusSubscriber(Dist.CLIENT)
public final class InputSovereignty {
    private static boolean base;
    private static boolean body;
    private static boolean step;
    private static boolean compensated;

    private InputSovereignty() {}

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
            if (mc.player != player || mc.isPaused() || !player.connection.hasClientLoaded()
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
                player.input.tick();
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
            if (mc.player != event.getEntity() || protectedPlayer(mc) == null) return;
            var options = mc.options;
            var input = event.getInput();
            var keys = new Input(down(options.keyUp), down(options.keyDown), down(options.keyLeft),
                    down(options.keyRight), down(options.keyJump), down(options.keyShift), down(options.keySprint));
            var vector = new Vec2(Boolean.compare(keys.left(), keys.right()),
                    Boolean.compare(keys.forward(), keys.backward())).normalized();
            var actual = input.keyPresses;
            if (keys.forward() && !actual.forward() || keys.backward() && !actual.backward()
                    || keys.left() && !actual.left() || keys.right() && !actual.right()
                    || keys.jump() && !actual.jump() || keys.shift() && !actual.shift()
                    || keys.sprint() && !actual.sprint()) {
                input.keyPresses = keys;
                input.moveVector = vector;
            } else if (Vec2.ZERO.equals(input.moveVector) && !Vec2.ZERO.equals(vector)) {
                input.moveVector = vector;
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
            return vanilla || protectedPlayer(mc) != null && down(key);
        } catch (RuntimeException | LinkageError failure) {
            ControlSovereignty.warn("held key", failure);
            return vanilla;
        }
    }

    private static @Nullable LocalPlayer protectedPlayer(Minecraft mc) {
        var player = mc.player;
        return player != null && ControlSovereignty.inputGuard(player) && mc.isWindowActive()
                && mc.gui.screen() == null && mc.gui.overlay() == null && !TemporalClientRuntime.worldInputFrozen(mc) ? player : null;
    }

    private static boolean protect(Object receiver) {
        try {
            var mc = Minecraft.getInstance();
            var player = mc == null ? null : protectedPlayer(mc);
            return player != null && (receiver == player.input || receiver instanceof KeyMapping);
        } catch (RuntimeException | LinkageError failure) {
            ControlSovereignty.warn("input write", failure);
            return false;
        }
    }

    public static Input filterWrite(ClientInput input, Input value) {
        return protect(input) && Input.EMPTY.equals(value) ? input.keyPresses : value;
    }

    public static Vec2 filterWrite(ClientInput input, Vec2 value) {
        return protect(input) && Vec2.ZERO.equals(value) ? input.moveVector : value;
    }

    public static int filterWrite(KeyMapping key, int value) {
        return value == 0 && protect(key) ? key.clickCount : value;
    }

    public static boolean filterWrite(KeyMapping key, boolean value) {
        return !value && protect(key) ? key.isDown : value;
    }
}
