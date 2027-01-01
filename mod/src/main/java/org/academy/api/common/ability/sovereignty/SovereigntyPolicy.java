package org.academy.api.common.ability.sovereignty;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import net.neoforged.fml.loading.FMLLoader;
import org.academy.api.common.gson.TypeHandler;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

public final class SovereigntyPolicy {
    public static final String KEY = "sovereignty";
    private static final List<String> METHODS = methods();
    private static final List<String> TRUSTED = List.of("net.minecraft", "net.neoforged", "com.mojang", "org.academy");
    public boolean enabled = true;
    public boolean serverRecheck = true;
    public boolean velocityGuard = true;
    public boolean inputGuard = true;
    public boolean actionReplay = true;
    public List<String> protectedMethods = METHODS;
    public List<String> trustedNamespaces = TRUSTED;

    private static List<String> methods() {
        try (var stream = SovereigntyPolicy.class.getResourceAsStream("/academy-sovereignty.methods")) {
            if (stream == null) return List.of();
            return new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).lines().toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    int mask() {
        return enabled ? 1 | (inputGuard ? 2 : 0) | (actionReplay ? 4 : 0)
                | (velocityGuard ? 8 : 0) | (serverRecheck ? 16 : 0) : 0;
    }

    public boolean trusted(String owner) {
        var name = owner.replace('/', '.');
        for (var prefix : trustedNamespaces) {
            if (name.startsWith(prefix + ".") || name.equals(prefix)) return true;
            if (prefix.indexOf('.') < 0) {
                try {
                    var mod = FMLLoader.getCurrent().getLoadingModList().getModFileById(prefix);
                    if (mod != null && mod.getFile().getContents().containsFile(name.replace('.', '/') + ".class"))
                        return true;
                } catch (RuntimeException | LinkageError unavailable) {
                    ControlSovereignty.warn("trusted namespace", unavailable);
                }
            }
        }
        return false;
    }

    public static final class Action implements TypeHandler<SovereigntyPolicy> {
        @Override
        public SovereigntyPolicy getDefault() {
            return new SovereigntyPolicy();
        }

        @Override
        public Class<SovereigntyPolicy> getTypeClass() {
            return SovereigntyPolicy.class;
        }

        @Override
        public TypeAdapter<SovereigntyPolicy> getAdapter(Gson gson) {
            var delegate = gson.getAdapter(SovereigntyPolicy.class);
            return new TypeAdapter<>() {
                @Override
                public void write(JsonWriter out, SovereigntyPolicy value) throws IOException {
                    delegate.write(out, value);
                }

                @Override
                public SovereigntyPolicy read(JsonReader in) {
                    try {
                        var policy = delegate.fromJsonTree(JsonParser.parseReader(in));
                        policy.protectedMethods = List.copyOf(policy.protectedMethods);
                        policy.trustedNamespaces = List.copyOf(policy.trustedNamespaces);
                        return policy;
                    } catch (RuntimeException invalid) {
                        ControlSovereignty.warn("configuration", invalid);
                        return getDefault();
                    }
                }
            };
        }
    }
}
