package org.academy.hack.coremod.transform;

import net.neoforged.fml.loading.FMLLoader;

import java.io.IOException;
import java.nio.file.Files;

@FunctionalInterface
interface BytecodeProvider {
    byte[] getByteCode(String name) throws ClassNotFoundException;

    static byte[] readSource(String name) throws ClassNotFoundException {
        String path = name.replace('.', '/') + ".class";
        try {
            var files = FMLLoader.getLoadingModList().getModFiles().stream()
                    .map(file -> file.getFile().findResource(path))
                    .filter(Files::isRegularFile)
                    .toList();
            if (files.size() != 1) throw new ClassNotFoundException("Ambiguous or absent class resource: " + name);
            return Files.readAllBytes(files.getFirst());
        } catch (IOException | RuntimeException unavailable) {
            throw new ClassNotFoundException(name, unavailable);
        }
    }
}
