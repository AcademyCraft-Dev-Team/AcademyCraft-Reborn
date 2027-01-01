package org.academy.hack.coremod.transform;

import org.academy.hack.coremod.transform.ExternalVitalFlowIndex.Key;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

import java.util.*;

import static org.objectweb.asm.Opcodes.GETSTATIC;
import static org.objectweb.asm.Opcodes.H_INVOKESTATIC;

final class ExternalVitalHudIndex {
    private static final String IDENTIFIER = "Lnet/minecraft/resources/Identifier;";
    private static final String LEVEL = "(Lnet/minecraft/client/multiplayer/ClientLevel;";
    private static final String VECTOR = "Lnet/minecraft/world/phys/Vec3;";
    private static final List<String> AXES = List.of("x", "y", "z");
    private static final int LIMIT = 4096;
    private final Map<Key, Set<Route>> writers = new HashMap<>();
    private final Map<Channel, List<Binding>> bindings = new HashMap<>();
    private final Map<Key, List<String>> components = new HashMap<>();
    private final Set<Key> registered = new HashSet<>();
    private final Set<Key> shared = new HashSet<>();
    private Map<Key, Amount> handlers = Map.of();
    private int count;

    static boolean candidate(String constants) {
        return constants.contains(LEVEL) && (constants.contains("java/util/function/BiConsumer") || constants.contains(VECTOR))
                || constants.contains(IDENTIFIER) && constants.contains(VECTOR) && constants.contains("java/lang/Record");
    }

    private static Key key(FieldInsnNode field) {
        return new Key(field.owner, field.name, field.desc);
    }

    void bind(Key writer, FieldInsnNode field, MethodInsnNode ctor, int argument, int axis) {
        if (!field.desc.equals(IDENTIFIER) || ++count > LIMIT) return;
        var channel = new Channel(key(field), ctor.owner);
        writers.computeIfAbsent(writer, ignored -> new HashSet<>()).add(new Route(channel, new Key(ctor), argument, AXES.get(axis)));
    }

    void inspect(ClassNode owner) {
        if (owner.recordComponents != null && ++count <= LIMIT) {
            var types = owner.recordComponents.stream().map(c -> Type.getType(c.descriptor)).toArray(Type[]::new);
            var ctor = new Key(owner.name, "<init>", Type.getMethodDescriptor(Type.VOID_TYPE, types));
            components.put(ctor, owner.recordComponents.stream().map(c -> c.name).toList());
        }
        for (var method : owner.methods) {
            for (var node : method.instructions) {
                if (count > LIMIT) return;
                if (!(node instanceof InvokeDynamicInsnNode factory) || !factory.desc.equals("()Ljava/util/function/BiConsumer;")
                        || !factory.bsm.getOwner().equals("java/lang/invoke/LambdaMetafactory") || factory.bsmArgs.length < 2
                        || !(factory.bsmArgs[1] instanceof Handle handle) || handle.getTag() != H_INVOKESTATIC
                        || !handle.getDesc().startsWith(LEVEL) || !handle.getDesc().endsWith(")V")
                        || !(node.getPrevious() instanceof FieldInsnNode field) || field.getOpcode() != GETSTATIC
                        || !field.desc.equals(IDENTIFIER) || !(node.getNext() instanceof MethodInsnNode put)
                        || !put.owner.equals("java/util/Map") || !put.name.equals("put")) continue;
                var types = Type.getArgumentTypes(handle.getDesc());
                if (types.length != 2 || types[1].getSort() != Type.OBJECT) continue;
                var channel = new Channel(key(field), types[1].getInternalName());
                var handler = new Key(handle.getOwner(), handle.getName(), handle.getDesc());
                if (!registered.add(handler)) shared.add(handler);
                bindings.computeIfAbsent(channel, ignored -> new ArrayList<>()).add(new Binding(owner.name, handler));
                count++;
            }
        }
    }

    Set<String> finish(Set<Key> verified, Set<String> ambiguous) {
        var selected = new HashMap<Key, Amount>();
        var classes = new HashSet<String>();
        if (count <= LIMIT) for (var writer : verified) {
            var routes = writers.getOrDefault(writer, Set.of());
            if (routes.size() != 1) continue;
            var route = routes.iterator().next();
            var channel = route.channel;
            var names = components.get(route.constructor);
            if (names == null || ambiguous.contains(channel.payload)) continue;
            var registrations = bindings.getOrDefault(channel, List.of());
            if (registrations.size() != 1 || ambiguous.contains(channel.field.owner())) continue;
            var binding = registrations.getFirst();
            if (shared.contains(binding.handler) || ambiguous.contains(binding.registry) || ambiguous.contains(binding.handler.owner()))
                continue;
            var amount = new Amount(names.get(route.argument), route.axis);
            if (!amount.equals(selected.computeIfAbsent(binding.handler, ignored -> amount)))
                shared.add(binding.handler);
        }
        selected.keySet().removeAll(shared);
        for (var handler : selected.keySet()) {
            classes.add(handler.owner());
        }
        handlers = Map.copyOf(selected);
        writers.clear();
        bindings.clear();
        components.clear();
        registered.clear();
        shared.clear();
        return classes;
    }

    int size() {
        return handlers.size();
    }

    Optional<Amount> amount(String owner, MethodNode method) {
        return Optional.ofNullable(handlers.get(new Key(owner, method.name, method.desc)));
    }

    private record Channel(Key field, String payload) {
    }

    private record Route(Channel channel, Key constructor, int argument, String axis) {
    }

    private record Binding(String registry, Key handler) {
    }

    record Amount(String getter, String axis) {
    }
}
