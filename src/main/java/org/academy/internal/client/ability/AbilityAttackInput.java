package org.academy.internal.client.ability;

import org.academy.api.common.ability.sovereignty.ControlSovereignty;
import org.academy.api.client.input.InputSystem;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.academy.api.client.hud.terminal.TerminalHud;
import org.academy.internal.client.ability.mentalout.MentalIntrusionClientState;
import org.academy.internal.client.ability.mentalout.PlayerControlClientState;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.network.PlayerLeftClickSwingPacket;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;

import java.lang.ref.WeakReference;

/** Logical attack input shared by maintained abilities, independent of melee animations. */
public final class AbilityAttackInput {
    private static WeakReference<@Nullable LocalPlayer> inputPlayer = new WeakReference<>(null);
    private static InputConstants.@Nullable Key heldKey;
    private static InputConstants.@Nullable Key pendingKey;

    private AbilityAttackInput() {}

    public static void tick(Minecraft minecraft) {
        synchronizePlayer(minecraft);
        if (!allowed(minecraft)) {
            heldKey = null;
            pendingKey = null;
        }
    }

    /** Captures the configured gesture before a foreign raw-input handler can consume it. */
    public static void observeInput(Minecraft minecraft, InputConstants.Key key, int action) {
        synchronizePlayer(minecraft);
        if (action == InputConstants.PRESS || action == InputConstants.RELEASE) {
            TerminalHud.Companion.releaseWorldAction(key);
        }
        if (action == InputConstants.RELEASE) {
            if (key.equals(heldKey)) heldKey = null;
            return;
        }
        if (action == InputConstants.PRESS && minecraft.options.keyAttack.matches(key) && allowed(minecraft)) {
            heldKey = key;
            pendingKey = key;
        }
    }

    /** Also accepts queued logical clicks, including programmatically supplied input. */
    public static void keyClicked(InputConstants.Key key) {
        var minecraft = Minecraft.getInstance();
        synchronizePlayer(minecraft);
        if (minecraft.options.keyAttack.matches(key) && allowed(minecraft)) pendingKey = key;
    }

    public static void handleKeybinds(Minecraft minecraft) {
        synchronizePlayer(minecraft);
        var attack = minecraft.options.keyAttack;
        var pressed = attack.getKey().equals(pendingKey);
        pendingKey = null;
        if (!allowed(minecraft)) {
            heldKey = null;
            return;
        }
        if (!attack.getKey().equals(heldKey)) heldKey = null;
        boolean held = ControlSovereignty.inputGuard(minecraft.player) ? InputSystem.isPhysicalDown(attack) : heldKey != null;
        if (pressed || held || attack.isDown()) {
            // A raw press and its vanilla click are one intent. Server cooldowns govern repetition.
            MisakaNetworkClient.send(PlayerLeftClickSwingPacket.INSTANCE);
        }
    }

    private static boolean allowed(Minecraft minecraft) {
        var player = minecraft.player;
        if (player == null || minecraft.level == null || minecraft.gameMode == null
                || minecraft.gui.screen() != null || TerminalHud.Companion.blocksWorldAction(minecraft.options.keyAttack)
                || minecraft.isPaused()
                || !minecraft.mouseHandler.isMouseGrabbed() || !player.isAlive()
                || player.isSpectator() || player.isUsingItem()
                || !minecraft.options.keyAttack.isConflictContextAndModifierActive()
                || MentalIntrusionClientState.blocksWorldInteraction()
                || PlayerControlClientState.blocksWorldInteraction(true)) return false;
        return player.getData(AttachmentTypes.ACTIVATED_BLACK_WING.get())
                || player.getData(AttachmentTypes.ACTIVATED_WHITE_WING.get())
                || player.getData(AttachmentTypes.ACTIVATED_PLATINUM_WING.get());
    }

    private static void synchronizePlayer(Minecraft minecraft) {
        if (inputPlayer.get() != minecraft.player) {
            inputPlayer = new WeakReference<>(minecraft.player);
            heldKey = null;
            pendingKey = null;
        }
    }
}
