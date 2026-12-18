package org.academy.internal.common.sublevel;

import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.accelerator.KineticLiftProfile;
import org.academy.api.common.structure.StructureContactResolver;
import org.academy.api.common.structure.StructureTerrainBreakPolicy;

public final class SubLevelEnhancementBootstrap {
    public static final SubLevelSimulationBudget SIMULATION = new SubLevelSimulationBudget();
    public static final SubLevelContactResolver CONTACTS = new SubLevelContactResolver();
    public static final SubLevelInteractionController INTERACTIONS = new SubLevelInteractionController();
    public static final SubLevelKineticLiftProfile KINETIC_LIFT = new SubLevelKineticLiftProfile();
    public static final SubLevelTerrainBreakPolicy TERRAIN_BREAKING = new SubLevelTerrainBreakPolicy();

    public static final TagKey<Block> MOTION_BREAKABLE = TagKey.create(Registries.BLOCK,
            AcademyCraft.academy("structure_motion_breakable"));
    public static final TagKey<Block> MOTION_PROTECTED = TagKey.create(Registries.BLOCK,
            AcademyCraft.academy("structure_motion_protected"));

    private static volatile boolean installed;

    private SubLevelEnhancementBootstrap() {
    }

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(SubLevelEnhancementBootstrap::commonSetup);
    }

    public static boolean installed() {
        return installed;
    }

    private static void commonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {

            installed = true;
            AcademyCraft.LOGGER.info(
                    "SubLevel enhancements installed: simulated-budget, oriented contacts, mining, lift {}/{}/{}",
                    SubLevelKineticLiftProfile.HEIGHTS[0], SubLevelKineticLiftProfile.HEIGHTS[1],
                    SubLevelKineticLiftProfile.HEIGHTS[2]);
        });
    }

    public static StructureContactResolver contacts() {
        return CONTACTS;
    }

    public static KineticLiftProfile kineticLift() {
        return KINETIC_LIFT;
    }

    public static StructureTerrainBreakPolicy terrainBreaking() {
        return TERRAIN_BREAKING;
    }
}
