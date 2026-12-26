package org.academy.internal.client.validation;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.InputConstants;
import org.academy.api.client.gui.event.MouseEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.gui.drawable.ColorDrawable;
import org.academy.api.client.gui.layout.Gravity;
import org.academy.api.client.gui.screen.UiScreen;
import org.academy.api.client.gui.texture.IdentifierTextureSource;
import org.academy.api.client.gui.widget.*;
import org.academy.api.client.resources.R;
import org.academy.internal.client.app.music.backend.MusicPlayerBackend;
import org.academy.internal.client.app.music.backend.OnlineMusicManager;
import org.academy.internal.client.app.music.common.PlaybackController;
import org.academy.internal.client.app.music.data.MusicInfo;
import org.academy.internal.client.app.music.data.MusicSource;
import org.academy.internal.client.app.music.decoder.DecoderFactory;
import org.academy.internal.client.app.music.session.JukeboxSessionController;
import org.academy.internal.client.app.music.session.RoomSessionController;
import org.academy.internal.client.app.music.ui.MusicApp;
import org.academy.internal.common.music.SharedTrackEntry;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Opt-in real audio/UI regression probe in an isolated singleplayer world.
 */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class MusicPlaybackClientSmoke {
    private static final boolean ENABLED = Boolean.getBoolean("academy.musicPlaybackSmoke");
    private static final List<Map<String, Object>> RESULTS = new ArrayList<>();
    private static final String LOCAL_TITLE = "Music smoke local";
    private static final String SHARED_TITLE = "Music smoke shared";
    private static MusicInfo localTrack;
    private static SharedTrackEntry sharedTrack;
    private static WidgetContext context;
    private static Widget content;
    private static int stage, ticks, totalTicks;
    private static volatile int captures;
    private static long stageStartedNanos = System.nanoTime();
    private static float previousPosition;
    private static String previousTimeText;
    private static boolean initialPlayVerified;
    private static boolean searchFailed;
    private static OnlineMusicManager.SearchEntry qqPlaybackEntry;
    private static int searchTerminalTick = -1;
    private static boolean finished;
    private static volatile Throwable screenshotFailure;

    private MusicPlaybackClientSmoke() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!ENABLED || finished) return;
        var client = Minecraft.getInstance();
        if (client.level == null || client.player == null || client.getSingleplayerServer() == null) return;
        try {
            var directory = client.gameDirectory.toPath().toAbsolutePath().normalize();
            check(directory.getParent() != null && directory.getParent().getFileName().toString().equals("run")
                    && directory.getFileName().toString().startsWith("music-playback-smoke"), "isolated directory required");
            check(++totalTicks < 5000, "music playback smoke timeout");
            boolean loadingOnline = stage == 29 || stage == 31 || stage == 33;
            check(++ticks < (loadingOnline ? 1500 : 200), "stage timeout: " + stage
                    + "; music status=" + OnlineMusicManager.INSTANCE.getStatus());
            if (screenshotFailure != null) throw new IllegalStateException("screenshot failed", screenshotFailure);
            var backend = MusicPlayerBackend.Companion.getInstance();
            switch (stage) {
                case 0 -> {
                    localTrack = track("clark", LOCAL_TITLE);
                    var shared = track("danny", SHARED_TITLE);
                    sharedTrack = new SharedTrackEntry("local", shared.getExternalId(), SHARED_TITLE,
                            "Vanilla OGG regression fixture", shared.getDurationSeconds(), false, "");
                    backend.addOnlineTrack(localTrack, false);
                    backend.addOnlineTrack(shared, false);
                    backend.setVolume(0.02f);
                    JukeboxSessionController.INSTANCE.setSubscribed(false);
                    open(client);
                    next();
                }
                case 1 -> {
                    if (ticks < 20 || !backend.getPlaylist().contains(localTrack)) return;
                    check(backend.getCurrentTrackIndex() == -1, "initial playback unexpectedly has a selected track");
                    click("play_pause");
                    next();
                }
                case 2 -> {
                    if (!initialPlayVerified) {
                        if (!backend.isPlaying()) return;
                        check(backend.getPlaybackController() == PlaybackController.LOCAL,
                                "initial play button did not start local playback");
                        record("initial_play_without_selected_track", backend);
                        initialPlayVerified = true;
                        clickLocalTrack();
                        ticks = 0;
                        return;
                    }
                    if (!playing(backend, localTrack.getExternalId()) || backend.getCurrentTime() < 0.5f) return;
                    check(backend.getPlaybackController() == PlaybackController.LOCAL, "local playback was not enabled");
                    assertNormal(LOCAL_TITLE, true);
                    capture(client, "local_normal");
                    record("local_playback_enabled", backend);
                    RoomSessionController.INSTANCE.createRoom("Playback smoke");
                    next();
                }
                case 3 -> {
                    if (RoomSessionController.INSTANCE.getRoomState() == null) return;
                    RoomSessionController.INSTANCE.playTrack(sharedTrack);
                    next();
                }
                case 4 -> {
                    if (!roomPlaying(backend) || ticks < 25) return;
                    assertNormal(SHARED_TITLE, true);
                    remember(backend);
                    mode("ROOM");
                    next();
                }
                case 5 -> {
                    if (ticks < 25) return;
                    assertContinuous(backend, "room_view");
                    check(hasText(content, "title", SHARED_TITLE), "room title missing");
                    capture(client, "room_dedicated");
                    mode("NORMAL");
                    next();
                }
                case 6 -> {
                    if (ticks < 25) return;
                    assertContinuous(backend, "room_return_normal");
                    assertNormal(SHARED_TITLE, true);
                    click("play_pause");
                    next();
                }
                case 7 -> {
                    if (RoomSessionController.INSTANCE.expectedPlaying() || !backend.isPaused()) return;
                    if (ticks < 10) return;
                    assertNormal(SHARED_TITLE, false);
                    record("normal_pause_routes_to_room", backend);
                    mode("ROOM");
                    next();
                }
                case 8 -> {
                    if (ticks < 15) return;
                    check(backend.isPaused(), "room view resumed paused audio");
                    click("play");
                    next();
                }
                case 9 -> {
                    if (!roomPlaying(backend) || ticks < 10) return;
                    mode("NORMAL");
                    next();
                }
                case 10 -> {
                    if (ticks < 25) return;
                    assertNormal(SHARED_TITLE, true);
                    remember(backend);
                    previousTimeText = currentTimeText();
                    next();
                }
                case 11 -> {
                    if (ticks < 30) return;
                    assertContinuous(backend, "room_second_normal_updates");
                    check(!previousTimeText.equals(currentTimeText()), "normal time label stopped updating after two view switches");
                    capture(client, "room_return_normal");
                    client.gui.setScreen(null);
                    remember(backend);
                    next();
                }
                case 12 -> {
                    if (ticks < 20) return;
                    assertContinuous(backend, "room_closed_app");
                    open(client);
                    next();
                }
                case 13 -> {
                    if (ticks < 20) return;
                    assertNormal(SHARED_TITLE, true);
                    assertContinuous(backend, "room_reopened_app");
                    RoomSessionController.INSTANCE.leaveRoom();
                    next();
                }
                case 14 -> {
                    if (RoomSessionController.INSTANCE.getRoomState() != null) return;
                    JukeboxSessionController.INSTANCE.setSubscribed(true);
                    JukeboxSessionController.INSTANCE.requestTrack(sharedTrack);
                    next();
                }
                case 15 -> {
                    if (!jukeboxPlaying(backend) || ticks < 25) return;
                    assertNormal(SHARED_TITLE, true);
                    remember(backend);
                    mode("JUKEBOX");
                    next();
                }
                case 16 -> {
                    if (ticks < 25) return;
                    assertContinuous(backend, "jukebox_view");
                    check(hasText(content, "title", SHARED_TITLE), "jukebox title missing");
                    capture(client, "jukebox_dedicated");
                    mode("NORMAL");
                    next();
                }
                case 17 -> {
                    if (ticks < 25) return;
                    assertContinuous(backend, "jukebox_return_normal");
                    assertNormal(SHARED_TITLE, true);
                    mode("JUKEBOX");
                    next();
                }
                case 18 -> {
                    if (ticks < 20) return;
                    assertContinuous(backend, "jukebox_second_view");
                    mode("NORMAL");
                    next();
                }
                case 19 -> {
                    if (ticks < 20) return;
                    assertNormal(SHARED_TITLE, true);
                    remember(backend);
                    previousTimeText = currentTimeText();
                    next();
                }
                case 20 -> {
                    if (ticks < 30) return;
                    assertContinuous(backend, "jukebox_second_normal_updates");
                    check(!previousTimeText.equals(currentTimeText()), "jukebox normal time label stopped updating");
                    capture(client, "jukebox_return_normal");
                    client.gui.setScreen(null);
                    remember(backend);
                    next();
                }
                case 21 -> {
                    if (ticks < 20) return;
                    assertContinuous(backend, "jukebox_closed_app");
                    open(client);
                    next();
                }
                case 22 -> {
                    if (ticks < 20) return;
                    assertNormal(SHARED_TITLE, true);
                    assertContinuous(backend, "jukebox_reopened_app");
                    clickLocalTrack();
                    next();
                }
                case 23 -> {
                    if (!playing(backend, localTrack.getExternalId()) || ticks < 25) return;
                    check(backend.getPlaybackController() == PlaybackController.LOCAL, "jukebox reclaimed explicit local playback");
                    check(!JukeboxSessionController.INSTANCE.getSubscribed(), "local playback did not mute jukebox");
                    assertNormal(LOCAL_TITLE, true);
                    record("local_playback_reclaims_jukebox", backend);
                    JukeboxSessionController.INSTANCE.setSubscribed(true);
                    next();
                }
                case 24 -> {
                    if (!jukeboxPlaying(backend) || ticks < 10) return;
                    RoomSessionController.INSTANCE.createRoom("Playback smoke again");
                    next();
                }
                case 25 -> {
                    if (RoomSessionController.INSTANCE.getRoomState() == null) return;
                    RoomSessionController.INSTANCE.playTrack(sharedTrack);
                    next();
                }
                case 26 -> {
                    if (!roomPlaying(backend) || ticks < 20) return;
                    clickLocalTrack();
                    next();
                }
                case 27 -> {
                    if (!playing(backend, localTrack.getExternalId()) || ticks < 25) return;
                    check(RoomSessionController.INSTANCE.getRoomState() == null, "local playback did not leave room");
                    check(!JukeboxSessionController.INSTANCE.getSubscribed(), "room-to-local switch did not mute active jukebox");
                    check(backend.getPlaybackController() == PlaybackController.LOCAL, "room reclaimed explicit local playback");
                    assertNormal(LOCAL_TITLE, true);
                    record("local_playback_reclaims_room_with_active_jukebox", backend);
                    capture(client, "local_after_shared");
                    next();
                }
                case 28 -> {
                    if (captures < 6) return;
                    startSearch(OnlineMusicManager.Provider.NETEASE);
                    next();
                }
                case 29 -> {
                    if (!collectSearchResult(client, OnlineMusicManager.Provider.NETEASE)) return;
                    next();
                }
                case 30 -> {
                    if (captures < 7 || ticks < 10) return;
                    startSearch(OnlineMusicManager.Provider.QQ);
                    next();
                }
                case 31 -> {
                    if (!collectSearchResult(client, OnlineMusicManager.Provider.QQ)) return;
                    next();
                }
                case 32 -> {
                    if (captures < 8) return;
                    var results = personalSearch().getResults();
                    for (int index = 0; index < results.size(); index++) {
                        var entry = results.get(index);
                        if (entry.getProvider() != OnlineMusicManager.Provider.QQ || entry.getVip()) continue;
                        qqPlaybackEntry = entry;
                        var row = requireWidget(content, "result_" + index);
                        click(row, "play");
                        break;
                    }
                    check(qqPlaybackEntry != null, "QQ search did not return a free track for playback validation");
                    next();
                }
                case 33 -> {
                    var status = OnlineMusicManager.INSTANCE.getStatus();
                    check(!status.startsWith("缓存失败") && !status.startsWith("播放失败"),
                            "QQ online playback failed: " + status);
                    check(System.nanoTime() - stageStartedNanos < 65_000_000_000L,
                            "QQ online playback timed out: " + status);
                    if (!backend.isPlaying()) return;
                    var current = backend.getCurrentMusicInfo();
                    if (current == null || !qqPlaybackEntry.getId().equals(current.getExternalId())
                            || backend.getCurrentTime() < 1f) return;
                    check(current.getProvider().equals("qq"), "unexpected playback provider");
                    check(backend.getPlaybackController() == PlaybackController.LOCAL,
                            "QQ search result did not start local playback");
                    click("return");
                    next();
                }
                case 34 -> {
                    if (ticks < 20) return;
                    check(playing(backend, qqPlaybackEntry.getId()), "QQ audio stopped after returning to playlist");
                    assertNormal(qqPlaybackEntry.getTitle(), true);
                    record("qq_search_result_playback", backend);
                    capture(client, "qq_online_playback");
                    next();
                }
                case 35 -> {
                    if (captures < 9) return;
                    write(client, !searchFailed, searchFailed
                            ? new IllegalStateException("Online search failed; see per-provider results") : null);
                    if (searchFailed) {
                        AcademyCraft.LOGGER.error("MUSIC_PLAYBACK_CLIENT_SMOKE_FAILED cases={} screenshots={}; see per-provider results",
                                RESULTS.size(), captures);
                    } else {
                        AcademyCraft.LOGGER.info("MUSIC_PLAYBACK_CLIENT_SMOKE_PASSED cases={} screenshots={}", RESULTS.size(), captures);
                    }
                    finished = true;
                    client.stop();
                }
                default -> throw new IllegalStateException("Unknown stage " + stage);
            }
        } catch (Throwable failure) {
            AcademyCraft.LOGGER.error("MUSIC_PLAYBACK_CLIENT_SMOKE_FAILED stage=" + stage, failure);
            try { write(client, false, failure); } catch (Exception ignored) { }
            finished = true;
            client.stop();
        }
    }

    private static MusicInfo track(String name, String title) throws Exception {
        var id = Identifier.parse("minecraft:sounds/music/game/" + name + ".ogg");
        var source = MusicSource.Companion.fromIdentifier(id);
        int duration;
        try (var decoder = DecoderFactory.INSTANCE.create(source.getData())) {
            check(decoder != null && decoder.getSampleRate() > 0, "vanilla OGG fixture unavailable: " + id);
            duration = (int) (decoder.getTotalSamples() / decoder.getSampleRate());
        }
        check(duration >= 60, "vanilla OGG fixture too short");
        return new MusicInfo(R.textures.gui.app.music.icon, source, title,
                "Vanilla OGG regression fixture", "local", id.toString(), duration, false, "");
    }

    private static void open(Minecraft client) {
        client.gui.setScreen(new UiScreen(Component.literal("Music playback smoke")) {
            @Override protected void onInit() {
                context = MusicApp.INSTANCE.createContext();
                content = context.get();
                content.setLayoutParams(new FrameLayoutWidget.LayoutParams().size(384, 200).gravity(Gravity.CENTER));
                content.setBackground(new ColorDrawable(0x80000000));
                getRoot().addChild("music", content);
            }
            @Override public boolean isPauseScreen() { return false; }
        });
    }

    private static void mode(String name) throws Exception {
        for (Method method : context.getClass().getDeclaredMethods()) {
            if (!method.getName().equals("navigate")) continue;
            for (Object constant : method.getParameterTypes()[0].getEnumConstants()) {
                if (!((Enum<?>) constant).name().equals(name)) continue;
                method.setAccessible(true);
                method.invoke(context, constant);
                return;
            }
        }
        throw new IllegalStateException("View mode unavailable: " + name);
    }

    private static boolean playing(MusicPlayerBackend backend, String id) {
        if (!backend.isPlaying()) return false;
        var current = backend.getCurrentMusicInfo();
        return current != null && id.equals(current.getExternalId());
    }

    private static boolean roomPlaying(MusicPlayerBackend backend) {
        return RoomSessionController.INSTANCE.getRoomState() != null
                && RoomSessionController.INSTANCE.expectedPlaying() && playing(backend, sharedTrack.trackId());
    }

    private static boolean jukeboxPlaying(MusicPlayerBackend backend) {
        return JukeboxSessionController.INSTANCE.isActivelyPlaying() && playing(backend, sharedTrack.trackId());
    }

    private static void remember(MusicPlayerBackend backend) { previousPosition = backend.getCurrentTime(); }

    private static void assertContinuous(MusicPlayerBackend backend, String scenario) {
        check(playing(backend, sharedTrack.trackId()), "shared audio stopped: " + scenario);
        check(backend.getCurrentTime() > previousPosition + 0.2f, "shared progress restarted or stopped: " + scenario);
        var expected = RoomSessionController.INSTANCE.getRoomState() != null
                ? RoomSessionController.INSTANCE.expectedPositionSeconds()
                : JukeboxSessionController.INSTANCE.expectedPositionSeconds();
        check(Math.abs(backend.getCurrentTime() - expected) < 2.5f, "shared audio/UI timeline drift: " + scenario);
        record(scenario, backend);
        remember(backend);
    }

    private static void assertNormal(String title, boolean playing) {
        check(hasText(content, "title", title), "normal title stale: " + title);
        var button = (ButtonWidget) requireWidget(content, "play_pause");
        var icon = (ImageWidget) requireWidget(button, "icon");
        check(icon.getTextureSource() instanceof IdentifierTextureSource, "normal play icon has no identifier texture");
        var id = ((IdentifierTextureSource) icon.getTextureSource()).getIdentifier();
        check(id.equals(playing ? R.textures.gui.app.music.pause : R.textures.gui.app.music.play),
                "normal play/pause icon stale: " + id);
    }

    private static String currentTimeText() { return ((TextWidget) requireWidget(content, "time_current")).getText().toString(); }

    private static void assertSearchIcon(Minecraft client, Widget row, String action, Identifier expected) {
        var icon = (ImageWidget) requireWidget(requireWidget(row, action), "icon");
        check(icon.isVisible() && icon.getWidth() > 0 && icon.getHeight() > 0, "invisible search icon: " + action);
        check(icon.getTextureSource() instanceof IdentifierTextureSource source && expected.equals(source.getIdentifier()),
                "wrong search icon: " + action);
        var view = icon.getTextureSource().getTextureView();
        var missing = client.getTextureManager().getTexture(MissingTextureAtlasSprite.getLocation()).getTextureView();
        check(view != null && !view.isClosed() && view != missing, "missing search texture: " + expected);
    }

    private static void startSearch(OnlineMusicManager.Provider provider) {
        searchTerminalTick = -1;
        OnlineMusicManager.INSTANCE.selectProvider(provider);
        ((TextInputWidget) requireWidget(content, "query")).setText("only my railgun");
        click("submit");
    }

    private static boolean collectSearchResult(Minecraft client, OnlineMusicManager.Provider provider) throws ReflectiveOperationException {
        var search = personalSearch();
        var manager = OnlineMusicManager.INSTANCE;
        if (ticks < 10) return false;
        boolean timedOut = ticks >= 1400 || System.nanoTime() - stageStartedNanos >= 65_000_000_000L;
        boolean providerFailed = search.getMessage().startsWith("搜索失败");
        boolean emptyResult = search.getResults().isEmpty() && search.getMessage().contains("条结果");
        if (search.getResults().isEmpty() && !providerFailed && !timedOut && !emptyResult) return false;
        if (searchTerminalTick < 0) searchTerminalTick = ticks;
        if (ticks < searchTerminalTick + 5) return false;
        var result = new LinkedHashMap<String, Object>();
        result.put("case", "online_search_" + provider.getStorageName());
        result.put("results", search.getResults().size());
        result.put("status", search.getMessage());
        result.put("query", "only my railgun");
        try {
            check(!providerFailed, provider + " online search failed: " + search.getMessage());
            check(!timedOut, provider + " online search timed out: " + search.getMessage());
            check(!emptyResult, provider + " returned no search results");
            check(manager.getSelectedProvider() == provider, "search provider changed unexpectedly");
            check(search.getResults().stream().allMatch(entry -> entry.getProvider() == provider), "stale provider results");
            var firstResult = requireWidget(content, "result_0");
            check(firstResult.isVisible(), "search result did not appear in GUI");
            assertSearchIcon(client, firstResult, "play", R.textures.gui.app.music.play);
            assertSearchIcon(client, firstResult, "add", R.textures.gui.icon.add);
            result.put("search_icons_visible", true);
            var name = (TextWidget) requireWidget(firstResult, "name");
            check(name.getWidth() >= 70f && name.getHeight() > 0f && !name.getText().isBlank(),
                    "search result title has no readable space: " + name.getWidth() + "x" + name.getHeight());
            var count = (TextWidget) requireWidget(content, "search_count");
            check(count.isVisible() && count.getText().toString().endsWith("(" + search.getResults().size() + ")"),
                    "search result count stale in GUI");
            result.put("passed", true);
            result.put("result_row_visible", true);
            result.put("result_count_visible", true);
        } catch (Throwable failure) {
            searchFailed = true;
            result.put("passed", false);
            result.put("failure", failure.toString());
            AcademyCraft.LOGGER.error("MUSIC_PLAYBACK_SEARCH_FAILED provider={}", provider, failure);
        }
        boolean passed = Boolean.TRUE.equals(result.get("passed"));
        var screenshot = "online_search_" + provider.getStorageName() + (passed ? "_success" : "_failure");
        result.put("screenshot", screenshotName(client, screenshot));
        RESULTS.add(result);
        capture(client, screenshot);
        return true;
    }

    private static void clickLocalTrack() {
        var backend = MusicPlayerBackend.Companion.getInstance();
        var index = backend.getPlaylist().indexOf(localTrack);
        check(index >= 0, "local fixture disappeared");
        click(requireWidget(content, "track_" + index), "body");
    }

    private static OnlineMusicManager.Search personalSearch() throws ReflectiveOperationException {
        var field = context.getClass().getDeclaredField("searches");
        field.setAccessible(true);
        var searches = (Map<?, ?>) field.get(context);
        return searches.entrySet().stream()
                .filter(entry -> ((Enum<?>) entry.getKey()).name().equals("NORMAL"))
                .map(entry -> (OnlineMusicManager.Search) entry.getValue()).findFirst().orElseThrow();
    }

    private static void click(String name) {
        click(content, name);
    }

    private static void click(Widget parent, String name) {
        var button = (ButtonWidget) requireWidget(parent, name);
        check(button.isAbsoluteEnabled() && button.getWidth() > 0 && button.getHeight() > 0, "button unavailable: " + name);
        var x = button.getAbsoluteX() + button.getAbsoluteTranslationX() + button.getWidth() / 2;
        var y = button.getAbsoluteY() + button.getAbsoluteTranslationY() + button.getHeight() / 2;
        var press = MouseEvent.Companion.createPressEvent(x, y, InputConstants.MOUSE_BUTTON_LEFT);
        var release = MouseEvent.Companion.createReleaseEvent(x, y, InputConstants.MOUSE_BUTTON_LEFT);
        button.dispatchEvent(press);
        button.dispatchEvent(release);
        check(press.isConsumed() && release.isConsumed(), "click not handled: " + name);
    }

    private static Widget requireWidget(Widget widget, String name) {
        var found = find(widget, name);
        check(found != null, "widget missing: " + name);
        return found;
    }

    private static Widget find(Widget widget, String name) {
        if (name.equals(widget.getName())) return widget;
        if (widget instanceof WidgetContainer container) {
            for (Widget child : container.getChildren().values()) {
                var found = find(child, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static boolean hasText(Widget widget, String name, String text) {
        if (name.equals(widget.getName()) && widget instanceof TextWidget label && text.contentEquals(label.getText())) return true;
        if (widget instanceof WidgetContainer container) {
            for (Widget child : container.getChildren().values()) if (hasText(child, name, text)) return true;
        }
        return false;
    }

    private static void record(String name, MusicPlayerBackend backend) {
        RESULTS.add(Map.of("case", name, "audio_seconds", backend.getCurrentTime(),
                "controller", backend.getPlaybackController().name(), "playing", backend.isPlaying()));
    }

    private static void capture(Minecraft client, String name) {
        var filename = screenshotName(client, name);
        var path = client.gameDirectory.toPath().resolve("screenshots").resolve(filename);
        Screenshot.grab(client.gameDirectory, filename, client.gameRenderer.mainRenderTarget(), 1, message -> {
            try {
                check(Files.isRegularFile(path) && Files.size(path) > 0, "screenshot missing: " + message.getString());
                captures++;
            } catch (Throwable error) { screenshotFailure = error; }
        });
    }

    private static String screenshotName(Minecraft client, String name) {
        return "music-playback-" + client.getLanguageManager().getSelected() + "-" + name + ".png";
    }

    private static void write(Minecraft client, boolean passed, Throwable failure) throws Exception {
        var report = new LinkedHashMap<String, Object>();
        report.put("passed", passed);
        report.put("stage", stage);
        report.put("cases", RESULTS);
        report.put("screenshots", captures);
        report.put("actual_audio_decoder_and_device", initialPlayVerified);
        report.put("real_music_network_packets", stage >= 3);
        report.put("actual_mouse_actions", false);
        report.put("online_search_attempted", stage >= 29);
        report.put("online_search_covered", RESULTS.stream()
                .filter(result -> result.get("case").toString().startsWith("online_search_")).count() == 2);
        report.put("online_search_passed", RESULTS.stream()
                .filter(result -> result.get("case").toString().startsWith("online_search_")
                        && Boolean.TRUE.equals(result.get("passed"))).count() == 2);
        report.put("qq_online_playback_passed", RESULTS.stream()
                .anyMatch(result -> result.get("case").equals("qq_search_result_playback")));
        if (failure != null) report.put("failure", failure.toString());
        Files.writeString(client.gameDirectory.toPath().resolve("music-playback-smoke.json"),
                new GsonBuilder().setPrettyPrinting().create().toJson(report) + "\n");
    }

    private static void next() { stage++; ticks = 0; stageStartedNanos = System.nanoTime(); }

    private static void check(boolean value, String message) { if (!value) throw new IllegalStateException(message); }
}
