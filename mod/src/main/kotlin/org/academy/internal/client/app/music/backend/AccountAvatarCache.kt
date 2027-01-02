package org.academy.internal.client.app.music.backend

import net.minecraft.client.Minecraft
import net.minecraft.resources.ResourceLocation
import org.academy.AcademyCraft
import org.academy.api.client.gui.UiFailures
import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.state.UiState
import org.academy.internal.client.app.music.netease.NeteaseMusicService
import org.academy.internal.common.music.provider.MusicIoExecutor
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

object AccountAvatarCache {
    internal val cache = AvatarCache(
        { url ->
            CompletableFuture.supplyAsync({
                ArtworkImage.png(
                    NeteaseMusicService.downloadAlbumCoverBytes(url),
                    128
                )
            }, MusicIoExecutor.executor())
        },
        Executor { Minecraft.getInstance().execute(it) },
        { id -> UiEnvironment.get().dynamicTextures.remove(id) },
        { id, bytes -> UiEnvironment.get().createDynamicTextureSource(id, bytes) }
    )

    fun clear() = cache.clear()
    val textureState get() = cache.textureState
    fun textureFor(provider: OnlineMusicManager.Provider, avatarUrl: String?) = cache.textureFor(provider, avatarUrl)
}

internal class AvatarCache(
    private val download: (String) -> CompletableFuture<ByteArray>,
    private val executor: Executor,
    private val retire: (ResourceLocation) -> Unit = {},
    private val register: (ResourceLocation, ByteArray) -> Unit
) {
    private data class Key(val provider: OnlineMusicManager.Provider, val url: String)

    private val textures = LinkedHashMap<Key, ResourceLocation>(16, 0.75f, true)
    private val pendingTextures = LinkedHashMap<Key, ResourceLocation>()
    private val downloads = ConcurrentHashMap<Key, Long>()
    private val slots = Semaphore(8)
    private val requestIds = AtomicLong()
    private val publicationQueued = AtomicBoolean()

    val textureState = UiState(0)

    fun textureFor(provider: OnlineMusicManager.Provider, avatarUrl: String?): ResourceLocation? {
        if (avatarUrl.isNullOrBlank()) return null
        val key = Key(provider, avatarUrl)
        textures[key]?.let { return it }
        pendingTextures[key]?.let { return null }
        if (downloads.containsKey(key) || slots.availablePermits() <= pendingTextures.size || !slots.tryAcquire()) return null
        val request = requestIds.incrementAndGet()
        if (downloads.putIfAbsent(key, request) != null) {
            slots.release()
            return null
        }
        val result = try {
            download(avatarUrl)
        } catch (failure: Exception) {
            CompletableFuture.failedFuture(failure)
        }
        result
            .thenAcceptAsync({ bytes ->
                if (downloads[key] == request) registerTexture(key, request, bytes)
            }, executor)
            .whenComplete { _, throwable ->
                val current = downloads.remove(key, request)
                slots.release()
                if (current && throwable != null) {
                    AcademyCraft.LOGGER.warn(
                        "Failed to cache account avatar for {}:{}",
                        provider,
                        avatarUrl,
                        throwable
                    )
                }
            }
        return null
    }

    private fun registerTexture(key: Key, request: Long, bytes: ByteArray) {
        runCatching {
            val name = "${key.provider.storageName}_$request"
            val location = AcademyCraft.academy("music_avatar/$name")
            register(location, bytes)
            pendingTextures[key] = location
            queuePublication()
        }.onFailure {
            AcademyCraft.LOGGER.error("Failed to register account avatar texture for {}", key, it)
        }
    }

    fun clear(provider: OnlineMusicManager.Provider? = null) {
        downloads.keys.removeIf { provider == null || it.provider == provider }
        val removed = mutableListOf<ResourceLocation>()
        for (entries in listOf(pendingTextures, textures)) {
            entries.entries.removeIf {
                if (provider != null && it.key.provider != provider) false else removed.add(it.value)
            }
        }
        val failures = UiFailures()
        for (id in removed) failures.attempt { retire(id) }
        if (removed.isNotEmpty()) textureState.value += 1
        failures.throwIfAny()
    }

    private fun queuePublication() {
        if (!publicationQueued.compareAndSet(false, true)) return
        UiFrame.postAtFrameStart {
            try {
                if (pendingTextures.isEmpty()) return@postAtFrameStart
                val removed = mutableListOf<ResourceLocation>()
                for ((key, id) in pendingTextures) {
                    textures.put(key, id)?.let(removed::add)
                    if (textures.keys.count { it.provider == key.provider } > 4) {
                        val oldest = textures.keys.first { it.provider == key.provider }
                        removed.add(checkNotNull(textures.remove(oldest)))
                    }
                }
                pendingTextures.clear()
                val failures = UiFailures()
                for (id in removed) failures.attempt { retire(id) }
                textureState.value += 1
                failures.throwIfAny()
            } finally {
                publicationQueued.set(false)
                if (pendingTextures.isNotEmpty()) queuePublication()
            }
        }
    }
}
