package org.academy.internal.common.ability.program;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import org.academy.api.server.ability.program.PrecisionTarget;
import org.academy.api.common.ability.program.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Independent view prevents exposing ProgramVmContext or accepting submissions after the executor returns. */
final class ExtensionExecutionView implements ProgramExecutionContext {
    private final ProgramVmContext vm;
    private final ProgramNodeExtension<?> extension;
    private final int nodeId;
    private final Identifier nodeType;
    private boolean active = true;
    private final List<PrecisionTarget> bindings = new ArrayList<>();

    ExtensionExecutionView(ProgramVmContext vm, ProgramNodeExtension<?> extension) {
        this.vm = vm;
        this.extension = extension;
        nodeId = vm.nodeId();
        nodeType = vm.nodeType();
    }

    @Override public long gameTime() { return vm.gameTime(); }
    @Override public int nodeId() { return nodeId; }
    @Override public Identifier nodeType() { return nodeType; }
    @Override public Optional<ProgramTargetResolver> targetResolver() { return vm.targetResolver(); }
    @Override public Optional<UUID> launchedProjectile() { return active ? vm.launchedProjectile() : Optional.empty(); }

    @Override public Optional<ProgramFactor> localProjection(ProgramFactor.Projection handle) {
        if (!active || !(targetResolver().map(ProgramTargetResolver::caster).orElse(null)
                instanceof ServerPlayer player)) return Optional.empty();
        var projection = ProgramProjection.handles(vm).find(handle);
        if (projection == null || projection.level() != player.level() || !projection.available(player, false)) {
            return Optional.empty();
        }
        return Optional.of(handle.entity().isPresent() ? new ProgramFactor.Entity(handle.entity().get())
                : new ProgramFactor.Vector(ProgramVector.addressed(handle.address())));
    }

    @Override public Optional<PrecisionTarget> precisionTarget(ProgramFactor factor) {
        if (!active || !(targetResolver().map(ProgramTargetResolver::caster).orElse(null)
                instanceof ServerPlayer player)) return Optional.empty();
        var target = CheckedProgramTarget.resolve(vm, player, factor, extension.role() == ProgramNodeRole.QUERY);
        if (target != null) bindings.add(target);
        return Optional.ofNullable(target);
    }

    SpatialSelection selection() {
        return SpatialSelection.forQuery(vm);
    }

    ProgramProjection.Handles projections() {
        if (!active || !(extension instanceof ProgramProjectionNodes.Node)) {
            throw new IllegalStateException("No active projection node");
        }
        return vm.attachment(ProgramExecutionFrame.class).orElseThrow().projections();
    }

    boolean prepareChunk(ProgramWorldPosition address) {
        if (!active || !(extension instanceof ProgramProjectionNodes.Node node) || !node.loadsChunk()) {
            throw new IllegalStateException("No active chunk loading action");
        }
        return ProgramChunkLeases.prepare(vm, address);
    }

    @Override
    public void submit(ProgramAction action) {
        if (!active || extension.role() != ProgramNodeRole.ACTION) {
            throw new IllegalStateException("Only the currently executing ACTION node may submit actions");
        }
        var frame = vm.attachment(ProgramExecutionFrame.class)
                .orElseThrow(() -> new IllegalStateException("No server action frame"));
        frame.extensionActions().stage(nodeId, extension.scope(), action, List.copyOf(bindings));
    }

    void close() { active = false; }
}
