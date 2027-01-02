package org.academy.internal.gui.map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.academy.internal.client.ability.teleport.ChunkMapTexture;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapPackets;
import org.academy.internal.common.ability.teleport.map.ChunkMapClientState;
import org.academy.internal.common.ability.teleport.map.MapTileBuilder;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Draws the 区块跃迁 map: the chunk raster, the chunk grid, selection rectangles and entity markers.
 *
 * <p>All geometry derives from {@link Geometry}, which is pure screen/pixel math and therefore
 * testable. The raster is drawn as a single textured quad, clamped to the intersection of the viewport
 * and the texture's anchor window — sampling outside the window is what previously smeared the map
 * across the screen when panning or zooming. Grid lines and selections are thin filled rects; together
 * that keeps a full-screen map inside a handful of draw calls instead of one per chunk.
 */
public final class ChunkMapRenderer {
    private static final int PLACEHOLDER = 0xFF0E0E12;
    private static final int GRID_MINOR = 0x14FFFFFF;
    private static final int GRID_MAJOR = 0x28FFFFFF;
    private static final int SOURCE_FILL = 0x22FFFFFF;
    private static final int SOURCE_BORDER = 0xFFF4F4F4;
    private static final int TARGET_FILL = 0x36D1BBF4;
    private static final int TARGET_BORDER = 0xFFD1BBF4;
    private static final int DANGER_BORDER = 0xFFE16F68;
    private static final int MAJOR_EVERY = 8;
    private static final int MIN_CHUNK_SIZE = 2;
    private static final int MAX_MARKER_HIT = 6;
    private final ChunkMapTexture texture;
    private final EntityRadarThumbnailRenderer entityThumbnails = new EntityRadarThumbnailRenderer();

    public ChunkMapRenderer(ChunkMapTexture texture) {
        this.texture = texture;
    }

    /** Visible viewport and view transform, in screen pixels and chunk units. */
    public record Geometry(int left, int top, int width, int height,
                           double centerChunkX, double centerChunkZ, double zoom) {
        public int right() {
            return left + width;
        }

        public int bottom() {
            return top + height;
        }

        public double chunkSize() {
            return Math.max(MIN_CHUNK_SIZE, 16.0 * zoom);
        }

        /** Screen X of a chunk boundary. */
        public double screenX(double chunkX) {
            return left + width / 2.0 + (chunkX - centerChunkX) * chunkSize();
        }

        public double screenZ(double chunkZ) {
            return top + height / 2.0 + (chunkZ - centerChunkZ) * chunkSize();
        }

        public int minVisibleChunkX() {
            return (int) Math.floor(centerChunkX - width / 2.0 / chunkSize());
        }

        public int maxVisibleChunkX() {
            return (int) Math.ceil(centerChunkX + width / 2.0 / chunkSize());
        }

        public int minVisibleChunkZ() {
            return (int) Math.floor(centerChunkZ - height / 2.0 / chunkSize());
        }

        public int maxVisibleChunkZ() {
            return (int) Math.ceil(centerChunkZ + height / 2.0 / chunkSize());
        }
    }

    /** Applies queued tile patches incrementally; a full rebuild happens only on re-anchor. */
    public void applyTilePatches(@Nullable ResourceKey<Level> dimension) {
        if (dimension == null) return;
        var patches = ChunkMapClientState.drainTilePatches();
        if (ChunkMapClientState.takeResync()) {
            texture.reanchor(texture.originChunkX(), texture.originChunkZ());
            resyncAll(dimension);
            return;
        }
        if (patches.isEmpty()) return;
        var map = ChunkMapClientState.map(dimension.identifier().toString());
        for (var patch : patches) {
            if (!patch.dimensionId().equals(dimension.identifier().toString())) continue;
            for (var tile : patch.tiles()) {
                var texels = map.tile(tile.chunkX(), tile.chunkZ());
                if (texels == null) continue;
                texture.setChunk(tile.chunkX(), tile.chunkZ(), texels);
            }
        }
    }

    /** Rebuilds the whole window from the cache; used after a re-anchor or dimension switch. */
    public void resyncAll(@Nullable ResourceKey<Level> dimension) {
        if (dimension == null) return;
        var map = ChunkMapClientState.map(dimension.identifier().toString());
        // Only the chunks the server was asked for are in the cache, so walk those rather than the
        // whole window: a full-window walk would be 65k cache probes for a few hundred entries.
        for (var z = 0; z < ChunkMapTexture.WINDOW_CHUNKS; z++) {
            for (var x = 0; x < ChunkMapTexture.WINDOW_CHUNKS; x++) {
                var chunkX = texture.originChunkX() + x;
                var chunkZ = texture.originChunkZ() + z;
                var texels = map.tile(chunkX, chunkZ);
                if (texels == null) continue;
                texture.setChunk(chunkX, chunkZ, texels);
            }
        }
    }

    /** Draws the raster, clipped to the anchor window, over a placeholder backdrop. */
    public void renderMap(GuiGraphicsExtractor graphics, Geometry g) {
        graphics.enableScissor(g.left(), g.top(), g.right(), g.bottom());
        graphics.fill(g.left(), g.top(), g.right(), g.bottom(), PLACEHOLDER);

        // Intersect the visible chunk range with the texture window.
        var x0 = Math.max(g.minVisibleChunkX(), texture.originChunkX());
        var z0 = Math.max(g.minVisibleChunkZ(), texture.originChunkZ());
        var x1 = Math.min(g.maxVisibleChunkX(), texture.originChunkX() + ChunkMapTexture.WINDOW_CHUNKS - 1);
        var z1 = Math.min(g.maxVisibleChunkZ(), texture.originChunkZ() + ChunkMapTexture.WINDOW_CHUNKS - 1);
        if (x1 >= x0 && z1 >= z0) {
            var left = (int) Math.round(g.screenX(x0));
            var top = (int) Math.round(g.screenZ(z0));
            var right = (int) Math.round(g.screenX(x1 + 1));
            var bottom = (int) Math.round(g.screenZ(z1 + 1));
            var detail = (float) MapTileBuilder.DETAIL;
            var u0 = (x0 - texture.originChunkX()) * detail / ChunkMapTexture.SIZE;
            var u1 = (x1 + 1 - texture.originChunkX()) * detail / ChunkMapTexture.SIZE;
            var v0 = (z0 - texture.originChunkZ()) * detail / ChunkMapTexture.SIZE;
            var v1 = (z1 + 1 - texture.originChunkZ()) * detail / ChunkMapTexture.SIZE;
            graphics.blit(texture.textureId(), left, top, right, bottom, u0, u1, v0, v1);
        }
        graphics.disableScissor();
    }

    /** Chunk grid: fine lines every chunk, brighter every {@link #MAJOR_EVERY}. */
    public void renderGrid(GuiGraphicsExtractor graphics, Geometry g) {
        graphics.enableScissor(g.left(), g.top(), g.right(), g.bottom());
        var size = g.chunkSize();
        if (size >= 4) {
            for (var chunkX = g.minVisibleChunkX(); chunkX <= g.maxVisibleChunkX(); chunkX++) {
                var x = (int) Math.round(g.screenX(chunkX));
                graphics.fill(x, g.top(), x + 1, g.bottom(),
                        chunkX % MAJOR_EVERY == 0 ? GRID_MAJOR : GRID_MINOR);
            }
            for (var chunkZ = g.minVisibleChunkZ(); chunkZ <= g.maxVisibleChunkZ(); chunkZ++) {
                var z = (int) Math.round(g.screenZ(chunkZ));
                graphics.fill(g.left(), z, g.right(), z + 1,
                        chunkZ % MAJOR_EVERY == 0 ? GRID_MAJOR : GRID_MINOR);
            }
        }
        graphics.disableScissor();
    }

    /**
     * Draws the source chunks and the derived target chunks.
     *
     * <p>Chunks are filled individually rather than as one rectangle, because a selection may be
     * disconnected (ctrl-clicked) and must show exactly which chunks it contains.
     */
    public void renderSelection(GuiGraphicsExtractor graphics, Geometry g,
                                Set<ChunkPos> sourceChunks, Set<ChunkPos> targetChunks, boolean clamped) {
        graphics.enableScissor(g.left(), g.top(), g.right(), g.bottom());
        renderContour(graphics, g, sourceChunks, SOURCE_FILL, clamped ? DANGER_BORDER : SOURCE_BORDER, false);
        renderContour(graphics, g, targetChunks, TARGET_FILL, TARGET_BORDER, true);
        graphics.disableScissor();
    }

    public void renderTargetPreview(GuiGraphicsExtractor graphics, Geometry g, List<ChunkPos> chunks) {
        graphics.enableScissor(g.left(), g.top(), g.right(), g.bottom());
        renderContour(graphics, g, Set.copyOf(chunks), 0x16D1BBF4, 0xBFD1BBF4, true);
        graphics.disableScissor();
    }

    private static void renderContour(GuiGraphicsExtractor graphics, Geometry g, Set<ChunkPos> chunks,
                                      int fill, int stroke, boolean dashed) {
        for (var chunk : chunks) {
            var cx = chunk.x();
            var cz = chunk.z();
            var x0 = (int) Math.round(g.screenX(cx));
            var y0 = (int) Math.round(g.screenZ(cz));
            var x1 = (int) Math.round(g.screenX(cx + 1));
            var y1 = (int) Math.round(g.screenZ(cz + 1));
            if (x1 <= x0 || y1 <= y0 || x1 <= g.left() || x0 >= g.right() || y1 <= g.top() || y0 >= g.bottom()) continue;
            graphics.fill(x0, y0, x1, y1, fill);
            if (!chunks.contains(new ChunkPos(cx, cz - 1))) edge(graphics, x0, x1, y0, stroke, false, dashed);
            if (!chunks.contains(new ChunkPos(cx, cz + 1))) edge(graphics, x0, x1, y1 - 1, stroke, false, dashed);
            if (!chunks.contains(new ChunkPos(cx - 1, cz))) edge(graphics, y0, y1, x0, stroke, true, dashed);
            if (!chunks.contains(new ChunkPos(cx + 1, cz))) edge(graphics, y0, y1, x1 - 1, stroke, true, dashed);
        }
    }

    private static void edge(GuiGraphicsExtractor graphics, int start, int end, int fixed, int color,
                             boolean vertical, boolean dashed) {
        if (!dashed) {
            if (vertical) graphics.fill(fixed, start, fixed + 1, end, color);
            else graphics.fill(start, fixed, end, fixed + 1, color);
            return;
        }
        for (var dash = Math.floorDiv(start, 6) * 6; dash < end; dash += 6) {
            var from = Math.max(start, dash);
            var to = Math.min(end, dash + 4);
            if (from >= to) continue;
            if (vertical) graphics.fill(fixed, from, fixed + 1, to, color);
            else graphics.fill(from, fixed, to, fixed + 1, color);
        }
    }
    /**
     * Draws one marker per entity: player skin faces, type-cached living-entity previews, then category squares.
     *
     * <p>Entity previews use the vanilla GUI model renderer rather than copied texture assumptions. Unsupported
     * entities keep their disposition square, while new preview textures are admitted progressively so dense radar
     * scenes fill in without a frame-time spike or requiring the cursor to hover a marker.
     *
     * <p>The local player is ringed in blue so the map answers "where am I" without a legend.
     */
    public void renderMarkers(GuiGraphicsExtractor graphics, Geometry g, ResourceKey<Level> dimension,
                              int selectedEntityId, int hoveredEntityId,
                              UUID localPlayerId) {
        if (dimension == null) return;
        var markers = ChunkMapClientState.map(dimension.identifier().toString()).markers();
        graphics.enableScissor(g.left(), g.top(), g.right(), g.bottom());
        var size = g.chunkSize();
        // Portraits read best a little larger than a bare dot, but must not swallow the terrain at low zoom.
        var radius = Math.clamp((int) Math.round(size / 7.0), 3, 6);
        var diameter = radius * 2;
        entityThumbnails.beginFrame();
        for (var marker : markers) {
            var centreX = g.screenX((marker.blockX() + 0.5) / 16.0);
            var centreZ = g.screenZ((marker.blockZ() + 0.5) / 16.0);
            if (centreX < g.left() - 10 || centreX > g.right() + 10
                    || centreZ < g.top() - 10 || centreZ > g.bottom() + 10) continue;
            var x = (int) Math.round(centreX);
            var z = (int) Math.round(centreZ);
            var self = localPlayerId != null && localPlayerId.equals(marker.playerId());

            var portrait = portraitFor(marker);
            if (portrait != null) {
                // A square instrument frame matches the map grid and keeps pale faces visible on bright terrain.
                fillSquare(graphics, x, z, diameter + 2, 0xD0000000);
                blitFace(graphics, portrait, x, z, diameter, false);
                blitFace(graphics, portrait, x, z, diameter, true);
            } else {
                var color = markerColor(marker.category());
                fillSquare(graphics, x, z, diameter + 2, 0xD0000000);
                fillSquare(graphics, x, z, diameter, 0xD018181C);
                var priority = self || marker.entityId() == hoveredEntityId
                        || marker.entityId() == selectedEntityId;
                if (entityThumbnails.render(graphics, marker, x, z, diameter, priority)) {
                    bracket(graphics, x, z, diameter + 2, color & 0xAFFFFFFF);
                } else {
                    fillSquare(graphics, x, z, diameter, color);
                }
            }

            if (self) {
                // The one thing worth knowing at a glance: where the viewer is.
                bracket(graphics, x, z, diameter + 6, 0xFF4D9BFF);
                bracket(graphics, x, z, diameter + 8, 0x804D9BFF);
            }
            if (marker.entityId() == hoveredEntityId) {
                bracket(graphics, x, z, diameter + 10, 0x90FFFFFF);
            }
            if (marker.entityId() == selectedEntityId) {
                bracket(graphics, x, z, diameter + 12, 0xFFFFFFFF);
                bracket(graphics, x, z, diameter + 14, 0x66C77DFF);
            }
        }
        entityThumbnails.endFrame();
        graphics.disableScissor();
    }

    /**
     * The skin texture for a player marker, or null when the entity needs a model thumbnail/fallback square.
     *
     * <p>Players resolve through the tab list, which already holds every visible player skin. Non-player
     * thumbnails are rendered from their registered entity type instead of pretending every model has a head UV.
     */
    private static @Nullable Identifier portraitFor(ChunkLeapPackets.Marker marker) {
        if (marker.playerId() == null) return null;
        var connection = Minecraft.getInstance().getConnection();
        if (connection == null) return null;
        var info = connection.getPlayerInfo(marker.playerId());
        if (info == null) return null;
        var skin = info.getSkin();
        return skin == null ? null : skin.body().texturePath();
    }

    /**
     * Draws the face patch of a skin sheet, centred on a screen point.
     *
     * <p>The face lives at texels (8,8)-(16,16) of the 64x64 skin; the hat layer, which carries the
     * overlaid hair and accessories, is the same rectangle one sheet-width to the right. Drawing the face
     * first and the hat over it composites them the way the game does.
     */
    private static void blitFace(GuiGraphicsExtractor graphics, Identifier skin,
                                 int centreX, int centreZ, int diameter, boolean hatLayer) {
        var half = diameter / 2;
        var u = hatLayer ? 40 : 8;
        var v = 8;
        var size = 8;
        var textureSize = 64f;
        graphics.blit(RenderPipelines.GUI_TEXTURED, skin,
                centreX - half, centreZ - half,
                u, v, diameter, diameter, size, size, (int) textureSize, (int) textureSize, 0xFFFFFFFF);
    }

    /** Draws one crisp square centred on a screen point. */
    private static void fillSquare(GuiGraphicsExtractor graphics, int centreX, int centreZ, int diameter,
                                   int color) {
        var half = diameter / 2;
        var left = centreX - half;
        var top = centreZ - half;
        graphics.fill(left, top, left + diameter, top + diameter, color);
    }

    /** Draws four corner brackets forming a square outline outside a marker. */
    private static void bracket(GuiGraphicsExtractor graphics, int centreX, int centreZ, int size,
                                int color) {
        var half = size / 2;
        var left = centreX - half;
        var top = centreZ - half;
        var right = left + size;
        var bottom = top + size;
        var arm = Math.max(3, size / 3);
        graphics.fill(left, top, left + arm, top + 1, color);
        graphics.fill(left, top, left + 1, top + arm, color);
        graphics.fill(right - arm, top, right, top + 1, color);
        graphics.fill(right - 1, top, right, top + arm, color);
        graphics.fill(left, bottom - 1, left + arm, bottom, color);
        graphics.fill(left, bottom - arm, left + 1, bottom, color);
        graphics.fill(right - arm, bottom - 1, right, bottom, color);
        graphics.fill(right - 1, bottom - arm, right, bottom, color);
    }

    /** Returns the marker nearest the cursor within a small pick radius, or null. */
    public ChunkLeapPackets.Marker pickMarker(Geometry g, double mouseX, double mouseY,
                                             ResourceKey<Level> dimension) {
        if (dimension == null) return null;
        var markers = ChunkMapClientState.map(dimension.identifier().toString()).markers();
        ChunkLeapPackets.Marker best = null;
        var bestDistance = MAX_MARKER_HIT * MAX_MARKER_HIT * 4.0;
        for (var marker : markers) {
            var centreX = g.screenX((marker.blockX() + 0.5) / 16.0);
            var centreZ = g.screenZ((marker.blockZ() + 0.5) / 16.0);
            var dx = centreX - mouseX;
            var dz = centreZ - mouseY;
            var distance = dx * dx + dz * dz;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = marker;
            }
        }
        return best;
    }

    /** The marker under the cursor, or null; also used to drive the hover tooltip. */
    public ChunkLeapPackets.Marker hoveredMarker(Geometry g, double mouseX, double mouseY,
                                                 ResourceKey<Level> dimension) {
        return pickMarker(g, mouseX, mouseY, dimension);
    }
    /**
     * Fallback color by disposition: hostile red, neutral yellow, friendly green.
     *
     * <p>Used only when no portrait is available, so the map still distinguishes a threat from a bystander
     * at a glance.
     */
    static int markerColor(byte category) {
        return switch (category) {
            case ChunkLeapPackets.CAT_HOSTILE -> 0xFFE16F68;
            case ChunkLeapPackets.CAT_PASSIVE -> 0xFF79C58D;
            case ChunkLeapPackets.CAT_NEUTRAL -> 0xFFF0CE7A;
            case ChunkLeapPackets.CAT_PLAYER -> 0xFF9FD8F0;
            case ChunkLeapPackets.CAT_ITEM -> 0xFFBFBFBF;
            case ChunkLeapPackets.CAT_PROJECTILE -> 0xFFF0A45A;
            default -> 0xFFB8B1A3;
        };
    }

}
