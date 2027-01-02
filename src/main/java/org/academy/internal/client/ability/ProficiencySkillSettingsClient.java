package org.academy.internal.client.ability;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.config.SkillSettingsRegistry;
import org.academy.api.common.ability.Skill;
import org.academy.internal.common.ability.proficiency.ProficiencyPolicy;
import org.academy.internal.common.ability.proficiency.ProficiencySkillSettings;
import org.academy.internal.common.ability.Skills;
import org.misaka.MisakaNetworkClient;

import java.util.List;
import java.util.function.BooleanSupplier;

public final class ProficiencySkillSettingsClient {
    private static boolean initialized;

    private ProficiencySkillSettingsClient() {
    }

    public static void init() {
        if (initialized) return;
        initialized = true;
        registerToggle(
                Skills.DARKMATTER_SHAPING.get(),
                "auto_repair",
                "app.academy.skill_settings.advanced.darkmatter_auto_repair",
                ProficiencySkillSettings.DARKMATTER_SHAPING_AUTO_REPAIR
        );
        registerToggle(
                Skills.FLASHING.get(),
                "auto_escape",
                "app.academy.skill_settings.advanced.flashing_auto_escape",
                ProficiencySkillSettings.FLASHING_AUTO_ESCAPE
        );
        registerEvolutionAppearance();
        registerMiningBeamHarvestMode();
    }

    private static void registerEvolutionAppearance() {
        var skill = Skills.FORCED_EVOLUTION.get();
        var option = ProficiencySkillSettings.FORCED_EVOLUTION_KEEP_SASH;
        BooleanSupplier unlocked = () -> ProficiencyPolicy.client().enabled()
                && AbilitySystemClient.getSkillProficiencyMilestone(skill) >= 3;
        var toggle = new SkillSettingsRegistry.Toggle(
                "keep_sash", "app.academy.skill_settings.advanced.forced_evolution.keep_sash",
                () -> ProficiencySkillSettings.isEnabled(Minecraft.getInstance().player, option),
                enabled -> {
                    var player = Minecraft.getInstance().player;
                    if (player == null || !unlocked.getAsBoolean()) return;
                    ProficiencySkillSettings.setEnabled(player, option, enabled);
                    MisakaNetworkClient.send(new ProficiencySkillSettings.SetPacket(option, enabled));
                }, unlocked, () -> unlocked.getAsBoolean() ? "" : Component.translatable(
                        "app.academy.skill_settings.advanced.forced_evolution.locked").getString()
        );
        SkillSettingsRegistry.INSTANCE.register(skill, new SkillSettingsRegistry.Module("proficiency", "", List.of(toggle)));
    }

    private static void registerMiningBeamHarvestMode() {
        var skill = Skills.MINING_BEAM.get();
        var option = ProficiencySkillSettings.MINING_BEAM_HARVEST_MODE;
        SkillSettingsRegistry.INSTANCE.register(
                skill,
                new SkillSettingsRegistry.Module(
                        "proficiency",
                        "",
                        List.of(new SkillSettingsRegistry.Choice(
                                "harvest_mode",
                                "app.academy.skill_settings.advanced.mining_beam.harvest_mode",
                                List.of(
                                        "app.academy.skill_settings.advanced.mining_beam.harvest_mode.auto_smelt",
                                        "app.academy.skill_settings.advanced.mining_beam.harvest_mode.fortune_3",
                                        "app.academy.skill_settings.advanced.mining_beam.harvest_mode.silk_touch"
                                ),
                                () -> ProficiencySkillSettings.getMode(
                                        Minecraft.getInstance().player, option),
                                mode -> {
                                    var player = Minecraft.getInstance().player;
                                    if (player == null) return;
                                    ProficiencySkillSettings.setMode(player, option, mode);
                                    MisakaNetworkClient.send(
                                            new ProficiencySkillSettings.SetModePacket(option, mode));
                                },
                                () -> AbilitySystemClient.getSkillProficiencyMilestone(skill) >= 3
                                        && ProficiencyPolicy.client().enabled(),
                                "app.academy.skill_settings.advanced.mining_beam.harvest_mode.locked"
                        ))
                )
        );
    }

    private static void registerToggle(
            Skill skill,
            String id,
            String labelKey,
            String option
    ) {
        SkillSettingsRegistry.INSTANCE.register(
                skill,
                new SkillSettingsRegistry.Module(
                        "proficiency",
                        "",
                        List.of(new SkillSettingsRegistry.Toggle(
                                id,
                                labelKey,
                                () -> ProficiencySkillSettings.isEnabled(Minecraft.getInstance().player, option),
                                enabled -> {
                                    var player = Minecraft.getInstance().player;
                                    if (player == null) return;
                                    ProficiencySkillSettings.setEnabled(player, option, enabled);
                                    MisakaNetworkClient.send(new ProficiencySkillSettings.SetPacket(option, enabled));
                                }
                        ))
                )
        );
    }
}
