package org.academy.internal.client.app.music.backend

import javax.imageio.ImageIO
import net.minecraft.resources.ResourceLocation
import org.academy.api.client.gui.frame.FrameReplay
import org.academy.api.client.gui.frame.UiFrame
import org.academy.internal.client.app.music.backend.OnlineMusicManager.Provider
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.concurrent.CompletableFuture

class ArtworkLifetimeTest {
    @Test
    fun boundsPendingAndHistoryAndRejectsLateCompletion() = FrameReplay().use {
        val pending = mutableListOf<CompletableFuture<ByteArray>>()
        val live = mutableSetOf<ResourceLocation>()
        val cache = AvatarCache(
            { CompletableFuture<ByteArray>().also(pending::add) }, Runnable::run,
            { id -> assertTrue(live.remove(id)) }) { id, _ -> assertTrue(live.add(id)) }
        repeat(20) { cache.textureFor(Provider.QQ, "image$it") }
        assertEquals(8, pending.size)
        pending.reversed().forEach { it.complete(byteArrayOf(1)) }
        UiFrame.onFrame()
        assertEquals(4, live.size)
        cache.textureFor(Provider.QQ, "late")
        cache.clear()
        pending.last().complete(byteArrayOf(1))
        UiFrame.onFrame()
        assertTrue(live.isEmpty())
        cache.textureFor(Provider.QQ, "late")
        assertEquals(10, pending.size)
    }

    @Test
    fun clearingAccountsDoesNotCreateUnboundedOverlappingDownloads() = FrameReplay().use {
        val requests = mutableListOf<CompletableFuture<ByteArray>>()
        val registered = mutableListOf<ResourceLocation>()
        val cache = AvatarCache({ CompletableFuture<ByteArray>().also(requests::add) }, Runnable::run) { id, _ ->
            registered.add(id)
        }
        repeat(100) {
            cache.textureFor(Provider.NETEASE, "avatar")
            cache.clear(Provider.NETEASE)
        }
        assertEquals(8, requests.size)
        requests.first().complete(byteArrayOf(1))
        cache.textureFor(Provider.NETEASE, "avatar")
        assertEquals(9, requests.size)
        requests.reversed().forEach { it.complete(byteArrayOf(2)) }
        UiFrame.onFrame()
        assertEquals(registered.single(), cache.textureFor(Provider.NETEASE, "avatar"))
        cache.clear()
    }

    @Test
    fun retirementFailureCannotRepublishOrRetireTheNewBatchTwice() = FrameReplay().use {
        val live = mutableSetOf<ResourceLocation>()
        val retired = mutableListOf<ResourceLocation>()
        val cache = AvatarCache({ CompletableFuture.completedFuture(byteArrayOf(1)) }, Runnable::run, { id ->
            assertTrue(live.remove(id))
            retired.add(id)
            if (retired.size == 1) error("retirement failed")
        }) { id, _ -> assertTrue(live.add(id)) }
        repeat(8) { cache.textureFor(Provider.QQ, "avatar$it") }
        assertThrows(IllegalStateException::class.java) { UiFrame.onFrame() }
        UiFrame.onFrame()
        assertEquals(4, retired.size)
        assertEquals(live, (4..7).map { cache.textureFor(Provider.QQ, "avatar$it") }.toSet())
        cache.clear()
        assertEquals(8, retired.toSet().size)
        assertTrue(live.isEmpty())
    }

    @Test
    fun scalesBothDimensionsAndPreservesAlpha() {
        val bytes = ByteArrayOutputStream()
        ImageIO.write(BufferedImage(1024, 512, BufferedImage.TYPE_INT_ARGB), "png", bytes)
        val image = ImageIO.read(ArtworkImage.png(bytes.toByteArray(), 256).inputStream())
        assertEquals(256, image.width)
        assertEquals(128, image.height)
        assertEquals(0, image.getRGB(0, 0))
        assertThrows(IllegalArgumentException::class.java) { ArtworkImage.png(byteArrayOf(), 128) }
    }
}
