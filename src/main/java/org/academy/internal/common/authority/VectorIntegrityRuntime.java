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

/** Pure server-side admission for protected shared temporal implementations. */
public final class VectorIntegrityRuntime {
    private VectorIntegrityRuntime() {}

    public static boolean isTemporalProtected(Entity entity) {
        if (entity == null || entity.level().isClientSide()) return false;
        var server = ServerHost.server(entity.level());
        if (!(server instanceof MinecraftServerContext context) || !context.hasAcademyCraftServer()) return false;
        var temporal = context.getAcademyCraftServer().getTemporalService();
        for (var source : TemporalPauseSource.values()) {
            if (!temporal.isRateImmune(entity, source)) return false;
        }
        return true;
    }

    public static boolean isVectorDamage(DamageSource source) {
        if (source == null) return false;
        if (source instanceof SkillDamageSource skillSource
                && skillSource.getSkill().getCategory() == AbilityCategories.ACCELERATOR.get()) return true;
        ServerPlayer actor = PvpSetting.resolveAttacker(source);
        if (actor == null || !(ServerHost.server(actor.level()) instanceof MinecraftServerContext context)
                || !context.hasAcademyCraftServer()) return false;
        // Ordinary attacks join the vector boundary only while the all-damage abyss effect is active.
        return CrossingTheAbyss.Server.isActive(actor);
    }

    public static boolean isVectorDamage(DamageContainer damage) {
        return damage != null && isVectorDamage(damage.getSource());
    }
}
