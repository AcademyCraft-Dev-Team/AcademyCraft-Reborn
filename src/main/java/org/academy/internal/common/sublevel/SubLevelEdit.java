package org.academy.internal.common.sublevel;

import org.academy.internal.common.structure.BlockStructureOrientedBox;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import org.academy.api.common.structure.*;
import org.academy.internal.common.structure.space.NativeStructureView;
import org.academy.internal.common.structure.transaction.PayloadIsolation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;

@EventBusSubscriber
public final class SubLevelEdit extends SubLevelInteractionSpace {
    private static final int MAX_HOST_CELLS = 64;
    private final SubLevelRuntime runtime;
    private final SubLevel body;
    private final ServerPlayer actor;
    private final StructureHit hit;
    private final AABB originalBounds;
    private final InteractionHand hand;
    private final Map<BlockPos, BlockState> before = new LinkedHashMap<>();
    private final List<Runnable> effects = new ArrayList<>();
    private boolean preparing;
    private boolean denied;

    SubLevelEdit(SubLevelRuntime runtime, SubLevel body, ServerPlayer actor, StructureHit hit, InteractionHand hand) {
        super(actor, runtime.storage().level(), hit.pose(), runtime.storage().worldPosition(body.plot(), BlockPos.ZERO));
        this.runtime = runtime;
        this.body = body;
        this.actor = actor;
        this.hit = hit;
        this.originalBounds = body.localBounds();
        this.hand = hand;
    }

    @SubscribeEvent
    public static void checkPlacement(BlockEvent.EntityPlaceEvent event) {
        if (current() instanceof SubLevelEdit edit && event.getLevel() == edit.level && edit.denied)
            event.setCanceled(true);
    }

    static boolean hostDenies(ServerPlayer actor, StructurePose pose, BlockPos local) {
        var bounds = BlockStructureOrientedBox.transform(
                new AABB(local), pose).bounds();
        if (bounds.minX < -30_000_000 || bounds.maxX > 30_000_000
                || bounds.minZ < -30_000_000 || bounds.maxZ > 30_000_000) return true;
        var host = actor.level();
        int minX = (int) Math.floor(bounds.minX), minY = (int) Math.floor(bounds.minY), minZ = (int) Math.floor(bounds.minZ);
        int maxX = (int) Math.floor(Math.nextDown(bounds.maxX));
        int maxY = (int) Math.floor(Math.nextDown(bounds.maxY));
        int maxZ = (int) Math.floor(Math.nextDown(bounds.maxZ));
        if ((long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1) > MAX_HOST_CELLS) return true;
        for (var cell : BlockPos.betweenClosed(minX, minY, minZ, maxX, maxY, maxZ)) {
            if (host.isOutsideBuildHeight(cell) || !hasChunkAt(host, cell)
                    || !host.getWorldBorder().isWithinBounds(cell) || host.getServer().isUnderSpawnProtection(host, cell, actor)
                    || !host.mayInteract(actor, cell)) return true;
        }
        return false;
    }

    private static boolean entityBlocksPlacement(ServerPlayer actor, StructurePose pose, BlockPos local,
                                                 BlockState proposed, ServerLevel storage, BlockPos position) {
        for (var box : proposed.getCollisionShape(storage, position).toAabbs()) {
            var volume = BlockStructureOrientedBox.transform(box.move(local).deflate(1.0e-7), pose);
            for (var entity : actor.level().getEntities((Entity) null, volume.bounds())) {
                if (!entity.blocksBuilding || entity.isSpectator() || entity.isRemoved()) continue;
                if (volume.intersects(BlockStructureOrientedBox.axisAligned(entity.getBoundingBox()))) return true;
            }
        }
        return false;
    }

    BlockHitResult plotHit() {
        return new BlockHitResult(hit.localPoint().add(Vec3.atLowerCornerOf(origin)), hit.localFace(),
                origin.offset(hit.block().localPosition()), hit.inside());
    }

    public boolean allowWrite(BlockPos position, BlockState proposed) {
        if (level.restoringBlockSnapshots || preparing) return true;
        var local = position.subtract(origin);
        var storage = runtime.storage();
        if (!storage.layout().containsLocal(body.plot(), local.getX(), local.getZ())
                || level.isOutsideBuildHeight(position) || PayloadIsolation.denied(level, position)
                || !level.mayInteract(actor, position) || hostDenies(actor, pose, local)) return deny();
        var old = storage.blockState(body.plot(), local);
        if (old == proposed) return true;
        boolean adding = old.isAir() && !proposed.isAir();
        var stack = actor.getItemInHand(hand);
        boolean placing = level.captureBlockSnapshots && stack.getItem() instanceof BlockItem && !proposed.isAir();
        if (adding || placing) {
            if (!NativeStructureView.isSupportedState(proposed)
                    || entityBlocksPlacement(actor, pose, local, proposed, storage.level(), position)) return deny();
            if (placing && !before.containsKey(local)) {
                var event = new StructurePlacementEvent(actor, hit, StructureContexts.current().orElseThrow(), hand,
                        new SpaceBlockRef(hit.block().structure(), local), new StructureBlockData(old), proposed, stack);
                if (NeoForge.EVENT_BUS.post(event).isCanceled() || storage.blockState(body.plot(), local) != old)
                    return deny();
            }
            if (adding) {
                preparing = true;
                boolean capture = level.captureBlockSnapshots;
                level.captureBlockSnapshots = false;
                try {
                    if (!PlotLayout.spacious(body.plot()) || !runtime.prepareEdit(body.id(), local, 0, 1))
                        return deny();
                } finally {
                    level.captureBlockSnapshots = capture;
                    preparing = false;
                }
            }
        }
        if (!storage.resident(body.plot(), local)) return deny();
        before.putIfAbsent(local.immutable(), old);
        return true;
    }

    private boolean deny() {
        denied = true;
        return false;
    }

    public void defer(Runnable effect) {
        effects.add(effect);
    }

    public ServerLevel host() {
        return runtime.host();
    }

    List<SpaceBlockRef> finish(boolean accepted) {
        var storage = runtime.storage();
        before.entrySet().removeIf(entry -> storage.blockState(body.plot(), entry.getKey()) == entry.getValue());
        if (!before.isEmpty()) runtime.refreshInteraction(body.id(), before);
        else if (!originalBounds.equals(body.localBounds())) runtime.restoreEditBounds(body, originalBounds);
        if (accepted && !denied) effects.forEach(Runnable::run);
        return before.keySet().stream().map(local -> new SpaceBlockRef(hit.block().structure(), local)).toList();
    }
}
