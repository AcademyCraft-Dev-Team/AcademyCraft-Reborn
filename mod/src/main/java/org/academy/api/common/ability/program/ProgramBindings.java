package org.academy.api.common.ability.program;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Properties;

public final class ProgramBindings {
    private static final Properties BINDINGS = load();
    public static final String CONTROL = BINDINGS.getProperty("category.control", "precision");
    public static final String CONSTRUCTION = BINDINGS.getProperty("category.construction", "construction");

    private ProgramBindings() {
    }

    private static Properties load() {
        var result = new Properties();
        try {
            var sources = ProgramBindings.class.getClassLoader().getResources("META-INF/academy/program-bindings.properties");
            while (sources.hasMoreElements()) {
                try (var stream = sources.nextElement().openStream()) {
                    var extension = new Properties();
                    extension.load(stream);
                    extension.forEach((key, value) -> {
                        if (result.putIfAbsent(key, value) != null) {
                            throw new IllegalStateException("Duplicate program binding: " + key);
                        }
                    });
                }
            }
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return result;
    }

    public static boolean has(String node) {
        return BINDINGS.containsKey("node." + node);
    }

    public static String node(String name) {
        return BINDINGS.getProperty("node." + name, "core/disabled/" + name);
    }

    public static String path(String name) {
        return "program/" + node(name);
    }

    public static String core(String name) {
        return node(name).substring("core/".length());
    }

    public static int accent(String category, int fallback) {
        var color = BINDINGS.getProperty("accent." + category);
        return color == null ? fallback : Integer.parseUnsignedInt(color, 16);
    }

    public static String formPrefix() {
        return BINDINGS.getProperty("form.translation", "screen.academy.program.form.");
    }

    public static String translation(String name) {
        if (name.startsWith("construction_")) return CONSTRUCTION + name.substring("construction".length());
        if (name.startsWith("control_")) return CONTROL + name.substring("control".length());
        return name;
    }
}
