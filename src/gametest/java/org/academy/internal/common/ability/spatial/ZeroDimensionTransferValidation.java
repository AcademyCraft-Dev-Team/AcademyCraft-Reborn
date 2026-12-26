package org.academy.internal.common.ability.spatial;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.ability.spatial.EntitySpatialTransfers;
import org.academy.api.server.ability.spatial.EntitySpatialTransfers.Address;
import org.academy.api.server.ability.spatial.EntitySpatialTransfers.Status;
import org.academy.api.server.ability.spatial.EntitySpatialTransfers.Target;
import org.academy.internal.common.ability.teleport.effect.TeleportCompletedEvent;
import org.academy.internal.common.ability.teleport.targeting.TeleportEntityLookup;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.academy.internal.common.entitycontrol.GameTestAttributes.requireAttribute;

/** Shared real-world exercise for the filtered GameTest and opt-in integrated-client smoke. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class ZeroDimensionTransferValidation {
    private static final ThreadLocal<Probe> PROBE = new ThreadLocal<>();
    private ZeroDimensionTransferValidation() {}

    @SubscribeEvent private static void reject(EntityJoinLevelEvent event) {
        var probe = PROBE.get();
        if (probe == null || probe.reject == 0 || event.getLevel() != probe.destination
                || !event.getEntity().getUUID().equals(probe.uuid)) return;
        probe.rejections++;
        if (probe.reject == 2) throw new IllegalStateException("Expected transfer destination test failure");
        event.setCanceled(true);
    }

    @SubscribeEvent private static void completed(TeleportCompletedEvent event) {
        var probe = PROBE.get();
        if (probe != null && event.entity().getUUID().equals(probe.uuid)) probe.completed.add(event);
    }

    /** Server thread only. The supplied origin and its one-block shell must be empty. */
    public static Map<String, Object> exercise(ServerLevel source, LivingEntity caster, Vec3 origin) {
        check(caster.level() == source, "caster must be in the supplied world");
        var destination = source.getServer().getLevel(source.dimension() == Level.NETHER ? Level.OVERWORLD : Level.NETHER);
        check(destination != null, "second real dimension must exist");
        var remotePosition = new Vec3(origin.x + 8, destination.getMaxY() - 8, origin.z);
        var targetAddress = new Address(destination.dimension(), remotePosition);
        var homeAddress = new Address(source.dimension(), origin);
        var target = EntityTypes.ZOMBIE.create(source, EntitySpawnReason.COMMAND);
        check(target != null, "vanilla zombie creation failed");
        target.setNoAi(true);
        target.setNoGravity(true);
        target.setPersistenceRequired();
        target.snapTo(origin.x, origin.y, origin.z, 37, 12);
        target.setCustomName(Component.literal("zero-dimension-transfer-probe"));
        target.setHealth(13);
        target.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
        check(source.noCollision(target, target.getBoundingBox()), "source fixture is occupied");
        check(source.addFreshEntity(target), "source admission failed");
        var permanent = org.academy.api.server.entity.VitalSuppressionService.acquireCommitted(target,
                AcademyCraft.academy("transfer_permanent"), -1, 13);
        var timed = org.academy.api.server.entity.VitalSuppressionService.acquireCommitted(target,
                AcademyCraft.academy("transfer_timed"), 1200, 13);
        requireAttribute(target, Attributes.MAX_ABSORPTION).setBaseValue(20);
        target.setAbsorptionAmount(10);
        var shield = org.academy.api.server.entity.ShieldSuppressionService.acquireCommitted(target,
                AcademyCraft.academy("transfer_shield"), -1, 4);
        check(org.academy.internal.common.entitycontrol.TrueHealthOffsetRuntime.install(target, 13),
                "source true-health offset fixture failed");
        var id = target.getUUID();
        var selection = new Target(id, homeAddress);
        var probe = new Probe(id, destination);
        var results = new LinkedHashMap<String, Object>();
        var destinationForcedBefore = Set.copyOf(destination.getForceLoadedChunks());
        var sourceForcedBefore = Set.copyOf(source.getForceLoadedChunks());
        PROBE.set(probe);
        try {
            var denied = EntitySpatialTransfers.transfer(caster, selection, targetAddress, entity -> false);
            check(denied.status() == Status.DENIED, "server permission must reject");
            unchanged(source, destination, target, origin);
            var stale = new Target(id, new Address(source.dimension(), origin.add(4, 0, 0)));
            check(EntitySpatialTransfers.transfer(caster, stale, targetAddress, entity -> true).status() == Status.TARGET_STALE,
                    "stale coordinates must not find the UUID elsewhere");
            check(EntitySpatialTransfers.transfer(caster, new Target(UUID.randomUUID(), homeAddress), targetAddress,
                    entity -> true).status() == Status.TARGET_STALE, "invented UUID must not select a nearby mob");
            var missing = ResourceKey.create(Registries.DIMENSION, Identifier.fromNamespaceAndPath("academy", "missing_transfer_test"));
            check(EntitySpatialTransfers.transfer(caster, selection, new Address(missing, origin), entity -> true).status()
                    == Status.UNKNOWN_DIMENSION, "unknown dimension must fail before mutation");
            unchanged(source, destination, target, origin);
            results.put("permission_stale_uuid_unknown_dimension", true);

            EntityMotionGuard.imprison(target, "zero_dimension_test", 40);
            try {
                check(EntitySpatialTransfers.transfer(caster, selection, targetAddress, entity -> true).status()
                        == Status.DENIED, "motion protection must block transfer");
                unchanged(source, destination, target, origin);
            } finally { EntityMotionGuard.release(target, "zero_dimension_test"); }
            results.put("motion_protection", true);

            var blocker = BlockPos.containing(remotePosition);
            destination.getChunkAt(blocker);
            check(destination.getBlockState(blocker).isAir(), "destination fixture is occupied");
            destination.setBlockAndUpdate(blocker, Blocks.STONE.defaultBlockState());
            try {
                check(EntitySpatialTransfers.transfer(caster, selection, targetAddress, entity -> true).status()
                        == Status.BLOCKED, "solid destination must not be entered");
                unchanged(source, destination, target, origin);
            } finally { destination.setBlockAndUpdate(blocker, Blocks.AIR.defaultBlockState()); }
            results.put("collision_rejected_without_source_change", true);

            for (int rejection : new int[]{1, 2}) {
                probe.reject = rejection;
                var failed = EntitySpatialTransfers.transfer(caster, selection, targetAddress, entity -> true);
                check(failed.status() == Status.REJECTED, "rejected destination must restore source: " + failed.status());
                check(failed.entity() == target, "recovery must retain the original source instance");
                unchanged(source, destination, target, origin);
                check(probe.completed.isEmpty(), "rejected destination must not publish completion");
            }
            check(probe.rejections == 2, "both real NeoForge destination admission failures must execute");
            probe.reject = 0;
            results.put("cancel_and_exception_restore_unique_source_and_inventory", true);

            var sent = EntitySpatialTransfers.transfer(caster, selection, targetAddress, entity -> true);
            check(sent.transferred() && sent.entity() instanceof Mob, "SEND must succeed: " + sent.status());
            var remote = sent.entity();
            check(remote != target && remote == TeleportEntityLookup.near(destination, id, remotePosition),
                    "SEND must return the replacement destination instance");
            check(!TeleportEntityLookup.owns(source, id) && target.isRemoved(), "SEND must retire the unique source");
            verifyState((Mob) remote, remotePosition);
            check(permanent.isActive() && timed.isActive() && shield.isActive()
                            && permanent.subject() == remote && timed.subject() == remote && shield.subject() == remote,
                    "SEND lost source-owned leases or their replacement subject");
            ((LivingEntity) remote).heal(20);
            check(((LivingEntity) remote).getHealth() == 13 && ((LivingEntity) remote).getAbsorptionAmount() == 4,
                    "SEND admitted healing or lost shield suppression");
            check(probe.completed.size() == 1 && probe.completed.getFirst().entity() == remote
                    && probe.completed.getFirst().destinationLevel() == destination,
                    "completion must describe the actual destination instance");
            results.put("send_new_instance_uuid_state_and_completion", true);

            var fetched = EntitySpatialTransfers.transfer(caster, new Target(id, targetAddress), homeAddress, entity -> true);
            check(fetched.transferred() && fetched.entity() instanceof Mob, "FETCH must succeed: " + fetched.status());
            check(fetched.entity() == TeleportEntityLookup.near(source, id, origin) && !TeleportEntityLookup.owns(destination, id),
                    "FETCH must produce one source-world instance and retire remote instance");
            verifyState((Mob) fetched.entity(), origin);
            check(probe.completed.size() == 2 && probe.completed.getLast().entity() == fetched.entity(),
                    "FETCH completion must describe its replacement instance");
            results.put("fetch_uuid_state_and_completion", true);
            var restored = (LivingEntity) fetched.entity();
            check(permanent.subject() == restored && shield.subject() == restored,
                    "FETCH failed to rebind leases a second time");
            permanent.close();
            check(timed.isActive(), "Closing one migrated source released another source");
            timed.close();
            shield.close();
            check(!org.academy.api.server.entity.VitalSuppressionService.isSuppressed(restored)
                            && !org.academy.api.server.entity.ShieldSuppressionService.isSuppressed(restored),
                    "Migrated source leases cannot be released");
            results.put("health_shield_leases_survive_transfer_and_release_independently", true);
            check(destinationForcedBefore.equals(Set.copyOf(destination.getForceLoadedChunks()))
                    && sourceForcedBefore.equals(Set.copyOf(source.getForceLoadedChunks())),
                    "temporary chunk leases must be released without changing existing forced chunks");
            results.put("temporary_chunk_leases_released", true);
            results.put("source_dimension", source.dimension().identifier().toString());
            results.put("remote_dimension", destination.dimension().identifier().toString());
            return Map.copyOf(results);
        } finally {
            PROBE.remove();
            for (var world : source.getServer().getAllLevels()) {
                var remaining = TeleportEntityLookup.near(world, id, world == source ? origin : remotePosition);
                if (remaining != null) remaining.discard();
            }
        }
    }

    private static void unchanged(ServerLevel source, ServerLevel destination, Mob entity, Vec3 origin) {
        check(TeleportEntityLookup.near(source, entity.getUUID(), origin) == entity
                && !entity.isRemoved() && entity.isAddedToLevel(), "source must remain fully indexed and active");
        check(!TeleportEntityLookup.owns(destination, entity.getUUID()), "failure must not leave a duplicate destination");
        verifyState(entity, origin);
    }

    private static void verifyState(Mob entity, Vec3 position) {
        check(entity.position().distanceToSqr(position) < 1.0e-8, "absolute coordinate must be preserved without scaling");
        check(entity.getHealth() == 13 && entity.getItemBySlot(EquipmentSlot.MAINHAND).is(Items.DIAMOND_SWORD)
                && entity.getItemBySlot(EquipmentSlot.MAINHAND).getCount() == 1, "health and equipment must be preserved");
        check(entity.isNoAi() && entity.isNoGravity() && entity.getYRot() == 37 && entity.getXRot() == 12,
                "AI, gravity and view orientation must be preserved");
        check(entity.getCustomName() != null && entity.getCustomName().getString().equals("zero-dimension-transfer-probe"),
                "custom name must be preserved");
    }

    private static void check(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }

    private static final class Probe {
        private final UUID uuid;
        private final ServerLevel destination;
        private final ArrayList<TeleportCompletedEvent> completed = new ArrayList<>();
        private int reject;
        private int rejections;
        private Probe(UUID uuid, ServerLevel destination) { this.uuid = uuid; this.destination = destination; }
    }
}
