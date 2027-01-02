package org.academy.api.client.render.vfxgraph.sim;

import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class VfxLayers {
    private static final Map<String, Byte> IDS = new ConcurrentHashMap<>();

    static {
        register("smoke", (byte) 1);
        register("plasma_core", (byte) 2);
        register("plasma_halo", (byte) 3);
        register("trail_white", (byte) 4);
        register("trail_plasma", (byte) 5);
        register("ion_spark", (byte) 6);
        register("impact_core", (byte) 7);
        register("plasma_mote", (byte) 8);
        register("wind_volume", (byte) 9);
        register("wind_dust", (byte) 10);
        register("impact_mono", (byte) 11);
        register("sky_cloud", (byte) 12);
        register("sky_halo", (byte) 13);
        register("iron_sand", (byte) 14);
        register("material_fan", (byte) 16);
        register("feather", (byte) 15);
        register("lamina", (byte) 17);
        register("stars", (byte) 18);
        register("twin_star", (byte) 19);
        register("motes", (byte) 20);
        register("ring", (byte) 21);
        register("shards", (byte) 22);
        register("shell", (byte) 23);
        register("sparks", (byte) 24);
        register("wave", (byte) 25);
        register("slash_inner", (byte) 26);
        register("slash_outer", (byte) 27);
        register("cloud", (byte) 28);
    }

    private VfxLayers() {
    }

    public static void register(String name, byte id) {
        if (name == null || name.isEmpty() || id == 0) {
            throw new IllegalArgumentException("Invalid particle layer");
        }
        var previous = IDS.putIfAbsent(name, id);
        if (previous != null && previous != id) {
            throw new IllegalStateException("Duplicate particle layer: " + name);
        }
    }

    public static byte id(@Nullable String name) {
        if (name == null || name.isEmpty()) return 0;
        var id = IDS.get(name);
        return id == null ? 0 : id;
    }

    public static void clear() {
        IDS.clear();
    }

    @FunctionalInterface
    public interface Registry {
        void register(String name, byte id);
    }
}
