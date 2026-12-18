package org.academy.addon.common.world.item;

import org.academy.addon.common.darkmatter.DarkmatterShape;

public final class DarkmatterSpearItem extends DarkmatterEquipmentItem {
    public DarkmatterSpearItem(Properties properties) {
        super(properties);
    }

    @Override
    public DarkmatterShape darkmatterShape() {
        return DarkmatterShape.SPEAR;
    }
}
