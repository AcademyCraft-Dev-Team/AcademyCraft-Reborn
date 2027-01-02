package org.academy.internal.client.app.music.backend

import net.minecraft.client.Minecraft
import net.minecraft.client.sounds.SoundEngineExecutor
import net.minecraft.resources.Identifier
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.ClientPauseChangeEvent
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.AcademyCraft
import org.academy.api.client.gui.state.UiState
import org.academy.api.client.vanilla.MainLoopEvent
import org.academy.internal.client.app.music.common.PlaybackController
import org.academy.internal.client.app.music.common.PlaybackMode
import org.academy.internal.client.app.music.common.PlaybackState
import org.academy.internal.client.app.music.data.MusicData
import org.academy.internal.client.app.music.data.MusicInfo
import org.academy.internal.client.app.music.data.MusicSource
import org.academy.internal.client.app.music.decoder.DecoderFactory
import org.academy.internal.client.app.music.engine.AudioPlayer
import org.academy.internal.common.music.provider.MusicIoExecutor
import java.nio.ByteBuffer
import java.util.*
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.Consumer
import java.util.function.Supplier
import java.util.stream.Collectors

class MusicPlayerBackend private constructor() {
    private val audioPlayer = AudioPlayer()
    private val playlistManager = PlaylistManager()
    private val resourceTracks = mutableListOf<MusicInfo>()
    private val onlineTracks = mutableListOf<MusicInfo>()
    private val playlistRevisionCounter = AtomicInteger()

    @Volatile
    var playbackController: PlaybackController = PlaybackController.LOCAL
        private set

    val uiState = UiState(0)

    internal data class Progress(val title: String, val elapsed: Float, val duration: Float)

    @Volatile
    internal var progress: Progress? = null
        private set

    private fun bumpUiState() {
        Minecraft.getInstance().execute { uiState.value += 1 }
    }

    @Volatile
    private var currentTrackData: ByteBuffer? = null
    private val isSessionActive = AtomicBoolean(false)
    private val resumeAfterGamePause = AtomicBoolean(false)
    private val bufferingTrackIndex = AtomicInteger(-1)
    private val playbackRequest = AtomicInteger()

    @Volatile
    private var gamePaused = false

    private val soundExecutor: SoundEngineExecutor
        get() = Minecraft.getInstance().soundManager.soundEngine.executor

    private fun runOnSoundEngine(task: Runnable) {
        soundExecutor.execute(task)
    }

    @SubscribeEvent
    fun onClientPauseChangePost(event: ClientPauseChangeEvent.Post) {
        gamePaused = event.isPaused
        runOnSoundEngine {
            if (event.isPaused) {
                val wasPlaying = audioPlayer.state == PlaybackState.PLAYING
                if (wasPlaying) {
                    resumeAfterGamePause.set(true)
                    audioPlayer.pause()
                }
            } else if (resumeAfterGamePause.getAndSet(false)
                && audioPlayer.state == PlaybackState.PAUSED
            ) {
                audioPlayer.resume()
            }
        }
    }

    @SubscribeEvent
    fun onLoggingOut(event: ClientPlayerNetworkEvent.LoggingOut) {
        gamePaused = false
        isSessionActive.set(false)
        resumeAfterGamePause.set(false)
        runOnSoundEngine { performStop() }
    }

    @SubscribeEvent
    fun onMainLoop(event: MainLoopEvent) {
        runOnSoundEngine { update() }
    }

    fun update() {
        try {
            audioPlayer.update()
        } catch (failure: Exception) {
            performStop()
            logger.error("Music playback update failed", failure)
            return
        }
        publishProgress()
        if (bufferingTrackIndex.get() != -1) return
        if (playbackController != PlaybackController.LOCAL) return
        if (audioPlayer.state == PlaybackState.IDLE && isSessionActive.get()) {
            if (playbackMode == PlaybackMode.REPEAT_ONE) {
                val index = playlistManager.getCurrentTrackIndex()
                if (index != -1) performPlay(index)
            } else performPlayNext()
        }
    }

    private fun publishProgress() {
        if (!hasLoadedTrack || (!isPlaying && !isPaused)) {
            progress = null
            return
        }
        val track = currentMusicInfo
        if (track == null) {
            progress = null
            return
        }
        val duration = totalDuration.takeIf { it.isFinite() && it > 0f }
            ?: track.durationSeconds.coerceAtLeast(0).toFloat()
        val position = currentTime.takeIf { it.isFinite() && it > 0f } ?: 0f
        val elapsed = if (duration > 0f) minOf(position, duration) else position
        val previous = progress
        if (previous?.title != track.name || previous.duration != duration || previous.elapsed != elapsed) {
            progress = Progress(track.name, elapsed, duration)
        }
    }

    fun setPlaybackController(controller: PlaybackController) {
        playbackController = controller
        bumpUiState()
    }

    fun handleContextReset() {
        runOnSoundEngine { performHandleContextReset() }
    }

    private fun performHandleContextReset() {
        performStop()
    }

    fun updatePlaylistFromData(musicMap: MutableMap<String, MusicData>, sourceDescription: String) {
        val newPlaylist = musicMap.entries.stream()
            .map { entry -> parseMusicEntry(entry.key, entry.value, sourceDescription) }
            .filter { obj -> obj.isPresent }
            .map { obj -> obj.get() }
            .collect(Collectors.toList())

        runOnSoundEngine {
            performStop()
            resourceTracks.clear()
            resourceTracks.addAll(newPlaylist)
            rebuildPlaylist()
        }
    }

    fun addOnlineTrack(info: MusicInfo, playNow: Boolean = false) {
        runOnSoundEngine {
            val existingIndex = onlineTracks.indexOfFirst {
                it.provider == info.provider && it.externalId == info.externalId
            }
            if (existingIndex < 0) onlineTracks.add(info) else onlineTracks[existingIndex] = info
            rebuildPlaylist()
            if (playNow) {
                val index = playlistManager.getPlaylist().indexOf(info)
                if (index >= 0) performPlay(index)
            }
        }
    }

    fun replaceOnlineTracks(tracks: List<MusicInfo>) {
        runOnSoundEngine {
            onlineTracks.clear()
            onlineTracks.addAll(tracks.distinctBy { it.provider to it.externalId })
            rebuildPlaylist()
        }
    }

    fun removeOnlineTrack(provider: String, externalId: String) {
        runOnSoundEngine {
            val current = currentMusicInfo
            onlineTracks.removeIf { it.provider == provider && it.externalId == externalId }
            if (current?.provider == provider && current.externalId == externalId) performStop()
            rebuildPlaylist()
        }
    }

    private fun rebuildPlaylist() {
        val current = currentMusicInfo
        val rebuilt = (resourceTracks + onlineTracks).toMutableList()
        playlistManager.updatePlaylist(rebuilt)
        if (current != null) playlistManager.setCurrentTrackIndex(rebuilt.indexOf(current))
        playlistRevisionCounter.incrementAndGet()
        bumpUiState()
    }

    private fun parseMusicEntry(name: String, data: MusicData, sourceDescription: String): Optional<MusicInfo> {
        try {
            val iconLocation = Identifier.parse(data.icon)
            val source = createMusicSource(data.sourceType, data.source)
            val externalId = (source.path as? Identifier)?.toString() ?: ""
            return Optional.of(
                MusicInfo(
                    iconLocation,
                    source,
                    name,
                    data.subtitle,
                    durationSeconds = probeDurationSeconds(source),
                    externalId = externalId
                )
            )
        } catch (e: Exception) {
            logger.error("Failed to parse music entry '{}' from {}: {}", name, sourceDescription, e.message)
            return Optional.empty()
        }
    }

    private fun probeDurationSeconds(source: MusicSource): Int {
        if (source.path is Supplier<*>) return 0
        return runCatching {
            val stream = DecoderFactory.create(source.data) ?: return 0
            stream.use {
                if (it.sampleRate <= 0) 0 else (it.totalSamples / it.sampleRate).toInt()
            }
        }.getOrDefault(0)
    }

    private fun createMusicSource(type: String, path: String): MusicSource {
        if (type.equals("RESOURCE_LOCATION", ignoreCase = true)) {
            return MusicSource.fromIdentifier(Identifier.parse(path))
        }
        if (type.equals("PATH", ignoreCase = true)) return MusicSource.fromAbsolutePath(path)
        throw IllegalArgumentException("Invalid source_type: $type")
    }

    fun play(info: MusicInfo?) {
        val index = playlistManager.getPlaylist().indexOf(info)
        if (index != -1) play(index)
    }

    fun playAt(info: MusicInfo, startSeconds: Float) {
        val index = playlistManager.getPlaylist().indexOf(info)
        if (index != -1) playAt(index, startSeconds)
    }

    fun playAt(provider: String, externalId: String, startSeconds: Float, startPaused: Boolean = false) {
        runOnSoundEngine {
            val index = playlistManager.getPlaylist()
                .indexOfFirst { it.provider == provider && it.externalId == externalId }
            if (index >= 0) performPlay(index, startSeconds, startPaused)
        }
    }

    fun play(trackIndex: Int) {
        playAt(trackIndex, 0f)
    }

    fun playAt(trackIndex: Int, startSeconds: Float) {
        runOnSoundEngine { performPlay(trackIndex, startSeconds, false) }
    }

    private fun performPlay(trackIndex: Int, startSeconds: Float = 0f, startPaused: Boolean = false) {
        if (bufferingTrackIndex.get() == trackIndex && startSeconds <= 0f) return
        if (playlistManager.getCurrentTrackIndex() == trackIndex
            && startSeconds <= 0f
            && audioPlayer.state == PlaybackState.PLAYING
        ) return

        playlistManager.getTrack(trackIndex).ifPresentOrElse(Consumer { mediaInfo ->
            val request = playbackRequest.incrementAndGet()
            val source = mediaInfo.source
            if (source.path is Supplier<*>) {
                performBufferedPlay(trackIndex, mediaInfo, source, startSeconds, startPaused, request)
            } else {
                bufferingTrackIndex.set(-1)
                performImmediatePlay(trackIndex, mediaInfo, source.data, startSeconds, startPaused)
            }
        }) {
            logger.warn("Attempted to play track with invalid index: {}", trackIndex)
            performStop()
        }
    }

    private fun performBufferedPlay(
        trackIndex: Int,
        mediaInfo: MusicInfo,
        source: MusicSource,
        startSeconds: Float,
        startPaused: Boolean,
        request: Int
    ) {
        audioPlayer.stop()
        currentTrackData = null
        progress = null
        isSessionActive.set(false)
        resumeAfterGamePause.set(false)
        bufferingTrackIndex.set(trackIndex)
        playlistManager.setCurrentTrackIndex(trackIndex)
        bumpUiState()
        CompletableFuture.supplyAsync({ source.data }, MusicIoExecutor.executor())
            .whenComplete { data, throwable ->
                runOnSoundEngine {
                    if (playbackRequest.get() != request) return@runOnSoundEngine
                    bufferingTrackIndex.set(-1)
                    if (throwable != null) {
                        logger.error("Failed to play media: {}", mediaInfo.name, throwable)
                        OnlineMusicManager.onPlayError(rootMessage(throwable))
                        performStop()
                        return@runOnSoundEngine
                    }
                    val currentIndex = playlistManager.getPlaylist().indexOfFirst {
                        it.provider == mediaInfo.provider && it.externalId == mediaInfo.externalId
                    }
                    if (data != null && currentIndex >= 0) performImmediatePlay(
                        currentIndex,
                        mediaInfo,
                        data.duplicate(),
                        startSeconds,
                        startPaused
                    )
                    else performStop()
                }
            }
    }

    private fun performImmediatePlay(
        trackIndex: Int,
        mediaInfo: MusicInfo,
        data: ByteBuffer,
        startSeconds: Float,
        startPaused: Boolean = false
    ) {
        try {
            currentTrackData = data
            playlistManager.setCurrentTrackIndex(trackIndex)
            if (startSeconds > 0f) audioPlayer.playAtSeconds(data, startSeconds)
            else audioPlayer.play(data, 0)
            resumeAfterGamePause.set(!startPaused && gamePaused)
            if (startPaused || gamePaused) audioPlayer.pause()
            isSessionActive.set(true)
            bumpUiState()
        } catch (e: Exception) {
            logger.error("Failed to play media: {}", mediaInfo.name, e)
            performStop()
        }
    }

    fun stop() {
        runOnSoundEngine { this.performStop() }
    }

    private fun performStop() {
        playbackRequest.incrementAndGet()
        bufferingTrackIndex.set(-1)
        isSessionActive.set(false)
        resumeAfterGamePause.set(false)
        playlistManager.setCurrentTrackIndex(-1)
        currentTrackData = null
        progress = null
        try {
            audioPlayer.stop()
        } finally {
            bumpUiState()
        }
    }

    fun togglePlayPause() {
        runOnSoundEngine { this.performTogglePlayPause() }
    }

    fun pause() {
        runOnSoundEngine {
            resumeAfterGamePause.set(false)
            if (audioPlayer.state == PlaybackState.PLAYING) {
                audioPlayer.pause()
                bumpUiState()
            }
        }
    }

    fun resume() {
        runOnSoundEngine {
            if (audioPlayer.state == PlaybackState.PAUSED) {
                if (gamePaused) resumeAfterGamePause.set(true) else audioPlayer.resume()
                bumpUiState()
            }
        }
    }

    private fun performTogglePlayPause() {
        if (audioPlayer.state == PlaybackState.PLAYING || audioPlayer.state == PlaybackState.PAUSED) {
            audioPlayer.togglePlayPause()
            bumpUiState()
        } else if (audioPlayer.hasSession) audioPlayer.resume()
        else {
            val trackIndex = playlistManager.getCurrentTrackIndex()
            if (trackIndex != -1) performPlay(trackIndex)
            else if (playlistManager.getPlaylist().isNotEmpty()) {
                performPlay(playlistManager.nextTrackIndex().coerceAtLeast(0))
            }
        }
    }

    fun playNext() {
        runOnSoundEngine { this.performPlayNext() }
    }

    private fun performPlayNext() {
        val nextIndex = playlistManager.nextTrackIndex()
        if (nextIndex != -1) performPlay(nextIndex)
        else performStop()
    }

    fun playPrevious() {
        runOnSoundEngine { this.performPlayPrevious() }
    }

    private fun performPlayPrevious() {
        val prevIndex = playlistManager.previousTrackIndex()
        if (prevIndex != -1) performPlay(prevIndex)
    }

    fun seek(timeRatio: Float) {
        runOnSoundEngine { performSeek(timeRatio) }
    }

    fun seekToSeconds(seconds: Float) {
        runOnSoundEngine {
            val data = currentTrackData ?: return@runOnSoundEngine
            val duration = audioPlayer.totalDuration
            val ratio = if (duration > 0f) (seconds / duration).coerceIn(0f, 0.998f) else 0f
            seekLoadedTrack(data, ratio)
        }
    }

    private fun performSeek(timeRatio: Float) {
        val data = currentTrackData ?: return

        if (audioPlayer.totalDuration > 0 && timeRatio >= 0.999f) {
            val currentIndex = playlistManager.getCurrentTrackIndex()
            val nextIndex = playlistManager.nextTrackIndex()
            performStop()
            if (playbackMode == PlaybackMode.REPEAT_ONE) {
                if (currentIndex != -1) performPlay(currentIndex)
            } else if (nextIndex != -1) performPlay(nextIndex)
        } else {
            seekLoadedTrack(data, timeRatio)
        }
    }

    private fun seekLoadedTrack(data: ByteBuffer, ratio: Float) {
        try {
            audioPlayer.seek(data, ratio)
            bumpUiState()
        } catch (failure: Exception) {
            performStop()
            logger.error("Music seek failed", failure)
        }
    }

    fun cyclePlaybackMode() {
        playlistManager.cyclePlaybackMode()
        bumpUiState()
    }

    val currentTime: Float get() = audioPlayer.currentTime
    val playlist: MutableList<MusicInfo> get() = playlistManager.getPlaylist()
    val isPlaying: Boolean get() = audioPlayer.state == PlaybackState.PLAYING
    val isPaused: Boolean get() = audioPlayer.state == PlaybackState.PAUSED
    val totalDuration: Float get() = audioPlayer.totalDuration
    val hasLoadedTrack: Boolean get() = currentTrackData != null && audioPlayer.hasSession && bufferingTrackIndex.get() == -1
    val playbackMode: PlaybackMode get() = playlistManager.playbackMode
    val currentTrackIndex: Int get() = playlistManager.getCurrentTrackIndex()
    val playlistRevision: Int get() = playlistRevisionCounter.get()
    val currentMusicInfo: MusicInfo?
        get() = playlistManager.getTrack(currentTrackIndex).orElse(null)

    var volume: Float
        get() = audioPlayer.volume
        set(value) = runOnSoundEngine {
            audioPlayer.volume = value
            bumpUiState()
        }

    private fun rootMessage(throwable: Throwable?): String {
        var current = throwable ?: return "未知错误"
        while (current.cause != null) current = current.cause!!
        return current.message?.takeIf(String::isNotBlank) ?: current.javaClass.simpleName
    }

    companion object {
        private val logger = AcademyCraft.getLogger()
        private var instance: MusicPlayerBackend? = null

        fun init() {
            if (instance == null) {
                AlbumArtworkCache.init()
                instance = MusicPlayerBackend()
                NeoForge.EVENT_BUS.register(instance)
                OnlineMusicManager.init()
            }
        }

        fun getInstance(): MusicPlayerBackend {
            return checkNotNull(instance) { "MusicPlayerBackend not initialized" }
        }
    }
}
