package org.academy.addon.common.darkmatter;

final class ReconstructionSurfacePadding {
    static final float SKIN = .018f;
    static final float HAT = .034f;
    static final float OUTER_ARMOR = .070f;
    static final float INNER_ARMOR = .040f;

    private ReconstructionSurfacePadding() {
    }

    static float forPart(int part, int armorParts, boolean feetRegion) {
        boolean helmet = (armorParts & RepairVisualParts.HEAD) != 0;
        boolean chest = (armorParts & RepairVisualParts.CHEST) != 0;
        boolean leggings = (armorParts & RepairVisualParts.LEGS) != 0;
        boolean boots = (armorParts & RepairVisualParts.FEET) != 0;
        return switch (part) {
            case 0 -> chest ? OUTER_ARMOR : leggings ? INNER_ARMOR : SKIN;
            case 1 -> helmet ? OUTER_ARMOR : HAT;
            case 2, 3 -> chest ? OUTER_ARMOR : SKIN;
            case 4, 5 -> feetRegion && boots ? OUTER_ARMOR : leggings ? INNER_ARMOR : SKIN;
            default -> 0;
        };
    }
}
