package org.academy.internal.common.ability.accelerator.skills.lv3;

import org.academy.api.common.ability.sovereignty.ControlSovereignty;
import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.academy.AcademyCraft;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.config.SkillSettingsRegistry;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.resources.R;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.DevCondition;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.SkillProficiencyProfile;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.server.ability.AbilitySoundFeedback;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.sounds.SoundEvents;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.reflection.VectorDefenseProficiency;
import org.academy.internal.common.ability.accelerator.reflection.VectorHealthLedger;
import org.academy.internal.common.ability.accelerator.reflection.compat.*;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.world.damagesource.VectorRedirectedDamageSourceInfo;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.util.Mth;

public class VectorDeviation extends Skill {
    private static final double INTERCEPT_MARGIN = 1.0;
    private static final double COS_60 = 0.5;
    private static final double SIN_60 = 0.8660254037844386;
    private static final double MAX_REFRACTION_VERTICAL_COMPONENT = 0.5;

    public VectorDeviation() {
        super(Builder
                .of(AbilityCategories.ACCELERATOR.get())
                .level(AbilityLevel.LEVEL3)
                .energyCost(10_000)
                .passive()
                .initiallyDisabled()
                .maintenanceCost(40)
                .iterationTicks(10)
                .proficiencyProfile(SkillProficiencyProfile.builder()
                        .iterationTicks(10, 10, 10, 5)
                        .build())
                .maxStacks(NO_STACK_LIMIT)
                .dependsOn(Skills.KINETIC_ENERGY_APPLIED)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL3))
                .devCondition(new DevCondition.DependencyCondition(
                        "Kinetic Energy Applied", "academy:kinetic_energy_applied"))
        );
    }

    public static Vec3 refractedDirection(Vec3 viewDirection, Vec3 incomingDirection) {
        var view = normalizeOrZero(viewDirection);
        var incoming = normalizeOrZero(incomingDirection);
        if (view == Vec3.ZERO || incoming == Vec3.ZERO) return Vec3.ZERO;

        var tangent = incoming.subtract(view.scale(incoming.dot(view)));
        if (tangent.lengthSqr() < 1.0E-8) {
            tangent = view.cross(new Vec3(0.0, 1.0, 0.0));
            if (tangent.lengthSqr() < 1.0E-8) {
                tangent = view.cross(new Vec3(1.0, 0.0, 0.0));
            }
        }
        tangent = tangent.normalize();
        var rawDirection = view.scale(COS_60).add(tangent.scale(SIN_60)).normalize();
        return projectToUpwardElevationBand(rawDirection, view, incoming);
    }

    private static Vec3 projectToUpwardElevationBand(
            Vec3 direction,
            Vec3 viewDirection,
            Vec3 incomingDirection
    ) {
        var clampedY = Mth.clamp(direction.y, 0.0, MAX_REFRACTION_VERTICAL_COMPONENT);
        var horizontal = new Vec3(direction.x, 0.0, direction.z);
        if (horizontal.lengthSqr() < 1.0E-8) {
            horizontal = horizontalOrZero(viewDirection);
        }
        if (horizontal.lengthSqr() < 1.0E-8) {
            horizontal = horizontalOrZero(incomingDirection);
        }
        if (horizontal.lengthSqr() < 1.0E-8) {
            horizontal = new Vec3(0.0, 0.0, 1.0);
        }
        var horizontalLength = Mth.sqrt((float) (Math.max(0.0, 1.0 - clampedY * clampedY)));
        return horizontal.normalize().scale(horizontalLength).add(0.0, clampedY, 0.0);
    }

    private static Vec3 horizontalOrZero(@Nullable Vec3 direction) {
        if (direction == null) return Vec3.ZERO;
        var horizontal = new Vec3(direction.x, 0.0, direction.z);
        return horizontal.lengthSqr() < 1.0E-8 ? Vec3.ZERO : horizontal.normalize();
    }

    private static Vec3 normalizeOrZero(@Nullable Vec3 value) {
        if (value == null || !Double.isFinite(value.lengthSqr()) || value.lengthSqr() < 1.0E-8) {
            return Vec3.ZERO;
        }
        return value.normalize();
    }

    @Override
    public void initClient() {
        VectorRedirectEffectPacket.initClient();
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        Client.registerSettings();

        InputSystem.addKeyBinding(Client.KEY_NAME_TOGGLE, Client.CONFIG.getKeyBinding(Client.KEY_NAME_TOGGLE,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_R,
                        InputConstants.PRESS, InputConstants.MOD_CONTROL)
        ), ctx -> Client.onToggle());
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Client {
        public static final AbilitySystemClient.SkillInfo SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AbilityCategories.ACCELERATOR.get(),
                new AbilitySystemClient.SkillInfo(Skills.VECTOR_DEVIATION.get(), List.of(), R.textures.ability.accelerator.skill.vector_deviation.icon, 145, 53)
        );
        public static final String KEY_NAME_TOGGLE = SkillNames.VECTOR_DEVIATION + "_toggle";
        public static Config CONFIG = new Config();
        private static boolean settingsRegistered;

        private static void registerSettings() {
            if (settingsRegistered) return;
            settingsRegistered = true;
            SkillSettingsRegistry.INSTANCE.register(
                    Skills.VECTOR_DEVIATION.get(),
                    new SkillSettingsRegistry.Module(
                            "distortion_ring",
                            "",
                            List.of(new SkillSettingsRegistry.Toggle(
                                    "first_person_distortion_ring",
                                    "app.academy.skill_settings.advanced.vector_deviation_first_person_distortion_ring",
                                    () -> CONFIG.isFirstPersonDistortionRingVisible(),
                                    enabled -> {
                                        CONFIG.setFirstPersonDistortionRingVisible(enabled);
                                        AcademyCraftClient.Config.INSTANCE.save();
                                    }
                            ))
                    )
            );
        }

        public static void onToggle() {
            if (!AbilitySystemClient.beginToggleRequest(Skills.VECTOR_DEVIATION.get())) return;
            MisakaNetworkClient.send(TogglePacket.INSTANCE);
        }

        public static class Config extends KeyBindingConfig {
            private boolean firstPersonDistortionRingVisible = true;

            public boolean isFirstPersonDistortionRingVisible() {
                return firstPersonDistortionRingVisible;
            }

            public void setFirstPersonDistortionRingVisible(boolean visible) {
                firstPersonDistortionRingVisible = visible;
            }

            public static final class Action implements TypeHandler<Config> {
                public static final TypeHandler<Config> INSTANCE = new Action();

                private Action() {
                }

                @Override
                public VectorDeviation.Client.Config getDefault() {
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
        public static void playDeviationSound(ServerPlayer player) {
            AbilitySoundFeedback.playThrottled(player, "academy:vector_deviation", 10,
                    SoundEvents.VECTOR_REFLECTION.get(), SoundSource.PLAYERS, 1.0f, 1.0f);
        }

        private static final float[] DAMAGE_REDUCTION_BY_MILESTONE = {0.5f, 0.7f, 0.9f};
        private static final ThreadLocal<Integer> HEALTH_WRITE_LIMIT_BYPASS =
                ThreadLocal.withInitial(() -> 0);
        private static final ThreadLocal<@Nullable Deque<HealthReductionContext>> HEALTH_REDUCTION_CONTEXT =
                new ThreadLocal<>();

        @SubscribePacket
        public static void handleToggle(TogglePacket packet) {
            var player = packet.getPacketListener().getPlayer();
            var skill = Skills.VECTOR_DEVIATION.get();
            if (!skill.isEnabled(player)) {
                VectorReflection.Server.forceDeactivate(player);
            }
            skill.toggle(player);
            if (!skill.isEnabled(player)) {
                clearState(player);
                VectorReflection.Server.clearProtection(player);
            } else {
                ControlSovereignty.maintain(player, skill.getKey(), isActive(player));
                VectorReflection.Server.purgeProtectedEffects(player);
            }
        }

        public static boolean isActive(ServerPlayer player) {
            var system = AbilitySystemServer.getSystem(player);
            return canMaintain(player)
                    && !VectorReflection.Server.canMaintainLinearReflectionLease(player)
                    && (system.isPlayerSkillDebugMode(player.getUUID())
                    || !VectorReflection.Server.isComputingPowerDepleted(
                    system.getPlayerAvailableCP(player.getUUID())));
        }

        public static boolean canMaintain(@Nullable ServerPlayer player) {
            return player != null
                    && player.connection != null
                    && !player.isSpectator()
                    && Skills.VECTOR_DEVIATION.get().isEnabled(player);
        }

        public static boolean usesFullHealthProtection(ServerPlayer player) {
            return isActive(player)
                    && VectorDefenseProficiency.effectiveMilestone(
                    player, Skills.VECTOR_DEVIATION.get()) >= 3;
        }

        public static boolean usesPartialHealthProtection(ServerPlayer player) {
            return isActive(player) && !usesFullHealthProtection(player);
        }

        static float damageReductionForMilestone(int milestone) {
            return DAMAGE_REDUCTION_BY_MILESTONE[Math.clamp(milestone, 0, 2)];
        }

        static float limitNegativeHealthChange(float currentHealth, float requestedHealth,
                                               int milestone) {
            if (!Float.isFinite(currentHealth)) return requestedHealth;
            if (!Float.isFinite(requestedHealth)) return currentHealth;
            if (requestedHealth >= currentHealth || milestone >= 3) return requestedHealth;
            var damage = currentHealth - requestedHealth;
            var remainingDamage = damage * (1.0f - damageReductionForMilestone(milestone));
            return Math.max(0.0f, currentHealth - remainingDamage);
        }

        static boolean passesLowProficiencyRefractionRoll(float roll) {
            return Float.isFinite(roll) && roll >= 0.0f && roll < 0.5f;
        }

        public static float limitHealthWrite(ServerPlayer player, float currentHealth,
                                             float requestedHealth) {
            if (HEALTH_WRITE_LIMIT_BYPASS.get() > 0
                    || !usesPartialHealthProtection(player)
                    || VectorHealthLedger.isAuthorizedWrite(player)) {
                return requestedHealth;
            }
            var limitedHealth = limitNegativeHealthChange(
                    currentHealth,
                    requestedHealth,
                    VectorDefenseProficiency.effectiveMilestone(
                            player, Skills.VECTOR_DEVIATION.get())
            );
            if (Float.isFinite(requestedHealth) && limitedHealth > requestedHealth) {
                emitHealthReductionFeedback(player, currentHealthReductionSource(player));
            }
            return limitedHealth;
        }

        public static void pushHealthReductionContext(ServerPlayer player, @Nullable DamageSource source) {
            if (!usesPartialHealthProtection(player) || source == null) return;
            var contexts = HEALTH_REDUCTION_CONTEXT.get();
            if (contexts == null) {
                contexts = new ArrayDeque<>();
                HEALTH_REDUCTION_CONTEXT.set(contexts);
            }
            contexts.push(new HealthReductionContext(player.getUUID(), source));
        }

        public static void popHealthReductionContext(@Nullable ServerPlayer player, @Nullable DamageSource source) {
            if (player == null || source == null) return;
            var contexts = HEALTH_REDUCTION_CONTEXT.get();
            if (contexts == null) return;
            var context = contexts.peek();
            if (context != null && context.playerId.equals(player.getUUID())
                    && context.source == source) {
                contexts.pop();
            }
            if (contexts.isEmpty()) HEALTH_REDUCTION_CONTEXT.remove();
        }

        private static @Nullable DamageSource currentHealthReductionSource(@Nullable ServerPlayer player) {
            if (player == null) return null;
            var contexts = HEALTH_REDUCTION_CONTEXT.get();
            if (contexts == null) return null;
            for (var context : contexts) {
                if (context.playerId.equals(player.getUUID())) return context.source;
            }
            return null;
        }

        private static void emitHealthReductionFeedback(ServerPlayer player, @Nullable DamageSource source) {
            var incoming = source == null
                    ? player.getLookAngle().scale(-1.0)
                    : VectorAttackAttributionResolver.resolve(player, source)
                    .effectDirection().scale(-1.0);
            if (normalizeOrZero(incoming) == Vec3.ZERO) incoming = player.getLookAngle().scale(-1.0);
            var direction = refractedDirection(player.getLookAngle(), incoming);
            if (normalizeOrZero(direction) == Vec3.ZERO) direction = player.getLookAngle();
            var position = player.getBoundingBox().getCenter();
            if (source != null) {
                VectorEnvironmentalFeedbackController.emitRefraction(
                        player,
                        source,
                        VectorAttackFingerprint.computeLeaseKey(player.getId(), source, incoming),
                        direction,
                        position
                );
                return;
            }
            VectorCompatibilityEffectLimiter.emit(
                    player,
                    0x564543544F525F44L,
                    direction,
                    position,
                    VectorRedirectKind.REFRACTION
            );
        }

        public static <T> T runWithHealthWriteLimitBypassed(Supplier<T> action) {
            var depth = HEALTH_WRITE_LIMIT_BYPASS.get();
            HEALTH_WRITE_LIMIT_BYPASS.set(depth + 1);
            try {
                return action.get();
            } finally {
                if (depth == 0) HEALTH_WRITE_LIMIT_BYPASS.remove();
                else HEALTH_WRITE_LIMIT_BYPASS.set(depth);
            }
        }

        public static void forceDeactivate(@Nullable ServerPlayer player) {
            if (player == null) return;
            var skill = Skills.VECTOR_DEVIATION.get();
            var data = skill.getRuntimeData(player).orElse(null);
            if (data != null && data.isEnabled()) {
                var system = AbilitySystemServer.getSystem(player);
                system.toggleSkill(player.getUUID(), skill.getKeyString());
                system.releaseMaintenanceOccupation(player.getUUID(), skill.getKeyString());
            }
            clearState(player);
            if (!VectorReflection.Server.isActive(player)) {
                VectorReflection.Server.clearProtection(player);
            }
        }

        private static void clearState(ServerPlayer player) {
            ControlSovereignty.maintain(player, Skills.VECTOR_DEVIATION.get().getKey(), false);
            VectorContinuousInterceptionLeases.clear(player);
            VectorInterceptionTickets.clear(player);
            VectorCompatibilityEffectLimiter.clear(player);
            VectorDefenseFeedbackTickets.clear(player);
        }

        public static boolean canRefractSource(@Nullable ServerPlayer player, @Nullable DamageSource source) {
            if (player == null || source == null
                    || VectorRedirectedDamageSourceInfo.isRedirected(source)) return false;
            var direct = source.getDirectEntity();
            if (source.getEntity() == player || direct == player) return false;
            if (direct instanceof Projectile projectile
                    && VectorProjectileRedirects.isRedirected(projectile)) return false;
            return !VectorMotionRedirects.isRedirected(direct);
        }

        public static boolean tryAbsorbDamage(
                ServerPlayer player,
                DamageSource source,
                float incomingDamage
        ) {
            return applyPartialReduction(player, source, incomingDamage).status()
                    == VectorIncomingDamageResult.Status.FULL_REDIRECT;
        }

        public static VectorIncomingDamageResult applyPartialReduction(
                ServerPlayer player,
                DamageSource source,
                float incomingDamage
        ) {
            if (!isActive(player)
                    || VectorReflection.Server.canMaintainLinearReflectionLease(player)
                    || !canRefractSource(player, source)
                    || !(incomingDamage > 0.0f)
                    || !Float.isFinite(incomingDamage)) {
                return VectorIncomingDamageResult.passThrough(incomingDamage);
            }
            var fullProtection = usesFullHealthProtection(player);
            if (!fullProtection && !passesLowProficiencyRefractionRoll(
                    player.getRandom().nextFloat())) {
                return VectorIncomingDamageResult.passThrough(incomingDamage);
            }
            var skill = Skills.VECTOR_DEVIATION.get();
            var system = AbilitySystemServer.getSystem(player);
            var result = VectorDefenseProficiency.calculate(
                    incomingDamage,
                    system.getPlayerAvailableCP(player.getUUID()),
                    system.getPlayerMaxCP(player.getUUID()),
                    system.getPlayerCalculationIntensity(player.getUUID()),
                    VectorDefenseProficiency.effectiveMilestone(player, skill),
                    system.getPlayerMaxCP(player.getUUID()) * 0.01f,
                    system.isPlayerSkillDebugMode(player.getUUID())
            );
            if (!(result.processedDamage() > 0.0f)) {
                return VectorIncomingDamageResult.passThrough(incomingDamage);
            }
            var attribution = VectorAttackAttributionResolver.resolve(player, source);
            var incoming = attribution.effectDirection().scale(-1.0);
            if (normalizeOrZero(incoming) == Vec3.ZERO) incoming = player.getLookAngle().scale(-1.0);
            var direction = refractedDirection(player.getLookAngle(), incoming);
            if (normalizeOrZero(direction) == Vec3.ZERO) direction = player.getLookAngle();
            var mirrorPoint = player.getBoundingBox().getCenter();
            var finalDirection = direction;
            var effectKey = VectorAttackFingerprint.computeLeaseKey(
                    player.getId(), source, incoming);
            var budgetedCost = VectorDefenseCpBudget.limitBaseCost(
                    player, VectorDefenseCpBudget.Channel.DAMAGE, result.baseCpCost());
            var executed = skill.executeContinuous(
                    player,
                    _ -> budgetedCost,
                    (_, actualCost) -> {
                        VectorDefenseCpBudget.record(
                                player, VectorDefenseCpBudget.Channel.DAMAGE, actualCost);
                        VectorEnvironmentalFeedbackController.emitRefraction(
                                player,
                                source,
                                effectKey,
                                finalDirection,
                                mirrorPoint
                        );
                    },
                    true
            );
            if (!executed) return VectorIncomingDamageResult.passThrough(incomingDamage);
            VectorReflection.Server.deactivateAfterVectorChargeIfNeeded(player);
            player.invulnerableTime = 0;
            if (result.isFull()) {
                VectorDefenseFeedbackTickets.commitFull(player, source);
                return VectorIncomingDamageResult.fullRedirect();
            }
            return VectorIncomingDamageResult.partial(result.remainingDamage());
        }

        private record HealthReductionContext(UUID playerId, DamageSource source) {
        }

        public static boolean absorbAnomalousDamage(
                ServerPlayer player,
                DamageSource source,
                float incomingDamage
        ) {
            if (!VectorIncomingDamageCoordinator.isAnomalousDamage(incomingDamage)
                    || !isActive(player)
                    || !usesFullHealthProtection(player)
                    || VectorReflection.Server.canMaintainLinearReflectionLease(player)
                    || !canRefractSource(player, source)) {
                return false;
            }
            var attribution = VectorAttackAttributionResolver.resolve(player, source);
            var incoming = attribution.effectDirection().scale(-1.0);
            if (normalizeOrZero(incoming) == Vec3.ZERO) incoming = player.getLookAngle().scale(-1.0);
            var direction = refractedDirection(player.getLookAngle(), incoming);
            if (normalizeOrZero(direction) == Vec3.ZERO) direction = player.getLookAngle();
            var effectKey = VectorAttackFingerprint.computeLeaseKey(
                    player.getId(), source, incoming);
            VectorEnvironmentalFeedbackController.emitRefraction(
                    player,
                    source,
                    effectKey,
                    direction,
                    player.getBoundingBox().getCenter()
            );
            player.invulnerableTime = 0;
            VectorDefenseFeedbackTickets.commitFull(player, source);
            return true;
        }

        public static boolean tryRefractLinearAttack(
                ServerPlayer player,
                float incomingDamage,
                Vec3 mirrorPoint,
                Vec3 incomingDirection
        ) {
            return tryRefractLinearAttack(player, incomingDamage, mirrorPoint, incomingDirection, true);
        }

        public static boolean tryRefractLinearAttack(
                ServerPlayer player,
                float incomingDamage,
                Vec3 mirrorPoint,
                Vec3 incomingDirection,
                boolean emitFeedback
        ) {
            if (!isActive(player)
                    || !usesFullHealthProtection(player)
                    || VectorReflection.Server.canMaintainLinearReflectionLease(player)
                    || !(incomingDamage > 0.0f)
                    || !Float.isFinite(incomingDamage)
                    || !isFiniteVector(mirrorPoint)
                    || normalizeOrZero(incomingDirection) == Vec3.ZERO) {
                return false;
            }
            var skill = Skills.VECTOR_DEVIATION.get();
            var system = AbilitySystemServer.getSystem(player);
            var result = VectorDefenseProficiency.calculate(
                    incomingDamage,
                    system.getPlayerAvailableCP(player.getUUID()),
                    system.getPlayerMaxCP(player.getUUID()),
                    system.getPlayerCalculationIntensity(player.getUUID()),
                    VectorDefenseProficiency.effectiveMilestone(player, skill),
                    system.getPlayerMaxCP(player.getUUID()) * 0.01f,
                    system.isPlayerSkillDebugMode(player.getUUID())
            );
            if (!result.isFull()) return false;
            var budgetedCost = VectorDefenseCpBudget.limitBaseCost(
                    player, VectorDefenseCpBudget.Channel.DAMAGE, result.baseCpCost());
            var executed = skill.executeContinuous(
                    player,
                    _ -> budgetedCost,
                    (_, actualCost) -> {
                        VectorDefenseCpBudget.record(
                                player, VectorDefenseCpBudget.Channel.DAMAGE, actualCost);
                        if (emitFeedback) {
                            var direction = refractedDirection(player.getLookAngle(), incomingDirection);
                            VectorReflection.Server.spawnGlowCircle(
                                    player, direction, mirrorPoint);
                            playDeviationSound(player);
                        }
                    },
                    true
            );
            if (executed) VectorReflection.Server.deactivateAfterVectorChargeIfNeeded(player);
            return executed;
        }

        public static boolean tryProtectForcedMovement(ServerPlayer player) {
            if (!isActive(player)) return false;
            var skill = Skills.VECTOR_DEVIATION.get();
            var executed = skill.executeContinuous(
                    player,
                    _ -> VectorReflection.Server.projectileReflectionCost(0.0),
                    (_, _) -> playDeviationSound(player),
                    true
            );
            if (executed) VectorReflection.Server.deactivateAfterVectorChargeIfNeeded(player);
            return executed;
        }

        private static boolean isFiniteVector(@Nullable Vec3 value) {
            return value != null
                    && Double.isFinite(value.x)
                    && Double.isFinite(value.y)
                    && Double.isFinite(value.z);
        }

        public static boolean shouldRefractProjectileFor(ServerPlayer player, @Nullable Projectile projectile) {
            if (!isActive(player)
                    || VectorReflection.Server.canMaintainLinearReflectionLease(player)
                    || projectile == null
                    || projectile.isRemoved()
                    || VectorProjectileRedirects.isRedirected(projectile)) {
                return false;
            }
            var owner = projectile.getOwner();
            if (owner == player || owner != null && owner.getUUID().equals(player.getUUID())) return false;
            var velocity = projectile.getDeltaMovement();
            if (normalizeOrZero(velocity) == Vec3.ZERO) return false;
            var toPlayer = player.getBoundingBox().getCenter().subtract(projectile.position());
            return toPlayer.lengthSqr() <= 1.0E-8 || velocity.dot(toPlayer) > 0.0;
        }

        public static boolean refractProjectile(ServerPlayer player, Projectile projectile) {
            if (!shouldRefractProjectileFor(player, projectile)) return false;
            var speed = projectile.getDeltaMovement().length();
            if (!Double.isFinite(speed)) return false;
            var refracted = refractedDirection(player.getLookAngle(), projectile.getDeltaMovement())
                    .scale(Math.max(speed, 1.5) * 1.2);
            if (normalizeOrZero(refracted) == Vec3.ZERO) return false;
            var previousOwner = projectile.getOwner();

            var skill = Skills.VECTOR_DEVIATION.get();
            var budgetedCost = VectorDefenseCpBudget.limitBaseCost(
                    player,
                    VectorDefenseCpBudget.Channel.PROJECTILE,
                    Math.max(1.0f, (float) speed)
            );
            var executed = skill.executeContinuous(player, _ -> budgetedCost, (_, actualCost) -> {
                VectorDefenseCpBudget.record(
                        player, VectorDefenseCpBudget.Channel.PROJECTILE, actualCost);
                VectorProjectileRedirects.mark(projectile, player, VectorRedirectKind.REFRACTION);
                projectile.setOwner(player);
                var pushDistance = Math.max(player.getBbWidth(), 0.75) + 0.5;
                projectile.setPos(player.getBoundingBox().getCenter()
                        .add(refracted.normalize().scale(pushDistance)));
                VectorProjectileStateAdapter.applyRedirect(projectile, refracted, previousOwner);
                VectorReflection.Server.spawnGlowCircle(
                        player, refracted, projectile.position());
                playDeviationSound(player);
            }, true);
            if (executed) VectorReflection.Server.deactivateAfterVectorChargeIfNeeded(player);
            return executed;
        }
    }

    @EventBusSubscriber(modid = AcademyCraft.MOD_ID)
    public static final class Events {
        @SubscribeEvent
        public static void onPlayerTick(PlayerTickEvent.Post event) {
            if (!(event.getEntity() instanceof ServerPlayer player)) return;
            var skill = Skills.VECTOR_DEVIATION.get();
            if (!skill.isEnabled(player)) {
                ControlSovereignty.maintain(player, skill.getKey(), false);
                return;
            }
            if (!AbilitySystemServer.getSystem(player).ensurePermanentOccupation(
                    player.getUUID(), skill.getMaintenanceCost(player), skill)) {
                Server.forceDeactivate(player);
                return;
            }
            if (!Server.isActive(player)
                    || VectorReflection.Server.canMaintainLinearReflectionLease(player)) {
                Server.forceDeactivate(player);
                return;
            }
            ControlSovereignty.maintain(player, skill.getKey(), true);
            VectorReflection.Server.maintainProtection(player);
            var box = player.getBoundingBox().inflate(INTERCEPT_MARGIN);
            for (var projectile : player.level().getEntitiesOfClass(Projectile.class, box, Entity::isAlive)) {
                if (VectorProjectileInterceptionService.intercept(player, projectile)) break;
            }
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class TogglePacket extends Packet<ServerGamePacketListenerImpl, TogglePacket> {
        public static final TogglePacket INSTANCE = new TogglePacket();
        public static final StreamCodec<ByteBuf, TogglePacket> CODEC = StreamCodec.unit(INSTANCE);

        private TogglePacket() {
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, TogglePacket> getPacketType() {
            return PacketTypes.VECTOR_DEVIATION_TOGGLE.get();
        }
    }
}
