package org.academy.internal.client.validation

import net.minecraft.client.Minecraft
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.levelgen.WorldOptions
import net.minecraft.world.level.levelgen.presets.WorldPresets
import java.nio.file.Files
import java.nio.file.Path

internal fun Minecraft.startSmokeWorld(scenario: String): Boolean {
    if (gui.overlay() != null) return false
    val screen = gui.screen() ?: return false
    check(level == null && Path.of("").toAbsolutePath().endsWith("build/ui-smoke/$scenario"))
    options.apply {
        pauseOnLostFocus = false
        renderDistance().set(2)
        simulationDistance().set(5)
        guiScale().set(2)
        enableVsync().set(false)
    }
    if (languageManager.selected != "zh_cn") {
        languageManager.selected = "zh_cn"
        options.languageCode = "zh_cn"
        reloadResourcePacks()
        return false
    }
    val saves = Files.createDirectories(Path.of("saves"))
    val world = Files.createTempDirectory(saves, "$scenario-").fileName.toString()
    createWorldOpenFlows().createFreshLevel(
        world, MinecraftServer.DEMO_SETTINGS, WorldOptions.DEMO_OPTIONS, WorldPresets::createTestWorldDimensions, screen
    )
    return true
}
