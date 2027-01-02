package org.academy.dev

import net.neoforged.fml.startup.Client
import java.nio.file.Files
import java.nio.file.Path

fun main(args: Array<String>) {
    val library = Path.of(requireNotNull(System.getenv("ACADEMY_RENDERDOC_LIBRARY")))
    check(library.isAbsolute && Files.isRegularFile(library)) {
        "Missing $library. Run .\\gradlew.bat :mod:setupRenderDoc first."
    }
    System.load(library.toString())
    Client.main(args)
}
