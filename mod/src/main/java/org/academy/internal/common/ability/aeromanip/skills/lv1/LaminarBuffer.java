package org.academy.internal.common.ability.aeromanip.skills.lv1;

import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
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
import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.server.ability.AbilityCastPresentation;
import org.academy.api.server.ability.AbilityResourceUsage;
import org.academy.api.server.ability.ServerContext;
import org.academy.api.server.ability.aeromanip.CompressedAirPlatforms;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.client.ability.aeromanip.AeromanipChargeHud;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.aeromanip.Aeromanip;
import org.academy.internal.common.ability.aeromanip.AirMobility;
import org.academy.internal.common.ability.aeromanip.charge.AeromanipChargeContext;
import org.academy.internal.common.ability.aeromanip.charge.AeromanipChargeTier;
import org.academy.internal.common.ability.aeromanip.config.AeromanipConfig;
import org.academy.internal.common.ability.aeromanip.vfx.AeromanipVfx;
import org.academy.internal.common.ability.program.ProgramProjection;
import org.academy.internal.common.ability.program.ProgramReach;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.world.level.block.Blocks;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.academy.internal.server.team.TeamRelations;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;

public final class LaminarBuffer extends Skill {
    static final float TOGGLE_CP_OCCUPATION = 12.0f;
    static final float HOVER_CP_COST = 10.0f;
    static final float HOVER_AIR_COST = 32.0f;
    static final float PLATFORM_CP_COST = 18.0f;
    static final float PLATFORM_AIR_COST = 48.0f;
    private static final double ALLY_RADIUS = 16.0;
    private static final int HOVER_DURATION_TICKS = 60;
    private static final int MILESTONE_TWO_HOVER_DURATION_TICKS = 100;
    private static final int PLATFORM_DURATION_TICKS = 200;
    private static final int MILESTONE_THREE_PLATFORM_DURATION_TICKS = 300;

    public LaminarBuffer() {
        super(Builder.of(AbilityCategories.AEROMANIP.get())
                .level(AbilityLevel.LEVEL1)
                .energyCost(5_000)
                .iterationTicks(5)
                .maxStacks(NO_STACK_LIMIT)
                .dependsOn(Skills.AIRFLOW_JET)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL1)));
    }

    static Vec3 bufferedAirVelocity(Vec3 velocity) {
        if (!Double.isFinite(velocity.x)
                || !Double.isFinite(velocity.y) || !Double.isFinite(velocity.z)) return Vec3.ZERO;
        return new Vec3(
                velocity.x,
                Math.max(-0.12, velocity.y),
                velocity.z
        );
    }

    static Vec3 boostedJumpVelocity(Vec3 velocity) {
        if (!Double.isFinite(velocity.x)
                || !Double.isFinite(velocity.y) || !Double.isFinite(velocity.z)) return Vec3.ZERO;
        return new Vec3(velocity.x * 1.05, velocity.y + 0.12, velocity.z * 1.05);
    }

    static int hoverDuration(boolean milestoneTwo) {
        return milestoneTwo ? MILESTONE_TWO_HOVER_DURATION_TICKS : HOVER_DURATION_TICKS;
    }

    static int platformDuration(boolean milestoneThree) {
        return milestoneThree ? MILESTONE_THREE_PLATFORM_DURATION_TICKS : PLATFORM_DURATION_TICKS;
    }

    @Override
    public void initClient() {
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        var defaultBinding = InputSystem.combo(
                InputSystem.InputType.KEYBOARD,
                InputConstants.KEY_U,
                InputSystem.ANY_ACTION,
                0);
        var configuredBinding = Client.CONFIG.getKeyBindingMigratingDefaults(
                Client.KEY_NAME_CAST,
                defaultBinding,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_V,
                        InputSystem.ANY_ACTION, 0));
        if (configuredBinding.action() != InputSystem.ANY_ACTION) {
            configuredBinding = new InputSystem.KeyCombination(
                    configuredBinding.type(), configuredBinding.keys(), InputSystem.ANY_ACTION,
                    configuredBinding.modifiers(), configuredBinding.availableWhenScreen(),
                    configuredBinding.unbound());
            Client.CONFIG.setKeyBinding(Client.KEY_NAME_CAST, configuredBinding);
            AcademyCraftClient.Config.INSTANCE.save();
        }
        InputSystem.addMaintainedKeyBinding(
                Client.KEY_NAME_CAST,
                configuredBinding,
                unused -> Client.start(),
                unused -> Client.stop());
        Client.SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AbilityCategories.AEROMANIP.get(),
                new AbilitySystemClient.SkillInfo(
                        Skills.LAMINAR_BUFFER.get(),
                        List.of(AirflowJet.Client.SKILL_INFO),
                        R.textures.air_cushion_icon,
                        130,
                        40));
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Client {
        public static final String KEY_NAME_CAST = SkillNames.LAMINAR_BUFFER + "_cast";
        public static AbilitySystemClient.@Nullable SkillInfo SKILL_INFO;
        public static Config CONFIG = new Config();

        private Client() {
        }

        private static void start() {
            if (AbilitySystemClient.canUseSkill(Skills.LAMINAR_BUFFER.get())) {
                AeromanipChargeHud.begin(Skills.LAMINAR_BUFFER.get());
                MisakaNetworkClient.send(StartPacket.INSTANCE);
            }
        }

        private static void stop() {
            AeromanipChargeHud.end(Skills.LAMINAR_BUFFER.get());
            MisakaNetworkClient.send(StopPacket.INSTANCE);
        }

        public static final class Config extends KeyBindingConfig {
            public static final class Action implements TypeHandler<Config> {
                public static final Action INSTANCE = new Action();

                private Action() {
                }

                @Override
                public Config getDefault() {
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
        private static final Map<ServerPlayer, ChargeContext> CHARGES = new WeakHashMap<>();
        private static final Map<ServerPlayer, HoverContext> HOVERS = new WeakHashMap<>();

        private Server() {
        }

        @SubscribePacket
        public static void handleStart(StartPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            var skill = Skills.LAMINAR_BUFFER.get();
            if (CHARGES.containsKey(player) || !skill.isEnabled(player)) return;
            var hover = HOVERS.remove(player);
            if (hover != null) hover.stop();
            var context = new ChargeContext(player);
            CHARGES.put(player, context);
            AbilitySystemServer.registerContext(context);
        }

        @SubscribePacket
        public static void handleStop(StopPacket packet) {
            var context = CHARGES.get(packet.getPacketListener().getPlayer());
            if (context != null) context.release();
        }

        static boolean isBufferActive(ServerPlayer player) {
            var skillId = Skills.LAMINAR_BUFFER.get().getKeyString();
            var data = AbilitySystemServer.getSystem(player).findPlayerData(player.getUUID()).orElse(null);
            return data != null && data.getCpOccupations().stream()
                    .anyMatch(occupation -> occupation.isPermanent()
                            && skillId.equals(occupation.getSkillId()));
        }

        private static final class ChargeContext extends AeromanipChargeContext {
            private ChargeContext(ServerPlayer player) {
                super(player, Skills.LAMINAR_BUFFER.get());
                SkillSounds.LAMINAR_BUFFER_CHARGE.start(player);
            }

            @Override
            protected void onReleased(AeromanipChargeTier tier, long chargeTicks) {
                var skill = Skills.LAMINAR_BUFFER.get();
                switch (tier) {
                    case INSTANT -> toggleBuffer(player, skill);
                    case HALF -> {
                        if (AirMobility.hasMovementPriority(player)) {
                            player.sendSystemMessage(Component.translatable("message.academy.aeromanip.hover_blocked"));
                            return;
                        }
                        skill.executeActiveWithResource(
                                player,
                                unused -> HOVER_CP_COST,
                                unused -> HOVER_AIR_COST,
                                (unused, unused2) -> beginHover(player, skill));
                    }
                    case FULL -> {
                        var platformPos = platformPosition(player);
                        if (isPlatformObstructed(player.serverLevel(), platformPos)) {
                            player.sendSystemMessage(Component.translatable("message.academy.aeromanip.platform_blocked"));
                            return;
                        }
                        skill.executeActiveWithResource(
                                player,
                                unused -> PLATFORM_CP_COST,
                                unused -> PLATFORM_AIR_COST,
                                (unused, unused2) -> placePlatform(player, skill, platformPos));
                    }
                }
            }

            @Override
            protected void onTierReached(AeromanipChargeTier tier) {
                (tier == AeromanipChargeTier.FULL ? SkillSounds.LAMINAR_BUFFER_FULL : SkillSounds.LAMINAR_BUFFER_HALF).play(player);
                AeromanipVfx.field(player.serverLevel(),
                        new Vec3(player.getX(), player.getBoundingBox().minY + 0.05, player.getZ()),
                        tier == AeromanipChargeTier.FULL ? 1.25 : 0.72);
            }

            @Override
            protected void onChargeEnded(boolean released) {
                SkillSounds.LAMINAR_BUFFER_CHARGE.stop(player);
                CHARGES.remove(player, this);
            }
        }

        private static void toggleBuffer(ServerPlayer player, LaminarBuffer skill) {
            var system = AbilitySystemServer.getSystem(player);
            if (isBufferActive(player)) {
                system.releaseMaintenanceOccupation(player.getUUID(), skill.getKeyString());
                skill.reportTrigger(player);
                SkillSounds.LAMINAR_BUFFER_EXPIRE.play(player);
                return;
            }
            if (system.ensurePermanentOccupation(
                    player.getUUID(), TOGGLE_CP_OCCUPATION, skill)) {
                skill.reportTrigger(player);
                AbilityCastPresentation.triggerPose(player, SkillCastPoseId.AERO_DOME_HOLD, 10);
                SkillSounds.LAMINAR_BUFFER_FIELD.play(player);
                AeromanipVfx.burst(player.serverLevel(),
                        player.position().add(0.0, player.getBbHeight() * 0.45, 0.0), 0.75);
            }
        }

        private static void beginHover(ServerPlayer player, LaminarBuffer skill) {
            var previous = HOVERS.remove(player);
            if (previous != null) previous.stop();
            var baseDuration = hoverDuration(skill.hasProficiencyMilestone(player, 2));
            var duration = Math.max(1, Math.round(baseDuration
                    * AeromanipConfig.durationMultiplier(player, SkillNames.LAMINAR_BUFFER)));
            var hover = new HoverContext(player, skill, duration);
            HOVERS.put(player, hover);
            AbilitySystemServer.registerContext(hover);
            AbilityCastPresentation.triggerPose(player, SkillCastPoseId.AERO_DOME_HOLD, 10);
            SkillSounds.LAMINAR_BUFFER_HOVER.play(player);
        }

        private static BlockPos platformPosition(ServerPlayer player) {
            return BlockPos.containing(
                    player.getX(),
                    player.getBoundingBox().minY - 1.0,
                    player.getZ());
        }

        private static boolean isPlatformObstructed(ServerLevel level, BlockPos pos) {
            return !level.getBlockState(pos).isAir() || !level.getFluidState(pos).isEmpty();
        }

        public static boolean tryPlacePlatform(ServerPlayer player, BlockPos pos) {
            var range = CompressedAirPlatforms.PLACE_RANGE;
            return player.distanceToSqr(Vec3.atCenterOf(pos)) <= range * range
                    && tryPlacePlatform(player, player.serverLevel(), pos);
        }

        public static boolean tryPlacePrecisionPlatform(ServerPlayer player, ProgramBlockPosition address) {
            var pos = new BlockPos(address.x(), address.y(), address.z());
            var level = player.serverLevel();
            if (!address.dimension().equals(level.dimension().location())
                    || !ProgramReach.action(player, AbilityCategories.AEROMANIP.get().getKey()).contains(Vec3.atCenterOf(pos))) {
                var handle = ProgramProjection.requirePoint(player, address.center());
                level = handle.level();
                handle.requireBlock(player);
                if (!ProgramProjection.loadedArea(level, new AABB(pos).inflate(1))) return false;
            }
            return tryPlacePlatform(player, level, pos);
        }

        private static boolean tryPlacePlatform(ServerPlayer player, ServerLevel level, BlockPos pos) {
            if (!level.getServer().isSameThread()
                    || !hasChunkAt(level, pos) || !level.isInWorldBounds(pos) || !level.getWorldBorder().isWithinBounds(pos)
                    || !player.mayBuild() || !level.mayInteract(player, pos)
                    || player.blockActionRestricted(level, pos, player.gameMode.getGameModeForPlayer())
                    || isPlatformObstructed(level, pos)) return false;
            var skill = Skills.LAMINAR_BUFFER.get();
            return skill.executeActiveWithResource(
                    player, unused -> PLATFORM_CP_COST, unused -> PLATFORM_AIR_COST,
                    (unused, unused2) -> placePlatform(player, skill, level, pos));
        }

        private static void placePlatform(ServerPlayer player, LaminarBuffer skill, ServerLevel level, BlockPos pos) {
            if (isPlatformObstructed(level, pos)) return;
            level.setBlockAndUpdate(pos, Blocks.COMPRESSED_AIR_PLATFORM.get().defaultBlockState());
            AbilityCastPresentation.triggerPose(player, SkillCastPoseId.AERO_DOME_HOLD, 10);
            var baseDuration = platformDuration(skill.hasProficiencyMilestone(player, 3));
            var duration = Math.max(1, Math.round(baseDuration
                    * AeromanipConfig.durationMultiplier(player, SkillNames.LAMINAR_BUFFER)));
            level.scheduleTick(pos, Blocks.COMPRESSED_AIR_PLATFORM.get(), duration);
            AeromanipVfx.field(level,
                    new Vec3(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5), 0.82);
            SkillSounds.LAMINAR_BUFFER_STAND.play(level, Vec3.atCenterOf(pos));
        }
        private static void placePlatform(ServerPlayer player, LaminarBuffer skill, BlockPos pos) {
            var level = player.serverLevel();
            if (isPlatformObstructed(level, pos)) return;
            level.setBlockAndUpdate(pos, Blocks.COMPRESSED_AIR_PLATFORM.get().defaultBlockState());
            var baseDuration = platformDuration(skill.hasProficiencyMilestone(player, 3));
            var duration = Math.max(1, Math.round(baseDuration
                    * AeromanipConfig.durationMultiplier(player, SkillNames.LAMINAR_BUFFER)));
            level.scheduleTick(pos, Blocks.COMPRESSED_AIR_PLATFORM.get(), duration);
            AeromanipVfx.field(level,
                    new Vec3(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5), 0.82);
            SkillSounds.LAMINAR_BUFFER_STAND.play(level, Vec3.atCenterOf(pos));
        }

        private static final class HoverContext extends ServerContext {
            private final ServerLevel initialLevel;
            private final LaminarBuffer skill;
            private final AbilityResourceUsage usageLease;
            private final double targetY;
            private final int durationTicks;
            private int ticks;
            private boolean ended;

            private HoverContext(ServerPlayer player, LaminarBuffer skill, int durationTicks) {
                super(player);
                this.skill = skill;
                this.durationTicks = durationTicks;
                initialLevel = player.serverLevel();
                targetY = player.getY();
                usageLease = Aeromanip.resourceService().beginUse(player);
            }

            private void stop() {
                if (ended) return;
                ended = true;
                unregister();
            }

            @SubscribeEvent
            public void onTick(ServerTickEvent.Pre ignored) {
                if (ended || ticks >= durationTicks || player.hasDisconnected() || !player.isAlive()
                        || level() != initialLevel || !skill.isEnabled(player)
                        || AirMobility.hasMovementPriority(player)) {
                    stop();
                    return;
                }
                AirMobility.setSupport(player, AirMobility.HOVER, targetY);
                AirMobility.applySupport(player);
                player.resetFallDistance();
                skill.reportActivity(player, true);
                if (ticks % 8 == 0) {
                    AeromanipVfx.field(initialLevel,
                            new Vec3(player.getX(), player.getBoundingBox().minY + 0.05, player.getZ()),
                            0.72);
                }
                ticks++;
            }

            @Override
            protected void onUnregistered() {
                SkillSounds.LAMINAR_BUFFER_EXPIRE.play(player);
                ended = true;
                usageLease.close();
                HOVERS.remove(player, this);
                AirMobility.setSupport(player, AirMobility.NONE, 0.0);
            }
        }
    }

    @EventBusSubscriber
    public static final class Events {
        private Events() {
        }

        @SubscribeEvent
        public static void onEntityTick(EntityTickEvent.Post event) {
            if (!(event.getEntity() instanceof LivingEntity living)
                    || !(living.level() instanceof ServerLevel level)
                    || living.isRemoved()) return;
            var skill = Skills.LAMINAR_BUFFER.get();
            if (living instanceof ServerPlayer player
                    && !skill.isEnabled(player)
                    && Server.isBufferActive(player)) {
                AbilitySystemServer.getSystem(player).releaseMaintenanceOccupation(
                        player.getUUID(), skill.getKeyString());
            }
            if (living instanceof ServerPlayer player && Server.HOVERS.containsKey(player)) return;
            var owner = findOwner(level, living, skill);
            var mode = owner != null && !AirMobility.hasMovementPriority(living)
                    ? AirMobility.SLOW_FALL : AirMobility.NONE;
            AirMobility.setSupport(living, mode, 0.0);
            AirMobility.applySupport(living);
        }

        @SubscribeEvent
        public static void onJump(LivingEvent.LivingJumpEvent event) {
            var living = event.getEntity();
            if (AirMobility.hasMovementPriority(living)) return;
            if (living.level() instanceof ServerLevel level) {
                if (findOwner(level, living, Skills.LAMINAR_BUFFER.get()) == null) return;
            } else if (AirMobility.mode(living) != AirMobility.SLOW_FALL) return;
            living.setDeltaMovement(boostedJumpVelocity(living.getDeltaMovement()));
            if (!(living instanceof Player)) living.hurtMarked = true;
        }

        private static @Nullable ServerPlayer findOwner(
                ServerLevel level,
                LivingEntity target,
                LaminarBuffer skill
        ) {
            for (var owner : level.players()) {
                if (!owner.isAlive() || !skill.isEnabled(owner) || !Server.isBufferActive(owner)) continue;
                if (target == owner) return owner;
                if (!skill.hasProficiencyMilestone(owner, 1)
                        || owner.distanceToSqr(target) > ALLY_RADIUS * ALLY_RADIUS) continue;
                if (TeamRelations.areAllied(owner, target)
                        || target instanceof TamableAnimal animal && animal.isOwnedBy(owner)) {
                    return owner;
                }
            }
            return null;
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class StartPacket extends Packet<ServerGamePacketListenerImpl, StartPacket> {
        public static final StartPacket INSTANCE = new StartPacket();
        public static final StreamCodec<ByteBuf, StartPacket> CODEC = StreamCodec.unit(INSTANCE);

        private StartPacket() {
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, StartPacket> getPacketType() {
            return PacketTypes.LAMINAR_BUFFER_START.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class StopPacket extends Packet<ServerGamePacketListenerImpl, StopPacket> {
        public static final StopPacket INSTANCE = new StopPacket();
        public static final StreamCodec<ByteBuf, StopPacket> CODEC = StreamCodec.unit(INSTANCE);

        private StopPacket() {
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, StopPacket> getPacketType() {
            return PacketTypes.LAMINAR_BUFFER_STOP.get();
        }
    }
}
