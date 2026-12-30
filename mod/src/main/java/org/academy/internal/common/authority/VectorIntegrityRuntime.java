package org.academy.internal.common.authority;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.accelerator.skills.lv5.CrossingTheAbyss;
import org.academy.internal.common.util.ServerHost;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.api.server.time.TemporalPauseSource;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.jspecify.annotations.Nullable;

public final class VectorIntegrityRuntime {
    private VectorIntegrityRuntime() {}

    public static boolean isTemporalProtected(@Nullable Entity entity) {
        if (entity == null || entity.level().isClientSide()) return false;
        var server = ServerHost.server(entity.level());
        if (!(server instanceof MinecraftServerContext context) || !context.hasAcademyCraftServer()) return false;
        var temporal = context.getAcademyCraftServer().getTemporalService();
        for (var source : TemporalPauseSource.values()) {
            if (!temporal.isImmune(entity, source)) return false;
        }
        return true;
    }

    public static boolean isVectorDamage(@Nullable DamageSource source) {
        if (source == null) return false;
        if (source instanceof SkillDamageSource skillSource
                && skillSource.getSkill().getCategory() == AbilityCategories.ACCELERATOR.get()) return true;
        ServerPlayer actor = PvpSetting.resolveAttacker(source);
        if (actor == null || !(ServerHost.server(actor.serverLevel()) instanceof MinecraftServerContext context)
                || !context.hasAcademyCraftServer()) return false;
        return CrossingTheAbyss.Server.isActive(actor);
    }

    public static boolean isVectorDamage(@Nullable DamageContainer damage) {
        return damage != null && isVectorDamage(damage.getSource());
    }
}
