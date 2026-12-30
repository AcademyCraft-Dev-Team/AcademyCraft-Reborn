package org.academy.internal.common.ability.accelerator.space;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import org.academy.api.server.ability.AbilityActorContext;
import org.academy.api.server.ability.HostileTargets;
import org.academy.api.server.ability.accelerator.VectorSpaceEffects.Translation;
import org.academy.api.server.ability.accelerator.VectorSpaceEffects.PrecisionTranslation;
import org.academy.api.server.ability.accelerator.VectorSpaceEffects.TranslationReason;
import org.academy.api.server.ability.program.PrecisionTarget;
import org.academy.api.server.ability.spatial.EntitySpatialTransfers;
import org.academy.api.server.team.TeamRelations;
import org.academy.internal.common.ability.program.ProgramProjection;
import org.academy.internal.common.ability.spatial.BlockTransferRuntime;
import org.academy.internal.common.ability.spatial.SingleEntityTransfer;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.server.time.VectorTimeRuntime;

import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import static org.academy.api.server.ability.accelerator.VectorSpaceEffects.TranslationReason.*;

/** Direct writes use world-relative offsets, never the sample replay/rounding path. */
final class VectorTranslation {
    private VectorTranslation() {}

    enum Kind { SELF, HOSTILE, BLOCK }

    static Translation landing(Kind kind, Vec3 start, Vec3 offset, Predicate<Vec3> allowed) {
        if (offset == null || !Double.isFinite(offset.lengthSqr()) || offset.lengthSqr() == 0
                || kind == Kind.BLOCK && (offset.x != Math.rint(offset.x) || offset.y != Math.rint(offset.y)
                || offset.z != Math.rint(offset.z))) return failure(INVALID_OFFSET);
        double cap = kind == Kind.HOSTILE ? 4 * 4 : 16 * 16;
        // A rotation into world space can move an exact limit a few ulps outward.
        if (offset.lengthSqr() > cap + 4 * Math.ulp(cap)) return failure(OUT_OF_RANGE);
        var end = start.add(offset);
        if (!Double.isFinite(end.lengthSqr()) || end.equals(start)) return failure(INVALID_OFFSET);
        if (!allowed.test(start) || !allowed.test(end)) return failure(PROTECTED);
        return new Translation(OK, end);
    }

    static Translation block(AbilityActorContext context, BlockPos source, Vec3 offset, Predicate<Vec3> allowed,
                             boolean execute) {
        if (source == null) return failure(INVALID_TARGET);
        var actor = context.subject();
        var binding = PrecisionTarget.current(actor);
        var level = binding == null ? context.level() : binding.level();
        if (binding != null && !source.equals(BlockPos.containing(binding.origin()))) return failure(INVALID_TARGET);
        var start = Vec3.atCenterOf(source);
        if (!(allowed instanceof PrecisionTranslation policy && policy.caster() == actor)
                && actor.getEyePosition().distanceToSqr(start) > 24 * 24) return failure(OUT_OF_RANGE);
        var result = landing(Kind.BLOCK, start, offset, allowed);
        if (!result.success()) return result;
        if (!(actor instanceof ServerPlayer) && !EventHooks.canEntityGrief(level, actor)) return failure(PROTECTED);
        var transfer = BlockTransferRuntime.directTranslation(actor, source, BlockPos.containing(offset),
                (world, cell) -> world == level && VectorSpaceRuntime.live(actor, context.level())
                        && level.areEntitiesLoaded(ChunkPos.pack(cell)) && allowed.test(Vec3.atCenterOf(cell))
                        && (actor instanceof ServerPlayer || !protectedSpawn(level, cell))
                        && VectorSpaceRuntime.editable(actor, level, cell), execute);
        return switch (transfer.status()) {
            case READY -> execute ? failure(BLOCKED) : result;
            case TRANSFERRED -> result;
            case DENIED -> failure(PROTECTED);
            case STALE, UNSUPPORTED -> failure(INVALID_TARGET);
            case UNAVAILABLE -> failure(transfer.detail().endsWith("_unloaded") ? UNLOADED : BLOCKED);
            case BLOCKED, RECOVERY_REQUIRED -> failure(BLOCKED);
        };
    }

    // Vanilla spawn protection only considers Player instances. NPCs have no operator exemption.
    private static boolean protectedSpawn(ServerLevel level, BlockPos cell) {
        if (!level.getServer().isDedicatedServer() || !(level.getServer() instanceof DedicatedServer server)
                || server.spawnProtectionRadius() <= 0 || server.getPlayerList().getOps().isEmpty()) return false;
        var spawn = level.getRespawnData();
        if (spawn.dimension() != level.dimension()) return false;
        return Math.max(Math.abs(cell.getX() - spawn.pos().getX()), Math.abs(cell.getZ() - spawn.pos().getZ()))
                <= server.spawnProtectionRadius();
    }

    static Translation entity(AbilityActorContext context, LivingEntity target, Vec3 offset, Predicate<Vec3> allowed,
                              boolean execute) {
        var actor = context.subject();
        var binding = PrecisionTarget.current(actor);
        var level = binding == null ? context.level() : binding.level();
        boolean self = actor == target;
        if (!self && (!(target instanceof Mob) || target.noPhysics)) return failure(INVALID_TARGET);
        var precision = allowed instanceof PrecisionTranslation policy && policy.caster() == actor;
        if (!precision && actor.distanceToSqr(target) > 24 * 24) return failure(OUT_OF_RANGE);
        var start = target.position();
        var result = landing(self ? Kind.SELF : Kind.HOSTILE, start, offset, allowed);
        if (!result.success()) return result;
        var end = result.destination();
        var body = target.getBoundingBox();
        var destination = body.move(offset);
        var area = self ? destination : body.expandTowards(offset);
        if (!ProgramProjection.loadedArea(level, area.inflate(1))
                || !level.areEntitiesLoaded(ChunkPos.pack(BlockPos.containing(end)))) return failure(UNLOADED);
        if (!self && !VectorTimeRuntime.canTranslateMob(level, target)) return failure(IMMUNE);
        var admission = new EntitySpatialTransfers.Admission(entity -> entity == target
                && VectorSpaceRuntime.live(actor, context.level()) && VectorSpaceRuntime.live(target, level)
                && target.position().equals(start) && (precision || actor.distanceToSqr(target) <= 24 * 24)
                && allowed.test(start) && allowed.test(end) && (self || HostileTargets.isHostile(actor, target)
                || level != context.level() && HostileTargets.isDetectable(actor, target)
                && !TeamRelations.areAllied(target, actor)),
                self, true, self, self, self);
        var rejection = SingleEntityTransfer.residentRejection(actor, target, destination, admission);
        if (rejection != null) {
            return failure(switch (rejection) {
                case DENIED -> PROTECTED;
                case UNSUPPORTED -> INVALID_TARGET;
                default -> BLOCKED;
            });
        }
        if (!level.noCollision(target, destination)) return failure(BLOCKED);
        if (!self && (VectorTimeRuntime.travelFraction(level, target, body, offset) < 1
                || !level.getBlockCollisions(target, destination.move(0, -1.0e-5, 0)).iterator().hasNext())) {
            return failure(BLOCKED);
        }
        if (!execute) return result;
        var velocity = target.getDeltaMovement();
        BooleanSupplier move = () -> SingleEntityTransfer.transferResident(actor, target, end, admission).transferred();
        if (!(self ? move.getAsBoolean() : VectorTimeRuntime.translateMob(level, target, move))) return failure(BLOCKED);
        // TeleportSync retains the view; an absolute position packet can reset client velocity.
        if (!target.getDeltaMovement().equals(velocity)) {
            EntityMotionGuard.runWithMotionSource(actor, () -> target.setDeltaMovement(velocity));
            target.hurtMarked = true;
        }
        if (target instanceof ServerPlayer player && player.connection != null) {
            player.connection.send(new ClientboundSetEntityMotionPacket(player));
        }
        return new Translation(OK, target.position());
    }

    private static Translation failure(TranslationReason reason) {
        return new Translation(reason, Vec3.ZERO);
    }
}
