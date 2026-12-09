package org.academy.api.common.entitycontrol;

import java.util.Locale;

/** A retained subject can serve one dedicated role for a given controller. */
public enum MentalRosterRole {
    GENERAL, WORK, COMBAT, GUARD;

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public byte rosterBits() {
        return (byte) (ordinal() << 6);
    }

    public static MentalRosterRole fromRosterFlags(byte flags) {
        return switch ((flags & 0xff) >>> 6) {
            case 1 -> WORK;
            case 2 -> COMBAT;
            case 3 -> GUARD;
            default -> GENERAL;
        };
    }
}
