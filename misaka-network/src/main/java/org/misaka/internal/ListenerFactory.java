package org.misaka.internal;

import org.jspecify.annotations.Nullable;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.listener.PacketHandler;
import org.misaka.api.common.network.packet.Clientbound;
import org.misaka.api.common.network.packet.ClientboundRequest;
import org.misaka.api.common.network.packet.Serverbound;
import org.misaka.api.common.network.packet.ServerboundRequest;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

public final class ListenerFactory {
    private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();
    private static final MethodType SIGNATURE = MethodType.methodType(void.class, Object.class, Object.class);
    private static final MethodType TARGET = SIGNATURE.insertParameterTypes(0, Object.class);
    private static final ClassValue<Cache> CACHE = new ClassValue<>() {
        @Override
        protected Cache computeValue(Class<?> type) {
            var statics = new ArrayList<Method>();
            var instances = new ArrayList<Method>();
            for (var method : type.getDeclaredMethods()) {
                if (method.isBridge() || method.isSynthetic() || !method.isAnnotationPresent(SubscribePacket.class)) continue;
                (Modifier.isStatic(method.getModifiers()) ? statics : instances).add(method);
            }
            if (statics.isEmpty() && instances.isEmpty()) return Cache.EMPTY;
            return new Cache(Group.of(statics), Group.of(instances));
        }
    };

    private ListenerFactory() {}

    public record Binding(Class<?> type, @Nullable Class<?> context, PacketHandler handler) {}

    private record Cache(Group statics, Group instances) {
        static final Cache EMPTY = new Cache(Group.EMPTY, Group.EMPTY);
    }

    public static List<Binding> packetHandlers(Class<?> type, @Nullable Object instance, Class<?> direction, Class<?> context) {
        if (instance != null && !type.isInstance(instance)) {
            throw new IllegalArgumentException("Expected receiver of type " + type.getName() + ", got " + instance.getClass().getName());
        }
        var cache = CACHE.get(type);
        var group = instance == null ? cache.statics() : cache.instances();
        if (group == Group.EMPTY) return List.of();
        return group.bind(instance, direction, context);
    }

    private static final class Group {
        static final Group EMPTY = new Group(List.of());
        private final List<Method> methods;
        private @Nullable List<Binding> shared;
        private @Nullable Template[] templates;

        private Group(List<Method> methods) {
            this.methods = methods;
        }

        static Group of(List<Method> methods) {
            return methods.isEmpty() ? EMPTY : new Group(List.copyOf(methods));
        }

        synchronized List<Binding> bind(@Nullable Object instance, Class<?> direction, Class<?> context) {
            List<Binding> bindings;
            if (instance == null) {
                if (shared == null) shared = bindAll(linkAll(), null);
                bindings = shared;
            } else {
                if (templates == null) templates = linkAll();
                bindings = bindAll(templates, instance);
            }
            for (int i = 0; i < bindings.size(); i++) {
                var binding = bindings.get(i);
                if (!direction.isAssignableFrom(binding.type())) {
                    throw invalid(methods.get(i), "expected " + direction.getName() + " packet");
                }
                if (binding.context() != null && binding.context() != context) {
                    throw invalid(methods.get(i), "expected context " + context.getName());
                }
            }
            return bindings;
        }

        private Template[] linkAll() {
            var linked = new Template[methods.size()];
            for (int i = 0; i < linked.length; i++) linked[i] = link(methods.get(i));
            return linked;
        }

        private static List<Binding> bindAll(Template[] templates, @Nullable Object instance) {
            if (templates.length == 1) return List.of(templates[0].bind(instance));
            var result = new ArrayList<Binding>(templates.length);
            for (var template : templates) result.add(template.bind(instance));
            return List.copyOf(result);
        }
    }

    private record Template(Class<?> packet, @Nullable Class<?> context, MethodHandle target) {
        Binding bind(@Nullable Object instance) {
            var handle = target;
            if (instance == null) {
                return new Binding(packet, context, (value, received) -> {
                    handle.invokeExact(value, received);
                });
            }
            return new Binding(packet, context, (value, received) -> {
                handle.invokeExact(instance, value, received);
            });
        }
    }

    private static Template link(Method method) {
        var flags = method.getModifiers();
        if (!Modifier.isPublic(flags) || Modifier.isAbstract(flags)) throw invalid(method, "method must be public and concrete");
        if (method.getReturnType() != void.class) throw invalid(method, "expected void return type");
        var parameters = method.getParameterTypes();
        if (parameters.length != 1 && parameters.length != 2) throw invalid(method, "expected a packet and optional receive context");
        var packet = parameters[0];
        if (Clientbound.class.isAssignableFrom(packet) == Serverbound.class.isAssignableFrom(packet)
                || ClientboundRequest.class.isAssignableFrom(packet) || ServerboundRequest.class.isAssignableFrom(packet)
                || Modifier.isAbstract(packet.getModifiers())) {
            throw invalid(method, "expected a concrete Clientbound or Serverbound message");
        }
        try {
            checkAccess(method, method.getDeclaringClass());
            for (var parameter : parameters) checkAccess(method, parameter);
            var target = LOOKUP.unreflect(method);
            if (parameters.length == 1) target = MethodHandles.dropArguments(target, target.type().parameterCount(), Object.class);
            return new Template(packet, parameters.length == 2 ? parameters[1] : null,
                    target.asType(Modifier.isStatic(flags) ? SIGNATURE : TARGET));
        } catch (IllegalAccessException e) {
            throw new IllegalArgumentException("Inaccessible @SubscribePacket method " + method, e);
        }
    }

    private static void checkAccess(Method method, Class<?> type) throws IllegalAccessException {
        if (type.isPrimitive() || !Modifier.isPublic(type.getModifiers())) {
            throw invalid(method, "expected a public reference type, got " + type.getName());
        }
        LOOKUP.accessClass(type);
    }

    private static IllegalArgumentException invalid(Method method, String reason) {
        return new IllegalArgumentException("Invalid @SubscribePacket method " + method + " - " + reason);
    }
}
