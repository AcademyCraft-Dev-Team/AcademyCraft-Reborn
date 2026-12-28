package org.academy.internal.client.ability.meltdowner;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.input.KeyInputEvent;
import org.academy.api.client.input.MouseButtonEvent;
import org.academy.internal.common.ability.meltdowner.skills.lv5.ZeroDimensionPoint;
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferData.Settings;
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferPackets.Action;
import org.jspecify.annotations.Nullable;

/** Temporarily returns control to the world while keeping the originating screen and its draft. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
final class ZeroDimensionWorldPick {
    private record Pick(ZeroDimensionTransferScreen screen, ClientLevel level, LocalPlayer player,
                        Action action, Settings draft, Component hint) {
        boolean matches(Minecraft mc) {
            return mc.level == level && mc.player == player;
        }
    }

    private static @Nullable Pick pick;
    private static InputSystem.@Nullable InputType consumedType;
    private static int consumedKey;

    private ZeroDimensionWorldPick() {}

    static void begin(Action action, Settings draft) {
        var mc = Minecraft.getInstance();
        if (!(mc.gui.screen() instanceof ZeroDimensionTransferScreen screen)
                || mc.player == null || mc.level == null || ZeroDimensionTransferClient.active()) return;
        String label = switch (action) {
            case RECORD_AIM -> "address";
            case CORNER_FIRST -> "first";
            case CORNER_SECOND -> "second";
            default -> throw new IllegalArgumentException("Unsupported world pick " + action);
        };
        var hint = Component.translatable("screen.academy.zero_transfer.pick_world." + label,
                InputSystem.formatKeyBinding(ZeroDimensionPoint.Client.KEY));
        var current = new Pick(screen, mc.level, mc.player, action, draft, hint);
        pick = current;
        mc.gui.setScreen(null);
        if (pick == current && current.matches(mc)) current.player.sendOverlayMessage(hint);
    }

    static boolean active() { return pick != null; }

    static void finish(boolean confirm) {
        var current = pick;
        pick = null;
        var mc = Minecraft.getInstance();
        if (current == null || !current.matches(mc) || !current.player.isAlive()) return;
        var player = current.player;
        player.sendOverlayMessage(Component.empty());
        if (mc.gui.screen() != null) return;
        mc.gui.setScreen(current.screen);
        if (confirm && current.matches(mc) && mc.isWindowActive()) {
            // The server raycast must use the orientation the player just confirmed.
            player.connection.send(new ServerboundMovePlayerPacket.Rot(player.getYRot(), player.getXRot(),
                    player.onGround(), player.horizontalCollision));
            current.screen.submitWorldPick(current.action, current.draft);
        }
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post ignored) {
        if (pick == null) return;
        var mc = Minecraft.getInstance();
        if (!pick.matches(mc) || !pick.player.isAlive()
                || mc.gui.screen() != null || !mc.isWindowActive()) {
            finish(false);
        } else if (pick.player.tickCount % 20 == 0) pick.player.sendOverlayMessage(pick.hint);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onKey(KeyInputEvent event) {
        if (consume(InputSystem.InputType.KEYBOARD, event.key, event.action, event.modifiers)) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMouse(MouseButtonEvent event) {
        if (consume(InputSystem.InputType.MOUSE, event.button, event.action, event.modifiers)) event.setCanceled(true);
    }

    private static boolean consume(InputSystem.InputType type, int key, int action, int modifiers) {
        // A rebound click or a held Escape must not activate controls on the restored screen.
        if (type == consumedType && key == consumedKey) {
            if (action == InputConstants.RELEASE || action == InputConstants.PRESS) consumedType = null;
            if (action != InputConstants.PRESS) return true;
        }
        if (pick == null || action != InputConstants.PRESS || Minecraft.getInstance().gui.screen() != null) return false;
        boolean cancel = type == InputSystem.InputType.KEYBOARD && key == InputConstants.KEY_ESCAPE;
        if (!cancel && !InputSystem.matchesKeyBinding(ZeroDimensionPoint.Client.KEY, type, key, action, modifiers)) return false;
        consumedType = type;
        consumedKey = key;
        finish(!cancel);
        return true;
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut ignored) {
        pick = null;
        consumedType = null;
    }
}
