package org.academy.sablecompat.access;

import java.util.UUID;

public interface PhysicsStaffHandlerAccess {
    Occupancy academy$staffOccupancy(Object exactSubLevel, UUID subLevelId);

    enum Occupancy { FREE, OCCUPIED, UNAVAILABLE }
}
