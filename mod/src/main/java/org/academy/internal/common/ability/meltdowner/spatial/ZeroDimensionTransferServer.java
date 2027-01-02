package org.academy.internal.common.ability.meltdowner.spatial;

import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.ProficiencyEvent;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.common.ability.event.SkillExecutionPreEvent;
import org.academy.api.common.data.TagValues;
import org.academy.api.common.util.ViewTargetScanner;
import org.academy.api.server.ability.AbilityCastPresentation;
import org.academy.api.server.ability.SkillTuning;
import org.academy.api.server.ability.WorldBlockTargets;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.academy.api.server.ability.spatial.EntitySpatialTransfers;
import org.academy.api.server.ability.spatial.SpatialTransferOperations;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.meltdowner.skills.lv5.ZeroDimensionPoint;
import org.academy.internal.common.ability.meltdowner.targeting.MeltdownerTargeting;
import org.academy.internal.common.ability.program.ProgramProjection;
import org.academy.internal.common.ability.spatial.SpatialTransferRuntime;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.structure.space.NativeStructureDimensions;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.server.network.ServerReceiveContext;
import java.util.*;
import java.util.function.BooleanSupplier;
import static org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferData.*;
import static org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferPackets.*;

@EventBusSubscriber
public final class ZeroDimensionTransferServer {
    private static final String PROFILE = "academy_zero_dimension_transfer";
    private static final Set<UUID> MANUAL_OPERATIONS = new HashSet<>();

    private ZeroDimensionTransferServer() {
    }

    public static void init() {
        MisakaNetworkServer.NETWORK_MANAGER.register(ZeroDimensionTransferServer.class);
    }

    public static Profile profile(ServerPlayer player) {
        var saved = TagValues.getString(player.getPersistentData(), PROFILE).orElse("");
        if (!saved.isEmpty() && saved.length() <= 16384) {
            try {
                var result = JSON.<@Nullable Profile>fromJson(saved, Profile.class);
                if (result != null) return result;
            } catch (RuntimeException invalid) {
                AcademyCraft.LOGGER.warn("Invalid zero dimension profile for {}", player.getUUID());
            }
        }
        return new Profile(Settings.defaults(point(player)), List.of(), Set.of());
    }

    private static void save(ServerPlayer player, Profile profile) {
        player.getPersistentData().putString(PROFILE, JSON.toJson(profile));
    }

    @SubscribePacket
    public static void handle(Request packet, ServerReceiveContext received) {
        var player = received.player();
        var command = packet.command;
        if (command.action() == Action.SYNC) {
            send(player, false, "", null);
            return;
        }
        if (command.action() == Action.CONSENT) {
            try {
                consent(player, command.argument());
                send(player, false, "consent_updated", null);
            } catch (IllegalArgumentException invalid) {
                send(player, false, "player_unavailable", null);
            }
            return;
        }
        if (command.action() == Action.RELEASE) {
            release(player);
            return;
        }
        if (!Skills.ZERO_DIMENSION_POINT.get().isEnabled(player)) {
            send(player, false, "skill_unavailable", null);
            return;
        }
        if (command.action() == Action.OPEN) {
            send(player, true, "", null);
            return;
        }
        try {
            var profile = profile(player);
            var settings = command.settings() == null ? profile.settings()
                    : command.settings().corners(profile.settings().first(), profile.settings().second());
            switch (command.action()) {
                case PREPARE -> {
                    save(player, new Profile(settings, profile.marks(), profile.consent()));
                    prepare(player);
                    return;
                }
                case COMMIT, CANCEL, SELECT -> {
                    var handle = manualOperation(player);
                    if (handle == null || command.operation() == null && command.action() != Action.CANCEL
                            || command.operation() != null && !handle.id().equals(command.operation())) {
                        send(player, false, "plan_expired", null);
                        return;
                    }
                    if (command.action() == Action.COMMIT) handle.commit();
                    else if (command.action() == Action.CANCEL) handle.cancel();
                    else if (command.target() != null) handle.select(command.target());
                    return;
                }
                case RECORD_CURRENT -> settings = settings.remote(point(player));
                case RECORD_AIM -> settings = settings.remote(aimed(player));
                case CORNER_FIRST -> settings = settings.corners(aimedBlock(player), settings.second());
                case CORNER_SECOND -> settings = settings.corners(settings.first(), aimedBlock(player));
                case CLEAR_CORNERS -> settings = settings.corners(null, null);
                case SAVE_MARK -> {
                    if (command.slot() < 0) throw new IllegalArgumentException("Slot required");
                    var marks = new ArrayList<>(profile.marks());
                    var mark = new Mark(command.argument().isBlank() ? "#" + (command.slot() + 1) : command.argument(), settings.remote());
                    if (command.slot() > marks.size()) throw new IllegalArgumentException("Sparse coordinate slots");
                    if (command.slot() == marks.size()) marks.add(mark);
                    else marks.set(command.slot(), mark);
                    profile = new Profile(settings, marks, profile.consent());
                }
                case LOAD_MARK -> settings = settings.remote(profile.marks().get(command.slot()).point());
                case DELETE_MARK -> {
                    var marks = new ArrayList<>(profile.marks());
                    marks.remove(command.slot());
                    profile = new Profile(settings, marks, profile.consent());
                }
                case SAVE -> {
                }
                default -> throw new IllegalArgumentException("Unsupported action");
            }
            save(player, new Profile(settings, profile.marks(), profile.consent()));
            send(player, false, "settings_saved", null);
        } catch (IllegalArgumentException | IndexOutOfBoundsException invalid) {
            send(player, false, "invalid_settings", null);
        }
    }

    public static void press(ServerPlayer player) {
        var current = SpatialTransferOperations.current(player);
        if (current != null) {
            if (MANUAL_OPERATIONS.contains(current.id()) && current.status() == SpatialTransferOperations.Status.READY)
                current.commit();
            return;
        }
        if (profile(player).settings().mode() == Mode.CUT) {
            ZeroDimensionPoint.Server.tryCast(player, player.getLookAngle());
        } else prepare(player);
    }

    public static void release(ServerPlayer player) {
        var current = manualOperation(player);
        if (current != null) current.commit();
    }

    private static SpatialTransferOperations.@Nullable Handle manualOperation(ServerPlayer player) {
        var handle = SpatialTransferOperations.current(player);
        return handle != null && MANUAL_OPERATIONS.contains(handle.id()) ? handle : null;
    }

    public static SpatialTransferOperations.@Nullable Handle prepare(ServerPlayer player) {
        var skill = Skills.ZERO_DIMENSION_POINT.get();
        if (!skill.isEnabled(player) || player.isSpectator() || !player.isAlive() || SpatialTransferOperations.current(player) != null) {
            send(player, false, "skill_unavailable", null);
            return null;
        }
        var settings = profile(player).settings();
        if (settings.mode() == Mode.CUT || settings.mode() == Mode.FETCH && settings.target() == Target.SELF) {
            send(player, false, "invalid_settings", null);
            return null;
        }
        try {
            var request = request(player, settings);
            var result = prepareAuthorized(player, request, () -> profile(player).settings().equals(settings), 1);
            if (result == null) send(player, false, "admission_failed", null);
            return result;
        } catch (IllegalArgumentException invalid) {
            send(player, false, invalid.getMessage(), null);
            return null;
        }
    }

    public static SpatialTransferOperations.@Nullable Handle prepareAuthorized(ServerPlayer player, SpatialTransferOperations.Request request,
                                                                               BooleanSupplier active, float costMultiplier) {
        return prepareAuthorized(player, request, active, costMultiplier, true);
    }

    public static SpatialTransferOperations.@Nullable Handle prepareProgram(ServerPlayer player, SpatialTransferOperations.Request request,
                                                                            BooleanSupplier active, float costMultiplier) {
        return prepareAuthorized(player, request, active, costMultiplier, false);
    }

    private static SpatialTransferOperations.@Nullable Handle prepareAuthorized(ServerPlayer player, SpatialTransferOperations.Request request,
                                                                                BooleanSupplier active, float costMultiplier,
                                                                                boolean manual) {
        if (!Float.isFinite(costMultiplier) || costMultiplier <= 0)
            throw new IllegalArgumentException("Cost multiplier");
        var skill = Skills.ZERO_DIMENSION_POINT.get();
        var pre = new SkillExecutionPreEvent(skill, player, false);
        NeoForge.EVENT_BUS.post(pre);
        if (pre.isCanceled()) return null;
        var system = AbilitySystemServer.getSystem(player);
        var previousStatus = new SpatialTransferOperations.Status[1];
        var projected = !manual && ProgramSpacePolicy.canProject(player);
        var authority = new SpatialTransferOperations.Authority(() -> skill.isEnabled(player) && active.getAsBoolean()
                && (!projected || ProgramSpacePolicy.canProject(player)),
                (base, iterations) -> AbilitySystemServer.resourceAccount(player, skill, iterations)
                        .debit(system.quoteTimedOccupation(player, base, skill) * SkillTuning.costMultiplier(player, skill) * costMultiplier),
                entity -> canTarget(player, entity) && (!projected || cooperative(player, entity)
                        || entity instanceof LivingEntity living && entity.level() instanceof ServerLevel level
                        && ProgramProjection.target(player, level, living.position(), living) != null),
                entity -> cooperative(player, entity),
                (level, position) -> !projected || player.mayBuild() && level.mayInteract(player, position),
                maximumSpan(player), handle -> {
            if (manual) {
                if (SpatialTransferOperations.current(player) == handle) MANUAL_OPERATIONS.add(handle.id());
                else MANUAL_OPERATIONS.remove(handle.id());
                send(player, false, handle.detail(), handle);
            }
            if (previousStatus[0] != handle.status()) {
                ZeroDimensionTransferVisuals.emit(player, handle);
                if (handle.status() == SpatialTransferOperations.Status.TRANSFERRED) {
                    SkillSounds.ZERO_DIMENSION_POINT_MOVE.play(player);
                    AbilityCastPresentation.triggerPose(player, SkillCastPoseId.MELT_ZERO_POINT_CUT, 12, 0f, false);
                    system.addPlayerSkillProficiency(player.getUUID(), skill, ProficiencyEvent.TRIGGER);
                }
            }
            previousStatus[0] = handle.status();
        });
        return SpatialTransferRuntime.prepare(player, request, authority, projected);
    }

    public static EntitySpatialTransfers.Address landingAddress(ServerPlayer player, Settings settings) {
        var front = new Vec3(player.getLookAngle().x, 0, player.getLookAngle().z);
        if (front.lengthSqr() < 1.0e-8) front = Vec3.directionFromRotation(0, player.getYRot());
        front = front.normalize();
        var right = front.cross(new Vec3(0, 1, 0));
        return new EntitySpatialTransfers.Address(player.level().dimension(), player.position().add(front.scale(settings.forward()))
                .add(right.scale(settings.side())).add(0, settings.up(), 0));
    }

    private static SpatialTransferOperations.Request request(ServerPlayer player, Settings settings) {
        boolean fetch = settings.mode() == Mode.FETCH;
        var remote = settings.remote().address();
        var destination = fetch ? landingAddress(player, settings) : remote;
        UUID entity = null;
        EntitySpatialTransfers.Address source;
        List<BlockPos> blocks = List.of();
        if (settings.target() == Target.BLOCKS) {
            if (fetch) {
                source = remote;
                var corner = settings.remote().block();
                blocks = selection(corner, corner.offset(settings.width() - 1, settings.height() - 1, settings.depth() - 1), maximumSpan(player));
            } else {
                var first = settings.first() == null ? aimedBlock(player) : settings.first();
                var second = settings.second() == null ? first : settings.second();
                if (!first.dimension().equals(player.level().dimension().location().toString()) || !first.dimension().equals(second.dimension())) {
                    throw new IllegalArgumentException("selection_dimension");
                }
                blocks = selection(first.block(), second.block(), maximumSpan(player));
                for (var cell : blocks) {
                    if (Vec3.atCenterOf(cell).distanceToSqr(player.getEyePosition()) > 32 * 32)
                        throw new IllegalArgumentException("out_of_range");
                }
                source = first.address();
            }
        } else if (fetch) source = remote;
        else {
            LivingEntity selected;
            if (settings.target() == Target.SELF) selected = player;
            else {
                var origin = player.getEyePosition();
                var direction = player.getLookAngle();
                var hit = WorldBlockTargets.clip(player, origin, origin.add(direction.scale(32)), ClipContext.Block.COLLIDER);
                selected = ViewTargetScanner.findFirst(player.serverLevel(), LivingEntity.class, origin, direction,
                        Math.min(32, origin.distanceTo(hit.position())), ViewTargetScanner.inflatedAabbSegment(0),
                        candidate -> candidate != player && candidate.isAlive()
                                && canTarget(player, candidate));
            }
            if (selected == null) throw new IllegalArgumentException("source_empty");
            entity = selected.getUUID();
            source = new EntitySpatialTransfers.Address(player.level().dimension(), selected.position());
        }
        return new SpatialTransferOperations.Request(settings.target() == Target.BLOCKS
                ? SpatialTransferOperations.Kind.BLOCKS : SpatialTransferOperations.Kind.ENTITY,
                source, destination, entity, blocks, Rotation.values()[settings.rotation()], fetch,
                !fetch && settings.target() == Target.ENTITY, fetch);
    }

    public static boolean cooperative(ServerPlayer caster, Entity target) {
        return caster == target || target instanceof ServerPlayer player && profile(player).consent().contains(caster.getUUID())
                || target instanceof TamableAnimal animal && animal.isOwnedBy(caster);
    }

    public static boolean canTarget(ServerPlayer caster, Entity target) {
        if (target.isSpectator()) return false;
        if (cooperative(caster, target)) return true;
        return (!(target instanceof ServerPlayer player) || !player.isCreative())
                && MeltdownerTargeting.canAffectNegatively(caster, target);
    }

    private static void consent(ServerPlayer player, String name) {
        var caster = player.serverLevel().getServer().getPlayerList().getPlayerByName(name);
        if (caster == null) throw new IllegalArgumentException("Player unavailable");
        var profile = profile(player);
        var allowed = new HashSet<>(profile.consent());
        if (!allowed.remove(caster.getUUID())) allowed.add(caster.getUUID());
        save(player, new Profile(profile.settings(), profile.marks(), allowed));
    }

    public static int maximumSpan(ServerPlayer player) {
        int milestone = Skills.ZERO_DIMENSION_POINT.get().getEffectiveProficiencyMilestone(player);
        return milestone >= 3 ? 4 : milestone >= 1 ? 3 : 2;
    }

    private static Point point(ServerPlayer player) {
        return new Point(player.level().dimension().location().toString(), player.getX(), player.getY(), player.getZ());
    }

    private static Point aimed(ServerPlayer player) {
        var hit = WorldBlockTargets.clip(player, player.getEyePosition(), player.getEyePosition().add(player.getLookAngle().scale(32)), ClipContext.Block.OUTLINE);
        return new Point(player.level().dimension().location().toString(), hit.position().x, hit.position().y, hit.position().z);
    }

    private static Point aimedBlock(ServerPlayer player) {
        var hit = WorldBlockTargets.clip(player, player.getEyePosition(), player.getEyePosition().add(player.getLookAngle().scale(32)), ClipContext.Block.OUTLINE);
        if (!hit.hit() || hit.source() != WorldBlockTargets.Source.TERRAIN)
            throw new IllegalArgumentException("terrain_required");
        var position = BlockPos.containing(hit.position().add(player.getLookAngle().scale(.001)));
        return new Point(player.level().dimension().location().toString(), position.getX(), position.getY(), position.getZ());
    }

    public static void send(ServerPlayer player, boolean open, String message, SpatialTransferOperations.@Nullable Handle handle) {
        if (player.hasDisconnected()) return;
        var profile = profile(player);
        if (handle == null) handle = manualOperation(player);
        var dimensions = player.serverLevel().getServer().levelKeys().stream()
                .filter(key -> !NativeStructureDimensions.isStorageLevel(key))
                .map(key -> key.location().toString()).sorted().limit(128).toList();
        var consent = profile.consent().stream().map(id -> {
            var online = player.serverLevel().getServer().getPlayerList().getPlayer(id);
            return online == null ? id.toString() : online.getGameProfile().getName();
        }).sorted().toList();
        MisakaNetworkServer.send(player, new Response(new State(profile.settings(), profile.marks(), dimensions, consent,
                maximumSpan(player), AbilitySystemServer.getSystem(player).getPlayerAvailableCP(player.getUUID()),
                Skills.ZERO_DIMENSION_POINT.get().isEnabled(player), open, message, handle == null ? null : Session.of(handle, player.serverLevel().getServer()))));
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var active = SpatialTransferOperations.current(player);
        if (active != null) active.cancel();
        var profile = profile(player);
        save(player, new Profile(profile.settings().mode(Mode.CUT), profile.marks(), profile.consent()));
    }

    @SubscribeEvent
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            var profile = profile(player);
            save(player, new Profile(profile.settings().mode(Mode.CUT), profile.marks(), profile.consent()));
        }
    }

    @SubscribeEvent
    public static void clonePlayer(PlayerEvent.Clone event) {
        if (!(event.getOriginal() instanceof ServerPlayer old) || !(event.getEntity() instanceof ServerPlayer replacement))
            return;
        var saved = TagValues.getString(old.getPersistentData(), PROFILE).orElse("");
        if (!saved.isEmpty()) replacement.getPersistentData().putString(PROFILE, saved);
        var active = SpatialTransferOperations.current(old);
        if (active != null) active.cancel();
    }

    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("academy").then(Commands.literal("zero_transfer")
                .then(Commands.literal("consent").then(Commands.argument("player", EntityArgument.player()).executes(context -> {
                    var player = context.getSource().getPlayerOrException();
                    consent(player, EntityArgument.getPlayer(context, "player").getGameProfile().getName());
                    context.getSource().sendSuccess(() -> Component.translatable("message.academy.zero_transfer.consent_updated"), false);
                    return 1;
                })))));
    }
}
