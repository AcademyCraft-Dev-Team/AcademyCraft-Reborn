package org.academy.internal.common.ability.program;

import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.*;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.academy.api.common.ability.program.ProgramValueTypes.FLOW;
import static org.academy.api.common.ability.program.ProgramValueTypes.TEXT;

public final class ProgramPackageNodes {
    public static final Identifier ARGUMENTS = id("query/package_arguments");
    public static final Identifier ROUTE = id("flow/package_route");
    public static final Identifier RETURN = id("flow/package_return");
    public static final Identifier CALL = id("action/package_call");
    public static final Identifier QUERY = id("query/package_call");
    private static final Signature EMPTY = new Signature(List.of(), List.of());
    private static final Call DEFAULT_CALL = new Call("package", EMPTY);
    private static final Codec<ProgramValueType> PORT_TYPE = Identifier.CODEC.xmap(ProgramValueType::new, ProgramValueType::id);
    private static final Codec<ProgramPackage.Port> PORT = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("name").forGetter(ProgramPackage.Port::name),
            PORT_TYPE.fieldOf("type").forGetter(ProgramPackage.Port::type),
            Codec.BOOL.fieldOf("required").forGetter(ProgramPackage.Port::required)
    ).apply(instance, ProgramPackage.Port::new));
    private static final Codec<List<ProgramPackage.Port>> PORTS = PORT.listOf(0, ProgramPackage.MAX_PORTS);
    private static final Codec<Signature> SIGNATURE = RecordCodecBuilder.create(instance -> instance.group(
            PORTS.fieldOf("inputs").forGetter(Signature::inputs),
            PORTS.fieldOf("outputs").forGetter(Signature::outputs)
    ).apply(instance, Signature::new));
    private static final Codec<String> NAME = Codec.STRING.validate(name -> {
        try {
            new ProgramFactor.PackageReference(name);
            return DataResult.success(name);
        } catch (IllegalArgumentException error) {
            return DataResult.error(error::getMessage);
        }
    });
    public static final Codec<Call> CALL_CODEC = RecordCodecBuilder.create(instance -> instance.group(
            NAME.fieldOf("name").forGetter(Call::name),
            SIGNATURE.fieldOf("signature").forGetter(Call::signature)
    ).apply(instance, Call::new));

    private ProgramPackageNodes() {
    }

    public static boolean isCall(Identifier type) {
        return CALL.equals(type) || QUERY.equals(type);
    }

    public static boolean isBoundary(Identifier type) {
        return ARGUMENTS.equals(type) || RETURN.equals(type) || ROUTE.equals(type);
    }

    public static void registerTypes(Map<Identifier, ProgramNodeType<?>> types) {
        types.put(ARGUMENTS, new Type<>(SIGNATURE, ProgramNodeRole.QUERY, ProgramNodePurity.WORLD_QUERY,
                signature -> new ProgramNodeSchema(List.of(), dataOutputs(signature.inputs()))));
        types.put(ROUTE, new Type<>(SIGNATURE, ProgramNodeRole.CONTROL, ProgramNodePurity.STATE,
                signature -> new ProgramNodeSchema(flowInputs(List.of()), flowOutputs(signature.inputs()))));
        types.put(RETURN, new Type<>(SIGNATURE, ProgramNodeRole.CONTROL, ProgramNodePurity.STATE,
                signature -> new ProgramNodeSchema(inputs(signature.outputs(), true, false), List.of())));
        types.put(CALL, new Type<>(CALL_CODEC, ProgramNodeRole.ACTION, ProgramNodePurity.ACTION,
                config -> new ProgramNodeSchema(inputs(config.signature().inputs(), true, true),
                        outputs(config.signature().outputs()))));
        types.put(QUERY, new Type<>(CALL_CODEC, ProgramNodeRole.QUERY, ProgramNodePurity.WORLD_QUERY,
                config -> new ProgramNodeSchema(inputs(config.signature().inputs(), false, true),
                        dataOutputs(config.signature().outputs()))));
    }

    static void registerExecutors(Map<Identifier, ProgramNodeExecutor<?>> executors) {
        executors.put(ARGUMENTS, (context, config, inputs) -> ProgramNodeStep.data(context.packageArguments()));
        executors.put(ROUTE, (context, config, inputs) -> {
            var inlet = context.packageInlet();
            if (inlet.equals("flow")) {
                inlet = ((Signature) config).inputs().stream()
                        .filter(port -> port.type().equals(FLOW)).map(ProgramPackage.Port::name)
                        .findFirst().orElse(inlet);
            }
            return ProgramNodeStep.next(inlet);
        });
        executors.put(RETURN, (context, config, inputs) -> {
            var signature = (Signature) config;
            var result = new LinkedHashMap<String, ProgramValue<?>>();
            for (var port : signature.outputs()) {
                if (port.type().equals(FLOW)) continue;
                inputs.first(port.name()).ifPresent(value -> result.put(port.name(), value));
            }
            context.returnPackage(result);
            return ProgramNodeStep.stop();
        });
        executors.put(CALL, (context, config, inputs) -> context.invokePackage((Call) config, inputs, false));
        executors.put(QUERY, (context, config, inputs) -> context.invokePackage((Call) config, inputs, true));
    }

    public static JsonObject defaultConfig(Identifier id) {
        if (isCall(id)) return callConfig(DEFAULT_CALL);
        if (isBoundary(id)) return signatureConfig(EMPTY);
        return new JsonObject();
    }

    public static JsonObject signatureConfig(Signature signature) {
        return SIGNATURE.encodeStart(JsonOps.INSTANCE, signature).getOrThrow().getAsJsonObject();
    }

    public static JsonObject callConfig(Call call) {
        return CALL_CODEC.encodeStart(JsonOps.INSTANCE, call).getOrThrow().getAsJsonObject();
    }

    public static @Nullable Call decodeCall(ProgramGraph.Node node) {
        if (!isCall(node.type())) return null;
        try {
            return CALL_CODEC.parse(JsonOps.INSTANCE, node.configuration()).result().orElse(null);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static List<ProgramPortDefinition> inputs(List<ProgramPackage.Port> ports, boolean flow, boolean selector) {
        var result = new ArrayList<ProgramPortDefinition>();
        if (flow) result.addAll(flowInputs(ports));
        if (selector) result.add(ProgramPortDefinition.optionalInput("package_name", TEXT));
        for (var port : ports)
            if (!port.type().equals(FLOW)) {
                result.add(new ProgramPortDefinition(port.name(), port.type(), port.required(), 1));
            }
        return result;
    }

    private static List<ProgramPortDefinition> outputs(List<ProgramPackage.Port> ports) {
        var result = new ArrayList<>(dataOutputs(ports));
        result.addAll(0, flowOutputs(ports));
        return result;
    }

    private static List<ProgramPortDefinition> dataOutputs(List<ProgramPackage.Port> ports) {
        return ports.stream().filter(port -> !port.type().equals(FLOW))
                .map(port -> ProgramPortDefinition.output(port.name(), port.type())).toList();
    }

    private static List<ProgramPortDefinition> flowInputs(List<ProgramPackage.Port> ports) {
        var named = ports.stream().filter(port -> port.type().equals(FLOW)).toList();
        if (named.isEmpty()) return List.of(new ProgramPortDefinition("flow", FLOW, true, Integer.MAX_VALUE));
        return named.stream().map(port -> new ProgramPortDefinition(port.name(), FLOW, false, Integer.MAX_VALUE)).toList();
    }

    private static List<ProgramPortDefinition> flowOutputs(List<ProgramPackage.Port> ports) {
        var named = ports.stream().filter(port -> port.type().equals(FLOW)).toList();
        if (named.isEmpty()) return List.of(new ProgramPortDefinition("flow", FLOW, false, 1));
        return named.stream().map(port -> new ProgramPortDefinition(port.name(), FLOW, false, 1)).toList();
    }

    private static Identifier id(String suffix) {
        return AcademyCraft.academy("program/core/" + suffix);
    }

    public record Signature(List<ProgramPackage.Port> inputs, List<ProgramPackage.Port> outputs) {
        public Signature {
            inputs = checkedPorts(inputs);
            outputs = checkedPorts(outputs);
        }

        public static Signature of(ProgramPackage item) {
            return new Signature(item.inputs(), item.outputs());
        }

        private static List<ProgramPackage.Port> checkedPorts(List<ProgramPackage.Port> ports) {
            if (ports.size() > ProgramPackage.MAX_PORTS || ports.stream().anyMatch(port -> port.name().equals("flow"))
                    || ports.stream().map(ProgramPackage.Port::name).distinct().count() != ports.size()) {
                throw new IllegalArgumentException("Invalid package signature");
            }
            return List.copyOf(ports);
        }
    }

    public record Call(String name, Signature signature) {
        public Call {
            new ProgramFactor.PackageReference(name);
        }
    }

    private record Type<C>(Codec<C> configurationCodec, ProgramNodeRole role, ProgramNodePurity purity,
                           Function<C, ProgramNodeSchema> schemas) implements ProgramNodeType<C> {
        @Override
        public int schemaVersion() {
            return 1;
        }

        @Override
        public ProgramNodeSchema schema(C configuration) {
            return schemas.apply(configuration);
        }

        @Override
        public ProgramNodeScope scope() {
            return ProgramNodeScope.COMMON;
        }

        @Override
        public List<ProgramConfigurationPort> configurationPorts(C configuration) {
            return List.of();
        }
    }
}
