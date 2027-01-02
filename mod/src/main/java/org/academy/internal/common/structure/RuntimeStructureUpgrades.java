package org.academy.internal.common.structure;

import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.academy.api.common.structure.StructureCaptureRequest;
import org.academy.api.common.structure.StructureRef;
import org.academy.api.common.structure.StructureServices;
import org.academy.api.common.structure.upgrade.*;
import org.academy.internal.common.structure.upgrade.control.CaptureSoftClearance;
import org.academy.internal.common.structure.upgrade.control.LiveStructureExtraction;
import org.academy.internal.common.structure.upgrade.control.LiveStructureOrientation;
import org.academy.internal.common.structure.upgrade.damage.LiveStructureDamage;
import org.academy.internal.common.structure.upgrade.launch.LiveStructureLaunches;
import org.academy.internal.server.ability.MagneticStructureData;

import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.function.BooleanSupplier;

public final class RuntimeStructureUpgrades implements StructureServices.Upgrades {
    @Override
    public StructureOperation.Result<StructureCaptureRequest> prepareSelection(
            ServerLevel host, Entity actor, StructureCaptureRequest capture) {
        return CaptureSoftClearance.prepareSelection(host, actor, capture);
    }

    @Override
    public int clearSoftObstacles(ServerLevel host, Entity actor, StructureCaptureRequest capture,
                                  double liftHeight) {
        return CaptureSoftClearance.clear(host, actor, capture, liftHeight);
    }

    @Override
    public void registerPolicy(MinecraftServer server, Identifier id, int version, StructureLaunches.Policy policy) {
        LiveStructureLaunches.registerPolicy(server, id, version, policy);
    }

    @Override
    public StructureOperation.Result<StructureImpactFeed.LaunchAuthority> issue(
            StructureOperation.ActorContext actor, Identifier policy, Optional<UUID> owner,
            int lifetimeTicks, Optional<StructureRef> source) {
        return LiveStructureLaunches.issue(actor, policy, owner, lifetimeTicks, source);
    }

    @Override
    public boolean revoke(ServerLevel host, UUID launchId) {
        return LiveStructureLaunches.revoke(host, launchId);
    }

    @Override
    public StructureExtraction extraction() {
        return LiveStructureExtraction.INSTANCE;
    }

    @Override
    public StructureOrientation orientation() {
        return LiveStructureOrientation.INSTANCE;
    }

    @Override
    public Optional<StructureOperation.Context> context(ServerLevel host, StructureRef reference, Entity actor) {
        return LiveStructureOrientation.context(host, reference, actor);
    }

    @Override
    public void cancel(ServerLevel host, StructureRef reference, UUID controlId) {
        LiveStructureOrientation.cancel(host, reference, controlId);
    }

    @Override
    public boolean controls(ServerLevel host, StructureRef reference, UUID controlId) {
        return LiveStructureOrientation.controls(host, reference, controlId);
    }

    @Override
    public StructureDamage damage() {
        return LiveStructureDamage.INSTANCE;
    }

    @Override
    public boolean magnetic(MinecraftServer server, StructureRef reference) {
        return MagneticStructureData.get(server).contains(reference);
    }

    @Override
    public void magnetize(MinecraftServer server, StructureRef reference) {
        MagneticStructureData.get(server).mark(reference);
    }

    @Override
    public OptionalDouble estimateMass(ServerLevel host, StructureCaptureRequest capture) {
        return StructureBackendRouter.captureTarget(host, capture.physical())
                .map(backend -> OptionalDouble.of(backend.estimateMass(host, capture.positions())))
                .orElseGet(OptionalDouble::empty);
    }

    @Override
    public boolean current(ServerLevel host, StructureCaptureClearance.Selection selection) {
        return CaptureSoftClearance.current(host, selection);
    }

    @Override
    public StructureOperation.Result<StructureCaptureClearance.Selection> inspectSelection(
            ServerLevel host, Entity actor, StructureCaptureRequest capture) {
        return CaptureSoftClearance.inspectSelection(host, actor, capture);
    }

    @Override
    public StructureOperation.Result<Void> inspectPath(ServerLevel host, StructureCaptureClearance.Selection selection,
                                                       StructureExtraction.CaptureRequest request) {
        return CaptureSoftClearance.inspectPath(host, selection, request);
    }

    @Override
    public int clearSelectionObstacles(ServerLevel host, Entity actor, StructureCaptureClearance.Selection selection,
                                       double height, BooleanSupplier active) {
        return CaptureSoftClearance.clearSelectionObstacles(host, actor, selection, height, active);
    }

    @Override
    public StructureOperation.Result<StructureCaptureRequest> applySelection(ServerLevel host, Entity actor,
                                                                             StructureCaptureClearance.Selection selection, BooleanSupplier active) {
        return CaptureSoftClearance.applySelection(host, actor, selection, active);
    }
}
