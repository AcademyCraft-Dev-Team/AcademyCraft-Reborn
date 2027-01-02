package org.academy.nativebridge;

import org.jspecify.annotations.Nullable;

import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;

public final class NativePlatform {
    private NativePlatform() {
    }

    public static String currentPlatform() {
        return detectPlatform(System::getProperty);
    }

    public static String detectPlatform(Function<String, @Nullable String> properties) {
        Objects.requireNonNull(properties, "properties");
        var override = present(properties.apply("academy.nativePhysics.platform"));
        if (override != null) {
            mapLibraryName("academy_physics", override);
            return override;
        }
        var architecture = property(properties, "os.arch");
        var bits = switch (architecture) {
            case "amd64", "x86_64", "x64" -> "x86_64";
            case "aarch64", "arm64", "arm64-v8a" -> "aarch64";
            default -> throw new IllegalStateException("Unsupported native architecture: " + architecture);
        };
        var system = property(properties, "os.name");
        var vm = property(properties, "java.vm.name");
        if (system.startsWith("windows")) return "windows-" + bits;
        if (system.startsWith("android") || property(properties, "java.vendor").contains("android")
                || property(properties, "java.runtime.name").contains("android")
                || vm.contains("dalvik") || vm.contains("android") || vm.equals("art")) return "android-" + bits;
        if (system.startsWith("linux")) return "linux-" + bits;
        if (system.startsWith("mac") || system.startsWith("darwin")) return "macos-" + bits;
        throw new IllegalStateException("Unsupported native operating system: " + system);
    }

    public static String mapLibraryName(String baseName, String platform) {
        Objects.requireNonNull(baseName, "baseName");
        Objects.requireNonNull(platform, "platform");
        var separator = platform.indexOf('-');
        if (separator <= 0 || separator == platform.length() - 1) {
            throw new IllegalArgumentException("Unsupported native platform: " + platform);
        }
        var family = platform.substring(0, separator);
        var cpu = platform.substring(separator + 1);
        if (!cpu.equals("x86_64") && !cpu.equals("aarch64")) {
            throw new IllegalArgumentException("Unsupported native platform: " + platform);
        }
        return switch (family) {
            case "windows" -> baseName + ".dll";
            case "macos" -> "lib" + baseName + ".dylib";
            case "linux", "android" -> "lib" + baseName + ".so";
            default -> throw new IllegalArgumentException("Unsupported native platform: " + platform);
        };
    }

    private static String property(Function<String, @Nullable String> properties, String name) {
        return Objects.requireNonNullElse(properties.apply(name), "").trim().toLowerCase(Locale.ROOT);
    }

    private static @Nullable String present(@Nullable String value) {
        return value == null || value.isBlank() ? null : value.trim().toLowerCase(Locale.ROOT);
    }
}
