package org.academy.internal.common.ability.teleport.skills.lv2;

import org.lwjgl.glfw.GLFW;
import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.input.InputSystem;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.common.structure.StructureTeleports;
import org.academy.api.server.ability.AbilityCastPresentation;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.client.hud.ability.ToggleStatusHud;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.teleport.targeting.TeleportSafety;
import org.academy.internal.common.ability.teleport.targeting.TeleportStructures;
import org.academy.internal.common.ability.teleport.targeting.TeleportSync;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.structure.upgrade.control.OrientationBackendAccess;
import org.academy.internal.common.structure.upgrade.lifecycle.LiveStructureProvenance;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.academy.internal.server.team.TeamRelations;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.List;

public class SpatialSynergy extends Skill {
    private static final float RADIUS = 4.0f;

    public SpatialSynergy() {
        super(Builder
                .of(AbilityCategories.TELEPORT.get())
                .level(AbilityLevel.LEVEL2)
                .energyCost(10_000)
                .passive()
                .initiallyDisabled()
                .maintenanceCost(20)
                .iterationTicks(5)
                .maxStacks(NO_STACK_LIMIT)
                .maxSkillLevel(0)
                .dependsOn(Skills.SELF_TELEPORT)
        );
    }

    @Override
    public void initClient() {
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);

        InputSystem.addKeyBinding(Client.KEY_NAME_TOGGLE, Client.CONFIG.getKeyBinding(Client.KEY_NAME_TOGGLE,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_H,
                        InputConstants.PRESS, GLFW.GLFW_MOD_ALT)
        ), ctx -> Client.onToggle());
        ToggleStatusHud.Companion.registerStateProvider(Skills.SPATIAL_SYNERGY.get(),
                () -> AbilitySystemClient.canUseSkillSilently(Skills.SPATIAL_SYNERGY.get()));
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Client {
        public static final String KEY_NAME_TOGGLE = SkillNames.SPATIAL_SYNERGY + "_toggle";
        public static Config CONFIG = new Config();

        public static void onToggle() {
            if (!AbilitySystemClient.beginToggleRequest(Skills.SPATIAL_SYNERGY.get())) return;
            MisakaNetworkClient.send(TogglePacket.INSTANCE);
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

    public static final class Server {
        @SubscribePacket
        public static void handleToggle(TogglePacket packet) {
            var player = packet.getPacketListener().getPlayer();
            var skill = Skills.SPATIAL_SYNERGY.get();
            var wasEnabled = skill.isEnabled(player);
            skill.toggle(player);
            if (wasEnabled != skill.isEnabled(player)) (wasEnabled ? SkillSounds.SPATIAL_SYNERGY_OFF : SkillSounds.SPATIAL_SYNERGY_ON).play(player);
            if (!wasEnabled && skill.isEnabled(player)) {
                AbilityCastPresentation.triggerPose(player, SkillCastPoseId.TELEPORT_COOP_LINK, 11);
            }
        }

        public static void teleportNearbyTeam(ServerPlayer owner, ServerLevel destinationLevel,
                                              Vec3 ownerDestination) {
            if (!Skills.SPATIAL_SYNERGY.get().isEnabled(owner)) return;
            var skill = Skills.SPATIAL_SYNERGY.get();
            var milestone = skill.getEffectiveProficiencyMilestone(owner);
            var radius = skill.scaledRange(owner, milestone >= 2 ? 6.0f : RADIUS);
            var origin = owner.position();
            var nearby = owner.serverLevel().getEntitiesOfClass(
                    ServerPlayer.class,
                    owner.getBoundingBox().inflate(radius),
                    player -> player != owner && player.isAlive()
                            && TeamRelations.areTeammates(owner, player)
                            && player.distanceToSqr(owner) <= radius * radius
            );
            for (var teammate : nearby) {
                var desired = ownerDestination.add(teammate.position().subtract(origin));
                var safe = TeleportSafety.findSafe(teammate, destinationLevel, desired);
                if (safe == null) continue;
                if (TeleportSync.teleportInstantly(teammate, destinationLevel, safe)) SkillSounds.SPATIAL_SYNERGY_CARRY.play(teammate);
                teammate.resetFallDistance();
            }
            if (milestone < 3) return;
            var extras = owner.serverLevel().getEntitiesOfClass(
                    LivingEntity.class,
                    owner.getBoundingBox().inflate(radius),
                    entity -> entity != owner && !(entity instanceof ServerPlayer)
                            && entity.isAlive() && entity.distanceToSqr(owner) <= radius * radius
                            && (TeamRelations.areAllied(owner, entity)
                            || entity instanceof TamableAnimal tame && tame.isOwnedBy(owner))
            );
            var system = AbilitySystemServer.getSystem(owner);
            var processed = 0;
            for (var entity : extras) {
                if (processed >= 96 || entity.isPassenger()) continue;
                if (!system.tryTimedOccupation(owner.getUUID(), 10.0f, skill, skill.getIterationTicks(owner))) {
                    break;
                }
                var desired = ownerDestination.add(entity.position().subtract(origin));
                var safe = TeleportSafety.findSafe(entity, destinationLevel, desired);
                if (safe == null) continue;
                teleportEntity(entity, destinationLevel, safe);
                entity.resetFallDistance();
                processed++;
            }
            if (destinationLevel != owner.serverLevel() || !LiveStructureProvenance.healthy(owner.serverLevel().getServer())) return;
            final List<OrientationBackendAccess.Body> structures;
            try { structures = TeleportStructures.intersecting(owner.serverLevel(), owner.getBoundingBox().inflate(radius)); }
            catch (IllegalArgumentException unavailable) { return; }
            for (var body : structures) {
                if (processed >= 96) break;
                var metadata = LiveStructureProvenance.metadata(owner.serverLevel().getServer(), body.reference()).orElse(null);
                if (metadata == null || metadata.ownerId().filter(owner.getUUID()::equals).isEmpty()) continue;
                var center = body.motion().pose().localToWorldPoint(body.motion().localCenterOfMass());
                if (center.distanceToSqr(origin) > radius * radius) continue;
                var request = new StructureTeleports.Request(body.reference(), body.runtimeId(), ownerDestination.add(center.subtract(origin)), null);
                if (StructureTeleports.check(owner.serverLevel(), owner, request) != StructureTeleports.Result.READY) continue;
                if (!system.tryTimedOccupation(owner.getUUID(), 10.0f, skill, skill.getIterationTicks(owner))) break;
                if (StructureTeleports.teleport(owner.serverLevel(), owner, request) == StructureTeleports.Result.TELEPORTED) processed++;
            }
        }

        private static void teleportEntity(Entity entity, ServerLevel destinationLevel, Vec3 safe) {
            if (TeleportSync.teleportInstantly(entity, destinationLevel, safe)) SkillSounds.SPATIAL_SYNERGY_CARRY.play(destinationLevel, safe);
        }
    }

    @EventBusSubscriber
    public static final class Events {
        @SubscribeEvent
        public static void onPlayerTick(PlayerTickEvent.Post event) {
            if (!(event.getEntity() instanceof ServerPlayer player)) return;
            var skill = Skills.SPATIAL_SYNERGY.get();
            if (!skill.isEnabled(player)) return;
            var system = AbilitySystemServer.getSystem(player);
            if (!player.isAlive() || player.hasDisconnected()
                    || !system.ensurePermanentOccupation(
                    player.getUUID(),
                    skill.getMaintenanceCost(player),
                    skill
            )) {
                if (skill.isEnabled(player)) skill.toggle(player);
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
            return PacketTypes.SPATIAL_SYNERGY_TOGGLE.get();
        }
    }
}
