package org.academy.internal.common.structure;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.academy.api.common.structure.upgrade.*;

import java.util.UUID;
import java.util.function.BiPredicate;
import org.academy.api.common.structure.*;
import org.academy.internal.common.structure.upgrade.control.LiveStructureExtraction;
import org.academy.internal.common.structure.upgrade.control.LiveStructureOrientation;
import org.academy.internal.common.structure.upgrade.launch.KineticStructureFlight;
import org.academy.internal.common.structure.upgrade.lifecycle.SkillStructureRestoration;
import org.academy.internal.common.sublevel.SubLevelDirectControl;
import org.academy.internal.common.sublevel.SubLevelOrientationAccess;
import org.academy.internal.common.sublevel.SubLevelStructureRefs;

public final class RuntimeStructureControls implements StructureServices.Controls {
    @Override
    public StructureTraction.Acquisition tryAcquire(Entity actor, UUID controllerId, StructureHit hit,
                                         StructureTraction.Settings settings, BiPredicate<Entity, StructureHandle> permission) {
        return StructureBackendRouter.acquire(actor, controllerId, hit, settings, permission);
    }

    @Override
    public boolean canObserveKinetic(ServerPlayer actor, StructureRef source) {
        return KineticStructureFlight.canObserve(actor, source);
    }

    @Override
    public boolean observeKinetic(ServerPlayer actor, StructureRef source, int tier) {
        return KineticStructureFlight.observe(actor, source, tier);
    }

    @Override
    public boolean active(net.minecraft.server.MinecraftServer server, StructureRef source) {
        return KineticStructureFlight.active(server, source);
    }

    @Override
    public void cancel(StructureRef reference, UUID controlId) {
        LiveStructureOrientation.cancel(reference, controlId);
        LiveStructureExtraction.cancel(reference, controlId);
        if (SubLevelStructureRefs.isSubLevel(reference)) SubLevelDirectControl.cancel(reference, controlId);
    }

    @Override
    public StructureDirectControl.Probe leaseProbe(ServerLevel host, StructureRef reference) {
        var probe = StructureBackendRouter.probeDirectControl(host, reference);
        if (probe.state() == StructureDirectControl.Probe.State.UNAVAILABLE && SubLevelStructureRefs.isSubLevel(reference)
                && (LiveStructureOrientation.controls(host, reference)
                || LiveStructureExtraction.controls(host, reference))) {

            var body = SubLevelOrientationAccess.INSTANCE.observe(host, reference);
            if (body.isPresent() && !body.get().terrainReady()) return StructureDirectControl.Probe.ready(body.get().runtimeId());
        }
        return probe;
    }

    @Override
    public StructureDirectControl.Probe probeDirectControl(ServerLevel host, StructureRef reference) {
        return StructureBackendRouter.probeDirectControl(host, reference);
    }

    @Override
    public void activity(MinecraftServer server, StructureRef reference) {
        SkillStructureRestoration.activity(server, reference);
    }

    @Override
    public boolean isSubLevel(StructureRef reference) {
        return SubLevelStructureRefs.isSubLevel(reference);
    }

    @Override
    public boolean extracting(ServerLevel host, StructureRef reference) {
        return LiveStructureExtraction.controls(host, reference);
    }

    @Override
    public boolean orienting(ServerLevel host, StructureRef reference) {
        return LiveStructureOrientation.controls(host, reference);
    }

    @Override
    public boolean submitDirectControl(ServerLevel host, StructureRef reference, Entity actor, UUID controlId,
                                StructurePhysicsControl control, boolean holdOrientation) {
        return StructureBackendRouter.submitDirectControl(host, reference, actor, controlId, control, holdOrientation);
    }

    @Override
    public boolean submitDirectControl(ServerLevel host, StructureRef reference, Entity actor, UUID controlId,
                                StructurePhysicsControl control, StructurePose holdPose) {
        return StructureBackendRouter.submitDirectControl(host, reference, actor, controlId, control, holdPose);
    }
}
