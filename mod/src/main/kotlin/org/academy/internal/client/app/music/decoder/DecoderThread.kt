package org.academy.internal.client.app.music.decoder

import org.academy.AcademyCraft
import org.lwjgl.system.MemoryUtil
import org.slf4j.Logger
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer
import java.util.concurrent.BlockingQueue
import java.util.concurrent.atomic.AtomicBoolean

class DecoderThread(
    private val stream: AudioStream,
    private val dataQueue: BlockingQueue<Any>,
    private val shutdown: AtomicBoolean,
    private val startFrame: Long
) : Runnable {
    private var pendingSeek: SeekComplete? = null
    private var finished = false

    @Synchronized
    fun seek(frame: Long): SeekComplete? {
        if (finished || shutdown.get()) return null
        return SeekComplete(frame).also { pendingSeek = it }
    }

    override fun run() {
        var pcmStagingBuffer: ByteBuffer? = null
        try {
            if (stream.channels <= 0) return
            performInitialSeek()
            pcmStagingBuffer = allocateStagingBuffer()
            executeDecodingLoop(pcmStagingBuffer)
        } catch (e: IOException) {
            logger.error("IO error during decoding", e)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            logger.warn("Interrupted")
        } finally {
            synchronized(this) { finished = true }
            cleanupResources(pcmStagingBuffer)
        }
    }

    private fun performInitialSeek() {
        if (startFrame > 0) stream.seek(startFrame)
    }

    private fun allocateStagingBuffer(): ByteBuffer {
        val bufferSizeInFrames = stream.sampleRate / 4
        val pcmBufferSize = bufferSizeInFrames * stream.channels * 2
        return MemoryUtil.memAlloc(pcmBufferSize)
    }

    private fun executeDecodingLoop(pcmStagingBuffer: ByteBuffer) {
        while (!shutdown.get()) {
            handlePendingSeek()

            if (Thread.currentThread().isInterrupted) break
            if (!processSingleFrame(pcmStagingBuffer)) {
                synchronized(this) {
                    if (pendingSeek == null) {
                        finished = true
                        return
                    }
                }
            }
        }
    }

    private fun handlePendingSeek() {
        val request = synchronized(this) { pendingSeek.also { pendingSeek = null } } ?: return
        stream.seek(request.frame)
        drain(dataQueue)
        if (!shutdown.get()) dataQueue.put(request)
    }

    private fun processSingleFrame(pcmStagingBuffer: ByteBuffer): Boolean {
        pcmStagingBuffer.clear()
        val channels = stream.channels
        val samplesRead = readFromStream(pcmStagingBuffer.asShortBuffer(), channels)

        if (samplesRead <= 0 || shutdown.get()) return false

        enqueueData(pcmStagingBuffer, samplesRead, channels)
        return true
    }

    private fun enqueueData(pcmStagingBuffer: ByteBuffer, samplesRead: Int, channels: Int) {
        pcmStagingBuffer.position(0).limit(samplesRead * channels * 2)

        val dataCopy = MemoryUtil.memAlloc(pcmStagingBuffer.remaining())
        var transferred = false
        try {
            dataCopy.order(ByteOrder.nativeOrder())
            dataCopy.put(pcmStagingBuffer).flip()
            if (!shutdown.get()) {
                dataQueue.put(dataCopy)
                transferred = true
            }
        } finally {
            if (!transferred) MemoryUtil.memFree(dataCopy)
        }
    }

    private fun cleanupResources(pcmStagingBuffer: ByteBuffer?) {
        if (pcmStagingBuffer != null) MemoryUtil.memFree(pcmStagingBuffer)
        try {
            stream.close()
        } finally {
            try {
                if (!shutdown.get()) dataQueue.put(PoisonPill)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } finally {
                if (shutdown.get()) drain(dataQueue)
            }
        }
    }

    private fun readFromStream(pcmShortBuffer: ShortBuffer, channels: Int): Int {
        pcmShortBuffer.clear()
        val framesToRead = pcmShortBuffer.capacity() / channels
        pcmShortBuffer.limit(framesToRead * channels)
        return stream.read(pcmShortBuffer)
    }

    object PoisonPill
    class SeekComplete(val frame: Long)

    companion object {
        internal fun drain(queue: BlockingQueue<Any>) {
            while (true) {
                val item = queue.poll() ?: return
                if (item is ByteBuffer) MemoryUtil.memFree(item)
            }
        }

        private val logger: Logger = AcademyCraft.getLogger()
    }
}
