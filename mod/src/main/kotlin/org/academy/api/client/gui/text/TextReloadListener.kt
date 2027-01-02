package org.academy.api.client.gui.text

import net.minecraft.resources.ResourceLocation
import net.minecraft.server.packs.resources.PreparableReloadListener
import net.minecraft.server.packs.resources.ResourceManager
import net.minecraft.util.profiling.ProfilerFiller
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent
import org.academy.AcademyCraft
import org.academy.api.client.gui.text.font.AwtFaceCache
import org.academy.api.client.gui.text.font.FontFace
import org.academy.api.client.gui.text.font.FontRepository
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor

private val LOGGER = AcademyCraft.getLogger()

@EventBusSubscriber(Dist.CLIENT)
object TextReloadListener : PreparableReloadListener {
    @SubscribeEvent
    fun onAddReloadListener(event: RegisterClientReloadListenersEvent) {
        event.registerReloadListener(this)
        LOGGER.info("[TextReloadListener] registered as '{}'", AcademyCraft.academy("font_loader"))
    }

    override fun reload(
        preparationBarrier: PreparableReloadListener.PreparationBarrier,
        manager: ResourceManager,
        preparationProfiler: ProfilerFiller,
        reloadProfiler: ProfilerFiller,
        taskExecutor: Executor,
        reloadExecutor: Executor
    ): CompletableFuture<Void> {
        val prepared = PreparedFonts()
        return CompletableFuture.runAsync({
            val resources = manager.listResources("fonts", FontRepository::isFont)
            prepared.read(resources.keys) { id -> resources.getValue(id).open().use { it.readAllBytes() } }
        }, taskExecutor).thenCompose {
            preparationBarrier.wait(prepared)
        }.thenAcceptAsync({
            it.publish()
            LOGGER.info("[TextReloadListener] fonts ready: {}", FontRepository.snapshot())
        }, reloadExecutor).whenComplete { _, _ -> prepared.close() }
    }
}

internal class PreparedFonts : AutoCloseable {
    private var faces = linkedMapOf<ResourceLocation, FontFace>()
    private var awt = AwtFaceCache.Faces()

    fun read(ids: Set<ResourceLocation>, readBytes: (ResourceLocation) -> ByteArray) {
        check(faces.isEmpty())
        val default = FontRepository.DEFAULT_FONT_ID
        require(default in ids) { "Missing default font: $default" }
        for (id in listOf(default) + (ids - default)) {
            val bytes = readBytes(id)
            faces[id] = FontRepository.prepare(id, bytes)
            awt.prepare(id, bytes)
        }
    }

    fun publish() {
        check(faces.isNotEmpty())
        FontRepository.replace(faces, faces.keys.toList(), awt)
        faces = linkedMapOf()
        awt = AwtFaceCache.Faces()
    }

    override fun close() {
        faces.values.forEach(FontFace::close)
        faces.clear()
        awt = AwtFaceCache.Faces()
    }
}
