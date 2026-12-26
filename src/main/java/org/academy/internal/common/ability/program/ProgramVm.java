package org.academy.internal.common.ability.program;

import net.minecraft.resources.Identifier;
import org.academy.internal.common.ability.program.compile.CompiledProgram;
import org.academy.internal.common.ability.program.registry.ProgramExecutorLookup;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;


import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.ProgramActionRejection;
import org.academy.api.common.ability.program.ProgramConfigurationPorts;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.api.common.ability.program.ProgramNodeRole;
import org.academy.api.common.ability.program.ProgramInputView;
import org.academy.api.common.ability.program.ProgramNodeStep;
import org.academy.api.common.ability.program.ProgramValue;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Resumable, fuel-metered interpreter. Exhausting a time slice never blocks the server tick.
 */
public final class ProgramVm {
    private static final Identifier FACTOR_SELECT = AcademyCraft.academy("program/core/logic/factor_select");
    private static final ProgramInputView NO_INPUTS = new ProgramInputView(Map.of());
    private static final ProgramValue<?> EMPTY_COLLECTION = new ProgramValue<>(ProgramValueTypes.FACTOR_COLLECTION,
            new ProgramFactor.Collection(List.of()));
    private static final long FAILURE_LOG_INTERVAL_TICKS = 1_200L;
    private static final int MAX_FAILURE_LOG_KEYS = 256;
    private static final int MAX_FAILURE_REASON_LENGTH = 160;
    private static final Pattern CONFIGURATION_RANGE = Pattern.compile(
            "Value ([-+0-9.eE]{1,32}) outside of range \\[([-+0-9.eE]{1,32}):([-+0-9.eE]{1,32})\\]");
    private static final Map<FailureKey, FailureWindow> FAILURE_LOGS = new LinkedHashMap<>();

    private ProgramVm() {
    }

    public static final class Session {
        private record PackageCall(Session child, ProgramVmContext.PackageFrame frame) {}

        private final CompiledProgram program;
        private final Map<CompiledProgram.OutputKey, ProgramValue<?>> latchedOutputs = new HashMap<>();
        private final Map<String, Object> executorState = new HashMap<>();
        private final ArrayDeque<ProgramGraph.Endpoint> returnNodes = new ArrayDeque<>();
        private final Map<Integer, PackageCall> packageCalls = new HashMap<>();
        private final List<String> packagePath;
        private final ProgramVmContext.@Nullable PackageFrame packageFrame;
        private final Map<String, ProgramValue<?>> variables;
        private int currentNodeId;
        private String currentFlowInput = "flow";
        private long wakeAt;
        private boolean completeAfterWake;
        private boolean completed;
        private boolean failed;
        private long lastRunLogicalTick = -1;
        private int suspensionSource = -1;
        private @Nullable ProgramInputView retryInputs;
        private ProgramNodeStep.@Nullable Directive pendingLoopControl;
        private org.academy.api.common.ability.program.ProgramRunStatus.WaitKind suspensionKind =
                org.academy.api.common.ability.program.ProgramRunStatus.WaitKind.NONE;
        private @Nullable ProgramVmResult lastObservationResult;

        public Session(CompiledProgram program) {
            this(program, new HashMap<>(), List.of(), null);
        }

        Session(CompiledProgram program, @Nullable ProgramInvocationContext invocation) {
            this(program, new HashMap<>(), List.of(), invocation == null || invocation.blockEvent().isEmpty()
                    ? null : new ProgramVmContext.PackageFrame(invocation.eventArguments()));
        }

        private Session(CompiledProgram program, Map<String, ProgramValue<?>> variables, List<String> packagePath,
                        ProgramVmContext.@Nullable PackageFrame packageFrame) {
            this.program = program;
            this.variables = variables;
            this.packagePath = packagePath;
            this.packageFrame = packageFrame;
            currentNodeId = program.entryNodeId();
        }

        public ProgramVmResult run(
                long gameTime,
                int fuel,
                ProgramExecutorLookup executors,
                @Nullable Object attachment
        ) {
            lastRunLogicalTick = gameTime;
            if (fuel <= 0) throw new IllegalArgumentException("Program VM fuel must be positive");
            var result = Objects.requireNonNull(runSlice(gameTime, new Fuel(fuel), executors, attachment));
            lastObservationResult = result;
            if (attachment instanceof ProgramExecutionFrame frame) {
                ProgramRunObservations.vmSlice(this, result, frame);
                frame.invocation().ifPresent(invocation -> invocation.reportRunResult(result));
            }
            return result;
        }

        // A null result hands an exported loop body to the caller while this session stays open.
        private @Nullable ProgramVmResult runSlice(
                long gameTime,
                Fuel budget,
                ProgramExecutorLookup executors,
                @Nullable Object attachment
        ) {
            if (failed) {
                return new ProgramVmResult(
                        ProgramVmResult.Status.FAILED,
                        currentNodeId,
                        ProgramVmDiagnostic.EXECUTOR_ERROR
                );
            }
            if (completed) {
                return new ProgramVmResult(
                        ProgramVmResult.Status.COMPLETED,
                        currentNodeId,
                        ProgramVmDiagnostic.NONE
                );
            }
            if (gameTime < wakeAt) {
                return new ProgramVmResult(
                        ProgramVmResult.Status.SUSPENDED,
                        currentNodeId,
                        ProgramVmDiagnostic.NONE
                );
            }
            if (completeAfterWake) return complete();
            suspensionKind = org.academy.api.common.ability.program.ProgramRunStatus.WaitKind.NONE;
            suspensionSource = -1;

            var context = new ProgramVmContext(gameTime, variables, executorState, attachment);
            var invocation = context.attachment(ProgramExecutionFrame.class).flatMap(ProgramExecutionFrame::invocation);
            if (invocation.isPresent() && context.targetResolver()
                    .map(org.academy.api.common.ability.program.ProgramTargetResolver::caster)
                    .orElse(null) instanceof net.minecraft.server.level.ServerPlayer player) {
                invocation.get().captureAttention(player);
                invocation.get().captureCasterSight(player);
            }
            var library = invocation.map(ProgramInvocationContext::packages).orElse(null);
            if (library != null) context.bindPackages((call, inputs, pure) ->
                    invokePackage(context.nodeId(), call, inputs, pure, library, gameTime, budget, executors, attachment),
                    packageFrame, packagePath);
            var trace = packageFrame == null ? invocation.map(ProgramInvocationContext::runTrace).orElse(null) : null;
            while (true) {
                // Existing graphs sometimes wire the end of a foreach body back explicitly.
                // Treat that edge as the structured return instead of retaining a stale frame.
                while (!returnNodes.isEmpty() && returnNodes.peek().nodeId() == currentNodeId) {
                    returnNodes.pop();
                }
                var node = program.nodes().get(currentNodeId);
                if (node == null) return fail(ProgramVmDiagnostic.INVALID_FLOW_OUTPUT);
                if (!budget.tryConsume()) {
                    suspensionKind = org.academy.api.common.ability.program.ProgramRunStatus.WaitKind.FUEL;
                    suspensionSource = currentNodeId;
                    return new ProgramVmResult(
                            ProgramVmResult.Status.FUEL_EXHAUSTED,
                            currentNodeId,
                            ProgramVmDiagnostic.NONE
                    );
                }
                // Data-bearing entries execute once so their event outputs stay latched across yields.
                if (node.role() == ProgramNodeRole.ENTRY && node.schema().outputs().stream()
                        .allMatch(port -> port.type().equals(ProgramValueTypes.FLOW))) {
                    if (trace != null) trace.record(node.id(), "", "");
                    var target = soleFlowTarget(node);
                    if (target == null) return complete();
                    enter(target);
                    continue;
                }

                try {
                    if (node.typeId().equals(ProgramPackageNodes.RETURN) && packageFrame != null
                            && !returnNodes.isEmpty() && !packageFrame.connectedExit.test(currentFlowInput)) {
                        enter(returnNodes.pop());
                        continue;
                    }
                    var dataCache = new HashMap<CompiledProgram.OutputKey, ProgramValue<?>>();
                    var evaluated = new HashSet<Integer>();
                    var inputs = retryInputs != null ? retryInputs
                            : node.typeId().equals(ProgramPackageNodes.CALL) && packageCalls.containsKey(node.id())
                            ? NO_INPUTS : resolveInputs(
                            node,
                            context,
                            executors,
                            dataCache,
                            evaluated,
                            budget
                    );
                    var executor = executors.find(node.typeId());
                    if (executor == null) return fail(ProgramVmDiagnostic.MISSING_EXECUTOR);
                    context.enterNode(node.id(), node.typeId());
                    context.flowInput(currentFlowInput);
                    var step = execute(executor, node, context, inputs);
                    validateStep(node, step);
                    retryInputs = step.directive() == ProgramNodeStep.Directive.RETRY ? inputs : null;
                    if (trace != null) trace.record(node, step.flowOutput(), inputs);
                    if (node.typeId().equals(ProgramPackageNodes.CALL) && retryInputs == null) {
                        node.schema().outputs().forEach(port ->
                                latchedOutputs.remove(new CompiledProgram.OutputKey(node.id(), port.name())));
                    }
                    step.outputs().forEach((port, value) ->
                            latchedOutputs.put(new CompiledProgram.OutputKey(node.id(), port), value));
                    switch (step.directive()) {
                        case RETRY -> {
                            suspensionKind = org.academy.api.common.ability.program.ProgramRunStatus.WaitKind.RETRY;
                            suspensionSource = node.id();
                            wakeAt = gameTime + step.delayTicks();
                            return new ProgramVmResult(ProgramVmResult.Status.SUSPENDED,
                                    currentNodeId, ProgramVmDiagnostic.NONE);
                        }
                        case DATA -> {
                            return fail(ProgramVmDiagnostic.INVALID_FLOW_OUTPUT);
                        }
                        case STOP -> {
                            if (node.typeId().equals(ProgramPackageNodes.RETURN)
                                    && !packagePath.isEmpty() && !returnNodes.isEmpty()) return null;
                            return complete();
                        }
                        case JUMP -> {
                            var destination = program.nodes().get(Integer.parseInt(step.flowOutput()));
                            if (destination == null || !destination.role().requiresFlow()) {
                                return fail(ProgramVmDiagnostic.INVALID_FLOW_OUTPUT);
                            }
                            // A direct jump leaves the current structured traversal.
                            while (!returnNodes.isEmpty()) {
                                var abandoned = returnNodes.pop();
                                executorState.remove(ProgramVmContext.structuredLoopStateKey(abandoned.nodeId()));
                                packageCalls.remove(abandoned.nodeId());
                            }
                            currentNodeId = destination.id();
                            currentFlowInput = "flow";
                        }
                        case LOOP_CONTINUE, LOOP_BREAK -> {
                            var result = transferLoopControl(step.directive());
                            if (result != null) return result;
                        }
                        case CALL -> {
                            var target = program.flowEndpoint(node.id(), step.flowOutput());
                            if (target == null) {
                                currentNodeId = node.id();
                                currentFlowInput = "flow";
                            } else {
                                returnNodes.push(new ProgramGraph.Endpoint(node.id(), currentFlowInput));
                                enter(target);
                            }
                        }
                        case CONTINUE, YIELD -> {
                            var target = program.flowEndpoint(node.id(), step.flowOutput());
                            var terminalYield = false;
                            if (target == null) {
                                if (returnNodes.isEmpty()) {
                                    if (step.directive() == ProgramNodeStep.Directive.CONTINUE) {
                                        return complete();
                                    }
                                    terminalYield = true;
                                } else {
                                    enter(returnNodes.pop());
                                }
                            } else {
                                enter(target);
                            }
                            if (step.directive() == ProgramNodeStep.Directive.YIELD) {
                                suspensionKind = org.academy.api.common.ability.program.ProgramRunStatus.WaitKind.WAIT;
                                suspensionSource = node.id();
                                wakeAt = gameTime + step.delayTicks();
                                completeAfterWake = terminalYield;
                                return new ProgramVmResult(
                                        ProgramVmResult.Status.SUSPENDED,
                                        currentNodeId,
                                        ProgramVmDiagnostic.NONE
                                );
                            }
                        }
                    }
                } catch (FuelExhausted exception) {
                    suspensionKind = org.academy.api.common.ability.program.ProgramRunStatus.WaitKind.FUEL;
                    suspensionSource = currentNodeId;
                    return new ProgramVmResult(
                            ProgramVmResult.Status.FUEL_EXHAUSTED,
                            currentNodeId,
                            ProgramVmDiagnostic.NONE
                    );
                } catch (ExecutionFailure exception) {
                    retryInputs = null;
                    if (trace != null) trace.record(exception.nodeId < 0 ? currentNodeId : exception.nodeId,
                            "error", "");
                    failed = true;
                    return new ProgramVmResult(ProgramVmResult.Status.FAILED,
                            exception.nodeId < 0 ? currentNodeId : exception.nodeId,
                            exception.diagnostic, exception.port, exception.detail);
                } catch (RuntimeException exception) {
                    if (trace != null) trace.record(currentNodeId, "error", "");
                    return fail(ProgramVmDiagnostic.EXECUTOR_ERROR);
                }
            }
        }

        private ProgramNodeStep invokePackage(int nodeId, ProgramPackageNodes.Call call, ProgramInputView inputs,
                boolean pure, ProgramInvocationContext.PackageLibrary library, long gameTime, Fuel budget,
                ProgramExecutorLookup executors, @Nullable Object attachment) {
            var active = packageCalls.get(nodeId);
            if (active == null) {
                var name = inputs.first("package_name").map(value -> (String) value.value()).orElse(call.name());
                var target = library.entries().get(name);
                if (target == null || !target.program().category().equals(library.category())) {
                    throw packageFailure("package_unavailable", name);
                }
                if (!call.signature().equals(ProgramPackageNodes.Signature.of(target))) {
                    throw packageFailure("package_signature_changed", name);
                }
                if (packagePath.size() >= 8 || packagePath.contains(name)) {
                    throw packageFailure("package_cycle_or_depth_limit", name);
                }
                var definition = AbilityProgramDefinitions.require(library.category());
                var compiled = definition.compile(target.program(), library.capabilities()).programIfValid();
                if (compiled == null) throw packageFailure("package_compile_failed", name);
                if (pure && compiled.nodes().values().stream().anyMatch(node ->
                        node.role().requiresFlow() && !node.typeId().equals(ProgramPackageNodes.RETURN))) {
                    throw packageFailure("package_requires_flow", name);
                }
                var bound = new LinkedHashMap<String, ProgramValue<?>>();
                var required = new HashSet<String>();
                for (var port : target.inputs()) {
                    if (port.required()) required.add(port.name());
                    inputs.first(port.name()).ifPresent(value -> bound.put(port.name(), value));
                }
                var path = new ArrayList<>(packagePath);
                path.add(name);
                var frame = new ProgramVmContext.PackageFrame(bound, required, pure ? "flow" : currentFlowInput,
                        exit -> pure || program.flowEndpoint(nodeId, exit) != null);
                active = new PackageCall(new Session(compiled, variables, List.copyOf(path), frame), frame);
                packageCalls.put(nodeId, active);
            }
            var child = active.child;
            var result = child.resumeExportedBody();
            if (result == null) result = child.runSlice(gameTime, budget, executors, attachment);
            if (result == null) {
                return ProgramNodeStep.call(Objects.requireNonNull(active.frame.outlet),
                        Objects.requireNonNull(active.frame.outputs));
            }
            switch (result.status()) {
                case FUEL_EXHAUSTED -> throw new FuelExhausted();
                case SUSPENDED -> {
                    if (pure) {
                        packageCalls.remove(nodeId);
                        throw packageFailure("package_query_suspended", child.packagePath.getLast());
                    }
                    return ProgramNodeStep.retry(Math.max(1, child.wakeAt - gameTime));
                }
                case FAILED -> {
                    packageCalls.remove(nodeId);
                    throw new ProgramActionFailure(result.diagnostic(), "package:" + child.packagePath.getLast()
                            + ":" + result.nodeId() + ":" + Objects.toString(result.detail(), Objects.toString(result.port(), "")));
                }
                case COMPLETED -> {
                    packageCalls.remove(nodeId);
                    if (child.pendingLoopControl != null) {
                        return child.pendingLoopControl == ProgramNodeStep.Directive.LOOP_BREAK
                                ? ProgramNodeStep.breakLoop() : ProgramNodeStep.continueLoop();
                    }
                    if (!pure && attachment instanceof ProgramExecutionFrame frame
                            && frame.invocation().map(ProgramInvocationContext::loopStopRequested).orElse(false)) {
                        return ProgramNodeStep.stop();
                    }
                    var outputs = active.frame.outputs;
                    if (outputs == null && pure) {
                        throw packageFailure("package_outputs_unavailable", child.packagePath.getLast());
                    }
                    var values = outputs == null ? Map.<String, ProgramValue<?>>of() : outputs;
                    if (pure) return ProgramNodeStep.data(values);
                    if (active.frame.outlet != null) return ProgramNodeStep.next(active.frame.outlet, values);
                    return call.signature().outputs().stream().anyMatch(port -> port.type().equals(ProgramValueTypes.FLOW))
                            ? ProgramNodeStep.stop() : ProgramNodeStep.next("flow", values);
                }
            }
            throw new IllegalStateException("Unhandled package execution status");
        }

        private static ProgramActionFailure packageFailure(String reason, String name) {
            return new ProgramActionFailure(ProgramVmDiagnostic.ACTION_UNAVAILABLE, reason + ":" + name);
        }

        private @Nullable ProgramVmResult resumeExportedBody() {
            if (packageFrame == null || packageFrame.outlet == null || completed) return null;
            packageFrame.outlet = null;
            packageFrame.outputs = null;
            var directive = pendingLoopControl;
            pendingLoopControl = null;
            if (directive != null) return transferLoopControl(directive);
            enter(returnNodes.pop());
            return null;
        }

        private @Nullable ProgramVmResult transferLoopControl(ProgramNodeStep.Directive directive) {
            if (returnNodes.isEmpty()) {
                if (packagePath.isEmpty()) return fail(ProgramVmDiagnostic.INVALID_FLOW_OUTPUT);
                pendingLoopControl = directive;
                return complete();
            }
            var resume = returnNodes.pop();
            var active = packageCalls.get(resume.nodeId());
            if (active != null) {
                active.child.pendingLoopControl = directive;
                enter(resume);
                return null;
            }
            var caller = program.nodes().get(resume.nodeId());
            var body = caller.schema().output("body").orElse(null);
            var done = caller.schema().output("done").orElse(null);
            if (body == null || done == null || !body.type().equals(ProgramValueTypes.FLOW)
                    || !done.type().equals(ProgramValueTypes.FLOW)) {
                return fail(ProgramVmDiagnostic.INVALID_FLOW_OUTPUT);
            }
            if (directive == ProgramNodeStep.Directive.LOOP_CONTINUE) {
                enter(resume);
            } else {
                executorState.remove(ProgramVmContext.structuredLoopStateKey(caller.id()));
                var target = program.flowEndpoint(caller.id(), "done");
                if (target != null) enter(target);
                else if (returnNodes.isEmpty()) return complete();
                else enter(returnNodes.pop());
            }
            return null;
        }

        public Map<String, ProgramValue<?>> variables() {
            return Map.copyOf(variables);
        }

        public int currentNodeId() {
            return currentNodeId;
        }

        public long wakeAt() {
            return wakeAt;
        }

        ProgramVmResult observationStatus() {
            return lastObservationResult == null ? new ProgramVmResult(ProgramVmResult.Status.FUEL_EXHAUSTED,
                    currentNodeId, ProgramVmDiagnostic.NONE) : lastObservationResult;
        }

        ObservationView observationView() {
            var kind = lastObservationResult != null && (lastObservationResult.status() == ProgramVmResult.Status.SUSPENDED
                    || lastObservationResult.status() == ProgramVmResult.Status.FUEL_EXHAUSTED)
                    ? suspensionKind : org.academy.api.common.ability.program.ProgramRunStatus.WaitKind.NONE;
            int source = kind == org.academy.api.common.ability.program.ProgramRunStatus.WaitKind.NONE ? -1 : suspensionSource;
            int actual = lastObservationResult != null && lastObservationResult.status() == ProgramVmResult.Status.FAILED
                    ? lastObservationResult.nodeId() : currentNodeId;
            var node = program.nodes().get(source >= 0 ? source : actual);
            return new ObservationView(source, node == null ? null : node.typeId(), lastRunLogicalTick,
                    kind == org.academy.api.common.ability.program.ProgramRunStatus.WaitKind.WAIT
                            || kind == org.academy.api.common.ability.program.ProgramRunStatus.WaitKind.RETRY ? wakeAt : -1, kind);
        }

        record ObservationView(int sourceNodeId, @Nullable Identifier nodeType, long logicalTick, long wakeAt,
                               org.academy.api.common.ability.program.ProgramRunStatus.WaitKind kind) {}

        private ProgramInputView resolveInputs(
                CompiledProgram.CompiledNode node,
                ProgramVmContext context,
                ProgramExecutorLookup executors,
                Map<CompiledProgram.OutputKey, ProgramValue<?>> dataCache,
                HashSet<Integer> evaluated,
                Fuel fuel
        ) {
            return resolveInputs(node, context, executors, dataCache, evaluated, fuel, false);
        }

        private ProgramInputView resolveInputs(
                CompiledProgram.CompiledNode node, ProgramVmContext context, ProgramExecutorLookup executors,
                Map<CompiledProgram.OutputKey, ProgramValue<?>> dataCache, HashSet<Integer> evaluated, Fuel fuel,
                boolean planningFilter
        ) {
            // Foreach retains its selection until done, break or jump, including across ticks.
            if (node.role() == ProgramNodeRole.CONTROL && !executorState.isEmpty()
                    && executorState.containsKey(ProgramVmContext.structuredLoopStateKey(node.id()))) {
                return NO_INPUTS;
            }
            var values = new HashMap<String, List<ProgramValue<?>>>();
            String selectedBranch = null;
            for (var input : node.schema().inputs()) {
                if (input.type().equals(ProgramValueTypes.FLOW)) continue;
                if (selectedBranch != null && !input.name().equals(selectedBranch)) continue;
                if (planningFilter && input.type().equals(ProgramValueTypes.FACTOR_COLLECTION)) {
                    values.put(input.name(), List.of(EMPTY_COLLECTION));
                    continue;
                }
                // A flow package can capture a value from a branch that did not run.
                boolean deferMissing = input.required() && node.typeId().equals(ProgramPackageNodes.CALL);
                var resolved = new ArrayList<ProgramValue<?>>();
                for (var output : program.inputs(node.id(), input.name())) {
                    try {
                        var value = resolveValue(
                                output,
                                context,
                                executors,
                                dataCache,
                                evaluated,
                                fuel
                        );
                        try {
                            if (input.type().equals(ProgramValueTypes.VECTOR)
                                    && value.value() instanceof ProgramFactor.Projection phase) {
                                var handle = ProgramProjection.handles(context).find(phase);
                                if (handle == null || !(context.targetResolver().orElseThrow().caster() instanceof net.minecraft.server.level.ServerPlayer actor)
                                        || !handle.blockAvailable(actor, false)) {
                                    throw new ExecutionFailure(ProgramVmDiagnostic.WORLD_UNAVAILABLE, node.id(), input.name(), null);
                                }
                            }
                            resolved.add(ProgramValueTypes.bindFactor(value, input.type()));
                        } catch (IllegalArgumentException exception) {
                            if (value.value() == ProgramFactor.Empty.INSTANCE) {
                                if (program.nodes().get(output.nodeId()).typeId().equals(AcademyCraft.academy("program/core/query/phase_coordinate"))
                                        && context.targetResolver().orElseThrow().caster() instanceof net.minecraft.server.level.ServerPlayer actor) {
                                    var reason = org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(actor)
                                            ? ProgramVmDiagnostic.WORLD_UNAVAILABLE : ProgramVmDiagnostic.QUERY_OUT_OF_RANGE;
                                    throw new ExecutionFailure(reason, output.nodeId(), "position", null);
                                }
                                throw new ExecutionFailure(ProgramVmDiagnostic.EMPTY_FACTOR_INPUT, node.id(), input.name(), null);
                            }
                            throw new ExecutionFailure(ProgramVmDiagnostic.FACTOR_TYPE_MISMATCH, node.id(),
                                    input.name(), input.type().id().getPath());
                        }
                    } catch (ExecutionFailure failure) {
                        if (deferMissing && failure.diagnostic == ProgramVmDiagnostic.MISSING_INPUT_VALUE) continue;
                        if (!input.required() && node.typeId().equals(ProgramPackageNodes.RETURN)
                                && (failure.diagnostic == ProgramVmDiagnostic.MISSING_INPUT_VALUE
                                || failure.diagnostic == ProgramVmDiagnostic.EMPTY_FACTOR_INPUT)) {
                            continue;
                        }
                        if (!input.required() && failure.diagnostic == ProgramVmDiagnostic.MISSING_INPUT_VALUE
                                && failure.nodeId == output.nodeId()
                                && program.nodes().get(output.nodeId()).typeId().equals(ProgramPackageNodes.ARGUMENTS)
                                && (packageFrame == null || !packageFrame.requiredArguments.contains(output.port()))) {
                            continue;
                        }
                        if (failure.diagnostic == ProgramVmDiagnostic.MISSING_INPUT_VALUE
                                && failure.nodeId < 0) {
                            throw new ExecutionFailure(
                                    failure.diagnostic, -1, input.name(), null);
                        }
                        throw failure;
                    }
                }
                if (input.required() && resolved.isEmpty() && !deferMissing) {
                    throw new ExecutionFailure(
                            ProgramVmDiagnostic.MISSING_INPUT_VALUE, node.id(), input.name(), null);
                }
                if (!resolved.isEmpty()) values.put(input.name(), resolved);
                if (node.typeId().equals(FACTOR_SELECT) && input.name().equals("condition")) {
                    selectedBranch = ProgramFactorNodes.selectedPort((Boolean) resolved.getFirst().value());
                }
            }
            return new ProgramInputView(values);
        }

        private ProgramValue<?> resolveValue(
                CompiledProgram.OutputKey output,
                ProgramVmContext context,
                ProgramExecutorLookup executors,
                Map<CompiledProgram.OutputKey, ProgramValue<?>> dataCache,
                HashSet<Integer> evaluated,
                Fuel fuel
        ) {
            var latched = latchedOutputs.get(output);
            if (latched != null) return latched;
            var cached = dataCache.get(output);
            if (cached != null) return cached;
            var source = program.nodes().get(output.nodeId());
            if (source == null || source.role().requiresFlow() || source.role() == ProgramNodeRole.ENTRY) {
                throw new ExecutionFailure(
                        ProgramVmDiagnostic.MISSING_INPUT_VALUE, -1, output.port(), null);
            }
            if (!evaluated.contains(source.id())) {
                if (source.typeId().getPath().contains("/filter/")) {
                    var chain = SpatialSelection.chain(program, source);
                    if (chain.isPresent()) {
                        var value = select(chain.get(), context, executors, dataCache, evaluated, fuel);
                        dataCache.put(output, value);
                        evaluated.add(source.id());
                        return value;
                    }
                }
                if (!fuel.tryConsume()) throw new FuelExhausted();
                var executor = executors.find(source.typeId());
                if (executor == null) {
                    throw new ExecutionFailure(ProgramVmDiagnostic.MISSING_EXECUTOR, source.id(), output.port(), null);
                }
                var inputs = resolveInputs(source, context, executors, dataCache, evaluated, fuel);
                context.enterNode(source.id(), source.typeId());
                var step = redirectedQuery(source, context, inputs);
                if (step == null) step = execute(executor, source, context, inputs);
                if (step.directive() != ProgramNodeStep.Directive.DATA) {
                    throw new ExecutionFailure(ProgramVmDiagnostic.INVALID_FLOW_OUTPUT, source.id(), step.flowOutput(), null);
                }
                validateStep(source, step);
                step.outputs().forEach((port, value) ->
                        dataCache.put(new CompiledProgram.OutputKey(source.id(), port), value));
                evaluated.add(source.id());
            }
            var result = dataCache.get(output);
            if (result == null) {
                throw new ExecutionFailure(
                        ProgramVmDiagnostic.MISSING_INPUT_VALUE, output.nodeId(), output.port(), null);
            }
            return result;
        }

        private ProgramValue<?> select(SpatialSelection.Chain chain, ProgramVmContext context,
                                       ProgramExecutorLookup executors, Map<CompiledProgram.OutputKey, ProgramValue<?>> dataCache,
                                       HashSet<Integer> evaluated, Fuel fuel) {
            var selection = new SpatialSelection(chain.filters().getLast().id());
            var query = chain.query();
            if (!fuel.tryConsume()) throw new FuelExhausted();
            var inputs = resolveInputs(query, context, executors, dataCache, evaluated, fuel);
            for (var filter : chain.filters()) {
                if (!fuel.tryConsume()) throw new FuelExhausted();
                var options = resolveInputs(filter, context, executors, dataCache, evaluated, fuel, true);
                selectionStep(filter, options, context, executors, selection);
            }
            return selectionStep(query, inputs, context, executors, selection).outputs().get(chain.output());
        }

        private ProgramNodeStep selectionStep(CompiledProgram.CompiledNode node, ProgramInputView inputs,
                                              ProgramVmContext context, ProgramExecutorLookup executors,
                                              SpatialSelection selection) {
            var executor = executors.find(node.typeId());
            if (executor == null) throw new ExecutionFailure(ProgramVmDiagnostic.MISSING_EXECUTOR, node.id());
            context.enterNode(node.id(), node.typeId());
            context.selection = selection;
            try {
                var step = execute(executor, node, context, inputs);
                validateStep(node, step);
                return step;
            } finally {
                context.selection = null;
            }
        }

        private @Nullable ProgramNodeStep redirectedQuery(CompiledProgram.CompiledNode source,
                                                           ProgramVmContext context, ProgramInputView inputs) {
            var path = source.typeId().getPath();
            if (!(path.endsWith("/look_target") || path.endsWith("/raycast_entity")
                    || path.endsWith("/nearest_entity_to_position")) || inputs.first("entity").isPresent()) return null;
            var port = source.schema().outputs().stream().filter(output ->
                    output.type().equals(ProgramValueTypes.ENTITY_REFERENCE)
                            || output.type().equals(ProgramValueTypes.LIVING_ENTITY_REFERENCE)).findFirst().orElse(null);
            if (port == null) return null;
            var replacement = redirectedEntity(context);
            if (replacement == null || port.type().equals(ProgramValueTypes.LIVING_ENTITY_REFERENCE)
                    && !(replacement instanceof net.minecraft.world.entity.LivingEntity)) return null;
            return ProgramNodeStep.data(Map.of(port.name(), new ProgramValue<>(port.type(), replacement)));
        }

        private void enter(ProgramGraph.Endpoint target) {
            currentNodeId = target.nodeId();
            currentFlowInput = target.port();
        }

        private ProgramGraph.@Nullable Endpoint soleFlowTarget(CompiledProgram.CompiledNode node) {
            ProgramGraph.Endpoint target = null;
            for (var output : node.schema().outputs()) {
                if (!output.type().equals(ProgramValueTypes.FLOW)) continue;
                var candidate = program.flowEndpoint(node.id(), output.name());
                if (candidate == null) continue;
                if (target != null) return null;
                target = candidate;
            }
            return target;
        }

        private void validateStep(
                CompiledProgram.CompiledNode node,
                ProgramNodeStep step
        ) {
            for (var entry : step.outputs().entrySet()) {
                var port = node.schema().output(entry.getKey()).orElseThrow(() ->
                        new ExecutionFailure(ProgramVmDiagnostic.INVALID_OUTPUT, node.id(), entry.getKey(), null));
                if (port.type().equals(ProgramValueTypes.FLOW)
                        || !ProgramValueTypes.canConnect(entry.getValue().type(), port.type())) {
                    throw new ExecutionFailure(ProgramVmDiagnostic.INVALID_OUTPUT, node.id(), entry.getKey(), null);
                }
            }
            if (step.directive() == ProgramNodeStep.Directive.CONTINUE
                    || step.directive() == ProgramNodeStep.Directive.CALL
                    || step.directive() == ProgramNodeStep.Directive.YIELD) {
                var flow = step.flowOutput();
                var port = flow == null ? null : node.schema().output(flow).orElse(null);
                if (port == null || !port.type().equals(ProgramValueTypes.FLOW)) {
                    throw new ExecutionFailure(ProgramVmDiagnostic.INVALID_FLOW_OUTPUT, node.id(), flow, null);
                }
            }
        }

        private ProgramVmResult complete() {
            completed = true;
            return new ProgramVmResult(
                    ProgramVmResult.Status.COMPLETED,
                    currentNodeId,
                    ProgramVmDiagnostic.NONE
            );
        }

        private ProgramVmResult fail(ProgramVmDiagnostic diagnostic) {
            failed = true;
            return new ProgramVmResult(ProgramVmResult.Status.FAILED, currentNodeId, diagnostic);
        }
    }

    static net.minecraft.world.entity.@Nullable Entity redirectedEntity(ProgramVmContext context) {
        var invocation = context.attachment(ProgramExecutionFrame.class).flatMap(ProgramExecutionFrame::invocation).orElse(null);
        var targets = context.targetResolver().orElse(null);
        if (invocation == null || targets == null
                || !(targets.caster() instanceof net.minecraft.server.level.ServerPlayer player)) return null;
        var uuid = invocation.consumeAttention();
        if (uuid == null) return null;
        var target = player.level().getEntity(uuid);
        return target != null && target.isAlive() && targets.positionOf(target).isPresent() ? target : null;
    }

    private static <C> ProgramNodeStep execute(
            ProgramNodeExecutor<C> executor,
            CompiledProgram.CompiledNode node,
            ProgramVmContext context,
            ProgramInputView inputs
    ) {
        @SuppressWarnings("unchecked") var configuration = (C) node.configuration();
        @SuppressWarnings("unchecked") var type =
                (org.academy.api.common.ability.program.ProgramNodeType<C>) node.type();
        try (var sound = ProgramActionSound.enter(context.attachment(ProgramExecutionFrame.class)
                .map(ProgramExecutionFrame::soundsMuted).orElse(false))) {
            if (node.role() == ProgramNodeRole.ACTION && context.attachment(ProgramExecutionFrame.class)
                    .flatMap(ProgramExecutionFrame::invocation).flatMap(ProgramInvocationContext::blockEvent).isPresent()
                    && !blockEventAction(node.typeId())) {
                throw new ExecutionFailure(ProgramVmDiagnostic.ACTION_REJECTED, node.id(), null,
                        "Action cannot be scoped to a darkmatter block");
            }
            return executor.execute(
                    context,
                    type.resolveConfiguration(configuration, inputs),
                    inputs
            );
        } catch (ExecutionFailure failure) {
            throw failure;
        } catch (ProgramActionTransaction.SettlementException exception) {
            var failure = AbilityProgramManager.settlementFailure(exception.result());
            throw new ExecutionFailure(failure.diagnostic(), failure.nodeId(), failure.port(), failure.detail());
        } catch (ProgramActionFailure failure) {
            throw new ExecutionFailure(
                    failure.diagnostic(), node.id(), failure.port(), failure.detail());
        } catch (ProgramConfigurationPorts.InvalidOverrideException failure) {
            var range = CONFIGURATION_RANGE.matcher(failure.getMessage());
            if (range.find()) {
                throw new ExecutionFailure(ProgramVmDiagnostic.CONFIGURATION_INPUT_RANGE, node.id(),
                        failure.field(), String.join(":", range.group(1), range.group(2), range.group(3)));
            }
            throw new ExecutionFailure(ProgramVmDiagnostic.CONFIGURATION_INPUT_INVALID, node.id(), failure.field(), null);
        } catch (RuntimeException exception) {
            var diagnostic = AbilityProgramManager.actionDiagnostic(exception);
            if (diagnostic == ProgramVmDiagnostic.ACTION_REJECTED) {
                var programId = context.attachment(ProgramExecutionFrame.class)
                        .flatMap(ProgramExecutionFrame::invocation)
                        .map(ProgramInvocationContext::programId).orElse(null);
                var suppressed = recordFailure(programId, node.id(), node.typeId(),
                        exception, context.gameTime());
                if (suppressed >= 0) {
                    AcademyCraft.LOGGER.warn("Program node {} ({}) failed in program {} ({} repeats suppressed)",
                            node.id(), node.typeId(), programId, suppressed, exception);
                }
            }
            throw new ExecutionFailure(diagnostic == ProgramVmDiagnostic.ACTION_REJECTED
                    ? ProgramVmDiagnostic.EXECUTOR_ERROR : diagnostic, node.id());
        }
    }

    private static boolean blockEventAction(Identifier id) {
        return id.equals(ProgramPackageNodes.CALL) || switch (id.toString()) {
            case "academy:program/darkmatter/action/disassemble",
                 "academy:program/darkmatter/action/create_beetle",
                 "academy:program/core/action/darkmatter_settle",
                 "academy:program/core/action/chat_text",
                 "academy:program/core/action/silence_errors",
                 "academy:program/core/action/mute",
                 "academy:program/core/action/factor_variable_set",
                 "academy:program/core/action/factor_variable_clear",
                 "academy:program/core/action/factor_shared_variable_set",
                 "academy:program/core/action/factor_shared_variable_clear" -> true;
            default -> false;
        };
    }

    static synchronized long recordFailure(@Nullable UUID programId, int nodeId, Identifier nodeType,
                                          Throwable failure, long tick) {
        var key = FailureKey.from(programId, nodeId, nodeType, failure);
        var window = FAILURE_LOGS.get(key);
        if (window == null) {
            if (FAILURE_LOGS.size() >= MAX_FAILURE_LOG_KEYS) {
                FAILURE_LOGS.remove(FAILURE_LOGS.keySet().iterator().next());
            }
            FAILURE_LOGS.put(key, new FailureWindow(tick));
            return 0;
        }
        if (tick < window.lastLoggedTick || tick - window.lastLoggedTick >= FAILURE_LOG_INTERVAL_TICKS) {
            var suppressed = window.suppressed;
            window.lastLoggedTick = tick;
            window.suppressed = 0;
            return suppressed;
        }
        window.suppressed++;
        return -1;
    }

    private record FailureKey(@Nullable UUID programId, int nodeId, Identifier nodeType,
                              Class<? extends Throwable> exceptionType, String reason) {
        private static FailureKey from(@Nullable UUID programId, int nodeId, Identifier nodeType,
                                       Throwable failure) {
            var root = failure;
            String reason = null;
            var seen = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
            for (var current = failure; current != null && seen.add(current); current = current.getCause()) {
                root = current;
                if (reason == null && current instanceof ProgramActionRejection rejection) {
                    reason = rejection.reason().name();
                }
            }
            if (reason == null) {
                var message = root.getMessage();
                reason = message == null ? "" : message.substring(0,
                        Math.min(message.length(), MAX_FAILURE_REASON_LENGTH)).strip().toLowerCase(Locale.ROOT);
            }
            return new FailureKey(programId, nodeId, nodeType, root.getClass(), reason);
        }
    }

    private static final class FailureWindow {
        private long lastLoggedTick;
        private long suppressed;

        private FailureWindow(long lastLoggedTick) {
            this.lastLoggedTick = lastLoggedTick;
        }
    }

    private static final class Fuel {
        private int remaining;

        private Fuel(int remaining) {
            this.remaining = remaining;
        }

        private boolean tryConsume() {
            if (remaining <= 0) return false;
            remaining--;
            return true;
        }
    }

    private static final class FuelExhausted extends RuntimeException {
    }

    private static final class ExecutionFailure extends RuntimeException {
        private final ProgramVmDiagnostic diagnostic;
        private final int nodeId;
        private final @Nullable String port;
        private final @Nullable String detail;

        private ExecutionFailure(ProgramVmDiagnostic diagnostic) {
            this(diagnostic, -1, null, null);
        }

        private ExecutionFailure(ProgramVmDiagnostic diagnostic, int nodeId) {
            this(diagnostic, nodeId, null, null);
        }

        private ExecutionFailure(
                ProgramVmDiagnostic diagnostic,
                int nodeId,
                @Nullable String port,
                @Nullable String detail
        ) {
            this.diagnostic = diagnostic;
            this.nodeId = nodeId;
            this.port = port;
            this.detail = detail;
        }
    }
}
