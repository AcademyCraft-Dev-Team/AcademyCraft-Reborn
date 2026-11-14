package org.academy.internal.client.misaka;

import org.academy.internal.common.network.misaka.MisakaEquipmentEnergyPacket;

import java.util.List;

public final class MisakaEquipmentEnergyClient {
    private static MisakaEquipmentEnergyPacket state = new MisakaEquipmentEnergyPacket(
            false, null, "loading", 0, 0, List.of(), List.of());

    private MisakaEquipmentEnergyClient() {
    }

    public static MisakaEquipmentEnergyPacket state() {
        return state;
    }

    public static void apply(MisakaEquipmentEnergyPacket packet) {
        state = packet;
    }
}
