package org.academy.internal.common.ability.aeromanip.skills.lv5;

import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import org.academy.internal.common.ability.program.ProgramProjection;
import org.academy.internal.common.ability.program.ProgramDamage;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.api.server.ability.AbilityCastPresentation;
import org.academy.api.server.ability.WorldBlockTargets;
import org.academy.AcademyCraft;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.resources.R;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.DevCondition;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.ability.AreaEffectTargets;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.ServerContext;
import org.academy.api.server.damage.AbilityDamageService;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.proficiency.ProficiencyPolicy;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv5.BloodflowReverse;
import org.academy.internal.common.ability.aeromanip.config.AeromanipConfig;
import org.academy.internal.common.ability.aeromanip.targeting.AeromanipTargeting;
import org.academy.internal.common.ability.aeromanip.vfx.AeromanipVfx;
import org.academy.internal.common.ability.aeromanip.skills.lv4.VortexPull;
import org.academy.internal.common.ability.level0.skills.OutputControl;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.server.ability.AeromanipResourceManager;
import org.jspecify.annotations.NonNull;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;
import org.jspecify.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Predicate;

/** Maintained aimed compression field with exact movement suppression and unbounded damage stacks. */
public final class AdiabaticCompression extends Skill {
    static final double BASE_RADIUS = 6.0;
    static final double MILESTONE_TWO_RADIUS = 8.0;
    static final double MOVEMENT_FACTOR = 0.05;
    static final int DEBUFF_DURATION_TICKS = 60;
    static final int DAMAGE_INTERVAL_TICKS = 10;
    static final float BASE_DAMAGE_PER_STACK = 0.5f;
    private static final Identifier MOVEMENT_SLOW_ID =
            AcademyCraft.academy("adiabatic_compression_movement");
    private static final Identifier JUMP_SLOW_ID =
            AcademyCraft.academy("adiabatic_compression_jump");
    private static final Map<UUID, SlowState> SLOWED_TARGETS = new HashMap<>();
    private static final Map<LivingEntity, Integer> LAST_HEALTH_BONUS = new WeakHashMap<>();
    private static int serverTicks;

    public AdiabaticCompression() {
        super(Builder.of(AbilityCategories.AEROMANIP.get())
                .damage()
                .level(AbilityLevel.LEVEL5)
                .energyCost(100_000)
                .cpCost(12)
                .iterationTicks(20)
                .maxStacks(NO_STACK_LIMIT)
                .dependsOn(Skills.VORTEX_PULL)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL5)));
    }

    static double radiusForMilestone(int milestone) {
        return milestone >= 2 ? MILESTONE_TWO_RADIUS : BASE_RADIUS;
    }

    static double movementModifierAmount() {
        return MOVEMENT_FACTOR - 1.0;
    }

    static int nextStackCount(int current) {
        return current == Integer.MAX_VALUE ? Integer.MAX_VALUE : Math.max(0, current) + 1;
    }

    static float damageForStacks(int stacks, float damagePerStack, int milestone) {
        var milestoneMultiplier = milestone >= 3 ? 1.25 : 1.0;
        if (stacks <= 0 || !(damagePerStack > 0.0f)) return 0.0f;
        var damage = Math.max(3.0, stacks * (double) damagePerStack) * milestoneMultiplier;
        return (float) Math.min(Float.MAX_VALUE, damage);
    }

    static float healthBonus(float maximumHealth) {
        return Math.clamp(maximumHealth * 0.01f, 0.0f, 12.0f);
    }

    static boolean contains(Vec3 center, Vec3 target, double radius) {
        return center.distanceToSqr(target) <= radius * radius;
    }

    @Override
    public void initClient() {
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        var binding = Client.CONFIG.getKeyBinding(
                Client.KEY_NAME_CAST,
                InputSystem.combo(
                        InputSystem.InputType.KEYBOARD,
                        InputConstants.KEY_Y,
                        InputSystem.ANY_ACTION,
                        InputConstants.MOD_ALT));
        if (binding.action() != InputSystem.ANY_ACTION) {
            binding = new InputSystem.KeyCombination(
                    binding.type(), binding.keys(), InputSystem.ANY_ACTION, binding.modifiers(),
                    binding.availableWhenScreen(), binding.unbound());
            Client.CONFIG.setKeyBinding(Client.KEY_NAME_CAST, binding);
            AcademyCraftClient.Config.INSTANCE.save();
        }
        InputSystem.addMaintainedKeyBinding(
                Client.KEY_NAME_CAST, binding, _ -> Client.start(), _ -> Client.stop());
    }

    @Override
    public void initServer(@NonNull MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Client {
        public static final AbilitySystemClient.SkillInfo SKILL_INFO =
                AbilitySystemClient.addSkillInfo(
                        AbilityCategories.AEROMANIP.get(),
                        new AbilitySystemClient.SkillInfo(
                                Skills.ADIABATIC_COMPRESSION.get(),
                                List.of(VortexPull.Client.SKILL_INFO),
                                R.textures.adiabatic_compression_icon,
                                150,
                                168));
        public static final String KEY_NAME_CAST = SkillNames.ADIABATIC_COMPRESSION + "_cast";
        public static Config CONFIG = new Config();
        private static boolean maintaining;

        private Client() {
        }

        private static void start() {
            if (maintaining
                    || !AbilitySystemClient.canUseSkill(Skills.ADIABATIC_COMPRESSION.get())) return;
            maintaining = true;
            MisakaNetworkClient.send(StartPacket.INSTANCE);
        }

        private static void stop() {
            if (!maintaining) return;
            maintaining = false;
            MisakaNetworkClient.send(StopPacket.INSTANCE);
        }

        public static final class Config extends KeyBindingConfig {
            public static final class Action implements TypeHandler<Config> {
                public static final Action INSTANCE = new Action();

                private Action() {
                }

                @Override
                public @NonNull Config getDefault() {
                    return new Config();
                }

                @Override
                public @NonNull Class<Config> getTypeClass() {
                    return Config.class;
                }
            }
        }
    }

    public static final class Server {
        private static final Map<ServerPlayer, Context> ACTIVE = new WeakHashMap<>();

        private Server() {
        }

        @SubscribePacket
        public static void handle(StartPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            start(player, null, Integer.MAX_VALUE, manualReach(player));
        }

        /** Starts the same paid channel at a validated world point for 20 to 60 ticks. */
        public static @Nullable Runnable startAt(ServerPlayer player, Vec3 center, int durationTicks) {
            return startAt(player, center, durationTicks, manualReach(player));
        }

        /** Precision programs use the category radius, without changing the manual skill range. */
        public static @Nullable Runnable startAt(ServerPlayer player, Vec3 center, int durationTicks, double range) {
            if (!Double.isFinite(range) || range < 0) return null;
            return startAt(player, center, durationTicks, point -> point.distanceToSqr(player.position()) <= range * range + 1.0e-6);
        }

        public static @Nullable Runnable startAt(ServerPlayer player, Vec3 center, int durationTicks,
                                                Predicate<Vec3> reachable) {
            if (durationTicks < 20 || durationTicks > 60 || !reachable.test(center) || pointObscured(player, center)) return null;
            var context = start(player, center, durationTicks, reachable);
            return context == null ? null : context::end;
        }

        private static Predicate<Vec3> manualReach(ServerPlayer player) {
            return point -> {
                var range = BloodflowReverse.targetRange(player, 0.0);
                return point.distanceToSqr(player.getEyePosition()) <= range * range + 1.0e-6;
            };
        }

        private static @Nullable Context start(ServerPlayer player, @Nullable Vec3 center, int durationTicks,
                                               Predicate<Vec3> reachable) {
            return start(player, center, durationTicks, reachable, null);
        }

        public static @Nullable Runnable startProjected(ServerPlayer player, ProgramProjection handle, int ticks) {
            if (ticks < 20 || ticks > 60 || !handle.validOrigin(player)) return null;
            var context = start(player, handle.origin(), ticks, _ -> handle.validOrigin(player), handle);
            return context == null ? null : context::end;
        }

        private static @Nullable Context start(ServerPlayer player, @Nullable Vec3 center, int durationTicks,
                Predicate<Vec3> reachable, @Nullable ProgramProjection projection) {
            var skill = Skills.ADIABATIC_COMPRESSION.get();
            if (ACTIVE.containsKey(player) || !skill.isEnabled(player)) return null;
            if (center != null && !OutputControl.testWithoutOutputAdjustment(() -> payMaintenance(player, skill))) {
                return null;
            }
            var context = new Context(player, center, durationTicks, reachable, projection);
            ACTIVE.put(player, context);
            AbilitySystemServer.registerContext(context);
            skill.reportTrigger(player);
            SkillSounds.ADIABATIC_COMPRESSION_START.play(player);
            return context;
        }

        private static boolean payMaintenance(ServerPlayer player, AdiabaticCompression skill) {
            return skill.executeContinuousWithResource(player,
                    _ -> skill.getCpCost(player),
                    _ -> Math.max(0.0f, AeromanipConfig.skillFloat(
                            player, SkillNames.ADIABATIC_COMPRESSION, "compressedAirPerInterval", 8.0f)),
                    (_, _) -> { }, true);
        }

        private static boolean pointObscured(ServerPlayer player, Vec3 center) {
            var eye = player.getEyePosition();
            var hit = WorldBlockTargets.clip(player, eye, center, ClipContext.Block.COLLIDER);
            return hit.hit() && !(hit.position().distanceToSqr(center) <= 1.0e-6);
        }

        @SubscribePacket
        public static void handle(StopPacket packet) {
            var context = ACTIVE.get(packet.getPacketListener().getPlayer());
            if (context != null && context.durationTicks == Integer.MAX_VALUE) context.end();
        }

        private static final class Context extends ServerContext {
            private final ResourceKey<Level> dimension;
            private final @Nullable LivingEntity lockedTarget;
            private final Vec3 lockedPoint;
            private final int durationTicks;
            private final AeromanipResourceManager.UsageLease usageLease;
            private final Predicate<Vec3> reachable;
            private final @Nullable ProgramProjection projection;
            private final ProgramDamage.@Nullable Origin origin = ProgramDamage.capture();
            private final Map<UUID, DamageStack> damageStacks = new HashMap<>();
            private int activeTicks;
            private boolean ended;

            private Context(ServerPlayer player, @Nullable Vec3 center, int durationTicks,
                            Predicate<Vec3> reachable, @Nullable ProgramProjection projection) {
                super(player);
                this.projection = projection;
                dimension = player.level().dimension();
                this.durationTicks = durationTicks;
                this.reachable = reachable;
                var eye = player.getEyePosition();
                var look = player.getLookAngle();
                lockedTarget = center == null
                        ? BloodflowReverse.findTarget(player, eye, look, 0.0, this::canAffect) : null;
                var end = eye.add(look.normalize().scale(BloodflowReverse.targetRange(player, 0.0)));
                lockedPoint = center != null ? center : lockedTarget == null
                        ? WorldBlockTargets.clip(player, eye, end, ClipContext.Block.COLLIDER).position()
                        : lockedTarget.getBoundingBox().getCenter();
                usageLease = AbilitySystemServer.getSystem(player)
                        .getAeromanipResourceManager().beginUse(player);
            }

            private void end() {
                if (ended) return;
                ended = true;
                unregister();
            }

            @SubscribeEvent
            public void onTick(ServerTickEvent.Pre ignored) {
                var skill = Skills.ADIABATIC_COMPRESSION.get();
                if (ended || player.hasDisconnected() || !player.isAlive()
                        || !player.level().dimension().equals(dimension) || !skill.isEnabled(player)) {
                    end();
                    return;
                }
                var center = lockedTarget == null ? lockedPoint : lockedTarget.getBoundingBox().getCenter();
                if (!reachable.test(center)
                        || projection == null && durationTicks != Integer.MAX_VALUE && pointObscured(player, center)
                        || (lockedTarget != null && (lockedTarget.level() != player.level()
                        || !canAffect(lockedTarget) || !player.hasLineOfSight(lockedTarget)))) {
                    end();
                    return;
                }
                activeTicks++;
                var costInterval = Math.max(1, Math.round(AeromanipConfig.skillFloat(
                        player, SkillNames.ADIABATIC_COMPRESSION,
                        "compressedAirIntervalTicks", 10.0f)));
                if (durationTicks == Integer.MAX_VALUE) tickChannel(skill, center, costInterval);
                else OutputControl.runWithoutOutputAdjustment(() -> tickChannel(skill, center, costInterval));
            }

            private void tickChannel(AdiabaticCompression skill, Vec3 center, int costInterval) {
                var paidAtStart = activeTicks == 1 && durationTicks != Integer.MAX_VALUE;
                if (!paidAtStart && (activeTicks - 1) % costInterval == 0 && !payMaintenance(player, skill)) {
                    end();
                    return;
                }
                var milestone = skill.getEffectiveProficiencyMilestone(player);
                var progress = Math.min(1.0f, (float) activeTicks / Math.min(durationTicks, 60));
                if (activeTicks == 1) {
                    AbilityCastPresentation.beginChargePose(player, SkillCastPoseId.AERO_VORTEX_WEAVE,
                            AdiabaticCompression.class, progress);
                } else {
                    AbilityCastPresentation.updateChargePose(player, SkillCastPoseId.AERO_VORTEX_WEAVE,
                            AdiabaticCompression.class, progress);
                }
                affectArea(skill, center, milestone);
                skill.reportActivity(player, true);
                SkillSounds.ADIABATIC_COMPRESSION_HEAT.loop(player);
                if (activeTicks >= durationTicks) end();
            }

            private void affectArea(AdiabaticCompression skill, Vec3 center, int milestone) {
                var level = projection == null ? player.level() : projection.level();
                if (activeTicks % DAMAGE_INTERVAL_TICKS == 0) {
                        var pulse = activeTicks <= 20 ? SkillSounds.ADIABATIC_COMPRESSION_LOW : activeTicks <= 40 ? SkillSounds.ADIABATIC_COMPRESSION_MID : SkillSounds.ADIABATIC_COMPRESSION_HIGH;
                        pulse.play(level, center);
                    }
                var radius = radiusForMilestone(milestone)
                        * AeromanipConfig.rangeMultiplier(
                        player, SkillNames.ADIABATIC_COMPRESSION);
                var targets = AreaEffectTargets.inSphereByBoundsCenter(
                        level, center, radius, this::canAffect);
                var handled = 0;
                var cap = ProficiencyPolicy.server(player).maxBonusEntitiesPerTick();
                for (var target : targets) {
                    if (handled++ >= cap) break;
                    var handle = projection == null ? null : ProgramProjection.target(player, level, center, target);
                    if (projection != null && handle == null) continue;
                    applySlow(target);
                    if (activeTicks % DAMAGE_INTERVAL_TICKS == 0) {
                        damage(skill, level, target, milestone, handle);
                    }
                }
                damageStacks.entrySet().removeIf(
                        entry -> activeTicks - entry.getValue().lastSeenTick() > DEBUFF_DURATION_TICKS);
                spawnVisual(level, center, radius);
            }

            private boolean canAffect(LivingEntity target) {
                if (target == player || !target.isAlive() || target.isRemoved()) return false;
                if (target instanceof TamableAnimal animal && animal.isOwnedBy(player)) return false;
                return AeromanipTargeting.canAffectNegatively(player, target);
            }

            private void damage(
                    AdiabaticCompression skill,
                    ServerLevel level,
                    LivingEntity target,
                    int milestone, @Nullable ProgramProjection handle
            ) {
                var previous = damageStacks.get(target.getUUID());
                var previousStacks = previous == null
                        || activeTicks - previous.lastSeenTick() > DEBUFF_DURATION_TICKS
                        ? 0
                        : previous.stacks();
                var stacks = nextStackCount(previousStacks);
                damageStacks.put(target.getUUID(), new DamageStack(stacks, activeTicks));
                var baseDamage = AeromanipConfig.skillFloat(
                        player, SkillNames.ADIABATIC_COMPRESSION,
                        "damagePerStack", BASE_DAMAGE_PER_STACK);
                var system = AbilitySystemServer.getSystem(player);
                // The damage pipeline applies the skill's configured damage multiplier centrally.
                var damage = damageForStacks(stacks, baseDamage, milestone)
                        * system.getPlayerDamageMultiplier(player.getUUID());
                var healthPart = 0.0f;
                if (damage > 0.0f && !(target instanceof Player)
                        && !(target instanceof TamableAnimal pet && pet.isTame())) {
                    var last = LAST_HEALTH_BONUS.get(target);
                    if (last == null || target.tickCount - last >= DAMAGE_INTERVAL_TICKS) {
                        healthPart = healthBonus(target.getMaxHealth());
                        LAST_HEALTH_BONUS.put(target, target.tickCount);
                    }
                }
                var source = SkillDamageSource.of(player, skill, DamageTypes.ADIABATIC_COMPRESSION);
                float bonus = healthPart;
                if (handle == null && origin == null) AbilityDamageService.applySource(level, target, source, damage + bonus, bonus);
                else ProgramDamage.hurt(origin, target, source, damage + bonus, bonus, handle, () -> {
                    AbilityDamageService.applySource(level, target, source, damage + bonus, bonus);
                    return true;
                });
            }

            private void spawnVisual(ServerLevel level, Vec3 center, double radius) {
                if (activeTicks % 8 != 0) return;
                AeromanipVfx.field(level, center, Math.max(0.5, radius * 0.82));
                if (activeTicks % 16 == 0) {
                    AeromanipVfx.vortex(level, center, Math.max(0.45, radius * 0.58));
                }
            }

            @Override
            protected void onUnregistered() {
                AbilityCastPresentation.endChargePose(player, SkillCastPoseId.AERO_VORTEX_WEAVE,
                        AdiabaticCompression.class);
                        SkillSounds.ADIABATIC_COMPRESSION_HEAT.stop(player);
                        SkillSounds.ADIABATIC_COMPRESSION_END.play(player);
                usageLease.close();
                ACTIVE.remove(player, this);
            }
        }
    }

    private static void applySlow(LivingEntity target) {
        syncSlowModifier(target.getAttribute(Attributes.MOVEMENT_SPEED), MOVEMENT_SLOW_ID);
        syncSlowModifier(target.getAttribute(Attributes.JUMP_STRENGTH), JUMP_SLOW_ID);
        SLOWED_TARGETS.put(
                target.getUUID(),
                new SlowState(new WeakReference<>(target), serverTicks + DEBUFF_DURATION_TICKS));
    }

    private static void syncSlowModifier(@Nullable AttributeInstance attribute, Identifier id) {
        if (attribute == null) return;
        var current = attribute.getModifier(id);
        var amount = movementModifierAmount();
        if (current != null
                && current.operation() == AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
                && Math.abs(current.amount() - amount) < 1.0e-9) {
            return;
        }
        attribute.addOrUpdateTransientModifier(new AttributeModifier(
                id, amount, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
    }

    private static void removeSlow(LivingEntity target) {
        var movement = target.getAttribute(Attributes.MOVEMENT_SPEED);
        if (movement != null) movement.removeModifier(MOVEMENT_SLOW_ID);
        var jump = target.getAttribute(Attributes.JUMP_STRENGTH);
        if (jump != null) jump.removeModifier(JUMP_SLOW_ID);
    }

    @EventBusSubscriber(modid = AcademyCraft.MOD_ID)
    public static final class Events {
        private Events() {
        }

        @SubscribeEvent
        public static void onServerTick(ServerTickEvent.Post ignored) {
            serverTicks++;
            var iterator = SLOWED_TARGETS.values().iterator();
            while (iterator.hasNext()) {
                var state = iterator.next();
                var target = state.target().get();
                if (target != null && !target.isRemoved() && serverTicks < state.expiresAt()) continue;
                if (target != null) removeSlow(target);
                iterator.remove();
            }
        }
    }

    private record DamageStack(int stacks, int lastSeenTick) {
    }

    private record SlowState(WeakReference<LivingEntity> target, int expiresAt) {
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class StartPacket
            extends Packet<ServerGamePacketListenerImpl, StartPacket> {
        public static final StartPacket INSTANCE = new StartPacket();
        public static final StreamCodec<ByteBuf, StartPacket> CODEC = StreamCodec.unit(INSTANCE);

        private StartPacket() {
        }

        @Override
        public @NonNull PacketType<ServerGamePacketListenerImpl, StartPacket> getPacketType() {
            return PacketTypes.ADIABATIC_COMPRESSION_START.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class StopPacket
            extends Packet<ServerGamePacketListenerImpl, StopPacket> {
        public static final StopPacket INSTANCE = new StopPacket();
        public static final StreamCodec<ByteBuf, StopPacket> CODEC = StreamCodec.unit(INSTANCE);

        private StopPacket() {
        }

        @Override
        public @NonNull PacketType<ServerGamePacketListenerImpl, StopPacket> getPacketType() {
            return PacketTypes.ADIABATIC_COMPRESSION_STOP.get();
        }
    }
}
