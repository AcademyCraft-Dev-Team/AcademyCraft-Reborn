package org.academy.internal.common.ability.program;

import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.darkmatter.DarkmatterLiquid;
import org.academy.internal.common.ability.teleport.targeting.TeleportEntityLookup;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.TicketStorage;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import net.neoforged.neoforge.server.loading.ServerModLoader;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.data.AbilityData;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.academy.api.server.entity.VitalSuppressionService;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeCatalog;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeIds;
import org.academy.internal.common.ability.accelerator.program.ServerAcceleratorProgramRuntime;
import org.academy.internal.common.ability.darkmatter.program.DarkmatterProgramNodeCatalog;
import org.academy.internal.common.ability.darkmatter.program.DarkmatterProgramNodeIds;
import org.academy.internal.common.ability.darkmatter.program.ServerDarkmatterProgramRuntime;
import org.academy.internal.common.ability.meltdowner.program.MeltdownerProgramNodeCatalog;
import org.academy.internal.common.ability.meltdowner.program.MeltdownerProgramNodeIds;
import org.academy.internal.common.ability.meltdowner.program.ServerMeltdownerProgramRuntime;
import org.academy.internal.common.ability.electromaster.program.ElectromasterProgramNodeCatalog;
import org.academy.internal.common.ability.electromaster.program.ElectromasterProgramNodeIds;
import org.academy.internal.common.ability.electromaster.program.ServerElectromasterProgramRuntime;
import org.academy.internal.common.ability.electromaster.skills.lv3.CurrentRecharge;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import org.academy.internal.common.ability.teleport.program.ServerTeleportProgramRuntime;
import org.academy.internal.common.ability.teleport.program.TeleportProgramNodeCatalog;
import org.academy.internal.common.ability.teleport.program.TeleportProgramNodeIds;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.level.block.entity.WirelessNodeBlockEntity;
import org.jspecify.annotations.NonNull;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static org.academy.api.common.ability.program.ProgramValueTypes.*;
import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;
import static org.academy.internal.common.entitycontrol.GameTestAttributes.requireAttribute;

/** Restricted test-only policy, never installed in a client, ordinary server, or an addon session. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class ProgramSpaceGameTest {
    private static final Identifier ID = AcademyCraft.academy("precision_phase_space");
    private static boolean fixture;
    private static ServerPlayer owner;
    private static ServerPlayer crossed;
    private static boolean enabled;
    private static long epoch;

    private ProgramSpaceGameTest() {}

    static boolean installed() {
        return fixture;
    }

    @SubscribeEvent
    public static void registerType(RegisterEvent event) {
        if (ServerModLoader.isGameTestServer() && !ProgramSpacePolicy.installed()) {
            ProgramSpacePolicy.register(AcademyCraft.academy("current_recharge"),
                    player -> player == owner || SpatialSelectionGameTests.authorized(player.getUUID()),
                    player -> enabled, player -> epoch, player -> player == crossed);
            fixture = true;
        }
        event.register(Registries.TEST_INSTANCE_TYPE, ID, () -> Instance.CODEC);
    }

    @SubscribeEvent
    public static void registerTest(RegisterGameTestsEvent event) {
        if (!fixture) return;
        var environment = event.registerEnvironment(ID, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(ID, new Instance(new TestData<>(environment, Identifier.withDefaultNamespace("empty"),
                1200, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static void verify(GameTestHelper helper, ServerPlayer player) {
        var local = player.level();
        var remote = local.getServer().getLevel(Level.NETHER);
        if (remote == null) throw helper.assertionException(Component.literal("Missing Nether dimension"));
        var system = AbilitySystemServer.getSystem(player);
        system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.ELECTROMASTER.get());
        system.setPlayerLevel(player.getUUID(), 5);
        system.setPlayerBaseMaxCP(player.getUUID(), 10_000);
        system.setPlayerAvailableCP(player.getUUID(), 10_000);
        system.setPlayerStatus(player.getUUID(), AbilityData.Status.NORMAL);
        for (var skill : List.of(Skills.CURRENT_RECHARGE.get(), Skills.ARC_GENERATE.get())) {
            system.addPlayerSkill(player, skill.getKeyString());
            if (!skill.isEnabled(player)) system.toggleSkill(player.getUUID(), skill.getKeyString());
        }
        var netherPos = fixturePosition(helper);
        local.getChunkAt(netherPos);
        var remoteBefore = remote.getBlockState(netherPos);
        var localBefore = local.getBlockState(netherPos);
        var node = org.academy.internal.common.world.level.block.Blocks.WIRELESS_NODE.get().defaultBlockState();
        var victim = new Victim(remote);
        var absent = new BlockPos(3_200_000, 76, -3_200_000);
        try {
            local.setBlock(netherPos, node, Block.UPDATE_CLIENTS);
            remote.setBlock(netherPos, node, Block.UPDATE_CLIENTS);
            var localEnergy = (WirelessNodeBlockEntity) Objects.requireNonNull(local.getBlockEntity(netherPos));
            var remoteEnergy = (WirelessNodeBlockEntity) Objects.requireNonNull(remote.getBlockEntity(netherPos));
            localEnergy.setEnergyStored(0);
            remoteEnergy.setEnergyStored(0);
            var denied = new Run(player).address(remote, netherPos);
            check(!((Boolean) denied.get("available").value()), "Unqualified program queried the remote world");
            owner = player;
            // Raw coordinates and UUIDs cannot carry a protected origin into legacy actions.
            check(!ProgramReach.query(player).contains(Vec3.atCenterOf(netherPos)),
                    "Projection silently extended an unverified local selector");
            var localPhase = new Run(player).address(local, netherPos);
            check((boolean) localPhase.get("available").value(), "Far loaded local projection is unavailable");
            var missing = new Run(player).address(remote, absent);
            check(!(boolean) missing.get("available").value() && !hasChunkAt(remote, absent), "A read loaded a chunk");
            var repeat = new Run(player, ProgramActionTransaction.sequential());
            var ready = repeat.load(remote, netherPos);
            check(ready.directive() == ProgramNodeStep.Directive.CONTINUE
                    && (boolean) ready.outputs().get("available").value(), "Planted tree did not receive phase outputs");
            float before = cp();
            float expected = system.quoteTimedOccupation(player, 15, Skills.CURRENT_RECHARGE.get());
            repeat.recharge(ready.outputs(), "energy");
            repeat.commit();
            check(remoteEnergy.getEnergyStored() == 1000 && localEnergy.getEnergyStored() == 0
                    && expected > 0 && Math.abs(before - cp() - expected) < 0.01,
                    "Expected one remote FE insertion, one debit and an unchanged local machine");
            var stale = new Run(player);
            stale.recharge(stale.address(remote, netherPos), "energy");
            remote.setBlock(netherPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            remote.setBlock(netherPos, node, Block.UPDATE_CLIENTS);
            before = cp();
            check(!stale.transaction.commit().successful() && cp() == before, "Replacement machine accepted old credentials");
            var signal = new Run(player);
            signal.recharge(signal.address(remote, netherPos), "redstone");
            signal.commit();
            check(CurrentRecharge.Server.hasArtificialSignal(remote, netherPos)
                    && !CurrentRecharge.Server.hasArtificialSignal(local, netherPos), "Redstone pulse entered the wrong dimension");
            signal.transaction.rollback();
            check(!CurrentRecharge.Server.hasArtificialSignal(remote, netherPos), "Signal rollback failed");
            enable(player, Skills.MAGNET_MANIPULATION.get());
            var cell = netherPos.west(2);
            var original = remote.getBlockState(cell);
            var control = local.getBlockState(cell);
            var slot = player.getInventory().getItem(8);
            try {
                player.getInventory().setItem(8, ItemStack.EMPTY);
                remote.setBlock(cell, Blocks.IRON_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
                var transfer = new Run(player);
                var address = (ProgramFactor.Projection) transfer.address(remote, cell).get("value").value();
                var config = new ElectromasterProgramNodeCatalog.MagneticConfiguration(1,
                        ElectromasterProgramNodeCatalog.EnergyTargetType.BLOCK,
                        ElectromasterProgramNodeCatalog.MagneticMode.TRANSFER, false);
                transfer.execute(ElectromasterProgramNodeIds.MAGNETIC_MOVE,
                        new ProgramGroupAction.Configuration<>(config, false),
                        Map.of("position", List.of(new ProgramValue<>(VECTOR, ProgramVector.addressed(address.address()))),
                                "slot", List.of(new ProgramValue<>(FLOAT, 9.0)),
                                "collect", List.of(new ProgramValue<>(BOOLEAN, true))));
                transfer.commit();
                check(remote.getBlockState(cell).isAir() && local.getBlockState(cell) == control
                        && player.getInventory().getItem(8).is(Blocks.IRON_BLOCK.asItem()), "Magnetic transfer world mismatch");
                System.out.println("PRECISION_PASS magnetic_transfer_remote_collect");
            } finally {
                player.getInventory().setItem(8, slot);
                remote.setBlock(cell, original, Block.UPDATE_CLIENTS);
            }

            var point = Vec3.atCenterOf(netherPos);
            victim.setPos(point.x, point.y + 1, point.z);
            requireAttribute(victim, Attributes.MAX_HEALTH).setBaseValue(1000);
            victim.setHealth(1000);
            check(remote.addFreshEntity(victim), "Could not add remote victim");
            check(remote.getEntity(victim.getUUID()) == victim, "Remote fixture chunk is not tracking its entities");
            check(ProgramProjection.accepts(player, remote, victim, true), "The remote fixture is protected");
            var regular = new Run(player);
            regular.arc(remote, netherPos, victim);
            regular.commit();
            check(victim.getHealth() < 1000 && !VitalSuppressionService.isSuppressed(victim),
                    "Disabled mode rejected the hit or capped healing");
            enabled = true;
            epoch++;
            victim.invulnerableTime = 0;
            var delayed = new Run(player);
            delayed.arc(remote, netherPos, victim);
            epoch += 2;
            delayed.commit();
            check(!VitalSuppressionService.isSuppressed(victim), "A new mode epoch upgraded a pending action");
            victim.invulnerableTime = 0;
            var deep = new Run(player);
            deep.arc(remote, netherPos, victim);
            before = victim.getHealth();
            deep.commit();
            var capped = victim.getHealth();
            check(capped < before && ProgramSpacePolicy.suppressedTargets(player) == 1, "No projected health ceiling");
            victim.setHealth(1000);
            check(victim.getHealth() == capped, "Healing exceeded the admitted loss");
            enabled = false;
            epoch++;
            ProgramSpacePolicy.release(player);
            check(!VitalSuppressionService.isSuppressed(victim) && victim.getHealth() == capped, "Release healed the target");
            victim.setHealth(1000);
            check(victim.getHealth() == 1000, "Release did not restore healing: actual=" + victim.getHealth()
                    + ", max=" + victim.getMaxHealth() + ", cap=" + capped + ", raw="
                    + VitalSuppressionService.rawRead(victim, victim::getHealth));
            enabled = true;
            epoch++;
            victim.invulnerableTime = 0;
            victim.setHealth(0.5f);
            var lethal = new Run(player);
            lethal.arc(remote, netherPos, victim);
            lethal.commit();
            check(victim.deaths == 1 && victim.killer == player && victim.cta, "Lethal arc lost attribution or settled twice");
            verifyMovement(player, remote, netherPos);
            verifyMatter(player, remote, netherPos.east(2));
        } finally {
            ProgramSpacePolicy.release(player);
            owner = null;
            enabled = false;
            epoch++;
            victim.discard();
            remote.setBlock(netherPos, remoteBefore, Block.UPDATE_CLIENTS);
            local.setBlock(netherPos, localBefore, Block.UPDATE_CLIENTS);
        }
    }

    private static void verifyMovement(ServerPlayer player, ServerLevel remote, BlockPos pos) {
        AbilityProgramDefinitions.all().stream().flatMap(definition -> definition.editorCatalog().entries().stream()
                .filter(entry -> entry.type().role() == ProgramNodeRole.ACTION && entry.visible())
                .map(entry -> entry.id().toString())).distinct().sorted()
                .forEach(id -> System.out.println("PRECISION_ACTION " + id));
        var system = AbilitySystemServer.getSystem(player);
        var target = new Victim(remote);
        var start = Vec3.atCenterOf(pos.above());
        var destination = pos.offset(3, 2, 0);
        var previous = remote.getBlockState(destination);
        var head = remote.getBlockState(destination.above());
        try {
            target.setPos(start.x, start.y, start.z);
            check(remote.addFreshEntity(target), "Could not add movement subject");
            var edge = pos.offset(32, 0, 0);
            check(ProgramProjection.loaded(remote, edge) != null && !CurrentRecharge.Server.signalAreaLoaded(remote, edge),
                    "Read-only ticket fringe accepted a redstone action");
            var endpoint = ProgramProjection.target(player, remote, start, target);
            check(endpoint != null && !endpoint.permitsMovement(player, target, Vec3.atCenterOf(edge), true),
                    "Read-only ticket fringe accepted continuous movement");
            remote.setBlock(destination, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            remote.setBlock(destination.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.TELEPORT.get());
            enable(player, Skills.QUICK_LOCATION_TELEPORT.get());
            var teleport = new Run(player, TeleportProgramNodeCatalog.TELEPORT, new ServerTeleportProgramRuntime(player));
            var projected = teleport.subject(remote, pos, target);
            check(!teleport.safe(projected, remote, destination), "Projected safety accepted an occupied cell");
            remote.setBlock(destination, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            check(teleport.safe(projected, remote, destination), "Projected safety rejected an empty cell");
            var location = teleport.address(remote, destination);
            var config = new TeleportProgramNodeCatalog.TargetTeleportConfiguration(1, TeleportProgramNodeCatalog.TargetType.ENTITY);
            teleport.execute(TeleportProgramNodeIds.ENTITY_TELEPORT, new ProgramGroupAction.Configuration<>(config, false),
                    Map.of("entity", List.of(projected), "destination", List.of(location.get("value"))));
            teleport.commit();
            check(target.level() == remote && target.position().distanceToSqr(Vec3.atCenterOf(destination)) < 1.0e-8,
                    "Projected teleport used the wrong world or destination");
            teleport.transaction.rollback();
            check(target.position().distanceToSqr(start) < 1.0e-8, "Projected teleport did not roll back");

            // Remote non-living ItemEntity recycled back to the player (entity destination) beyond 64 blocks.
            var dropped = new ItemEntity(
                    remote, start.x, start.y, start.z,
                    new ItemStack(Items.DIAMOND));
            check(remote.addFreshEntity(dropped), "Could not add remote item entity");
            var droppedId = dropped.getUUID();
            try {
                var itemProjection = ProgramProjection.targetAny(player, remote, dropped.position(), dropped);
                check(itemProjection != null, "Projected non-living item entity was rejected");
                var pullItem = new Run(player, TeleportProgramNodeCatalog.TELEPORT, new ServerTeleportProgramRuntime(player));
                var itemFactor = pullItem.subject(remote, pos, dropped);
                var playerFactor = new ProgramValue<>(FACTOR, new ProgramFactor.Entity(player.getUUID()));
                pullItem.execute(TeleportProgramNodeIds.ENTITY_TELEPORT,
                        new ProgramGroupAction.Configuration<>(config, false),
                        Map.of("entity", List.of(itemFactor), "destination", List.of(playerFactor)));
                pullItem.commit();
                var movedItem = TeleportEntityLookup.near(player.level(), droppedId, player.position());
                check(movedItem instanceof ItemEntity arrivedItem
                        && !TeleportEntityLookup.owns(remote, droppedId)
                        && arrivedItem.position().distanceToSqr(player.position()) < 4.0
                        && arrivedItem.getItem().is(Items.DIAMOND),
                        "Remote item entity was not recycled to player: local=" + movedItem
                                + ", remote=" + remote.getEntity(droppedId) + ", player=" + player.position());
                pullItem.transaction.rollback();
                var restoredItem = TeleportEntityLookup.near(remote, droppedId, start);
                check(restoredItem instanceof ItemEntity returnedItem
                        && !TeleportEntityLookup.owns(player.level(), droppedId)
                        && returnedItem.position().distanceToSqr(start) < 1.0e-8
                        && returnedItem.getItem().is(Items.DIAMOND),
                        "Remote item entity did not roll back cleanly");
            } finally {
                var inLocal = TeleportEntityLookup.near(player.level(), droppedId, player.position());
                if (inLocal != null) inLocal.discard();
                var inRemote = TeleportEntityLookup.near(remote, droppedId, start);
                if (inRemote != null) inRemote.discard();
                if (!dropped.isRemoved()) dropped.discard();
            }

            // Remote block teleported back near the player beyond 64 blocks / cross-dimension.
            var localRecyclePos = player.blockPosition().offset(2, 0, 0);
            var remoteBlockBefore = remote.getBlockState(destination);
            var localRecycleBefore = player.level().getBlockState(localRecyclePos);
            try {
                remote.setBlock(destination, Blocks.GOLD_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
                player.level().setBlock(localRecyclePos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                var pullBlock = new Run(player, TeleportProgramNodeCatalog.TELEPORT, new ServerTeleportProgramRuntime(player));
                var blockConfig = new TeleportProgramNodeCatalog.TargetTeleportConfiguration(
                        1, TeleportProgramNodeCatalog.TargetType.BLOCK);
                var remoteBlockAddr = pullBlock.address(remote, destination);
                var localDestVec = new ProgramValue<>(FACTOR, new ProgramFactor.Vector(new ProgramVector(
                        localRecyclePos.getX() + 0.5, localRecyclePos.getY() + 0.5, localRecyclePos.getZ() + 0.5)));
                pullBlock.execute(TeleportProgramNodeIds.ENTITY_TELEPORT,
                        new ProgramGroupAction.Configuration<>(blockConfig, false),
                        Map.of("block", List.of(remoteBlockAddr.get("value")), "destination", List.of(localDestVec)));
                pullBlock.commit();
                check(remote.getBlockState(destination).isAir()
                        && player.level().getBlockState(localRecyclePos).is(Blocks.GOLD_BLOCK),
                        "Remote block was not recycled near player");
                pullBlock.transaction.rollback();
                check(remote.getBlockState(destination).is(Blocks.GOLD_BLOCK)
                        && player.level().getBlockState(localRecyclePos).isAir(),
                        "Remote block recycle did not roll back");
            } finally {
                remote.setBlock(destination, remoteBlockBefore, Block.UPDATE_CLIENTS);
                player.level().setBlock(localRecyclePos, localRecycleBefore, Block.UPDATE_CLIENTS);
            }

            system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.ACCELERATOR.get());
            enable(player, Skills.VECTOR_ACCEL.get());
            var push = new Run(player, AcceleratorProgramNodeCatalog.ACCELERATOR, new ServerAcceleratorProgramRuntime(player));
            var previousVelocity = target.getDeltaMovement();
            push.execute(AcademyCraft.academy("program/core/action/factor_vector_push"),
                    new ProgramGroupAction.Configuration<>("entity", false),
                    Map.of("entity", List.of(push.subject(remote, pos, target)),
                            "direction", List.of(new ProgramValue<>(VECTOR, new ProgramVector(1, 0, 0))),
                            "velocity", List.of(new ProgramValue<>(FLOAT, 10.0))));
            push.commit();
            check(target.getDeltaMovement().x > previousVelocity.x, "Projected velocity did not reach the remote entity");
            push.transaction.rollback();
            check(target.getDeltaMovement().equals(previousVelocity), "Projected velocity did not roll back");
            var displacement = new Run(player, AcceleratorProgramNodeCatalog.ACCELERATOR, new ServerAcceleratorProgramRuntime(player));
            displacement.execute(AcceleratorProgramNodeIds.DISPLACE_TARGET,
                    new ProgramGroupAction.Configuration<>(new AcceleratorProgramNodeCatalog.DisplacementConfiguration(0), false),
                    Map.of("target", List.of(displacement.subject(remote, pos, target)),
                            "direction", List.of(new ProgramValue<>(VECTOR, new ProgramVector(1, 0, 0)))));
            var before = cp();
            displacement.commit();
            check(cp() < before && !VitalSuppressionService.isSuppressed(target), "Vector motion lost cost or inflicted damage");
            displacement.transaction.rollback();
            enable(player, Skills.KINETIC_ENERGY_APPLIED.get());
            var outside = new Victim(remote);
            try {
                outside.setPos(start.x + 4, start.y, start.z);
                check(remote.addFreshEntity(outside), "Missing shockwave control");
                var health = target.getHealth();
                var control = outside.getHealth();
                var wave = new Run(player, AcceleratorProgramNodeCatalog.ACCELERATOR, new ServerAcceleratorProgramRuntime(player));
                var address = (ProgramFactor.Projection) wave.address(remote, pos.above()).get("value").value();
                wave.execute(AcceleratorProgramNodeIds.KINETIC_SHOCKWAVE,
                        new ProgramGroupAction.Configuration<>(new AcceleratorProgramNodeCatalog.ShockwaveConfiguration(1, false, 2), false),
                        Map.of("position", List.of(new ProgramValue<>(VECTOR, ProgramVector.addressed(address.address()))),
                                "direction", List.of(new ProgramValue<>(VECTOR, new ProgramVector(1, 0, 0)))));
                wave.commit();
                check(target.getHealth() < health && outside.getHealth() == control, "Wrong shockwave dimension or radius");
            } finally {
                outside.discard();
            }
        } finally {
            target.discard();
            remote.setBlock(destination, previous, Block.UPDATE_CLIENTS);
            remote.setBlock(destination.above(), head, Block.UPDATE_CLIENTS);
        }
    }

    private static void verifyMatter(ServerPlayer player, ServerLevel remote, BlockPos pos) {
        var system = AbilitySystemServer.getSystem(player);
        system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.DARKMATTER.get());
        enable(player, Skills.DARKMATTER_GENERATION.get());
        system.getDarkmatterResourceManager().reconcile(player);
        enable(player, Skills.DARKMATTER_SHAPING.get());
        enable(player, Skills.DARKMATTER_DISASSEMBLE.get());
        check(system.getDarkmatterResourceManager().debugSetPools(player, 100, 0, 0, 0), "Missing matter");
        var before = remote.getBlockState(pos);
        var local = player.level().getBlockState(pos);
        var target = new Victim(remote);
        try {
            remote.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            var shape = new Run(player, DarkmatterProgramNodeCatalog.DARKMATTER, new ServerDarkmatterProgramRuntime(player));
            var address = (ProgramFactor.Projection) shape.address(remote, pos).get("value").value();
            var config = new ProgramFactorAbilityNodes.Construction("solid",
                    DarkmatterLiquid.WATER, 1, 2);
            shape.execute(AcademyCraft.academy("program/core/action/darkmatter_construct"),
                    new ProgramGroupAction.Configuration<>(config, false),
                    Map.of("position", List.of(new ProgramValue<>(VECTOR, ProgramVector.addressed(address.address())))));
            shape.commit();
            check(!remote.getBlockState(pos).isAir() && player.level().getBlockState(pos) == local, "Wrong shaping world");
            var point = Vec3.atCenterOf(pos.above());
            target.setPos(point.x, point.y, point.z);
            check(remote.addFreshEntity(target), "Missing disassembly subject");
            var health = target.getHealth();
            var destroy = new Run(player, DarkmatterProgramNodeCatalog.DARKMATTER, new ServerDarkmatterProgramRuntime(player));
            var collection = new ProgramFactor.Collection(List.of((ProgramFactor) destroy.address(remote, pos).get("value").value(),
                    destroy.subject(remote, pos, target).value()));
            destroy.execute(DarkmatterProgramNodeIds.DISASSEMBLE,
                    new ProgramGroupAction.Configuration<>(new DarkmatterProgramNodeCatalog.PowerConfiguration(1), true),
                    Map.of("targets", List.of(new ProgramValue<>(FACTOR_COLLECTION, collection))));
            destroy.commit();
            check(remote.getBlockState(pos).isAir() && player.level().getBlockState(pos) == local
                    && target.getHealth() < health, "Wrong disassembly dimension or target");
        } finally {
            target.discard();
            remote.setBlock(pos, before, Block.UPDATE_CLIENTS);
        }
    }

    private static void enable(ServerPlayer player, Skill skill) {
        var system = AbilitySystemServer.getSystem(player);
        system.setPlayerLevel(player.getUUID(), 5);
        system.setPlayerBaseMaxCP(player.getUUID(), 10_000);
        system.setPlayerAvailableCP(player.getUUID(), 10_000);
        system.setPlayerStatus(player.getUUID(), AbilityData.Status.NORMAL);
        system.addPlayerSkill(player, skill.getKeyString());
        if (!skill.isEnabled(player)) system.toggleSkill(player.getUUID(), skill.getKeyString());
    }

    private static float cp() {
        return AbilitySystemServer.getSystem(owner).getPlayerAvailableCP(owner.getUUID());
    }

    private static BlockPos fixturePosition(GameTestHelper helper) {
        var position = helper.absolutePos(new BlockPos(6, 5, 6));
        return new BlockPos((position.getX() & ~15) + 8, 76, (position.getZ() & ~15) + 8);
    }

    private static void check(boolean value, String failure) {
        if (!value) throw new IllegalStateException(failure);
    }

    static final class Run {
        private final ProgramActionTransaction transaction;
        private final ProgramVmContext context;
        private final Identifier category;
        private int nextId;

        Run(ServerPlayer player) {
            this(player, ElectromasterProgramNodeCatalog.ELECTROMASTER, new ServerElectromasterProgramRuntime(player));
        }

        Run(ServerPlayer player, ProgramActionTransaction transaction) {
            this(player, ElectromasterProgramNodeCatalog.ELECTROMASTER, new ServerElectromasterProgramRuntime(player), transaction);
        }

        Run(ServerPlayer player, Identifier category, Object runtime) {
            this(player, category, runtime, new ProgramActionTransaction());
        }

        Run(ServerPlayer player, Identifier category, Object runtime, ProgramActionTransaction transaction) {
            this.transaction = transaction;
            this.category = category;
            var frame = new ProgramExecutionFrame(transaction, runtime);
            context = new ProgramVmContext(player.level().getGameTime(), new HashMap<>(), new HashMap<>(), frame);
        }

        @SuppressWarnings("unchecked")
        <C> Map<String, ProgramValue<?>> execute(Identifier id, C config, Map<String, List<ProgramValue<?>>> inputs) {
            var definition = AbilityProgramDefinitions.require(category);
            var node = (ProgramNodeExecutor<C>) definition.executors().find(id);
            check(node != null, "Missing registered node " + id);
            context.enterNode(++nextId, id);
            return node.execute(context, config, new ProgramInputView(inputs)).outputs();
        }

        Map<String, ProgramValue<?>> address(ServerLevel level, BlockPos pos) {
            return execute(AcademyCraft.academy("program/core/query/phase_coordinate"), false, inputs(level, pos));
        }

        Map<String, ProgramValue<?>> status(ServerLevel level, BlockPos pos) {
            return execute(AcademyCraft.academy("program/core/query/phase_chunk_status"), false, inputs(level, pos));
        }

        @SuppressWarnings("unchecked")
        ProgramNodeStep migrate(ProgramInputView inputs) {
            var id = inputs.first("entity").isPresent() ? MeltdownerProgramNodeIds.ENTITY_TRANSFER
                    : MeltdownerProgramNodeIds.BLOCK_TRANSFER;
            var executor = (ProgramNodeExecutor<ProgramGroupAction.Configuration<MeltdownerProgramNodeCatalog.TransferConfiguration>>)
                    Objects.requireNonNull(AbilityProgramDefinitions.require(category).executors().find(id));
            context.enterNode(1001, id);
            return executor.execute(context, new ProgramGroupAction.Configuration<>(
                    new MeltdownerProgramNodeCatalog.TransferConfiguration(false, 1, 1, 1, 0), false), inputs);
        }

        @SuppressWarnings("unchecked")
        ProgramNodeStep load(ServerLevel level, BlockPos pos) {
            var id = AcademyCraft.academy("program/core/action/phase_load_chunk");
            var definition = AbilityProgramDefinitions.require(category);
            var node = (ProgramNodeExecutor<Boolean>) definition.executors().find(id);
            check(node != null, "Missing registered node " + id);
            context.enterNode(1000, id);
            return node.execute(context, false, new ProgramInputView(inputs(level, pos)));
        }

        private static Map<String, List<ProgramValue<?>>> inputs(ServerLevel level, BlockPos pos) {
            var point = Vec3.atCenterOf(pos);
            return Map.of(
                    "dimension", List.of(new ProgramValue<>(TEXT, level.dimension().identifier().toString())),
                    "position", List.of(new ProgramValue<>(VECTOR, new ProgramVector(point.x, point.y, point.z))));
        }

        void recharge(Map<String, ProgramValue<?>> location, String mode) {
            execute(AcademyCraft.academy("program/core/action/factor_current_recharge"), mode, Map.of(
                    "blocks", List.of(location.get("blocks"))));
        }

        ProgramValue<ProgramFactor> subject(ServerLevel level, BlockPos pos, Entity target) {
            var location = address(level, pos);
            var projected = execute(AcademyCraft.academy("program/core/query/phase_origin"), false,
                    Map.of("value", List.of(location.get("value"))));
            var targets = (ProgramFactor.Collection) projected.get("targets").value();
            var victim = targets.values().stream().filter(member -> member instanceof ProgramFactor.Projection phase
                    && phase.entity().orElseThrow().equals(target.getUUID())).findFirst().orElseThrow();
            return new ProgramValue<>(FACTOR, victim);
        }

        boolean safe(ProgramValue<?> subject, ServerLevel level, BlockPos dest) {
            var destination = address(level, dest).get("value");
            return (boolean) execute(AcademyCraft.academy("program/core/query/phase_status"), false, Map.of(
                    "value", List.of(subject), "destination", List.of(destination))).get("executable").value();
        }

        void arc(ServerLevel level, BlockPos pos, Cow target) {
            var victim = subject(level, pos, target);
            execute(ElectromasterProgramNodeIds.ARC_DISCHARGE,
                    new ProgramGroupAction.Configuration<>(new ElectromasterProgramNodeCatalog.PowerConfiguration(1), false),
                    Map.of("entity", List.of(victim)));
        }

        void commit() {
            var result = transaction.commit();
            if (!result.successful()) throw new IllegalStateException("Action failed in " + result.phase(), result.cause());
        }
    }

    private static final class Victim extends Cow {
        private int deaths;
        private boolean cta;
        private Object killer;

        Victim(ServerLevel level) { super(EntityTypes.COW, level); }

        @Override public void die(DamageSource source) {
            deaths++;
            cta = source.is(DamageTypes.CTA);
            killer = source.getEntity();
            super.die(source);
        }
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);
        Instance(TestData<Holder<TestEnvironmentDefinition<?>>> data) { super(data); }
        @Override public void run(GameTestHelper helper) {
            var remote = helper.getLevel().getServer().getLevel(Level.NETHER);
            if (remote == null) throw helper.assertionException(Component.literal("Missing Nether dimension"));
            var pos = fixturePosition(helper);
            int x = pos.getX() >> 4, z = pos.getZ() >> 4;
            // The fixture generates and saves the destination, then drops all tickets before admission.
            // Also save the light dependency ring, which need not have flushed on the first unload tick.
            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) remote.getChunk(x + dx, z + dz);
            }
            remote.getChunkSource().save(true);
            var local = helper.absolutePos(new BlockPos(-80, 5, 4));
            var center = new Vec3((local.getX() & ~15) + 8.5, local.getY(), (local.getZ() & ~15) + 8.5);
            var trial = new Trial(helper, remote, pos, CapturedProgramPlayer.create(helper.getLevel(), UUID.randomUUID(),
                    "phase-test", center));
            trial.after(3, trial::checkDenied);
        }

        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("Precision phase space"); }
    }

    private record Trial(GameTestHelper helper, ServerLevel remote, BlockPos pos, CapturedProgramPlayer peer) {
        enum Finish { REVOKE, EXPIRE, DISCONNECT }

        void after(int ticks, Runnable task) {
            helper.runAfterDelay(ticks, () -> {
                try {
                    task.run();
                } catch (RuntimeException | Error error) {
                    AcademyCraft.LOGGER.error("Program space game test failed", error);
                    crossed = null;
                    peer.close();
                    throw error;
                }
            });
        }

        boolean ticket(BlockPos target) {
            return remote.getDataStorage().computeIfAbsent(TicketStorage.TYPE).getTickets(ChunkPos.pack(target))
                    .stream().anyMatch(ticket -> ticket.getType() == ProgramChunkLeases.TICKET);
        }

        Run newAction() { return new Run(peer.player(), ProgramActionTransaction.sequential()); }

        void checkDenied() {
            var type = ProgramChunkLeases.TICKET;
            check(!type.persist() && type.doesSimulate() && type.doesLoad() && type.canExpireIfUnloaded()
                    && type.timeout() == ProgramChunkLeases.LEASE_TICKS + 1, "Chunk ticket has unsafe flags");
            try {
                newAction().load(remote, pos);
                throw new IllegalStateException("Unqualified action loaded a chunk");
            } catch (ProgramActionFailure denied) {
                check(denied.diagnostic() == ProgramVmDiagnostic.PHASE_CHUNK_LOCKED && !ticket(pos), "Unauthorized ticket");
            }
            crossed = peer.player();
            try {
                newAction().load(remote, new BlockPos(31_000_000, 70, 0));
                throw new IllegalStateException("World border did not reject a load request");
            } catch (ProgramActionFailure denied) {
                check(denied.diagnostic() == ProgramVmDiagnostic.TARGET_PROTECTED, "Expected world border denial");
            }
            var absent = new BlockPos(3_200_000, 76, -3_200_000);
            var missing = newAction();
            check(missing.load(remote, absent).directive() == ProgramNodeStep.Directive.RETRY, "Expected an async scan");
            after(22, () -> {
                check(!ticket(absent) && !hasChunkAt(remote, absent), "Generated a missing chunk");
                try {
                    missing.load(remote, absent);
                    throw new IllegalStateException("Accepted a missing chunk");
                } catch (ProgramActionFailure denied) {
                    check(denied.diagnostic() == ProgramVmDiagnostic.PHASE_CHUNK_NOT_GENERATED,
                            "Unexpected scan result: " + denied.diagnostic());
                }
                missing.transaction.abort();
                check(!hasChunkAt(remote, pos), "Fixture never unloaded");
                var cancelled = newAction();
                check(cancelled.load(remote, pos).directive() == ProgramNodeStep.Directive.RETRY, "No preflight to abort");
                cancelled.transaction.abort();
                after(22, () -> {
                    check(!ticket(pos) && !hasChunkAt(remote, pos), "A cancelled scan later added a ticket");
                    await(newAction(), Finish.REVOKE);
                });
            });
        }

        void await(Run request, Finish finish) {
            var step = request.load(remote, pos);
            check(request.transaction.size() == 1, "Retry staged the same action twice");
            var status = request.status(remote, pos);
            if (step.directive() == ProgramNodeStep.Directive.RETRY) {
                check(status.get("reason").value().equals("PREPARING"), "Missing pending status");
                after(1, () -> await(request, finish));
                return;
            }
            check(step.directive() == ProgramNodeStep.Directive.CONTINUE && ticket(pos)
                    && (boolean) status.get("available").value() && !(boolean) step.outputs().get("available").value(),
                    "Ticket must be active without granting unplanted phase access");
            request.commit();
            request.transaction.release();
            if (finish == Finish.DISCONNECT) {
                peer.close();
                crossed = null;
                check(!ticket(pos), "Disconnect retained a temporary ticket");
                var second = CapturedProgramPlayer.create(helper.getLevel(), UUID.randomUUID(), "phase-death",
                        helper.absoluteVec(new Vec3(-80, 5, 4)));
                var next = new Trial(helper, remote, pos, second);
                next.after(3, next::dieDuringScan);
                return;
            }
            if (finish == Finish.REVOKE) {
                crossed = null;
                after(2, () -> {
                    check(!ticket(pos), "A revoked crossing retained a temporary ticket");
                    crossed = peer.player();
                    after(ProgramChunkLeases.COOLDOWN_TICKS + 1, () -> await(newAction(), Finish.EXPIRE));
                });
                return;
            }
            check(!remote.getForceLoadedChunks().contains(ChunkPos.pack(pos)), "Persistent forced chunk leaked");
            verify(helper, peer.player());
            verifyZeroTransfer();
            after(((Number) status.get("ticks").value()).intValue() + 1, () -> {
                check(!ticket(pos) && request.status(remote, pos).get("reason").value().equals("COOLDOWN"),
                        "Action or query renewed the lease");
                try {
                    newAction().load(remote, pos);
                    throw new IllegalStateException("Ticket was immediately renewed after expiry");
                } catch (ProgramActionTransaction.SettlementException denied) {
                    check(denied.result().cause() instanceof ProgramActionFailure failure
                            && failure.diagnostic() == ProgramVmDiagnostic.PHASE_CHUNK_COOLDOWN,
                            "Cooldown lost its diagnostic");
                }
                after(ProgramChunkLeases.COOLDOWN_TICKS + 1, () -> await(newAction(), Finish.DISCONNECT));
            });
        }

        void verifyZeroTransfer() {
            var player = peer.player();
            owner = player;
            var system = AbilitySystemServer.getSystem(player);
            system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.MELTDOWNER.get());
            enable(player, Skills.ZERO_DIMENSION_POINT.get());
            var start = pos.atY(140);
            var end = new BlockPos((player.getBlockX() & ~15) + 8, 90, (player.getBlockZ() & ~15) + 8);
            var home = player.level();
            check(start.distSqr(end) > 64 * 64 && hasChunkAt(home, end), "Invalid long transfer fixture");
            var target = new Victim(remote);
            var center = Vec3.atCenterOf(start);
            target.setPos(center.x, center.y, center.z);
            target.setNoGravity(true);
            target.setNoAi(true);
            target.setInvulnerable(true);
            check(remote.addFreshEntity(target), "Missing zero dimension subject");
            var absent = new BlockPos(3_200_000, 76, -3_200_000);
            var rejected = new Run(player, MeltdownerProgramNodeCatalog.MELTDOWNER,
                    new ServerMeltdownerProgramRuntime(player), ProgramActionTransaction.sequential());
            var before = cp();
            try {
                rejected.migrate(transferInputs(rejected, target, start, absent));
                throw new IllegalStateException("Zero dimension loaded missing endpoint");
            } catch (ProgramActionTransaction.SettlementException expected) {
                check(cp() == before && !hasChunkAt(home, absent), "Denied transfer paid or loaded chunk");
            }
            var run = new Run(player, MeltdownerProgramNodeCatalog.MELTDOWNER,
                    new ServerMeltdownerProgramRuntime(player), ProgramActionTransaction.sequential());
            var inputs = transferInputs(run, target, start, end);
            check(run.migrate(inputs).directive() == ProgramNodeStep.Directive.RETRY, "Zero dimension did not prepare");
            after(22, () -> {
                try {
                    check(run.migrate(inputs).directive() == ProgramNodeStep.Directive.CONTINUE, "Zero dimension did not settle");
                    run.commit();
                    run.transaction.release();
                    var arrived = TeleportEntityLookup.near(home, target.getUUID(), Vec3.atCenterOf(end));
                    check(arrived != null && arrived.position().distanceToSqr(Vec3.atCenterOf(end)) < 1e-8
                            && !TeleportEntityLookup.owns(remote, target.getUUID()) && cp() < before, "Wrong zero dimension result");
                    System.out.println("PRECISION_PASS zero_entity_transfer_cross_dimension " + Math.sqrt(start.distSqr(end)));
                } finally {
                    var arrived = TeleportEntityLookup.near(home, target.getUUID(), Vec3.atCenterOf(end));
                    if (arrived != null) arrived.discard();
                    if (!target.isRemoved()) target.discard();
                }
                verifyZeroBlock(start, end);
            });
        }

        void verifyZeroBlock(BlockPos start, BlockPos end) {
            var player = peer.player();
            var home = player.level();
            var source = remote.getBlockState(start);
            var previous = home.getBlockState(end);
            remote.setBlock(start, Blocks.GOLD_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
            home.setBlock(end, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            var run = new Run(player, MeltdownerProgramNodeCatalog.MELTDOWNER,
                    new ServerMeltdownerProgramRuntime(player), ProgramActionTransaction.sequential());
            var address = (ProgramFactor.Projection) run.address(remote, start).get("value").value();
            var inputs = new ProgramInputView(Map.of(
                    "source_position", List.of(new ProgramValue<>(VECTOR, ProgramVector.addressed(address.address()))),
                    "target_position", List.of(new ProgramValue<>(VECTOR, new ProgramVector(end.getX() + .5,
                            end.getY() + .5, end.getZ() + .5)))));
            var before = cp();
            check(run.migrate(inputs).directive() == ProgramNodeStep.Directive.RETRY, "Zero block did not prepare");
            after(22, () -> {
                try {
                    check(run.migrate(inputs).directive() == ProgramNodeStep.Directive.CONTINUE, "Zero block did not settle");
                    run.commit();
                    run.transaction.release();
                    check(remote.getBlockState(start).isAir() && home.getBlockState(end).is(Blocks.GOLD_BLOCK)
                            && cp() < before, "Wrong zero block result");
                    System.out.println("PRECISION_PASS zero_block_transfer_cross_dimension " + Math.sqrt(start.distSqr(end)));
                } finally {
                    remote.setBlock(start, source, Block.UPDATE_CLIENTS);
                    home.setBlock(end, previous, Block.UPDATE_CLIENTS);
                    owner = null;
                }
            });
        }

        ProgramInputView transferInputs(Run run, Victim target, BlockPos start, BlockPos end) {
            var address = (ProgramFactor.Projection) run.address(remote, start).get("value").value();
            return new ProgramInputView(Map.of(
                    "entity", List.of(run.subject(remote, start, target)),
                    "source_position", List.of(new ProgramValue<>(VECTOR, ProgramVector.addressed(address.address()))),
                    "target_position", List.of(new ProgramValue<>(VECTOR, new ProgramVector(end.getX() + .5,
                            end.getY() + .5, end.getZ() + .5)))));
        }

        void dieDuringScan() {
            crossed = peer.player();
            var request = newAction();
            check(request.load(remote, pos).directive() == ProgramNodeStep.Directive.RETRY, "Expected a pending request");
            crossed.setHealth(0);
            after(2, () -> {
                check(!ticket(pos) && !ProgramSpacePolicy.hasCrossed(peer.player()), "A dead caster acquired a ticket");
                request.transaction.abort();
                peer.close();
                crossed = null;
                helper.succeed();
            });
        }
    }
}
