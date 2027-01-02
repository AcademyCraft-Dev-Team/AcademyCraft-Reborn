package org.academy.internal.client.app.music.backend

import com.mojang.blaze3d.platform.NativeImage
import net.minecraft.client.Minecraft
import net.minecraft.resources.Identifier
import net.neoforged.fml.loading.FMLPaths
import org.academy.AcademyCraft
import org.academy.api.client.gui.environment.UiImageTexture
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.resources.R
import org.academy.internal.client.app.music.data.MusicInfo
import org.academy.internal.client.app.music.data.MusicSource
import org.academy.internal.client.app.music.netease.NeteaseMusicService
import org.academy.internal.client.app.music.qq.QqMusicService
import org.academy.internal.common.music.SharedTrackEntry
import org.academy.internal.common.music.provider.MusicIoExecutor
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore

object AlbumArtworkCache {
    private const val RETRY_DELAY_MS = 60_000L
    private val cacheDirectory: Path = FMLPaths.GAMEDIR.get()
        .resolve("academy_music")
        .resolve("album_covers")
    private const val MAX_BYTES = 12 * 1024 * 1024
    private class Cover(val id: Identifier, val texture: UiImageTexture)

    private val textures = LinkedHashMap<String, Cover>(64, 0.75f, true)
    private val weights = mutableMapOf<String, Int>()
    private val downloads = ConcurrentHashMap<String, Any>()
    private val slots = Semaphore(8)
    private val retryAfter = ConcurrentHashMap<String, Long>()
    private var bytesUsed = 0
    private var sequence = 0L
    private var invalidationQueued = false

    init {
        ensureCacheDirectory()
    }

    fun init() {
        ensureCacheDirectory()
    }

    fun textureFor(info: MusicInfo): Identifier {
        if (info.provider == "local" || info.externalId.isBlank()) return info.icon
        return lookupTexture(info.provider, info.externalId, info.artworkUrl, info.icon)
    }

    /**
     * 共享播放（音乐室/点播）曲目封面的懒加载查找喵。
     */
    fun textureFor(entry: SharedTrackEntry): Identifier {
        if (entry.provider() == "local" || entry.trackId().isBlank()) {
            return R.textures.gui.app.music.icon
        }
        return lookupTexture(entry.provider(), entry.trackId(), entry.artworkUrl(), R.textures.gui.app.music.icon)
    }

    private fun lookupTexture(
        provider: String,
        externalId: String,
        artworkUrl: String,
        fallback: Identifier
    ): Identifier {
        val info = MusicInfo(
            fallback,
            MusicSource.fromSupplier { throw IllegalStateException() },
            "",
            "",
            provider,
            externalId,
            0,
            false,
            artworkUrl
        )
        val key = cacheKey(info)
        textures[key]?.let { return it.id }
        request(info, key)
        return fallback
    }

    private fun request(info: MusicInfo, key: String) {
        if (downloads.containsKey(key) || System.currentTimeMillis() < retryAfter.getOrDefault(key, 0L)) return
        if (!slots.tryAcquire()) return
        val pending = Any()
        if (downloads.putIfAbsent(key, pending) != null) {
            slots.release()
            return
        }
        val task = try {
            CompletableFuture.supplyAsync({ loadOrDownload(info, key) }, MusicIoExecutor.executor())
        } catch (failure: Exception) {
            CompletableFuture.failedFuture(failure)
        }
        task.thenAcceptAsync({ bytes ->
            if (downloads[key] === pending) registerTexture(key, bytes)
        }, Minecraft.getInstance()).whenComplete { _, throwable ->
            slots.release()
            if (!downloads.remove(key, pending)) return@whenComplete
            if (throwable != null) {
                val now = System.currentTimeMillis()
                retryAfter.entries.removeIf { it.value <= now }
                if (retryAfter.size >= 128) retryAfter.keys.firstOrNull()?.let { retryAfter.remove(it) }
                retryAfter[key] = now + RETRY_DELAY_MS
                AcademyCraft.LOGGER.warn("Failed to cache album artwork for {}", key, throwable)
            } else retryAfter.remove(key)
        }
    }

    private fun loadOrDownload(info: MusicInfo, key: String): ByteArray {
        Files.createDirectories(cacheDirectory)
        val cacheFile = cacheDirectory.resolve("$key.png")
        if (Files.exists(cacheFile)) {
            val cached = readCached(cacheFile)
            if (cached != null) return cached
            Files.deleteIfExists(cacheFile)
        }

        val legacyCacheFile = cacheDirectory.resolve("$key.img")
        if (Files.exists(legacyCacheFile)) {
            val cached = readCached(legacyCacheFile)
            if (cached != null) {
                Files.write(cacheFile, cached)
                Files.deleteIfExists(legacyCacheFile)
                return cached
            }
            Files.deleteIfExists(legacyCacheFile)
        }

        val downloaded = when (info.provider.lowercase()) {
            OnlineMusicManager.Provider.QQ.storageName -> {
                val albumMid = QqMusicService.resolveAlbumMid(info.externalId)
                QqMusicService.downloadAlbumCoverBytes(albumMid)
            }

            OnlineMusicManager.Provider.NETEASE.storageName -> {
                NeteaseMusicService.downloadAlbumCoverBytes(info.artworkUrl)
            }

            else -> error("Unsupported online music provider: ${info.provider}")
        }
        require(downloaded.isNotEmpty()) { "Downloaded album artwork is empty" }
        val normalized = normalizeToPng(downloaded)
        Files.write(cacheFile, normalized)
        return normalized
    }

    private fun registerTexture(key: String, bytes: ByteArray) {
        val image = NativeImage.read(ByteArrayInputStream(bytes))
        if (maxOf(image.width, image.height) > 256) {
            image.close()
            return registerTexture(key, ArtworkImage.png(bytes, 256))
        }
        val weight = image.width * image.height * 4
        val location = AcademyCraft.academy("music_cover/${++sequence}")
        val texture = UiImageTexture.create("academy_music_cover_$key", image)
        try {
            Minecraft.getInstance().textureManager.registerProvider(location, texture.provider())
        } catch (failure: Throwable) {
            texture.close()
            throw failure
        }
        textures.put(key, Cover(location, texture))?.let(::retire)
        bytesUsed += weight - (weights.put(key, weight) ?: 0)
        while (bytesUsed > MAX_BYTES || textures.size > 128) {
            val oldest = textures.entries.first()
            textures.remove(oldest.key)
            bytesUsed -= checkNotNull(weights.remove(oldest.key))
            retire(oldest.value)
        }
    }

    private fun retire(cover: Cover) {
        if (!invalidationQueued) {
            invalidationQueued = true
            UiFrame.postAtFrameStart {
                invalidationQueued = false
                UiContext.invalidateAllResources()
            }
        }
        val manager = Minecraft.getInstance().textureManager
        UiContext.retire {
            try {
                manager.release(cover.id)
            } finally {
                cover.texture.close()
            }
        }
    }

    fun clear() {
        downloads.clear()
        retryAfter.clear()
        textures.values.forEach(::retire)
        textures.clear()
        weights.clear()
        bytesUsed = 0
    }

    private fun readCached(file: Path): ByteArray? = runCatching {
        Files.newInputStream(file).use { normalizeToPng(it.readNBytes(ArtworkImage.MAX_INPUT_BYTES + 1)) }
    }.getOrNull()

    private fun normalizeToPng(bytes: ByteArray): ByteArray = ArtworkImage.png(bytes, 256)

    private fun cacheKey(info: MusicInfo): String {
        val provider = sanitize(info.provider)
        val track = sanitize(info.externalId)
        return "${provider}_$track"
    }

    private fun sanitize(value: String): String {
        return value.lowercase().replace(Regex("[^a-z0-9._-]"), "_")
    }

    private fun ensureCacheDirectory() {
        runCatching { Files.createDirectories(cacheDirectory) }
            .onFailure {
                AcademyCraft.LOGGER.warn(
                    "Failed to create album artwork cache directory {}",
                    cacheDirectory,
                    it
                )
            }
    }
}
