package org.academy.internal.common.ability.program;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.event.OwnedProjectileLaunchEvent;
import org.academy.api.server.ability.accelerator.VectorSpaceEffects;
import org.academy.api.server.ability.program.PrecisionTarget;
import org.academy.api.server.ability.program.ProgramSkillCasting;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalChannel;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorAttackAttributionResolver;
import org.jspecify.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.Comparator;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.function.Predicate;

/** Join is cancellable and precedes indexing. Do not query the world or execute abilities there. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class OwnedProjectileLaunches {
    private static final String LAUNCHED_AT = "academy_projectile_launched_at";
    private static final String LAUNCH_ORDER = "academy_projectile_launch_order";
    private static long launchOrder;
    private static final Map<Projectile, WeakReference<ServerPlayer>> PENDING = new WeakHashMap<>();
    private static final ScopedValue<OwnedProjectileLaunchEvent> NOTIFYING = ScopedValue.newInstance();
    private static final Comparator<Projectile> RECENCY = Comparator
            .comparingLong((Projectile shot) -> shot.getPersistentData().getLongOr(LAUNCHED_AT, Long.MIN_VALUE))
            .thenComparingLong(shot -> shot.getPersistentData().getLongOr(LAUNCH_ORDER, 0))
            .thenComparingInt(Projectile::getId);

    private OwnedProjectileLaunches() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void join(EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof Projectile shot) || event.loadedFromDisk()
                || !(event.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || shot.tickCount != 0 || shot.isAddedToLevel() || shot.level() != level
                || !(shot.getOwner() instanceof LivingEntity owner) || owner.level() != level
                || shot.getPersistentData().contains(LAUNCHED_AT)) return;
        VectorAttackAttributionResolver.captureProjectileOwner(shot);
        shot.getPersistentData().putLong(LAUNCHED_AT, level.getGameTime());
        shot.getPersistentData().putLong(LAUNCH_ORDER, ++launchOrder);
        if (owner instanceof ServerPlayer player && !AbilityProgramTriggerRuntime.executing(player)
                && !ProgramSkillCasting.isProgramCast(player)
                && (!NOTIFYING.isBound() || NOTIFYING.get().player() != player)) {
            PENDING.put(shot, new WeakReference<>(player));
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void beforeFlight(EntityTickEvent.Pre event) {
        if (!(event.getEntity() instanceof Projectile shot) || !(shot.level() instanceof ServerLevel level)
                || !level.getServer().isSameThread() || shot.tickCount != 1) return;
        var pending = PENDING.remove(shot);
        if (pending == null) return;
        var player = pending.get();
        if (player == null || !VectorSpaceEffects.ownedProjectile(player, shot)) return;
        var launch = new OwnedProjectileLaunchEvent(player, shot);
        ScopedValue.where(NOTIFYING, launch).run(() -> NeoForge.EVENT_BUS.post(launch));
        if (VectorSpaceEffects.ownedProjectile(player, shot)) {
            AbilityProgramTriggerRuntime.launch(player, shot);
        }
        // The temporal tick hook ran before Pre. An immediate hold must also stop this first step.
        if (shot.isRemoved() || shot.level() != level
                || TemporalApi.get(level.getServer()).effectiveScale(shot, TemporalChannel.ENTITY) == 0.0D) {
            event.setCanceled(true);
        }
    }

    public static boolean isCurrent(OwnedProjectileLaunchEvent event) {
        return NOTIFYING.isBound() && NOTIFYING.get() == event;
    }

    public static boolean launchedThisTick(Projectile shot) {
        return shot.tickCount == 0 && shot.getPersistentData().getLongOr(LAUNCHED_AT, Long.MIN_VALUE)
                == shot.level().getGameTime();
    }

    public static Optional<Projectile> latest(LivingEntity owner) {
        return latest(owner, _ -> true);
    }

    static Optional<Projectile> latest(@Nullable LivingEntity owner, Predicate<Projectile> inScope) {
        if (owner == null || !(owner.level() instanceof ServerLevel level)
                || !level.getServer().isSameThread() || !owner.isAlive()) return Optional.empty();
        Predicate<Projectile> eligible = shot -> shot.getOwner() == owner && inScope.test(shot)
                && VectorSpaceEffects.ownedProjectile(owner, shot);
        var binding = PrecisionTarget.current(owner);
        if (binding != null) {
            return binding.level() == level && binding.entity() instanceof Projectile shot && eligible.test(shot)
                    ? Optional.of(shot) : Optional.empty();
        }
        return level.getEntitiesOfClass(Projectile.class, owner.getBoundingBox().inflate(24), eligible)
                .stream().max(RECENCY);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof Projectile shot && event.getLevel() instanceof ServerLevel) {
            PENDING.remove(shot);
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent ignored) {
        PENDING.clear();
        launchOrder = 0;
    }
}
