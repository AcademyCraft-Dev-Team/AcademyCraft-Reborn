package org.academy.api.server.ability;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.vfx.RepairVisualParts;
import org.academy.api.common.vfx.DirectionalArea;
import org.academy.internal.common.network.DarkmatterVisualPacket;
import org.academy.internal.common.network.DarkmatterVisualPacket.Kind;
import org.academy.internal.common.ability.darkmatter.resource.DarkmatterPhase;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.WeakHashMap;

/** Visual-only events for players, programs and non-player actors. No combat/resource decisions. */
public final class DarkmatterGraphEffects {
    private record RepairPulse(long tick, int parts) { }
    private static final Map<LivingEntity, RepairPulse> REPAIR_PULSES = new WeakHashMap<>();
    private DarkmatterGraphEffects() { }

    public static void interference(LivingEntity actor, float range) {
        var cone = new DirectionalArea.Cone(range, Math.cos(Math.toRadians(40)));
        interference(actor, new DirectionalArea(actor.getEyePosition(), actor.getLookAngle(), cone, cone));
    }
    public static void interference(LivingEntity actor, DirectionalArea area) {
        if (!(actor.level() instanceof ServerLevel level)) return;
        var phase = actor instanceof ServerPlayer player ? DarkmatterPhase.weights(player) : new DarkmatterPhase.Weights(.5f, .5f, 0);
        new DarkmatterVisualPacket(level.dimension().identifier(), Kind.INTERFERENCE, actor.getId(), true,
                area.origin(), Math.min(32, actor.getBbWidth()), Math.min(64, actor.getBbHeight()),
                (float) Math.min(512, area.radius()), 0, false,
                actor.getUUID().getLeastSignificantBits(), area, phase.alpha(), phase.beta(), phase.gamma(),
                0, area.direction()).broadcast(level);
    }
    public static void stopInterference(LivingEntity actor) { attached(actor, Kind.INTERFERENCE, false, 0, 0); }
    public static void lightContact(LivingEntity target) { attached(target, Kind.CONTACT, true, 0, 0); }

    /** Maintained feedback is emitted only while a resource operation actually changes matter. */
    public static void generation(LivingEntity actor, boolean erase) {
        attached(actor, erase ? Kind.ELIMINATION : Kind.GENERATION, true, 0, 0);
    }
    public static void stopGeneration(LivingEntity actor, boolean erase) {
        attached(actor, erase ? Kind.ELIMINATION : Kind.GENERATION, false, 0, 0);
    }
    public static void phaseTuning(LivingEntity actor) { attached(actor, Kind.PHASE_TUNING, true, 0, 0); }
    public static void stopPhaseTuning(LivingEntity actor) { attached(actor, Kind.PHASE_TUNING, false, 0, 0); }

    /** The completed item's independent phase snapshot is used instead of the actor's current phase. */
    public static void shaping(LivingEntity actor, int shape, float alphaRatio) {
        if (!(actor.level() instanceof ServerLevel level)) return;
        new DarkmatterVisualPacket(level.dimension().identifier(), Kind.SHAPING, actor.getId(), true,
                actor.position(), actor.getBbWidth(), actor.getBbHeight(), 0, 0, false, level.getGameTime(),
                null, Math.clamp(alphaRatio, 0, 1), 1 - Math.clamp(alphaRatio, 0, 1), 0,
                Math.clamp(shape, 0, 10), actor.getLookAngle()).broadcast(level);
    }

    public static void summon(LivingEntity creature) { attached(creature, Kind.SUMMON, true, 0, 0); }
    public static void creatureContact(LivingEntity target) { attached(target, Kind.CREATURE_CONTACT, true, 0, 0); }

    /** A frozen positional finish survives the entity removal without inventing a persistent corpse. */
    public static void dismiss(LivingEntity creature) {
        if (!(creature.level() instanceof ServerLevel level)) return;
        new DarkmatterVisualPacket(level.dimension().identifier(), Kind.DISMISS, -1, true,
                creature.position(), creature.getBbWidth(), creature.getBbHeight(), 0, 63, true,
                creature.getUUID().getLeastSignificantBits() ^ level.getGameTime()).broadcast(level);
    }

    public static void cut(LivingEntity actor, Vec3 direction, float scale, int reverse) {
        cut(actor, direction, scale, reverse, 0.0f);
    }

    public static void cut(LivingEntity actor, Vec3 direction, float scale, int reverse, float rollRadians) {
        if (!(actor.level() instanceof ServerLevel level)) return;
        var phase = actor instanceof ServerPlayer player ? DarkmatterPhase.weights(player) : new DarkmatterPhase.Weights(.5f, .5f, 0);
        new DarkmatterVisualPacket(level.dimension().identifier(), Kind.CUT, -1, true,
                actor.position().add(0, actor.getBbHeight() * .5f, 0), Math.clamp(scale, .1f, 32), .9f,
                Math.clamp(4.4f * scale, .1f, 512), 0, false, level.getGameTime() ^ actor.getUUID().getLeastSignificantBits(),
                null, phase.alpha(), phase.beta(), phase.gamma(), reverse < 0 ? -1 : 1, direction, null, rollRadians)
                .broadcast(level);
    }
    public static void wingStrike(LivingEntity actor) { attached(actor, Kind.WING_STRIKE, true, 2.2f, 0); }

    public static void repair(LivingEntity subject) { repair(subject, RepairVisualParts.BODY); }
    public static void repair(LivingEntity subject, int parts) {
        parts &= RepairVisualParts.ALL;
        if (parts == 0) return;
        long now = subject.level().getGameTime();
        var previous = REPAIR_PULSES.get(subject);
        if (previous != null && now >= previous.tick && now - previous.tick < 5) {
            int newParts = parts & ~previous.parts;
            if (newParts == 0) return;
            REPAIR_PULSES.put(subject, new RepairPulse(previous.tick, parts | previous.parts));
            // A newly repaired site must not renew an older site which did not succeed this pulse.
            attached(subject, Kind.REPAIR, true, 0, newParts);
            return;
        }
        REPAIR_PULSES.put(subject, new RepairPulse(now, parts));
        attached(subject, Kind.REPAIR, true, 0, parts);
    }

    public static void disassemble(LivingEntity subject) { attached(subject, Kind.DISASSEMBLE, true, 0, 0); }

    /** Visual-only overload preserving caster phase and a target-relative proxy contact. */
    public static void disassemble(LivingEntity actor, LivingEntity subject, Vec3 impact) {
        var normal = impact.subtract(subject.getBoundingBox().getCenter());
        if (normal.lengthSqr() < 1e-8) normal = actor.getEyePosition().subtract(subject.getBoundingBox().getCenter());
        if (normal.lengthSqr() < 1e-8) normal = new Vec3(0, 0, -1);
        disassemble(actor, subject, impact, normal);
    }

    /** The contact is projected onto the target's bounding proxy, never interpreted as a mesh wound. */
    public static void disassemble(LivingEntity actor, LivingEntity subject, Vec3 impact, Vec3 normal) {
        if (!(subject.level() instanceof ServerLevel level) || actor.level() != level) return;
        if (!Double.isFinite(impact.lengthSqr()) || !Double.isFinite(normal.lengthSqr()) || normal.lengthSqr() < 1e-12) return;
        var phase = phase(actor);
        var box = subject.getBoundingBox();
        double x = Math.clamp(impact.x, box.minX, box.maxX);
        double y = Math.clamp(impact.y, box.minY, box.maxY);
        double z = Math.clamp(impact.z, box.minZ, box.maxZ);
        Vec3 face;
        if (Math.abs(normal.x) >= Math.abs(normal.y) && Math.abs(normal.x) >= Math.abs(normal.z)) {
            x = normal.x < 0 ? box.minX : box.maxX;
            face = new Vec3(normal.x < 0 ? -1 : 1, 0, 0);
        } else if (Math.abs(normal.y) >= Math.abs(normal.z)) {
            y = normal.y < 0 ? box.minY : box.maxY;
            face = new Vec3(0, normal.y < 0 ? -1 : 1, 0);
        } else {
            z = normal.z < 0 ? box.minZ : box.maxZ;
            face = new Vec3(0, 0, normal.z < 0 ? -1 : 1);
        }
        float width = Math.min(32, subject.getBbWidth()), height = Math.min(64, subject.getBbHeight());
        var relative = new Vec3(x, y, z).subtract(subject.position());
        var contact = new DarkmatterVisualPacket.SurfaceContact(new Vec3(
                Math.clamp(relative.x, -width * .5, width * .5), Math.clamp(relative.y, 0, height),
                Math.clamp(relative.z, -width * .5, width * .5)), face);
        new DarkmatterVisualPacket(level.dimension().identifier(), Kind.DISASSEMBLE, subject.getId(), true,
                subject.position(), width, height,
                0, 0, !subject.isAlive(), subject.getUUID().getLeastSignificantBits(), null,
                phase.alpha(), phase.beta(), phase.gamma(), 0, face, contact).broadcast(level);
    }

    /** Call only after successful removal; retain the removed block's exposed surface bounds. */
    public static void disassembleBlock(ServerLevel level, BlockPos position) {
        disassembleBlock(level, position, null);
    }

    /** Successful block removal with explicit caster phase; the absent block is represented by a white remnant. */
    public static void disassembleBlock(ServerLevel level, BlockPos position,
                                       @Nullable LivingEntity actor) {
        int faces = 0;
        for (var face : Direction.values()) {
            if (!level.getBlockState(position.relative(face)).isSolidRender()) faces |= 1 << face.ordinal();
        }
        if (faces == 0) return;
        var phase = actor == null ? new DarkmatterPhase.Weights(.5f, .5f, 0) : phase(actor);
        new DarkmatterVisualPacket(level.dimension().identifier(), Kind.DISASSEMBLE, -1, true,
                Vec3.atBottomCenterOf(position), 1, 1, 0, faces, true, position.asLong(), null,
                phase.alpha(), phase.beta(), phase.gamma(), 0, new Vec3(0, 0, 1)).broadcast(level);
    }

    public static void disassemble(ServerLevel level, Vec3 position, float radius) {
        new DarkmatterVisualPacket(level.dimension().identifier(), Kind.DISASSEMBLE, -1, true,
                position, Math.clamp(radius * 2, 0.1f, 32), Math.clamp(radius * 2, 0.1f, 64),
                0, 63, false, BlockPos.containing(position).asLong()).broadcast(level);
    }

    private static void attached(LivingEntity actor, Kind kind, boolean active, float range, int parts) {
        if (!(actor.level() instanceof ServerLevel level)) return;
        var phase = phase(actor);
        new DarkmatterVisualPacket(level.dimension().identifier(), kind, actor.getId(), active, actor.position(),
                Math.min(32, actor.getBbWidth()), Math.min(64, actor.getBbHeight()), Math.clamp(range, 0, 512), parts,
                !actor.isAlive(), actor.getUUID().getLeastSignificantBits(), null,
                phase.alpha(), phase.beta(), phase.gamma(), 0, actor.getLookAngle()).broadcast(level);
    }

    private static DarkmatterPhase.Weights phase(LivingEntity actor) {
        return actor instanceof ServerPlayer player ? DarkmatterPhase.weights(player) : new DarkmatterPhase.Weights(.5f, .5f, 0);
    }
}
