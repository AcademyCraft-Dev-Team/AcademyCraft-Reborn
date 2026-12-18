package org.academy.internal.client.ability.program;

import net.minecraft.util.Mth;

public final class PrecisionEditorGeometry {
    public static final double MIN_ZOOM = 0.15;
    public static final double MAX_ZOOM = 1.6;
    private PrecisionEditorGeometry() {
    }

    public static Layout layout(int screenWidth, int screenHeight) {
        return layout(screenWidth, screenHeight, false, false);
    }

    public static Layout layout(int screenWidth, int screenHeight, boolean collapseLeft, boolean collapseRight) {
        var panelX = 2;
        var panelY = 2;
        var panelW = Math.max(1, screenWidth - 4);
        var panelH = Math.max(1, screenHeight - 4);
        var compactLeft = panelW < 560;
        var compactRight = panelW < 760;
        var leftW = (compactLeft || collapseLeft) ? 18 : panelW < 760 ? 96 : 112;
        var rightW = (compactRight || collapseRight) ? 18 : 128;
        var leftX = panelX;
        var rightX = panelX + panelW - rightW;
        var canvasX = leftX + leftW + 3;
        var canvasY = panelY + 22;
        var canvasW = Math.max(40, rightX - canvasX - 3);
        var canvasH = Math.max(40, panelH - 40);
        return new Layout(
                panelX, panelY, panelW, panelH,
                leftX, leftW, rightX, rightW,
                canvasX, canvasY, canvasW, canvasH,
                compactLeft, compactRight
        );
    }

    public static double stepZoom(double currentZoom, double scrollDirection) {
        if (scrollDirection == 0.0) return currentZoom;
        double factor = 1.15;
        double next = scrollDirection > 0.0 ? currentZoom * factor : currentZoom / factor;
        if (Math.abs(next - 1.0) < 0.04 && ((currentZoom < 1.0 && scrollDirection > 0.0)
                || (currentZoom > 1.0 && scrollDirection < 0.0))) {
            next = 1.0;
        }
        return Mth.clamp(next, MIN_ZOOM, MAX_ZOOM);
    }

    public static int gridStep(double zoom) {
        int step = 16;
        double safeZoom = Math.max(0.05, zoom);
        while (step * safeZoom < 8.0 && step < 1024) {
            step *= 4;
        }
        return step;
    }

    public static int wireThickness(double zoom) {
        if (zoom >= 0.75) return 1;
        return Math.clamp((int) Math.ceil(1.0 / Math.max(0.05, zoom)), 1, 5);
    }

    public static double screenToGraph(double screen, double origin, double pan, double zoom) {
        return (screen - origin - pan) / zoom;
    }

    public static double graphToScreen(double graph, double origin, double pan, double zoom) {
        return origin + pan + graph * zoom;
    }

    public static int wireMidpoint(int x1, int x2) {
        return (int) (((long) x1 + x2) / 2);
    }

    public static SelectionBounds selectionBounds(
            double startX,
            double startY,
            double endX,
            double endY
    ) {
        return new SelectionBounds(
                Math.min(startX, endX),
                Math.min(startY, endY),
                Math.max(startX, endX),
                Math.max(startY, endY)
        );
    }

    public static View zoomAt(
            double mouseX,
            double mouseY,
            double canvasX,
            double canvasY,
            double panX,
            double panY,
            double currentZoom,
            double requestedZoom
    ) {
        var graphX = screenToGraph(mouseX, canvasX, panX, currentZoom);
        var graphY = screenToGraph(mouseY, canvasY, panY, currentZoom);
        var zoom = Mth.clamp(requestedZoom, MIN_ZOOM, MAX_ZOOM);
        return new View(
                mouseX - canvasX - graphX * zoom,
                mouseY - canvasY - graphY * zoom,
                zoom
        );
    }

    public record Layout(
            int panelX,
            int panelY,
            int panelW,
            int panelH,
            int leftX,
            int leftW,
            int rightX,
            int rightW,
            int canvasX,
            int canvasY,
            int canvasW,
            int canvasH,
            boolean compactLeft,
            boolean compactRight
    ) {
    }

    public record View(double panX, double panY, double zoom) {
    }

    public record SelectionBounds(double left, double top, double right, double bottom) {
        public boolean intersects(double x, double y, double width, double height) {
            return right >= x && left <= x + width
                    && bottom >= y && top <= y + height;
        }

        public boolean intersectsWire(int x1, int y1, int x2, int y2) {
            int mid = wireMidpoint(x1, x2);
            return intersectsLine(x1, y1, mid, y1)
                    || intersectsLine(mid, y1, mid, y2)
                    || intersectsLine(mid, y2, x2, y2);
        }

        private boolean intersectsLine(int x1, int y1, int x2, int y2) {
            return intersects(Math.min(x1, x2), Math.min(y1, y2),
                    Math.abs((double) x2 - x1) + 1, Math.abs((double) y2 - y1) + 1);
        }

        public boolean exceeds(double minimumDistance) {
            return right - left >= minimumDistance || bottom - top >= minimumDistance;
        }
    }
}
