package org.academy.internal.client.structure;

import org.misaka.api.client.network.ClientReceiveContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.structure.StructureHit;
import org.academy.internal.common.network.NativeStructureMinePacket;
import org.academy.internal.common.network.NativeStructureMiningProgressPacket;
import org.academy.internal.common.structure.space.NativeStructureMiningPolicy;
import org.academy.internal.common.world.entity.structure.NativeStructureProjectionEntity;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;

/** Main-hand intent and server-authored cracks. Never predicts a block removal in either world. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class NativeStructureMiningClient {
    private static final boolean SMOKE = Boolean.getBoolean("academy.nativeStructureMiningSmoke")
            || Boolean.getBoolean("academy.nativeStructureMultiplayerSmoke");
    private static final NativeStructureMiningUpdates UPDATES = new NativeStructureMiningUpdates();
    private static @Nullable ClientLevel level;
    private static WeakReference<@Nullable Connection> connection = new WeakReference<>(null);
    private static @Nullable Session session;
    private static long nextRequestId = 1, ticks, lastInputTick = -1, cooldownUntil;
    private static long lastStartedRequest;
    private static @Nullable StructureHit lastStartedHit;
    private static NativeStructureMiningProgressPacket.@Nullable Status lastStatus;
    private static int lastStage = -1;

    private NativeStructureMiningClient() {}

    /** True consumes Minecraft.startAttack; its boolean return must remain false for a held action. */
    public static boolean startAttack(Minecraft mc, int missTime) {
        synchronizeLevel(mc);
        var input = StructureInput.capture(mc);
        if (input == null) { abort(mc); return false; }
        var picked = pick(input);
        if (!input.current()) { abort(mc); return true; }
        if (picked == null) { abort(mc); return false; }
        input.gameMode().stopDestroyBlock();
        if (ineligible(input, missTime, picked)) { abort(mc); return true; }
        if (ticks < cooldownUntil || lastInputTick == ticks) return true;
        lastInputTick = ticks;
        if (click(mc, picked) && input.current()) {
            picked = pick(input);
            if (picked != null && !ineligible(input, missTime, picked)) {
                if (session != null && matches(input, picked)) return true;
                begin(input, picked);
                return true;
            }
        }
        abort(mc);
        return true;
    }

    /** True occludes ordinary world/entity attacks even when this structure cannot be mined. */
    public static boolean continueAttack(Minecraft mc, boolean down, int missTime) {
        synchronizeLevel(mc);
        if (!down) { abort(mc); return false; }
        var input = StructureInput.capture(mc);
        if (input == null) { abort(mc); return false; }
        var picked = pick(input);
        if (!input.current()) { abort(mc); return true; }
        if (picked == null) { abort(mc); return false; }
        input.gameMode().stopDestroyBlock();
        if (ineligible(input, missTime, picked)) { abort(mc); return true; }
        if (session != null && !matches(input, picked)) abort(mc);
        if (ticks < cooldownUntil || lastInputTick == ticks) return true;
        lastInputTick = ticks;
        if (!click(mc, picked) || !input.current()) { abort(mc); return true; }
        picked = pick(input);
        if (picked == null || ineligible(input, missTime, picked)) { abort(mc); return true; }
        if (session != null && !matches(input, picked)) abort(mc);
        if (session == null) {
            begin(input, picked);
        } else if (!session.stopSent) {
            if (session.ready) {
                send(mc, NativeStructureMinePacket.Action.STOP, session.requestId, picked.structureHit());
                session.stopSent = true;
            } else {
                send(mc, NativeStructureMinePacket.Action.HOLD, session.requestId, picked.structureHit());
            }
        }
        return true;
    }

    private static void begin(StructureInput input, NativeStructureRaycast.Hit picked) {
        var mc = input.client();
        abort(mc);
        if (nextRequestId == Long.MAX_VALUE || !input.current()) return;
        // A previously targeted host block must receive its ordinary ABORT first.
        input.gameMode().stopDestroyBlock();
        var hit = picked.structureHit();
        session = new Session(nextRequestId++, hit, input.player().getInventory().getSelectedSlot(),
                input.player().getMainHandItem().copy(), Block.getId(picked.projection().view().getBlockState(picked.localPosition())), ticks);
        lastStartedRequest = session.requestId;
        lastStartedHit = hit;
        lastStatus = null;
        lastStage = -1;
        UPDATES.clearOwnVisual();
        send(mc, NativeStructureMinePacket.Action.START, session.requestId, hit);
    }

    private static boolean click(Minecraft mc, NativeStructureRaycast.Hit hit) {
        return StructureMiningFeedback.click(mc, hit.projection().view().getBlockState(hit.localPosition()),
                hit.worldLocation(), session == null || ticks % 4L == 0);
    }

    private static void send(Minecraft mc, NativeStructureMinePacket.Action action, long requestId, @Nullable StructureHit hit) {
        if (action == NativeStructureMinePacket.Action.ABORT || NativeStructureInputSync.send(mc)) {
            MisakaNetworkClient.send(new NativeStructureMinePacket(action, requestId, hit));
            if (SMOKE) AcademyCraft.LOGGER.info(
                    "NATIVE_STRUCTURE_MINING_CLIENT_INPUT action={} request={} tick={}", action, requestId, ticks);
        }
    }

    public static void abort(Minecraft mc) {
        var previous = session;
        session = null;
        if (previous != null && mc.player != null && mc.level == level && mc.player.connection != null) {
            send(mc, NativeStructureMinePacket.Action.ABORT, previous.requestId, null);
            UPDATES.clearOwnVisual();
            lastStatus = NativeStructureMiningProgressPacket.Status.ABORTED;
            lastStage = -1;
        }
    }

    public static boolean isActive() { return session != null; }

    @SubscribeEvent
    public static void beginTick(ClientTickEvent.Pre ignored) {
        synchronizeLevel(Minecraft.getInstance());
        ticks++;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post ignored) {
        var mc = Minecraft.getInstance();
        synchronizeLevel(mc);
        UPDATES.active(ticks);
        if (session == null) return;
        var input = StructureInput.capture(mc);
        if (input == null || !input.canMine() || session == null || !mc.options.keyAttack.isDown()
                || !mc.mouseHandler.isMouseGrabbed() || ticks - session.lastUpdateTick > 100) {
            abort(mc);
            return;
        }
        var picked = pick(input);
        if (picked == null || !input.current() || !matches(input, picked)) abort(mc);
    }

    public static void accept(NativeStructureMiningProgressPacket packet, ClientReceiveContext received) {
        var mc = Minecraft.getInstance();
        // Old queued callbacks must not seed the replacement connection's ordering watermarks.
        if (mc.getConnection() == null || received.listener() != mc.getConnection()) return;
        synchronizeLevel(mc);
        if (mc.level == null || mc.player == null
                || !packet.reference().dimension().equals(mc.level.dimension().identifier())
                || Block.getId(Block.stateById(packet.stateId())) != packet.stateId()) return;
        boolean own = packet.breakerEntityId() == mc.player.getId();
        boolean lastRequest = own && packet.requestId() == lastStartedRequest && lastStartedHit != null
                && packet.reference().equals(lastStartedHit.block().structure())
                && packet.runtimeId().equals(lastStartedHit.runtimeId())
                && packet.localPosition().equals(lastStartedHit.block().localPosition());
        boolean current = lastRequest && session != null && packet.requestId() == session.requestId;
        if (!own && mc.level.getEntity(packet.breakerEntityId()) == null) return;
        if (!(own ? UPDATES.acceptOwn(packet, ticks, current) : UPDATES.accept(packet, ticks))) return;
        // Vanilla view updates can arrive before this ACK and locally cancel an already-finished
        // target. Its terminal acknowledgement still owns the cooldown, but cannot revive it.
        boolean terminal = switch (packet.status()) {
            case STARTED, PROGRESS, READY -> false;
            case COMPLETED, ABORTED, REJECTED -> true;
        };
        if (!current && !(lastRequest && terminal)) return;
        if (session != null) {
            session.lastUpdateTick = ticks;
            if (packet.status() == NativeStructureMiningProgressPacket.Status.READY) session.ready = true;
        }
        lastStatus = packet.status();
        lastStage = packet.stage();
        if (terminal) {
            session = null;
            cooldownUntil = ticks + 5;
        }
    }

    /** At most one greatest server-authored crack stage per local cell; no host-coordinate map. */
    public static Map<BlockPos, Integer> cracks(NativeStructureProjectionEntity projection) {
        var result = new HashMap<BlockPos, Integer>();
        for (var packet : UPDATES.active(ticks)) {
            if (!packet.reference().equals(projection.viewState().reference())
                    || !packet.runtimeId().equals(projection.viewState().runtimeId())
                    || Block.getId(projection.view().getBlockState(packet.localPosition())) != packet.stateId()) continue;
            result.merge(packet.localPosition(), packet.stage(), Math::max);
        }
        return result;
    }

    private static NativeStructureRaycast.@Nullable Hit pick(StructureInput input) {
        var player = input.player();
        return NativeStructureRaycast.pick(player, player.blockInteractionRange(), 1).orElse(null);
    }

    private static boolean ineligible(StructureInput input, int missTime, NativeStructureRaycast.Hit picked) {
        return missTime > 0 || !input.canMine()
                || !NativeStructureMiningPolicy.canMine(input.player().getMainHandItem(),
                        picked.projection().view().getBlockState(picked.localPosition()));
    }

    private static boolean matches(StructureInput input, NativeStructureRaycast.Hit picked) {
        return session != null && session.hit.block().structure().equals(picked.reference())
                && session.hit.runtimeId().equals(picked.runtimeId())
                && session.hit.block().localPosition().equals(picked.localPosition())
                && session.stateId == Block.getId(picked.projection().view().getBlockState(picked.localPosition()))
                && session.slot == input.player().getInventory().getSelectedSlot()
                && ItemStack.matches(session.tool, input.player().getMainHandItem());
    }

    private static void synchronizeLevel(Minecraft mc) {
        var listener = mc.getConnection();
        var current = listener == null ? null : listener.getConnection();
        if (level == mc.level && connection.get() == current) return;
        level = mc.level;
        connection = new WeakReference<>(current);
        session = null;
        UPDATES.clear();
        lastInputTick = -1;
        cooldownUntil = ticks;
        lastStatus = null;
        lastStage = -1;
        lastStartedRequest = 0;
        lastStartedHit = null;
    }

    public static long currentRequestId() { return SMOKE && session != null ? session.requestId : 0; }
    public static NativeStructureMiningProgressPacket.@Nullable Status currentStatus() { return SMOKE ? lastStatus : null; }
    public static int currentStage() { return SMOKE ? lastStage : -1; }
    public static @Nullable BlockPos activeLocalPos() { return SMOKE && session != null ? session.hit.block().localPosition() : null; }

    private static final class Session {
        final long requestId;
        final StructureHit hit;
        final int slot, stateId;
        final ItemStack tool;
        long lastUpdateTick;
        boolean ready, stopSent;

        Session(long requestId, StructureHit hit, int slot, ItemStack tool, int stateId, long tick) {
            this.requestId = requestId;
            this.hit = hit;
            this.slot = slot;
            this.tool = tool;
            this.stateId = stateId;
            lastUpdateTick = tick;
        }
    }
}
