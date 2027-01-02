package org.academy.internal.client.app.music.backend

import net.minecraft.resources.ResourceLocation
import org.academy.api.client.gui.frame.FrameReplay
import org.academy.api.client.gui.frame.UiFrame
import org.academy.internal.client.app.music.backend.OnlineMusicManager.Provider
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.util.concurrent.CompletableFuture

class AvatarCacheTest {
    private val requests = mutableListOf<CompletableFuture<ByteArray>>()
    private val registrations = mutableMapOf<Int, ResourceLocation>()
    private val cache =
        AvatarCache({ CompletableFuture<ByteArray>().also(requests::add) }, Runnable::run) { id, bytes ->
            registrations[bytes.single().toInt()] = id
        }

    @Test
    fun `provider and full url distinguish requests while pending and after publication`() = FrameReplay().use {
        val keys = listOf(Provider.QQ to "Aa", Provider.QQ to "BB", Provider.NETEASE to "Aa")
        assertEquals("Aa".hashCode(), "BB".hashCode())
        assertNull(cache.textureFor(Provider.QQ, " "))
        repeat(2) { keys.forEach { (provider, url) -> assertNull(cache.textureFor(provider, url)) } }
        assertEquals(3, requests.size)
        for (i in listOf(1, 2, 0)) requests[i].complete(byteArrayOf(i.toByte()))
        keys.forEach { (provider, url) -> assertNull(cache.textureFor(provider, url)) }
        assertEquals(0, cache.textureState.value)
        UiFrame.onFrame()
        assertEquals(1, cache.textureState.value)
        assertEquals(3, registrations.values.toSet().size)
        keys.forEachIndexed { i, (provider, url) ->
            assertEquals(
                registrations.getValue(i),
                cache.textureFor(provider, url)
            )
        }
        assertEquals(3, requests.size)
    }

    @Test
    fun `failure stays idle until a new lookup and retry publishes a fresh request id`() = FrameReplay().use {
        fun lookup() = cache.textureFor(Provider.NETEASE, "retry")
        assertNull(lookup())
        requests.single().completeExceptionally(IllegalStateException("offline"))
        repeat(3) { UiFrame.onFrame() }
        assertEquals(1, requests.size)
        assertEquals(0, cache.textureState.value)
        repeat(2) { assertNull(lookup()) }
        assertEquals(2, requests.size)
        requests.last().complete(byteArrayOf(1))
        assertNull(lookup())
        UiFrame.onFrame()
        assertEquals("music_avatar/netease_2", lookup()?.path)
        assertEquals(1, cache.textureState.value)
    }
}
