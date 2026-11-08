package org.academy.internal.coremod.transform;

import net.neoforged.fml.loading.FMLLoader;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** The shipped mod grants authority to its own contents, never to a package-name claim. */
final class MixinArtifactAuthority {
    private static final Map<String, Boolean> AUTHORIZED = new ConcurrentHashMap<>();

    private MixinArtifactAuthority() {}

    static boolean isAuthorized(String mixin) {
        return AUTHORIZED.computeIfAbsent(mixin, candidate -> {
            try {
                var mods = FMLLoader.getCurrent().getLoadingModList();
                var academy = mods.getModFileById("academy");
                if (academy == null) return false;
                var path = candidate.replace('.', '/') + ".class";
                if (!academy.getFile().getContents().containsFile(path)) return false;
                // Duplicate resources are ambiguous: the origin must be uniquely our artifact.
                return mods.getModFiles().stream().noneMatch(file -> file.getFile() != academy.getFile()
                        && file.getFile().getContents().containsFile(path));
            } catch (RuntimeException unavailable) {
                return false;
            }
        });
    }
}
