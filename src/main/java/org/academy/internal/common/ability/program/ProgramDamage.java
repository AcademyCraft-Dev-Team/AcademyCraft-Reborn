package org.academy.internal.common.ability.program;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.damage.DamageComposition;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.academy.api.server.damage.LivingDamageIntentEvent;
import org.academy.api.server.entity.VitalSuppressionLease;
import org.academy.api.server.entity.VitalSuppressionService;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Only explicit program damage sites consume the origin; ordinary skill sources never inherit it. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class ProgramDamage {
    private static final ScopedValue<Origin> ACTION = ScopedValue.newInstance();
    private static final int MAX_SUPPRESSIONS = 4096;
    private static final Map<Key, Suppression> SUPPRESSIONS = new HashMap<>();

    private ProgramDamage() {}

    static ProgramActionTransaction.ProgramAction bind(ProgramActionTransaction.ProgramAction action,
            ServerPlayer actor, UUID invocation, int node, Identifier nodeType) {
        var mode = ProgramSpacePolicy.capture(actor);
        if (mode == null) return action;
        var origin = new Origin(actor, invocation, node, nodeType, mode);
        return new ProgramActionTransaction.ProgramAction() {
            @Override public void validate() throws Exception {
                action.validate();
            }

            @Override public ProgramActionTransaction.Undo apply() throws Exception {
                return ScopedValue.where(ACTION, origin).call(action::apply);
            }
        };
    }

    /** Delayed carriers must capture at launch, not look up the shooter's current action on impact. */
    public static @Nullable Origin capture() {
        return ACTION.isBound() ? ACTION.get() : null;
    }

    public static boolean hurt(@Nullable Origin origin, LivingEntity target, SkillDamageSource original,
                               float amount, float percentage, @Nullable ProgramProjection projection,
                               BooleanSupplier ordinary) {
        if (!(original.getEntity() instanceof ServerPlayer actor)) return projection == null && ordinary.getAsBoolean();
        if (projection != null) {
            if (origin == null || origin.actor != actor || !projection.permits(actor, target, true)) return false;
        } else if (actor.level() != target.level()) return false;
        if (origin == null || origin.actor != actor || !origin.mode.stillEnabled(actor)) return ordinary.getAsBoolean();
        if (!(target.level() instanceof ServerLevel level)
                || !ProgramProjection.accepts(actor, level, target, true)) return false;
        var hit = new Hit(origin, level, target, original, projection);
        return DamageComposition.withMaximumHealthPart(target, hit, percentage,
                () -> SkillDamageUtil.applyVerifiedTrueHealth(target, hit, amount));
    }

    /** Called before the legacy suppression provider so one observation owns both ceilings and one death. */
    public static void suppress(LivingDamageIntentEvent event) {
        if (!(event.source() instanceof Hit hit) || !hit.valid(hit.origin.actor, event.getEntity())) return;
        var actor = hit.origin.actor;
        var target = event.getEntity();
        var key = new Key(actor.getUUID(), target.getUUID());
        if (!SUPPRESSIONS.containsKey(key) && SUPPRESSIONS.size() >= MAX_SUPPRESSIONS) return;
        var lease = VitalSuppressionService.suppressDamageIntent(event, hit.origin.mode.source(),
                VitalSuppressionService.UNTIL_RELEASED, actor, () -> hit.valid(actor, target));
        if (lease == null || !lease.isActive()) return;
        var previous = SUPPRESSIONS.put(key, new Suppression(actor, target, hit.level, hit.origin.mode, lease));
        if (previous != null) previous.lease.close();
    }

    public static boolean permitsLethal(DamageSource source, LivingEntity actor, LivingEntity target) {
        return source instanceof Hit hit && hit.projection != null && hit.valid(actor, target);
    }

    public static boolean ownsCeiling(DamageSource source, LivingEntity target) {
        return source instanceof Hit hit && hit.target == target;
    }

    public static int suppressedTargets(ServerPlayer player) {
        return (int) SUPPRESSIONS.values().stream().filter(state -> state.actor == player && state.lease.isActive()).count();
    }

    public static void release(ServerPlayer player) {
        SUPPRESSIONS.values().removeIf(state -> {
            if (state.actor != player) return false;
            state.lease.close();
            return true;
        });
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        if (SUPPRESSIONS.isEmpty()) return;
        var active = new HashMap<ServerPlayer, ProgramSpacePolicy.Mode>();
        SUPPRESSIONS.values().removeIf(state -> {
            if (state.lease.isActive() && state.target.level() == state.level && state.target.isAlive()
                    && !state.target.isRemoved() && state.mode.equals(active.computeIfAbsent(
                    state.actor, ProgramSpacePolicy::capture))) return false;
            state.lease.close();
            return true;
        });
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        SUPPRESSIONS.values().forEach(state -> state.lease.close());
        SUPPRESSIONS.clear();
    }

    private record Key(UUID actor, UUID target) {}
    private record Suppression(ServerPlayer actor, LivingEntity target, ServerLevel level, ProgramSpacePolicy.Mode mode,
                               VitalSuppressionLease lease) {}

    public static final class Origin {
        private final ServerPlayer actor;
        private final UUID invocation;
        private final int node;
        private final Identifier nodeType;
        private final ProgramSpacePolicy.Mode mode;

        private Origin(ServerPlayer actor, UUID invocation, int node, Identifier nodeType, ProgramSpacePolicy.Mode mode) {
            this.actor = actor;
            this.invocation = invocation;
            this.node = node;
            this.nodeType = nodeType;
            this.mode = mode;
        }
    }

    /** One object per authorized impact. No arbitrary CTA, reflected or reused source can authorize another victim. */
    private static final class Hit extends SkillDamageSource {
        private final Origin origin;
        private final ServerLevel level;
        private final LivingEntity target;
        private final @Nullable ProgramProjection projection;
        private final int tick;
        private final boolean hostility;

        private Hit(Origin origin, ServerLevel level, LivingEntity target, SkillDamageSource source,
                    @Nullable ProgramProjection projection) {
            super(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(DamageTypes.CTA),
                    source.getDirectEntity(), origin.actor, source.getSkill(), source.electricalChargePoints());
            this.origin = origin;
            this.level = level;
            this.target = target;
            this.projection = projection;
            this.tick = level.getServer().getTickCount();
            this.hostility = source.canMarkHostility();
        }

        @Override public boolean canMarkHostility() {
            return hostility;
        }

        private boolean valid(LivingEntity actor, LivingEntity victim) {
            return actor == origin.actor && target == victim && tick == level.getServer().getTickCount()
                    && target.level() == level && origin.mode.stillEnabled(origin.actor)
                    && (projection != null ? projection.permits(origin.actor, target, false)
                    : actor.level() == level && ProgramProjection.accepts(origin.actor, level, target, false));
        }
    }
}
