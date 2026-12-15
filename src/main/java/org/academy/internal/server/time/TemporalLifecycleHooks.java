package org.academy.internal.server.time;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.authority.CallerAuthority;
import org.jspecify.annotations.Nullable;

import java.util.Collection;

/** Links the accepted vanilla death to its own item and XP emissions, including nested deaths. */
public final class TemporalLifecycleHooks {
    private static final ScopedValue<TemporalDeath> ACTIVE = ScopedValue.newInstance();
    private static final ScopedValue<TemporalDeath> AWARD = ScopedValue.newInstance();

    private TemporalLifecycleHooks() {}

    private static @Nullable TemporalReplaySession recording(ServerLevel level, Entity entity) {
        var server = level.getServer();
        if (!server.isSameThread() || !((MinecraftServerContext) server).hasAcademyCraftServer()) return null;
        var runtime = (TemporalRuntime) ((MinecraftServerContext) server).getAcademyCraftServer().getTemporalService();
        return runtime.recording(level, entity);
    }

    public static void death(LivingEntity actor, ServerLevel level, DamageSource source, Operation<Void> original) {
        var session = recording(level, actor);
        if (session == null || !CallerAuthority.after(TemporalLifecycleHooks.class, "death").isAcademy()) {
            original.call(actor, level, source);
            return;
        }
        var entry = session.death(actor);
        if (entry == null && !ACTIVE.isBound()) {
            original.call(actor, level, source);
            return;
        }
        ScopedValue.where(ACTIVE, entry).run(() -> original.call(actor, level, source));
    }

    public static void drops(LivingEntity actor, Collection<ItemEntity> items) {
        var entry = ACTIVE.isBound() ? ACTIVE.get() : null;
        if (entry != null && entry.actor == actor) entry.captureItems(items);
    }

    public static void afterDrops(LivingEntity actor, Collection<ItemEntity> items, boolean cancelled) {
        var entry = ACTIVE.isBound() ? ACTIVE.get() : null;
        if (entry != null && entry.actor == actor) entry.verifyItems(items, cancelled);
    }

    public static void experience(LivingEntity actor, ServerLevel level, Vec3 position, int amount,
                                  Operation<Void> original) {
        var entry = ACTIVE.isBound() ? ACTIVE.get() : null;
        if (entry == null || entry.actor != actor) {
            original.call(level, position, amount);
            return;
        }
        entry.experience(amount);
        ScopedValue.where(AWARD, entry).run(() -> original.call(level, position, amount));
    }

    public static void spawned(Entity entity) {
        if (entity instanceof ExperienceOrb orb) {
            var entry = ACTIVE.isBound() ? ACTIVE.get() : null;
            if (entry != null && entry.actor.level() == orb.level()) {
                if (AWARD.isBound() && AWARD.get() == entry) entry.orb(orb);
                else entry.reject();
            }
        } else if (entity instanceof Mob && entity.level() instanceof ServerLevel level) {
            var session = recording(level, entity);
            if (session != null && CallerAuthority.after(TemporalLifecycleHooks.class, "spawned").isAcademy()) {
                session.spawned(entity);
            }
        }
    }
}
