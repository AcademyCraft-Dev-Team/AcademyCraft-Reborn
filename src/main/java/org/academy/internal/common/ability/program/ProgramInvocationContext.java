package org.academy.internal.common.ability.program;

import org.academy.internal.common.ability.program.registry.CommonProgramNodeCatalog;
import org.academy.api.server.ability.darkmatter.DarkmatterBlocks.Event;


import org.jspecify.annotations.Nullable;
import net.minecraft.resources.Identifier;

import java.util.Objects;
import java.util.Map;
import java.util.Set;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Trigger snapshot retained for the complete lifetime of one program invocation.
 *
 * <p>Event-local values must live here instead of in event-handler thread state so a program can
 * still query them after yielding and resuming on a later server tick. The trace and its
 * completion listener are bounded diagnostics for that same invocation.</p>
 */
public final class ProgramInvocationContext {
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
    private @Nullable Event blockEvent;
    private @Nullable UUID launchedProjectile;
    private Map<String, org.academy.api.common.ability.program.ProgramValue<?>> eventArguments = Map.of();
    private boolean attentionCaptured;
    private boolean loopStopRequested;
    private @Nullable UUID attentionTarget;
    private @Nullable CasterSight casterSight;
    private @Nullable Consumer<ProgramVmResult> runCompletionListener;
    @Nullable Identifier observationDimension;
    @Nullable Identifier observationCategory;
    long observationBookRevision = -1;
    ProgramRunObservations.@Nullable Binding observation;

    record CasterSight(org.academy.api.common.ability.program.ProgramWorldPosition eye,
                       org.academy.api.common.ability.program.ProgramDirection direction) {
        static CasterSight capture(net.minecraft.server.level.ServerPlayer player) {
            var eye = player.getEyePosition();
            var look = player.getLookAngle();
            return new CasterSight(new org.academy.api.common.ability.program.ProgramWorldPosition(
                    player.level().dimension().identifier(), eye.x, eye.y, eye.z),
                    new org.academy.api.common.ability.program.ProgramDirection(look.x, look.y, look.z));
        }
    }

    void captureCasterSight(net.minecraft.server.level.ServerPlayer player) {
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

    /** Zero-based count for loop-trigger executions; zero for all other trigger types. */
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

    void bindPackages(Identifier category, Map<String, org.academy.api.common.ability.program.ProgramPackage> library,
                      Set<Identifier> capabilities) {
        if (!library.isEmpty()) packages = new PackageLibrary(category, library, capabilities);
    }

    @Nullable PackageLibrary packages() { return packages; }

    void bindBlockEvent(Event event,
                        Map<String, org.academy.api.common.ability.program.ProgramValue<?>> arguments) {
        blockEvent = event;
        eventArguments = Map.copyOf(arguments);
    }

    public Optional<Event> blockEvent() {
        return Optional.ofNullable(blockEvent);
    }

    Map<String, org.academy.api.common.ability.program.ProgramValue<?>> eventArguments() {
        return eventArguments;
    }

    void captureAttention(net.minecraft.server.level.ServerPlayer player) {
        if (attentionCaptured || blockEvent != null) return;
        attentionCaptured = true;
        attentionTarget = org.academy.api.server.ability.mentalout.MentaloutEffects.takeAttention(player);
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

    record PackageLibrary(Identifier category, Map<String, org.academy.api.common.ability.program.ProgramPackage> entries,
                          Set<Identifier> capabilities) {
        PackageLibrary {
            entries = Map.copyOf(entries);
            capabilities = Set.copyOf(capabilities);
        }
    }

    private @Nullable Consumer<ProgramVmResult> settlementListener;

    void onSettled(Consumer<ProgramVmResult> listener) {
        settlementListener = Objects.requireNonNull(listener);
    }

    void reportSettlement(org.academy.api.common.ability.program.ProgramRunStatus.Phase phase,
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
