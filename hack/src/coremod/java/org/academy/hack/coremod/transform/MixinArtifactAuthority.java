package org.academy.hack.coremod.transform;

import net.neoforged.fml.loading.FMLLoader;

import java.nio.file.Files;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class MixinArtifactAuthority {
    private static final Map<String, Boolean> AUTHORIZED = new ConcurrentHashMap<>();

    private MixinArtifactAuthority() {}

    static boolean isAuthorized(String mixin) {
        return AUTHORIZED.computeIfAbsent(mixin, candidate -> {
            try {
                var mods = FMLLoader.getLoadingModList();
                var academy = mods.getModFileById("academy");
                if (academy == null) return false;
                var path = candidate.replace('.', '/') + ".class";
                if (!Files.isRegularFile(academy.getFile().findResource(path))) return false;
                return mods.getModFiles().stream().noneMatch(file -> file.getFile() != academy.getFile()
                        && Files.isRegularFile(file.getFile().findResource(path)));
            } catch (RuntimeException unavailable) {
                return false;
            }
        });
    }
}
