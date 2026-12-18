package org.academy.addon.common.world.item;

import org.academy.addon.common.darkmatter.DarkmatterShape;

public interface DarkmatterShapedItem {
    DarkmatterShape darkmatterShape();

    default boolean usesDarkmatterIntegrity() {
        return true;
    }
}
