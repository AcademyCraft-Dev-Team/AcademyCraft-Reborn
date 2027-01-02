package org.academy.internal.client.validation

import com.google.gson.Gson
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.textures.FilterMode
import net.minecraft.client.Minecraft
import org.academy.api.client.gui.environment.UiImageTexture
import net.minecraft.resources.Identifier
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.AcademyCraft
import org.academy.api.client.gui.command.ImageCircleDrawCommand
import org.academy.api.client.gui.dsl.add
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.environment.ResolvedTexture
import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.render.UploadResult
import org.academy.api.client.gui.state.UiState
import org.academy.api.client.gui.texture.IdentifierTextureSource
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.resources.R
import org.academy.internal.client.app.music.backend.AvatarCache
import org.academy.internal.client.app.music.backend.OnlineMusicManager.Provider
import org.academy.internal.client.app.music.ui.AvatarWidget
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture

class AvatarClientSmoke {
    private enum class Step(val color: Int = 0) {
        COLD, READY(RED), UNRELATED(RED), SWITCH, BLUE(BLUE_COLOR), LOGOUT, LATE_A, EARLY_B,
        ARRIVED(BLUE_COLOR), STALE(BLUE_COLOR), TOUCH(RED), FAIL, IDLE, RETRY, REATTACH(BLUE_COLOR), HOT(RED), REPLACE(
            BLUE_COLOR
        )
    }

    private val mc = Minecraft.getInstance()
    private val revision = UiState(0)
    private var url: String? = "Aa"
    private val pending = mutableMapOf<String, CompletableFuture<ByteArray>>()
    private val requests = mutableListOf<String>()
    private val evictions = mutableListOf<Identifier>()
    private lateinit var leastRecent: Identifier
    private var evictedReleases = 0
    private val cache = AvatarCache({ key ->
        requests += key
        CompletableFuture<ByteArray>().also { check(pending.put(key, it) == null) }
    }, Runnable::run, { id ->
        evictions.add(id)
        UiEnvironment.get().dynamicTextures.remove(id)
    }) { id, bytes -> stage(id, bytes.single() == 1.toByte()) }
    private val samples = mutableListOf<UiSampleWindow.Sample>()
    private val pixels = mutableMapOf<Pair<Step, Int>, IntArray>()
    private lateinit var roots: List<Root>
    private lateinit var original: UiImageTexture
    private var releases = 0
    private var first = 0L
    private var index = 0

    private fun stage(id: Identifier, red: Boolean) {
        val image = NativeImage(4, 4, false)
        for (y in 0..3) for (x in 0..3) image.setPixel(x, y, if (red) RED else BLUE_COLOR)
        val texture = UiImageTexture.create("avatar-$id", image)
        if (!::original.isInitialized) original = texture
        UiEnvironment.get().dynamicTextures.stage(id, ResolvedTexture(texture.textureView(), texture.sampler())) {
            if (texture === original) releases++
            texture.close()
            if (::leastRecent.isInitialized && id == leastRecent) {
                check(image.isClosed)
                evictedReleases++
            }
        }
    }

    private inner class Root(val number: Int) {
        val context = UiContext()
        val target = TextureTarget("Avatar-$number", 44, 44, GpuFormat.RGBA8_UNORM, null)
        var reads = 0
        val avatar = AvatarWidget(Provider.QQ, revision, cache) { reads++; url }
        val tree = FrameLayoutWidget().apply {
            add("avatar", avatar) { lp { size(22f, 22f) } }
            dispatchAttached()
        }
        var previous: ImageCircleDrawCommand? = null
        val id get() = (avatar.textureSource as IdentifierTextureSource).identifier

        fun draw(step: Step, recorder: UiSampleWindow.Recorder) {
            val packet = checkNotNull(context.record(tree, 0.0, 0.0, 0f, 22f, 22f, 2f, 44, 44))
            val command = packet.commands.single().command as ImageCircleDrawCommand
            val binding = command.textures.single()
            check(binding.sampler === RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR, false))
            check((id == R.textures.gui.app.music.icon) == (step.color == 0)) { "$step: $id" }
            check(binding.view === UiEnvironment.get().loadTexture(id))
            if (step == Step.UNRELATED || step == Step.STALE) check(command === previous)
            if (step != Step.COLD && step != Step.REATTACH) check(UiSampleWindow.Stage.LAYOUT !in recorder.nanos) { "$step layout" }
            if (step == Step.HOT) check(binding.view === original.textureView() && !binding.view.isClosed)
            if (step == Step.REPLACE) {
                check(previous!!.textures.single().view === original.textureView() && !original.textureView().isClosed)
                check(binding.view !== original.textureView() && releases == 0)
            }
            recorder.count("reads", reads.toLong())
            recorder.count("requests", requests.size.toLong())
            recorder.count("publication", cache.textureState.value.toLong())
            recorder.count("reused", if (previous === command) 1L else 0L)
            previous = command
            check(context.submit(target, true, packet) == UploadResult.CONSUMED)
            readUiPixels(target, 44, 44) { image ->
                check(pixels.put(step to number, image.pixels) == null)
                if (number == 0) image.writeToFile(Path.of("$step.png"))
            }
        }
    }

    private fun select(next: String?) {
        url = next
        revision.value++
    }

    private fun complete(key: String, red: Boolean) {
        check(checkNotNull(pending.remove(key)).complete(byteArrayOf(if (red) 1 else 0)))
    }

    @SubscribeEvent
    fun afterRender(@Suppress("unused") event: RenderFrameEvent.Post) {
        if (!mc.isGameLoadFinished || mc.gui.overlay() != null) return
        val frame = UiFrame.currentFrameId
        if (!::roots.isInitialized) {
            check(mc.level == null && Path.of("").toAbsolutePath().endsWith("build/ui-smoke/avatar"))
            first = frame
            roots = List(2) { Root(it) }
        }
        check(frame - first < 600) { "Avatar timeout: $index ${pixels.size} releases=$releases" }
        val step = Step.entries.getOrNull(index)
        if (step == null) {
            if (pixels.size != index * 2 || releases == 0 || evictedReleases == 0) return
            verify()
            NeoForge.EVENT_BUS.unregister(this)
            mc.stop()
            return
        }
        check(frame == first + index)
        when (step) {
            Step.UNRELATED -> revision.value++
            Step.SWITCH -> select("BB")
            Step.LOGOUT -> select(null)
            Step.LATE_A -> select("late")
            Step.EARLY_B -> select("early")
            Step.FAIL -> select("retry")
            Step.IDLE -> check(pending.isEmpty())
            Step.RETRY -> revision.value++
            Step.REATTACH -> roots.forEach {
                check(it.id == R.textures.gui.app.music.icon)
                val before = it.reads
                it.tree.dispatchAttached()
                check(it.reads == before + 1)
            }

            Step.TOUCH, Step.HOT -> select("Aa")
            else -> Unit
        }
        check(revision.subscriberCount == 2 && cache.textureState.subscriberCount == 2)
        val window = UiSampleWindow(frame, 1, traceDraws = true)
        for (root in roots) {
            val key = UiSampleWindow.Root("avatar", root.number.toString(), 1, 1, 0, output = step.name)
            window.record(frame, key) { root.draw(step, this) }
            if (root.number == 0) when (step) {
                Step.COLD -> complete("Aa", true)
                Step.SWITCH -> complete("BB", false)
                Step.BLUE -> leastRecent = root.id
                Step.EARLY_B -> complete("early", false)
                Step.ARRIVED -> complete("late", true)
                Step.FAIL -> check(pending.remove("retry")!!.cancel(false))
                Step.HOT -> stage(root.id, false)
                else -> Unit
            }
        }
        samples.addAll(window.samples())
        if (step == Step.RETRY || step == Step.REPLACE) {
            roots.forEach { it.tree.dispatchDetached() }
            check(revision.subscriberCount == 0 && cache.textureState.subscriberCount == 0)
            if (step == Step.RETRY) complete("retry", false)
            else roots.forEach {
                it.context.close()
                UiContext.retire(it.target::destroyBuffers)
            }
        }
        index++
    }

    private fun verify() {
        Files.newBufferedWriter(Path.of("avatar.json")).use { Gson().toJson(samples, it) }
        check(requests == listOf("Aa", "BB", "late", "early", "retry", "retry") && pending.isEmpty())
        check(releases == 1 && cache.textureState.value == 5)
        check(evictions == listOf(leastRecent) && evictedReleases == 1)
        check(UiEnvironment.get().dynamicTextures[leastRecent] == null)
        for (step in Step.entries) {
            val actual = pixels.getValue(step to 0)
            val reference = pixels.getValue(step to 1)
            check(actual.contentEquals(reference)) { "$step: roots differ at ${actual.indices.first { actual[it] != reference[it] }}" }
            check(actual.first() == 0 && actual.last() == 0 && actual.any { it != 0 })
            if (step.color == 0) check(actual.contentEquals(pixels.getValue(Step.COLD to 0)))
            else check(actual[22 * 44 + 22] == step.color) { "$step: ${actual[22 * 44 + 22].toHexString()}" }
        }
        AcademyCraft.getLogger()
            .info("UI_AVATAR_SMOKE_PASSED first={} readbacks={} releases={}", first, pixels.size, releases)
    }

    private companion object {
        const val RED = -65536
        const val BLUE_COLOR = -16776961
    }
}
