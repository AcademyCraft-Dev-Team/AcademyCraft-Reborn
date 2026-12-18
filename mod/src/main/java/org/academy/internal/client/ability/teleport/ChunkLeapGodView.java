package org.academy.internal.client.ability.teleport;

import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

public final class ChunkLeapGodView {
    private static final double DEFAULT_HEIGHT = 48.0;
    private static final double MIN_HEIGHT = 6.0;
    private static final double MAX_HEIGHT = 320.0;
    private static final double MOVE_STEP = 6.0;
    private static final double HEIGHT_STEP = 1.2;
    private static final float DEFAULT_PITCH = 78.0f;
    private static final float YAW = 0.0f;
    private static final double FAR_EXTRA = 256.0;

    private static volatile boolean active;
    private static volatile double targetX;
    private static volatile double targetZ;
    private static volatile double entrySurfaceY;
    private static volatile double altitude = DEFAULT_HEIGHT;
    private static volatile float pitch = DEFAULT_PITCH;

    private ChunkLeapGodView() {
    }

    private static boolean hudWasHidden;

    public static void enter(double x, double y, double z) {
        targetX = x;
        targetZ = z;
        entrySurfaceY = y;
        altitude = DEFAULT_HEIGHT;
        pitch = DEFAULT_PITCH;
        active = true;
        var hud = Minecraft.getInstance().gui.hud;
        hudWasHidden = hud.isHidden();
        if (!hudWasHidden) hud.toggle();
    }

    public static void refocus(double x, double z) {
        if (!active) return;
        targetX = x;
        targetZ = z;
    }

    public static void leave() {
        active = false;
        var hud = Minecraft.getInstance().gui.hud;
        if (hud.isHidden() != hudWasHidden) hud.toggle();
    }

    public static boolean isActive() {
        return active;
    }

    public static Vec3 cameraPosition() {
        return new Vec3(targetX, entrySurfaceY + altitude, targetZ);
    }

    public static float cameraPitch() {
        return pitch;
    }

    public static double focusX() {
        return targetX;
    }

    public static double focusZ() {
        return targetZ;
    }

    public static double altitude() {
        return altitude;
    }

    public static void move(double forward, double strafe) {
        if (!active) return;
        targetX -= strafe * MOVE_STEP;
        targetZ += forward * MOVE_STEP;
    }

    public static void adjustHeight(boolean up) {
        if (!active) return;
        var scaled = altitude * (up ? HEIGHT_STEP : 1 / HEIGHT_STEP);
        altitude = Math.clamp(scaled, MIN_HEIGHT, MAX_HEIGHT);
    }

    public static float cameraYaw() {
        return YAW;
    }

    public static double farExtra() {
        return FAR_EXTRA;
    }

    public static boolean shouldOverrideCamera() {
        return active && Minecraft.getInstance().level != null;
    }
}
