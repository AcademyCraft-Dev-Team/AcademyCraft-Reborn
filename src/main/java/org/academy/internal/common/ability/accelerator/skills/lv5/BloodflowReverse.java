package org.academy.internal.common.ability.accelerator.skills.lv5;

import org.academy.api.common.damage.DamageComposition;
import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Direction;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.ability.ClientContext;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.academy.api.client.renderer.TargetSelectionRenderer;
import org.academy.api.client.resources.R;
import org.academy.api.client.util.ClientUtil;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.DevCondition;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.common.damage.MaxHealthDamage;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.common.util.ViewTargetScanner;
import org.academy.api.server.ability.AbilityCastPresentation;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.effect.TimedSkillEffectRuntime;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.ability.aeromanip.targeting.AeromanipTargeting;
import org.academy.internal.common.core.particles.ParticleTypes;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.sounds.SoundEvents;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.List;
import java.util.function.Predicate;

public class BloodflowReverse extends Skill {
    public static final double RANGE_BONUS = 2.0;
    public static final double TARGET_BOX_INFLATE = 0.2;
    public static final double SEARCH_HALF_WIDTH = 0.85;
    public static final double SEARCH_HALF_HEIGHT = 1.15;
    private static final ViewTargetScanner.Shape TARGET_SCAN_SHAPE = ViewTargetScanner.widenedRay(
            SEARCH_HALF_WIDTH,
            SEARCH_HALF_HEIGHT,
            TARGET_BOX_INFLATE,
            TARGET_BOX_INFLATE
    );
    private static final double BLOOD_SPRAY_RANGE = 5.0;
    private static final double BLOOD_SPRAY_SURFACE_OFFSET = 0.015;
    private static final float[] BLOOD_SPRAY_PITCHES = {
            0.0f, 30.0f, 45.0f, 60.0f, 80.0f, -30.0f, -45.0f, -60.0f, -80.0f
    };

    public BloodflowReverse() {
        super(Builder
                .of(AbilityCategories.ACCELERATOR.get())
                .damage()
                .level(AbilityLevel.LEVEL5)
                .energyCost(100_000)
                .cpCost(100)
                .iterationTicks(20)
                .maxStacks(2)
                .dependsOn(Skills.VECTOR_REFLECTION)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL5))
                .devCondition(new DevCondition.DependencyCondition("Vector Reflection", "academy:vector_reflection"))
        );
    }

    public static double targetRange(LivingEntity observer, double additionalRange) {
        var reach = observer.getAttribute(Attributes.ENTITY_INTERACTION_RANGE);
        return RANGE_BONUS
                + (reach == null ? 0.0 : Math.max(0.0, reach.getValue()))
                + Math.max(0.0, additionalRange);
    }

    public static @Nullable LivingEntity findTarget(
            LivingEntity observer,
            Vec3 eyePosition,
            Vec3 viewDirection,
            double additionalRange
    ) {
        return findTarget(observer, eyePosition, viewDirection, additionalRange, _ -> true);
    }

    public static @Nullable LivingEntity findTarget(
            LivingEntity observer,
            Vec3 eyePosition,
            Vec3 viewDirection,
            double additionalRange,
            Predicate<LivingEntity> candidateFilter
    ) {
        return findTargetWithinRange(
                observer, eyePosition, viewDirection,
                targetRange(observer, additionalRange), candidateFilter);
    }

    /**
     * Scans with an already resolved absolute range. Server call sites pass a
     * {@link Skill#scaledRange} result so the configured range multiplier applies to the
     * whole reach instead of only {@link #targetRange}'s additional-range term.
     */
    public static @Nullable LivingEntity findTargetWithinRange(
            LivingEntity observer,
            Vec3 eyePosition,
            Vec3 viewDirection,
            double range,
            Predicate<LivingEntity> candidateFilter
    ) {
        return ViewTargetScanner.findFirst(
                observer.level(),
                LivingEntity.class,
                eyePosition,
                viewDirection,
                range,
                TARGET_SCAN_SHAPE,
                entity -> entity != observer && entity.isAlive() && !entity.isSpectator()
                        && (!(observer instanceof Player player)
                        || !PvpSetting.shouldPrevent(player, entity))
                        && observer.hasLineOfSight(entity)
                        && candidateFilter.test(entity)
        );
    }

    @Override
    public void initClient() {
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);

        var binding = Client.CONFIG.getMaintainedKeyBinding(Client.KEY_NAME,
                InputSystem.combo(InputSystem.InputType.MOUSE, InputConstants.MOUSE_BUTTON_RIGHT,
                        InputSystem.ANY_ACTION, InputConstants.MOD_ALT)
        );
        AcademyCraftClient.Config.INSTANCE.save();
        InputSystem.addMaintainedKeyBinding(
                Client.KEY_NAME,
                binding,
                _ -> Client.start(),
                _ -> Client.end()
        );
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Client {
        public static final AbilitySystemClient.SkillInfo SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AbilityCategories.ACCELERATOR.get(),
                new AbilitySystemClient.SkillInfo(Skills.BLOODFLOW_REVERSE.get(), List.of(VectorReflection.Client.SKILL_INFO), R.textures.ability.accelerator.skill.bloodflow_reverse.icon, 204, 83)
        );
        public static final String KEY_NAME = SkillNames.BLOODFLOW_REVERSE + "_use";
        public static Config CONFIG = new Config();
        private static @Nullable TargetContext currentContext;

        private static void start() {
            if (ClientUtil.hasScreen()
                    || !AbilitySystemClient.canUseSkill(Skills.BLOODFLOW_REVERSE.get())) {
                return;
            }
            var minecraft = Minecraft.getInstance();
            var player = minecraft.player;
            if (player == null || currentContext != null) return;
            currentContext = new TargetContext(player);
            AbilitySystemClient.registerContext(currentContext);
        }

        private static void end() {
            var context = currentContext;
            if (context == null) return;
            var hasTarget = context.hasTarget();
            context.cleanup();
            if (hasTarget && !ClientUtil.hasScreen()) {
                MisakaNetworkClient.send(ReverseBloodflowPacket.INSTANCE);
            }
        }

        private static final class TargetContext extends ClientContext {
            private final LocalPlayer player;
            private @Nullable LivingEntity target;

            private TargetContext(LocalPlayer player) {
                this.player = player;
                updateTarget(0.0f);
            }

            @SubscribeEvent
            public void onLevelRender(LevelRenderEvent event) {
                if (currentContext != this || player.isRemoved()
                        || ClientUtil.hasScreen()
                        || !AbilitySystemClient.canUseSkill(Skills.BLOODFLOW_REVERSE.get())) {
                    cleanup();
                    return;
                }
                var target = updateTarget(event.getPartialTick());
                if (target == null) return;

                TargetSelectionRenderer.renderEntity(event, this, target,
                        TargetSelectionRenderer.Palette.BLOODFLOW, TargetSelectionRenderer.State.LOCKED);
            }

            private @Nullable LivingEntity updateTarget(float partialTick) {
                target = findTarget(player, partialTick);
                return target;
            }

            private boolean hasTarget() {
                return updateTarget(
                        Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false)
                ) != null;
            }

            private void cleanup() {
                AbilitySystemClient.unregisterContext(this);
                if (currentContext == this) currentContext = null;
            }
        }

        private static @Nullable LivingEntity findTarget(LocalPlayer player, float partialTick) {
            var phase = TemporalEntityPresentation.samplePhase(player, partialTick);
            var eyePosition = TemporalEntityPresentation.sampleEyePosition(player, partialTick, phase);
            return BloodflowReverse.findTarget(
                    player,
                    eyePosition,
                    player.getViewVector(phase),
                    0.0
            );
        }

        public static class Config extends KeyBindingConfig {
            public static final class Action implements TypeHandler<Config> {
                public static final TypeHandler<Config> INSTANCE = new Action();

                private Action() {
                }

                @Override
                public BloodflowReverse.Client.Config getDefault() {
                    return new Config();
                }

                @Override
                public Class<Config> getTypeClass() {
                    return Config.class;
                }
            }
        }
    }

    public static final class Server {
        private static final MaxHealthDamage DAMAGE = MaxHealthDamage.rebalance(0.0f, 1.0f);
        private static final String EFFECT_KEY = "bloodflow_reverse_level";

        public static float calculateDamage(float maxHealth) {
            return calculateDamage(maxHealth, 1.0f);
        }

        public static float calculateDamage(float maxHealth, float multiplier) {
            return DAMAGE.calculate(maxHealth, multiplier);
        }

        @SubscribePacket
        public static void onAction(ReverseBloodflowPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            var target = findTarget(player);
            if (target == null) return;
            Skills.BLOODFLOW_REVERSE.get().executeActive(
                    player,
                    context -> Math.max(
                            100.0f,
                            context.system().getPlayerMaxCP(player.getUUID()) * 0.2f
                    ),
                    (ctx, actualCost) -> applyHit(player, target, Skills.BLOODFLOW_REVERSE.get().getEffectiveProficiencyMilestone(player)));
        }

        public static void applyHit(LivingEntity actor, LivingEntity target, int milestone) {
            var multiplier = actor instanceof ServerPlayer player
                    ? AbilitySystemServer.getSystem(player).getPlayerDamageMultiplier(player.getUUID()) : 1.0f;
            applyHit(actor, target, milestone, multiplier);
        }

        public static void applyHit(LivingEntity actor, LivingEntity target, int milestone, float multiplier) {
            if (!(actor.level() instanceof ServerLevel level) || !target.isAlive()
                    || target.isRemoved() || target.level() != level) return;
            var newStacks = getBloodflowStacks(target) + 1;
            var amplifier = Math.min(newStacks - 1, 4);
            var skill = Skills.BLOODFLOW_REVERSE.get();
            var duration = milestone >= 2 ? 250 : 200;
            float maximum = target.getMaxHealth();
            // Unbounded vitality has no finite percentage component; keep the skill's flat damage.
            float boundedMaximum = Float.isFinite(maximum) ? Math.max(0, maximum) : 0;
            var damage = calculateDamage(boundedMaximum, multiplier);
            var source = SkillDamageSource.of(actor, skill, DamageTypes.VEC);
            var damaged = DamageComposition.withMaximumHealthPart(
                    target, source, boundedMaximum * DAMAGE.maxHealthRatio(),
                    () -> SkillDamageUtil.applyVerifiedTrueHealth(target, source, damage));
            if (!damaged) return;
            AbilityCastPresentation.triggerPose(actor, SkillCastPoseId.VECTOR_PALM_SNAP, 9);

            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, duration, amplifier));
            target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, duration, amplifier));
            target.addEffect(new MobEffectInstance(MobEffects.MINING_FATIGUE, duration, amplifier));
            level.sendParticles(ParticleTypes.BLOOD_SPLASH.get(), target.getX(), target.getY(0.6), target.getZ(),
                    12, 0.4, 0.55, 0.4, 0.12);
            spawnSurfaceBloodSprays(level, actor, target);
            level.playSound(null, actor.getX(), actor.getY(), actor.getZ(),
                    SoundEvents.BLOODFLOW_REVERSE.get(), SoundSource.AMBIENT, 1.0f, 1.0f);
            setBloodflowStacks(target, newStacks);
            if (milestone >= 3) {
                var reduction = target instanceof Player || AeromanipTargeting.isBoss(target) ? .25f : .5f;
                TimedSkillEffectRuntime.put(actor, target.getUUID(), skill, "healing_reduction", 200, reduction);
            }
        }

        private static void spawnSurfaceBloodSprays(ServerLevel level, LivingEntity player, LivingEntity target) {
            var origin = new Vec3(target.getX(), target.getY(0.6), target.getZ());
            for (var pitch : BLOOD_SPRAY_PITCHES) {
                var yaw = player.getYRot() + level.getRandom().nextFloat() * 40.0f - 20.0f;
                var direction = Vec3.directionFromRotation(pitch, yaw).normalize();
                var from = origin.subtract(direction.scale(0.5));
                var to = origin.add(direction.scale(BLOOD_SPRAY_RANGE));
                var hit = level.clip(new ClipContext(
                        from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, target
                ));
                if (hit.getType() != HitResult.Type.BLOCK) continue;

                var face = hit.getDirection();
                var normal = new Vec3(face.getStepX(), face.getStepY(), face.getStepZ());
                var position = hit.getLocation().add(normal.scale(BLOOD_SPRAY_SURFACE_OFFSET));
                var particle = face.getAxis().isVertical()
                        ? ParticleTypes.BLOOD_SPRAY_GROUND.get()
                        : ParticleTypes.BLOOD_SPRAY_WALL.get();
                var count = 2 + level.getRandom().nextInt(2);
                for (var i = 0; i < count; i++) {
                    var markPosition = position.add(randomSurfaceOffset(level, face));
                    level.sendParticles(particle, markPosition.x, markPosition.y, markPosition.z,
                            0, normal.x, normal.y, normal.z, 1.0);
                }
            }
        }

        private static Vec3 randomSurfaceOffset(ServerLevel level, Direction face) {
            var first = (level.getRandom().nextDouble() - 0.5) * 0.18;
            var second = (level.getRandom().nextDouble() - 0.5) * 0.18;
            return switch (face.getAxis()) {
                case X -> new Vec3(0.0, first, second);
                case Y -> new Vec3(first, 0.0, second);
                case Z -> new Vec3(first, second, 0.0);
            };
        }

        private static @Nullable LivingEntity findTarget(ServerPlayer player) {
            var skill = Skills.BLOODFLOW_REVERSE.get();
            var additionalRange = skill.hasProficiencyMilestone(player, 2)
                    ? 4.0 : 0.0;
            var range = skill.scaledRange(player,
                    BloodflowReverse.targetRange(player, additionalRange));
            return BloodflowReverse.findTargetWithinRange(
                    player,
                    player.getEyePosition(),
                    player.getLookAngle(),
                    range,
                    _ -> true
            );
        }

        private static int getBloodflowStacks(LivingEntity entity) {
            var data = entity.getPersistentData();
            if (data.contains(EFFECT_KEY)) {
                var val = data.getInt(EFFECT_KEY);
                if (val.isPresent()) return val.get();
            }
            return 0;
        }

        private static void setBloodflowStacks(LivingEntity entity, int stacks) {
            var data = entity.getPersistentData();
            data.putInt(EFFECT_KEY, stacks);
        }

        public static float adjustHealing(LivingEntity entity, float amount) {
            if (entity == null || !(amount > 0.0f) || entity.level().isClientSide()) return amount;
            var reduction = TimedSkillEffectRuntime.maxValueForTarget(
                    entity.getUUID(),
                    Skills.BLOODFLOW_REVERSE.get(),
                    "healing_reduction",
                    entity.level().getGameTime()
            );
            reduction = Math.max(reduction, TimedSkillEffectRuntime.maxValueForTarget(
                    entity.getUUID(),
                    Skills.CROSSING_THE_ABYSS.get(),
                    "healing_reduction",
                    entity.level().getGameTime()
            ));
            return amount * (1.0f - Math.clamp(reduction, 0.0f, 1.0f));
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class ReverseBloodflowPacket extends Packet<ServerGamePacketListenerImpl, ReverseBloodflowPacket> {
        public static final ReverseBloodflowPacket INSTANCE = new ReverseBloodflowPacket();
        public static final StreamCodec<ByteBuf, ReverseBloodflowPacket> CODEC = StreamCodec.unit(INSTANCE);

        private ReverseBloodflowPacket() {
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, ReverseBloodflowPacket> getPacketType() {
            return PacketTypes.REVERSE_BLOODFLOW.get();
        }
    }
}
