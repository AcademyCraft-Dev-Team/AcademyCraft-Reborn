package org.academy.internal.client.ability;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.common.CommonHooks;
import org.academy.api.client.ability.ClientAddonHooks;
import org.academy.api.client.hud.terminal.TerminalHud;
import org.academy.api.client.input.InputSystem;
import org.academy.api.common.ability.sovereignty.ControlSovereignty;
import org.academy.internal.client.structure.NativeStructureMiningClient;
import org.academy.internal.client.sublevel.SubLevelClientInteraction;
import org.academy.internal.client.time.TemporalClientRuntime;

public final class ActionReplay {
    private static boolean armed;
    private static boolean held;
    private static boolean attack;
    private static boolean use;
    private static boolean pressed;
    private static boolean attacked;
    private static boolean used;
    private static boolean using;
    private static int miss;

    private ActionReplay() {
    }

    public static void begin(Minecraft mc) {
        armed = false;
        try {
            if (mc.player == null || !ControlSovereignty.actionReplay(mc.player) || blocked(mc)) {
                held = false;
                return;
            }
            attack = !TerminalHud.Companion.blocksWorldAction(mc.options.keyAttack)
                    && InputSystem.isPhysicalDown(mc.options.keyAttack) && mc.options.keyAttack.isConflictContextAndModifierActive();
            use = !TerminalHud.Companion.blocksWorldAction(mc.options.keyUse)
                    && InputSystem.isPhysicalDown(mc.options.keyUse) && mc.options.keyUse.isConflictContextAndModifierActive();
            pressed = attack && !held;
            held = attack;
            using = mc.player.isUsingItem();
            miss = mc.missTime;
            attacked = used = false;
            armed = true;
        } catch (RuntimeException | LinkageError failure) {
            ControlSovereignty.warn("action sample", failure);
        }
    }

    private static boolean blocked(Minecraft mc) {
        return mc.player == null || mc.level == null || mc.gameMode == null || mc.gui.screen() != null
                || mc.gui.overlay() != null || TerminalHud.Companion.isActive()
                || !mc.isWindowActive() || !mc.mouseHandler.isMouseGrabbed()
                || mc.isPaused() || mc.player.isHandsBusy() || mc.player.isSpectator()
                || TemporalClientRuntime.worldInputFrozen(mc) || ClientAddonHooks.blocksWorldInteraction(true)
                || NativeStructureMiningClient.isActive() || SubLevelClientInteraction.isMining();
    }

    public static void markAttack() {
        if (armed) attacked = true;
    }

    public static void markUse() {
        if (armed) used = true;
    }

    static boolean missing(boolean down, boolean handled, boolean busy, int delay) {
        return down && !handled && !busy && delay <= 0;
    }

    public static void finish(Minecraft mc) {
        if (!armed) return;
        armed = false;
        try {
            if (blocked(mc)) return;
            var player = mc.player;
            var hit = mc.hitResult;
            if (hit == null || player == null || player.isUsingItem() || using) return;
            if (missing(attack, attacked, false, Math.max(miss, mc.missTime))) attack(mc, player, hit);
            if (mc.gameMode == null || mc.player == null || mc.level == null) return;
            if (missing(use, used, mc.gameMode.isDestroying() || mc.player.isUsingItem(), mc.rightClickDelay))
                use(mc, mc.player);
        } catch (RuntimeException | LinkageError failure) {
            ControlSovereignty.warn("action replay", failure);
        }
    }

    private static void attack(Minecraft mc, LocalPlayer player, HitResult hit) {
        if (mc.level == null) return;
        var stack = player.getMainHandItem();
        var hand = InteractionHand.MAIN_HAND;
        if (!stack.isItemEnabled(mc.level.enabledFeatures()) || player.cannotAttackWithItem(stack, 0)) return;
        var piercing = stack.get(DataComponents.PIERCING_WEAPON);
        if (!pressed && (hit.getType() != HitResult.Type.BLOCK || piercing != null)) return;
        var event = ClientHooks.onClickInput(0, mc.options.keyAttack, hand);
        if (mc.player == null || mc.level == null || mc.gameMode == null) return;
        if (event.isCanceled()) {
            if (event.shouldSwingHand()) player.swing(hand, stack.getAttackAnimation(), false);
            return;
        }
        if (piercing != null) {
            if (event.shouldSwingHand()) mc.gameMode.piercingAttack(stack.getAttackAnimation(), piercing);
            return;
        }
        if (hit instanceof EntityHitResult entity) {
            var range = stack.get(DataComponents.ATTACK_RANGE);
            if (range == null || range.isInRange(player, hit.getLocation()))
                mc.gameMode.attack(player, entity.getEntity());
        } else if (hit.getType() == HitResult.Type.BLOCK && hit instanceof BlockHitResult block
                && !mc.level.getBlockState(block.getBlockPos()).isAir()) {
            if (pressed) mc.gameMode.startDestroyBlock(block.getBlockPos(), block.getDirection());
            else if (!mc.gameMode.continueDestroyBlock(block.getBlockPos(), block.getDirection())) return;
        } else if (pressed) {
            if (mc.gameMode.hasMissTime()) mc.missTime = 10;
            player.resetAttackStrengthTicker();
            CommonHooks.onEmptyLeftClick(player);
        } else return;
        if (event.shouldSwingHand()) {
            player.swing(hand, stack.getAttackAnimation(), false);
            player.connection.send(ServerboundPunchPacket.INSTANCE);
        }
    }

    private static void use(Minecraft mc, LocalPlayer player) {
        mc.rightClickDelay = 4;
        for (var hand : InteractionHand.values()) {
            if (mc.level == null) return;
            var stack = player.getItemInHand(hand);
            if (!stack.isItemEnabled(mc.level.enabledFeatures())) return;
            var animation = stack.getInteractAnimation();
            var event = ClientHooks.onClickInput(1, mc.options.keyUse, hand);
            if (mc.player == null || mc.level == null || mc.gameMode == null) return;
            if (event.isCanceled()) {
                if (event.shouldSwingHand()) player.swing(hand, animation, false);
                return;
            }
            InteractionResult result = InteractionResult.PASS;
            int count = stack.getCount();
            if (mc.hitResult instanceof EntityHitResult hit) {
                var entity = hit.getEntity();
                if (!mc.level.getWorldBorder().isWithinBounds(entity.blockPosition())) return;
                if (player.isWithinEntityInteractionRange(entity, 0))
                    result = mc.gameMode.interact(player, entity, hit, hand);
            } else if (mc.hitResult instanceof BlockHitResult block && block.getType() == HitResult.Type.BLOCK) {
                result = mc.gameMode.useItemOn(player, hand, block);
                if (result instanceof InteractionResult.Fail) return;
            } else if (stack.isEmpty()) CommonHooks.onEmptyClick(player, hand);
            if (mc.player == null || mc.level == null || mc.gameMode == null) return;
            boolean air = !(result instanceof InteractionResult.Success);
            if (air && !stack.isEmpty()) result = mc.gameMode.useItem(player, hand);
            if (result instanceof InteractionResult.Success success) {
                boolean swing = success.swingSource() == InteractionResult.SwingSource.PREDICTED && event.shouldSwingHand();
                if (swing) player.swing(hand, animation, false);
                if (air || swing && mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.BLOCK && !stack.isEmpty()
                        && (stack.getCount() != count || player.hasInfiniteMaterials())) player.itemUsed(hand);
                return;
            }
        }
    }
}
