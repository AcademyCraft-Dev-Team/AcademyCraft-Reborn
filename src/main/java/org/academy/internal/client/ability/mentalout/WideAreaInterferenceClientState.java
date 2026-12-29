package org.academy.internal.client.ability.mentalout;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.api.client.render.Render;
import org.academy.api.client.renderer.LineBoxRenderer;
import org.academy.api.client.vanilla.ResizeDisplayEvent;
import org.academy.api.common.entitycontrol.BlockWorkRegion;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class WideAreaInterferenceClientState {
    public static final int MAX_TARGET_VIEWS = 9;
    public static final int WHITE_OUTLINE = 0xFFFFFFFF;
    public static final int CONTROLLED_OUTLINE = 0xFFFF7A18;
    public static final int SELECTED_OUTLINE = 0xFF35D45A;
    private static float godPitch = 62.0f;
    private static final int MAX_HIDDEN_BLOCKS = 32_768;
    private static final LinkedHashMap<UUID, ViewFrame> VIEW_FRAMES = new LinkedHashMap<>();
    private static final Map<UUID, CameraSmoothingBridge.CameraSmoothingState> CAMERA_SMOOTHING_STATES = new HashMap<>();
    private static final Set<Long> HIDDEN_BLOCKS = ConcurrentHashMap.newKeySet();
    private static final Set<UUID> SELECTED_TARGETS = new HashSet<>();
    private static final Matrix4f FRAME_VIEW = new Matrix4f();
    private static final Matrix4f FRAME_PROJECTION = new Matrix4f();
    private static final Matrix4f FRAME_INVERSE_VIEW = new Matrix4f();
    private static final Matrix4f FRAME_INVERSE_PROJECTION = new Matrix4f();
    private static Mode mode = Mode.NONE;
    private static @Nullable Entity originalCamera;
    private static @Nullable CameraType originalCameraType;
    private static @Nullable UUID captureTargetUuid;
    private static int captureTargetEntityId = -1;
    private static int captureIndex;
    private static CapturePass capturePass = CapturePass.NONE;
    private static @Nullable TextureTarget playerFrameDisplay;
    private static @Nullable TextureTarget playerFrameCapture;
    private static boolean playerFrameCaptured;
    private static boolean playerFramePending;
    private static Vec3 godFocus = Vec3.ZERO;
    private static float godYaw = 45.0f;
    private static double godDistance = 24.0;
    private static double godTargetDistance = 24.0;
    private static double viewportNdcX, viewportNdcY, orbitRight, orbitUp;
    private static long lastFrameNanos;
    private static volatile @Nullable Bounds cutaway;
    private static Vec3 frameCameraPosition = Vec3.ZERO;
    private static boolean frameCameraValid;
    private static boolean originalHudHidden;
    private static boolean hudVisibilityCaptured;
    private static final Set<Bounds> HIDDEN_REGIONS = new HashSet<>();
    private static @Nullable Bounds workPreviewBounds;

    private WideAreaInterferenceClientState() {
    }

    public static void open() {
        if (mode != Mode.NONE) return;
        var minecraft = Minecraft.getInstance();
        CAMERA_SMOOTHING_STATES.clear();
        originalCamera = minecraft.getCameraEntity();
        originalCameraType = minecraft.options.getCameraType();
        var player = minecraft.player;
        if (player != null) {
            godFocus = player.position().add(0.0, 1.0, 0.0);
            godYaw = player.getYRot();
        }
        godDistance = godTargetDistance = 24.0;
        godPitch = 62.0f;
        lastFrameNanos = System.nanoTime();
        originalHudHidden = minecraft.gui.hud.isHidden();
        hudVisibilityCaptured = true;
        ensureHudHidden(minecraft);
        mode = Mode.RTS;
        applyRtsCamera(minecraft);
    }

    public static void setViewedTargets(Collection<MentaloutRosterClientState.Entry> entries) {
        var retained = new LinkedHashSet<UUID>();
        for (var entry : entries) {
            if (retained.size() >= MAX_TARGET_VIEWS) break;
            retained.add(entry.targetUuid());
            var existing = VIEW_FRAMES.get(entry.targetUuid());
            if (existing == null) {
                VIEW_FRAMES.put(entry.targetUuid(), new ViewFrame(entry.entityId()));
            } else {
                existing.entityId = entry.entityId();
            }
        }
        for (var id : List.copyOf(VIEW_FRAMES.keySet())) {
            if (!retained.contains(id)) {
                var removed = VIEW_FRAMES.remove(id);
                if (removed != null) removed.close();
            }
        }
        if (VIEW_FRAMES.isEmpty() && mode == Mode.TARGETS) showRts();
        captureIndex = Math.clamp(VIEW_FRAMES.size() - 1, 0, captureIndex);
        if (mode == Mode.TARGETS && captureTargetUuid != null
                && !retained.contains(captureTargetUuid)) {
            schedulePlayerCapture(Minecraft.getInstance());
        }
    }

    public static boolean showTargetViews() {
        if (VIEW_FRAMES.isEmpty()) return false;
        setCutaway(null);
        mode = Mode.TARGETS;
        captureIndex = 0;
        schedulePlayerCapture(Minecraft.getInstance());
        return true;
    }

    public static void showRts() {
        var minecraft = Minecraft.getInstance();
        if (mode == Mode.NONE) open();
        mode = Mode.RTS;
        lastFrameNanos = System.nanoTime();
        captureTargetUuid = null;
        captureTargetEntityId = -1;
        capturePass = CapturePass.NONE;
        applyRtsCamera(minecraft);
    }

    public static void tick() {
        var minecraft = Minecraft.getInstance();
        if (mode == Mode.NONE || minecraft.player == null || minecraft.level == null) return;
        ensureHudHidden(minecraft);
        if (mode == Mode.RTS) {
            applyRtsCamera(minecraft);
            return;
        }
        if (VIEW_FRAMES.isEmpty()) {
            showRts();
            return;
        }
        if (capturePass == CapturePass.NONE) schedulePlayerCapture(minecraft);
    }

    public static void advanceFrame() {
        if (!(Minecraft.getInstance().gui.screen() instanceof WideAreaInterferenceScreen screen)) return;
        long now = System.nanoTime();
        double seconds = Math.clamp((now - lastFrameNanos) / 1.0e9, 0, 0.08);
        lastFrameNanos = now;
        screen.updateCamera(seconds);
        godDistance = RtsOrbitGeometry.approach(godDistance, godTargetDistance, seconds);
    }

    static void move(double forward, double right, double turn, double zoom, double seconds) {
        godYaw = (float) ((godYaw + turn * seconds * 125) % 360);
        godFocus = godFocus.add(RtsOrbitGeometry.pan(godYaw, forward, right, godDistance, seconds));
        if (zoom != 0) zoom(zoom * seconds * 12);
    }

    public static void close() {
        if (mode == Mode.NONE) return;
        clearHiddenBlocks();
        for (var frame : VIEW_FRAMES.values()) frame.close();
        VIEW_FRAMES.clear();
        destroyPlayerFrames();
        playerFrameCaptured = false;
        playerFramePending = false;
        SELECTED_TARGETS.clear();
        workPreviewBounds = null;
        var minecraft = Minecraft.getInstance();
        var fallback = minecraft.player;
        var restored = originalCamera != null && !originalCamera.isRemoved() ? originalCamera : fallback;
        if (originalCameraType != null) minecraft.options.setCameraType(originalCameraType);
        if (restored != null) switchCameraEntity(minecraft, restored);
        CAMERA_SMOOTHING_STATES.clear();
        mode = Mode.NONE;
        originalCamera = null;
        originalCameraType = null;
        captureTargetUuid = null;
        captureTargetEntityId = -1;
        capturePass = CapturePass.NONE;
        frameCameraValid = false;
        if (hudVisibilityCaptured && minecraft.gui.hud.isHidden() != originalHudHidden) {
            minecraft.gui.hud.toggle();
        }
        hudVisibilityCaptured = false;
    }

    public static boolean isRtsView() {
        return mode == Mode.RTS;
    }

    public static boolean isTargetView() {
        return mode == Mode.TARGETS;
    }

    public static boolean hasTargetViews() {
        return !VIEW_FRAMES.isEmpty();
    }

    public static List<UUID> viewedTargets() {
        return List.copyOf(VIEW_FRAMES.keySet());
    }

    public static @Nullable GpuTextureView targetFrame(UUID targetUuid) {
        var frame = VIEW_FRAMES.get(targetUuid);
        return frame == null || !frame.captured || frame.target == null
                ? null : frame.target.getColorTextureView();
    }

    public static @Nullable GpuTextureView playerFrame() {
        return !playerFrameCaptured || playerFrameDisplay == null
                ? null : playerFrameDisplay.getColorTextureView();
    }

    public static boolean hasCameraOverride() {
        return mode == Mode.RTS;
    }

    public static boolean shouldOutline(@Nullable Entity entity) {
        return mode == Mode.RTS && entity != null && entity.isAlive() && !entity.isRemoved()
                && Minecraft.getInstance().player != entity;
    }

    public static int outlineColor(Entity entity) {
        if (SELECTED_TARGETS.contains(entity.getUUID())) return SELECTED_OUTLINE;
        return MentaloutRosterClientState.isControlledTarget(entity.getUUID())
                ? CONTROLLED_OUTLINE : WHITE_OUTLINE;
    }

    public static void setSelectedTargets(@Nullable Collection<UUID> targetIds) {
        if (SELECTED_TARGETS.equals(targetIds)) return;
        SELECTED_TARGETS.clear();
        if (targetIds != null) SELECTED_TARGETS.addAll(targetIds);
    }

    public static void setWorkRegionPreview(
            @Nullable BlockPos first,
            @Nullable BlockPos second,
            int height,
            int verticalOffset
    ) {
        if (first == null || second == null) {
            workPreviewBounds = null;
            return;
        }
        var topY = Math.min(first.getY(), second.getY()) + verticalOffset;
        var clampedHeight = Math.clamp(height, 1, BlockWorkRegion.MAX_AXIS_LENGTH);
        workPreviewBounds = new Bounds(
                new BlockPos(
                        Math.min(first.getX(), second.getX()),
                        topY - clampedHeight + 1,
                        Math.min(first.getZ(), second.getZ())),
                new BlockPos(
                        Math.max(first.getX(), second.getX()),
                        topY,
                        Math.max(first.getZ(), second.getZ()))
        );
    }

    public static void clearWorkRegionPreview() {
        workPreviewBounds = null;
    }

    public static Vec3 cameraPosition() {
        return RtsOrbitGeometry.cameraPosition(godFocus, godDistance, godPitch, godYaw, orbitRight, orbitUp);
    }

    public static float cameraYaw() {
        return godYaw;
    }

    public static float cameraPitch() {
        return godPitch;
    }

    public static void pan(double forwardAmount, double rightAmount) {
        if (mode != Mode.RTS) return;
        var yaw = Math.toRadians(godYaw);
        var forward = new Vec3(-Math.sin(yaw), 0.0, Math.cos(yaw));
        var right = new Vec3(-Math.cos(yaw), 0.0, -Math.sin(yaw));
        godFocus = godFocus.add(forward.scale(forwardAmount)).add(right.scale(rightAmount));
    }

    public static void captureRenderCamera(
            @Nullable Vec3 position,
            @Nullable Matrix4fc viewRotation,
            @Nullable Matrix4fc projection
    ) {
        if (mode != Mode.RTS || position == null || viewRotation == null || projection == null) return;
        frameCameraPosition = position;
        FRAME_VIEW.set(viewRotation);
        FRAME_PROJECTION.set(projection);
        FRAME_INVERSE_VIEW.set(viewRotation).invert();
        FRAME_INVERSE_PROJECTION.set(projection).invert();
        frameCameraValid = true;
        updateOrbitOffsets();
    }

    public static @Nullable ScreenProjection projectWorld(
            @Nullable Vec3 point,
            double screenWidth,
            double screenHeight
    ) {
        if (!frameCameraValid || point == null || screenWidth <= 0.0 || screenHeight <= 0.0) return null;
        var clip = new Vector4f(
                (float) (point.x - frameCameraPosition.x),
                (float) (point.y - frameCameraPosition.y),
                (float) (point.z - frameCameraPosition.z),
                1.0f
        ).mul(FRAME_VIEW).mul(FRAME_PROJECTION);
        if (!Float.isFinite(clip.x) || !Float.isFinite(clip.y)
                || !Float.isFinite(clip.w) || clip.w <= 1.0e-5f) return null;
        var inverseW = 1.0 / clip.w;
        return new ScreenProjection(
                (clip.x * inverseW + 1.0) * screenWidth * 0.5,
                (1.0 - clip.y * inverseW) * screenHeight * 0.5,
                clip.w
        );
    }

    public static @Nullable Vec3 rayDirection(
            double mouseX,
            double mouseY,
            double screenWidth,
            double screenHeight
    ) {
        if (!frameCameraValid || screenWidth <= 0.0 || screenHeight <= 0.0) return null;
        var ndcX = (float) (mouseX * 2.0 / screenWidth - 1.0);
        var ndcY = (float) (1.0 - mouseY * 2.0 / screenHeight);
        var viewPoint = new Vector4f(ndcX, ndcY, 1.0f, 1.0f).mul(FRAME_INVERSE_PROJECTION);
        if (!Float.isFinite(viewPoint.w) || Math.abs(viewPoint.w) <= 1.0e-5f) return null;
        viewPoint.div(viewPoint.w);
        var worldDirection = new Vector4f(viewPoint.x, viewPoint.y, viewPoint.z, 0.0f)
                .mul(FRAME_INVERSE_VIEW);
        var direction = new Vec3(worldDirection.x, worldDirection.y, worldDirection.z);
        return direction.lengthSqr() <= 1.0e-10 ? null : direction.normalize();
    }

    private static void ensureHudHidden(Minecraft minecraft) {
        if (!minecraft.gui.hud.isHidden()) minecraft.gui.hud.toggle();
    }

    public static void panFromMouse(double deltaX, double deltaY) {
        if (mode != Mode.RTS) return;
        var scale = Math.max(0.025, godDistance / 900.0);
        pan(deltaY * scale, -deltaX * scale);
    }

    public static void setViewportCenter(double x, double y, double width, double height) {
        if (width <= 0 || height <= 0) return;
        viewportNdcX = x * 2 / width - 1;
        viewportNdcY = 1 - y * 2 / height;
        if (frameCameraValid) updateOrbitOffsets();
        else {
            var tangent = Math.tan(Math.toRadians(Minecraft.getInstance().options.fov().get()) / 2);
            orbitRight = viewportNdcX * tangent * width / height;
            orbitUp = viewportNdcY * tangent;
        }
    }

    private static void updateOrbitOffsets() {
        var point = new Vector4f((float) viewportNdcX, (float) viewportNdcY, 1, 1).mul(FRAME_INVERSE_PROJECTION);
        if (Float.isFinite(point.z) && Math.abs(point.z) > 1.0e-6) {
            orbitRight = point.x / -point.z;
            orbitUp = point.y / -point.z;
        }
    }

    public static void zoom(double amount) {
        if (mode == Mode.RTS) godTargetDistance = RtsOrbitGeometry.zoom(godTargetDistance, amount);
    }

    public static void orbit(double horizontal, double vertical) {
        if (mode != Mode.RTS) return;
        godYaw += (float) horizontal * 0.20f;
        godPitch = Math.clamp(godPitch + (float) vertical * 0.18f, -89.0f, 89.0f);
    }

    public static void elevate(double amount) {
        if (mode == Mode.RTS) godFocus = godFocus.add(0, amount, 0);
    }

    public static void focus(@Nullable Vec3 position) {
        if (mode != Mode.RTS || position == null) return;
        godFocus = position;
        setCutaway(null);
    }

    static void focusTarget(Entity target) {
        if (mode != Mode.RTS) return;
        godFocus = target.getBoundingBox().getCenter();
        godTargetDistance = Math.clamp(godDistance, 5, 14);
        var eye = RtsOrbitGeometry.cameraPosition(godFocus, godTargetDistance, godPitch, godYaw, orbitRight, orbitUp);
        var hit = target.level().clip(new ClipContext(eye, godFocus,
                ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, target));
        if (hit.getType() == HitResult.Type.MISS) {
            setCutaway(null);
            return;
        }
        godPitch = Math.max(godPitch, 55);
        var feet = target.blockPosition();
        setCutaway(new Bounds(feet.offset(-12, 0, -12), feet.offset(12, 18, 12)));
    }

    private static void setCutaway(@Nullable Bounds next) {
        var previous = cutaway;
        if (Objects.equals(previous, next)) return;
        cutaway = next;
        rebuild(previous);
        rebuild(next);
    }

    public static double pickDistance() {
        return godDistance + Math.max(128, Minecraft.getInstance().options.renderDistance().get() * 32.0);
    }

    public static Vec3 focusPosition() {
        return godFocus;
    }

    public static void setSelectionPreview(@Nullable AABB box) {
        workPreviewBounds = box == null ? null : new Bounds(
                BlockPos.containing(box.minX, box.minY, box.minZ),
                BlockPos.containing(box.maxX - 1, box.maxY - 1, box.maxZ - 1));
    }

    public static void hideRegion(@Nullable BlockPos first, @Nullable BlockPos second) {
        if (first == null || second == null) return;
        var min = new BlockPos(
                Math.min(first.getX(), second.getX()),
                Math.min(first.getY(), second.getY()),
                Math.min(first.getZ(), second.getZ()));
        var max = new BlockPos(
                Math.max(first.getX(), second.getX()),
                Math.max(first.getY(), second.getY()),
                Math.max(first.getZ(), second.getZ()));
        var region = new Bounds(min, max);
        if (HIDDEN_REGIONS.contains(region)) return;
        // Keep rebuilds local even when the user hides two distant structures.
        if (HIDDEN_REGIONS.size() >= 64 || HIDDEN_BLOCKS.size() >= MAX_HIDDEN_BLOCKS) clearHiddenBlocks();
        HIDDEN_REGIONS.add(region);
        var count = 0;
        for (var pos : BlockPos.betweenClosed(min, max)) {
            if (count++ >= MAX_HIDDEN_BLOCKS) break;
            HIDDEN_BLOCKS.add(pos.asLong());
        }
        rebuild(region);
    }

    public static void clearHiddenBlocks() {
        setCutaway(null);
        if (HIDDEN_BLOCKS.isEmpty()) return;
        HIDDEN_BLOCKS.clear();
        HIDDEN_REGIONS.forEach(WideAreaInterferenceClientState::rebuild);
        HIDDEN_REGIONS.clear();
    }

    public static boolean isBlockHidden(@Nullable BlockPos pos) {
        var bounds = cutaway;
        return pos != null && (bounds != null && bounds.contains(pos)
                || !HIDDEN_BLOCKS.isEmpty() && HIDDEN_BLOCKS.contains(pos.asLong()));
    }

    private static boolean scheduleTargetCapture(Minecraft minecraft) {
        if (minecraft.level == null || VIEW_FRAMES.isEmpty()) return false;
        var entries = List.copyOf(VIEW_FRAMES.entrySet());
        if (captureIndex >= entries.size()) captureIndex = 0;
        for (var attempt = 0; attempt < entries.size(); attempt++) {
            var selected = entries.get(captureIndex);
            captureIndex = (captureIndex + 1) % entries.size();
            var entity = minecraft.level.getEntity(selected.getValue().entityId);
            if (entity == null || entity.isRemoved() || !selected.getKey().equals(entity.getUUID())) {
                selected.getValue().invalid = true;
                continue;
            }
            selected.getValue().invalid = false;
            captureTargetUuid = selected.getKey();
            captureTargetEntityId = entity.getId();
            capturePass = CapturePass.TARGET;
            minecraft.options.setCameraType(CameraType.FIRST_PERSON);
            switchCameraEntity(minecraft, entity);
            return true;
        }
        schedulePlayerCapture(minecraft);
        return false;
    }

    private static void schedulePlayerCapture(Minecraft minecraft) {
        capturePass = CapturePass.PLAYER;
        captureTargetUuid = null;
        captureTargetEntityId = -1;
        minecraft.options.setCameraType(CameraType.FIRST_PERSON);
        if (minecraft.player != null) switchCameraEntity(minecraft, minecraft.player);
    }

    private static void applyRtsCamera(Minecraft minecraft) {
        if (minecraft.player == null) return;
        minecraft.options.setCameraType(CameraType.FIRST_PERSON);
        if (minecraft.getCameraEntity() != minecraft.player) switchCameraEntity(minecraft, minecraft.player);
    }

    private static void switchCameraEntity(Minecraft minecraft, Entity entity) {
        var camera = minecraft.gameRenderer.mainCamera();
        if (!(camera instanceof CameraSmoothingBridge bridge)) {
            minecraft.setCameraEntity(entity);
            return;
        }

        var current = camera.entity();
        if (current != null) {
            CAMERA_SMOOTHING_STATES.put(current.getUUID(), bridge.academy$captureSmoothingState());
        }
        minecraft.setCameraEntity(entity);
        var state = CAMERA_SMOOTHING_STATES.computeIfAbsent(
                entity.getUUID(),
                ignored -> initialCameraState(minecraft, entity)
        );
        bridge.academy$restoreSmoothingState(state);
    }

    private static CameraSmoothingBridge.CameraSmoothingState initialCameraState(
            Minecraft minecraft,
            Entity entity
    ) {
        var eyeHeight = entity.getEyeHeight();
        var fovModifier = 1.0f;
        if (entity instanceof AbstractClientPlayer player) {
            fovModifier = player.getFieldOfViewModifier(
                    minecraft.options.getCameraType().isFirstPerson(),
                    minecraft.options.fovEffectScale().get().floatValue()
            );
        }
        return new CameraSmoothingBridge.CameraSmoothingState(
                eyeHeight,
                eyeHeight,
                fovModifier,
                fovModifier
        );
    }

    private static void captureCurrentFrame() {
        if (mode != Mode.TARGETS || capturePass == CapturePass.NONE) return;
        publishPendingPlayerFrame();
        var minecraft = Minecraft.getInstance();
        var main = minecraft.gameRenderer.mainRenderTarget();
        var source = main.getColorTexture();
        if (source == null) {
            schedulePlayerCapture(minecraft);
            return;
        }
        if (capturePass == CapturePass.PLAYER) {
            if (minecraft.player != null && minecraft.getCameraEntity() == minecraft.player) {
                ensurePlayerFrameSize(main.width, main.height);
                var destination = playerFrameCapture == null ? null : playerFrameCapture.getColorTexture();
                if (destination != null) {
                    copyFrame(source, destination, main.width, main.height);
                    playerFramePending = true;
                }
            }
            if (!scheduleTargetCapture(minecraft)) schedulePlayerCapture(minecraft);
            return;
        }

        var frame = captureTargetUuid == null ? null : VIEW_FRAMES.get(captureTargetUuid);
        if (frame != null && !frame.invalid && minecraft.getCameraEntity() != null
                && minecraft.getCameraEntity().getId() == captureTargetEntityId) {
            frame.ensureSize(main.width, main.height);
            var destination = frame.target == null ? null : frame.target.getColorTexture();
            if (destination != null) {
                copyFrame(source, destination, main.width, main.height);
                frame.captured = true;
            }
        }
        schedulePlayerCapture(minecraft);
    }

    private static void ensurePlayerFrameSize(int width, int height) {
        if (playerFrameDisplay == null || playerFrameCapture == null) {
            destroyPlayerFrames();
            playerFrameDisplay = new TextureTarget(
                    "WideAreaInterference player background display",
                    width, height, false, GpuFormat.RGBA8_UNORM);
            playerFrameCapture = new TextureTarget(
                    "WideAreaInterference player background capture",
                    width, height, false, GpuFormat.RGBA8_UNORM);
            playerFrameCaptured = false;
            playerFramePending = false;
        } else if (playerFrameDisplay.width != width || playerFrameDisplay.height != height
                || playerFrameCapture.width != width || playerFrameCapture.height != height) {
            playerFrameDisplay.resize(width, height);
            playerFrameCapture.resize(width, height);
            playerFrameCaptured = false;
            playerFramePending = false;
        }
    }

    private static void publishPendingPlayerFrame() {
        if (!playerFramePending || playerFrameDisplay == null || playerFrameCapture == null) return;
        var previousDisplay = playerFrameDisplay;
        playerFrameDisplay = playerFrameCapture;
        playerFrameCapture = previousDisplay;
        playerFramePending = false;
        playerFrameCaptured = true;
    }

    private static void destroyPlayerFrames() {
        if (playerFrameDisplay != null) playerFrameDisplay.destroyBuffers();
        if (playerFrameCapture != null && playerFrameCapture != playerFrameDisplay) {
            playerFrameCapture.destroyBuffers();
        }
        playerFrameDisplay = null;
        playerFrameCapture = null;
    }

    private static void copyFrame(
            GpuTexture source,
            GpuTexture destination,
            int width,
            int height
    ) {
        RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(
                source, destination, 0, 0, 0, 0, 0, width, height);
    }

    private static void rebuild(@Nullable Bounds bounds) {
        var level = Minecraft.getInstance().level;
        if (level == null || bounds == null) return;
        level.setSectionRangeDirty(
                SectionPos.blockToSectionCoord(bounds.minimum.getX() - 1),
                SectionPos.blockToSectionCoord(bounds.minimum.getY() - 1),
                SectionPos.blockToSectionCoord(bounds.minimum.getZ() - 1),
                SectionPos.blockToSectionCoord(bounds.maximum.getX() + 1),
                SectionPos.blockToSectionCoord(bounds.maximum.getY() + 1),
                SectionPos.blockToSectionCoord(bounds.maximum.getZ() + 1));
    }

    @EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
    public static final class Events {
        private Events() {
        }

        @SubscribeEvent
        public static void onLevelRender(LevelRenderEvent event) {
            var bounds = workPreviewBounds;
            if (mode != Mode.RTS || bounds == null) return;
            var matrixStack = event.getMatrixStack();
            var camera = event.getCameraPosition();
            var box = new AABB(
                    bounds.minimum.getX(), bounds.minimum.getY(), bounds.minimum.getZ(),
                    bounds.maximum.getX() + 1.0,
                    bounds.maximum.getY() + 1.0,
                    bounds.maximum.getZ() + 1.0
            ).inflate(0.003);
            matrixStack.pushPose();
            matrixStack.translate((float) -camera.x, (float) -camera.y, (float) -camera.z);
            event.submitCustomGeometry(Render.RenderTypes.MINE_DETECT_LINES,
                    (snapshot, consumer) -> LineBoxRenderer.renderWireframeBox(
                            snapshot, consumer, box, 1.0f, 1.0f, 1.0f, 1.0f));
            event.submitCustomGeometry(Render.RenderTypes.POS_COLOR_QUADS_NO_DEPTH_WRITE, (snapshot, consumer) -> {
                var matrix = snapshot.lastMatrix();
                var vertices = new float[][]{
                        {(float) box.minX, (float) box.minY, (float) box.minZ},
                        {(float) box.maxX, (float) box.minY, (float) box.minZ},
                        {(float) box.maxX, (float) box.minY, (float) box.maxZ},
                        {(float) box.minX, (float) box.minY, (float) box.maxZ},
                        {(float) box.minX, (float) box.maxY, (float) box.minZ},
                        {(float) box.maxX, (float) box.maxY, (float) box.minZ},
                        {(float) box.maxX, (float) box.maxY, (float) box.maxZ},
                        {(float) box.minX, (float) box.maxY, (float) box.maxZ}};
                var faces = new int[][]{{0,3,2,1},{4,5,6,7},{0,1,5,4},{2,3,7,6},{0,4,7,3},{1,2,6,5}};
                for (var face : faces) for (var index : face) {
                    var vertex = vertices[index];
                    consumer.addVertex(matrix, vertex[0], vertex[1], vertex[2]).setColor(1f, 1f, 1f, 0.075f);
                }
            });
            event.submitCustomGeometry(Render.RenderTypes.MINE_DETECT_LINES, (snapshot, consumer) -> {
                var step = Math.max(1, (int) Math.ceil(Math.max(box.getXsize(), box.getZsize()) / 32));
                for (double x = Math.ceil(box.minX); x < box.maxX; x += step) {
                    LineBoxRenderer.renderWireframeBox(snapshot, consumer,
                            new AABB(x, box.maxY, box.minZ, x, box.maxY, box.maxZ), 1, 1, 1, 0.18f);
                }
                for (double z = Math.ceil(box.minZ); z < box.maxZ; z += step) {
                    LineBoxRenderer.renderWireframeBox(snapshot, consumer,
                            new AABB(box.minX, box.maxY, z, box.maxX, box.maxY, z), 1, 1, 1, 0.18f);
                }
            });
            matrixStack.popPose();
        }

        @SubscribeEvent
        public static void onLevelRendered(RenderLevelStageEvent.AfterLevel ignored) {
            var minecraft = Minecraft.getInstance();
            if (minecraft.gui.screen() instanceof WideAreaInterferenceScreen) captureCurrentFrame();
        }

        @SubscribeEvent
        public static void onResizeDisplay(ResizeDisplayEvent event) {
            for (var frame : VIEW_FRAMES.values()) frame.resize(event.getWidth(), event.getHeight());
            if (playerFrameDisplay != null && playerFrameCapture != null) {
                playerFrameDisplay.resize(event.getWidth(), event.getHeight());
                playerFrameCapture.resize(event.getWidth(), event.getHeight());
                playerFrameCaptured = false;
                playerFramePending = false;
            }
        }
    }

    private static final class ViewFrame {
        private int entityId;
        private @Nullable TextureTarget target;
        private boolean captured;
        private boolean invalid;

        private ViewFrame(int entityId) {
            this.entityId = entityId;
        }

        private void ensureSize(int width, int height) {
            if (target == null) {
                target = new TextureTarget(
                        "WideAreaInterference target feed", width, height, false, GpuFormat.RGBA8_UNORM);
            } else if (target.width != width || target.height != height) {
                target.resize(width, height);
                captured = false;
            }
        }

        private void resize(int width, int height) {
            if (target != null) {
                target.resize(width, height);
                captured = false;
            }
        }

        private void close() {
            if (target != null) target.destroyBuffers();
            target = null;
            captured = false;
        }
    }

    private record Bounds(BlockPos minimum, BlockPos maximum) {
        private boolean contains(BlockPos pos) {
            return pos.getX() >= minimum.getX() && pos.getX() <= maximum.getX()
                    && pos.getY() >= minimum.getY() && pos.getY() <= maximum.getY()
                    && pos.getZ() >= minimum.getZ() && pos.getZ() <= maximum.getZ();
        }

    }

    public record ScreenProjection(double x, double y, double depth) {
    }

    private enum Mode {
        NONE,
        RTS,
        TARGETS
    }

    private enum CapturePass {
        NONE,
        PLAYER,
        TARGET
    }
}
