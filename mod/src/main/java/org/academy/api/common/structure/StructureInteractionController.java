package org.academy.api.common.structure;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.UUID;

public interface StructureInteractionController {

    MiningReceipt mine(ServerPlayer actor, MiningRequest request);

    ActionReceipt place(ServerPlayer actor, ActionRequest request);

    ActionReceipt use(ServerPlayer actor, ActionRequest request);

    void tick(MinecraftServer server, Feedback feedback);

    void cancelActor(ServerPlayer actor, CancelReason reason, Feedback feedback);

    void cancelStructure(MinecraftServer server, StructureRef reference, UUID runtimeId,
                         CancelReason reason, Feedback feedback);

    void close(MinecraftServer server, Feedback feedback);

    enum MiningAction {START, CONTINUE, ABORT}

    enum MiningStatus {STARTED, PROGRESS, COMPLETED, ABORTED, REJECTED}

    enum ActionStatus {APPLIED, PASS, REJECTED}

    enum CancelReason {CLIENT_ABORT, TARGET_CHANGED, ACTOR_UNAVAILABLE, STRUCTURE_UNAVAILABLE, SERVER_STOPPED}

    interface Feedback {
        void mining(ServerPlayer recipient, UUID actorId, MiningReceipt receipt);
    }

    record MiningRequest(long requestId, MiningAction action, @Nullable StructureHit observation) {
    }

    record ActionRequest(long requestId, StructureHit observation, InteractionHand hand) {
    }

    record Target(SpaceBlockRef block, UUID runtimeId, long geometryRevision) {
    }

    record MiningReceipt(long requestId, long updateSequence, @Nullable Target target,
                         MiningStatus status, float progress, int crackStage, String detail) {
    }

    record ActionReceipt(long requestId, @Nullable Target target, ActionStatus status,
                         List<SpaceBlockRef> changedBlocks, boolean swingHand,
                         boolean resyncInventory, String detail) {
    }
}
