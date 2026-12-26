package org.academy.internal.common.ability.aeromanip.skills.lv3;

import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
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
import org.academy.api.common.ability.SkillProficiencyProfile;
import org.academy.api.server.ability.AbilityCastPresentation;
import org.academy.api.server.ability.SkillTuning;
import org.academy.internal.common.ability.level0.skills.OutputControl;
import org.academy.internal.common.ability.aeromanip.charge.AeromanipChargeSync;
import org.academy.api.common.damage.AbilityHitEffects;
import org.academy.api.common.damage.DamageComposition;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.effect.CutPlane;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.common.util.LevelUtil;
import org.academy.api.common.util.ViewTargetScanner;
import org.academy.api.server.ability.AbilityBlockDrops;
import org.academy.api.common.structure.upgrade.StructureCutDamage;
import org.academy.api.common.structure.upgrade.StructureDamage;
import org.academy.api.common.structure.upgrade.StructureDamages;
import org.academy.api.common.structure.upgrade.StructureOperation;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.WorldBlockTargets;
import org.academy.api.server.effect.EntityCutEffects;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.program.ProgramPowerScale;
import org.academy.internal.common.ability.program.ProgramProjection;
import org.academy.internal.common.ability.effect.TimedSkillEffectRuntime;
import org.academy.internal.common.ability.aeromanip.config.AeromanipConfig;
import org.academy.internal.common.ability.aeromanip.charge.AeromanipChargeContext;
import org.academy.internal.common.ability.aeromanip.charge.AeromanipChargeTier;
import org.academy.internal.common.ability.aeromanip.targeting.AeromanipTargeting;
import org.academy.internal.common.ability.aeromanip.vfx.AeromanipVfx;
import org.academy.internal.client.ability.aeromanip.AeromanipChargeHud;
import org.academy.internal.common.ability.aeromanip.skills.lv2.PneumaticGrasp;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.sounds.SoundEvents;
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;
import org.jspecify.annotations.NonNull;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

public final class LaminarCutter extends Skill {
    private static final double BLADE_HALF_WIDTH = 2.5;
    private static final double BLADE_HALF_THICKNESS = 0.55;
    private static final double ENTITY_BLADE_HALF_THICKNESS = 0.8;
    private static final Identifier LAMINAR_FRACTURE_ID = AcademyCraft.academy("laminar_fracture");

    public LaminarCutter() {
        super(Builder.of(AbilityCategories.AEROMANIP.get()).damage().level(AbilityLevel.LEVEL3).energyCost(30_000)
                .cpCost(20).iterationTicks(10).maxStacks(20)
                .dependsOn(Skills.PNEUMATIC_GRASP)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL3)));
    }

    @Override
    public void initClient() {
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        var defaultBinding = InputSystem.combo(
                InputSystem.InputType.MOUSE,
                InputConstants.MOUSE_BUTTON_RIGHT,
                InputSystem.ANY_ACTION,
                InputConstants.MOD_ALT);
        var binding = Client.CONFIG.getKeyBindingMigratingDefaults(
                Client.KEY_NAME_CAST,
                defaultBinding,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_V,
                        InputSystem.ANY_ACTION, InputConstants.MOD_ALT));
        if (binding.action() != InputSystem.ANY_ACTION) {
            binding = new InputSystem.KeyCombination(
                    binding.type(), binding.keys(), InputSystem.ANY_ACTION, binding.modifiers(),
                    binding.availableWhenScreen(), binding.unbound());
            Client.CONFIG.setKeyBinding(Client.KEY_NAME_CAST, binding);
            AcademyCraftClient.Config.INSTANCE.save();
        }
        InputSystem.addMaintainedKeyBinding(
                Client.KEY_NAME_CAST, binding, _ -> Client.start(), _ -> Client.stop());
        InputSystem.addKeyBinding(Client.KEY_DOWNGRADE, Client.CONFIG.getKeyBinding(Client.KEY_DOWNGRADE,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_V, InputConstants.PRESS,
                        InputConstants.MOD_ALT | InputConstants.MOD_SHIFT)), _ -> Client.toggleDowngrade());
        AcademyCraftClient.Config.INSTANCE.save();
        Client.SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AbilityCategories.AEROMANIP.get(),
                new AbilitySystemClient.SkillInfo(
                        Skills.LAMINAR_CUTTER.get(),
                        List.of(PneumaticGrasp.Client.SKILL_INFO),
                        R.textures.laminar_cutter_icon, 75, 104));
    }

    @Override
    public void initServer(@NonNull MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Client {
        public static final String KEY_NAME_CAST = SkillNames.LAMINAR_CUTTER + "_cast";
        public static final String KEY_DOWNGRADE = SkillNames.LAMINAR_CUTTER + "_downgrade";
        public static AbilitySystemClient.SkillInfo SKILL_INFO;
        public static Config CONFIG = new Config();

        private static void start() {
            if (AbilitySystemClient.canUseSkill(Skills.LAMINAR_CUTTER.get())) {
                AeromanipChargeHud.begin(Skills.LAMINAR_CUTTER.get());
                MisakaNetworkClient.send(new StartPacket(CONFIG.downgrade));
            }
        }

        private static void toggleDowngrade() {
            if (!AbilitySystemClient.canUseSkill(Skills.LAMINAR_CUTTER.get())) return;
            CONFIG.downgrade = !CONFIG.downgrade;
            AcademyCraftClient.Config.INSTANCE.save();
            var player = net.minecraft.client.Minecraft.getInstance().player;
            if (player != null) player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable(
                    CONFIG.downgrade ? "message.academy.aeromanip.downgrade_enabled"
                            : "message.academy.aeromanip.downgrade_disabled"));
        }

        private static void stop() {
            AeromanipChargeHud.end(Skills.LAMINAR_CUTTER.get());
            MisakaNetworkClient.send(StopPacket.INSTANCE);
        }

        public static final class Config extends KeyBindingConfig {
            private boolean downgrade;

            public static final class Action implements TypeHandler<Config> {
                public static final TypeHandler<Config> INSTANCE = new Action();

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
        private static final Map<ServerPlayer, ChargeContext> CHARGES = new WeakHashMap<>();

        @SubscribePacket
        public static void handleStart(StartPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            var skill = Skills.LAMINAR_CUTTER.get();
            if (CHARGES.containsKey(player) || !skill.isEnabled(player)) return;
            var context = new ChargeContext(player, packet.downgrade);
            CHARGES.put(player, context);
            AbilitySystemServer.registerContext(context);
        }

        @SubscribePacket
        public static void handleStop(StopPacket packet) {
            var context = CHARGES.get(packet.getPacketListener().getPlayer());
            if (context != null) context.release();
        }

        public static boolean tryProgramCast(
                ServerPlayer player,
                Vec3 direction,
                float maximumRange,
                float damageScale,
                float baseCost
        ) {
            return player != null && tryCast(player, player.getEyePosition(), direction,
                    maximumRange, damageScale, baseCost,
                    AeromanipChargeTier.INSTANT, null);
        }

        public static boolean tryProgramCast(
                ServerPlayer player,
                Vec3 direction,
                float maximumRange,
                float damageScale,
                float baseCost,
                AeromanipChargeTier tier
        ) {
            return player != null && tryCast(player, player.getEyePosition(), direction,
                    maximumRange, damageScale, baseCost, tier, null);
        }

        public static boolean tryProgramCast(
                ServerPlayer player,
                Vec3 origin,
                Vec3 direction,
                float maximumRange,
                float damageScale,
                float baseCost,
                AeromanipChargeTier tier
        ) {
            return tryProgramCast(player, origin, direction,
                    maximumRange, damageScale, baseCost, tier, null);
        }

        public static boolean tryProgramCast(
                ServerPlayer player,
                Vec3 origin,
                Vec3 direction,
                float maximumRange,
                float damageScale,
                float baseCost,
                AeromanipChargeTier tier,
                @Nullable Vec3 bladePlaneDirection
        ) {
            return tryCast(player, origin, direction,
                    maximumRange, damageScale, baseCost, tier, bladePlaneDirection);
        }

        public static boolean tryProgramCast(
                ServerPlayer player,
                Vec3 origin,
                Vec3 direction,
                float maximumRange,
                float damageScale,
                float baseCost,
                AeromanipChargeTier tier,
                @Nullable Vec3 bladePlaneDirection,
                float airCostMultiplier
        ) {
            return tryCast(player, origin, direction, maximumRange, damageScale, baseCost,
                    tier, bladePlaneDirection, airCostMultiplier);
        }

        static double bladeHalfWidth(AeromanipChargeTier tier) {
            return tier == AeromanipChargeTier.INSTANT ? BLADE_HALF_WIDTH : 4.0;
        }

        static float baseDamage(AeromanipChargeTier tier) {
            return switch (tier) {
                case INSTANT -> 6.0f;
                case HALF -> 10.0f;
                case FULL -> 20.0f;
            };
        }

        static float maximumHealthDamage(AeromanipChargeTier tier, float maximumHealth) {
            return maximumHealth * switch (tier) {
                case INSTANT -> 0.01f;
                case HALF -> 0.02f;
                case FULL -> 0.04f;
            };
        }

        public static float baseCpCost(AeromanipChargeTier tier) {
            return switch (tier) {
                case INSTANT -> 20.0f;
                case HALF -> 35.0f;
                case FULL -> 50.0f;
            };
        }

        public static float baseAirCost(AeromanipChargeTier tier) {
            return switch (tier) {
                case INSTANT -> 8.0f;
                case HALF -> 16.0f;
                case FULL -> 32.0f;
            };
        }

        static double knockback(AeromanipChargeTier tier) {
            return tier == AeromanipChargeTier.INSTANT ? 0.55 : 1.25;
        }

        public static Vec3 bladeRight(Vec3 direction) {
            if (direction == null || !Double.isFinite(direction.x)
                    || !Double.isFinite(direction.y) || !Double.isFinite(direction.z)) {
                return new Vec3(1.0, 0.0, 0.0);
            }
            var right = new Vec3(-direction.z, 0.0, direction.x);
            return right.lengthSqr() < 1.0E-8
                    ? new Vec3(1.0, 0.0, 0.0)
                    : right.normalize();
        }

        private static final class ChargeContext extends AeromanipChargeContext {
            private final boolean downgrade;
            private AeromanipChargeSync.@Nullable Quote lastQuote;

            private ChargeContext(ServerPlayer player, boolean downgrade) {
                super(player, Skills.LAMINAR_CUTTER.get());
                this.downgrade = downgrade;
                onChargeUpdate(chargeTier());
            }

            @Override
            protected boolean releaseTierAcknowledgedAutomatically() {
                return false;
            }

            @Override
            protected void onReleased(@NonNull AeromanipChargeTier tier, long chargeTicks) {
                var quote = quote(tier);
                var selected = quote.castTier() < 0 ? tier : AeromanipChargeTier.values()[quote.castTier()];
                if (tryCast(player, player.getEyePosition(), player.getLookAngle(),
                        -1.0f, 1.0f, -1.0f, selected, null)) acknowledgeRelease(selected);
            }

            @Override
            protected void onChargeUpdate(@NonNull AeromanipChargeTier tier) {
                var quote = quote(tier);
                if (quote.equals(lastQuote)) return;
                lastQuote = quote;
                sendQuote(tier, quote);
            }

            private AeromanipChargeSync.Quote quote(AeromanipChargeTier reached) {
                var skill = Skills.LAMINAR_CUTTER.get();
                var system = AbilitySystemServer.getSystem(player);
                var uuid = player.getUUID();
                var air = system.getAeromanipResourceManager();
                var own = air.getIntrinsicAmount(player);
                var availableAir = air.getCurrent(player);
                var availableCp = system.getPlayerAvailableCP(uuid);
                var tiers = AeromanipChargeTier.values();
                var selected = -1;
                for (var index = reached.ordinal(); index >= (downgrade ? 0 : reached.ordinal()); index--) {
                    if (availableCp + 1.0e-4f >= estimatedCp(skill, system, tiers[index])
                            && availableAir + 1.0e-4f >= OutputControl.adjustResourceCost(
                            system, uuid, skill, baseAirCost(tiers[index]))) {
                        selected = index;
                        break;
                    }
                }
                var next = reached == AeromanipChargeTier.FULL ? null : tiers[reached.ordinal() + 1];
                return new AeromanipChargeSync.Quote(selected, own, Math.max(0.0f, availableAir - own),
                        next == null ? -1.0f : estimatedCp(skill, system, next),
                        next == null ? -1.0f : OutputControl.adjustResourceCost(system, uuid, skill, baseAirCost(next)));
            }

            private float estimatedCp(Skill skill, AbilitySystemServer system, AeromanipChargeTier tier) {
                var uuid = player.getUUID();
                var base = skill.adjustProficiencyCost(player, SkillProficiencyProfile.CostKind.CAST, baseCpCost(tier))
                        * SkillTuning.costMultiplier(player, skill);
                return Math.max(0.0f, OutputControl.adjustCpCost(system, uuid, skill, base)
                        * system.getPlayerCalculationIntensity(uuid));
            }

            @Override
            protected void onTierReached(@NonNull AeromanipChargeTier tier) {
                player.level().playSound(null, player.blockPosition(),
                        SoundEvents.AIRFLOW_IMPACT.get(), SoundSource.PLAYERS,
                        0.45f, tier == AeromanipChargeTier.FULL ? 1.55f : 1.3f);
            }

            @Override
            protected void onChargeEnded(boolean released) {
                CHARGES.remove(player, this);
            }
        }

        private static boolean tryCast(
                ServerPlayer player,
                Vec3 origin,
                Vec3 direction,
                float maximumRange,
                float damageScale,
                float baseCost,
                AeromanipChargeTier tier,
                @Nullable Vec3 bladePlaneDirection
        ) {
            return tryCast(player, origin, direction, maximumRange, damageScale, baseCost,
                    tier, bladePlaneDirection, 1.0f);
        }

        private static boolean tryCast(
                ServerPlayer player,
                Vec3 origin,
                Vec3 direction,
                float maximumRange,
                float damageScale,
                float baseCost,
                AeromanipChargeTier tier,
                @Nullable Vec3 bladePlaneDirection,
                float airCostMultiplier
        ) {
            return tryProgramCast(player, origin, direction, maximumRange, damageScale, baseCost, tier,
                    bladePlaneDirection, airCostMultiplier, null);
        }

        public static boolean tryProgramCast(ServerPlayer player, Vec3 origin, Vec3 direction, float maximumRange,
                float damageScale, float baseCost, AeromanipChargeTier tier, @Nullable Vec3 bladePlaneDirection,
                float airCostMultiplier, @Nullable ProgramProjection projection) {
            if (player == null || origin == null || direction == null
                    || !Double.isFinite(origin.x)
                    || !Double.isFinite(origin.y)
                    || !Double.isFinite(origin.z)
                    || !Double.isFinite(direction.x)
                    || !Double.isFinite(direction.y)
                    || !Double.isFinite(direction.z)
                    || direction.lengthSqr() < 1.0E-12
                    || !Float.isFinite(maximumRange)
                    || !Float.isFinite(damageScale)
                    || !Float.isFinite(baseCost)
                    || !Float.isFinite(airCostMultiplier)
                    || airCostMultiplier < ProgramPowerScale.MIN_COST_MULTIPLIER
                    || airCostMultiplier > ProgramPowerScale.MAX_COST_MULTIPLIER
                    || (maximumRange != -1.0f
                    && (maximumRange <= 0.0f || maximumRange > 64.0f))
                    || damageScale < 0.0f
                    || damageScale > 2.0f || tier == null
                    || !validBladePlane(direction, bladePlaneDirection)) {
                return false;
            }
            var skill = Skills.LAMINAR_CUTTER.get();
            var normalizedDirection = direction.normalize();
            if (projection != null && (!projection.validOrigin(player) || !projection.origin().equals(origin)
                    || maximumRange <= 0 || !ProgramProjection.loadedArea(projection.level(),
                    new net.minecraft.world.phys.AABB(origin, origin.add(normalizedDirection.scale(maximumRange)))
                            .inflate(bladeHalfWidth(tier) + 1)))) return false;
            var tierCp = baseCpCost(tier);
            var tierAir = baseAirCost(tier);
            return skill.executeActiveWithResource(player, context -> (baseCost < 0.0f
                            ? tierCp : baseCost),
                    _ -> tierAir * airCostMultiplier,
                    (context, _) -> executeCut(
                            player,
                            origin,
                            normalizedDirection,
                            maximumRange,
                            damageScale,
                            context,
                            tier,
                            bladePlaneDirection, projection
                    ));
        }

        private static void executeCut(
                ServerPlayer player,
                Vec3 origin,
                Vec3 direction,
                float maximumRange,
                float damageScale,
                Skill.SkillContext context,
                AeromanipChargeTier tier,
                @Nullable Vec3 bladePlaneDirection, @Nullable ProgramProjection projection
        ) {
            var level = projection == null ? player.level() : projection.level();
            var skill = Skills.LAMINAR_CUTTER.get();
            var cutterLevel = Math.clamp(skill.getLevel(player), 0, 2);
            var length = (24.0 + cutterLevel * 4.0)
                    * AeromanipConfig.rangeMultiplier(player, SkillNames.LAMINAR_CUTTER);
            if (context.milestone() >= 2) length *= 1.2;
            if (maximumRange > 0.0f) length = Math.min(length, maximumRange);
            var resolvedLength = length;
            var end = origin.add(direction.scale(length));
            var bladeRight = bladeRight(direction, bladePlaneDirection);
            var bladeNormal = direction.cross(bladeRight).normalize();
            var halfWidth = bladeHalfWidth(tier);
            var bladeArea = new BladeArea(bladeRight, bladeNormal, halfWidth);
            var source = tier == AeromanipChargeTier.FULL
                    ? new DamageTypes.FullLaminarCut(player, Skills.LAMINAR_CUTTER.get())
                    : SkillDamageSource.of(player, Skills.LAMINAR_CUTTER.get(), DamageTypes.LAMINAR_CUT);
            AbilityCastPresentation.triggerPose(player, SkillCastPoseId.AERO_BREEZE_FLICK, 9);
            level.playSound(null, BlockPos.containing(origin),
                    SoundEvents.AIRFLOW_IMPACT.get(),
                    SoundSource.PLAYERS, 0.65f, 1.15f);
            // The damage pipeline applies the skill's configured damage multiplier centrally.
            var flatDamage = baseDamage(tier)
                    * context.system().getPlayerDamageMultiplier(player.getUUID())
                    * damageScale;
            if (tier != AeromanipChargeTier.INSTANT) {
                cutBlocks(player, level, origin, end,
                        bladeRight, tier, projection);
            }
            var cutPlane = new CutPlane(origin, bladeNormal);
            for (var target : ViewTargetScanner.scan(
                    level,
                    LivingEntity.class,
                    origin,
                    direction,
                    resolvedLength,
                    bladeArea,
                    living -> living != player
                            && living.isAlive()
                            && AeromanipTargeting.canAffectNegatively(player, living)
                            && hasClearPath(
                                    level,
                                    player,
                                    origin,
                                    living)
            )) {
                if (projection != null && ProgramProjection.target(player, level, origin, target) == null) continue;
                var maximumHealthPart = maximumHealthDamage(tier, target.getMaxHealth()) * damageScale;
                var damage = flatDamage + maximumHealthPart;
                var hurt = EntityCutEffects.apply(target, cutPlane, () -> tier == AeromanipChargeTier.FULL
                        && !(target instanceof ServerPlayer)
                        ? DamageComposition.withMaximumHealthPart(target, source, maximumHealthPart,
                                () -> SkillDamageUtil.applyDirect(level, target, source, damage))
                        : DamageComposition.hurt(target, level, source, damage, maximumHealthPart));
                if (hurt) {
                    if (tier != AeromanipChargeTier.FULL) {
                        Skills.LAMINAR_CUTTER.get().onHurt(player, target, damage);
                    }
                    var force = AeromanipTargeting.forceMultiplier(player, target);
                    if (force > 0.0) {
                        EntityMotionGuard.runWithMotionSource(player, () ->
                                AeromanipTargeting.addClampedVelocity(
                                        target, direction.scale(knockback(tier) * force), cutPlane));
                    }
                    if (tier == AeromanipChargeTier.FULL) {
                        damageEquipment(target, 80);
                        if (context.milestone() >= 2) disarm(player, target);
                    }
                    if (context.milestone() >= 3) applyFracture(player, target);
                }
            }
            AeromanipVfx.blade(level, origin, direction, bladeRight, length, halfWidth * 2);
        }

        static Vec3 bladeRight(Vec3 direction, @Nullable Vec3 bladePlaneDirection) {
            if (bladePlaneDirection == null) return bladeRight(direction);
            var normalizedDirection = direction.normalize();
            var projected = bladePlaneDirection.subtract(
                    normalizedDirection.scale(bladePlaneDirection.dot(normalizedDirection)));
            return projected.lengthSqr() <= 1.0e-8
                    ? bladeRight(normalizedDirection)
                    : projected.normalize();
        }

        private static boolean validBladePlane(
                Vec3 direction,
                @Nullable Vec3 bladePlaneDirection
        ) {
            if (bladePlaneDirection == null) return true;
            if (!Double.isFinite(bladePlaneDirection.x)
                    || !Double.isFinite(bladePlaneDirection.y)
                    || !Double.isFinite(bladePlaneDirection.z)
                    || bladePlaneDirection.lengthSqr() <= 1.0e-12) return false;
            var normalizedDirection = direction.normalize();
            return bladePlaneDirection.subtract(
                    normalizedDirection.scale(bladePlaneDirection.dot(normalizedDirection)))
                    .lengthSqr() > 1.0e-8;
        }

        private static boolean hasClearPath(
                ServerLevel level,
                ServerPlayer player,
                Vec3 origin,
                LivingEntity target
        ) {
            return hasClearPath(level, player, origin, target.getBoundingBox().getCenter())
                    || hasClearPath(level, player, origin, target.getEyePosition());
        }

        private static boolean hasClearPath(
                ServerLevel level,
                ServerPlayer player,
                Vec3 origin,
                Vec3 target
        ) {
            return !WorldBlockTargets.clip(level, player, origin, target, ClipContext.Block.COLLIDER).hit();
        }

        static boolean intersectsBladeBounds(AABB targetBounds, Vec3 start, Vec3 direction,
                                             Vec3 bladeRight, Vec3 bladeNormal, double range,
                                             double halfWidth) {
            var normalized = direction.normalize();
            var area = new BladeArea(bladeRight, bladeNormal, halfWidth);
            return area.searchBounds(start, normalized, range).intersects(targetBounds)
                    && ViewTargetScanner.matches(start, normalized, range, area, targetBounds);
        }

        private static boolean intersectsBlade(LivingEntity target, Vec3 start, Vec3 direction,
                                               Vec3 bladeRight, Vec3 bladeNormal, double range) {
            return intersectsBlade(target, start, direction, bladeRight, bladeNormal, range,
                    BLADE_HALF_WIDTH);
        }

        private static boolean intersectsBlade(LivingEntity target, Vec3 start, Vec3 direction,
                                               Vec3 bladeRight, Vec3 bladeNormal, double range,
                                               double halfWidth) {
            return ViewTargetScanner.matches(
                    start,
                    direction,
                    range,
                    new BladeArea(bladeRight, bladeNormal, halfWidth),
                    target.getBoundingBox()
            );
        }

        private record BladeArea(
                Vec3 bladeRight,
                Vec3 bladeNormal,
                double halfWidth
        ) implements ViewTargetScanner.Shape {
            @Override
            public @NonNull AABB searchBounds(@NonNull Vec3 origin, @NonNull Vec3 normalizedDirection, double range) {
                var padX = Math.abs(bladeRight.x) * halfWidth + Math.abs(bladeNormal.x) * ENTITY_BLADE_HALF_THICKNESS + 1.0;
                var padY = Math.abs(bladeRight.y) * halfWidth + Math.abs(bladeNormal.y) * ENTITY_BLADE_HALF_THICKNESS + 1.0;
                var padZ = Math.abs(bladeRight.z) * halfWidth + Math.abs(bladeNormal.z) * ENTITY_BLADE_HALF_THICKNESS + 1.0;
                return new AABB(origin, origin.add(normalizedDirection.scale(range)))
                        .inflate(padX, padY, padZ);
            }

            @Override
            public double matchDistance(
                    @NonNull Vec3 origin,
                    @NonNull Vec3 normalizedDirection,
                    double range,
                    @NonNull AABB targetBounds
            ) {
                var relative = targetBounds.getCenter().subtract(origin);
                var halfX = targetBounds.getXsize() * 0.5;
                var halfY = targetBounds.getYsize() * 0.5;
                var halfZ = targetBounds.getZsize() * 0.5;
                var forwardExtent = projectedExtent(normalizedDirection, halfX, halfY, halfZ);
                var rightExtent = projectedExtent(bladeRight, halfX, halfY, halfZ);
                var normalExtent = projectedExtent(bladeNormal, halfX, halfY, halfZ);
                var forward = relative.dot(normalizedDirection);
                if (forward < -forwardExtent || forward > range + forwardExtent) {
                    return Double.POSITIVE_INFINITY;
                }
                if (Math.abs(relative.dot(bladeRight)) > halfWidth + rightExtent
                        || Math.abs(relative.dot(bladeNormal)) > ENTITY_BLADE_HALF_THICKNESS + normalExtent) {
                    return Double.POSITIVE_INFINITY;
                }
                return Math.max(0.0, forward);
            }

            private static double projectedExtent(Vec3 axis, double halfX, double halfY, double halfZ) {
                return Math.abs(axis.x) * halfX + Math.abs(axis.y) * halfY + Math.abs(axis.z) * halfZ;
            }
        }

        private static void cutBlocks(ServerPlayer player, ServerLevel level,
                                      Vec3 start, Vec3 end, Vec3 bladeRight,
                                      AeromanipChargeTier tier, @Nullable ProgramProjection projection) {
            var skill = Skills.LAMINAR_CUTTER.get();
            if (!AeromanipConfig.settings(player).allowSoftBlockInteraction
                    || !DestroyBlocksSetting.canDestroyBlocks(player, skill)) return;
            int miningLevel = tier == AeromanipChargeTier.HALF
                    ? SkillTuning.halfChargeMiningLevel(level, skill) : SkillTuning.miningLevel(level, skill);
            var actor = new StructureDamage.ActiveActor(new StructureOperation.ActorContext(level, player));
            var cut = new StructureCutDamage.Request(start, end, bladeRight, bladeHalfWidth(tier), BLADE_HALF_THICKNESS,
                            (state, view, pos) -> canCutBlock(miningLevel, state, view, pos),
                            StructureDamage.DropPolicy.EXISTING_SKILL_RULES, false,
                            (world, pos, state, blockEntity, breaker) -> {
                                Block.dropResources(state, world, pos, blockEntity, breaker, AbilityBlockDrops.miningTool(state));
                                return true;
                            });
            if (projection == null) StructureDamages.service().cut(actor, cut);
            else org.academy.internal.common.structure.upgrade.damage.LiveStructureDamage
                    .projectedCut(StructureDamages.service(), actor, cut, projection);
        }

        /** The same material policy is used for world cells and both structure backends. */
        public static boolean canCutBlock(int miningLevel, BlockState state, BlockGetter view, BlockPos pos) {
            return !state.isAir() && !(state.getBlock() instanceof LiquidBlock)
                    && LevelUtil.canBreakBlock(state, view, pos, miningLevel);
        }

        private static void damageEquipment(LivingEntity target, int amount) {
            AbilityHitEffects.damageEquipment(target, amount, true);
        }

        private static void disarm(ServerPlayer owner, LivingEntity target) {
            if (!EntityMotionGuard.canManipulateEquipmentFrom(owner, target)) return;
            var held = target.getMainHandItem();
            if (held.isEmpty()) return;
            var droppedStack = held.copy();
            target.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            var dropped = new ItemEntity(
                    target.level(), target.getX(), target.getEyeY(), target.getZ(), droppedStack);
            dropped.setPickUpDelay(30);
            dropped.setDeltaMovement(owner.getLookAngle().normalize().scale(0.35).add(0.0, 0.2, 0.0));
            target.level().addFreshEntity(dropped);
        }

        private static void applyFracture(ServerPlayer owner, LivingEntity target) {
            var armor = target.getAttribute(Attributes.ARMOR);
            if (armor == null) return;
            var amount = target instanceof Player ? -0.1 : -0.2;
            var current = armor.getModifier(LAMINAR_FRACTURE_ID);
            if (current != null) armor.removeModifier(LAMINAR_FRACTURE_ID);
            armor.addTransientModifier(new AttributeModifier(
                    LAMINAR_FRACTURE_ID, amount, AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
            var skill = Skills.LAMINAR_CUTTER.get();
            TimedSkillEffectRuntime.put(owner, target.getUUID(), skill, "fracture", 100, (float) -amount);
            TimedSkillEffectRuntime.schedule(owner, 100, () -> {
                if (TimedSkillEffectRuntime.get(owner.getUUID(), target.getUUID(), skill,
                        "fracture", owner.level().getGameTime()).isEmpty()) {
                    var targetArmor = target.getAttribute(Attributes.ARMOR);
                    if (targetArmor != null) targetArmor.removeModifier(LAMINAR_FRACTURE_ID);
                }
            });
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class StartPacket extends Packet<ServerGamePacketListenerImpl, StartPacket> {
        public static final StreamCodec<ByteBuf, StartPacket> CODEC =
                ByteBufCodecs.BOOL.map(StartPacket::new, packet -> packet.downgrade);
        private final boolean downgrade;

        private StartPacket(boolean downgrade) {
            this.downgrade = downgrade;
        }

        @Override
        public @NonNull PacketType<ServerGamePacketListenerImpl, StartPacket> getPacketType() {
            return PacketTypes.LAMINAR_CUTTER_START.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class StopPacket extends Packet<ServerGamePacketListenerImpl, StopPacket> {
        public static final StopPacket INSTANCE = new StopPacket();
        public static final StreamCodec<ByteBuf, StopPacket> CODEC = StreamCodec.unit(INSTANCE);

        private StopPacket() {
        }

        @Override
        public @NonNull PacketType<ServerGamePacketListenerImpl, StopPacket> getPacketType() {
            return PacketTypes.LAMINAR_CUTTER_STOP.get();
        }
    }
}
