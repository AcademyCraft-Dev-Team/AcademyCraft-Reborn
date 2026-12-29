package org.academy.internal.client.sublevel;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.client.ClientHooks;
import org.academy.internal.client.structure.NativeStructureInputSync;
import org.academy.internal.client.structure.StructureInput;
import org.academy.internal.client.structure.StructureMiningFeedback;
import org.academy.internal.common.network.SubLevelInteractPacket;
import org.academy.internal.common.network.SubLevelMiningPacket;
import org.academy.internal.common.network.SubLevelMiningProgressPacket;
import org.jspecify.annotations.Nullable;

public final class SubLevelClientInteraction {
    private static final double REACH_PADDING = 0.5;
    private static final long HEARTBEAT_TICKS = 4L;
    private static long nextRequestId = 1;
    private static @Nullable Session session;
    private static long lastSentTick;
    private static long lastInputTick = Long.MIN_VALUE;
    private static long cooldownUntil;
    private static @Nullable ClientLevel level;
    private static @Nullable ClientPacketListener connection;

    private SubLevelClientInteraction() {
    }

    public static boolean use(Minecraft minecraft) {
        var input = StructureInput.capture(minecraft);
        if (input == null) return false;
        var hit = hit(input);
        if (!input.current()) return true;
        if (hit == null) return false;
        var player = input.player();
        if (minecraft.screen != null || player.isSpectator() || player.isHandsBusy()
                || player.isUsingItem() || input.gameMode().isDestroying()) return true;
        var hand = InteractionHand.MAIN_HAND;
        var event = ClientHooks.onClickInput(1, minecraft.options.keyUse, hand);
        if (!input.current()) return true;
        if (event.isCanceled()) {
            if (event.shouldSwingHand()) player.swing(hand);
            return true;
        }
        var stack = player.getItemInHand(hand);
        if (!stack.isItemEnabled(input.level().enabledFeatures())) return true;
        var state = SubLevelClientState.blockState(input.level(), hit.id(), hit.localPosition());
        boolean interactive = state.hasBlockEntity() || state.is(Blocks.LEVER);
        boolean place = stack.getItem() instanceof BlockItem && (!interactive || player.isSecondaryUseActive());
        if (place && player.getCooldowns().isOnCooldown(stack.getItem())) return true;
        if (!NativeStructureInputSync.send(minecraft)) return true;
        SubLevelInteractPacket.send(new SubLevelInteractPacket(hit.id(), hit.localPosition(),
                hit.localFace(), hit.worldPoint(), hand,
                place ? SubLevelInteractPacket.Action.PLACE : SubLevelInteractPacket.Action.USE));
        if (event.shouldSwingHand()) player.swing(hand);
        return true;
    }

    public static boolean attack(Minecraft minecraft) {
        synchronizeLevel(minecraft);
        var input = StructureInput.capture(minecraft);
        if (input == null) { abort(minecraft); return false; }
        var hit = hit(input);
        if (!input.current()) { abort(minecraft); return true; }
        if (hit == null) {
            abort(minecraft);
            return false;
        }
        input.gameMode().stopDestroyBlock();

        if (!input.canMine()) { abort(minecraft); return true; }
        if (gameTime(minecraft) < cooldownUntil || lastInputTick == gameTime(minecraft)) return true;
        lastInputTick = gameTime(minecraft);
        if (miningFeedbackFailed(minecraft, hit) || !input.current()) { abort(minecraft); return true; }
        if (session != null && session.matches(hit)) {
            heartbeat(minecraft, hit);
            return true;
        }
        abort(minecraft);
        if (nextRequestId == Long.MAX_VALUE || !NativeStructureInputSync.send(minecraft)) return true;
        session = new Session(nextRequestId++, hit);
        session.send(SubLevelMiningPacket.Action.START);
        lastSentTick = gameTime(minecraft);
        return true;
    }

    public static boolean continueAttack(Minecraft minecraft, boolean down) {
        synchronizeLevel(minecraft);
        if (!down) {
            abort(minecraft);
            return false;
        }
        var input = StructureInput.capture(minecraft);
        if (input == null) { abort(minecraft); return false; }
        var hit = hit(input);
        if (!input.current()) { abort(minecraft); return true; }
        if (hit == null) {
            abort(minecraft);
            return false;
        }
        if (session == null || !session.matches(hit)) {
            abort(minecraft);
            attack(minecraft);
            return true;
        }
        input.gameMode().stopDestroyBlock();
        if (!input.canMine()) { abort(minecraft); return true; }
        if (lastInputTick != gameTime(minecraft)) {
            lastInputTick = gameTime(minecraft);
            if (miningFeedbackFailed(minecraft, hit) || !input.current()) { abort(minecraft); return true; }
        }
        if (gameTime(minecraft) - lastSentTick < HEARTBEAT_TICKS) return true;
        heartbeat(minecraft, hit);
        return true;
    }

    public static boolean isMining() {
        return session != null;
    }

    public static void tick(Minecraft minecraft) {
        synchronizeLevel(minecraft);
        if (session == null) return;
        var input = StructureInput.capture(minecraft);
        if (input != null && input.canMine() && hit(input) != null && input.current()) return;
        abort(minecraft);
    }

    private static boolean miningFeedbackFailed(Minecraft minecraft, SubLevelClientState.Hit hit) {
        return !StructureMiningFeedback.click(minecraft,
                SubLevelClientState.blockState(minecraft.level, hit.id(), hit.localPosition()), hit.worldPoint(),
                session == null || (gameTime(minecraft) - session.startTick) % 4L == 0);
    }

    public static void accept(SubLevelMiningProgressPacket packet) {
        var minecraft = Minecraft.getInstance();
        synchronizeLevel(minecraft);
        if (session == null || minecraft.player == null || packet.actorEntityId() != minecraft.player.getId()
                || packet.requestId() != session.requestId) return;
        switch (packet.status()) {
            case COMPLETED, ABORTED, REJECTED -> {
                session = null;
                cooldownUntil = gameTime(minecraft) + 5L;
            }
            default -> { }
        }
    }

    private static void synchronizeLevel(Minecraft minecraft) {
        if (level == minecraft.level && connection == minecraft.getConnection()) return;
        level = minecraft.level;
        connection = minecraft.getConnection();
        session = null;
        lastInputTick = Long.MIN_VALUE;
        cooldownUntil = 0;
    }

    private static void heartbeat(Minecraft minecraft, SubLevelClientState.Hit hit) {
        if (session == null) return;
        if (!NativeStructureInputSync.send(minecraft)) {
            abort(minecraft);
            return;
        }
        session.hit = hit;
        session.send(SubLevelMiningPacket.Action.CONTINUE);
        lastSentTick = gameTime(minecraft);
    }

    public static void abort(Minecraft minecraft) {
        var previous = session;
        session = null;
        if (previous == null || minecraft.player == null || minecraft.level != level
                || minecraft.getConnection() != connection) return;
        previous.send(SubLevelMiningPacket.Action.ABORT);
    }

    private static long gameTime(Minecraft minecraft) {
        return minecraft.level == null ? 0L : minecraft.level.getGameTime();
    }

    private static SubLevelClientState.@Nullable Hit hit(StructureInput input) {
        var player = input.player();
        var from = player.getEyePosition();
        var to = from.add(player.getViewVector(1.0F).scale(player.blockInteractionRange() + REACH_PADDING));
        var structure = SubLevelClientState.raycast(input.level(), from, to);
        if (structure == null || !input.current()) return null;
        var host = input.level().clip(new ClipContext(from, to, ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, player));
        return host.getType() == HitResult.Type.BLOCK
                && from.distanceToSqr(host.getLocation()) + 1.0E-7 < from.distanceToSqr(structure.worldPoint())
                ? null : structure;
    }

    private static final class Session {
        private final long requestId;
        private SubLevelClientState.Hit hit;
        private final long startTick;

        private Session(long requestId, SubLevelClientState.Hit hit) {
            this.requestId = requestId;
            this.hit = hit;
            this.startTick = gameTime(Minecraft.getInstance());
        }

        private boolean matches(SubLevelClientState.Hit other) {
            return hit.id().equals(other.id()) && hit.localPosition().equals(other.localPosition());
        }

        private void send(SubLevelMiningPacket.Action action) {
            SubLevelMiningPacket.send(new SubLevelMiningPacket(action, requestId, hit.id(), hit.localPosition(),
                    hit.localFace(), hit.worldPoint(), InteractionHand.MAIN_HAND, hit.inside()));
        }
    }
}
