package org.academy.api.client.gui.render

import com.mojang.blaze3d.buffers.Std140SizeCalculator
import com.mojang.blaze3d.buffers.Std140Builder
import com.google.common.io.Closer
import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.buffers.GpuBuffer
import com.mojang.blaze3d.buffers.GpuBufferSlice
import net.minecraft.client.renderer.DynamicUniformStorage
import net.minecraft.client.renderer.DynamicUniformStorage.DynamicUniform
import net.minecraft.client.renderer.Projection
import net.minecraft.client.renderer.ProjectionMatrixBuffer
import org.academy.api.client.gui.command.SubmittedCommand
import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.frame.UiSampleWindow.Companion.timed
import org.academy.api.client.gui.frame.UiSampleWindow.Stage
import org.academy.api.client.gui.layout.MeasureSpec
import org.academy.api.client.gui.render.BatchProcessor.UboUploader
import org.academy.api.client.gui.text.glyph.bitmap.GlyphStrikeCache
import org.academy.api.client.gui.widget.WidgetContainer
import org.academy.api.client.render.UniformPayload
import org.academy.api.client.render.post.BackdropBlurEngine
import org.academy.api.client.thread.MainThread
import org.academy.api.client.thread.RenderThread
import org.academy.api.client.thread.runOnRenderThread
import org.academy.api.common.util.UncheckedUtil
import org.joml.Matrix4f
import org.joml.Vector3f
import org.joml.Vector4f
import org.lwjgl.system.MemoryStack
import java.io.Closeable
import java.lang.ref.WeakReference
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal class UiRecording(
    val commands: List<SubmittedCommand>,
    val regions: List<BlurRegion>,
    val viewport: RenderViewport,
    val guiScale: Float,
    val frameId: Long,
    val surfaceId: String = "",
    val rootId: String = "",
    val rootGeneration: Long = 0L,
    val targetGeneration: Long = 0L,
    val resourceGeneration: Long = 0L
) {
    constructor(
        canvas: Canvas,
        guiScale: Float,
        frameId: Long,
        surfaceId: String = "",
        rootId: String = "",
        rootGeneration: Long = 0L,
        targetGeneration: Long = 0L,
        resourceGeneration: Long = 0L
    ) : this(
        canvas.commands.toList(), canvas.blurRegions.toList(), canvas.viewport, guiScale, frameId,
        surfaceId, rootId, rootGeneration, targetGeneration, resourceGeneration
    )
}

internal enum class UploadResult {
    CONSUMED,
    STALE,
    FAILED,
    EMPTY
}

internal class UiRecordingContract {
    val planCache = BatchProcessor.PlanCache()

    enum class TargetBinding { FIRST, SAME, REPLACED }

    private var boundTarget: Any? = null
    private var targetGeneration = 0L
    private var resourceGeneration = 0L
    private var activeRootGeneration = 0L

    @get:Synchronized
    val currentTargetGeneration: Long
        get() = targetGeneration

    @get:Synchronized
    val currentResourceGeneration: Long
        get() = resourceGeneration

    @Synchronized
    fun setActiveRootGeneration(generation: Long) {
        if (activeRootGeneration != generation) planCache.clear()
        activeRootGeneration = generation
    }

    @Synchronized
    fun invalidateTarget() {
        planCache.clear()
        targetGeneration++
        boundTarget = null
    }

    @Synchronized
    fun invalidateRoot() {
        planCache.clear()
        activeRootGeneration = 0L
    }

    @Synchronized
    fun invalidateResources() {
        planCache.clear()
        resourceGeneration++
    }

    @Synchronized
    fun bindTarget(target: Any): TargetBinding {
        val previous = boundTarget
        if (previous == null) {
            boundTarget = target
            return TargetBinding.FIRST
        }
        if (previous === target) return TargetBinding.SAME
        planCache.clear()
        boundTarget = target
        targetGeneration++
        return TargetBinding.REPLACED
    }

    @Synchronized
    fun accepts(
        recording: UiRecording,
        frameId: Long,
        targetWidth: Int,
        targetHeight: Int,
        allowTargetGenerationChange: Boolean
    ): Boolean {
        if (recording.frameId != frameId || recording.rootGeneration != activeRootGeneration) return false
        if (recording.resourceGeneration != resourceGeneration) return false
        if (recording.targetGeneration != targetGeneration &&
            !(allowTargetGenerationChange && recording.targetGeneration == targetGeneration - 1)
        ) return false
        return recording.viewport.width == targetWidth && recording.viewport.height == targetHeight
    }

    fun prepare(
        recording: UiRecording,
        commands: List<SubmittedCommand>,
        effects: List<BlurRegion>,
        mode: RenderMode,
        options: BatchProcessor.PlanningOptions,
        defaultRenderer: Boolean
    ): List<BatchProcessor.Segment> {
        val reusable = defaultRenderer && commands === recording.commands
        if (!reusable) planCache.clear()
        return BatchProcessor.prepare(
            commands,
            effects,
            mode,
            recording.viewport,
            options,
            if (reusable) planCache else null
        )
    }

    fun submit(
        recording: UiRecording?,
        target: Any,
        frameId: Long,
        width: Int,
        height: Int,
        clear: Boolean,
        clearTarget: () -> Unit,
        draw: (UiRecording) -> Boolean
    ): UploadResult {
        val replaced = bindTarget(target) == TargetBinding.REPLACED
        if (recording == null || !accepts(recording, frameId, width, height, replaced)) {
            planCache.clear()
            if (clear) clearTarget()
            return if (recording == null) UploadResult.EMPTY else UploadResult.STALE
        }
        val drawn = try {
            draw(recording)
        } catch (failure: Throwable) {
            planCache.clear()
            if (clear) runCatching { clearTarget() }.onFailure(failure::addSuppressed)
            throw failure
        }
        if (drawn && accepts(recording, frameId, width, height, replaced)) return UploadResult.CONSUMED
        planCache.clear()
        if (clear) clearTarget()
        return if (drawn) UploadResult.STALE else UploadResult.FAILED
    }
}

open class UiContext internal constructor(private val commandExecutor: CommandExecutor) {
    constructor() : this(CommandExecutor())

    internal var planningOptions = BatchProcessor.PlanningOptions()
    internal var compositionOptions = UiCompositor.Options()
    internal var cacheEmptyGlyphs = true
    var renderMode = RenderMode.NORMAL
        set(value) {
            if (field == value) return
            invalidateResources()
            field = value
        }

    private val pending = AtomicReference<UiRecording?>()

    @Volatile
    internal var onInvalidated: (() -> Unit)? = null

    private var performedRoot: WidgetContainer? = null
    private var performedRootGeneration = 0L
    private val recordingContract = UiRecordingContract()
    private val drawingCache = DrawingCache()

    private val closed = AtomicBoolean(false)
    private val closing = AtomicBoolean(false)

    private val dynamicUniformStorages: MutableMap<Class<out DynamicUniform>, DynamicUniformStorage<*>> =
        HashMap()
    private val uploader = object : UboUploader {
        override fun <T : DynamicUniform> upload(payload: UniformPayload<T>): GpuBufferSlice = uploadPayload(payload)
    }
    private val cancelRetiredResourcePolling = commandExecutor.pollAfterUpdate()
    private val items = ItemCommandResolver()
    private var resourceFrameId = -1L

    private var projectionMatrixBuffer: ProjectionMatrixBuffer? = null
    private val projection = Projection()
    private var dynamicTransformsUbo: GpuBuffer? = null

    init {
        instances.add(WeakReference(this))
        runOnRenderThread { initOnRenderThread() }
    }

    @MainThread
    fun perform(rootWidget: WidgetContainer, mouseX: Double, mouseY: Double, partialTick: Float) {
        val env = UiEnvironment.get()
        pending.set(
            record(
                rootWidget, mouseX, mouseY, partialTick,
                env.guiScaledWidth.toFloat(), env.guiScaledHeight.toFloat(), env.guiScale,
                env.physicalWidth, env.physicalHeight
            )
        )
    }

    @MainThread
    internal fun record(
        rootWidget: WidgetContainer,
        mouseX: Double,
        mouseY: Double,
        partialTick: Float,
        width: Float,
        height: Float,
        guiScale: Float,
        physicalWidth: Int,
        physicalHeight: Int,
        frameId: Long = UiFrame.currentFrameId,
        surfaceId: String = "",
        rootId: String = "",
        rootGeneration: Long = 0L,
        refreshPointer: Boolean = false,
        overlay: ((Canvas) -> Unit)? = null
    ): UiRecording? {
        if (closed.get() || closing.get()) return null
        if (physicalWidth <= 0 || physicalHeight <= 0 || width <= 0f || height <= 0f) return null

        if (performedRoot !== rootWidget) {
            recordingContract.planCache.clear()
            performedRoot = rootWidget
            performedRootGeneration++
            rootWidget.requestLayout()
        }

        if (rootWidget.isLayoutDirty || rootWidget.width != width || rootWidget.height != height) {
            timed(Stage.LAYOUT) {
                val widthSpec = MeasureSpec(MeasureSpec.Mode.EXACTLY, width)
                val heightSpec = MeasureSpec(MeasureSpec.Mode.EXACTLY, height)
                timed(UiSampleWindow.Detail.MEASURE) { rootWidget.measure(widthSpec, heightSpec) }
                rootWidget.layout(0f, 0f, width, height)
            }
        }

        if (refreshPointer) timed(Stage.INPUT) {
            rootWidget.dispatchEvent(MouseEvent.createMoveEvent(mouseX, mouseY))
        }
        val viewport = RenderViewport(physicalWidth, physicalHeight, width, height)
        val effectiveRootGeneration =
            if (rootGeneration == 0L) performedRootGeneration else rootGeneration
        recordingContract.setActiveRootGeneration(effectiveRootGeneration)
        val drawing = timed(Stage.RECORD) {
            drawingCache.record(
                rootWidget,
                effectiveRootGeneration,
                viewport,
                guiScale,
                renderMode,
                javaClass == UiContext::class.java,
                overlay
            ) { generateCommands(it, rootWidget, mouseX, mouseY, partialTick) }
        }
        UiSampleWindow.count("commands", drawing.commands.size)
        return UiRecording(
            drawing.commands, drawing.regions, viewport, guiScale, frameId,
            surfaceId, if (rootId.isEmpty()) rootWidget.name else rootId,
            effectiveRootGeneration,
            recordingContract.currentTargetGeneration, recordingContract.currentResourceGeneration
        )
    }

    @RenderThread
    fun upload(target: RenderTarget, clear: Boolean) {
        submit(target, clear, pending.getAndSet(null))
    }

    @RenderThread
    internal fun submit(
        target: RenderTarget,
        clear: Boolean,
        packet: UiRecording?,
        backdropBlur: BackdropBlurEngine? = null,
        acquireAbove: (() -> RenderTarget)? = null
    ): UploadResult {
        return recordingContract.submit(
            packet, target, UiFrame.currentFrameId,
            target.width, target.height, clear, { clearTarget(target) }
        ) { recording ->
            drawPrepared(target, recording, clear, acquireAbove, backdropBlur)
        }
    }

    internal fun invalidateTarget() {
        recordingContract.invalidateTarget()
        drawingCache.clear()
        clearPendingAsInvalidated()
    }

    internal fun invalidateRoot() {
        recordingContract.invalidateRoot()
        performedRoot = null
        drawingCache.clear()
        clearPendingAsInvalidated()
    }

    internal fun invalidateResources() {
        recordingContract.invalidateResources()
        drawingCache.clear()
        clearPendingAsInvalidated()
    }

    private fun clearPendingAsInvalidated() {
        pending.set(null)
        onInvalidated?.invoke()
    }

    @RenderThread
    private fun drawPrepared(
        target: RenderTarget,
        recording: UiRecording,
        clear: Boolean,
        acquireAbove: (() -> RenderTarget)?,
        backdropBlur: BackdropBlurEngine?
    ): Boolean {
        val targetView = target.colorTextureView ?: return false
        if (target.colorTexture == null) return false
        if (resourceFrameId != recording.frameId) {
            for (ubo in dynamicUniformStorages.values) ubo.endFrame()
            resourceFrameId = recording.frameId
        }
        val commands = timed(Stage.RESOLVE) { items.prepare(recording) }
        val effects = if (backdropBlur != null) recording.regions else emptyList()
        val viewport = recording.viewport
        val segments = GlyphStrikeCache.withEmptyCache(cacheEmptyGlyphs && renderMode == RenderMode.NORMAL) {
            recordingContract.prepare(
                recording,
                commands,
                effects,
                renderMode,
                planningOptions,
                javaClass == UiContext::class.java
            )
        }
        val options = if (renderMode == RenderMode.REFERENCE) UiCompositor.Options.REFERENCE else compositionOptions
        commandExecutor.beginFrame(renderMode)
        return UiCompositor.execute(segments, clear, { batches, above ->
            val color = if (above) {
                val overlay = acquireAbove?.invoke() ?: return@execute false
                if (overlay.colorTexture === target.colorTexture) return@execute false
                clearTarget(overlay)
                overlay.colorTextureView ?: return@execute false
            } else targetView
            val matrices = projectionMatrixBuffer ?: return@execute false
            val transforms = dynamicTransformsUbo ?: return@execute false
            projection.setupOrtho(0f, 1f, viewport.logicalWidth, viewport.logicalHeight, true)
            val slice = matrices.getBuffer(projection)
            commandExecutor.executePlan(batches, uploader, color, slice, transforms, viewport)
            if (above) UiCompositor.blitSource(targetView, color)
            true
        }, { group ->
            UiCompositor.applyBlurRegions(
                targetView,
                group,
                checkNotNull(backdropBlur),
                viewport,
                recording.guiScale,
                options
            )
        }, viewport, options.directForeground) { clearTarget(target) }
    }

    @RenderThread
    internal fun clearTarget(target: RenderTarget) {
        val colorTexture = target.getColorTexture() ?: return
        RenderSystem.getDevice().createCommandEncoder().clearColorTexture(colorTexture, Vector4f(0f))
    }

    companion object {
        private val instances = CopyOnWriteArrayList<WeakReference<UiContext>>()

        internal fun identityTransforms(stack: MemoryStack): ByteBuffer {
            val size = Std140SizeCalculator().putMat4f().putVec4().putVec3().putMat4f().get()
            val builder = Std140Builder.onStack(stack, size)
            val identityMatrix = Matrix4f()
            builder.putMat4f(identityMatrix)
            builder.putVec4(1.0f, 1.0f, 1.0f, 1.0f)
            builder.putVec3(0.0f, 0.0f, 0.0f)
            builder.putMat4f(identityMatrix)
            return builder.get()
        }

        fun retire(resource: AutoCloseable) = UiRetirementQueue.shared.retire(resource)

        @JvmStatic
        @RenderThread
        fun shutdown() {
            Closer.create().use { resources ->
                resources.register(Closeable(UiRetirementQueue.shared::shutdown))
                resources.register(Closeable(UiEnvironment.get().dynamicTextures::close))
                for (reference in instances.asReversed()) {
                    val context = reference.get() ?: continue
                    resources.register(Closeable(context::closeOnRenderThread))
                }
            }
        }

        internal fun invalidateAllResources() {
            val failures = org.academy.internal.client.gui.UiFailures()
            instances.removeIf { it.get() == null }
            for (reference in instances) {
                val context = reference.get() ?: continue
                failures.attempt { context.invalidateResources() }
            }
            failures.throwIfAny()
        }
    }

    open fun generateCommands(
        context: Canvas, rootWidget: WidgetContainer, mouseX: Double, mouseY: Double, partialTick: Float
    ) {
        context.pose().pushPose()
        run {
            context.pose().translate(rootWidget.x, rootWidget.y)
            context.pose().translate(rootWidget.translationX, rootWidget.translationY)
            context.drawWidget(rootWidget)
        }
        context.pose().popPose()
    }

    private fun <T : DynamicUniform> uploadPayload(
        payload: UniformPayload<T>
    ): GpuBufferSlice {
        return getOrCreateUbo(payload.type, payload.size).writeUniform(payload.data)
    }

    @RenderThread
    private fun <T : DynamicUniform> getOrCreateUbo(
        uboClass: Class<T>, size: Int
    ): DynamicUniformStorage<T> {
        return UncheckedUtil.uncheckedCast<DynamicUniformStorage<T>>(
            dynamicUniformStorages.computeIfAbsent(
                uboClass
            ) { _ ->
                DynamicUniformStorage<DynamicUniform>(
                    uboClass.getSimpleName() + "_UBO", size,
                    2
                )
            })
    }

    @RenderThread
    private fun initOnRenderThread() {
        projectionMatrixBuffer = ProjectionMatrixBuffer("ac_ui")
        val device = RenderSystem.getDevice()
        val uboUsage = GpuBuffer.USAGE_UNIFORM or GpuBuffer.USAGE_COPY_DST

        MemoryStack.stackPush().use { memoryStack ->
            dynamicTransformsUbo = device.createBuffer(
                { "UI DynamicTransforms UBO" }, uboUsage, identityTransforms(memoryStack)
            )
        }
    }

    fun close() {
        if (closed.get() || !closing.compareAndSet(false, true)) return
        runOnRenderThread { closeOnRenderThread() }
    }

    fun closeOnRenderThread() {
        if (!closed.compareAndSet(false, true)) return
        cancelRetiredResourcePolling()
        projectionMatrixBuffer?.let(::retire)
        dynamicTransformsUbo?.let(::retire)
        retire(commandExecutor)
        dynamicUniformStorages.values.forEach(::retire)
        dynamicUniformStorages.clear()
        performedRoot = null
        drawingCache.clear()
        recordingContract.planCache.clear()
        instances.removeIf { it.get() == null || it.get() === this }
        closing.set(false)
        items.use { clearPendingAsInvalidated() }
    }

}
