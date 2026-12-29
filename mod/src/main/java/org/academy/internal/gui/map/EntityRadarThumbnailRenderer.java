package org.academy.internal.gui.map;

import com.mojang.blaze3d.platform.Lighting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.client.gui.GuiRenderTarget;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapPackets;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class EntityRadarThumbnailRenderer implements AutoCloseable {
    static final int MIN_DIAMETER = 6;
    private static final int MAX_SCALE = 32;
    private static final int CONTENT_INSET = 2;
    private static final int MAX_NEW_THUMBNAILS_PER_FRAME = 64;
    private static final float VERTICAL_NUDGE_PIXELS = 1.0f;

    private final Map<Integer, LivingEntity> prototypes = new HashMap<>();
    private final Map<Integer, GuiRenderTarget> thumbnails = new HashMap<>();
    private final Set<Integer> unavailableTypes = new HashSet<>();
    private final Set<MarkerKey> admittedMarkers = new HashSet<>();
    private final Set<MarkerKey> visibleMarkers = new HashSet<>();
    private @Nullable ClientLevel prototypeLevel;
    private int newThumbnailsThisFrame;

    @Override
    public void close() {
        thumbnails.values().forEach(GuiRenderTarget::close);
        thumbnails.clear();
        prototypes.clear();
        unavailableTypes.clear();
        admittedMarkers.clear();
        visibleMarkers.clear();
        prototypeLevel = null;
    }

    void beginFrame() {
        visibleMarkers.clear();
        newThumbnailsThisFrame = 0;
    }

    void endFrame() {
        admittedMarkers.retainAll(visibleMarkers);
    }

    /**
     * Renders a front-facing entity thumbnail, or returns false so the caller can draw its category square.
     */
    boolean render(@Nullable GuiGraphics graphics, ChunkLeapPackets.@Nullable Marker marker,
                   int centerX, int centerY, int diameter, boolean priority) {
        if (graphics == null || marker == null || marker.playerId() != null || diameter < MIN_DIAMETER
                || marker.category() == ChunkLeapPackets.CAT_ITEM
                || marker.category() == ChunkLeapPackets.CAT_PROJECTILE) {
            return false;
        }
        var entity = entityFor(marker);
        if (entity == null) return false;

        var markerKey = new MarkerKey(marker.entityId(), marker.typeId());
        visibleMarkers.add(markerKey);
        var alreadyAdmitted = admittedMarkers.contains(markerKey);
        if (!canRenderThumbnail(alreadyAdmitted, priority, newThumbnailsThisFrame)) return false;
        if (!alreadyAdmitted) {
            admittedMarkers.add(markerKey);
            newThumbnailsThisFrame++;
        }

        var thumbnail = thumbnails.computeIfAbsent(marker.typeId(), type -> new GuiRenderTarget("Chunk map entity"));
        var pixels = (int) Math.ceil(diameter * Minecraft.getInstance().getWindow().getGuiScale());
        if (!thumbnail.hasSize(pixels)) {
            try {
                thumbnail.render(pixels, diameter, target -> drawEntity(entity, diameter));
            } catch (RuntimeException ignored) {
                unavailableTypes.add(marker.typeId());
                thumbnail.close();
                return false;
            }
        }
        thumbnail.blit(graphics, centerX - diameter / 2, centerY - diameter / 2, diameter);
        return true;
    }

    private static void drawEntity(LivingEntity entity, int diameter) {
        var minecraft = Minecraft.getInstance();
        var graphics = new GuiGraphics(minecraft, minecraft.renderBuffers().bufferSource());
        var dispatcher = minecraft.getEntityRenderDispatcher();
        var orientation = dispatcher.cameraOrientation();
        var scale = fitScale(entity.getBbWidth(), entity.getBbHeight(), diameter);
        var focus = adjustedFocusHeight(entity.getBbHeight(), entity.getEyeHeight(), scale);
        try {
            InventoryScreen.renderEntityInInventory(graphics, diameter / 2f, diameter / 2f, scale,
                    new Vector3f(0, focus, 0), new Quaternionf().rotateZ((float) Math.PI), new Quaternionf(), entity);
        } finally {
            dispatcher.overrideCameraOrientation(orientation);
            dispatcher.setRenderShadow(true);
            Lighting.setupFor3DItems();
        }
    }

    private @Nullable LivingEntity entityFor(ChunkLeapPackets.Marker marker) {
        var minecraft = Minecraft.getInstance();
        var level = minecraft.level;
        if (level == null) return null;
        if (prototypeLevel != level) {
            close();
            prototypeLevel = level;
        }
        if (unavailableTypes.contains(marker.typeId())) return null;

        var cached = prototypes.get(marker.typeId());
        if (cached != null) return cached;
        try {
            var type = BuiltInRegistries.ENTITY_TYPE.byId(marker.typeId());
            var created = type == null ? null : type.create(level);
            if (created instanceof LivingEntity living) {
                living.setId(-1);
                living.yBodyRot = living.yBodyRotO = 180;
                living.yHeadRot = living.yHeadRotO = 180;
                living.setYRot(180);
                living.setXRot(0);
                prototypes.put(marker.typeId(), living);
                return living;
            }
        } catch (RuntimeException ignored) {
        }
        unavailableTypes.add(marker.typeId());
        return null;
    }

    /**
     * Fits the head region inside the square icon; very broad entities remain centered and intentionally cropped.
     */
    static int fitScale(double width, double height, int diameter) {
        var headExtent = Math.min(width, height * 0.45);
        var extent = Math.max(0.5, headExtent);
        var contentDiameter = Math.max(1, diameter - CONTENT_INSET);
        return Math.clamp((int) Math.floor(contentDiameter / extent), 1, MAX_SCALE);
    }

    static boolean canRenderThumbnail(boolean alreadyAdmitted, boolean priority, int admittedThisFrame) {
        return alreadyAdmitted || priority || admittedThisFrame < MAX_NEW_THUMBNAILS_PER_FRAME;
    }

    static float focusHeight(double height, double eyeHeight) {
        if (!Double.isFinite(height) || height <= 0.0) return 0.0f;
        if (!Double.isFinite(eyeHeight) || eyeHeight <= 0.0) return (float) (height * 0.5);
        return (float) Math.clamp(eyeHeight, 0.0, height);
    }

    /**
     * Moves the model one logical pixel upward after centering it on the eyes.
     */
    static float adjustedFocusHeight(double height, double eyeHeight, int scale) {
        return Math.max(0.0f, focusHeight(height, eyeHeight)
                - VERTICAL_NUDGE_PIXELS / Math.max(1, scale));
    }

    private record MarkerKey(int entityId, int typeId) {
    }
}
