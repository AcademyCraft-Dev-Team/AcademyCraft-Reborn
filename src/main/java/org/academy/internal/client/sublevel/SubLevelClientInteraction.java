package org.academy.internal.client.sublevel;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.client.structure.StructureInput;
import org.academy.internal.client.structure.StructureMiningFeedback;
import org.academy.internal.common.network.SubLevelInteractPacket;
import org.academy.internal.common.network.SubLevelMiningPacket;
import org.academy.internal.common.network.SubLevelMiningProgressPacket;
import org.jspecify.annotations.Nullable;

/**
 * Client input for exact SubLevel snapshots. Mining uses a bounded request id and a heartbeat;
 * the server owns progress, tool wear and drops. Use/place keep their original routing.
 */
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
        var stack = input.player().getMainHandItem();
        var action = stack.getItem() instanceof BlockItem && !input.player().isSecondaryUseActive()
                ? SubLevelInteractPacket.Action.PLACE : SubLevelInteractPacket.Action.USE;
        SubLevelInteractPacket.send(new SubLevelInteractPacket(hit.id(), hit.localPosition(),
                hit.face(), hit.worldPoint(), InteractionHand.MAIN_HAND, action));
        return true;
    }

    /** Starts or renews a server-authoritative mining session for the picked structure. */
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
        // A structure hit always occludes the ordinary block path, even when this actor cannot
        // mine yet; otherwise vanilla could break a host block behind the structure.
        if (!input.canMine()) { abort(minecraft); return true; }
        if (gameTime(minecraft) < cooldownUntil || lastInputTick == gameTime(minecraft)) return true;
        lastInputTick = gameTime(minecraft);
        if (!feedback(minecraft, hit) || !input.current()) { abort(minecraft); return true; }
        if (session != null && session.matches(hit)) {
            heartbeat(minecraft, hit, SubLevelMiningPacket.Action.CONTINUE);
            return true;
        }
        abort(minecraft);
        if (nextRequestId == Long.MAX_VALUE) return true;
        session = new Session(nextRequestId++, hit);
        send(minecraft, SubLevelMiningPacket.Action.START);
        lastSentTick = gameTime(minecraft);
        return true;
    }

    /** Held-attack heartbeat; returns false so the vanilla path may run when no session is active. */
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
            if (!feedback(minecraft, hit) || !input.current()) { abort(minecraft); return true; }
        }
        if (gameTime(minecraft) - lastSentTick < HEARTBEAT_TICKS) return true;
        heartbeat(minecraft, hit, SubLevelMiningPacket.Action.CONTINUE);
        return true;
    }

    public static boolean isMining() {
        return session != null;
    }

    /** Client tick guard: a menu, death, disconnect or target loss ends the session promptly. */
    public static void tick(Minecraft minecraft) {
        synchronizeLevel(minecraft);
        if (session == null) return;
        var input = StructureInput.capture(minecraft);
        if (input == null || !input.canMine() || hit(input) == null || !input.current()) abort(minecraft);
    }

    private static boolean feedback(Minecraft minecraft, SubLevelClientState.Hit hit) {
        return StructureMiningFeedback.click(minecraft,
                SubLevelClientState.blockState(minecraft.level, hit.id(), hit.localPosition()), hit.worldPoint(),
                session == null || (gameTime(minecraft) - session.startTick) % 4L == 0);
    }

    /** A rejected/finished server request must not leave the client indefinitely heartbeating it. */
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

    private static void heartbeat(Minecraft minecraft, SubLevelClientState.Hit hit,
                                  SubLevelMiningPacket.Action action) {
        if (session == null) return;
        session.face = hit.face();
        session.point = hit.worldPoint();
        session.local = hit.localPosition();
        send(minecraft, action);
        lastSentTick = gameTime(minecraft);
    }

    private static void send(Minecraft minecraft, SubLevelMiningPacket.Action action) {
        if (session == null) return;
        if (minecraft.player == null || minecraft.level == null) return;
        SubLevelMiningPacket.send(new SubLevelMiningPacket(action, session.requestId, session.id, session.local,
                session.face, session.point, InteractionHand.MAIN_HAND, session.inside));
    }

    public static void abort(Minecraft minecraft) {
        var previous = session;
        session = null;
        if (previous == null || minecraft == null || minecraft.player == null || minecraft.level == null) return;
        SubLevelMiningPacket.send(new SubLevelMiningPacket(SubLevelMiningPacket.Action.ABORT, previous.requestId,
                previous.id, previous.local, previous.face, previous.point, InteractionHand.MAIN_HAND, previous.inside));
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
        private final org.academy.internal.common.sublevel.SubLevelId id;
        private BlockPos local;
        private Direction face;
        private Vec3 point;
        private boolean inside;
        private final long startTick;

        private Session(long requestId, SubLevelClientState.Hit hit) {
            this.requestId = requestId;
            this.id = hit.id();
            this.local = hit.localPosition();
            this.face = hit.face();
            this.point = hit.worldPoint();
            this.startTick = gameTime(Minecraft.getInstance());
        }

        private boolean matches(SubLevelClientState.Hit hit) {
            return id.equals(hit.id()) && local.equals(hit.localPosition());
        }
    }
}
