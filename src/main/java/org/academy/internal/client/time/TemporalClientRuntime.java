package org.academy.internal.client.time;

import com.mojang.blaze3d.platform.InputConstants;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.input.UiInputContext;
import org.academy.api.common.ability.sovereignty.ControlSovereignty;
import org.academy.api.server.time.TemporalPauseSource;
import org.academy.internal.client.ability.AbilityAttackInput;
import org.academy.internal.client.ability.VectorReflectionClientRuntime;
import org.academy.internal.common.time.TemporalPlayerImmunity;
import org.academy.internal.server.time.TemporalBoundaryProtection;
import org.academy.internal.server.time.TemporalControlProvenance;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Camera;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;
import org.academy.api.server.time.TemporalAccumulator;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/** Client-side wall-clock compensation for server-authorized immunity. */
public final class TemporalClientRuntime {
    private static final long TICK_NANOS = 50_000_000L;
    private static final long FREEZE_GRACE_NANOS = 55_000_000L;
    private static final int MAX_BASE_TICKS_PER_FRAME = 10;
    private static final int MAX_RATE_TICKS_PER_BASE_TICK = 8;
    private static final int MAX_LOCAL_TICKS_PER_FRAME = MAX_BASE_TICKS_PER_FRAME * MAX_RATE_TICKS_PER_BASE_TICK;
    private static final TemporalAccumulator LOCAL_PLAYER_CLOCK = new TemporalAccumulator();
    private static final Map<UUID, TickState> TICK_STATES = new HashMap<>();
    private static final Map<UUID, ScaledTickState> SCALED_TICK_STATES =
            new HashMap<>();
    private static final Set<UUID> SCALED_TICK_STACK = new HashSet<>();
    private static Map<UUID, Integer> immunityMasks = Map.of();
    private static Map<UUID, Float> playerScales = Map.of();
    private static UUID serverSessionId;
    private static long revision = Long.MIN_VALUE;
    private static long serverHeartbeat = Long.MIN_VALUE;
    private static UUID sessionPlayerId;
    private static boolean hadWorld;
    private static @Nullable LocalPlayer clockPlayer;
    private static int localFrameTick;
    private static float localFramePhase = -1.0F;
    private static long frameNanos;
    private static boolean dispatchingLocalTicks;
    private static boolean compensatingLocal;
    private static boolean compensatingRemote;

    private TemporalClientRuntime() {
    }

    public static void applyState(
            UUID newSessionId,
            long newRevision,
            long newServerHeartbeat,
            Map<UUID, Integer> masks,
            Map<UUID, Float> scales
    ) {
        if (newSessionId == null) return;
        if (!newSessionId.equals(serverSessionId)) {
            if (serverSessionId != null) InputSystem.clearTemporalBindingRestrictions();
            serverSessionId = newSessionId;
            revision = Long.MIN_VALUE;
            serverHeartbeat = Long.MIN_VALUE;
            immunityMasks = Map.of();
            playerScales = Map.of();
            TICK_STATES.clear();
            SCALED_TICK_STATES.clear();
            SCALED_TICK_STACK.clear();
            resetLocalClock(null);
        }
        if (newRevision <= revision) return;

        var checkedScales = new HashMap<UUID, Float>();
        for (var entry : scales.entrySet()) {
            var scale = entry.getValue();
            if (scale == null || !Float.isFinite(scale) || scale < 0.0F || scale > 8.0F) {
                continue;
            }
            if (Float.compare(scale, 1.0F) != 0) {
                checkedScales.put(entry.getKey(), scale);
            }
        }
        var nextScales = Map.copyOf(checkedScales);
        SCALED_TICK_STATES.entrySet().removeIf(entry ->
                !nextScales.containsKey(entry.getKey())
                        || Float.compare(
                                entry.getValue().scale,
                                nextScales.get(entry.getKey())
                        ) != 0
        );
        revision = newRevision;
        serverHeartbeat = newServerHeartbeat;
        immunityMasks = Map.copyOf(masks);
        InputSystem.refreshTemporalBindingRestrictions();
        playerScales = nextScales;
        TICK_STATES.keySet().removeIf(entityId -> !immunityMasks.containsKey(entityId));
    }

    public static boolean isImmune(Entity entity) {
        return TemporalPlayerImmunity.isAutomatic(entity)
                || entity != null && immunityMasks.getOrDefault(entity.getUUID(), 0) != 0;
    }

    static boolean isAcademyPauseImmune(Entity entity) {
        return TemporalPlayerImmunity.isAutomatic(entity)
                || (immunityMasks.getOrDefault(entity.getUUID(), 0)
                & (1 << TemporalPauseSource.ACADEMY_PAUSE.ordinal())) != 0;
    }

    public static boolean isExternallyImmune(Entity entity) {
        return TemporalPlayerImmunity.isAutomatic(entity)
                || entity != null && (immunityMasks.getOrDefault(entity.getUUID(), 0)
                        & (1 << TemporalPauseSource.EXTERNAL_COMPATIBILITY.ordinal())) != 0;
    }

    public static @Nullable CallbackInfo protectTickCallback(
            @Nullable CallbackInfo callback, Entity entity) {
        return TemporalBoundaryProtection.protectCallback(
                callback, isExternallyImmune(entity));
    }

    public static @Nullable CallbackInfo protectInputCallback(
            @Nullable CallbackInfo callback) {
        var minecraft = Minecraft.getInstance();
        return TemporalBoundaryProtection.protectCallback(
                callback, minecraft != null && minecraft.gui.screen() == null && isExternallyImmune(minecraft.player),
                UiInputContext::isActive);
    }

    /** Starts before every merged key handler; the matching binding is dispatched at most once. */
    public static InputBoundaryScope beginKeyboardInput(long handle, int action, KeyEvent event) {
        var minecraft = Minecraft.getInstance();
        if (rejectsWindowInput(minecraft, handle)) {
            return InputBoundaryScope.EMPTY;
        }
        AbilityAttackInput.observeInput(minecraft, InputConstants.getKey(event), action);
        var scope = new InputBoundaryScope(InputSystem.beginTimeIndependentInput(
                InputSystem.InputType.KEYBOARD, event.key(), action, event.modifiers(),
                minecraft.player != null && minecraft.gui.screen() == null && minecraft.gui.overlay() == null));
        return scope.route(callback -> InputSystem.handleKey(action, event, callback));
    }

    public static InputBoundaryScope beginMouseInput(long handle, MouseButtonInfo button, int action) {
        var minecraft = Minecraft.getInstance();
        if (rejectsWindowInput(minecraft, handle)) {
            return InputBoundaryScope.EMPTY;
        }
        AbilityAttackInput.observeInput(minecraft, InputConstants.Type.MOUSE.getOrCreate(button.button()), action);
        var scope = new InputBoundaryScope(InputSystem.beginTimeIndependentInput(
                InputSystem.InputType.MOUSE, button.button(), action, button.modifiers(),
                minecraft.player != null && minecraft.gui.screen() == null && minecraft.gui.overlay() == null));
        return scope.route(callback -> InputSystem.handleMouseButton(button.button(), action, button.modifiers(), callback));
    }

    /** Preserves the already computed local input against direct external field writes. */
    private static boolean rejectsWindowInput(@Nullable Minecraft minecraft, long handle) {
        return minecraft == null || handle != minecraft.getWindow().handle() || !minecraft.isWindowActive();
    }

    public static Input guardInputWrite(ClientInput input, Input requested) {
        return shouldProtectInput(input) ? input.keyPresses : requested;
    }

    public static Vec2 guardMoveVectorWrite(ClientInput input, Vec2 requested) {
        return shouldProtectInput(input) ? input.getMoveVector() : requested;
    }

    private static boolean shouldProtectInput(ClientInput input) {
        var minecraft = Minecraft.getInstance();
        return minecraft != null && minecraft.player != null && minecraft.player.input == input
                && isExternallyImmune(minecraft.player) && !UiInputContext.isActive()
                && TemporalControlProvenance.isExternalControl();
    }

    public static float cameraPhase(float phase, Camera camera) {
        var entity = camera.entity();
        if (entity != null && TemporalEntityPresentation.hold(entity)) return 1.0F;
        return entity instanceof LocalPlayer player ? sampleLocalPlayerPhase(player, phase) : phase;
    }

    private static final ThreadLocal<Boolean> WORLD_EXTRACTION = new ThreadLocal<>();

    public static void extractWorldEntities(Runnable extraction) {
        var previous = WORLD_EXTRACTION.get();
        WORLD_EXTRACTION.set(true);
        try {
            extraction.run();
        } finally {
            if (previous == null) WORLD_EXTRACTION.remove();
            else WORLD_EXTRACTION.set(previous);
        }
    }

    public static boolean extractingWorldEntities() {
        return WORLD_EXTRACTION.get() == Boolean.TRUE;
    }

    public static boolean protectsLocalRender(Entity entity) {
        return entity instanceof LocalPlayer player && extractingWorldEntities()
                && Minecraft.getInstance().player == player && protectsView(player);
    }

    public static boolean protectsView(LocalPlayer player) {
        return isExternallyImmune(player) || ControlSovereignty.inputGuard(player);
    }

    public static boolean protectsCamera(Camera camera) {
        var minecraft = Minecraft.getInstance();
        return minecraft != null && minecraft.gameRenderer != null && minecraft.player != null
                && minecraft.gameRenderer.mainCamera() == camera
                && camera.entity == minecraft.player && protectsView(minecraft.player)
                && !VectorReflectionClientRuntime.isReflectionProtected(minecraft.player);
    }

    public static boolean shouldBlockCameraMutation(Camera camera) {
        return protectsCamera(camera) && TemporalControlProvenance.isExternalControl();
    }

    public static boolean guardCameraDetached(Camera camera, boolean requested) {
        return shouldBlockCameraMutation(camera) ? camera.isDetached() : requested;
    }

    public static final class InputBoundaryScope implements AutoCloseable {
        private static final InputBoundaryScope EMPTY = new InputBoundaryScope(null);
        private InputSystem.TemporalDispatchScope dispatch;
        private boolean consumed;

        private InputBoundaryScope(InputSystem.TemporalDispatchScope dispatch) {
            this.dispatch = dispatch;
        }

        private InputBoundaryScope route(Consumer<CallbackInfo> routeInput) {
            var callback = new CallbackInfo("academyInput", true);
            try {
                routeInput.accept(callback);
                consumed = callback.isCancelled();
                return this;
            } catch (RuntimeException | Error failure) {
                abort();
                throw failure;
            }
        }

        public boolean consumed() {
            return consumed;
        }

        public void abort() {
            var active = dispatch;
            dispatch = null;
            if (active != null) active.abort();
        }

        @Override public void close() {
            var active = dispatch;
            dispatch = null;
            if (active != null) active.close();
        }
    }

    public static boolean isLocalExternallyImmune() {
        var minecraft = Minecraft.getInstance();
        return minecraft != null && isExternallyImmune(minecraft.player);
    }

    public static boolean isRemoteCompensationActive() {
        return compensatingRemote;
    }

    public static double effectivePlayerScale(UUID playerId) {
        return playerId == null ? 1.0D : playerScales.getOrDefault(playerId, 1.0F);
    }

    private static double effectiveScale(Player player) {
        return TemporalPlayerImmunity.isAutomatic(player) ? 1.0D : effectivePlayerScale(player.getUUID());
    }

    public static boolean worldInputFrozen(Minecraft minecraft) {
        return minecraft.level != null && isPlayerSimulationPaused(minecraft.player);
    }

    public static boolean isPlayerSimulationPaused(@Nullable Player player) {
        return player != null && effectiveScale(player) == 0.0D;
    }

    public static boolean usesLocalPlayerClock(@Nullable LocalPlayer player) {
        if (player == null || player.isRemoved()) return false;
        var scale = effectiveScale(player);
        return scale == 0.0D || scale != 1.0D && !player.isPassenger();
    }

    public static float sampleLocalPlayerPhase(LocalPlayer player, float vanillaPhase) {
        if (isPlayerSimulationPaused(player)) return 1.0F;
        if (clockPlayer == player && localFrameTick == player.tickCount && localFramePhase >= 0.0F) {
            return localFramePhase;
        }
        return sampleCompensatedPhase(player, vanillaPhase);
    }

    static float sampleRemotePlayerPhase(Player player, float vanillaPhase) {
        var scale = effectiveScale(player);
        if (scale == 0.0D) return 1.0F;
        if (scale < 1.0D && !player.isPassenger()) {
            var state = SCALED_TICK_STATES.get(player.getUUID());
            double credit = state != null && state.scale == scale ? state.accumulator.credit() : 0.0D;
            return (float) Math.clamp(credit + vanillaPhase * scale, 0.0D, 1.0D);
        }
        return sampleCompensatedPhase(player, vanillaPhase);
    }

    private static float sampleCompensatedPhase(Player player, float vanillaPhase) {
        if (!isImmune(player) || effectiveScale(player) != 1.0D) return vanillaPhase;
        var state = TICK_STATES.get(player.getUUID());
        if (state != null && state.lastCompensationNanos != Long.MIN_VALUE
                && state.lastProgressNanos == state.lastCompensationNanos) {
            return Math.clamp((float) (frameNanos - state.lastProgressNanos) / TICK_NANOS, 0.0F, 1.0F);
        }
        return vanillaPhase;
    }

    /** Dispatches a client player using only a server-authorized scale snapshot. */
    public static boolean dispatchPlayerTicks(ClientLevel level, Player player) {
        if (level == null || player == null || player.isRemoved()
                || compensatingRemote) {
            return false;
        }
        if (player instanceof LocalPlayer localPlayer) {
            return usesLocalPlayerClock(localPlayer) && !dispatchingLocalTicks;
        }
        var playerId = player.getUUID();
        if (SCALED_TICK_STACK.contains(playerId)) return false;

        var scale = effectiveScale(player);
        var logicalTicks = logicalTicks(playerId, scale);
        if (logicalTicks == 1) return false;
        if (logicalTicks == 0) return true;

        SCALED_TICK_STACK.add(playerId);
        try {
            for (var index = 0; index < logicalTicks && !player.isRemoved(); index++) {
                level.tickNonPassenger(player);
            }
        } finally {
            SCALED_TICK_STACK.remove(playerId);
        }
        return true;
    }

    public static void beforeVanillaTick(Minecraft minecraft) {
        observeProgress(minecraft, System.nanoTime());
    }

    public static void afterVanillaTick(Minecraft minecraft) {
        InputSystem.refreshTemporalBindingRestrictions();
        observeProgress(minecraft, System.nanoTime());
    }

    /** Advance the player's simulation and its presentation together before the frame is sampled. */
    public static void beforeFrame(Minecraft minecraft) {
        var player = minecraft.player;
        var level = minecraft.level;
        if (player == null || level == null) {
            if (hadWorld) reset();
            return;
        }
        hadWorld = true;
        if (!player.getUUID().equals(sessionPlayerId)) {
            sessionPlayerId = player.getUUID();
            TICK_STATES.clear();
        }
        if (clockPlayer != player) resetLocalClock(player);

        var now = System.nanoTime();
        observeProgress(minecraft, now);
        if (minecraft.isPaused()) return;
        frameNanos = now;

        var tracker = TemporalClientClocks.simulationTracker(minecraft.getDeltaTracker());
        var elapsed = Math.clamp(tracker.getGameTimeDeltaTicks(), 0.0F, MAX_BASE_TICKS_PER_FRAME);
        var scale = effectiveScale(player);
        if (usesLocalPlayerClock(player)) {
            if (scale > 0.0D && level.isTickingEntity(player) && !level.tickRateManager().isEntityFrozen(player)) {
                // Spread fast ticks across render frames so the previous pose is one logical tick old.
                var ticks = LOCAL_PLAYER_CLOCK.advance(elapsed * scale, MAX_LOCAL_TICKS_PER_FRAME);
                dispatchingLocalTicks = true;
                try {
                    for (var i = 0; i < ticks && !player.isRemoved() && !player.isPassenger(); i++) {
                        tickLocalPlayer(minecraft, level, player);
                    }
                } finally {
                    dispatchingLocalTicks = false;
                }
            }
            var phase = scale == 0.0D ? 1.0F : (float) LOCAL_PLAYER_CLOCK.credit();
            localFramePhase = localFrameTick == player.tickCount ? Math.max(localFramePhase, phase) : phase;
        } else {
            if (isImmune(player) && scale == 1.0D) {
                compensateLocal(minecraft, level, player, now);
            }
            // Finish interpolating the current pose until a normal tick supplies new endpoints.
            localFramePhase = localFramePhase >= 0.0F && localFrameTick == player.tickCount
                    ? Math.min(1.0F, localFramePhase + elapsed) : -1.0F;
            var phase = localFramePhase >= 0.0F ? localFramePhase : tracker.getGameTimeDeltaPartialTick(true);
            LOCAL_PLAYER_CLOCK.reset();
            LOCAL_PLAYER_CLOCK.advance(Math.min(phase, Math.nextDown(1.0F)), 1);
        }
        localFrameTick = player.tickCount;
        compensateRemote(minecraft, player, now);
    }

    private static void resetLocalClock(@Nullable LocalPlayer player) {
        clockPlayer = player;
        LOCAL_PLAYER_CLOCK.reset();
        localFramePhase = -1.0F;
    }

    private static void tickLocalPlayer(Minecraft minecraft, ClientLevel level, LocalPlayer player) {
        var renderer = minecraft.gameRenderer;
        if (renderer.mainCamera().entity() == player) renderer.mainCamera().tick();
        renderer.itemInHandRenderer.tick();
        level.guardEntityTick(level::tickNonPassenger, player);
    }

    public static void reset() {
        TemporalReplayClient.clear();
        InputSystem.clearTemporalBindingRestrictions();
        immunityMasks = Map.of();
        playerScales = Map.of();
        serverSessionId = null;
        revision = Long.MIN_VALUE;
        serverHeartbeat = Long.MIN_VALUE;
        sessionPlayerId = null;
        hadWorld = false;
        TICK_STATES.clear();
        SCALED_TICK_STATES.clear();
        SCALED_TICK_STACK.clear();
        resetLocalClock(null);
        frameNanos = 0;
        dispatchingLocalTicks = false;
        compensatingLocal = false;
        compensatingRemote = false;
    }

    private static int logicalTicks(UUID playerId, double scale) {
        if (scale == 1.0D) {
            SCALED_TICK_STATES.remove(playerId);
            return 1;
        }
        var state = SCALED_TICK_STATES.computeIfAbsent(
                playerId,
                ignored -> new ScaledTickState((float) scale)
        );
        if (Float.compare(state.scale, (float) scale) != 0) {
            state = new ScaledTickState((float) scale);
            SCALED_TICK_STATES.put(playerId, state);
        }
        return state.accumulator.advance(scale, MAX_RATE_TICKS_PER_BASE_TICK);
    }

    private static void compensateLocal(
            Minecraft minecraft,
            ClientLevel level,
            LocalPlayer player,
            long now
    ) {
        if (player.isRemoved() || player.isPassenger() || !level.isTickingEntity(player)
                || compensatingLocal) {
            return;
        }
        var state = TICK_STATES.computeIfAbsent(
                player.getUUID(),
                ignored -> TickState.start(player.tickCount, now)
        );
        if (state.isWithinGracePeriod(now) || state.isCompensationCoolingDown(now)) return;

        state.lastCompensationNanos = now;
        compensatingLocal = true;
        try {
            tickConnection(minecraft);
            if (minecraft.gameMode != null) minecraft.gameMode.tick();
            tickLocalPlayer(minecraft, level, player);
            state.observe(player.tickCount, now);
        } finally {
            compensatingLocal = false;
        }
    }

    private static void compensateRemote(
            Minecraft minecraft,
            LocalPlayer localPlayer,
            long now
    ) {
        if (compensatingRemote || minecraft.level == null) return;
        var seen = new HashSet<UUID>();
        var connectionTicked = false;
        for (Player player : minecraft.level.players()) {
            if (player == localPlayer || !isImmune(player) || effectiveScale(player) != 1.0D) continue;
            seen.add(player.getUUID());
            if (player.isRemoved() || player.isPassenger()) continue;
            var state = TICK_STATES.computeIfAbsent(
                    player.getUUID(),
                    ignored -> TickState.start(player.tickCount, now)
            );
            if (state.isWithinGracePeriod(now) || state.isCompensationCoolingDown(now)) continue;

            state.lastCompensationNanos = now;
            if (!connectionTicked) {
                tickConnection(minecraft);
                connectionTicked = true;
            }
            try {
                compensatingRemote = true;
                minecraft.level.tickNonPassenger(player);
                state.observe(player.tickCount, now);
            } catch (Throwable ignored) {
                // Remote compensation is visual/predictive and may safely retry.
            } finally {
                compensatingRemote = false;
            }
        }
        TICK_STATES.keySet().removeIf(entityId ->
                !entityId.equals(localPlayer.getUUID())
                        && !seen.contains(entityId)
        );
    }

    private static void tickConnection(Minecraft minecraft) {
        try {
            var connection = minecraft.getConnection();
            if (connection != null) connection.tick();
        } catch (Throwable ignored) {
        }
    }

    private static void observeProgress(Minecraft minecraft, long now) {
        if (minecraft == null || minecraft.level == null) return;
        for (Player player : minecraft.level.players()) {
            if (!isImmune(player) || effectiveScale(player) != 1.0D) continue;
            TICK_STATES.computeIfAbsent(
                    player.getUUID(),
                    ignored -> TickState.start(player.tickCount, now)
            ).observe(player.tickCount, now);
        }
    }

    private static final class TickState {
        private int lastTickCount;
        private long lastProgressNanos;
        private long lastCompensationNanos = Long.MIN_VALUE;

        private TickState(int lastTickCount, long lastProgressNanos) {
            this.lastTickCount = lastTickCount;
            this.lastProgressNanos = lastProgressNanos;
        }

        private static TickState start(int tickCount, long now) {
            return new TickState(tickCount, now);
        }

        private void observe(int tickCount, long now) {
            if (tickCount == lastTickCount) return;
            lastTickCount = tickCount;
            lastProgressNanos = now;
        }

        private boolean isWithinGracePeriod(long now) {
            return now - lastProgressNanos < FREEZE_GRACE_NANOS;
        }

        private boolean isCompensationCoolingDown(long now) {
            return lastCompensationNanos != Long.MIN_VALUE
                    && now - lastCompensationNanos < TICK_NANOS;
        }
    }

    private static final class ScaledTickState {
        private final TemporalAccumulator accumulator = new TemporalAccumulator();
        private final float scale;

        private ScaledTickState(float scale) {
            this.scale = scale;
        }
    }
}
