package org.academy.internal.common.ability.teleport.skills.lv5;

import org.academy.api.client.resources.sounds.SkillSoundClient;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.server.ability.AbilityCastPresentation;

import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.ability.ClientContext;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.input.MouseScrollEvent;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.academy.api.client.renderer.TargetSelectionRenderer;
import org.academy.api.client.resources.R;
import org.academy.api.client.util.ClientUtil;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.DevCondition;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.common.structure.StructureRef;
import org.academy.api.common.structure.StructureTeleports;
import org.academy.api.server.team.TeamRelations;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.teleport.targeting.TeleportSafety;
import org.academy.internal.common.ability.teleport.targeting.TeleportSync;
import org.academy.internal.common.ability.teleport.targeting.TeleportStructures;
import org.academy.internal.common.ability.teleport.skills.lv3.LocationTeleport;
import org.academy.internal.common.ability.teleport.skills.lv4.QuickLocationTeleport;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.entitycontrol.MultipartEntityTargeting;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.structure.upgrade.control.OrientationBackendAccess;
import org.academy.internal.common.structure.upgrade.lifecycle.LiveStructureProvenance;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.List;
import java.util.Objects;

public final class DefensiveTeleport extends Skill {
    static final double SELECTION_SIZE = 5.0;
    static final double MAX_SELECTION_DISTANCE = 20.0;
    static final double MAX_SELECTION_OFFSET_SQR = 2.0
            * MAX_SELECTION_DISTANCE * MAX_SELECTION_DISTANCE;

    public DefensiveTeleport() {
        super(Builder.of(AbilityCategories.TELEPORT.get())
                .level(AbilityLevel.LEVEL5)
                .energyCost(100_000)
                .cpCost(20)
                .iterationTicks(10)
                .maxStacks(20)
                .dependsOn(Skills.QUICK_LOCATION_TELEPORT)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL5))
                .devCondition(new DevCondition.DependencyCondition(
                        "Quick Location Teleport", "academy:quick_location_teleport")));
    }

    @Override
    public void initClient() {
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        InputSystem.addKeyBinding(Client.KEY_NAME_START, Client.CONFIG.getKeyBindingMigratingDefaults(
                Client.KEY_NAME_START,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_N,
                        InputConstants.PRESS, 0),
                InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_X,
                        InputConstants.PRESS, 0)), _ -> Client.start());
        InputSystem.addKeyBinding(Client.KEY_NAME_END, Client.CONFIG.getKeyBindingMigratingDefaults(
                Client.KEY_NAME_END,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_N,
                        InputConstants.RELEASE, 0),
                InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_X,
                        InputConstants.RELEASE, 0)), _ -> Client.end());
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Client {
        public static final AbilitySystemClient.SkillInfo SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AbilityCategories.TELEPORT.get(),
                new AbilitySystemClient.SkillInfo(
                        Skills.DEFENSIVE_TELEPORT.get(),
                        List.of(QuickLocationTeleport.Client.SKILL_INFO),
                        R.textures.defensive_teleport_icon,
                        30,
                        30
                )
        );
        public static final String KEY_NAME_START = SkillNames.DEFENSIVE_TELEPORT + "_start";
        public static final String KEY_NAME_END = SkillNames.DEFENSIVE_TELEPORT + "_end";
        public static Config CONFIG = new Config();
        private static @Nullable SelectionContext current;

        private Client() {
        }

        private static void start() {
            var player = Minecraft.getInstance().player;
            if (ClientUtil.hasScreen() || player == null || current != null
                    || !AbilitySystemClient.canUseSkill(Skills.DEFENSIVE_TELEPORT.get())) return;
            current = new SelectionContext();
            AbilitySystemClient.registerContext(current);
            SkillSoundClient.playLocal(SkillSounds.DEFENSIVE_TELEPORT_FRAME);
        }

        private static void end() {
            if (current == null) return;
            var center = current.center;
            current.cleanup();
            if (!ClientUtil.hasScreen()) MisakaNetworkClient.send(new TogglePacket(center));
        }

        private static final class SelectionContext extends ClientContext {
            private double distance = 6.0;
            private Vec3 center = Vec3.ZERO;

            @SubscribeEvent
            public void onScroll(MouseScrollEvent event) {
                distance = Mth.clamp(distance + event.yOffset, 2.5, MAX_SELECTION_DISTANCE);
                event.setCanceled(true);
            }

            @SubscribeEvent
            public void onRender(LevelRenderEvent event) {
                var minecraft = Minecraft.getInstance();
                var player = minecraft.player;
                if (player == null || player.isRemoved()) {
                    cleanup();
                    return;
                }
                var frame = event.getPartialTick();
                var phase = TemporalEntityPresentation.samplePhase(player, frame);
                var camera = minecraft.gameRenderer.mainCamera();
                var selectionOffset = selectionOffset(
                        player.getViewVector(phase),
                        new Vec3(camera.forwardVector()),
                        camera.yRot(),
                        minecraft.options.getCameraType().isFirstPerson(),
                        distance
                );
                center = TemporalEntityPresentation.sampleEyePosition(player, frame, phase)
                        .add(selectionOffset);
                var size = AbilitySystemClient.getSkillProficiencyMilestone(Skills.DEFENSIVE_TELEPORT.get()) >= 2
                        ? 7.0 : SELECTION_SIZE;
                var half = size / 2.0;
                var box = new AABB(center.x - half, center.y - half, center.z - half,
                        center.x + half, center.y + half, center.z + half);
                var selected = minecraft.level == null ? List.<Entity>of()
                        : minecraft.level.getEntities(player, box,
                                entity -> isPreviewThreat(
                                        player, MultipartEntityTargeting.root(entity)))
                        .stream()
                        .map(MultipartEntityTargeting::resolve)
                        .filter(Objects::nonNull)
                        .distinct()
                        .toList();
                TargetSelectionRenderer.renderRegion(event, this, box, TargetSelectionRenderer.Palette.TELEPORT);
                for (var entity : selected) {
                    TargetSelectionRenderer.renderEntity(event, entity, entity,
                            TargetSelectionRenderer.Palette.TELEPORT, TargetSelectionRenderer.State.SECONDARY);
                }
            }

            private static boolean isPreviewThreat(Player player, Entity entity) {
                if (entity == player || !entity.isAlive() || entity.isRemoved()) return false;
                if (entity instanceof Projectile projectile) {
                    var owner = projectile.getOwner();
                    return owner != player && !TeamRelations.areAllied(player, owner);
                }
                if (!(entity instanceof LivingEntity living) || TeamRelations.areAllied(player, living)) return false;
                if (PvpSetting.shouldPrevent(player, living)) return false;
                if (living instanceof Player target) {
                    return !target.isCreative() && !target.isSpectator();
                }
                return living instanceof Enemy || living instanceof Mob mob && mob.getTarget() == player;
            }

            private void cleanup() {
                AbilitySystemClient.unregisterContext(this);
                if (current == this) current = null;
            }
        }

        public static class Config extends KeyBindingConfig {
            public static final class Action implements TypeHandler<Config> {
                public static final TypeHandler<Config> INSTANCE = new Action();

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

    static AABB cameraRelativeBox(AABB worldBox, Vec3 cameraPosition) {
        return worldBox.move(
                -cameraPosition.x,
                -cameraPosition.y,
                -cameraPosition.z
        );
    }

    static Vec3 selectionOffset(
            Vec3 playerViewVector,
            Vec3 cameraViewVector,
            float cameraYRot,
            boolean firstPerson,
            double distance
    ) {
        if (firstPerson) return playerViewVector.scale(distance);

        var horizontalForward = new Vec3(cameraViewVector.x, 0.0, cameraViewVector.z);
        if (horizontalForward.lengthSqr() < 1.0e-6) {
            horizontalForward = Vec3.directionFromRotation(0.0f, cameraYRot);
        } else {
            horizontalForward = horizontalForward.normalize();
        }
        return horizontalForward.scale(distance)
                .add(0.0, cameraViewVector.y * distance, 0.0);
    }

    public static final class Server {
        private Server() {
        }

        @SubscribePacket
        public static void handleToggle(TogglePacket packet) {
            var player = packet.getPacketListener().getPlayer();
            var center = packet.center;
            if (!finite(center) || center.distanceToSqr(player.getEyePosition())
                    > MAX_SELECTION_OFFSET_SQR) return;
            var mark = LocationTeleport.Server.getDefensiveMark(player);
            if (mark == null) return;
            var destinationLevel = LocationTeleport.Server.resolveLevel(player, mark);
            if (destinationLevel == null || !player.level().hasChunkAt(BlockPos.containing(center))) {
                return;
            }
            LocationTeleport.Server.forceDestinationChunk(destinationLevel, mark.x(), mark.z(),
                    "defensive_teleport_" + player.getStringUUID());
            destinationLevel.getChunk(mark.x() >> 4, mark.z() >> 4);
            var destination = new Vec3(mark.x() + 0.5, mark.y() + 0.5, mark.z() + 0.5);
            var skill = Skills.DEFENSIVE_TELEPORT.get();
            var milestone = skill.getEffectiveProficiencyMilestone(player);
            var size = milestone >= 2 ? 7.0 : SELECTION_SIZE;
            var half = size / 2.0;
            var selection = new AABB(center.x - half, center.y - half, center.z - half,
                    center.x + half, center.y + half, center.z + half);
            var selected = player.level().getEntities(player, selection,
                            entity -> isSelectedThreat(
                                    player, MultipartEntityTargeting.root(entity)))
                    .stream()
                    .map(MultipartEntityTargeting::resolve)
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();
            final List<OrientationBackendAccess.Body> structures;
            try { structures = TeleportStructures.intersecting(player.level(), selection).stream()
                    .filter(body -> body.linearVelocity().lengthSqr() >= 1.0
                            && body.linearVelocity().dot(player.position().subtract(body.motion().pose()
                            .localToWorldPoint(body.motion().localCenterOfMass()))) > 0)
                    .filter(body -> !friendlyStructure(player, body.reference()))
                    .toList();
            } catch (IllegalArgumentException unavailable) { return; }
            if (selected.isEmpty() && structures.isEmpty()) return;

            skill.executeActive(player, (ctx, _) -> {
                var index = 0;
                var moved = false;
                for (var entity : selected) {
                    if (!EntityMotionGuard.canApplyMotionFrom(player, entity)) continue;
                    var offsetX = index % 3 - 1;
                    var offsetZ = index / 3 % 3 - 1;
                    var desired = destination.add(offsetX * 0.55, 0, offsetZ * 0.55);
                    var safe = TeleportSafety.findSafe(entity, destinationLevel, desired);
                    if (safe == null) continue;
                    moved |= TeleportSync.teleportInstantly(entity, destinationLevel, safe);
                    entity.resetFallDistance();
                    if (ctx.milestone() >= 3) {
                        if (entity instanceof Projectile projectile) {
                            projectile.setOwner(null);
                            projectile.setDeltaMovement(projectile.getDeltaMovement().scale(0.5));
                        } else if (entity instanceof LivingEntity living) {
                            living.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 60, 0));
                        }
                    }
                    index++;
                }
                if (destinationLevel == player.level()) {
                    for (var body : structures) {
                        var centerOfMass = body.motion().pose().localToWorldPoint(body.motion().localCenterOfMass());
                        moved |= StructureTeleports.teleport(player.level(), player, new StructureTeleports.Request(
                                body.reference(), body.runtimeId(), destination.add(centerOfMass.subtract(center)), null))
                                == StructureTeleports.Result.TELEPORTED;
                    }
                }
                if (moved) SkillSounds.DEFENSIVE_TELEPORT_SWEEP.play(player);
                if (moved) AbilityCastPresentation.triggerPose(player, SkillCastPoseId.TELEPORT_SPATIAL_SLICE, 10);
            });
        }

        static boolean isSelectedThreat(ServerPlayer player, Entity entity) {
            if (entity == player || !entity.isAlive() || entity.isRemoved()) return false;
            if (!EntityMotionGuard.canApplyMotionFrom(player, entity)) return false;
            if (entity instanceof Projectile projectile) {
                var owner = projectile.getOwner();
                return owner != player && !TeamRelations.areAllied(player, owner);
            }
            if (!(entity instanceof LivingEntity living) || TeamRelations.areAllied(player, living)) return false;
            if (PvpSetting.shouldPrevent(player, living)) return false;
            if (living instanceof ServerPlayer target) {
                return !target.isCreative() && !target.isSpectator();
            }
            return living instanceof Enemy || living instanceof Mob mob && mob.getTarget() == player;
        }

        private static boolean friendlyStructure(ServerPlayer player, StructureRef reference) {
            var metadata = LiveStructureProvenance
                    .metadata(player.level().getServer(), reference).orElse(null);
            if (metadata == null || metadata.ownerId().isEmpty()) return false;
            var ownerId = metadata.ownerId().orElseThrow();
            if (ownerId.equals(player.getUUID())) return true;
            var owner = player.level().getServer().getPlayerList().getPlayer(ownerId);
            return owner != null && TeamRelations.areAllied(player, owner);
        }

        private static boolean finite(Vec3 value) {
            return value != null && Double.isFinite(value.x)
                    && Double.isFinite(value.y) && Double.isFinite(value.z);
        }
    }

    /**
     * Compatibility helper retained for existing behavioral tests.
     */
    public static final class Events {
        private Events() {
        }

        static boolean isHeadingToward(Vec3 velocity, Vec3 toPlayer) {
            return velocity.lengthSqr() > 1.0e-8 && velocity.dot(toPlayer) > 0;
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class TogglePacket extends Packet<ServerGamePacketListenerImpl, TogglePacket> {
        public static final StreamCodec<ByteBuf, TogglePacket> CODEC = Vec3.STREAM_CODEC
                .map(TogglePacket::new, packet -> packet.center);
        private final Vec3 center;

        public TogglePacket(Vec3 center) {
            this.center = center;
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, TogglePacket> getPacketType() {
            return PacketTypes.DEFENSIVE_TELEPORT_TOGGLE.get();
        }
    }
}
