package org.academy.nativebridge.msdf;

import org.academy.nativebridge.NativePlatform;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;

final class MsdfNativeLibrary {
    private static final String FORMAT = "academy-native-msdfgen-v1";
    private static final String MANIFEST_NAME = "academy_msdfgen.properties";
    private static final String RESOURCE_ROOT = "/academy/msdfgen/";
    private static final int MAX_MANIFEST_BYTES = 16_384;
    private static final int MAX_LIBRARY_BYTES = 64 * 1024 * 1024;
    private static final Set<String> FIELDS = Set.of("format", "platform", "library", "sha256");

    private MsdfNativeLibrary() {}

    static synchronized void load() {
        try {
            var platform = NativePlatform.currentPlatform();
            var libraryName = NativePlatform.mapLibraryName("academy_msdfgen", platform);
            var root = RESOURCE_ROOT + platform + "/";
            var manifestBytes = readResource(root + MANIFEST_NAME, MAX_MANIFEST_BYTES);
            var manifest = parseManifest(manifestBytes);
            if (!FORMAT.equals(manifest.get("format"))
                    || !platform.equals(manifest.get("platform"))
                    || !libraryName.equals(manifest.get("library"))) {
                throw new IOException("Invalid native msdfgen manifest");
            }
            var expected = manifest.get("sha256");
            if (expected == null || !expected.matches("[0-9a-fA-F]{64}")) {
                throw new IOException("Native msdfgen manifest requires a SHA-256 digest");
            }
            var bytes = readResource(root + libraryName, MAX_LIBRARY_BYTES);
            var actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            if (!actual.equalsIgnoreCase(expected)) {
                throw new IOException("Native msdfgen artifact SHA-256 mismatch");
            }
            var directory = Files.createTempDirectory("academy-native-msdfgen-");
            var library = directory.resolve(libraryName);
            directory.toFile().deleteOnExit();
            library.toFile().deleteOnExit();
            Files.write(library, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            System.load(library.toRealPath().toString());
        } catch (IOException | NoSuchAlgorithmException failure) {
            throw new UnsatisfiedLinkError("Cannot load native msdfgen: " + failure.getMessage());
        }
    }

    private static byte[] readResource(String name, int limit) throws IOException {
        try (var stream = MsdfNativeLibrary.class.getResourceAsStream(name)) {
            if (stream == null) throw new IOException("Missing native msdfgen resource: " + name);
            var bytes = stream.readNBytes(limit + 1);
            if (bytes.length > limit) throw new IOException("Native msdfgen resource exceeds size limit: " + name);
            return bytes;
        }
    }

    private static Map<String, String> parseManifest(byte[] bytes) throws IOException {
        if (bytes.length == 0) throw new IOException("Native msdfgen manifest is empty");
        if (bytes.length > MAX_MANIFEST_BYTES) throw new IOException("Native msdfgen manifest is too large");
        var values = new HashMap<String, String>();
        for (var line : new String(bytes, StandardCharsets.UTF_8).split("\\R")) {
            var text = line.trim();
            if (text.isEmpty() || text.startsWith("#")) continue;
            int separator = text.indexOf('=');
            if (separator <= 0) throw new IOException("Invalid native msdfgen manifest line");
            var key = text.substring(0, separator).trim();
            var value = text.substring(separator + 1).trim();
            if (!FIELDS.contains(key) || value.isEmpty() || values.putIfAbsent(key, value) != null) {
                throw new IOException("Invalid native msdfgen manifest field: " + key);
            }
        }
        return values;
    }
}
