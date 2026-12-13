package org.academy.internal.server.ability.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramVector;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.common.data.AbilityData;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.accelerator.VectorBlockThrow;
import org.academy.api.server.ability.SkillTuning;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.program.ServerAcceleratorProgramRuntime;
import org.academy.internal.common.ability.shared.linear.LinearSegment;
import org.academy.internal.common.ability.aeromanip.program.ServerAeromanipProgramRuntime;
import org.academy.internal.common.ability.darkmatter.program.ServerDarkmatterProgramRuntime;
import org.academy.internal.common.ability.electromaster.program.ServerElectromasterProgramRuntime;
import org.academy.internal.common.ability.meltdowner.program.ServerMeltdownerProgramRuntime;
import org.academy.internal.common.ability.meltdowner.beam.ProgramBeamRuntime;
import org.academy.internal.common.ability.meltdowner.skills.lv2.MiningBeam;
import org.academy.internal.common.ability.teleport.targeting.TeleportTargeting;
import org.academy.internal.common.ability.teleport.program.ServerTeleportProgramRuntime;
import org.academy.internal.common.ability.teleport.program.TeleportProgramNodeCatalog;
import org.academy.internal.common.world.entity.skill.HighSpeedElectronBeam;
import org.academy.internal.common.world.damagesource.DamageTypes;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** World-level regressions for harvesting, teleport collection and target queries. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class SkillRepairGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("skill_repair_function");

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        for (var scenario : List.of("mining_held", "mining_program", "mining_silk", "electron_program_flow", "teleport_air", "container_full",
                "container_collect", "block_normals", "precision_factor_actions", "precision_remote_teleport",
                "plasma_resistance", "vector_delivery")) {
            var environment = event.registerEnvironment(AcademyCraft.academy("skill_repair/" + scenario),
                    new TestEnvironmentDefinition.AllOf(List.of()));
            event.registerTest(AcademyCraft.academy("skill_repair_" + scenario), new Instance(new TestData<>(
                    environment, Identifier.withDefaultNamespace("empty"), 80, 0, true,
                    Rotation.NONE, false, 1, 1, false, 16), scenario));
        }
    }

    private static void verify(GameTestHelper helper, String scenario) {
        var level = helper.getLevel();
        var profile = new GameProfile(UUID.randomUUID(), "skill-repair");
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        try {
            var system = AbilitySystemServer.getSystem(player);
            var category = AbilityCategories.MELTDOWNER.get();
            system.setPlayerAbilityCategory(player.getUUID(), category);
            system.setPlayerLevel(player.getUUID(), 5);
            for (var skill : category.getSkills()) system.addPlayerSkill(player, skill.getKeyString());
            var mining = Skills.MINING_BEAM.get();
            system.setPlayerSkillProficiency(player.getUUID(), mining, 3000);
            if (scenario.equals("mining_silk")) {
                org.academy.internal.common.ability.proficiency.ProficiencySkillSettings.setMode(player,
                        org.academy.internal.common.ability.proficiency.ProficiencySkillSettings.MINING_BEAM_HARVEST_MODE,
                        MiningBeam.HarvestMode.SILK_TOUCH.ordinal());
                helper.assertTrue(mining.hasProficiencyMilestone(player, 3), "Silk Touch must be unlocked");
            }
            var origin = helper.absoluteVec(new Vec3(2.5, 3.5, 5.5));
            player.snapTo(origin.x, origin.y, origin.z, -90, 0);
            if (scenario.startsWith("container_")) {
                verifyContainer(helper, player, scenario.equals("container_full"));
            } else if (scenario.equals("plasma_resistance")) {
                PlasmaResistanceGameTest.verify(helper, player);
            } else if (scenario.equals("precision_remote_teleport")) {
                verifyRemoteTeleport(helper, player);
            } else if (scenario.equals("precision_factor_actions")) {
                verifyFactorActions(helper, player);
            } else if (scenario.equals("block_normals")) {
                verifyNormals(helper, player);
            } else if (scenario.equals("vector_delivery")) {
                verifyVectorDelivery(helper, player);
            } else if (scenario.equals("electron_program_flow")) {
                verifyElectronInFlow(helper, player, origin);
            } else if (scenario.equals("teleport_air")) {
                var eye = player.getEyePosition();
                var direction = new Vec3(1, 0, 0);
                var expected = eye.add(direction.scale(8));
                var self = TeleportTargeting
                        .findSelfTeleportCenter(player, eye, direction, 8);
                var piercing = TeleportTargeting
                        .findDefaultPiercingTeleportCenter(player, eye, direction, 8);
                helper.assertTrue(self != null && self.distanceTo(expected) < 1.0e-6, "Self teleport must use exact distance in air: " + self);
                helper.assertTrue(piercing != null && piercing.distanceTo(expected) < 1.0e-6, "Piercing teleport must use exact distance in air");
            } else {
                var pos = helper.absolutePos(new BlockPos(4, 3, 5));
                level.setBlockAndUpdate(pos, Blocks.OBSIDIAN.defaultBlockState());
                level.setBlockAndUpdate(pos.east(), Blocks.DIAMOND_ORE.defaultBlockState());
                level.setBlockAndUpdate(pos.east(2), Blocks.BEDROCK.defaultBlockState());
                level.setBlockAndUpdate(pos.east(3), Blocks.STONE.defaultBlockState());
                if (scenario.equals("mining_program")) {
                    var runtime = new ServerMeltdownerProgramRuntime(player);
                    var action = runtime.fireMiningBeam(
                            new ProgramWorldPosition(level.dimension().identifier(), origin.x, origin.y, origin.z),
                            new ProgramDirection(1, 0, 0), null, null, 1.0f);
                    action.validate();
                    action.apply();
                    helper.assertTrue(level.getEntitiesOfClass(HighSpeedElectronBeam.class,
                            player.getBoundingBox().inflate(16)).isEmpty(), "Mining node spawned a world entity");
                    helper.assertTrue(level.getBlockState(pos).is(Blocks.OBSIDIAN), "Mining ignored its charging delay");
                    advanceProgramBeams(helper, 1200);
                } else if (scenario.equals("mining_silk")) {
                    if (!mining.isEnabled(player)) mining.toggle(player);
                    var data = system.getPlayerData(player.getUUID());
                    data.setAcademyMaxCp(100_000);
                    data.getCpData().setMaxCP(100_000);
                    data.getCpData().setAvailableCP(100_000);
                    player.snapTo(origin.x, origin.y - player.getEyeHeight(), origin.z, -90, 0);
                    var constructor = MiningBeam.Context.class.getDeclaredConstructor(ServerPlayer.class);
                    constructor.setAccessible(true);
                    var context = constructor.newInstance(player);
                    AbilitySystemServer.registerContext(context);
                    try {
                        for (int tick = 0; tick < 20; tick++) context.onTick(
                                new net.neoforged.neoforge.event.tick.ServerTickEvent.Pre(() -> true, level.getServer()));
                    } finally {
                        context.unregister();
                    }
                } else {
                    MiningBeam.executeMiningSegment(
                            level, new LinearSegment(origin, origin.add(10, 0, 0)),
                            0.25f, false, player, player);
                }
                helper.assertTrue(level.getBlockState(pos).isAir(), "Obsidian hardness must not block mining");
                helper.assertTrue(level.getBlockState(pos.east()).isAir(), "Ore must be harvested");
                helper.assertTrue(level.getBlockState(pos.east(2)).is(Blocks.BEDROCK), "Bedrock must remain unbreakable");
                helper.assertTrue(level.getBlockState(pos.east(3)).is(Blocks.STONE), "Bedrock must stop the mining beam");
                var drops = level.getEntitiesOfClass(ItemEntity.class,
                        new AABB(pos).inflate(4));
                helper.assertTrue(drops.stream().anyMatch(item -> item.getItem().is(Items.OBSIDIAN)),
                        "Mining must drop obsidian");
                var expectedOre = scenario.equals("mining_silk") ? Items.DIAMOND_ORE : Items.DIAMOND;
                helper.assertTrue(drops.stream().anyMatch(item -> item.getItem().is(expectedOre)),
                        "Mining must drop diamonds");
            }
        } catch (Exception exception) {
            throw new RuntimeException(exception);
        } finally {
            level.getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    private static void verifyElectronInFlow(GameTestHelper helper, ServerPlayer player, Vec3 origin) throws Exception {
        var level = helper.getLevel();
        var cell = BlockPos.containing(origin);
        level.setBlockAndUpdate(cell.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(cell.north(), Blocks.WATER.defaultBlockState());
        level.setBlockAndUpdate(cell, Blocks.WATER.defaultBlockState()
                .setValue(net.minecraft.world.level.block.LiquidBlock.LEVEL, 3));
        helper.assertTrue(level.getFluidState(cell).getFlow(level, cell).lengthSqr() > 0,
                "Fixture needs flowing water at the configured beam origin");
        var target = helper.spawn(EntityTypes.HUSK, 6, 3, 5);
        target.setNoAi(true);
        target.setNoGravity(true);
        var start = new ProgramWorldPosition(level.dimension().identifier(), origin.x, origin.y, origin.z);
        var runtime = new ServerMeltdownerProgramRuntime(player);
        var action = runtime.fireElectronBeam(start, new ProgramDirection(1, 0, 0), null, 1, false, false);
        var health = target.getHealth();
        var cancel = action.apply();
        helper.assertTrue(level.getEntitiesOfClass(HighSpeedElectronBeam.class,
                new AABB(origin, origin).inflate(8)).isEmpty(), "Electron node spawned an entity in flowing water");
        helper.assertTrue(target.getHealth() == health, "Electron beam did damage before charging");
        cancel.close();
        advanceProgramBeams(helper, 1200);
        helper.assertTrue(target.getHealth() == health, "Rolled-back beam still fired");
        action.apply();
        advanceProgramBeams(helper, 1200);
        helper.assertTrue(target.getHealth() < health, "Beam fired from the wrong position in flowing water");
    }

    private static void advanceProgramBeams(GameTestHelper helper, int ticks) {
        var level = helper.getLevel();
        var clock = (ServerLevelData) level.getLevelData();
        var before = clock.getGameTime();
        try {
            clock.setGameTime(before + ticks);
            ProgramBeamRuntime.tick(new ServerTickEvent.Post(() -> true, level.getServer()));
        } finally {
            clock.setGameTime(before);
        }
    }

    private static void verifyFactorActions(GameTestHelper helper, ServerPlayer player) throws Exception {
        var level = helper.getLevel();
        var system = AbilitySystemServer.getSystem(player);
        system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.TELEPORT.get());
        system.setPlayerLevel(player.getUUID(), 5);
        system.setPlayerStatus(player.getUUID(), AbilityData.Status.NORMAL);
        for (var skill : List.of(Skills.QUICK_LOCATION_TELEPORT.get(), Skills.SELF_TELEPORT.get())) {
            system.addPlayerSkill(player, skill.getKeyString());
            if (!skill.isEnabled(player)) system.toggleSkill(player.getUUID(), skill.getKeyString());
        }
        system.setPlayerBaseMaxCP(player.getUUID(), 10_000);
        system.setPlayerAvailableCP(player.getUUID(), 10_000);
        var runtime = new ServerTeleportProgramRuntime(player);
        var feet = player.position();
        var relative = runtime.teleportRelative(player, new ProgramVector(0, 0, 2), 0,
                TeleportProgramNodeCatalog.TargetType.ENTITY);
        relative.validate();
        relative.apply();
        helper.assertTrue(player.position().distanceTo(feet.add(2, 0, 0)) < 0.001,
                "Relative entity teleport missed the cast direction or used eye height");

        var source = BlockPos.containing(player.position()).north(2);
        var relativeDestination = BlockPos.containing(player.position().add(2, 0, 0));
        var absoluteDestination = relativeDestination.north(2);
        level.setBlockAndUpdate(source, Blocks.BRICKS.defaultBlockState());
        runtime.teleportRelative(position(player, source), new ProgramVector(0, 0, 2), 0,
                TeleportProgramNodeCatalog.TargetType.BLOCK).apply();
        helper.assertTrue(level.getBlockState(source).isAir() && level.getBlockState(relativeDestination).is(Blocks.BRICKS),
                "Relative block teleport did not move the source");
        runtime.teleportEntity(position(player, relativeDestination), position(player, absoluteDestination), null, 1,
                TeleportProgramNodeCatalog.TargetType.BLOCK).apply();
        helper.assertTrue(level.getBlockState(relativeDestination).isAir() && level.getBlockState(absoluteDestination).is(Blocks.BRICKS),
                "World block mode did not move the source");

        var hotbar = player.getInventory().getSelectedSlot();
        player.getInventory().setItem(hotbar, new ItemStack(Items.GLASS, 2));
        var placement = TeleportProgramNodeCatalog.BlockItemTeleportMode.PLACE;
        var cow = helper.spawn(EntityTypes.COW, 8, 3, 4);
        cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        cow.setHealth(100);
        cow.setPos(Vec3.atBottomCenterOf(source.above()));
        var skill = Skills.SELF_TELEPORT.get();
        var priceScale = SkillTuning.costMultiplier(level.getServer(), skill);
        var expectedFixed = system.quoteTimedOccupation(player, 10, skill) * priceScale;
        var before = system.getPlayerAvailableCP(player.getUUID());
        runtime.teleportBlockOrItem(position(player, source), 0, placement, false).apply();
        var fixed = before - system.getPlayerAvailableCP(player.getUUID());
        helper.assertTrue(cow.getHealth() == 100 && Math.abs(fixed - expectedFixed) < .002,
                "Disabled placement should charge " + expectedFixed + " CP and deal no damage. Charged: " + fixed);
        cow.setPos(Vec3.atBottomCenterOf(source.east().above()));
        var expectedWithDamage = system.quoteTimedOccupation(player, 10.5f, skill) * priceScale;
        before = system.getPlayerAvailableCP(player.getUUID());
        runtime.teleportBlockOrItem(position(player, source.east()), 0, placement, true).apply();
        var withDamage = before - system.getPlayerAvailableCP(player.getUUID());
        helper.assertTrue(Math.abs(withDamage - expectedWithDamage) < .002 && cow.getHealth() < 100
                        && cow.getLastDamageSource() != null && cow.getLastDamageSource().is(DamageTypes.SPACE_DAMAGE),
                "Enabled placement should charge " + expectedWithDamage + " CP and deal spatial damage. Charged: "
                        + withDamage + ", target health: " + cow.getHealth());
        helper.assertTrue(player.getInventory().getItem(hotbar).isEmpty() && level.getBlockState(source).is(Blocks.GLASS)
                        && level.getBlockState(source.east()).is(Blocks.GLASS), "Hotbar placement did not consume and place both blocks");
        cow.discard();
        runtime.teleportBlockOrItem(position(player, absoluteDestination), 0,
                TeleportProgramNodeCatalog.BlockItemTeleportMode.COLLECT).apply();
        helper.assertTrue(level.getBlockState(absoluteDestination).isAir(), "Collect mode left the target block in the world");

        system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.ACCELERATOR.get());
        system.setPlayerLevel(player.getUUID(), 5);
        system.setPlayerStatus(player.getUUID(), AbilityData.Status.NORMAL);
        var accel = Skills.VECTOR_ACCEL.get();
        system.addPlayerSkill(player, accel.getKeyString());
        if (!accel.isEnabled(player)) system.toggleSkill(player.getUUID(), accel.getKeyString());
        system.setPlayerBaseMaxCP(player.getUUID(), 10_000);
        system.setPlayerAvailableCP(player.getUUID(), 10_000);
        player.setDeltaMovement(Vec3.ZERO);
        var accelerator = new ServerAcceleratorProgramRuntime(player);
        var east = new ProgramDirection(1, 0, 0);
        accelerator.pushVelocity(player, east, 40).apply();
        helper.assertTrue(Math.abs(player.getDeltaMovement().x - 1.2) < 0.001, "Positive push exceeded its speed cap");
        accelerator.pushVelocity(player, east, -35).apply();
        helper.assertTrue(player.getDeltaMovement().distanceTo(new Vec3(0.25, 0, 0)) < 0.001,
                "Opposite pushes did not sum before applying the speed cap");
        accelerator.pushVelocity(player, east, 0).apply();
        helper.assertTrue(player.getDeltaMovement().distanceTo(new Vec3(0.25, 0, 0)) < 0.001, "Zero push changed motion");
    }

    private static void verifyRemoteTeleport(GameTestHelper helper, ServerPlayer player) throws Exception {
        var level = player.level();
        var server = level.getServer();
        var system = AbilitySystemServer.getSystem(player);
        system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.TELEPORT.get());
        system.setPlayerStatus(player.getUUID(), AbilityData.Status.NORMAL);
        for (var skill : List.of(Skills.QUICK_LOCATION_TELEPORT.get(), Skills.SELF_TELEPORT.get())) {
            system.addPlayerSkill(player, skill.getKeyString());
            if (!skill.isEnabled(player)) system.toggleSkill(player.getUUID(), skill.getKeyString());
        }
        system.setPlayerBaseMaxCP(player.getUUID(), 10_000);
        system.setPlayerAvailableCP(player.getUUID(), 10_000);
        var runtime = new ServerTeleportProgramRuntime(player);
        var remote = server.getLevel(net.minecraft.world.level.Level.NETHER);
        helper.assertTrue(remote != null, "The remote dimension is required");
        var origin = player.position();
        var far = new Vec3(origin.x + 384, level.getMaxY() - 8, origin.z);
        var self = runtime.teleportSelf(new ProgramWorldPosition(level.dimension().identifier(), far.x, far.y, far.z), 1);
        self.validate();
        var undoSelf = self.apply();
        helper.assertTrue(player.position().distanceToSqr(far) < .001, "Safe teleport did not reach the distant point");
        undoSelf.close();

        var dimensions = new java.util.ArrayList<String>();
        for (var world : server.getAllLevels()) dimensions.add(world.dimension().identifier().toString());
        dimensions.sort(String::compareTo);
        int offset = dimensions.indexOf(remote.dimension().identifier().toString())
                - dimensions.indexOf(level.dimension().identifier().toString());
        var target = helper.spawn(EntityTypes.COW, 5, 3, 5);
        var id = target.getUUID();
        var targetOrigin = target.position();
        for (int wrap : new int[]{dimensions.size(), -dimensions.size()}) {
            runtime.teleportRelative(target, new ProgramVector(0, 0, 2), wrap,
                    TeleportProgramNodeCatalog.TargetType.ENTITY).validate();
            var distant = runtime.teleportRelative(target, new ProgramVector(0, far.y - player.getY(), 384), wrap,
                    TeleportProgramNodeCatalog.TargetType.ENTITY);
            boolean rejected = false;
            try {
                distant.validate();
            } catch (IllegalArgumentException expected) {
                rejected = true;
            }
            helper.assertTrue(rejected, "Relative dimension offset " + wrap + " bypassed local teleport range");
        }
        var remotePoint = player.position().add(384, remote.getMaxY() - 8 - player.getY(), 0);
        var targetBlock = BlockPos.containing(remotePoint);
        for (var cell : BlockPos.betweenClosed(targetBlock.offset(-2, -2, -2), targetBlock.offset(2, 3, 2))) {
            remote.setBlockAndUpdate(cell, Blocks.AIR.defaultBlockState());
        }
        var relative = runtime.teleportRelative(target, new ProgramVector(0, remotePoint.y - player.getY(), 384),
                offset, TeleportProgramNodeCatalog.TargetType.ENTITY);
        relative.validate();
        var undoRelative = relative.apply();
        var arrived = org.academy.internal.common.ability.teleport.targeting.TeleportEntityLookup.near(remote, id, remotePoint);
        helper.assertTrue(arrived != null && arrived.position().distanceToSqr(remotePoint) < .001,
                "Relative teleport did not deliver the entity to the distant dimension");
        undoRelative.close();
        var restored = org.academy.internal.common.ability.teleport.targeting.TeleportEntityLookup.near(level, id, targetOrigin);
        helper.assertTrue(restored != null, "Cross-dimension compensation lost the entity");
        restored.discard();
    }

    private static ProgramBlockPosition position(ServerPlayer player, BlockPos block) {
        return new ProgramBlockPosition(player.level().dimension().identifier(), block.getX(), block.getY(), block.getZ());
    }

    private static void verifyContainer(GameTestHelper helper, ServerPlayer player, boolean full) throws Exception {
        var level = helper.getLevel();
        var system = AbilitySystemServer.getSystem(player);
        var category = AbilityCategories.TELEPORT.get();
        system.setPlayerAbilityCategory(player.getUUID(), category);
        system.setPlayerLevel(player.getUUID(), 5);
        for (var skill : category.getSkills()) system.addPlayerSkill(player, skill.getKeyString());
        var pos = helper.absolutePos(new BlockPos(5, 3, 5));
        level.setBlockAndUpdate(pos, Blocks.CHEST.defaultBlockState());
        var chest = (ChestBlockEntity) level.getBlockEntity(pos);
        chest.setItem(0, new ItemStack(Items.DIAMOND, 17));
        chest.setChanged();
        var inventory = player.getInventory();
        inventory.clearContent();
        if (full) {
            for (int slot = 0; slot < inventory.getContainerSize(); slot++)
                inventory.setItem(slot, new ItemStack(Items.STONE, 64));
        }
        var runtime = new ServerTeleportProgramRuntime(player);
        var position = new ProgramBlockPosition(
                level.dimension().identifier(), pos.getX(), pos.getY(), pos.getZ());
        var action = runtime.teleportBlockOrItem(position, 0,
                TeleportProgramNodeCatalog.BlockItemTeleportMode.COLLECT);
        if (full) {
            for (int attempt = 0; attempt < 2; attempt++) {
                boolean rejected = false;
                try { action.apply(); } catch (IllegalStateException exception) {
                    if (!exception.getMessage().contains("inventory")) throw exception;
                    rejected = true;
                }
                helper.assertTrue(rejected, "Full inventory must reject collection");
                helper.assertTrue(level.getBlockState(pos).is(Blocks.CHEST), "Failed collection must restore the chest");
                var restored = (ChestBlockEntity) level.getBlockEntity(pos);
                helper.assertTrue(restored.getItem(0).getCount() == 17, "Failed collection must restore exactly 17 diamonds");
                for (int slot = 0; slot < inventory.getContainerSize(); slot++)
                    helper.assertTrue(inventory.getItem(slot).is(Items.STONE)
                            && inventory.getItem(slot).getCount() == 64, "Failed collection must restore inventory");
            }
        } else {
            var undo = action.apply();
            helper.assertTrue(level.getBlockState(pos).isAir(), "Successful collection removes chest");
            int diamonds = 0, chests = 0;
            for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
                var stack = inventory.getItem(slot);
                if (stack.is(Items.DIAMOND)) diamonds += stack.getCount();
                if (stack.is(Items.CHEST)) chests += stack.getCount();
            }
            helper.assertTrue(diamonds == 17 && chests == 1, "Successful collection must include chest contents exactly once");
            undo.close();
            helper.assertTrue(inventory.isEmpty(), "Undo must restore empty inventory");
            var restored = (ChestBlockEntity) level.getBlockEntity(pos);
            helper.assertTrue(restored != null && restored.getItem(0).getCount() == 17, "Undo must restore chest contents");
        }
        helper.assertTrue(level.getEntitiesOfClass(ItemEntity.class,
                new AABB(pos).inflate(2)).isEmpty(), "Container contents must never leak onto the ground");
    }

    private static void verifyVectorDelivery(GameTestHelper helper, ServerPlayer player) {
        var level = player.level();
        var skill = Skills.KINETIC_ENERGY_APPLIED.get();
        org.academy.internal.common.world.damagesource.DestroyBlocksSetting.setDestroyBlocksEnabled(player, true);
        org.academy.internal.common.world.damagesource.DestroyBlocksSetting.setSkillDestroyBlocksEnabled(player, skill, true);
        // GameTest may choose coordinates well outside the native solver's precision range.
        var source = new BlockPos(128, 128, 128);
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) level.getChunk(8 + x, 8 + z);
        var eye = Vec3.atCenterOf(source);
        player.snapTo(eye.x, eye.y - player.getEyeHeight(), eye.z, -90, 0);
        var wall = source.east(3);
        var target = source.east(7);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.GOLD_BLOCK, 4));
        level.setBlockAndUpdate(wall, Blocks.OBSIDIAN.defaultBlockState());
        level.setBlockAndUpdate(wall.east(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(target, Blocks.STONE.defaultBlockState());
        var occupant = helper.spawn(EntityTypes.PIG, helper.relativePos(target));
        var position = Vec3.atCenterOf(target);
        occupant.snapTo(position.x, position.y - .5, position.z, 0, 0);
        var hp = occupant.getHealth();
        deliver(helper, player, position, false, false, false);
        helper.assertTrue(level.getBlockState(target).is(Blocks.GOLD_BLOCK) && occupant.getHealth() == hp,
                "Coordinate delivery must replace the occupied block without attack damage when disabled");
        helper.assertTrue(level.getBlockState(wall).is(Blocks.OBSIDIAN), "Coordinate delivery modified its path");
        level.setBlockAndUpdate(target, Blocks.AIR.defaultBlockState());
        deliver(helper, player, position, true, false, false);
        helper.assertTrue(level.getBlockState(wall.west()).is(Blocks.GOLD_BLOCK) && level.getBlockState(wall).is(Blocks.OBSIDIAN),
                "Directional delivery must land immediately before the obstruction");
        level.setBlockAndUpdate(wall.west(), Blocks.AIR.defaultBlockState());
        deliver(helper, player, position, true, true, true);
        helper.assertTrue(level.getBlockState(wall).isAir() && level.getBlockState(wall.east()).isAir()
                && level.getBlockState(target).is(Blocks.GOLD_BLOCK), "Physical sweep failed to penetrate both blocks");
        helper.assertTrue(occupant.getHealth() < hp, "Enabled VEC damage missed the landing entity");
        helper.assertTrue(player.getMainHandItem().getCount() == 1, "Three deliveries must consume exactly three blocks");
        try (var ignored = VectorBlockThrow.launch(player, position, true, false, false)) {
            helper.assertTrue(player.getMainHandItem().isEmpty(), "Flight must reserve one block");
        }
        helper.assertTrue(player.getInventory().countItem(Items.GOLD_BLOCK) == 1, "Cancellation must refund exactly once");
    }

    private static void deliver(GameTestHelper helper, ServerPlayer player, Vec3 aim, boolean directional,
                                boolean damage, boolean destroy) {
        try (var flight = VectorBlockThrow.launch(player, aim, directional, damage, destroy)) {
            var state = flight.tick();
            helper.assertTrue(state == VectorBlockThrow.State.FLYING,
                    "A distant delivery must remain airborne");
            var eye = player.getEyePosition();
            helper.assertTrue(org.academy.api.common.structure.StructureQueries.raycast(player.level(), eye, eye.add(3, 0, 0),
                    net.minecraft.world.level.ClipContext.Block.COLLIDER).isPresent(), "Missing physical block in flight");
            for (int i = 1; i < 24 && state == VectorBlockThrow.State.FLYING; i++) {
                state = flight.tick();
            }
            helper.assertTrue(state == VectorBlockThrow.State.PLACED,
                    "Vector delivery failed: directional=" + directional + " destroy=" + destroy);
        }
    }

    private static void verifyNormals(GameTestHelper helper, ServerPlayer player) {
        var pos = helper.absolutePos(new BlockPos(5, 5, 5));
        var level = helper.getLevel();
        level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        var runtimes = List.<ProgramTargetResolver>of(
                new ServerAcceleratorProgramRuntime(player),
                new ServerAeromanipProgramRuntime(player),
                new ServerDarkmatterProgramRuntime(player),
                new ServerElectromasterProgramRuntime(player),
                new ServerMeltdownerProgramRuntime(player),
                new ServerTeleportProgramRuntime(player));
        for (var runtime : runtimes) {
            for (var face : Direction.values()) {
                var center = Vec3.atCenterOf(pos).add(face.getStepX() * 2, face.getStepY() * 2, face.getStepZ() * 2);
                var normal = runtime.raycastBlockNormal(
                        new ProgramWorldPosition(
                                level.dimension().identifier(), center.x, center.y, center.z),
                        new ProgramDirection(-face.getStepX(), -face.getStepY(), -face.getStepZ()), 4);
                helper.assertTrue(normal.equals(Optional.of(new ProgramDirection(
                        face.getStepX(), face.getStepY(), face.getStepZ()))), runtime.getClass().getSimpleName() + " normal " + face);
                var farther = runtime.raycastBlockNormal(new ProgramWorldPosition(level.dimension().identifier(),
                                center.x, center.y, center.z), new ProgramDirection(-face.getStepX() * 7,
                                -face.getStepY() * 7, -face.getStepZ() * 7), 12);
                helper.assertTrue(normal.equals(farther) && ProgramVector.of(farther.orElseThrow()).length() == 1,
                        "Normal length must be independent of ray range");
            }
            player.snapTo(pos.getX() - 2.0, pos.getY() + 0.5 - player.getEyeHeight(), pos.getZ() + 0.5, -90, 0);
            player.setYHeadRot(-90);
            var normal = runtime.blockNormalFromView(player, 4);
            helper.assertTrue(normal.equals(Optional.of(new ProgramDirection(-1, 0, 0))),
                    runtime.getClass().getSimpleName() + " view normal " + normal + " eye " + player.getEyePosition() + " look " + player.getViewVector(1.0f));
        }
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                TestData.CODEC.forGetter(Instance::info),
                Codec.STRING.fieldOf("scenario").forGetter(value -> value.scenario)
        ).apply(instance, Instance::new));
        private final String scenario;

        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info, String scenario) {
            super(info);
            this.scenario = scenario;
        }

        @Override
        public void run(GameTestHelper helper) {
            verify(helper, scenario);
        }

        @Override
        public MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        protected MutableComponent typeDescription() {
            return Component.literal("Skill repair regression");
        }
    }
}
