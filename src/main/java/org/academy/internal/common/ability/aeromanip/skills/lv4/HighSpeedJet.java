package org.academy.internal.common.ability.aeromanip.skills.lv4;

import net.minecraft.client.multiplayer.ClientLevel;
import org.academy.api.client.resources.sounds.SkillSoundClient;
import org.academy.api.common.structure.StructureHit;
import org.academy.api.common.structure.StructureQueries;
import org.academy.api.server.ability.AbilityCastPresentation;
import org.academy.api.server.ability.WorldBlockTargets;
import org.academy.internal.client.sublevel.SubLevelClientState;
import org.academy.internal.client.structure.NativeStructureRaycast;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.world.entity.structure.NativeStructureProjectionEntity;

import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import org.academy.internal.common.ability.program.ProgramProjection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.academy.AcademyCraft;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.ability.ClientContext;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.api.client.render.Render;
import org.academy.api.client.renderer.LineBoxRenderer;
import org.academy.api.client.resources.R;
import org.academy.api.client.util.ClientUtil;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.DevCondition;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.client.ability.aeromanip.HighSpeedJetHighlightClient;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.aeromanip.config.AeromanipConfig;
import org.academy.internal.common.ability.aeromanip.movement.HighSpeedJetStructureService;
import org.academy.internal.common.ability.aeromanip.skills.lv1.AirflowJet;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.common.world.entity.EntityTypes;
import org.academy.internal.common.world.entity.skill.HighSpeedJetNozzle;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

public final class HighSpeedJet extends Skill {
    private static final double PLACEMENT_RANGE = 8.0;
    public static final double NOZZLE_RETENTION_RANGE = 64.0;

    public HighSpeedJet() {
        super(Builder.of(AbilityCategories.AEROMANIP.get())
                .level(AbilityLevel.LEVEL4)
                .energyCost(60_000)
                .iterationTicks(15)
                .maxStacks(5)
                .dependsOn(Skills.AIRFLOW_JET)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL4)));
    }

    static int maximumNozzles(int milestone) {
        return milestone >= 1 ? 12 : 8;
    }

    static int activationDuration(int milestone) {
        return milestone >= 2 ? 60 : 40;
    }

    public static float activationCpCost(int nozzleCount) {
        return 8.0f + Math.max(0, nozzleCount) * 2.0f;
    }

    public static float activationAirCost(int nozzleCount) {
        return Math.max(0, nozzleCount) * 8.0f;
    }

    static Vec3 towardPlayerDirection(Vec3 playerEye, AABB targetBounds, Vec3 fallback) {
        var direction = playerEye == null || targetBounds == null
                ? Vec3.ZERO
                : playerEye.subtract(targetBounds.getCenter());
        if (direction.lengthSqr() <= 1.0e-8 && fallback != null) direction = fallback;
        return direction.lengthSqr() <= 1.0e-8
                ? new Vec3(0.0, 1.0, 0.0)
                : direction.normalize();
    }

    public static Vec3 entityThrustDirection(Vec3 nozzleDirection) {
        return nozzleDirection == null || nozzleDirection.lengthSqr() <= 1.0e-8
                ? Vec3.ZERO
                : nozzleDirection.normalize().scale(-1.0);
    }

    public static boolean isOutsideNozzleRetentionRange(
            Vec3 ownerPosition,
            Vec3 nozzlePosition
    ) {
        if (ownerPosition == null || nozzlePosition == null) return false;
        var distanceSqr = ownerPosition.distanceToSqr(nozzlePosition);
        return Double.isFinite(distanceSqr)
                && distanceSqr > NOZZLE_RETENTION_RANGE * NOZZLE_RETENTION_RANGE;
    }

    static InputSystem.KeyCombination defaultStructureLaunchBinding() {
        return InputSystem.combo(
                InputSystem.InputType.KEYBOARD,
                InputConstants.KEY_H,
                InputConstants.RELEASE,
                InputConstants.MOD_SHIFT
        );
    }

    @Override
    public void initClient() {
        HighSpeedJetHighlightClient.init();
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        var defaultPlacementBinding = InputSystem.combo(
                InputSystem.InputType.KEYBOARD,
                InputConstants.KEY_H,
                InputSystem.ANY_ACTION,
                InputConstants.MOD_ALT);
        var placementBinding = Client.CONFIG.getKeyBindingMigratingDefaults(
                Client.KEY_NAME_PLACE,
                defaultPlacementBinding,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_G,
                        InputSystem.ANY_ACTION, InputConstants.MOD_ALT));
        if (placementBinding.action() != InputSystem.ANY_ACTION) {
            placementBinding = new InputSystem.KeyCombination(
                    placementBinding.type(), placementBinding.keys(), InputSystem.ANY_ACTION,
                    placementBinding.modifiers(), placementBinding.availableWhenScreen(),
                    placementBinding.unbound());
            Client.CONFIG.setKeyBinding(Client.KEY_NAME_PLACE, placementBinding);
            AcademyCraftClient.Config.INSTANCE.save();
        }
        InputSystem.addMaintainedKeyBinding(
                Client.KEY_NAME_PLACE,
                placementBinding,
                _ -> Client.startPlacement(),
                _ -> Client.finishPlacement());
        var defaultActivationBinding = InputSystem.combo(
                InputSystem.InputType.KEYBOARD,
                InputConstants.KEY_H,
                InputConstants.RELEASE,
                0);
        var activationBinding = Client.CONFIG.getKeyBindingMigratingDefaults(
                Client.KEY_NAME_ACTIVATE,
                defaultActivationBinding,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_H,
                        InputConstants.RELEASE, InputConstants.MOD_ALT));
        InputSystem.addKeyBinding(
                Client.KEY_NAME_ACTIVATE,
                activationBinding,
                _ -> Client.activate(false));
        var defaultStructureLaunchBinding = defaultStructureLaunchBinding();
        var structureLaunchBinding = Client.CONFIG.getKeyBinding(
                Client.KEY_NAME_LAUNCH_STRUCTURE,
                defaultStructureLaunchBinding);
        InputSystem.addKeyBinding(
                Client.KEY_NAME_LAUNCH_STRUCTURE,
                structureLaunchBinding,
                _ -> Client.activate(true));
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
                                Skills.HIGH_SPEED_JET.get(),
                                List.of(AirflowJet.Client.SKILL_INFO),
                                R.textures.high_speed_jet_icon,
                                40,
                                136));
        public static final String KEY_NAME_PLACE = SkillNames.HIGH_SPEED_JET + "_place";
        public static final String KEY_NAME_ACTIVATE = SkillNames.HIGH_SPEED_JET + "_activate";
        public static final String KEY_NAME_LAUNCH_STRUCTURE =
                SkillNames.HIGH_SPEED_JET + "_launch_structure";
        public static Config CONFIG = new Config();
        private static PlacementContext placementContext;

        private Client() {
        }

        private static void startPlacement() {
            if (placementContext != null || ClientUtil.hasScreen()
                    || !AbilitySystemClient.canToggleSkill(Skills.HIGH_SPEED_JET.get())
                    || AbilitySystemClient.getSkillData(Skills.HIGH_SPEED_JET.get())
                    .map(data -> !data.isEnabled()).orElse(true)) return;
            var player = Minecraft.getInstance().player;
            if (player == null) return;
            placementContext = new PlacementContext(player);
            AbilitySystemClient.registerContext(placementContext);
            SkillSoundClient.playLocal(SkillSounds.HIGH_SPEED_JET_AIM);
        }

        private static void finishPlacement() {
            var context = placementContext;
            if (context == null) return;
            var hasTarget = context.hasTarget();
            context.cleanup();
            if (hasTarget && !ClientUtil.hasScreen()) MisakaNetworkClient.send(PlacePacket.INSTANCE);
        }

        private static void activate(boolean launchStructure) {
            if (AbilitySystemClient.canUseSkill(Skills.HIGH_SPEED_JET.get())) {
                MisakaNetworkClient.send(new ActivatePacket(launchStructure));
            }
        }

        private static final class PlacementContext extends ClientContext {
            private final LocalPlayer player;
            private PlacementTarget target;

            private PlacementContext(LocalPlayer player) {
                this.player = player;
                updateTarget(0.0f);
            }

            @SubscribeEvent
            public void onLevelRender(LevelRenderEvent event) {
                if (placementContext != this || player.isRemoved() || ClientUtil.hasScreen()
                        || !AbilitySystemClient.canToggleSkill(Skills.HIGH_SPEED_JET.get())) {
                    cleanup();
                    return;
                }
                var target = updateTarget(event.getPartialTick());
                if (!(target instanceof BlockPlacement(var blockPos, var blockFace))) return;
                var camera = Minecraft.getInstance().gameRenderer.mainCamera().position();
                var matrices = event.getMatrixStack();
                matrices.pushPose();
                matrices.translate((float) -camera.x, (float) -camera.y, (float) -camera.z);
                event.submitCustomGeometry(Render.RenderTypes.MINE_DETECT_LINES, (snapshot, consumer) -> {
                    var state = player.level().getBlockState(blockPos);
                    var shape = state.getShape(player.level(), blockPos);
                    var box = shape.isEmpty()
                            ? new AABB(blockPos)
                            : shape.bounds().move(blockPos);
                    LineBoxRenderer.renderFace(
                            snapshot, consumer, box, blockFace, 1.0f, 1.0f, 1.0f, 1.0f);
                });
                matrices.popPose();
            }

            private PlacementTarget updateTarget(float partialTick) {
                float phase = TemporalEntityPresentation.samplePhase(player, partialTick);
                var eye = TemporalEntityPresentation.sampleEyePosition(player, partialTick, phase);
                target = resolvePlacementTarget(player, partialTick, eye, player.getViewVector(phase));
                HighSpeedJetHighlightClient.setPreviewEntity(
                        target instanceof EntityPlacement entity ? entity.entity() : null);
                return target;
            }

            private boolean hasTarget() {
                var partialTick = Minecraft.getInstance().getDeltaTracker()
                        .getGameTimeDeltaPartialTick(false);
                return updateTarget(partialTick) != null;
            }

            private void cleanup() {
                HighSpeedJetHighlightClient.clearPreview();
                AbilitySystemClient.unregisterContext(this);
                if (placementContext == this) placementContext = null;
            }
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
        private Server() {
        }

        @SubscribePacket
        public static void handlePlace(PlacePacket packet) {
            var player = packet.getPacketListener().getPlayer();
            var skill = Skills.HIGH_SPEED_JET.get();
            var level = player.level();
            if (!skill.isEnabled(player)) return;
            var target = resolvePlacementTarget(player);
            if (target == null) return;
            var loaded = ownedNozzles(level, player);
            var existing = loaded.stream()
                    .filter(nozzle -> matches(nozzle, target))
                    .findFirst()
                    .orElse(null);
            if (existing != null) {
                SkillSounds.HIGH_SPEED_JET_REMOVE.play(existing);
                existing.discard();
                return;
            }
            var configuredMaximum = resolvedMaximumNozzles(player, skill);
            if (loaded.size() >= configuredMaximum) return;
            if (target instanceof BlockPlacement(var blockPos, var blockFace)
                    && !level.getBlockState(blockPos)
                    .isFaceSturdy(level, blockPos, blockFace)) return;
            tryPlaceNozzle(player, target, false, 1.0f);
        }

        @SubscribePacket
        public static void handleActivate(ActivatePacket packet) {
            var player = packet.getPacketListener().getPlayer();
            var skill = Skills.HIGH_SPEED_JET.get();
            var level = player.level();
            if (!skill.isEnabled(player)) return;
            if (packet.launchStructure()) {
                var target = resolvePlacementTarget(player);
                if (target instanceof EntityPlacement entity
                        && entity.entity() instanceof Projectile projectile) {
                    var projectileNozzles = ownedNozzles(level, player).stream()
                            .filter(nozzle -> nozzle.isAttachedTo(projectile))
                            .toList();
                    if (!activateNozzles(player, skill, projectileNozzles)) {
                        player.sendOverlayMessage(Component.translatable(
                                "message.academy.high_speed_jet.projectile_launch_rejected"));
                    }
                    return;
                }
                if (target instanceof StructurePlacement mounted && mounted.hit() != null) {
                    var nozzles = ownedNozzles(level, player).stream()
                            .filter(nozzle -> nozzle.isAttachedTo(mounted.hit().block().structure())).toList();
                    if (!activateNozzles(player, skill, nozzles)) {
                        player.sendOverlayMessage(Component.translatable(
                                "message.academy.high_speed_jet.structure_launch_rejected"));
                    }
                    return;
                }
                if (!(target instanceof BlockPlacement(var blockPos, var blockFace))) {
                    player.sendOverlayMessage(Component.translatable(
                            "message.academy.high_speed_jet.structure_target_required"));
                    return;
                }
                var duration = Math.max(1, Math.round(
                        activationDuration(skill.getEffectiveProficiencyMilestone(player))
                                * AeromanipConfig.durationMultiplier(
                                player, SkillNames.HIGH_SPEED_JET)));
                var launched = HighSpeedJetStructureService.launch(
                        player,
                        new HighSpeedJetStructureService.LaunchRequest(
                                blockPos,
                                blockFace,
                                null,
                                HighSpeedJetStructureService.DEFAULT_STRUCTURE_RADIUS,
                                1.0f,
                                duration,
                                true
                        ),
                        1.0f
                );
                if (launched.isPresent()) SkillSounds.HIGH_SPEED_JET_LAUNCH.play(player);
                if (launched.isEmpty()) {
                    player.sendOverlayMessage(Component.translatable(
                            "message.academy.high_speed_jet.structure_launch_rejected"));
                }
                return;
            }
            var nozzles = ownedNozzles(level, player);
            activateNozzles(player, skill, nozzles);
        }

        private static boolean activateNozzles(
                ServerPlayer player,
                HighSpeedJet skill,
                List<HighSpeedJetNozzle> requestedNozzles
        ) {
            if (requestedNozzles == null || requestedNozzles.isEmpty()) return false;
            var maximum = resolvedMaximumNozzles(player, skill);
            var resolvedNozzles = List.copyOf(requestedNozzles.size() > maximum
                    ? requestedNozzles.subList(0, maximum)
                    : requestedNozzles);
            var count = resolvedNozzles.size();
            var duration = Math.max(1, Math.round(
                    activationDuration(skill.getEffectiveProficiencyMilestone(player))
                            * AeromanipConfig.durationMultiplier(
                            player, SkillNames.HIGH_SPEED_JET)));
            return skill.executeActiveWithResource(
                    player,
                    _ -> activationCpCost(count),
                    _ -> activationAirCost(count),
                    (_, _) -> {
                        resolvedNozzles.forEach(nozzle -> nozzle.activate(duration));
                        SkillSounds.HIGH_SPEED_JET_IGNITE.play(player);
                        showJetPose(player);
                    });
        }

        private static final Map<ServerPlayer, Set<HighSpeedJetNozzle>> PROJECTED =
                new WeakHashMap<>();

        public static List<HighSpeedJetNozzle> projectedNozzles(ServerPlayer player) {
            var nozzles = PROJECTED.get(player);
            if (nozzles == null) return List.of();
            nozzles.removeIf(nozzle -> nozzle.isRemoved() || !nozzle.projectedFor(player));
            return List.copyOf(nozzles);
        }

        public static HighSpeedJetNozzle placeProjectedNozzle(ServerPlayer player, Object support, Vec3 direction,
                float multiplier, ProgramProjection handle) {
            var target = support instanceof Entity entity
                    ? new EntityPlacement(entity, normalizedDirection(direction))
                    : new BlockPlacement((BlockPos) support, nearestFace(direction));
            var pos = support instanceof Entity entity ? entity.blockPosition() : (BlockPos) support;
            if (!handle.validOrigin(player) || !handle.level().isPositionEntityTicking(pos)
                    || !ProgramProjection.loadedArea(handle.level(), new AABB(pos).inflate(2)))
                throw ProgramProjection.unavailable();
            var nozzle = tryPlaceNozzle(player, target, true, multiplier, handle);
            if (nozzle == null) throw ProgramProjection.unavailable();
            PROJECTED.computeIfAbsent(player, ignored -> Collections.newSetFromMap(new WeakHashMap<>())).add(nozzle);
            return nozzle;
        }

        public static HighSpeedJetNozzle placeTemporaryBlockNozzle(
                ServerPlayer player,
                BlockPos supportPos,
                Vec3 direction,
                float costMultiplier
        ) {
            var face = nearestFace(direction);
            return requirePlacedNozzle(player,
                    new BlockPlacement(supportPos.immutable(), face),
                    costMultiplier);
        }

        public static HighSpeedJetNozzle placeTemporaryEntityNozzle(
                ServerPlayer player,
                Entity support,
                Vec3 direction,
                float costMultiplier
        ) {
            if (support == null || !support.isAlive() || support.isRemoved()
                    || support.level() != player.level()
                    || support instanceof HighSpeedJetNozzle) {
                throw new IllegalArgumentException("Entity cannot support a temporary jet nozzle");
            }
            return requirePlacedNozzle(player,
                    new EntityPlacement(support, normalizedDirection(direction)),
                    costMultiplier);
        }

        public static List<HighSpeedJetNozzle> activateOwnedNozzles(
                ServerPlayer player, int durationTicks, float costMultiplier
        ) {
            return activateOwnedNozzles(player, durationTicks, costMultiplier, Double.POSITIVE_INFINITY);
        }

        public static List<HighSpeedJetNozzle> activateOwnedNozzles(
                ServerPlayer player, int durationTicks, float costMultiplier, double maximumDistance
        ) {
            var level = player.level();
            var nozzles = Double.isFinite(maximumDistance) ? ownedNozzles(level, player, maximumDistance)
                    : ownedNozzles(level, player);
            return activateOwnedNozzles(player, durationTicks, costMultiplier, nozzles);
        }

        public static List<HighSpeedJetNozzle> activateOwnedNozzles(
                ServerPlayer player, int durationTicks, float costMultiplier, List<HighSpeedJetNozzle> candidates
        ) {
            if (!(player.level() instanceof ServerLevel level)
                    || !Skills.HIGH_SPEED_JET.get().isEnabled(player)) {
                throw new IllegalStateException("High-Speed Jet is unavailable");
            }
            if (durationTicks < 1 || durationTicks > 60 * 20) {
                throw new IllegalArgumentException("Jet duration must be between 1 and 1200 ticks");
            }
            requireCostMultiplier(costMultiplier);
            var nozzles = candidates.stream().filter(nozzle -> (nozzle.level() == level || nozzle.projectedFor(player))
                    && !nozzle.isRemoved() && nozzle.isOwnedBy(player)).distinct().toList();
            if (nozzles.isEmpty()) {
                throw new IllegalStateException("No owned jet nozzles are available");
            }
            var skill = Skills.HIGH_SPEED_JET.get();
            var activated = skill.executeActiveWithResource(
                    player,
                    _ -> activationCpCost(nozzles.size())
                            * costMultiplier,
                    _ -> activationAirCost(nozzles.size()),
                    (_, _) -> nozzles.forEach(nozzle -> nozzle.activate(durationTicks)));
            if (!activated) throw new IllegalStateException("Jet activation was rejected");
            showJetPose(player);
            return nozzles;
        }

        public static boolean executeWithResources(
                ServerPlayer player,
                float cpCost,
                float airCost,
                Runnable action
        ) {
            if (player == null || action == null
                    || !Float.isFinite(cpCost) || cpCost < 0.0f
                    || !Float.isFinite(airCost) || airCost < 0.0f) return false;
            var skill = Skills.HIGH_SPEED_JET.get();
            if (!skill.isEnabled(player)) return false;
            return skill.executeActiveWithResource(
                    player,
                    _ -> cpCost,
                    _ -> airCost,
                    (_, _) -> action.run()
            );
        }

        private static HighSpeedJetNozzle requirePlacedNozzle(
                ServerPlayer player,
                PlacementTarget target,
                float costMultiplier
        ) {
            var nozzle = tryPlaceNozzle(player, target, true, costMultiplier);
            if (nozzle == null) {
                throw new IllegalStateException("Jet nozzle placement was rejected");
            }
            return nozzle;
        }

        private static HighSpeedJetNozzle tryPlaceNozzle(
                ServerPlayer player,
                PlacementTarget target,
                boolean temporary,
                float costMultiplier
        ) {
            return tryPlaceNozzle(player, target, temporary, costMultiplier, null);
        }

        private static HighSpeedJetNozzle tryPlaceNozzle(ServerPlayer player, PlacementTarget target,
                boolean temporary, float costMultiplier, @Nullable ProgramProjection projection) {
            var level = projection == null ? player.level() : projection.level();
            if (!Skills.HIGH_SPEED_JET.get().isEnabled(player)
                    || target == null) return null;
            requireCostMultiplier(costMultiplier);
            var loaded = new LinkedHashSet<>(ownedNozzles(player.level(), player));
            loaded.addAll(projectedNozzles(player));
            if (loaded.stream().anyMatch(nozzle -> nozzle.level() == level && matches(nozzle, target))) return null;
            if (loaded.size() >= resolvedMaximumNozzles(
                    player, Skills.HIGH_SPEED_JET.get())) return null;
            if (target instanceof BlockPlacement(var blockPos, var blockFace)
                    && !level.getBlockState(blockPos)
                    .isFaceSturdy(level, blockPos, blockFace)) return null;
            if (target instanceof StructurePlacement mounted && (mounted.hit() == null
                    || !level.mayInteract(player, BlockPos.containing(mounted.hit().worldPoint()))
                    || !HighSpeedJetStructureService.resolvesSupportCell(level,
                            mounted.hit().block().structure(), mounted.hit().block().localPosition()))) return null;
            var placed = new HighSpeedJetNozzle[1];
            var skill = Skills.HIGH_SPEED_JET.get();
            var executed = skill.executeActiveWithResource(
                    player,
                    _ -> 18.0f * costMultiplier,
                    _ -> 12.0f,
                    (_, _) -> {
                        var nozzle = new HighSpeedJetNozzle(
                                EntityTypes.HIGH_SPEED_JET_NOZZLE.get(), level);
                        if (target instanceof BlockPlacement(var blockPos, var blockFace)) {
                            nozzle.attach(player.getUUID(), blockPos, blockFace);
                        } else if (target instanceof StructurePlacement mounted && mounted.hit() != null) {
                            var hit = mounted.hit();
                            nozzle.attachToStructure(player.getUUID(), hit.block().structure(),
                                    hit.block().localPosition(), hit.localFace());
                        } else if (target instanceof EntityPlacement(var targetEntity, var direction)) {
                            nozzle.attach(player.getUUID(), targetEntity, direction);
                        }
                        if (temporary) nozzle.markTemporary();
                        if (projection != null) nozzle.bindProjection(projection);
                        if (level.addFreshEntity(nozzle)) placed[0] = nozzle;
                    });
            if (!executed || placed[0] == null) return null;
            if (!temporary) SkillSounds.HIGH_SPEED_JET_ATTACH.play(placed[0]);
            showJetPose(player);
            return placed[0];
        }

        private static void showJetPose(ServerPlayer player) {
            AbilityCastPresentation.triggerPose(player, SkillCastPoseId.AERO_BREEZE_FLICK, 9);
        }

        public static List<HighSpeedJetNozzle> ownedNozzles(
                ServerLevel level,
                ServerPlayer player
        ) {
            var range = NOZZLE_RETENTION_RANGE
                    * AeromanipConfig.rangeMultiplier(player, SkillNames.HIGH_SPEED_JET);
            return level.getEntitiesOfClass(
                    HighSpeedJetNozzle.class,
                    player.getBoundingBox().inflate(range),
                    nozzle -> nozzle.isOwnedBy(player));
        }

        /** Program target selection, independent of the manual retention box. */
        public static List<HighSpeedJetNozzle> ownedNozzles(ServerLevel level, ServerPlayer player, double range) {
            if (!Double.isFinite(range) || range < 0.0) throw new IllegalArgumentException("Invalid nozzle range");
            return level.getEntitiesOfClass(HighSpeedJetNozzle.class, player.getBoundingBox().inflate(range),
                    nozzle -> nozzle.isOwnedBy(player) && nozzle.distanceToSqr(player) <= range * range);
        }

        private static int resolvedMaximumNozzles(ServerPlayer player, HighSpeedJet skill) {
            var configuredBaseMaximum = Math.round(AeromanipConfig.skillFloat(
                    player, SkillNames.HIGH_SPEED_JET, "maximumNozzles", 8.0f));
            return Math.clamp(
                    configuredBaseMaximum
                            + (skill.getEffectiveProficiencyMilestone(player) >= 1 ? 4 : 0), 1, 32);
        }

        private static boolean matches(HighSpeedJetNozzle nozzle, PlacementTarget target) {
            if (target instanceof BlockPlacement(var blockPos, var blockFace)) {
                return nozzle.isAttachedTo(blockPos, blockFace);
            }
            if (target instanceof StructurePlacement mounted && mounted.hit() != null) {
                return nozzle.structureMount().filter(mount -> mount.reference().equals(mounted.hit().block().structure())
                        && mount.offset().equals(mounted.hit().block().localPosition())
                        && mount.face() == mounted.hit().localFace()).isPresent();
            }
            return target instanceof EntityPlacement(var targetEntity, var direction)
                    && nozzle.isAttachedTo(targetEntity)
                    && nearestFace(nozzle.direction()) == nearestFace(direction);
        }

        private static void requireCostMultiplier(float multiplier) {
            if (!Float.isFinite(multiplier) || multiplier <= 0.0f) {
                throw new IllegalArgumentException("Program cost multiplier must be positive");
            }
        }
    }

    @EventBusSubscriber(modid = AcademyCraft.MOD_ID)
    public static final class Events {
        private Events() {
        }

        @SubscribeEvent
        public static void onPlayerTick(PlayerTickEvent.Post event) {
            if (event.getEntity() instanceof ServerPlayer player) {
                HighSpeedJetStructureService.tick(player);
            }
        }

        @SubscribeEvent
        public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) {
                HighSpeedJetStructureService.clear(player);
            }
        }

        @SubscribeEvent
        public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) {
                HighSpeedJetStructureService.clear(player);
            }
        }

        @SubscribeEvent
        public static void onLivingDeath(LivingDeathEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) {
                HighSpeedJetStructureService.clear(player);
            }
        }

        @SubscribeEvent
        public static void onServerStopped(ServerStoppedEvent ignored) {
            HighSpeedJetStructureService.clearAll();
        }
    }

    public static Direction nearestFace(Vec3 direction) {
        var normalized = normalizedDirection(direction);
        var absX = Math.abs(normalized.x);
        var absY = Math.abs(normalized.y);
        var absZ = Math.abs(normalized.z);
        if (absY >= absX && absY >= absZ) {
            return normalized.y >= 0.0 ? Direction.UP : Direction.DOWN;
        }
        if (absX >= absZ) return normalized.x >= 0.0 ? Direction.EAST : Direction.WEST;
        return normalized.z >= 0.0 ? Direction.SOUTH : Direction.NORTH;
    }

    private static Vec3 normalizedDirection(Vec3 direction) {
        if (direction == null
                || !Double.isFinite(direction.x)
                || !Double.isFinite(direction.y)
                || !Double.isFinite(direction.z)
                || direction.lengthSqr() <= 1.0e-8) {
            throw new IllegalArgumentException("Jet nozzle direction is invalid");
        }
        return direction.normalize();
    }

    private static PlacementTarget resolvePlacementTarget(Player player) {
        if (player == null) return null;
        return resolvePlacementTarget(player, 0.0f, player.getEyePosition(0.0f), player.getViewVector(0.0f));
    }

    private static PlacementTarget resolvePlacementTarget(Player player, float partialTick, Vec3 eye, Vec3 look) {
        if (look.lengthSqr() <= 1.0e-8) return null;
        var end = eye.add(look.normalize().scale(PLACEMENT_RANGE));
        var blockHit = player.level().clip(new ClipContext(
                eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        var rayEnd = blockHit.getType() == HitResult.Type.MISS ? end : blockHit.getLocation();
        StructurePlacement structure = null;
        if (player.level() instanceof ServerLevel serverLevel) {
            var worldHit = WorldBlockTargets.clip(player, eye, end, ClipContext.Block.COLLIDER);
            rayEnd = worldHit.position();
            if (worldHit.source() == WorldBlockTargets.Source.STRUCTURE) {
                var hit = StructureQueries.raycast(serverLevel, eye, end, ClipContext.Block.COLLIDER).orElse(null);
                if (hit != null) structure = new StructurePlacement(hit);
            }
        } else if (player.level() instanceof ClientLevel clientLevel) {
            var hit = SubLevelClientState.raycast(clientLevel, eye, end);
            if (hit != null && eye.distanceToSqr(hit.worldPoint()) < eye.distanceToSqr(rayEnd)) {
                rayEnd = hit.worldPoint();
                structure = new StructurePlacement(null);
            }
            var nativeHit = NativeStructureRaycast.pick(player, PLACEMENT_RANGE, partialTick, eye, look).orElse(null);
            if (nativeHit != null && nativeHit.distanceSquared() < eye.distanceToSqr(rayEnd)) {
                rayEnd = nativeHit.worldLocation();
                structure = new StructurePlacement(nativeHit.structureHit());
            }
        }
        var entityHit = ProjectileUtil.getEntityHitResult(
                player.level(), player, eye, rayEnd,
                new AABB(eye, rayEnd).inflate(0.6),
                entity -> entity != player && entity.isAlive() && entity.isPickable()
                        && !PvpSetting.shouldPrevent(player, entity)
                        && !(entity instanceof NativeStructureProjectionEntity)
                        && !(entity instanceof HighSpeedJetNozzle),
                0.2f);
        if (entityHit != null) {
            var entity = entityHit.getEntity();
            return new EntityPlacement(entity, towardPlayerDirection(eye, entity.getBoundingBox(), look));
        }
        if (structure != null) return structure;
        if (blockHit instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            return new BlockPlacement(hit.getBlockPos().immutable(), hit.getDirection());
        }
        return null;
    }

    private sealed interface PlacementTarget permits BlockPlacement, EntityPlacement, StructurePlacement {
    }

    private record StructurePlacement(@Nullable StructureHit hit) implements PlacementTarget {
    }

    private record BlockPlacement(BlockPos pos, Direction face) implements PlacementTarget {
    }

    private record EntityPlacement(Entity entity, Vec3 direction) implements PlacementTarget {
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class PlacePacket
            extends Packet<ServerGamePacketListenerImpl, PlacePacket> {
        public static final PlacePacket INSTANCE = new PlacePacket();
        public static final StreamCodec<ByteBuf, PlacePacket> CODEC = StreamCodec.unit(INSTANCE);

        private PlacePacket() {
        }

        @Override
        public @NonNull PacketType<ServerGamePacketListenerImpl, PlacePacket> getPacketType() {
            return PacketTypes.HIGH_SPEED_JET_PLACE.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class ActivatePacket
            extends Packet<ServerGamePacketListenerImpl, ActivatePacket> {
        public static final StreamCodec<ByteBuf, ActivatePacket> CODEC = ByteBufCodecs.BOOL
                .map(ActivatePacket::new, ActivatePacket::launchStructure);
        private final boolean launchStructure;

        public ActivatePacket(boolean launchStructure) {
            this.launchStructure = launchStructure;
        }

        public boolean launchStructure() {
            return launchStructure;
        }

        @Override
        public @NonNull PacketType<ServerGamePacketListenerImpl, ActivatePacket> getPacketType() {
            return PacketTypes.HIGH_SPEED_JET_ACTIVATE.get();
        }
    }
}
