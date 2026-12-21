package org.academy.internal.common.ability.program;

import org.academy.api.common.ability.program.ProgramActionFailure;
import org.academy.api.common.ability.program.ProgramVmDiagnostic;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.ProgramExecutionContext;
import org.academy.api.common.ability.program.ProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramValue;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public final class ProgramVmContext implements ProgramExecutionContext, org.academy.api.common.ability.program.ProgramRuntime.NodeContext {
    private final long gameTime;
    private final Map<String, ProgramValue<?>> variables;
    private final Map<String, Object> executorState;
    private final @Nullable Object attachment;
    private int nodeId = -1;
    @Nullable SpatialSelection selection;
    private String flowInput = "flow";
    private @Nullable Identifier nodeType;
    private @Nullable PackageRunner packageRunner;
    private @Nullable PackageFrame packageFrame;
    private List<String> packagePath = List.of();

    ProgramVmContext(
            long gameTime,
            Map<String, ProgramValue<?>> variables,
            Map<String, Object> executorState,
            @Nullable Object attachment
    ) {
        this.gameTime = gameTime;
        this.variables = variables;
        this.executorState = executorState;
        this.attachment = attachment;
    }

    public long gameTime() {
        var frame = attachment(ProgramExecutionFrame.class).orElse(null);
        return frame == null ? gameTime : frame.gameTime().orElse(gameTime);
    }

    public int nodeId() {
        if (nodeId < 0) throw new IllegalStateException("No program node is currently executing");
        return nodeId;
    }

    public Identifier nodeType() {
        if (nodeType == null) throw new IllegalStateException("No program node is currently executing");
        return nodeType;
    }

    @Override
    public Optional<ProgramTargetResolver> targetResolver() {
        return attachment(ProgramExecutionFrame.class)
                .flatMap(frame -> frame.environment(ProgramTargetResolver.class));
    }

    @Override
    public Optional<UUID> launchedProjectile() {
        return attachment(ProgramExecutionFrame.class).flatMap(ProgramExecutionFrame::invocation)
                .flatMap(ProgramInvocationContext::launchedProjectile)
                .filter(id -> targetResolver().flatMap(resolver ->
                        AbilityProgramTriggerRuntime.currentLaunch(resolver.caster())).filter(id::equals).isPresent());
    }

    public Optional<ProgramValue<?>> variable(String name) {
        return Optional.ofNullable(variables.get(name));
    }

    public void setVariable(String name, ProgramValue<?> value) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Program variable name cannot be blank");
        }
        variables.put(name, value);
    }

    public void removeVariable(String name) {
        variables.remove(name);
    }

    void bindPackages(@Nullable PackageRunner runner, @Nullable PackageFrame frame, List<String> path) {
        packageRunner = runner;
        packageFrame = frame;
        packagePath = path;
    }

    List<String> packagePath() { return packagePath; }

    org.academy.api.common.ability.program.ProgramNodeStep invokePackage(
            ProgramPackageNodes.Call call, org.academy.api.common.ability.program.ProgramInputView inputs, boolean pure) {
        if (packageRunner == null) throw new ProgramActionFailure(ProgramVmDiagnostic.ACTION_UNAVAILABLE, "package_library_missing");
        return packageRunner.run(call, inputs, pure);
    }

    Map<String, ProgramValue<?>> packageArguments() {
        if (packageFrame == null) throw new IllegalStateException("Package arguments require a package invocation");
        return packageFrame.arguments;
    }

    void flowInput(String input) {
        flowInput = input;
    }

    String packageInlet() {
        if (packageFrame == null) throw new IllegalStateException("Package routing requires a package invocation");
        return packageFrame.inlet;
    }

    void returnPackage(Map<String, ProgramValue<?>> outputs) {
        if (packageFrame == null) throw new IllegalStateException("Package return requires a package invocation");
        packageFrame.outputs = Map.copyOf(outputs);
        packageFrame.outlet = flowInput;
    }

    @FunctionalInterface
    interface PackageRunner {
        org.academy.api.common.ability.program.ProgramNodeStep run(
                ProgramPackageNodes.Call call, org.academy.api.common.ability.program.ProgramInputView inputs, boolean pure);
    }

    static final class PackageFrame {
        final Map<String, ProgramValue<?>> arguments;
        final Set<String> requiredArguments;
        final String inlet;
        final java.util.function.Predicate<String> connectedExit;
        @Nullable Map<String, ProgramValue<?>> outputs;
        @Nullable String outlet;

        PackageFrame(Map<String, ProgramValue<?>> arguments) {
            this(arguments, Set.of(), "flow", exit -> true);
        }

        PackageFrame(Map<String, ProgramValue<?>> arguments, Set<String> requiredArguments, String inlet,
                     java.util.function.Predicate<String> connectedExit) {
            this.arguments = Map.copyOf(arguments);
            this.requiredArguments = Set.copyOf(requiredArguments);
            this.inlet = inlet;
            this.connectedExit = connectedExit;
        }
    }

    Optional<Object> executorState(String name) {
        return Optional.ofNullable(executorState.get(name));
    }

    void setExecutorState(String name, Object value) {
        executorState.put(name, value);
    }

    void removeExecutorState(String name) {
        executorState.remove(name);
    }

    static String structuredLoopStateKey(int nodeId) {
        return "foreach:" + nodeId;
    }

    public <T> Optional<T> attachment(Class<T> type) {
        return type.isInstance(attachment) ? Optional.of(type.cast(attachment)) : Optional.empty();
    }

    void enterNode(int nodeId, Identifier nodeType) {
        this.nodeId = nodeId;
        this.nodeType = nodeType;
    }
}
