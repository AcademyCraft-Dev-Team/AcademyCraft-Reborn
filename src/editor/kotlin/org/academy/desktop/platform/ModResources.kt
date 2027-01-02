package org.academy.desktop.platform

import java.nio.file.Path

fun modResources(repoRoot: Path): Path =
    repoRoot.resolve("src").resolve("main").resolve("resources")
