package org.academy.addon;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import org.academy.addon.common.mentalout.config.MentaloutConfig;
import org.academy.addon.common.world.level.block.DarkmatterConfigurableBlock;
import org.academy.api.server.ability.SkillTuning;
import org.academy.api.server.ability.program.ProgramBlockProperties;

import static org.academy.AcademyServices.ABILITIES;

@Mod(AcademyAddon.MOD_ID)
public final class AcademyAddon {
    public static final String MOD_ID = "academy_addon";

    public AcademyAddon(IEventBus modEventBus) {
        ABILITIES.registerExtension("mentalout");
        SkillTuning.registerCategoryTuning(MentaloutConfig::categoryTuning);
        ProgramBlockProperties.registerExplosionResistance((level, pos, state) ->
                state.getBlock() instanceof DarkmatterConfigurableBlock
                        ? DarkmatterConfigurableBlock.profile(level, pos)
                                .explosionResistance()
                        : null);
        AcademyAddonRegister.register(modEventBus);
    }
}
