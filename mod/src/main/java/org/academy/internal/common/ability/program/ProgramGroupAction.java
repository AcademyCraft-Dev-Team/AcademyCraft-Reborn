package org.academy.internal.common.ability.program;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.program.*;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import org.jspecify.annotations.Nullable;

import java.util.*;

import static org.academy.api.common.ability.program.ProgramValueTypes.*;

public record ProgramGroupAction<C>(ProgramNodeType<C> original, List<String> targetPorts,
                                    @Nullable String pairedPort, boolean nativeCollection)
        implements ProgramNodeType<ProgramGroupAction.Configuration<C>> {
    public static final String MODE = "group_mode";
    private static final String DESTINATIONS = "group_destinations";
    private static final int MEMBERS_PER_TICK = 8;

    public static ProgramNodeType<?> forNode(Identifier id, ProgramNodeType<?> original) {
        var path = ProgramFactorCatalog.source(id).getPath();
        if (path.equals(ProgramBindings.path("thrust"))) return scalar(original, "entity");
        if (path.equals(ProgramBindings.path("construct"))) return scalar(original, "position", "block", "entity");
        if (path.equals(ProgramBindings.path("strike")))
            return scalar(original, "target_position", "block", "direction");
        if (path.equals(ProgramBindings.path("dismantle"))) return collection(original, "targets");
        if (path.equals("program/" + ProgramBindings.CONTROL + "/action/path_to")) {
            return new ProgramGroupAction<>(original, List.of("subjects"), "destination", true);
        }
        return switch (path) {
            case "program/core/action/factor_vector_push" -> scalar(original, "entity", "structure");
            case "program/core/action/factor_airflow_push", "program/core/action/factor_magnetic_push",
                 "program/core/action/mental_attack", "program/accelerator/action/rewrite_motion",
                 "program/core/action/vector_kinetic_strike", "program/aeromanip/action/airflow_push",
                 "program/electromaster/action/arc_discharge",
                 "program/core/action/spatial_impact" -> scalar(original, "entity");
            case "program/accelerator/action/displace_target", "program/core/action/relative_teleport" ->
                    scalar(original, "target");
            case "program/accelerator/action/kinetic_shockwave" -> scalar(original, "position", "entity");
            case "program/core/action/throw_held_block" -> scalar(original, "position", "direction");
            case "program/core/action/compressed_air_platform", "program/aeromanip/action/vortex_pull",
                 "program/aeromanip/action/adiabatic_compression",
                 "program/aeromanip/action/place_temporary_jet_nozzle", "program/electromaster/action/magnetic_move",
                 "program/teleport/action/block_item_teleport" -> scalar(original, "position", "block", "entity");
            case "program/aeromanip/action/laminar_cut" ->
                    new ProgramGroupAction<>(original, List.of("direction"), "origin", false);
            case "program/meltdowner/action/electron_beam", "program/meltdowner/action/mining_beam",
                 "program/meltdowner/action/dimension_cut" -> scalar(original, "target_position", "block", "direction");
            case "program/teleport/action/entity_teleport" ->
                    new ProgramGroupAction<>(original, List.of("entity", "block", "structure"), "destination", false);
            case "program/meltdowner/action/block_transfer", "program/meltdowner/action/entity_transfer" ->
                    new ProgramGroupAction<>(original, List.of("source_position"), "target_position", false);
            case "program/core/action/mental_mining", "program/core/action/mental_farming",
                 "program/core/action/mental_equip", "program/core/action/mental_build",
                 "program/core/action/mental_area_attack" -> collection(original, "entities");
            default -> original;
        };
    }

    private static ProgramNodeType<?> scalar(ProgramNodeType<?> original, String... targets) {
        return new ProgramGroupAction<>(original, List.of(targets), null, false);
    }

    private static ProgramNodeType<?> collection(ProgramNodeType<?> original, String target) {
        return new ProgramGroupAction<>(original, List.of(target), null, true);
    }

    private static <T> Dynamic<T> setMode(Dynamic<T> encoded, boolean enabled) {
        return encoded.set(MODE, encoded.createBoolean(enabled));
    }

    private static List<ProgramFactor> members(ProgramInputView inputs, String port, boolean allowScalar) {
        if (!allowScalar) return ((ProgramFactor.Collection) inputs.require(port, FACTOR_COLLECTION).value()).values();
        var value = inputs.requireCompatible(port, FACTOR);
        var factor = (ProgramFactor) ProgramValueTypes.bindFactor(value, FACTOR).value();
        return factor instanceof ProgramFactor.Collection(var members) ? members : List.of(factor);
    }

    private static boolean isAimedTarget(String port) {
        return port.equals("direction") || port.equals("target_position");
    }

    private static ProgramFactor vectorFactor(Vec3 vector) {
        return new ProgramFactor.Vector(new ProgramVector(vector.x, vector.y, vector.z));
    }

    private static ProgramValue<?> memberValue(ProgramVmContext context, ProgramPortDefinition port, ProgramFactor factor) {
        if (port.type().equals(FACTOR)) return new ProgramValue<>(FACTOR, factor);
        if (port.type().equals(FACTOR_COLLECTION)) {
            return new ProgramValue<>(FACTOR_COLLECTION, new ProgramFactor.Collection(List.of(factor)));
        }
        if (port.type().equals(VECTOR) && factor instanceof ProgramFactor.Vector(var vector)) {
            return new ProgramValue<>(VECTOR, vector);
        }
        if (port.type().equals(VECTOR) && factor instanceof ProgramFactor.Projection phase && phase.entity().isEmpty()) {
            var actor = (ServerPlayer) context.targetResolver().orElseThrow().caster();
            if (!ProgramProjection.resolve(context, phase).blockAvailable(actor, false))
                throw ProgramProjection.unavailable();
            return new ProgramValue<>(VECTOR, ProgramVector.addressed(phase.address()));
        }
        throw new ProgramActionFailure(ProgramVmDiagnostic.ACTION_INPUT_INVALID, port.name(), "group_member_type");
    }

    @Override
    public Codec<Configuration<C>> configurationCodec() {
        return Codec.PASSTHROUGH.flatXmap(
                encoded -> encoded.getMapValues().flatMap(ignored ->
                        encoded.get(MODE).result().map(Dynamic::asBoolean)
                                .orElseGet(() -> DataResult.success(nativeCollection))
                                .flatMap(enabled -> original.configurationCodec().parse(encoded.remove(MODE))
                                        .map(action -> new Configuration<>(action, enabled)))),
                config -> original.configurationCodec().encodeStart(JsonOps.INSTANCE, config.action())
                        .<Dynamic<?>>map(value -> new Dynamic<>(JsonOps.INSTANCE, value))
                        .map(encoded -> config.enabled() == nativeCollection ? encoded
                                : setMode(encoded, config.enabled())));
    }

    @Override
    public int schemaVersion() {
        return original.schemaVersion();
    }

    @Override
    public ProgramNodeRole role() {
        return original.role();
    }

    @Override
    public ProgramNodePurity purity() {
        return original.purity();
    }

    @Override
    public ProgramNodeScope scope() {
        return original.scope();
    }

    @Override
    public List<ProgramConfigurationPort> configurationPorts(Configuration<C> configuration) {
        return original.configurationPorts(configuration.action());
    }

    @Override
    public Configuration<C> resolveConfiguration(Configuration<C> configuration, ProgramInputView inputs) {
        return new Configuration<>(original.resolveConfiguration(configuration.action(), inputs), configuration.enabled());
    }

    @Override
    public ProgramNodeSchema schema(Configuration<C> configuration) {
        return groupSchema(original.schema(configuration.action()), configuration.enabled());
    }

    @Override
    public ProgramNodeSchema resolvedSchema(Configuration<C> configuration) {
        return groupSchema(original.resolvedSchema(configuration.action()), configuration.enabled());
    }

    private ProgramNodeSchema groupSchema(ProgramNodeSchema originalSchema, boolean enabled) {
        var target = target(originalSchema);
        if (target == null || enabled == nativeCollection && (!enabled || pairedPort == null)) {
            return originalSchema;
        }
        var ports = new ArrayList<ProgramPortDefinition>();
        for (var port : originalSchema.inputs()) {
            boolean matchesTarget = port.name().equals(target.name());
            if (enabled && "origin".equals(pairedPort) && (matchesTarget || port.name().equals(pairedPort))) {
                ports.add(new ProgramPortDefinition(port.name(), FACTOR, port.required(), port.maxConnections()));
            } else if (matchesTarget) {
                ports.add(ProgramPortDefinition.requiredInput(port.name(), enabled ? FACTOR_COLLECTION : FACTOR));
            } else if (enabled && port.name().equals(pairedPort)) {
                ports.add(ProgramPortDefinition.optionalInput(port.name(), port.type()));
                ports.add(ProgramPortDefinition.optionalInput(DESTINATIONS, FACTOR_COLLECTION));
            } else {
                ports.add(port);
            }
        }
        return new ProgramNodeSchema(ports, originalSchema.outputs());
    }

    private @Nullable ProgramPortDefinition target(ProgramNodeSchema schema) {
        for (var name : targetPorts) {
            var port = schema.input(name).orElse(null);
            if (port != null) return port;
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    public ProgramNodeExecutor<Configuration<C>> wrap(ProgramNodeExecutor<?> executor) {
        var typed = (ProgramNodeExecutor<C>) executor;
        return (context, configuration, inputs) -> execute(typed, context, configuration, inputs);
    }

    private ProgramNodeStep execute(ProgramNodeExecutor<C> executor, ProgramVmContext context,
                                    Configuration<C> configuration, ProgramInputView inputs) {
        var action = configuration.action();
        var schema = original.resolvedSchema(action);
        var target = target(schema);
        if (target == null || !configuration.enabled() && !nativeCollection
                || configuration.enabled() && nativeCollection && inputs.first(DESTINATIONS).isEmpty()) {
            return executor.execute(context, action, inputs);
        }
        var arguments = new HashMap<String, List<ProgramValue<?>>>();
        for (var port : schema.inputs()) arguments.put(port.name(), inputs.all(port.name()));
        if (!configuration.enabled()) {
            var value = (ProgramFactor) inputs.require(target.name(), FACTOR).value();
            arguments.put(target.name(), List.of(memberValue(context, target, value)));
            return executor.execute(context, action, new ProgramInputView(arguments));
        }

        boolean pairOrigins = "origin".equals(pairedPort);
        var pairedInput = pairOrigins ? "origin" : DESTINATIONS;
        var paired = pairedPort == null ? null : schema.input(pairedPort).orElseThrow();
        var members = members(inputs, target.name(), pairOrigins);
        var partners = paired != null && inputs.first(pairedInput).isPresent()
                ? members(inputs, pairedInput, pairOrigins) : null;
        if (pairOrigins && partners != null) {
            if (members.size() == 1) members = Collections.nCopies(partners.size(), members.getFirst());
            else if (partners.size() == 1) partners = Collections.nCopies(members.size(), partners.getFirst());
        }
        if (partners != null && members.size() != partners.size()) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.ACTION_INPUT_INVALID, pairedInput, "group_size_mismatch");
        }
        if (members.isEmpty()) return ProgramNodeStep.next("flow");
        if (paired != null && partners == null && paired.required() && inputs.first(paired.name()).isEmpty()) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.ACTION_INPUT_INVALID, paired.name(), "group_destination_missing");
        }

        var key = "group_action:" + context.nodeId();
        int index = (int) context.executorState(key).orElse(0);
        for (int count = 0; count < MEMBERS_PER_TICK; count++, index++) {
            ProgramNodeStep step;
            try {
                if (paired != null && partners != null) {
                    arguments.put(paired.name(), List.of(memberValue(context, paired, partners.get(index))));
                }
                bindTarget(context, target, members.get(index), arguments, inputs);
                step = executor.execute(context, action, new ProgramInputView(arguments));
            } catch (ProgramActionFailure failure) {
                var port = partners != null && Objects.equals(pairedPort, failure.port())
                        ? pairedInput : failure.port();
                throw new ProgramActionFailure(failure.diagnostic(), port,
                        "group[" + (index + 1) + "]: " + failure.detail());
            }
            if (step.directive() == ProgramNodeStep.Directive.RETRY) {
                context.setExecutorState(key, index);
                return step;
            }
            if (pairOrigins && step.directive() == ProgramNodeStep.Directive.YIELD && index + 1 < members.size()) {
                context.setExecutorState(key, index + 1);
                return ProgramNodeStep.retry(step.delayTicks());
            }
            if (step.directive() != ProgramNodeStep.Directive.CONTINUE || index + 1 == members.size()) {
                context.removeExecutorState(key);
                return step;
            }
        }
        context.setExecutorState(key, index);
        return ProgramNodeStep.retry(1);
    }

    private void bindTarget(ProgramVmContext context, ProgramPortDefinition port, ProgramFactor member,
                            Map<String, List<ProgramValue<?>>> arguments, ProgramInputView inputs) {
        if (original instanceof ProgramFactorCatalog.Adapter<?> adapted
                && adapted.source().getPath().equals("program/meltdowner/action/entity_transfer")) {
            arguments.put("entity", inputs.all("entity"));
            arguments.put("source_dimension", inputs.all("source_dimension"));
            if (member instanceof ProgramFactor.Projection phase && phase.entity().isPresent()) {
                var player = (ServerPlayer) context.targetResolver().orElseThrow().caster();
                var subject = ProgramProjection.resolve(context, phase).requireLiving(player);
                arguments.put("entity", List.of(new ProgramValue<>(FACTOR, phase)));
                arguments.put("source_dimension", List.of(new ProgramValue<>(TEXT, subject.level().dimension().identifier().toString())));
                member = vectorFactor(subject.position());
            }
        }
        if (original instanceof ProgramFactorCatalog.Adapter<?> adapted && member instanceof ProgramFactor.Entity entity) {
            var id = adapted.source().getPath();
            if (id.equals("program/meltdowner/action/entity_transfer")) {
                var target = (Entity) ProgramFactorNodes.BridgeKind.ENTITY.unpack(context, entity);
                arguments.put("entity", List.of(new ProgramValue<>(FACTOR, entity)));
                arguments.put("source_dimension", List.of(new ProgramValue<>(TEXT, target.level().dimension().identifier().toString())));
                member = vectorFactor(target.position());
            } else if (!id.equals("program/meltdowner/action/mining_beam") && isAimedTarget(port.name())) {
                var target = (LivingEntity) ProgramFactorNodes.BridgeKind.LIVING.unpack(context, entity);
                var aim = target.getBoundingBox().getCenter();
                if (port.name().equals("direction")) {
                    var source = arguments.getOrDefault("origin", List.of()).stream().findFirst().map(value -> {
                        var point = (ProgramVector) value.value();
                        return new Vec3(point.x(), point.y(), point.z());
                    }).orElseGet(() -> ((Entity) context.targetResolver()
                            .orElseThrow().caster()).getEyePosition());
                    aim = aim.subtract(source).normalize();
                }
                member = vectorFactor(aim);
            }
        }
        arguments.put(port.name(), List.of(memberValue(context, port, member)));
    }

    public record Configuration<C>(C action, boolean enabled) {
    }
}
