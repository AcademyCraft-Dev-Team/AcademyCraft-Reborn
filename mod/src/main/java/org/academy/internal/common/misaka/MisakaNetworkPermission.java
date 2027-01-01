package org.academy.internal.common.misaka;

import org.jspecify.annotations.Nullable;

public enum MisakaNetworkPermission {
    ACCESS,
    CONFIGURE,
    MEMBER,
    ENTITY_CONFIG,
    SATELLITE_USE,
    SATELLITE_MANAGE,
    DEVICE_MANAGE,
    ENERGY_USE,
    DESTROY,
    ADMIN,
    OWNER;

    public static boolean anyImplies(@Nullable Iterable<@Nullable MisakaNetworkPermission> held, @Nullable MisakaNetworkPermission required) {
        if (held == null || required == null) {
            return false;
        }
        for (var perm : held) {
            if (perm != null && perm.implies(required)) {
                return true;
            }
        }
        return false;
    }

    public boolean implies(@Nullable MisakaNetworkPermission required) {
        if (required == null || this == required) {
            return true;
        }
        if (this == OWNER) {
            return true;
        }
        if (this == ADMIN) {
            return required != OWNER;
        }
        return false;
    }
}
