package org.academy.internal.client.sublevel;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.common.CommonHooks;
import org.academy.internal.client.structure.NativeStructureInputSync;
import org.academy.internal.client.structure.NativeStructureRaycast;
import org.academy.internal.client.structure.StructureInput;
import org.academy.internal.client.structure.StructureMiningFeedback;
import org.academy.internal.common.network.SubLevelInteractPacket;
import org.academy.internal.common.network.SubLevelMiningPacket;
import org.academy.internal.common.network.SubLevelMiningProgressPacket;
import org.academy.internal.common.network.SubLevelViewVersion;
import org.academy.internal.common.sublevel.SubLevelId;
import org.jspecify.annotations.Nullable;

public final class SubLevelClientInteraction {
    private static final long HEARTBEAT_TICKS = 4L;
    private static long nextRequestId = 1;
    private static @Nullable Session session;
    private static long lastSentTick;
    private static long lastInputTick = Long.MIN_VALUE;
    private static long cooldownUntil;
    private static @Nullable ClientLevel level;
    private static @Nullable ClientPacketListener connection;
    private static @Nullable PickCache pickCache;

    private SubLevelClientInteraction() {
    }

    public static boolean use(Minecraft minecraft, Runnable vanilla) {
        var input = StructureInput.capture(minecraft);
        if (input == null) return false;
        var hit = hit(input);
        if (hit == null) return false;
        var player = input.player();
        if (!input.current() || minecraft.gui.screen() != null || minecraft.getCameraEntity() != player
                || player.isSpectator() || !player.isAlive() || player.isPassenger() || player.isUsingItem())
            return true;
        var previous = minecraft.hitResult;
        var target = new SubLevelPrediction.Target(input, hit);
        minecraft.hitResult = target;
        try {
            vanilla.run();
        } finally {
            if (minecraft.hitResult == target) minecraft.hitResult = previous;
        }
        return true;
    }

    public static boolean pick(Minecraft minecraft) {
        var input = StructureInput.capture(minecraft);
        if (input == null || minecraft.getCameraEntity() != input.player()) return false;
        var hit = hit(input);
        if (hit == null) return false;
        if (ClientHooks.onClickInput(2, minecraft.options.keyPickItem, InteractionHand.MAIN_HAND).isCanceled()
                || !input.current() || !NativeStructureInputSync.send(minecraft)) return true;
        var action = minecraft.hasControlDown() ? SubLevelInteractPacket.Action.PICK_DATA : SubLevelInteractPacket.Action.PICK;
        SubLevelInteractPacket.send(new SubLevelInteractPacket(hit.id(), hit.localPosition(), hit.face(), hit.localPoint(),
                InteractionHand.MAIN_HAND, action, hit.version()));
        return true;
    }

    public static boolean attack(Minecraft minecraft, int missTime) {
        return mine(minecraft, true, missTime);
    }

    public static boolean continueAttack(Minecraft minecraft, boolean down, int missTime) {
        return mine(minecraft, down, missTime);
    }

    private static boolean mine(Minecraft minecraft, boolean down, int missTime) {
        synchronizeLevel(minecraft);
        if (!down) {
            abort(minecraft);
            return false;
        }
        var input = StructureInput.capture(minecraft);
        if (input == null) {
            abort(minecraft);
            return false;
        }
        var hit = hit(input);
        if (!input.current()) {
            abort(minecraft);
            return true;
        }
        if (hit == null) {
            abort(minecraft);
            return false;
        }
        input.gameMode().stopDestroyBlock();

        if (missTime > 0 || !input.canMine()) {
            abort(minecraft);
            return true;
        }
        if (session != null && !session.matches(input, hit)) abort(minecraft);
        if (gameTime(minecraft) < cooldownUntil || lastInputTick == gameTime(minecraft)) return true;
        lastInputTick = gameTime(minecraft);
        if (!miningFeedback(input, hit) || !input.current()) {
            abort(minecraft);
            return true;
        }
        if (session != null) {
            if (gameTime(minecraft) - lastSentTick >= HEARTBEAT_TICKS) heartbeat(minecraft, hit);
            return true;
        }
        if (nextRequestId == Long.MAX_VALUE || !NativeStructureInputSync.send(minecraft)) return true;
        session = new Session(nextRequestId++, hit, input);
        send(minecraft, SubLevelMiningPacket.Action.START);
        lastSentTick = gameTime(minecraft);
        return true;
    }

    public static boolean isMining() {
        return session != null;
    }

    public static void tick(Minecraft minecraft) {
        synchronizeLevel(minecraft);
        if (session == null) return;
        var input = StructureInput.capture(minecraft);
        if (input != null && input.canMine() && minecraft.options.keyAttack.isDown()
                && minecraft.mouseHandler.isMouseGrabbed() && gameTime(minecraft) - session.lastUpdate <= 100) {
            var hit = hit(input);
            if (hit != null && input.current() && session != null && session.matches(input, hit)) return;
        }
        abort(minecraft);
    }

    private static boolean miningFeedback(StructureInput input, SubLevelClientState.Hit hit) {
        var mc = input.client();
        var state = hit.view().getBlockState(hit.localPosition());
        var prediction = new SubLevelPrediction(input, hit);
        var player = input.player();
        var active = session;
        var event = ClientHooks.onClickInput(0, mc.options.keyAttack, InteractionHand.MAIN_HAND);
        if (!input.current()) return false;
        if (event.shouldSwingHand()) StructureMiningFeedback.swing(mc);
        if (event.isCanceled()) return false;
        return prediction.call(() -> {
            var pos = prediction.position();
            if (active == null) {
                var click = CommonHooks.onLeftClickBlock(player, pos, hit.face(), ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
                if (click.isCanceled() || click.getUseItem().isFalse()) return false;
                if (!player.getAbilities().instabuild && !click.getUseBlock().isFalse())
                    state.attack(input.level(), pos, player);
            } else {
                var hold = CommonHooks.onClientMineHold(player, pos, hit.face());
                if (hold.isCanceled() || hold.getUseItem().isFalse()) return false;
                float increment = state.getDestroyProgress(player, input.level(), pos);
                if (increment > 0) active.progress = Math.min(1, active.progress + increment);
            }
            if (!player.getAbilities().instabuild && event.shouldSwingHand())
                StructureMiningFeedback.effects(mc, state, pos, hit.face(), hit.worldPoint(),
                        active == null || (gameTime(mc) - active.startTick) % 4L == 0);
            return true;
        });
    }

    static int predictedStage(SubLevelId id, BlockPos local) {
        var active = session;
        if (active == null || !active.id.equals(id) || !active.local.equals(local) || active.progress <= 0) return -1;
        return Math.min(9, (int) (active.progress * 10));
    }

    public static void accept(SubLevelMiningProgressPacket packet) {
        var minecraft = Minecraft.getInstance();
        synchronizeLevel(minecraft);
        if (session == null || minecraft.player == null || packet.actorEntityId() != minecraft.player.getId()
                || packet.requestId() != session.requestId) return;
        if (packet.sequence() > 0 && packet.sequence() <= session.lastSequence) return;
        session.lastSequence = packet.sequence();
        session.lastUpdate = gameTime(minecraft);
        switch (packet.status()) {
            case COMPLETED -> {
                session = null;
                cooldownUntil = gameTime(minecraft) + 5L;
            }
            case ABORTED, REJECTED -> session = null;
            default -> {
            }
        }
    }

    private static void synchronizeLevel(Minecraft minecraft) {
        if (level == minecraft.level && connection == minecraft.getConnection()) return;
        level = minecraft.level;
        connection = minecraft.getConnection();
        session = null;
        pickCache = null;
        SubLevelMiningClient.clear();
        lastInputTick = Long.MIN_VALUE;
        cooldownUntil = 0;
    }

    private static void heartbeat(Minecraft minecraft, SubLevelClientState.Hit hit) {
        var action = SubLevelMiningPacket.Action.CONTINUE;
        if (session == null) return;
        session.face = hit.face();
        session.point = hit.localPoint();
        session.inside = hit.inside();
        send(minecraft, action);
        lastSentTick = gameTime(minecraft);
    }

    private static void send(Minecraft minecraft, SubLevelMiningPacket.Action action) {
        if (session == null) return;
        if (minecraft.player == null || minecraft.level == null) return;
        SubLevelMiningPacket.send(new SubLevelMiningPacket(action, session.requestId, session.id, session.local,
                session.face, session.point, InteractionHand.MAIN_HAND, session.inside, session.version));
    }

    public static void abort(@Nullable Minecraft minecraft) {
        var previous = session;
        session = null;
        if (previous == null || minecraft == null || minecraft.player == null || minecraft.level == null) return;
        SubLevelMiningPacket.send(new SubLevelMiningPacket(SubLevelMiningPacket.Action.ABORT, previous.requestId,
                previous.id, previous.local, previous.face, previous.point, InteractionHand.MAIN_HAND, false, previous.version));
    }

    private static long gameTime(Minecraft minecraft) {
        return minecraft.level == null ? 0L : minecraft.level.getGameTime();
    }

    public static SubLevelClientState.@Nullable Hit hit(StructureInput input) {
        var player = input.player();
        var mc = input.client();
        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        var from = player.getEyePosition(partial);
        var look = player.getViewVector(partial);
        double reach = player.blockInteractionRange();
        var revision = SubLevelClientState.pickRevision();
        var cached = pickCache;
        if (cached != null && cached.player == player && cached.host == mc.hitResult && cached.partial == partial
                && cached.revision == revision && cached.reach == reach && from.equals(cached.eye) && look.equals(cached.look))
            return cached.result;
        var result = resolve(input, from, look, reach, partial);
        pickCache = new PickCache(player, mc.hitResult, partial, revision, reach, from, look, result);
        return result;
    }

    private static SubLevelClientState.@Nullable Hit resolve(StructureInput input, Vec3 from, Vec3 look, double reach, float partial) {
        var mc = input.client();
        var player = input.player();
        var to = from.add(look.scale(reach));
        var structure = SubLevelClientState.raycast(input.level(), from, to, partial);
        if (structure == null || !input.current()) return null;
        double distance = from.distanceToSqr(structure.worldPoint());
        var host = mc.hitResult;
        if (host != null && host.getType() != HitResult.Type.MISS
                && from.distanceToSqr(host.getLocation()) <= distance + 1.0e-7) return null;
        var other = NativeStructureRaycast.pick(player, reach, partial, from, look).orElse(null);
        return other != null && other.distanceSquared() <= distance ? null : structure;
    }

    private record PickCache(LocalPlayer player, @Nullable HitResult host, float partial,
                             long revision, double reach, Vec3 eye, Vec3 look,
                             SubLevelClientState.@Nullable Hit result) {
    }

    private static final class Session {
        private final long requestId;
        private final SubLevelId id;
        private final SubLevelViewVersion version;
        private final BlockPos local;
        private final BlockState state;
        private final ItemStack tool;
        private final int slot;
        private final long startTick;
        private long lastUpdate;
        private long lastSequence;
        private float progress;
        private boolean inside;
        private Direction face;
        private Vec3 point;

        private Session(long requestId, SubLevelClientState.Hit hit, StructureInput input) {
            this.requestId = requestId;
            this.id = hit.id();
            this.version = hit.version();
            this.local = hit.localPosition();
            this.face = hit.face();
            this.point = hit.localPoint();
            this.inside = hit.inside();
            this.startTick = this.lastUpdate = gameTime(input.client());
            this.tool = input.player().getMainHandItem().copy();
            this.slot = input.player().getInventory().getSelectedSlot();
            this.state = hit.view().getBlockState(local);
        }

        private boolean matches(StructureInput input, SubLevelClientState.Hit hit) {
            return id.equals(hit.id()) && version.equals(hit.version()) && local.equals(hit.localPosition()) && state == hit.view().getBlockState(local)
                    && slot == input.player().getInventory().getSelectedSlot()
                    && !tool.shouldCauseBlockBreakReset(input.player().getMainHandItem());
        }
    }
}
