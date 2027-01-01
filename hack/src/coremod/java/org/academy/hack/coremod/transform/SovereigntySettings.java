package org.academy.hack.coremod.transform;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.neoforged.fml.loading.FMLLoader;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

record SovereigntySettings(Set<String> methods, Set<String> trusted) {
    private static final String TYPE = "\\[*(?:[BCDFIJSZ]|L[\\w$/]+;)";
    private static final Pattern SITE = Pattern.compile("net/(?:minecraft|neoforged)/[\\w$/]+\\.[\\w$]+\\((?:" + TYPE + ")*\\)(?:V|" + TYPE + ")");
    private static final Set<String> TRUSTED = Set.of("net.minecraft", "net.neoforged", "org.academy", "com.mojang");

    static SovereigntySettings load(Path file) {
        var defaults = defaults();
        if (!Files.isRegularFile(file)) return defaults;
        try (var reader = Files.newBufferedReader(file)) {
            var root = JsonParser.parseReader(reader).getAsJsonObject();
            if (!root.has("sovereignty")) return defaults;
            var section = root.getAsJsonObject("sovereignty");
            var methods = strings(section, "protectedMethods", defaults.methods);
            if (!methods.stream().allMatch(site -> SITE.matcher(site).matches()))
                throw new IllegalArgumentException("method descriptor");
            return new SovereigntySettings(methods, strings(section, "trustedNamespaces", TRUSTED));
        } catch (RuntimeException | IOException | LinkageError badConfig) {
            LoggerFactory.getLogger(SovereigntySettings.class).warn("Using control sovereignty defaults for {}", file, badConfig);
            return defaults;
        }
    }

    private static Set<String> strings(JsonObject section, String key, Set<String> fallback) {
        if (!section.has(key)) return fallback;
        var result = new HashSet<String>();
        for (var value : section.getAsJsonArray(key)) {
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString() || value.getAsString().isBlank())
                throw new IllegalArgumentException(key);
            result.add(value.getAsString().trim());
        }
        return Set.copyOf(result);
    }

    static SovereigntySettings defaults() {
        try (var stream = SovereigntySettings.class.getResourceAsStream("/academy-hack-sovereignty.methods")) {
            if (stream == null) throw new IOException("Missing method table");
            var reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
            return new SovereigntySettings(Set.copyOf(reader.lines().toList()), TRUSTED);
        } catch (IOException failure) {
            LoggerFactory.getLogger(SovereigntySettings.class).warn("Control sovereignty table unavailable", failure);
            return new SovereigntySettings(Set.of(), TRUSTED);
        }
    }

    boolean trusts(String owner) {
        var name = owner.replace('/', '.');
        for (var prefix : trusted) {
            if (name.equals(prefix) || name.startsWith(prefix + ".")) return true;
            if (prefix.indexOf('.') >= 0) continue;
            try {
                var mod = FMLLoader.getCurrent().getLoadingModList().getModFileById(prefix);
                if (mod != null && mod.getFile().getContents().containsFile(name.replace('.', '/') + ".class"))
                    return true;
            } catch (RuntimeException | LinkageError unavailable) {
                LoggerFactory.getLogger(SovereigntySettings.class).debug("Cannot resolve mod id {}", prefix);
            }
        }
        return false;
    }
}
