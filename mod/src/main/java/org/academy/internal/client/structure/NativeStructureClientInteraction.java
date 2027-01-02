package org.academy.internal.client.structure;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.Connection;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.neoforged.neoforge.client.ClientHooks;
import org.academy.internal.common.network.NativeStructureRequestSequence;
import org.academy.internal.common.network.NativeStructureUsePacket;
import org.academy.internal.common.network.NativeStructureUseResultPacket;
import org.academy.internal.common.structure.space.NativeStructurePlacementPolicy;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.api.client.network.ClientReceiveContext;

import java.lang.ref.WeakReference;
import java.util.Objects;

public final class NativeStructureClientInteraction {
    private static final boolean SMOKE = Boolean.getBoolean("academy.nativeStructureMultiplayerSmoke")
            || Boolean.getBoolean("academy.nativeStructureProjectionSmoke")
            || Boolean.getBoolean("academy.nativeStructurePlacementSmoke")
            || Boolean.getBoolean("academy.nativeStructureChestSmoke");
    private static long lastUseTick = Long.MIN_VALUE;
    private static WeakReference<@Nullable ClientLevel> lastLevel = new WeakReference<>(null);
    private static WeakReference<@Nullable Connection> connection = new WeakReference<>(null);
    private static NativeStructureRequestSequence requests = new NativeStructureRequestSequence();
    private static @Nullable NativeStructureUseResultPacket lastAcknowledgement;

    private NativeStructureClientInteraction() {
    }

    public static boolean tryUse(Minecraft minecraft) {
        synchronizeConnection(minecraft);
        var input = StructureInput.capture(minecraft);
        if (input == null) return false;
        var player = input.player();
        if (minecraft.gui.screen() != null
                || minecraft.getCameraEntity() != player || player.isSpectator() || !player.getAbilities().mayBuild
                || player.isHandsBusy() || player.isUsingItem() || input.gameMode().isDestroying()) return false;
        var picked = NativeStructureRaycast.pick(player, player.blockInteractionRange(), 1.0F).orElse(null);
        if (!input.current()) return true;
        if (picked == null) return false;

        minecraft.rightClickDelay = 4;
        if (player.isPassenger()) return true;
        var state = picked.projection().view().getBlockState(picked.structureHit().block().localPosition());
        var selection = NativeStructurePlacementPolicy.selectAction(player.getMainHandItem(),
                player.getOffhandItem(), player.isSecondaryUseActive(), state);
        long tick = input.level().getGameTime();
        if (lastLevel.get() == input.level() && tick >= lastUseTick && tick - lastUseTick < 4) return true;
        lastLevel = new WeakReference<>(input.level());
        lastUseTick = tick;
        for (var hand : InteractionHand.values()) {
            var swingAnimation = player.getItemInHand(hand).getInteractAnimation();
            var inputEvent = ClientHooks.onClickInput(1, minecraft.options.keyUse, hand);
            if (!input.current()) return true;
            if (inputEvent.isCanceled()) {
                if (inputEvent.shouldSwingHand()) player.swing(hand, swingAnimation, false);
                return true;
            }
            var held = player.getItemInHand(hand);
            if (!held.isItemEnabled(input.level().enabledFeatures())) return true;

            var current = NativeStructurePlacementPolicy.selectAction(player.getMainHandItem(),
                    player.getOffhandItem(), player.isSecondaryUseActive(), state);
            if (!Objects.equals(selection, current)) return true;
            if (selection != null) {
                if (hand != selection.hand()) continue;
                if (selection.action() == NativeStructurePlacementPolicy.Action.PLACE
                        && player.getCooldowns().isOnCooldown(held)) return true;

                var latest = NativeStructureRaycast.pick(player, player.blockInteractionRange(), 1.0F).orElse(null);
                if (!input.current() || latest == null || !latest.structureHit().block().equals(picked.structureHit().block())
                        || latest.projection().view().getBlockState(latest.localPosition()) != state
                        || requests.highest() == Long.MAX_VALUE || !NativeStructureInputSync.send(minecraft))
                    return true;
                MisakaNetworkClient.send(new NativeStructureUsePacket(requests.next(), latest.structureHit(), hand));
                if (inputEvent.shouldSwingHand()) player.swing(hand, swingAnimation, false);
                return true;
            }
            if (!held.isEmpty()) {

                var result = input.gameMode().useItem(player, hand);
                if (result instanceof InteractionResult.Success success) {
                    if (success.swingSource() == InteractionResult.SwingSource.PREDICTED && inputEvent.shouldSwingHand()) {
                        player.swing(hand, swingAnimation, false);
                    }
                    player.itemUsed(hand);
                    return true;
                }
            }
        }

        return true;
    }

    public static void accept(NativeStructureUseResultPacket packet, ClientReceiveContext received) {
        var minecraft = Minecraft.getInstance();

        if (minecraft.getConnection() == null || received.listener() != minecraft.getConnection()) return;
        synchronizeConnection(minecraft);
        if (requests.acknowledge(packet.requestId())) {

            lastAcknowledgement = new NativeStructureUseResultPacket(packet.requestId(), packet.status());
        }
    }

    private static void synchronizeConnection(Minecraft minecraft) {
        var listener = minecraft.getConnection();
        var current = listener == null ? null : listener.getConnection();
        if (connection.get() == current) return;
        connection = new WeakReference<>(current);
        requests = new NativeStructureRequestSequence();
        lastAcknowledgement = null;
        lastUseTick = Long.MIN_VALUE;
        lastLevel = new WeakReference<>(null);
    }

    public static long lastRequestId() {
        synchronizeConnection(Minecraft.getInstance());
        return SMOKE ? requests.highest() : 0;
    }

    public static @Nullable NativeStructureUseResultPacket lastAcknowledgement() {
        synchronizeConnection(Minecraft.getInstance());
        return SMOKE ? lastAcknowledgement : null;
    }
}
