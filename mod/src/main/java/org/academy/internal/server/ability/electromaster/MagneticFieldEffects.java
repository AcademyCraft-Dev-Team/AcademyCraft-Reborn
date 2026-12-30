package org.academy.internal.server.ability.electromaster;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.AbilityDefenseEffects;
import org.academy.api.common.entitycontrol.MentalImmunity;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.electromaster.LevitationTuning;
import org.academy.internal.common.util.ServerHost;
import org.jspecify.annotations.Nullable;

public final class MagneticFieldEffects {
    public static final ResourceLocation SOURCE = AcademyCraft.academy("magnetic_field");

    private MagneticFieldEffects() {
    }

    public static void setPassives(LivingEntity subject, boolean enabled) {
        AbilityDefenseEffects.setTrueResistance(subject, SOURCE, 2, enabled);
        MentalImmunity.set(subject, SOURCE, Component.translatable(
                "message.academy.entity_control.protected.electromagnetic_field"), enabled);
    }

    public static LevitationTuning levitationTuning(@Nullable Entity subject) {
        if (subject == null || !(subject.level() instanceof ServerLevel level)) return LevitationTuning.DEFAULT;
        if (!(ServerHost.server(level) instanceof MinecraftServerContext context)) return LevitationTuning.DEFAULT;
        var server = context.getAcademyCraftServer();
        if (server == null) return LevitationTuning.DEFAULT;
        var config = server.getAbilityConfig();
        return config == null || config.electromaster == null
                ? LevitationTuning.DEFAULT : config.electromaster.levitation();
    }
}
