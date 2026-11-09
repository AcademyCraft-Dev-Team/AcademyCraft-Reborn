package org.academy.internal.common.structure.sable;

import org.academy.internal.common.structure.sable.reflect.SableReflection;
import org.academy.internal.common.structure.sable.reflect.SableType;
import org.academy.internal.common.structure.sable.reflect.SableView;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SableReflectionSideSafetyTest {
    @SableType("org.academy.internal.common.structure.sable.SableReflectionSideSafetyTest$Backend")
    public interface View extends SableView {
        static View lookup(int value) { return SableReflection.callStatic(View.class, "lookup", new Class<?>[]{int.class}, value); }
        int value();
        int inheritedValue();
        int defaultValue();
        int privateValue();
        void persist() throws IOException;
    }

    public static class ClientOnly { }

    public interface BackendDefaults {
        default int defaultValue() { return 23; }
    }

    public static class BackendBase {
        public int inheritedValue() { return 17; }
        private int privateValue() { return 29; }
    }

    public static class Backend extends BackendBase implements BackendDefaults {
        private final int value;
        public Backend(int value) { this.value = value; }
        public static Backend lookup(int value) { return new Backend(value); }
        public static Backend lookup(ClientOnly client) { throw new AssertionError("Client overload invoked"); }
        public ClientOnly clientOnly() { throw new AssertionError("Client method invoked"); }
        public int value() { return value; }
        private void persist() throws IOException { throw new IOException("durable write failed"); }
    }

    @Test void linksOnlyRequestedDescriptorsWhenClientSignaturesAreUnavailable() throws Exception {
        var loader = new ServerOnlyLoader();
        var backend = loader.loadClass(Backend.class.getName());
        // Reproduce the dedicated-server failure with an otherwise loadable backend class.
        assertThrows(NoClassDefFoundError.class, () -> backend.getMethod("lookup", int.class));
        assertFalse(loader.clientLoads.isEmpty());
        loader.clientLoads.clear();

        var view = loader.loadClass(View.class.getName());
        var lookup = view.getMethod("lookup", int.class);
        for (int value : new int[]{37, 41}) {
            var wrapped = lookup.invoke(null, value);
            assertEquals(value, view.getMethod("value").invoke(wrapped));
            assertEquals(17, view.getMethod("inheritedValue").invoke(wrapped));
            assertEquals(23, view.getMethod("defaultValue").invoke(wrapped));
            assertEquals(29, view.getMethod("privateValue").invoke(wrapped));
            var failure = assertThrows(InvocationTargetException.class, () -> view.getMethod("persist").invoke(wrapped));
            assertInstanceOf(IOException.class, failure.getCause());
            assertEquals("durable write failed", failure.getCause().getMessage());
        }
        assertTrue(loader.clientLoads.isEmpty(), "Unrelated client signatures were resolved: " + loader.clientLoads);
    }

    @Test void commonContainerViewsCanBeInspectedAndProxiedWithoutClientClasses() throws Exception {
        var loader = new ServerOnlyLoader();
        var prefix = SableReflection.class.getPackageName() + ".api.api.sublevel.";
        var common = loader.loadClass(prefix + "SubLevelContainer");
        var server = loader.loadClass(prefix + "ServerSubLevelContainer");
        assertTrue(common.getMethods().length > 0);
        assertTrue(server.getMethods().length > 0);
        assertNotNull(Proxy.newProxyInstance(loader, new Class<?>[]{server}, (proxy, method, args) -> null));
        assertTrue(loader.clientLoads.isEmpty(), "Common view loaded client classes: " + loader.clientLoads);
    }

    private static final class ServerOnlyLoader extends ClassLoader {
        private final List<String> clientLoads = new ArrayList<>();

        ServerOnlyLoader() { super(SableReflectionSideSafetyTest.class.getClassLoader()); }

        @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                if (name.equals(ClientOnly.class.getName()) || name.startsWith("net.minecraft.client.")) {
                    clientLoads.add(name);
                    throw new ClassNotFoundException("Client classes are absent on this server: " + name);
                }
                if (!name.startsWith(SableReflection.class.getPackageName() + ".")
                        && !name.startsWith(SableReflectionSideSafetyTest.class.getName() + "$")) {
                    return super.loadClass(name, resolve);
                }
                var type = findLoadedClass(name);
                if (type == null) {
                    try (var input = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                        if (input == null) throw new ClassNotFoundException(name);
                        var bytes = input.readAllBytes();
                        type = defineClass(name, bytes, 0, bytes.length);
                    } catch (IOException failure) { throw new ClassNotFoundException(name, failure); }
                }
                if (resolve) resolveClass(type);
                return type;
            }
        }
    }
}
