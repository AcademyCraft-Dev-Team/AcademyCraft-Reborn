package org.academy.internal.server.world.imaginarydistrict;

import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.WeakHashMap;

public final class ImaginaryDistrict {
    private static final double SCAN_RANGE = 128;
    private static final Map<ServerPlayer, Integer> LAST_SCAN = new WeakHashMap<>();

    private ImaginaryDistrict() {
    }

    public static void scan(ServerPlayer player) {
        var lastScan = LAST_SCAN.get(player);
        if (lastScan != null && player.tickCount - lastScan < 20) return;
        LAST_SCAN.put(player, player.tickCount);

        var target = ImaginaryDistrictFragments.findLoaded(player, SCAN_RANGE);
        if (target == null) {
            player.displayClientMessage(Component.translatable("message.academy.imaginary_district.no_signal"), true);
            return;
        }
        Vec3 offset = Vec3.atCenterOf(target).subtract(player.position());
        String strength = offset.lengthSqr() <= 256 ? "strong" : offset.lengthSqr() <= 4096 ? "medium" : "weak";
        Direction heading = Direction.getNearest(offset.x, 0, offset.z);
        player.displayClientMessage(Component.translatable("message.academy.imaginary_district.signal_depth",
                Component.translatable("message.academy.imaginary_district." + strength),
                Component.translatable("message.academy.imaginary_district." + heading.getSerializedName()), target.getY()), true);
    }
}
