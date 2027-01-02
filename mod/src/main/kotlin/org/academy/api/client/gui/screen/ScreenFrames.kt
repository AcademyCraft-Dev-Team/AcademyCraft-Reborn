package org.academy.api.client.gui.screen

import org.academy.api.client.gui.frame.UiFrameAccounting
import org.academy.api.client.gui.frame.UiFrameAccounting.Outcome
import org.academy.api.client.gui.render.UiRecording
import org.academy.api.client.gui.render.UploadResult
import java.util.concurrent.atomic.AtomicReference

internal class ScreenFrames {
    private val pending = AtomicReference<UiRecording?>()
    private var referenced: UiRecording? = null
    private var uploaded: UiRecording? = null
    private var invalidated = false
    private val accounting = UiFrameAccounting()

    fun publish(recording: UiRecording) {
        accounting.publish()
        if (pending.getAndSet(recording) != null) accounting.settle(Outcome.REPLACED)
    }

    fun invalidatePending() {
        if (uploaded != null) invalidated = true
        if (pending.getAndSet(null) != null) accounting.settle(Outcome.STALE)
    }

    fun discard(recording: UiRecording) {
        if (pending.compareAndSet(recording, null)) accounting.settle(Outcome.DISCARDED)
    }

    fun reference(recording: UiRecording, register: () -> Boolean): Boolean {
        if (referenced === recording) return register()
        if (!pending.compareAndSet(recording, null)) return false
        val registered = try {
            register()
        } catch (failure: Throwable) {
            accounting.settle(Outcome.FAILED)
            throw failure
        }
        if (!registered) {
            accounting.settle(Outcome.DISCARDED)
            return false
        }
        if (referenced != null) accounting.settle(Outcome.REPLACED)
        referenced = recording
        return true
    }

    fun submit(draw: (UiRecording) -> UploadResult) {
        upload(draw)
        beforeSampling({ true }) {}
    }

    fun upload(draw: (UiRecording) -> UploadResult) {
        val packet = referenced ?: return
        referenced = null
        val result = try {
            draw(packet)
        } catch (failure: Throwable) {
            accounting.settle(Outcome.FAILED)
            throw failure
        }
        when (result) {
            UploadResult.CONSUMED -> {
                if (uploaded != null) accounting.settle(Outcome.REPLACED)
                uploaded = packet
                invalidated = false
            }

            UploadResult.STALE -> accounting.settle(Outcome.STALE)
            UploadResult.FAILED, UploadResult.EMPTY -> accounting.settle(Outcome.FAILED)
        }
    }

    fun beforeSampling(accepts: (UiRecording) -> Boolean, clear: () -> Unit) {
        val packet = uploaded ?: return
        uploaded = null
        accounting.submit {
            if (!invalidated && accepts(packet)) return@submit Outcome.CONSUMED
            clear()
            Outcome.STALE
        }
    }

    fun finishFrame() {
        if (pending.getAndSet(null) != null) accounting.settle(Outcome.DISCARDED)
        if (referenced != null) accounting.settle(Outcome.STALE)
        if (uploaded != null) accounting.settle(Outcome.STALE)
        referenced = null
        uploaded = null
    }

    fun snapshot() = accounting.snapshot()
}
