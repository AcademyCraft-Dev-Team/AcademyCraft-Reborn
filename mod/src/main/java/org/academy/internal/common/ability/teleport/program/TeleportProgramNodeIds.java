package org.academy.internal.common.ability.teleport.program;

import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;

public final class TeleportProgramNodeIds {
    public static final ResourceLocation CASTER = id("target/caster");
    public static final ResourceLocation LOOK_TARGET = id("target/look_target");
    public static final ResourceLocation SELF_TELEPORT = id("action/self_teleport");
    public static final ResourceLocation ENTITY_TELEPORT = id("action/entity_teleport");
    public static final ResourceLocation BLOCK_ITEM_TELEPORT = id("action/block_item_teleport");
    public static final ResourceLocation SPACE_SAFETY = id("logic/space_safety");
    public static final ResourceLocation FILTER_SPATIAL_IMMUNITY = id("filter/spatial_immunity");

    private TeleportProgramNodeIds() {
    }

    private static ResourceLocation id(String path) {
        return AcademyCraft.academy("program/teleport/" + path);
    }
}
