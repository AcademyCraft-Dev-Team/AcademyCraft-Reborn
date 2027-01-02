package org.academy.internal.client.hud

import com.mojang.blaze3d.pipeline.RenderTarget
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.ChatScreen
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.text.model.Ellipsize
import org.academy.api.client.gui.widget.Widget
import org.academy.api.client.hud.HudLayout
import org.academy.internal.client.app.music.backend.MusicPlayerBackend
import org.academy.internal.client.app.music.ui.MusicApp

internal object MusicPlaybackHud {
    private val ui = UiContext()
    private val region = HudLayout.Region.MUSIC
    private val lineWidth = region.nominalWidth - 10f
    val root = standaloneFrame {}
    private val panel = root.frame("music") {
        lp {
            size(region.nominalWidth, region.nominalHeight)
            gravity(Gravity.TOP_LEFT)
        }

        origin = 0f
        fill(0x90000000.toInt(), "background") { lp { matchParent() } }
    }
    private val title = panel.text("", "title") {
        lp {
            size(lineWidth, 11f)
            margin(5f, 2f, 0f, 0f)
        }

        gravity = Gravity.CENTER_LEFT
        ellipsize = Ellipsize.END
    }
    private val track = panel.frame("progress") {
        lp {
            size(lineWidth, 1.5f)
            margin(5f, 14f, 0f, 0f)
        }

        fill(0x40FFFFFF, "rail") { lp { matchParent() } }
    }
    private val played = track.fill(-1, "played") {
        lp { matchParent() }

        origin = 0f
    }
    private val time = panel.text("", "time") {
        lp {
            size(lineWidth, 10f)
            margin(5f, 17f, 0f, 0f)
        }

        gravity = Gravity.CENTER_LEFT
        textSize = 7f
    }
    private var lastElapsed = -1
    private var lastDuration = -1

    @Volatile
    private var active = false

    fun init() {
        root.dispatchAttached()
    }

    fun perform(mouseX: Double, mouseY: Double, partialTick: Float) {
        val mc = Minecraft.getInstance()
        val progress = MusicPlayerBackend.getInstance().progress
        if (mc.player == null || progress == null || region.hidden) {
            active = false
            return
        }
        val rect = region.rect()
        panel.translationX = rect.x
        panel.translationY = if (mc.gui.screen() is ChatScreen) {
            minOf(rect.y, mc.window.guiScaledHeight - rect.height - 20f)
        } else rect.y
        panel.scaleX = region.scaleXY
        panel.scaleY = region.scaleXY
        if (title.text != progress.title) title.text = progress.title
        val known = progress.duration > 0f
        track.visibility = if (known) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
        if (known) played.scaleX = progress.elapsed / progress.duration
        val elapsed = progress.elapsed.toInt()
        val duration = if (known) progress.duration.toInt() else -1
        if (lastElapsed != elapsed || lastDuration != duration) {
            lastElapsed = elapsed
            lastDuration = duration
            val position = MusicApp.formatTime(progress.elapsed)
            time.text = if (known) position + " / " + MusicApp.formatTime(progress.duration) else position
        }
        ui.perform(root, mouseX, mouseY, partialTick)
        active = true
    }

    fun render(target: RenderTarget) {
        if (active) ui.upload(target, false)
    }
}
