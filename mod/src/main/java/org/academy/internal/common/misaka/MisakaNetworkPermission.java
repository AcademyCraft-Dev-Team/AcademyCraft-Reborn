package org.academy.internal.common.misaka;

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

    public boolean implies(MisakaNetworkPermission required) {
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

    public static boolean anyImplies(Iterable<MisakaNetworkPermission> held, MisakaNetworkPermission required) {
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
}
