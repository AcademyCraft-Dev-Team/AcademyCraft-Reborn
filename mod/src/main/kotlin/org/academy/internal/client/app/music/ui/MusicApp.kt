package org.academy.internal.client.app.music.ui

import com.mojang.blaze3d.platform.InputConstants
import kotlin.math.min
import kotlin.math.roundToInt
import net.minecraft.client.Minecraft
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.packs.resources.ResourceManagerReloadListener
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent
import org.academy.AcademyCraft
import org.academy.api.client.app.App
import org.academy.api.client.gui.animation.EasingFunctions
import org.academy.api.client.gui.animation.ObjectAnimator
import org.academy.api.client.gui.animation.ValueAnimator
import org.academy.api.client.gui.command.DrawCommand
import org.academy.api.client.gui.command.ImageCircleDrawCommand
import org.academy.api.client.gui.drawable.ColorDrawable
import org.academy.api.client.gui.drawable.StateListDrawable
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.gui.event.EventType
import org.academy.api.client.gui.event.InputEvent
import org.academy.api.client.gui.event.KeyEvent
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.state.UiState
import org.academy.api.client.gui.state.bindState
import org.academy.api.client.gui.text.model.Ellipsize
import org.academy.api.client.gui.texture.IdentifierTextureSource
import org.academy.api.client.gui.widget.*
import org.academy.api.client.gui.widget.SeekBarWidget.OnSeekBarChangeListener
import org.academy.api.client.hud.terminal.TerminalHud
import org.academy.api.client.render.gpu.FilterMode
import org.academy.api.client.render.gpu.GpuSampler
import org.academy.api.client.render.gpu.GpuTextureView
import org.academy.api.client.resources.R
import org.academy.api.client.resources.R.textures.gui.app.music as MusicIcons
import org.academy.api.client.resources.R.textures.gui.icon as Icons
import org.academy.api.common.util.L10n
import org.academy.internal.client.app.music.backend.*
import org.academy.internal.client.app.music.common.PlaybackController
import org.academy.internal.client.app.music.common.PlaybackMode
import org.academy.internal.client.app.music.data.MusicInfo
import org.academy.internal.client.app.music.session.JukeboxSessionController
import org.academy.internal.client.app.music.session.MusicPlaybackSession
import org.academy.internal.client.app.music.session.RoomSessionController
import org.academy.internal.client.app.music.session.SharedAccountClient
import org.academy.internal.common.music.PlaybackTimeline
import org.academy.internal.common.music.SharedTrackEntry
import org.academy.internal.common.network.MusicJukeboxPackets

internal class AvatarWidget(
    private val provider: OnlineMusicManager.Provider,
    revision: UiState<Int> = OnlineMusicManager.revisionState,
    private val cache: AvatarCache = AccountAvatarCache.cache,
    private val url: () -> String? = { OnlineMusicManager.accountAvatarUrl(provider) }
) : CircleImageWidget(R.textures.gui.app.music.icon) {
    override val stableImage = true
    private val avatar = AvatarSelection(R.textures.gui.app.music.icon) { setTexture(it) }

    init {
        setSampler(FilterMode.LINEAR, false)
        bindState(revision) { refreshAvatar() }
        bindState(cache.textureState) { refreshAvatar() }
    }

    private fun refreshAvatar() {
        avatar.refresh(url()) { cache.textureFor(provider, it) }
    }
}

@EventBusSubscriber(Dist.CLIENT)
object MusicApp : App {
    internal fun formatTime(totalSeconds: Float): String {
        if (totalSeconds.isNaN() || totalSeconds < 0) return "00:00"
        return "%02d:%02d".format((totalSeconds / 60).toInt(), (totalSeconds % 60).toInt())
    }

    @SubscribeEvent
    fun registerSearchTextures(event: RegisterClientReloadListenersEvent) {
        event.registerReloadListener(ResourceManagerReloadListener {
            val textures = Minecraft.getInstance().textureManager
            textures.getTexture(MusicIcons.play)
            textures.getTexture(Icons.add)
        })
    }

    override fun createContext(): WidgetContext {
        return Context()
    }

    override fun name(): String {
        return L10n["app.academy.music_player.name"]
    }

    override fun icon(): ResourceLocation {
        return MusicIcons.icon
    }

    private enum class ViewMode {
        NORMAL,
        SETTINGS,
        ROOM,
        JUKEBOX
    }

    private class Context : WidgetContext {
        private enum class Source { QUEUE, PRESETS, MINE, SEARCH, REQUESTS, INVITES }

        private val controls = MusicControls()
        private val backend = MusicPlayerBackend.getInstance()
        private val queries = mutableMapOf<ViewMode, String>()
        private val searches = ViewMode.entries.associateWith { OnlineMusicManager.Search() }
        private val sources = mutableMapOf(ViewMode.NORMAL to Source.MINE)
        private val offsets = mutableMapOf<Pair<ViewMode, Source>, Float>()
        private val source get() = sources[viewMode] ?: Source.QUEUE
        private val room get() = RoomSessionController.roomState
        private val broadcast get() = JukeboxSessionController.state
        private var viewMode = ViewMode.NORMAL
        private var settingsFrom = ViewMode.NORMAL
        private var managing = false
        private var confirmation: String? = null
        private var inviting = false
        private var leaving = false
        private var sharedAccountHint = ""
        private lateinit var pages: FrameLayoutWidget
        private lateinit var player: LinearLayoutWidget
        private lateinit var library: FrameLayoutWidget
        private lateinit var top: FrameLayoutWidget
        private lateinit var menu: FrameLayoutWidget
        private var input: TextInputWidget? = null
        private var roomCode: String? = null
        private var currentProvider = OnlineMusicManager.selectedProvider
        private var lastListKey: Any? = null
        private var lastHeaderKey: Any? = null
        private val submissions = mutableMapOf<String, Long>()
        private val feedback = UiState("")

        private fun label(key: String) = L10n["app.academy.music_player.$key"]

        private fun WidgetContainer.tool(
            name: String, texture: ResourceLocation, hint: String, width: Float = 22f, action: () -> Unit
        ) = add(name, controls.icon(texture, hint, width, action))

        private fun WidgetContainer.line(
            value: String, lineWidth: Float = 0f, size: Float = 7f, name: String = nextChildName("text")
        ) =
            text(value, name) {
                lp {
                    size(lineWidth, 20f)
                    if (lineWidth == 0f) weight(1f)
                }

                gravity = Gravity.CENTER_LEFT
                textSize = size
                ellipsize = Ellipsize.MARQUEE
                marqueeFadeSize = 4f
            }

        private val vinyl = createVinyl()
        private var lastVinylArtwork: ResourceLocation? = null
        private val rot: ObjectAnimator = ObjectAnimator
            .ofFloat(
                { vinyl.rotation },
                { rotation ->
                    vinyl.rotation = rotation
                },
                360f
            )
            .setDuration(R.ui.music_player.vinyl_rotation_ms)
            .setInterpolator(EasingFunctions.LINEAR)
            .apply {
                repeatMode = ValueAnimator.RESTART
                repeatCount = ValueAnimator.INFINITE
            }

        override fun get(): Widget {
            val root = object : FrameLayoutWidget() {
                override fun dispatchEvent(event: InputEvent) {
                    if (event.type == EventType.MOUSE_SCROLLED) {
                        controls.cancel()
                        if (confirmation != null) {
                            confirmation = null
                            renderList()
                        }
                        if (menu.isVisible()) {
                            event.consume()
                            return
                        }
                    }
                    if (event is KeyEvent && event.type == EventType.KEY_PRESSED &&
                        event.keyCode == InputConstants.KEY_ESCAPE && menu.isVisible()
                    ) {
                        hideMenu()
                        event.consume()
                        return
                    }
                    super.dispatchEvent(event)
                    if (event is KeyEvent && !event.isConsumed && event.type == EventType.KEY_PRESSED &&
                        event.keyCode == InputConstants.KEY_ESCAPE && (managing || confirmation != null || inviting || leaving)
                    ) {
                        resetActions()
                        refresh(true)
                        event.consume()
                    }
                }
            }
            return root.apply {
                lp { matchParent() }

                lateinit var choices: LinearLayoutWidget

                column("root") {
                    lp {
                        matchParent()
                        paddingHorizontal(2f)
                    }

                    top = frame {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            height(20f)
                        }
                    }

                    fill(R.ui.terminal_hud.primary_color, "line_split") {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            height(1f)
                            margin(0f, 1f, 0f, 2f)
                        }
                    }

                    pages = add("pages", object : FrameLayoutWidget() {
                        override fun renderChildren(context: Canvas) {
                            if (!menu.isVisible()) {
                                super.renderChildren(context)
                                return
                            }
                            val left = choices.getAbsoluteX() - getAbsoluteX()
                            val bottom = choices.getAbsoluteY() + choices.height - getAbsoluteY()
                            context.clipRect(0f, 0f, left, bottom)
                            super.renderChildren(context)
                            context.disableScissor()
                            context.clipRect(0f, bottom, width, height)
                            super.renderChildren(context)
                            context.disableScissor()
                        }
                    }) {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            height(0f)
                            weight(1f)
                        }

                        player = add("personal", createNormalView())
                    }
                }

                menu = frame("menu") {
                    lp { matchParent() }

                    visibility = Widget.Visibility.GONE
                    add("outside", controls.button { hideMenu() }) {
                        lp { matchParent() }

                        background = null
                    }

                    choices = column("choices", spacing = 2f) {
                        lp {
                            size(78f, 68f)
                            gravity(Gravity.TOP_RIGHT)
                            margin(0f, 23f, 2f, 0f)
                            padding(2f, 2f)
                        }

                        background = ColorDrawable(0x5F1F1F1F)
                        for ((mode, title) in listOf(
                            ViewMode.ROOM to "room.title",
                            ViewMode.JUKEBOX to "jukebox.title",
                            ViewMode.SETTINGS to "settings.title"
                        )) {
                            add(mode.name, controls.button { navigate(mode) }) {
                                lp { size(74f, 20f) }

                                text(label(title)) {
                                    lp { matchParent() }

                                    gravity = Gravity.CENTER
                                    textSize = 7f
                                }
                            }
                        }
                    }
                }

                controls.install(this)

                buildBar()

                bindState(RoomSessionController.roomStateUi) {
                    if (roomCode != room?.roomCode) {
                        roomCode = room?.roomCode
                        sources.remove(ViewMode.ROOM)
                        offsets.keys.removeIf { it.first == ViewMode.ROOM }
                        if (viewMode == ViewMode.ROOM) {
                            feedback.value = ""
                            resetActions()
                            buildBar()
                            refresh(true)
                        }
                    }
                    if (viewMode == ViewMode.ROOM || viewMode == ViewMode.JUKEBOX) refresh()
                }

                bindState(JukeboxSessionController.jukeboxStateUi) {
                    if (viewMode == ViewMode.JUKEBOX) refresh()
                }

                bindState(SharedAccountClient.accountUi) {
                    if (viewMode == ViewMode.JUKEBOX && source == Source.PRESETS) refresh()
                }

                bindState(OnlineMusicManager.revisionState) {
                    if (currentProvider != OnlineMusicManager.selectedProvider) {
                        currentProvider = OnlineMusicManager.selectedProvider
                        searches.values.forEach {
                            it.generation++
                            it.results = emptyList()
                            it.message = ""
                        }
                    }
                    refresh()
                }

                bindState(backend.uiState) { if (source == Source.MINE) refresh() }
            }
        }

        private fun hideMenu() {
            menu.visibility = Widget.Visibility.GONE
            controls.cancel()
        }

        private fun resetActions() {
            managing = false
            confirmation = null
            inviting = false
            leaving = false
            controls.cancel()
        }

        private fun navigate(mode: ViewMode) {
            hideMenu()
            if (viewMode == mode) return
            if (mode == ViewMode.SETTINGS) settingsFrom = viewMode
            resetActions()
            feedback.value = ""
            pages.removeChild("secondary")
            viewMode = mode
            player.visibility = if (mode == ViewMode.NORMAL) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
            buildBar()
            if (mode == ViewMode.SETTINGS) pages.add("secondary", createSettingsView())
            refresh(true)
            when (mode) {
                ViewMode.ROOM -> RoomSessionController.requestRoomList()
                ViewMode.JUKEBOX -> JukeboxSessionController.requestState()
                else -> Unit
            }
        }

        private fun buildBar() {
            val page = viewMode
            val lobby = page == ViewMode.ROOM && room == null
            input = null
            top.replace("bar", standaloneRow(2f) {
                lp { matchParent() }

                tool("back", Icons.arrow, label("settings.back"), 20f) {
                    when (page) {
                        ViewMode.NORMAL -> TerminalHud.INSTANCE.closeApp()
                        ViewMode.SETTINGS -> navigate(settingsFrom)
                        else -> navigate(ViewMode.NORMAL)
                    }
                }
                if (page == ViewMode.SETTINGS) {
                    line(label("settings.title"), size = 8f).gravity = Gravity.CENTER
                } else {
                    if (page != ViewMode.NORMAL) {
                        line(label(if (page == ViewMode.ROOM) "room.title" else "jukebox.title"), 52f, 8f)
                    }
                    fun submit(value: String) {
                        val query = value.trim()
                        if (query.isEmpty()) return
                        if (lobby) RoomSessionController.createRoom(query)
                        else {
                            offsets.remove(page to Source.SEARCH)
                            OnlineMusicManager.search(query, searches.getValue(page))
                            select(Source.SEARCH, true)
                        }
                    }

                    input = textBox(64, "query") {
                        lp {
                            size(0f, 20f)
                            padding(3f, 0f)
                            weight(1f)
                        }

                        gravity = Gravity.CENTER_VERTICAL
                        hintTextColor = 0xBCFFFFFF.toInt()
                        hint = label(if (lobby) "room_name" else "search_hint")
                        if (!lobby) {
                            text = queries[page].orEmpty()
                            setOnTextChanged { queries[page] = it }
                        }
                        enter { submit(it) }
                        clearOnEnter(false)
                    }
                    tool(
                        "submit", if (lobby) Icons.add else Icons.search,
                        label(if (lobby) "room.create" else "search"), 32f
                    ) { submit(input?.text.orEmpty()) }
                }
                tool("more", Icons.more, label("more"), 20f) {
                    controls.cancel()
                    menu.visibility = Widget.Visibility.VISIBLE
                }
            })
        }

        private fun select(next: Source, reset: Boolean = false) {
            if (source == next && !reset) return
            resetActions()
            sources[viewMode] = next
            feedback.value = ""
            refresh(true)
            if (next == Source.PRESETS) SharedAccountClient.requestPlaylist()
        }

        fun createNormalView(): LinearLayoutWidget = standaloneRow(4f) {
            lp {
                sizeMode(SizeMode.MATCH_PARENT)
            }

            library = frame {
                lp {
                    width(128f)
                    heightMode(SizeMode.MATCH_PARENT)
                }
            }

            frame {
                lp {
                    heightMode(SizeMode.MATCH_PARENT)
                    weight(1f)
                }

                text("", "feedback") {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(16f)
                    }

                    gravity = Gravity.CENTER
                    textSize = 6f
                    ellipsize = Ellipsize.MARQUEE
                    bindState(feedback) { text = it }
                }

                add("vinyl", vinyl) {
                    lp {
                        size(R.ui.music_player.vinyl_size, R.ui.music_player.vinyl_size)
                        margin(0f, 0f, 0f, 32f)
                        gravity(Gravity.CENTER)
                    }

                    sampler(FilterMode.NEAREST, false)
                }

                updateVinylIcon()
                updateRot()

                column("area_info") {
                    lp {
                        size(R.ui.music_player.info_area_width, 60f)
                        margin(0f, 0f, 0f, 4f)
                        gravity(Gravity.CENTER_BOTTOM)
                    }

                    add("meta", LinearLayoutWidget()) {
                        lp {
                            sizeMode(SizeMode.MATCH_PARENT, SizeMode.WRAP_CONTENT)
                        }

                        orientation = Orientation.VERTICAL

                        val titleText = text("", "title") {
                            lp {
                                widthMode(SizeMode.MATCH_PARENT)
                                gravity(Gravity.CENTER)
                            }

                            ellipsize = Ellipsize.MARQUEE
                            marqueeFadeSize = 6f
                            gravity = Gravity.CENTER
                        }

                        val artistText = text("", "artist") {
                            lp {
                                widthMode(SizeMode.MATCH_PARENT)
                                gravity(Gravity.CENTER)
                            }

                            textSize = 6f
                            ellipsize = Ellipsize.MARQUEE
                            marqueeFadeSize = 6f
                            gravity = Gravity.CENTER
                        }

                        val updateMetadata: Widget.(Int) -> Unit = {
                            val mi = MusicPlayerBackend.getInstance().currentMusicInfo
                            val shared = sharedTimeline()?.entry()
                            titleText.text = shared?.title() ?: mi?.name ?: ""
                            artistText.text = shared?.artist() ?: mi?.subtitle ?: ""
                        }
                        bindState(MusicPlayerBackend.getInstance().uiState, updateMetadata)
                        bindState(RoomSessionController.roomStateUi, updateMetadata)
                        bindState(JukeboxSessionController.jukeboxStateUi, updateMetadata)
                    }

                    row("area_info_progress", spacing = 4f) {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            height(12f)
                        }

                        add("time_current", TextWidget("00:00").apply {
                            setFrameUpdate {
                                text = formatTime(playbackPosition())
                                true
                            }
                        }) {
                            lp {
                                width(0f)
                                gravity(Gravity.CENTER)
                                weight(1f)
                            }

                            gravity = Gravity.CENTER
                        }

                        add("bar_progress_play", createPlayProgressBar())

                        add("duration_music", TextWidget("00:00").apply {
                            setFrameUpdate {
                                text = formatTime(playbackDuration())
                                true
                            }
                        }) {
                            lp {
                                width(0f)
                                gravity(Gravity.CENTER)
                                weight(1f)
                            }

                            gravity = Gravity.CENTER
                        }
                    }

                    row("area_control", spacing = 4f) {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            height(20f)
                        }

                        frame {
                            lp {
                                width(0f)
                                heightMode(SizeMode.MATCH_PARENT)
                                weight(1f)
                            }

                            val mode = tool("mode", getPlaybackModeIcon(), label("mode"), 20f) {
                                backend.cyclePlaybackMode()
                            }
                            mode.lp { gravity(Gravity.CENTER_RIGHT) }
                            mode.bindState(backend.uiState) { mode.glyph?.setTexture(getPlaybackModeIcon()) }
                        }
                        tool("previous", MusicIcons.previous, label("previous"), 20f) {
                            previousTrack()
                        }
                        val play = tool("play_pause", MusicIcons.play, label("action.play"), 20f, ::togglePlayback)
                        val updatePlay: Widget.(Int) -> Unit = {
                            val playing = isPlaying
                            play.changeIcon(
                                if (playing) MusicIcons.pause else MusicIcons.play,
                                label(if (playing) "pause" else "action.play")
                            )
                        }
                        play.bindState(backend.uiState, updatePlay)
                        play.bindState(RoomSessionController.roomStateUi, updatePlay)
                        play.bindState(JukeboxSessionController.jukeboxStateUi, updatePlay)
                        tool("next", MusicIcons.next, label("next"), 20f) {
                            nextTrack()
                        }

                        frame {
                            lp {
                                width(0f)
                                heightMode(SizeMode.MATCH_PARENT)
                                weight(1f)
                            }

                            add("area_volume", createVolumeArea())
                        }
                    }
                }
            }
        }

        private fun createSettingsView(): ScrollPanelWidget {
            return ScrollPanelWidget(Orientation.VERTICAL).apply {
                lp {
                    sizeMode(SizeMode.MATCH_PARENT)
                }

                setContent(standaloneColumn(spacing = 2f) {
                    lp {
                        sizeMode(SizeMode.MATCH_PARENT, SizeMode.WRAP_CONTENT)
                        padding(2f, 2f)
                    }

                    add("provider", createProviderPanel())
                    add("account", createAccountPanel())
                    add("account_shared", createSharedAccountPanel())
                    add("status", createStatusLine())
                })
            }
        }

        private fun createProviderPanel(): FrameLayoutWidget {
            return standaloneFrame {
                lp {
                    sizeMode(SizeMode.MATCH_PARENT, SizeMode.WRAP_CONTENT)
                }

                radioGroup("segments") {
                    lp {
                        sizeMode(SizeMode.MATCH_PARENT, SizeMode.WRAP_CONTENT)
                        padding(2f)
                    }

                    orientation = Orientation.HORIZONTAL
                    spacing = 2f

                    val qq = add("qq", createProviderSegment(OnlineMusicManager.Provider.QQ)) {
                        lp {
                            weight(1f)
                        }
                    }

                    val netease = add("netease", createProviderSegment(OnlineMusicManager.Provider.NETEASE)) {
                        lp {
                            weight(1f)
                        }
                    }

                    selectButton(
                        if (OnlineMusicManager.selectedProvider == OnlineMusicManager.Provider.QQ)
                            qq else netease
                    )
                }
            }
        }

        private fun createProviderSegment(provider: OnlineMusicManager.Provider) = RadioButtonWidget().apply {
            lp {
                height(R.ui.music_player.row_height)
            }

            background = StateListDrawable().apply {
                addState(Widget.SELECTED, ColorDrawable(0x18FFFFFF))
                addState(Widget.HOVERED, ColorDrawable(0x0CFFFFFF))
                setDefault(ColorDrawable(0))
            }

            onClick { OnlineMusicManager.selectProvider(provider) }

            val labelText = when (provider) {
                OnlineMusicManager.Provider.QQ -> L10n["app.academy.music_player.provider.qq"]
                OnlineMusicManager.Provider.NETEASE -> L10n["app.academy.music_player.provider.netease"]
            }

            text(labelText, "text") {
                lp {
                    matchParent()
                    gravity(Gravity.CENTER)
                }
            }
        }

        private fun createAccountPanel(): FrameLayoutWidget {
            return standaloneFrame {
                lp {
                    sizeMode(SizeMode.MATCH_PARENT, SizeMode.WRAP_CONTENT)
                }

                add("content", FrameLayoutWidget()) {
                    lp {
                        sizeMode(SizeMode.MATCH_PARENT, SizeMode.WRAP_CONTENT)
                    }

                    fun rebuild() {
                        clearChildren()
                        add("card", buildAccountCard()) {
                            lp {
                                sizeMode(SizeMode.MATCH_PARENT, SizeMode.WRAP_CONTENT)
                                padding(4f, 4f)
                            }
                        }
                    }

                    bindState(OnlineMusicManager.revisionState) { rebuild() }
                }
            }
        }

        private fun buildAccountCard(): Widget {
            val state = OnlineMusicManager.loginState
            if (state == OnlineMusicManager.LoginState.FETCHING
                || state == OnlineMusicManager.LoginState.WAITING
                || state == OnlineMusicManager.LoginState.EXPIRED
                || state == OnlineMusicManager.LoginState.FAILED
            ) return buildLoginFlowCard()
            return if (OnlineMusicManager.isLoggedIn()) buildLoggedInCard() else buildLoggedOutCard()
        }

        private fun buildLoggedOutCard(): LinearLayoutWidget {
            return standaloneRow(spacing = 6f) {
                lp {
                    sizeMode(SizeMode.MATCH_PARENT)
                }

                image(MusicIcons.icon, "icon") {
                    lp {
                        size(20f, 20f)
                        gravity(Gravity.CENTER)
                    }

                    sampler(FilterMode.LINEAR, false)
                    setColor(0.65f, 0.65f, 0.65f)
                }

                column("text") {
                    lp {
                        heightMode(SizeMode.MATCH_PARENT)
                        weight(1f)
                    }

                    text(L10n["app.academy.music_player.account.not_logged_in"], "title") {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            height(10f)
                            gravity(Gravity.CENTER_LEFT)
                        }

                        gravity = Gravity.CENTER_LEFT
                    }

                    text(L10n["app.academy.music_player.account.not_logged_in_hint"], "hint") {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            height(9f)
                            gravity(Gravity.CENTER_LEFT)
                        }

                        scaleX = 0.6f
                        scaleY = 0.6f
                        gravity = Gravity.CENTER_LEFT
                    }
                }

                add(
                    "login", createStyledButton(
                        L10n["app.academy.music_player.login"], 60f, 14f
                    ) {
                        OnlineMusicManager.startLogin()
                    }) {
                    lp {
                        gravity(Gravity.CENTER)
                    }
                }
            }
        }

        private fun buildLoginFlowCard(): LinearLayoutWidget {
            val state = OnlineMusicManager.loginState
            val provider = OnlineMusicManager.selectedProvider
            val hint = when (state) {
                OnlineMusicManager.LoginState.FETCHING -> L10n["app.academy.music_player.account.login_fetching"]
                OnlineMusicManager.LoginState.WAITING -> L10n["app.academy.music_player.account.login_scan_hint"]
                    .replace("%s", providerLabelText(provider))

                OnlineMusicManager.LoginState.EXPIRED -> L10n["app.academy.music_player.account.qr_expired"]
                OnlineMusicManager.LoginState.FAILED -> L10n["app.academy.music_player.account.login_failed"]
                else -> ""
            }
            return standaloneColumn(spacing = 3f) {
                lp {
                    sizeMode(SizeMode.MATCH_PARENT)
                }

                text(hint, "hint") {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(10f)
                        gravity(Gravity.CENTER)
                    }

                    scaleX = 0.62f
                    scaleY = 0.62f
                    alpha = 0.85f
                    gravity = Gravity.CENTER
                }

                if (state == OnlineMusicManager.LoginState.WAITING) {
                    add("qr", LoginQrWidget()) {
                        lp {
                            size(56f, 56f)
                            gravity(Gravity.CENTER)
                        }
                    }
                }

                row("actions") {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(14f)
                        gravity(Gravity.CENTER)
                    }

                    if (state == OnlineMusicManager.LoginState.WAITING
                        || state == OnlineMusicManager.LoginState.EXPIRED
                        || state == OnlineMusicManager.LoginState.FAILED
                    ) {
                        add(
                            "refresh", createStyledButton(
                                L10n["app.academy.music_player.account.refresh_qr"], 58f, 14f
                            ) {
                                OnlineMusicManager.refreshLogin()
                            }
                        ) {
                            lp {
                                width(0f)
                                weight(1f)
                            }
                        }
                    }

                    add(
                        "cancel", createStyledButton(
                            L10n["app.academy.music_player.account.cancel_login"], 44f, 14f
                        ) {
                            OnlineMusicManager.cancelLogin()
                        }
                    ) {
                        lp {
                            width(0f)
                            weight(1f)
                        }
                    }
                }
            }
        }

        private fun buildLoggedInCard(): LinearLayoutWidget {
            val provider = OnlineMusicManager.selectedProvider
            val name = OnlineMusicManager.accountDisplayName(provider)
            val sub = "${providerLabelText(provider)} · ${L10n["app.academy.music_player.account.logged_in"]}"
            return standaloneRow(spacing = 6f) {
                lp {
                    sizeMode(SizeMode.MATCH_PARENT)
                }

                add("avatar", AvatarWidget(provider)) {
                    lp {
                        size(22f, 22f)
                        gravity(Gravity.CENTER)
                    }
                }

                column("text") {
                    lp {
                        heightMode(SizeMode.MATCH_PARENT)
                        weight(1f)
                    }

                    text(name, "name") {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            height(10f)
                            gravity(Gravity.CENTER_LEFT)
                        }

                        gravity = Gravity.CENTER_LEFT
                    }

                    text(sub, "sub") {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            height(9f)
                            gravity(Gravity.CENTER_LEFT)
                        }

                        scaleX = 0.6f
                        scaleY = 0.6f
                        gravity = Gravity.CENTER_LEFT
                    }
                }

                add(
                    "sync", createStyledButton(
                        L10n["app.academy.music_player.sync"], 54f, 14f,
                        tooltip = L10n["app.academy.music_player.account.sync_tooltip"]
                    ) {
                        OnlineMusicManager.shareCurrentTrack()
                    }) {
                    lp {
                        gravity(Gravity.CENTER)
                    }
                }

                add(
                    "logout", createStyledButton(
                        L10n["app.academy.music_player.logout"], 54f, 14f
                    ) {
                        OnlineMusicManager.logout()
                    }) {
                    lp {
                        gravity(Gravity.CENTER)
                    }
                }
            }
        }

        private fun createStatusLine(): TextWidget {
            return TextWidget("").apply {
                lp {
                    sizeMode(SizeMode.MATCH_PARENT, SizeMode.WRAP_CONTENT)
                    padding(2f, 0f)
                }

                scaleX = 0.58f
                scaleY = 0.58f
                singleLine = false

                bindState(OnlineMusicManager.revisionState) {
                    val s = OnlineMusicManager.status
                    if (text != s) text = s
                    visibility = if (s.isBlank()) Widget.Visibility.GONE else Widget.Visibility.VISIBLE
                }
            }
        }

        private fun providerLabelText(provider: OnlineMusicManager.Provider): String = when (provider) {
            OnlineMusicManager.Provider.QQ -> L10n["app.academy.music_player.provider.qq"]
            OnlineMusicManager.Provider.NETEASE -> L10n["app.academy.music_player.provider.netease"]
        }

        private fun createStyledButton(
            text: String,
            width: Float,
            height: Float,
            textScale: Float = 0.62f,
            tooltip: String? = null,
            action: () -> Unit
        ): ButtonWidget = controls.button(tooltip, action).apply {
            lp {
                size(width, height)
            }

            background = StateListDrawable().apply {
                addState(Widget.PRESSED, ColorDrawable(0x18FFFFFF))
                addState(Widget.HOVERED, ColorDrawable(0x0CFFFFFF))
                setDefault(ColorDrawable(0))
            }

            text(text, "text") {
                lp {
                    matchParent()
                    gravity(Gravity.CENTER)
                }

                scaleX = textScale
                scaleY = textScale
                gravity = Gravity.CENTER
            }
        }

        private fun createTrackBackground(isCurrent: Boolean): StateListDrawable {
            val bg = StateListDrawable()
            if (isCurrent) {
                bg.addState(Widget.SELECTED, ColorDrawable(0x18FFFFFF))
            }
            bg.addState(Widget.HOVERED, ColorDrawable(0x0CFFFFFF))
            bg.setDefault(ColorDrawable(0))
            return bg
        }

        private class LoginQrWidget : ImageWidget(IdentifierTextureSource(MusicIcons.icon)) {
            private var uploadedBytes: ByteArray? = null

            init {
                setSampler(FilterMode.NEAREST, false)
                visibility = Widget.Visibility.INVISIBLE
                bindState(OnlineMusicManager.revisionState) { refreshQr() }
            }

            private fun refreshQr() {
                val bytes = OnlineMusicManager.qrBytes
                visibility =
                    if (bytes == null || bytes.isEmpty()) Widget.Visibility.INVISIBLE else Widget.Visibility.VISIBLE
                if (bytes == null || bytes.isEmpty() || bytes === uploadedBytes) return
                runCatching {
                    setTextureSource(
                        UiEnvironment.get().createDynamicTextureSource(
                            AcademyCraft.academy("music_login_qr"), bytes
                        )
                    )
                    uploadedBytes = bytes
                }.onFailure {
                    AcademyCraft.LOGGER.error("Failed to upload music login QR texture", it)
                }
            }
        }

        private class VolumeInfoWidget(private val iconWidget: ImageWidget) : FrameLayoutWidget() {
            override var isHovered: Boolean
                get() = super.isHovered
                set(hovered) {
                    if (visibility == Widget.Visibility.VISIBLE) super.isHovered = hovered
                }

            init {
                setFrameUpdate {
                    visibility = if (iconWidget.isHovered || isHovered) Widget.Visibility.VISIBLE
                    else Widget.Visibility.INVISIBLE
                    true
                }
            }
        }

        fun createVinyl(): ImageWidget {
            return object : ImageWidget(IdentifierTextureSource(MusicIcons.now_playing)) {
                override fun generateDrawCommand(
                    texture: GpuTextureView,
                    sampler: GpuSampler,
                    width: Float,
                    height: Float,
                    u0: Float,
                    v0: Float,
                    u1: Float,
                    v1: Float,
                    u2: Float,
                    v2: Float,
                    u3: Float,
                    v3: Float,
                    red: Float,
                    green: Float,
                    blue: Float,
                    alpha: Float
                ): DrawCommand {
                    return ImageCircleDrawCommand(
                        texture, sampler,
                        width, height,
                        u0, v0, u1, v1, u2, v2, u3, v3,
                        red, green, blue, alpha
                    )
                }

                init {
                    setFrameUpdate {
                        updateRot()
                        updateVinylIcon()
                        if (MusicPlayerBackend.getInstance().isPlaying) invalidate()
                        true
                    }
                }
            }
        }

        fun createPlayProgressBar(): SeekBarWidget {
            val progressBar: SeekBarWidget = object : SeekBarWidget() {
                init {
                    lp {
                        size(R.ui.music_player.progress_width, R.ui.music_player.progress_height)
                        gravity(Gravity.CENTER)
                    }

                    setBarColors(R.ui.terminal_hud.background_color, R.ui.terminal_hud.primary_color)

                    setFrameUpdate {
                        if (!isDragging) {
                            val duration = playbackDuration()
                            val progress = if (duration > 0f) playbackPosition() / duration else 0f
                            setProgress(min + progress * (max - min))
                        }
                        true
                    }
                }
            }
            progressBar.seekListener(object : OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBarWidget, progress: Float, fromUser: Boolean) {}

                override fun onStartTrackingTouch(seekBar: SeekBarWidget) {}

                override fun onStopTrackingTouch(seekBar: SeekBarWidget) {
                    val fraction = ((progressBar.progress - progressBar.min) /
                            (progressBar.max - progressBar.min)).coerceIn(0f, 1f)
                    when {
                        RoomSessionController.roomState != null ->
                            RoomSessionController.seekTo(fraction * playbackDuration())

                        isJukeboxPlayback() ->
                            OnlineMusicManager.notifyStatus(L10n["app.academy.music_player.transport.shared_hint"])

                        else -> runLocalControl { MusicPlayerBackend.getInstance().seek(fraction) }
                    }
                }
            })
            return progressBar
        }

        fun createVolumeArea(): LinearLayoutWidget = standaloneRow {
            lp {
                sizeMode(SizeMode.MATCH_PARENT)
            }

            val iconImg = image(MusicIcons.volume, "icon") {
                lp {
                    size(R.ui.music_player.button_size, R.ui.music_player.button_size)
                    gravity(Gravity.CENTER)
                }

                sampler(FilterMode.LINEAR, false)
            }

            add("info", VolumeInfoWidget(iconImg)) {
                lp {
                    width(0f)
                    heightMode(SizeMode.MATCH_PARENT)
                    weight(1f)
                }

                val volume = { min(MusicPlayerBackend.getInstance().volume / R.ui.music_player.volume_scale, 1f) }
                val textLabel = text("${(volume() * 100).roundToInt()}%", "text") {
                    lp {
                        marginTop(8f)
                        gravity(Gravity.CENTER)
                    }

                    scaleX = 0.75f
                    scaleY = 0.75f
                    gravity = Gravity.CENTER
                }

                fun setText(progress: Float) {
                    textLabel.text = "${(progress * 100f).roundToInt()}%"
                }

                seekBar("bar") {
                    lp {
                        size(R.ui.music_player.volume_bar_width, R.ui.music_player.volume_bar_height)
                        marginBottom(2f)
                        gravity(Gravity.CENTER)
                    }

                    setBarColors(R.ui.terminal_hud.background_color, R.ui.terminal_hud.primary_color)
                    setProgress(volume() * max)
                    seekListener(object : OnSeekBarChangeListener {
                        override fun onProgressChanged(seekBar: SeekBarWidget, progress: Float, fromUser: Boolean) {
                            val musicPlayerBackend = MusicPlayerBackend.getInstance()
                            val p = progress / seekBar.max
                            musicPlayerBackend.volume = p * R.ui.music_player.volume_scale
                            setText(p)
                        }

                        override fun onStartTrackingTouch(seekBar: SeekBarWidget) {
                            setText(seekBar.progress / seekBar.max)
                        }

                        override fun onStopTrackingTouch(seekBar: SeekBarWidget) {
                            setText(seekBar.progress / seekBar.max)
                        }
                    })
                }
            }
        }

        val isPlaying: Boolean
            get() = sharedTimeline()?.playing() ?: backend.isPlaying

        fun getPlaybackModeIcon(): ResourceLocation {
            val musicPlayerBackend = MusicPlayerBackend.getInstance()
            return when (musicPlayerBackend.playbackMode) {
                PlaybackMode.REPEAT_LIST -> MusicIcons.cycle
                PlaybackMode.REPEAT_ONE -> MusicIcons.single_cycle
                PlaybackMode.SHUFFLE -> MusicIcons.random_play
            }
        }

        fun updateRot() {
            if (isPlaying) {
                startRot()
                return
            }
            pauseRot()
        }

        fun startRot() {
            if (!rot.isRunning) rot.start()
            else if (rot.isPaused) rot.resume()
        }

        fun pauseRot() {
            if (rot.isRunning) rot.pause()
        }

        fun updateVinylIcon() {
            val musicPlayerBackend = MusicPlayerBackend.getInstance()
            val mediaInfo = musicPlayerBackend.currentMusicInfo
            if (mediaInfo != null) {
                val texture = AlbumArtworkCache.textureFor(mediaInfo)
                if (texture != lastVinylArtwork) {
                    lastVinylArtwork = texture
                    vinyl.setTexture(texture)
                    vinyl.setSampler(FilterMode.LINEAR, false)
                }
            }
        }

        private lateinit var header: FrameLayoutWidget
        private lateinit var listHost: FrameLayoutWidget
        private var bodyKey: String? = null

        private fun refresh(force: Boolean = false) {
            if (viewMode == ViewMode.SETTINGS) return
            val server = viewMode == ViewMode.JUKEBOX
            val inside = viewMode == ViewMode.ROOM && room != null
            val layout = "$viewMode:$inside:${if (server) broadcast?.enabled else false}"
            if (bodyKey != layout || force) {
                bodyKey = layout
                lastHeaderKey = null
                lastListKey = null
                if (viewMode == ViewMode.NORMAL) {
                    library.clearChildren()
                    header = library.frame {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            height(20f)
                        }
                    }

                    listHost = library.frame {
                        lp {
                            matchParent()
                            margin(0f, 20f, 0f, 0f)
                        }
                    }
                } else {
                    pages.replace("secondary", standaloneColumn(2f) {
                        lp { matchParent() }

                        header = frame {
                            lp {
                                widthMode(SizeMode.MATCH_PARENT)
                                height(if (server || inside) 64f else 20f)
                            }
                        }

                        row {
                            lp {
                                widthMode(SizeMode.MATCH_PARENT)
                                height(0f)
                                weight(1f)
                            }

                            if (inside) {
                                scrollPanel(name = "members", content = standaloneColumn members@{
                                    lp {
                                        widthMode(SizeMode.MATCH_PARENT)
                                        heightMode(SizeMode.WRAP_CONTENT)
                                    }

                                    var key: Any? = null
                                    bindState(RoomSessionController.roomStateUi) {
                                        val state = room
                                        val next = state?.members to state?.hostName
                                        if (key != next) {
                                            key = next
                                            this@members.clearChildren()
                                            state?.members?.forEach {
                                                line(if (it == state.hostName) "◆ $it" else it, 76f, 6f)
                                            }
                                        }
                                    }
                                }) {
                                    lp {
                                        size(76f, 0f)
                                        heightMode(SizeMode.MATCH_PARENT)
                                        margin(0f, 0f, 4f, 0f)
                                    }
                                }
                            }

                            listHost = frame {
                                lp {
                                    width(0f)
                                    heightMode(SizeMode.MATCH_PARENT)
                                    weight(1f)
                                }
                            }
                        }
                    })
                }
            }
            val state = room
            val jb = broadcast
            val h = when (viewMode) {
                ViewMode.NORMAL -> listOf(source, searches.getValue(viewMode).results.size, managing)
                ViewMode.ROOM -> listOf(
                    state?.roomName, state?.hostName, state?.members?.size, state?.isHost,
                    state?.queue?.entries()?.size, state?.timeline?.entry(), RoomSessionController.expectedPlaying(),
                    RoomSessionController.pendingNotices.size, RoomSessionController.roomList.size, inviting, leaving
                )

                ViewMode.JUKEBOX -> listOf(
                    jb?.mode, jb?.voteCount, jb?.voteThreshold, jb?.voteActive,
                    jb?.timeline?.entry(), jb?.queue?.entries()?.size, JukeboxSessionController.subscribed, roomCode
                )

                else -> emptyList()
            }
            if (lastHeaderKey != h) {
                lastHeaderKey = h
                header.replace("content", buildHeader())
            }
            val search = searches.getValue(viewMode)
            val key = when {
                viewMode == ViewMode.ROOM && state == null -> RoomSessionController.roomList to RoomSessionController.pendingNotices
                source == Source.MINE -> backend.playlistRevision to backend.currentTrackIndex
                source == Source.SEARCH -> search.message to search.results
                source == Source.PRESETS -> SharedAccountClient.serverPlaylist
                source == Source.REQUESTS -> RoomSessionController.pendingNotices
                server -> jb?.queue
                else -> state?.queue
            }
            if (key != lastListKey || force) {
                lastListKey = key
                confirmation = null
                renderList()
            }
        }

        private fun WidgetContainer.tab(name: String, title: String, target: Source, width: Float = 52f) {
            add(name, controls.button { select(target) }) {
                lp { size(width, 20f) }

                text(title) {
                    lp { matchParent() }

                    textSize = 6.5f
                    gravity = Gravity.CENTER
                    alpha = if (source == target) 1f else 0.72f
                }
                if (source == target) fill(-1) {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(1f)
                        gravity(Gravity.CENTER_BOTTOM)
                    }
                }
            }
        }

        private fun WidgetContainer.manage() {
            tool(
                "manage", if (managing) Icons.close else Icons.menu,
                label(if (managing) "done" else "manage"), 28f
            ) {
                managing = !managing
                confirmation = null
                refresh(true)
            }
        }

        private fun buildHeader() = standaloneColumn(2f) {
            lp { matchParent() }

            val state = room
            val jb = broadcast
            val server = viewMode == ViewMode.JUKEBOX
            if (viewMode == ViewMode.NORMAL) {
                row(spacing = 2f) {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(20f)
                    }

                    if (source == Source.SEARCH) {
                        tool("return", Icons.arrow, label("back_to_list")) { select(Source.MINE) }
                        line(
                            label("search_results") + " (${searches.getValue(viewMode).results.size})",
                            name = "search_count"
                        )
                    } else {
                        line(label("track_list"), size = 8f)
                        manage()
                    }
                }
                return@standaloneColumn
            }
            if (!server && state == null) {
                row(spacing = 2f) {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(20f)
                    }

                    tab(
                        "rooms",
                        label("room.list.title") + " (" + RoomSessionController.roomList.size + ")",
                        Source.QUEUE,
                        70f
                    )
                    tab(
                        "invites",
                        label("invites") + " (" + RoomSessionController.pendingNotices.count { !it.apply() } + ")",
                        Source.INVITES)
                    line("", size = 6f).apply { bindState(feedback) { text = it } }
                    tool("refresh", Icons.refresh, label("room.refresh"), 32f, RoomSessionController::requestRoomList)
                }
                return@standaloneColumn
            }
            if (server && jb?.enabled != true) {
                row {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(20f)
                    }

                    line(label(if (jb == null) "loading" else "jukebox.disabled"))
                    tool("refresh", Icons.refresh, label("room.refresh"), 32f, JukeboxSessionController::requestState)
                }
                return@standaloneColumn
            }

            row(spacing = 2f) {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(20f)
                }

                if (server && jb != null) {
                    val subscribed = JukeboxSessionController.subscribed
                    val mode = when (jb.mode) {
                        MusicJukeboxPackets.MODE_PRESET -> "jukebox.mode_preset"
                        MusicJukeboxPackets.MODE_JUKEBOX -> "jukebox.mode_jukebox"
                        else -> "jukebox.mode_idle"
                    }
                    line(
                        label(mode) + " · " + label(
                            when {
                                !subscribed -> "muted"
                                state != null -> "room_priority"
                                else -> "listening"
                            }
                        )
                    )
                    tool(
                        "listen",
                        MusicIcons.volume,
                        label(if (subscribed) "jukebox.mute" else "jukebox.listen"),
                        30f
                    ) {
                        JukeboxSessionController.setSubscribed(!JukeboxSessionController.subscribed)
                    }.glyph?.alpha = if (subscribed) 1f else 0.45f
                    if (jb.voteActive) line("${jb.voteCount}/${jb.voteThreshold}", 34f)
                    if (subscribed && jb.timeline != null) {
                        tool(
                            "vote",
                            MusicIcons.next,
                            label("jukebox.vote_skip"),
                            32f,
                            JukeboxSessionController::voteSkip
                        )
                    }
                    tool("refresh", Icons.refresh, label("room.refresh"), 32f, JukeboxSessionController::requestState)
                } else if (state != null) {
                    if (inviting && state.isHost) {
                        val target = textBox(32, "invitee") {
                            lp {
                                size(0f, 20f)
                                padding(3f, 0f)
                                weight(1f)
                            }

                            hintTextColor = 0xBCFFFFFF.toInt()
                            hint = label("invite_name")
                            enter { invite(it) }
                        }
                        tool("send", Icons.add, label("room.invite")) { invite(target.text) }
                        tool("cancel", Icons.close, label("cancel_action")) { inviting = false; refresh() }
                    } else if (leaving) {
                        line(label("confirm_leave") + " " + state.roomName)
                        tool("confirm", Icons.arrow, label("room.leave"), 34f, RoomSessionController::leaveRoom)
                        tool("cancel", Icons.close, label("cancel_action"), 34f) { leaving = false; refresh() }
                    } else {
                        line(
                            "${state.roomName} [${state.roomCode}] · ${label("room.host_label")}: ${state.hostName}",
                            size = 8f
                        )
                        if (state.isHost) {
                            tab(
                                "requests",
                                label("requests") + " (" + RoomSessionController.pendingNotices.count { it.apply() } + ")",
                                Source.REQUESTS)
                            tool("invite", Icons.add, label("room.invite"), 32f) { inviting = true; refresh() }
                        }

                        add("gap", EmptyWidget()) { lp { size(6f, 20f) } }
                        tool("leave", Icons.close, label("room.leave"), 32f) { leaving = true; refresh() }
                    }
                }
            }
            add("now", nowPlaying(server))
            row(spacing = 2f) {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(20f)
                }

                if (!server) line(label("room.members") + " (${state?.members?.size})", 78f)
                val count = if (server) jb?.queue else state?.queue
                tab("queue", label("room.queue") + " (${count?.entries()?.size ?: 0})", Source.QUEUE)
                if (server) tab("presets", label("jukebox.playlist"), Source.PRESETS)
                tab("mine", label("mine"), Source.MINE)
                tab("results", label("search_results"), Source.SEARCH)
                line("", size = 6f).apply {
                    bindState(feedback) { text = it }
                }
                if (!server && source == Source.QUEUE) manage()
            }
        }

        private fun invite(name: String) {
            if (name.isBlank()) return
            RoomSessionController.invitePlayer(name.trim())
            inviting = false
            refresh()
        }

        private fun nowPlaying(server: Boolean) = standaloneRow(4f) {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(20f)
            }

            val entry = if (server) broadcast?.timeline?.entry() else room?.timeline?.entry()
            if (!server) line("", 76f)
            if (entry == null) line(label(if (server) "jukebox.idle" else "room.idle"))
            else {
                track({ AlbumArtworkCache.textureFor(entry) }, entry.title(), entry.artist())
                if (!server || (JukeboxSessionController.subscribed && room == null)) {
                    line("", 24f, 6f).apply {
                        setFrameUpdate {
                            val time = if (server) JukeboxSessionController.expectedPositionSeconds()
                            else RoomSessionController.expectedPositionSeconds()
                            val formatted = formatTime(time)
                            if (text != formatted) text = formatted
                            true
                        }
                    }
                    val seconds = entry.durationSeconds().toFloat()
                    add("progress", if (server) createJukeboxProgressBar(seconds) else createRoomProgressBar(seconds))
                }
                line(formatTime(entry.durationSeconds().toFloat()), 24f, 6f)
            }
            if (!server) {
                val session = RoomSessionController
                tool("prev", MusicIcons.previous, label("previous"), 20f, session::previousTrack)
                val playing = entry != null && session.expectedPlaying()
                tool(
                    "play", if (playing) MusicIcons.pause else MusicIcons.play,
                    label(if (playing) "pause" else "action.play"), 20f
                ) {
                    when {
                        room?.timeline == null -> session.nextTrack()
                        session.expectedPlaying() -> session.pausePlayback()
                        else -> session.resumePlayback()
                    }
                }
                tool("next", MusicIcons.next, label("next"), 20f, session::nextTrack)
            }
        }

        private fun WidgetContainer.track(art: () -> ResourceLocation, title: String, author: String) {
            val source = object : org.academy.api.client.gui.texture.TextureSource {
                override fun getTextureView() = UiEnvironment.get().loadTexture(art())
            }
            add("icon", ImageWidget(source)) {
                lp {
                    size(12f, 12f)
                    gravity(Gravity.CENTER_VERTICAL)
                }

                setSampler(FilterMode.LINEAR, false)
            }

            column {
                lp {
                    width(0f)
                    heightMode(SizeMode.MATCH_PARENT)
                    weight(1f)
                }

                add("before", EmptyWidget()) {
                    lp {
                        weight(1f)
                    }
                }

                add("name", createMarqueeText(title)) {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(9f)
                    }

                    textSize = 6.5f
                }

                add("author", createMarqueeText(author)) {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(7f)
                    }

                    textSize = 5f
                    alpha = 0.75f
                }

                add("after", EmptyWidget()) {
                    lp {
                        weight(1f)
                    }
                }
            }
        }

        private fun renderList() {
            controls.cancel()
            val key = viewMode to source
            val normal = viewMode == ViewMode.NORMAL
            val server = viewMode == ViewMode.JUKEBOX
            val items = standaloneColumn(if (normal && source == Source.MINE && !managing) 1f else 2f) {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    heightMode(SizeMode.WRAP_CONTENT)
                }

                when {
                    normal -> personalRows()
                    server && broadcast?.enabled != true -> Unit
                    !server && room == null && source == Source.QUEUE -> lobbyRows()
                    source == Source.INVITES || source == Source.REQUESTS -> noticeRows()
                    source == Source.QUEUE -> queueRows(server)
                    else -> selectionRows(server)
                }
            }
            val restore = offsets[key] ?: 0f
            val panel = object : ScrollPanelWidget() {
                private var initial = true
                override fun onLayout() {
                    super.onLayout()
                    if (initial && height > 0) {
                        initial = false
                        scrollTo(0f, restore)
                        setScrollTarget(scrollY)
                        addScrollChangeListener { offsets[key] = scrollY }
                    }
                }
            }
            panel.lp { matchParent() }
            panel.setScrollSpeed(22f)
            panel.setContent(items)
            listHost.replace("items", panel)
        }

        private fun WidgetContainer.message(value: String) {
            text(value) {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(20f)
                }

                gravity = Gravity.CENTER
                textSize = 6f
                ellipsize = Ellipsize.MARQUEE
            }
        }

        private fun WidgetContainer.item(name: String, height: Float = 20f, content: LinearLayoutWidget.() -> Unit) {
            row(name, 2f) {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(height)
                }

                background = ColorDrawable(R.ui.terminal_hud.control_base_color)
                content()
            }
        }

        private fun WidgetContainer.confirmTools(key: String, icon: ResourceLocation, hint: String, action: () -> Unit) {
            if (confirmation == key) {
                tool("confirm", icon, label("confirm") + " " + hint, 24f) {
                    confirmation = null
                    action()
                    renderList()
                }
                tool("cancel", Icons.close, label("cancel_action"), 24f) {
                    confirmation = null
                    renderList()
                }
            } else tool("ask", icon, hint, 24f) {
                confirmation = key
                renderList()
            }
        }

        private fun WidgetContainer.personalRows() {
            if (source == Source.SEARCH) {
                val search = searches.getValue(viewMode)
                if (search.results.isEmpty()) message(search.message.ifBlank { label("search_hint") })
                search.results.forEachIndexed { index, result ->
                    item("result_$index") {
                        add("play", controls.button(label("play_add")) {
                            OnlineMusicManager.add(result, true)
                        }) {
                            lp {
                                size(0f, 20f)
                                weight(1f)
                            }

                            row(spacing = 2f) {
                                lp { matchParent() }

                                track(
                                    { MusicIcons.play },
                                    (if (result.vip) "[VIP] " else "") + result.title,
                                    result.artist
                                )
                            }
                        }
                        tool("add", Icons.add, label("action.add")) {
                            OnlineMusicManager.add(result)
                            feedback.value = label("added")
                        }
                    }
                }
                return
            }
            if (backend.playlist.isEmpty()) message(label("empty"))
            backend.playlist.forEachIndexed { index, info ->
                val current = index == backend.currentTrackIndex
                val height = if (managing) 20f else 18f
                item("track_$index", height) {
                    val play = if (managing) FrameLayoutWidget() else controls.button {
                        if (backend.playlist.getOrNull(index) === info) runLocalTransport { backend.play(index) }
                    }

                    add("body", play) {
                        lp {
                            size(0f, height)
                            weight(1f)
                        }

                        isSelected = current
                        background = createTrackBackground(current)
                        row(spacing = 2f) {
                            lp {
                                matchParent()
                                padding(2f, 0f)
                            }

                            track({ AlbumArtworkCache.textureFor(info) }, info.name, info.subtitle)
                            if (!managing) line(formatTime(info.durationSeconds.toFloat()), 20f, 6f)
                        }
                    }
                    if (managing && info.provider != "local" && info.externalId.isNotBlank()) {
                        confirmTools("remove:$index", Icons.remove, label("action.remove")) {
                            OnlineMusicManager.remove(
                                info
                            )
                        }
                    }
                }
            }
        }

        private fun WidgetContainer.lobbyRows() {
            val rooms = RoomSessionController.roomList
            if (rooms.isEmpty()) message(label("room.list.empty"))
            rooms.forEach { r ->
                item(r.code()) {
                    line("  [${r.code()}]", 38f)
                    line(r.name())
                    line(label("room.host_label") + ": " + r.hostName(), 96f)
                    line(r.memberCount().toString(), 24f)
                    tool("apply", Icons.arrow_foward, label("apply"), 48f) {
                        RoomSessionController.applyRoom(r.code())
                        feedback.value = label("sent")
                    }
                }
            }
        }

        private fun WidgetContainer.noticeRows() {
            val notices = RoomSessionController.pendingNotices.filter { it.apply() == (source == Source.REQUESTS) }
            if (notices.isEmpty()) message(label("no_notices"))
            notices.forEach { notice ->
                item(notice.token()) {
                    line(
                        String.format(
                            label(if (notice.apply()) "room.apply_card" else "room.invite_card"),
                            notice.otherPlayer(), notice.roomName()
                        )
                    )
                    tool("accept", Icons.add, L10n["ui.academy.music_room.accept"], 40f) {
                        RoomSessionController.respondToken(notice.token(), true)
                    }
                    tool("reject", Icons.close, L10n["ui.academy.music_room.reject"], 40f) {
                        RoomSessionController.respondToken(notice.token(), false)
                    }
                }
            }
        }

        private fun WidgetContainer.playNow(entry: SharedTrackEntry, key: String) {
            if (room?.timeline == null) {
                tool("play", MusicIcons.play, label("immediate"), 30f) { RoomSessionController.playTrack(entry) }
            } else confirmTools(key, MusicIcons.play, label("interrupt")) { RoomSessionController.playTrack(entry) }
        }

        private fun WidgetContainer.queueRows(server: Boolean) {
            val queue = (if (server) broadcast?.queue else room?.queue) ?: return
            if (queue.entries().isEmpty()) message(label(if (server) "jukebox.queue.empty" else "room.queue.empty"))
            queue.entries().forEachIndexed { index, record ->
                val entry = record.entry()
                item("queue_$index") {
                    track({ AlbumArtworkCache.textureFor(entry) }, entry.title(), entry.artist())
                    line(record.requesterName().ifBlank { label("jukebox.preset_badge") }, 64f, 6f)
                    if (!server) {
                        if (managing) {
                            val code = roomCode
                            confirmTools("remove:$index", Icons.remove, label("remove_queue")) {
                                val current = room?.queue
                                if (roomCode == code && current?.revision() == queue.revision() &&
                                    current.entries().getOrNull(index) == record
                                ) RoomSessionController.queueRemove(index)
                            }
                        } else playNow(entry, "now:$index")
                    }
                }
            }
        }

        private fun WidgetContainer.selectionRows(server: Boolean) {
            val search = searches.getValue(viewMode)
            val tracks = when (source) {
                Source.SEARCH -> search.results.map { it.toSharedTrackEntry() }
                Source.PRESETS -> SharedAccountClient.serverPlaylist?.tracks.orEmpty()
                else -> backend.playlist.mapNotNull { it.toSharedTrackEntry() }
            }
            if (tracks.isEmpty()) message(
                when (source) {
                Source.SEARCH -> search.message.ifBlank { label("search_hint") }
                Source.PRESETS -> label("jukebox.playlist.empty")
                else -> label("empty")
            })
            tracks.forEachIndexed { index, entry ->
                item("track_$index") {
                    val title = (if (entry.vip()) "[VIP] " else "") + entry.title()
                    track({ AlbumArtworkCache.textureFor(entry) }, title, entry.artist())
                    line(formatTime(entry.durationSeconds().toFloat()), 26f, 6f)
                    if (server) {
                        if (source == Source.PRESETS) {
                            tool("preview", MusicIcons.play, label("preview"), 30f) {
                                previewTrack(entry)
                            }
                        }
                        if (source != Source.MINE && entry.provider() != "local") {
                            tool("save", Icons.add, label("jukebox.playlist.favorite"), 32f) {
                                OnlineMusicManager.addSharedEntry(entry)
                                feedback.value = label("saved")
                            }
                        }
                    } else playNow(entry, "now:$index")
                    tool(
                        "enqueue", if (server) Icons.arrow_foward else Icons.add,
                        label(if (server) "jukebox.action.request" else "room.action.queue_add"), 44f
                    ) {
                        enqueue(entry, server)
                    }
                }
            }
        }

        private fun enqueue(entry: SharedTrackEntry, server: Boolean) {
            val key = "${if (server) "server" else roomCode}:${entry.provider()}:${entry.trackId()}"
            val now = System.nanoTime()
            submissions.entries.removeIf { now - it.value >= 3_000_000_000L }
            val initial = if (server) broadcast?.takeIf { it.enabled } else room
            if (initial == null || submissions.putIfAbsent(key, now) != null) return
            if (server) {
                JukeboxSessionController.requestTrack(entry)
                if (!JukeboxSessionController.subscribed) JukeboxSessionController.requestState()
            } else {
                RoomSessionController.queueAdd(entry)
            }
            val sent = label("sent") + " · " + entry.title()
            feedback.value = sent
            pages.setFrameUpdate {
                if (feedback.value != sent) return@setFrameUpdate false
                val changed = if (server) broadcast !== initial else room !== initial
                val current = if (server) broadcast?.timeline else room?.timeline
                val queue = if (server) broadcast?.queue else room?.queue
                val status = when {
                    changed && entry == current?.entry() -> "playing"
                    changed && queue?.entries()?.any { it.entry() == entry } == true -> "queued"
                    System.nanoTime() - now >= 3_000_000_000L -> "unconfirmed"
                    else -> return@setFrameUpdate true
                }
                feedback.value = label(status) + " · " + entry.title()
                false
            }
        }

        private fun createRoomProgressBar(durationSeconds: Float): SeekBarWidget {
            val progressBar = object : SeekBarWidget() {
                init {
                    lp {
                        size(R.ui.music_player.room_progress_width, R.ui.music_player.progress_height)
                        gravity(Gravity.CENTER)
                    }

                    setBarColors(R.ui.terminal_hud.background_color, R.ui.terminal_hud.primary_color)

                    setFrameUpdate {
                        if (!isDragging && durationSeconds > 0f) {
                            val progress = RoomSessionController.expectedPositionSeconds() / durationSeconds
                            setProgress(min + progress * (max - min))
                        }
                        true
                    }
                }
            }
            progressBar.seekListener(object : OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBarWidget, progress: Float, fromUser: Boolean) {}

                override fun onStartTrackingTouch(seekBar: SeekBarWidget) {}

                override fun onStopTrackingTouch(seekBar: SeekBarWidget) {
                    if (durationSeconds > 0f) {
                        RoomSessionController.seekTo(progressBar.progress / progressBar.max * durationSeconds)
                    }
                }
            })
            return progressBar
        }

        private fun OnlineMusicManager.SearchEntry.toSharedTrackEntry(): SharedTrackEntry {
            return SharedTrackEntry(
                provider.storageName,
                id,
                title,
                artist,
                durationSeconds,
                vip,
                artworkUrl
            )
        }

        private fun MusicInfo.toSharedTrackEntry(): SharedTrackEntry? {
            if (externalId.isNotBlank() && provider != "local") {
                return SharedTrackEntry(
                    provider,
                    externalId,
                    name,
                    subtitle,
                    durationSeconds,
                    vip,
                    artworkUrl
                )
            }
            val location = source.path as? ResourceLocation ?: return null
            return SharedTrackEntry(
                "local",
                location.toString(),
                name,
                subtitle,
                durationSeconds,
                false,
                ""
            )
        }

        private fun runLocalTransport(action: () -> Unit) {
            MusicPlaybackSession.startLocalPlayback()
            action()
        }

        private fun runLocalControl(action: () -> Unit) {
            MusicPlaybackSession.cancelPendingLocalPlayback()
            action()
        }

        private fun isJukeboxPlayback(): Boolean = RoomSessionController.roomState == null &&
                JukeboxSessionController.subscribed && JukeboxSessionController.state?.enabled == true &&
                JukeboxSessionController.state?.timeline != null &&
                MusicPlayerBackend.getInstance().playbackController == PlaybackController.SHARED

        private fun sharedTimeline(): PlaybackTimeline? = when {
            RoomSessionController.roomState != null -> RoomSessionController.roomState?.timeline
            isJukeboxPlayback() -> JukeboxSessionController.state?.timeline
            else -> null
        }

        private fun playbackPosition(): Float = when {
            RoomSessionController.roomState?.timeline != null -> RoomSessionController.expectedPositionSeconds()
            isJukeboxPlayback() -> JukeboxSessionController.expectedPositionSeconds()
            else -> MusicPlayerBackend.getInstance().currentTime
        }

        private fun playbackDuration(): Float = sharedTimeline()?.entry()?.durationSeconds()?.toFloat()
            ?.takeIf { it > 0f } ?: MusicPlayerBackend.getInstance().totalDuration

        private fun previousTrack() {
            when {
                RoomSessionController.roomState != null -> RoomSessionController.previousTrack()
                isJukeboxPlayback() ->
                    OnlineMusicManager.notifyStatus(L10n["app.academy.music_player.transport.shared_hint"])

                else -> runLocalControl { MusicPlayerBackend.getInstance().playPrevious() }
            }
        }

        private fun togglePlayback() {
            when {
                RoomSessionController.roomState != null -> when {
                    RoomSessionController.roomState?.timeline == null -> RoomSessionController.nextTrack()
                    RoomSessionController.expectedPlaying() -> RoomSessionController.pausePlayback()
                    else -> RoomSessionController.resumePlayback()
                }

                isJukeboxPlayback() -> JukeboxSessionController.setSubscribed(false)
                else -> runLocalControl { MusicPlayerBackend.getInstance().togglePlayPause() }
            }
        }

        private fun nextTrack() {
            when {
                RoomSessionController.roomState != null -> RoomSessionController.nextTrack()
                isJukeboxPlayback() -> JukeboxSessionController.voteSkip()
                else -> runLocalControl { MusicPlayerBackend.getInstance().playNext() }
            }
        }

        private fun previewTrack(entry: SharedTrackEntry) {
            val info = OnlineMusicManager.toMusicInfo(entry) ?: return
            runLocalTransport { MusicPlayerBackend.getInstance().addOnlineTrack(info, true) }
        }

        private fun createJukeboxProgressBar(durationSeconds: Float): SeekBarWidget {
            val progressBar = object : SeekBarWidget() {
                override fun onMousePressed(event: MouseEvent) {}
                override fun onMouseDragged(event: MouseEvent) {}
                override fun onMouseReleased(event: MouseEvent) {}

                init {
                    lp {
                        size(R.ui.music_player.progress_width, R.ui.music_player.progress_height)
                        gravity(Gravity.CENTER)
                    }

                    setBarColors(R.ui.terminal_hud.background_color, R.ui.terminal_hud.primary_color)

                    setFrameUpdate {
                        if (durationSeconds > 0f) {
                            val progress = JukeboxSessionController.expectedPositionSeconds() / durationSeconds
                            setProgress(min + progress * (max - min))
                        }
                        true
                    }
                }
            }
            return progressBar
        }

        private fun createSharedAccountPanel(): FrameLayoutWidget {
            return standaloneFrame {
                lp {
                    sizeMode(SizeMode.MATCH_PARENT, SizeMode.WRAP_CONTENT)
                }

                add("content", FrameLayoutWidget()) {
                    lp {
                        sizeMode(SizeMode.MATCH_PARENT, SizeMode.WRAP_CONTENT)
                    }

                    bindState(SharedAccountClient.accountUi) { rebuildSharedAccountPanel(this as FrameLayoutWidget) }
                    rebuildSharedAccountPanel(this)
                }
            }
        }

        private fun rebuildSharedAccountPanel(container: FrameLayoutWidget) {
            container.clearChildren()
            container.add("card", standaloneColumn(spacing = 2f) {
                lp {
                    sizeMode(SizeMode.MATCH_PARENT, SizeMode.WRAP_CONTENT)
                    padding(4f, 4f)
                }

                text(L10n["app.academy.music_player.shared_account.title"], "title") {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(10f)
                    }
                }

                for (provider in listOf("qq", "netease")) {
                    row("row_$provider", spacing = 2f) {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            height(14f)
                        }

                        text(
                            if (provider == "qq") L10n["app.academy.music_player.provider.qq"]
                            else L10n["app.academy.music_player.provider.netease"],
                            "name"
                        ) {
                            lp {
                                width(0f)
                                height(0f)
                                gravity(Gravity.CENTER_LEFT)
                                weight(1f)
                            }

                            scaleX = 0.62f
                            scaleY = 0.62f
                            gravity = Gravity.CENTER_LEFT
                        }

                        add(
                            "upload", createStyledButton(
                                L10n["app.academy.music_player.shared_account.upload"], 34f, 12f, 0.58f
                            ) {
                                sharedAccountHint = if (SharedAccountClient.uploadLocalCredential(provider)) {
                                    ""
                                } else {
                                    L10n["app.academy.music_player.shared_account.not_logged_in"]
                                }
                                rebuildSharedAccountPanel(container)
                            }) {
                            lp {
                                size(34f, 12f)
                                gravity(Gravity.CENTER)
                            }
                        }

                        add(
                            "query", createStyledButton(
                                L10n["app.academy.music_player.shared_account.query"], 34f, 12f, 0.58f
                            ) {
                                SharedAccountClient.queryStatus(provider)
                            }) {
                            lp {
                                size(34f, 12f)
                                gravity(Gravity.CENTER)
                            }
                        }
                    }
                }

                val status = SharedAccountClient.lastStatus
                val statusText = buildString {
                    if (status != null) {
                        append(
                            if (status.sharedEnabled) L10n["app.academy.music_player.shared_account.enabled"]
                            else L10n["app.academy.music_player.shared_account.disabled"]
                        )
                        append(" · ")
                        append(
                            if (status.hasCredential) L10n["app.academy.music_player.shared_account.configured"]
                            else L10n["app.academy.music_player.shared_account.missing"]
                        )
                        if (status.messageKey.isNotBlank() && status.messageKey.startsWith("message.")) {
                            append('\n')
                            append(L10n[status.messageKey])
                        }
                    }
                    if (sharedAccountHint.isNotBlank()) {
                        if (isNotEmpty()) append('\n')
                        append(sharedAccountHint)
                    }
                }
                if (statusText.isNotBlank()) {
                    text(statusText, "status") {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            heightMode(SizeMode.WRAP_CONTENT)
                            gravity(Gravity.CENTER_LEFT)
                        }

                        scaleX = 0.58f
                        scaleY = 0.58f
                        gravity = Gravity.CENTER_LEFT
                    }
                }
            })
        }

        private fun createMarqueeText(text: String): TextWidget = TextWidget(text).apply {
            ellipsize = Ellipsize.MARQUEE
            marqueeFadeSize = 6f
            gravity = Gravity.CENTER_LEFT
        }
    }
}
