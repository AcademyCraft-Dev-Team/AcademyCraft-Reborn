package org.academy.internal.common.ability.program;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.academy.api.common.ability.program.*;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeCatalog;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Consumer;

public final class ProgramInvocationContext implements ProgramRuntime.Invocation {
    private final UUID programId;
    private final int slot;
    private final ProgramTriggers.@Nullable Type trigger;
    private final CommonProgramNodeCatalog.@Nullable MovementCondition movement;
    private final long loopIndex;
    private final @Nullable Object damageAttacker;
    private final @Nullable Float damageAmount;
    private final @Nullable Object meleeTarget;
    private final @Nullable String chatMessage;
    private final ProgramRunTrace runTrace = new ProgramRunTrace();
    private ProgramFactorBoxQuery.@Nullable Pages boxPages;

    ProgramFactorBoxQuery.Pages boxPages() {
        if (boxPages == null) boxPages = new ProgramFactorBoxQuery.Pages();
        return boxPages;
    }
    private boolean errorsSilenced;
    private @Nullable PackageLibrary packages;
    private @Nullable ProgramBlockEvent blockEvent;
    private @Nullable UUID launchedProjectile;
    private Map<String, ProgramValue<?>> eventArguments = Map.of();
    private boolean attentionCaptured;
    private boolean loopStopRequested;
    private @Nullable UUID attentionTarget;
    private @Nullable CasterSight casterSight;
    private @Nullable Consumer<ProgramVmResult> runCompletionListener;
    @Nullable ResourceLocation observationDimension;
    @Nullable ResourceLocation observationCategory;
    long observationBookRevision = -1;
    ProgramRunObservations.@Nullable Binding observation;

    record CasterSight(ProgramWorldPosition eye,
                       ProgramDirection direction) {
        static CasterSight capture(ServerPlayer player) {
            var eye = ProgramSight.eye(player);
            var look = ProgramSight.direction(player);
            return new CasterSight(new ProgramWorldPosition(
                    player.level().dimension().location(), eye.x, eye.y, eye.z),
                    new ProgramDirection(look.x, look.y, look.z));
        }
    }

    void captureCasterSight(ServerPlayer player) {
        if (casterSight == null) casterSight = CasterSight.capture(player);
    }

    Optional<CasterSight> casterSight() {
        return Optional.ofNullable(casterSight);
    }

    public ProgramInvocationContext(
            UUID programId,
            int slot,
            ProgramTriggers.@Nullable Type trigger,
            CommonProgramNodeCatalog.@Nullable MovementCondition movement,
            long loopIndex,
            @Nullable Object damageAttacker,
            @Nullable Float damageAmount,
            @Nullable Object meleeTarget
    ) {
        this(programId, slot, trigger, movement, loopIndex,
                damageAttacker, damageAmount, meleeTarget, null);
    }

    public ProgramInvocationContext(
            UUID programId,
            int slot,
            ProgramTriggers.@Nullable Type trigger,
            CommonProgramNodeCatalog.@Nullable MovementCondition movement,
            long loopIndex,
            @Nullable Object damageAttacker,
            @Nullable Float damageAmount,
            @Nullable Object meleeTarget,
            @Nullable String chatMessage
    ) {
        this.programId = Objects.requireNonNull(programId, "programId");
        if (slot < 0 || slot >= AbilityProgramManager.SLOT_COUNT) {
            throw new IllegalArgumentException("Program slot is out of range");
        }
        this.slot = slot;
        this.trigger = trigger;
        this.movement = movement;
        if (loopIndex < 0) throw new IllegalArgumentException("Loop index cannot be negative");
        this.loopIndex = loopIndex;
        this.damageAttacker = damageAttacker;
        this.damageAmount = damageAmount;
        this.meleeTarget = meleeTarget;
        this.chatMessage = chatMessage;
    }

    public UUID programId() {
        return programId;
    }

    public int slot() {
        return slot;
    }

    public Optional<ProgramTriggers.Type> trigger() {
        return Optional.ofNullable(trigger);
    }

    public Optional<CommonProgramNodeCatalog.MovementCondition> movement() {
        return Optional.ofNullable(movement);
    }

    public long loopIndex() {
        return loopIndex;
    }

    public Optional<Object> damageAttacker() {
        return Optional.ofNullable(damageAttacker);
    }

    public OptionalDouble damageAmount() {
        return damageAmount == null
                ? OptionalDouble.empty()
                : OptionalDouble.of(damageAmount.doubleValue());
    }

    public Optional<Object> meleeTarget() {
        return Optional.ofNullable(meleeTarget);
    }

    public Optional<String> chatMessage() {
        return Optional.ofNullable(chatMessage);
    }

    void bindLaunch(UUID projectile) {
        if (trigger != ProgramTriggers.Type.OWNED_PROJECTILE || launchedProjectile != null) {
            throw new IllegalStateException("Not an unbound projectile launch");
        }
        launchedProjectile = Objects.requireNonNull(projectile);
    }

    Optional<UUID> launchedProjectile() {
        return Optional.ofNullable(launchedProjectile);
    }

    public ProgramRunTrace runTrace() {
        return runTrace;
    }

    void silenceErrors() {
        errorsSilenced = true;
    }

    boolean errorsSilenced() {
        return errorsSilenced;
    }

    void bindPackages(ResourceLocation category, Map<String, ProgramPackage> library,
                      Set<ResourceLocation> capabilities) {
        if (!library.isEmpty()) packages = new PackageLibrary(category, library, capabilities);
    }

    @Nullable PackageLibrary packages() { return packages; }

    void bindBlockEvent(ProgramBlockEvent event,
                        Map<String, ProgramValue<?>> arguments) {
        blockEvent = event;
        eventArguments = Map.copyOf(arguments);
    }

    public Optional<ProgramBlockEvent> blockEvent() {
        return Optional.ofNullable(blockEvent);
    }

    Map<String, ProgramValue<?>> eventArguments() {
        return eventArguments;
    }

    void captureAttention(ServerPlayer player) {
        if (attentionCaptured || blockEvent != null) return;
        attentionCaptured = true;
        attentionTarget = ProgramCategoryHooks.attention(player);
    }

    @Nullable UUID consumeAttention() {
        var target = attentionTarget;
        attentionTarget = null;
        return target;
    }

    void requestLoopStop() {
        loopStopRequested = true;
    }

    boolean loopStopRequested() {
        return loopStopRequested;
    }

    record PackageLibrary(ResourceLocation category, Map<String, ProgramPackage> entries,
                          Set<ResourceLocation> capabilities) {
        PackageLibrary {
            entries = Map.copyOf(entries);
            capabilities = Set.copyOf(capabilities);
        }
    }

    private @Nullable Consumer<ProgramVmResult> settlementListener;

    void onSettled(Consumer<ProgramVmResult> listener) {
        settlementListener = Objects.requireNonNull(listener);
    }

    void reportSettlement(ProgramRunStatus.Phase phase,
                          int nodeId, ProgramVmDiagnostic diagnostic, @Nullable String port, @Nullable String detail) {
        if (settlementListener == null) return;
        var listener = settlementListener;
        settlementListener = null;
        switch (phase) {
            case COMPLETED -> listener.accept(new ProgramVmResult(
                    ProgramVmResult.Status.COMPLETED, nodeId, ProgramVmDiagnostic.NONE));
            case FAILED -> listener.accept(new ProgramVmResult(
                    ProgramVmResult.Status.FAILED, nodeId, diagnostic, port, detail));
            case EXPIRED -> listener.accept(new ProgramVmResult(
                    ProgramVmResult.Status.FAILED, nodeId, ProgramVmDiagnostic.EXECUTION_EXPIRED, port, detail));
            default -> { }
        }
    }

    void onRunComplete(Consumer<ProgramVmResult> listener) {
        runCompletionListener = Objects.requireNonNull(listener);
    }

    void reportRunResult(ProgramVmResult result) {
        if (runCompletionListener == null) return;
        if (result.status() != ProgramVmResult.Status.COMPLETED
                && result.status() != ProgramVmResult.Status.FAILED) return;
        var listener = runCompletionListener;
        runCompletionListener = null;
        listener.accept(result);
    }
}
