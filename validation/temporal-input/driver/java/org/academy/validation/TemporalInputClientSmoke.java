package org.academy.validation;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.player.ClientInput;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.GameType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.input.UiInputContext;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;

import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;

/** Only compiled by this validation init script; uses an isolated copied world and real raw callbacks. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class TemporalInputClientSmoke {
    private static final boolean ENABLED = Boolean.getBoolean("academy.temporalInputSmoke");
    private static final boolean ACTUAL = Boolean.getBoolean("academy.temporalActualAddons");
    private static final String ORDINARY = "temporal_fixture_ordinary";
    private static final String TOGGLE = VectorReflection.Client.KEY_NAME_TOGGLE;
    private static final int KEY = 297; // F8, deliberately different from the configured default.
    private static final int OTHER_KEY = 298;
    private static boolean opened, configured, finished;
    private static volatile boolean serverReady;
    private static volatile Throwable failure;
    private static int startupTicks, ticks, phase, phaseTicks, cameraFrames, ordinaryCalls;
    private static InputSystem.KeyCombination originalBinding;
    private static boolean originalEnabled;

    private TemporalInputClientSmoke() {}

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if (!ENABLED || finished) return;
        var client = Minecraft.getInstance();
        try {
            require(client.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString()
                    .startsWith("temporal-input-client-smoke"), "Isolated temporal-input-client-smoke directory required");
            if (failure != null) throw new IllegalStateException("Server preparation failed", failure);
            if (client.level == null) { openWorld(client); return; }
            if (client.player == null || client.getSingleplayerServer() == null || client.gui.overlay() != null) return;
            require(++ticks < 1200, "Timed out in phase " + phase);
            if (!configured) {
                configured = true;
                client.options.pauseOnLostFocus = false;
                client.options.setCameraType(CameraType.FIRST_PERSON);
                client.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
                client.gui.setScreen(null);
                prepare(client);
                return;
            }
            if (!serverReady || !AbilitySystemClient.canToggleSkill(Skills.VECTOR_REFLECTION.get())) return;
            phaseTicks++;
            switch (phase) {
                case 0 -> {
                    // Repeated runs may load a saved enabled state before the server's reset packet arrives.
                    if (enabled() || TemporalClientRuntime.isLocalExternallyImmune()) return;
                    originalBinding = InputSystem.getKeyBinding(TOGGLE);
                    originalEnabled = InputSystem.isKeyBindingEnabled(TOGGLE);
                    InputSystem.updateKeyBinding(TOGGLE, InputSystem.combo(InputSystem.InputType.KEYBOARD,
                            KEY, InputConstants.PRESS, InputConstants.MOD_ALT));
                    InputSystem.addKeyBinding(ORDINARY, InputSystem.combo(InputSystem.InputType.KEYBOARD,
                            OTHER_KEY, InputConstants.PRESS, 0), ignored -> ordinaryCalls++);
                    if (ACTUAL) {
                        ActualTemporalProfile.start(client);
                        next(7);
                        return;
                    }
                    fixture("TemporalFixtureMod", "attack", new Class<?>[]{boolean.class}, true);
                    fixture("ForeignInputEventWriter", "lockBindings", new Class<?>[0]);
                    require(InputSystem.isKeyBindingEnabled(TOGGLE), "External lock disabled the escape binding");
                    require(!InputSystem.isKeyBindingEnabled(ORDINARY), "Ordinary binding escaped with reflection off");
                    key(client, OTHER_KEY, 0);
                    require(ordinaryCalls == 0, "Ordinary input was dispatched through the escape path");
                    key(client, KEY, InputConstants.MOD_ALT);
                    next(1);
                }
                case 1 -> {
                    if (!enabled() || !TemporalClientRuntime.isLocalExternallyImmune()) return;
                    verifyInputWrites(client);
                    if (ACTUAL) ActualTemporalProfile.beginMovement(client);
                    next(2);
                }
                case 2 -> {
                    if (cameraFrames < 3) return;
                    if (ACTUAL && !ActualTemporalProfile.movementAccepted(client, phaseTicks)) return;
                    client.options.keyUp.setDown(false);
                    InputSystem.updateKeyBinding(TOGGLE, InputSystem.combo(InputSystem.InputType.MOUSE,
                            4, InputConstants.PRESS, 0));
                    mouse(client);
                    next(3);
                }
                case 3 -> {
                    if (enabled() || TemporalClientRuntime.isLocalExternallyImmune()) return;
                    if (ACTUAL) require(ActualTemporalProfile.active(), "Actual control expired before off verification");
                    client.options.keyUp.setDown(true);
                    client.player.input.tick();
                    require(client.player.input.keyPresses.equals(Input.EMPTY), "Input lock did not return after immunity closed");
                    client.options.keyUp.setDown(false);
                    UiInputContext.run(() -> InputSystem.setKeyBindingEnabled(TOGGLE, false));
                    mouse(client);
                    next(4);
                }
                case 4 -> {
                    if (phaseTicks < 12) return;
                    require(!enabled(), "Raw dispatch ignored the user's disabled binding");
                    UiInputContext.run(() -> InputSystem.setKeyBindingEnabled(TOGGLE, true));
                    client.gui.setScreen(new PauseScreen(false));
                    mouse(client);
                    next(5);
                }
                case 5 -> {
                    if (phaseTicks < 12) return;
                    require(!enabled(), "Raw dispatch bypassed an open screen");
                    client.gui.setScreen(null);
                    mouse(client);
                    next(6);
                }
                case 6 -> {
                    if (!enabled() || !TemporalClientRuntime.isLocalExternallyImmune()) return;
                    if (ACTUAL && !ActualTemporalProfile.finish(client)) return;
                    if (!ACTUAL) {
                        require(counter("rawKeyAttempts") >= 2 && counter("rawMouseAttempts") >= 3,
                                "Foreign raw handlers did not execute");
                        require(counter("inputAttempts") > 0 && counter("cameraAttempts") > 0,
                                "Foreign direct-write handlers did not execute");
                        fixture("TemporalFixtureMod", "attack", new Class<?>[]{boolean.class}, false);
                    }
                    InputSystem.clearTemporalBindingRestrictions();
                    InputSystem.updateKeyBinding(TOGGLE, originalBinding);
                    UiInputContext.run(() -> InputSystem.setKeyBindingEnabled(TOGGLE, originalEnabled));
                    InputSystem.removeKeyBinding(ORDINARY);
                    if (ACTUAL) AcademyCraft.LOGGER.info("TEMPORAL_INPUT_ACTUAL_SMOKE_PASSED active_timestop=true active_cinema=true off_on_off_on=true camera_frames={}", cameraFrames);
                    else AcademyCraft.LOGGER.info("TEMPORAL_INPUT_CLIENT_SMOKE_PASSED raw_keyboard={} raw_mouse={} direct_input={} camera={} camera_frames={}",
                                counter("rawKeyAttempts"), counter("rawMouseAttempts"), counter("inputAttempts"),
                                counter("cameraAttempts"), cameraFrames);
                    finished = true;
                    client.stop();
                }
                case 7 -> {
                    if (!ActualTemporalProfile.active()) return;
                    require(InputSystem.isKeyBindingEnabled(TOGGLE), "Actual bind lock disabled the escape binding");
                    require(!InputSystem.isKeyBindingEnabled(ORDINARY), "Actual bind lock did not restrict ordinary skills");
                    client.options.keyUp.setDown(true);
                    client.player.input.tick();
                    require(client.player.input.keyPresses.equals(Input.EMPTY), "Actual cinema did not freeze unprotected input");
                    client.options.keyUp.setDown(false);
                    key(client, OTHER_KEY, 0);
                    require(ordinaryCalls == 0, "Ordinary skill escaped actual time stop");
                    key(client, KEY, InputConstants.MOD_ALT);
                    next(1);
                }
                default -> throw new IllegalStateException("Unexpected phase " + phase);
            }
        } catch (Throwable error) { fail(client, error); }
    }

    @SubscribeEvent public static void rendered(RenderFrameEvent.Post event) {
        if (!ENABLED || finished) return;
        var client = Minecraft.getInstance();
        try {
            if (ACTUAL && phase == 4) ActualTemporalProfile.observeLockedCamera(client);
            if (phase != 2 || client.player == null) return;
            if (ACTUAL ? !ActualTemporalProfile.active() : counter("cameraAttempts") == 0) return;
            var camera = client.gameRenderer.mainCamera();
            require(camera.position().distanceToSqr(client.player.getEyePosition()) < 4,
                    "Foreign camera position replaced the local viewpoint");
            require(!camera.isDetached(), "Foreign direct detached write escaped protection");
            require(Math.abs(camera.getRoll()) < 0.001F, "Foreign camera rotation escaped protection");
            cameraFrames++;
        } catch (Throwable error) { fail(client, error); }
    }

    private static void verifyInputWrites(Minecraft client) throws ReflectiveOperationException {
        client.options.keyUp.setDown(true);
        client.player.input.tick();
        require(client.player.input.keyPresses.forward() && client.player.input.getMoveVector().y > 0,
                "Foreign tail injection replaced vanilla keyboard input");
        var accepted = client.player.input.keyPresses;
        var vector = client.player.input.getMoveVector();
        writeForeignInput(client);
        require(client.player.input.keyPresses.equals(accepted) && client.player.input.getMoveVector().equals(vector),
                "Foreign event-style direct writes escaped protection");
        UiInputContext.run(() -> {
            try { writeForeignInput(client); }
            catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
        });
        require(client.player.input.keyPresses.equals(Input.EMPTY), "GUI-owned input change was blocked");
        client.options.keyUp.setDown(false);
        client.player.input.tick();
    }

    private static void writeForeignInput(Minecraft client) throws ReflectiveOperationException {
        if (ACTUAL) ActualTemporalProfile.writeInput();
        else fixture("ForeignInputEventWriter", "writeInput", new Class<?>[]{ClientInput.class}, client.player.input);
    }

    private static boolean enabled() {
        return AbilitySystemClient.getSkillData(Skills.VECTOR_REFLECTION.get()).map(data -> data.isEnabled()).orElse(false);
    }

    private static void prepare(Minecraft client) {
        var id = client.player.getUUID();
        client.getSingleplayerServer().execute(() -> {
            try {
                var player = client.getSingleplayerServer().getPlayerList().getPlayer(id);
                require(player != null, "Missing integrated server player");
                VectorReflection.Server.forceDeactivate(player);
                var system = AbilitySystemServer.getSystem(player);
                system.setPlayerAbilityCategory(id, AbilityCategories.ACCELERATOR.get());
                system.setPlayerLevel(id, 5);
                system.addPlayerSkill(player, Skills.VECTOR_REFLECTION.get().getKeyString());
                system.setPlayerBaseMaxCP(id, 1_000_000);
                system.setPlayerAvailableCP(id, 1_000_000);
                player.setGameMode(GameType.CREATIVE);
                serverReady = true;
            } catch (Throwable error) { failure = error; }
        });
    }

    private static void key(Minecraft client, int key, int modifiers) throws ReflectiveOperationException {
        var method = client.keyboardHandler.getClass().getDeclaredMethod("keyPress", long.class, int.class, KeyEvent.class);
        method.setAccessible(true);
        method.invoke(client.keyboardHandler, client.getWindow().handle(), InputConstants.PRESS, new KeyEvent(key, 0, modifiers));
        method.invoke(client.keyboardHandler, client.getWindow().handle(), InputConstants.RELEASE, new KeyEvent(key, 0, modifiers));
    }

    private static void mouse(Minecraft client) throws ReflectiveOperationException {
        var method = client.mouseHandler.getClass().getDeclaredMethod("onButton", long.class, MouseButtonInfo.class, int.class);
        method.setAccessible(true);
        method.invoke(client.mouseHandler, client.getWindow().handle(), new MouseButtonInfo(4, 0), InputConstants.PRESS);
        method.invoke(client.mouseHandler, client.getWindow().handle(), new MouseButtonInfo(4, 0), InputConstants.RELEASE);
    }

    private static Object fixture(String name, String method, Class<?>[] types, Object... args) throws ReflectiveOperationException {
        try { return Class.forName("academy.validation.foreign." + name).getMethod(method, types).invoke(null, args); }
        catch (InvocationTargetException error) { throw new IllegalStateException(error.getCause()); }
    }

    private static int counter(String name) throws ReflectiveOperationException {
        return Class.forName("academy.validation.foreign.TemporalFixtureMod").getField(name).getInt(null);
    }

    private static void next(int value) {
        phase = value;
        phaseTicks = 0;
        AcademyCraft.LOGGER.info("TEMPORAL_INPUT_CLIENT_SMOKE_PHASE {}", phase);
    }

    private static void openWorld(Minecraft client) {
        require(++startupTicks < 1400, "Never entered the copied world");
        if (client.gui.screen() instanceof net.minecraft.client.gui.screens.BackupConfirmScreen screen) {
            var label = net.minecraft.network.chat.Component.translatable("selectWorld.backupJoinConfirmButton").getString();
            for (var child : screen.children()) if (child instanceof net.minecraft.client.gui.components.Button button
                    && button.getMessage().getString().equals(label)) {
                button.onPress(new net.minecraft.client.input.InputWithModifiers() {
                    @Override public int input() { return 257; }
                    @Override public int modifiers() { return 0; }
                });
                return;
            }
        }
        if (!opened && client.isGameLoadFinished() && client.gui.overlay() == null
                && client.gui.screen() instanceof net.minecraft.client.gui.screens.TitleScreen) {
            require(Files.isRegularFile(client.gameDirectory.toPath().resolve("saves/New World/level.dat")), "Copied New World required");
            opened = true;
            client.createWorldOpenFlows().openWorld("New World", client::stop);
        }
    }

    private static void fail(Minecraft client, Throwable failure) {
        finished = true;
        AcademyCraft.LOGGER.error("TEMPORAL_INPUT_CLIENT_SMOKE_FAILED phase=" + phase, failure);
        client.stop();
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
