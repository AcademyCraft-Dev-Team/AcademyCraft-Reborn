package org.academy.internal.server.ability.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.ReferenceCountUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.Connection;
import net.minecraft.network.VarInt;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.Container;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.data.AbilityData;
import org.academy.api.common.gametest.GameTestData;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.api.common.structure.upgrade.StructureCutDamage;
import org.academy.api.common.structure.upgrade.StructureDamage;
import org.academy.api.common.structure.upgrade.StructureDamages;
import org.academy.api.common.structure.upgrade.StructureOperation;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.electromaster.skills.lv3.magneticweapon.MagneticWeapon;
import org.academy.internal.common.ability.electromaster.skills.lv3.magneticweapon.MagneticWeaponAttackContext;
import org.academy.internal.common.ability.meltdowner.beam.MeltdownerBeamActions;
import org.academy.internal.common.ability.meltdowner.beam.ProgramBeamRuntime;
import org.academy.internal.common.ability.meltdowner.program.ServerMeltdownerProgramRuntime;
import org.academy.internal.common.ability.meltdowner.skills.lv1.SingleHighSpeedElectronBeam;
import org.academy.internal.common.ability.meltdowner.skills.lv5.AutoCruiseBeamCannon;
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferData.State;
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferPackets.Action;
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferPackets.Command;
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferPackets.Request;
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferPackets.Response;
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferServer;
import org.academy.internal.common.ability.program.CommonProgramExecutors;
import org.academy.internal.common.ability.program.ServerProgramTargetResolver;
import org.academy.internal.common.ability.shared.linear.LinearSegment;
import org.academy.internal.common.ability.teleport.program.ServerTeleportProgramRuntime;
import org.academy.internal.common.ability.teleport.program.TeleportProgramNodeCatalog;
import org.academy.internal.common.ability.teleport.targeting.TeleportSync;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.erosion.BeamErosion;
import org.academy.internal.common.erosion.ErodedBlocks;
import org.academy.internal.common.erosion.ErosionFragment;
import org.academy.internal.common.erosion.LivingErosion;
import org.academy.internal.common.erosion.ZombieErosion;
import org.academy.internal.common.network.SkillVfxPacket;
import org.academy.internal.common.network.SkillVfxState;
import org.academy.internal.common.world.damagesource.CtaFriendlyFireWhitelist;
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting;
import org.academy.internal.common.world.damagesource.ReflectedSkillDamageSource;
import org.academy.internal.common.world.item.Items;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.academy.internal.server.ability.HostileTargets;
import org.joml.Quaternionf;
import org.misaka.api.common.network.NetworkSystem;
import org.misaka.api.common.network.packet.S2CPacket;
import org.misaka.api.server.network.ServerReceiveContext;

import java.util.*;
import java.util.function.Consumer;

@EventBusSubscriber
public final class HostileTargetGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("hostile_target_test_function");

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        for (var scenario : List.of(
                "routes", "selectors", "precision", "end_precision", "terrain", "automatic", "expiry", "protection",
                "erosion_fragments", "erosion_pulse", "erosion_cruise", "erosion_aim", "erosion_rejected", "erosion_removed",
                "cta_friendly_fire", "cleanup", "cruise", "zero_dimension", "beam_reload", "beam_burst",
                "cut_manual_open", "cut_manual_reflection", "cut_manual_deviation",
                "cut_program_open", "cut_program_reflection", "cut_program_deviation", "cuts_burst", "cuts_staggered"
        )) {
            var environment = event.registerEnvironment(AcademyCraft.academy("hostile_target/" + scenario),
                    new TestEnvironmentDefinition.AllOf(List.of()));
            event.registerTest(AcademyCraft.academy("hostile_target_" + scenario), new Instance(GameTestData.of(
                    environment, Identifier.withDefaultNamespace("empty"), scenario.equals("beam_reload") ? 1200 : 360, 0, true,
                    Rotation.NONE, false, 1, 1, false, 16), scenario));
        }
    }

    public static ServerPlayer player(GameTestHelper helper, int x) {
        return player(helper, x, new GameProfile(UUID.randomUUID(), "hostile-" + UUID.randomUUID().toString().substring(0, 8)));
    }

    private static ServerPlayer player(GameTestHelper helper, int x, GameProfile profile) {
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(),
                profile, cookie.clientInformation());
        var server = helper.getLevel().getServer();
        server.getPlayerList().loadPlayerData(player.nameAndId()).ifPresent(tag ->
                player.load(TagValueInput.create(
                        ProblemReporter.DISCARDING, server.registryAccess(), tag)));
        var connection = new Connection(PacketFlow.SERVERBOUND) {
            @Override
            public boolean isMemoryConnection() {
                return true;
            }
        };
        GameTestData.connect(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.connection.markClientLoaded();
        player.setGameMode(GameType.SURVIVAL);
        player.setData(AttachmentTypes.PVP_ENABLED.get(), true);
        var position = helper.absoluteVec(new Vec3(x, 3, 5));
        player.snapTo(position.x, position.y, position.z, 0, 0);
        player.setNoGravity(true);
        return player;
    }

    public static void check(GameTestHelper helper, boolean condition, String message) {
        helper.assertTrue(condition, Component.literal(message));
    }

    private static LivingEntity pig(GameTestHelper helper) {
        var target = helper.spawn(EntityTypes.PIG, 5, 3, 5);
        target.setNoAi(true);
        target.setNoGravity(true);
        return target;
    }

    private static void routes(GameTestHelper helper, ServerPlayer attacker, ServerPlayer other) {
        var melee = pig(helper);
        attacker.attack(melee);
        check(helper, HostileTargets.isMarked(attacker, melee), "Melee must mark a neutral entity");
        check(helper, !HostileTargets.isMarked(other, melee), "Marks belong only to the attacking player");
        var arrow = helper.spawn(EntityTypes.ARROW, 5, 4, 5);
        var ranged = pig(helper);
        ranged.hurtServer(helper.getLevel(), attacker.damageSources().arrow(arrow, attacker), 0.5f);
        check(helper, HostileTargets.isMarked(attacker, ranged), "Owned projectiles must mark on hit");
        var skillTarget = pig(helper);
        skillTarget.hurtServer(helper.getLevel(), SkillDamageSource.of(attacker, Skills.ARC_GENERATE.get()), 0.5f);
        check(helper, HostileTargets.isMarked(attacker, skillTarget), "Direct category damage must mark on hit");
        var sweepTarget = pig(helper);
        sweepTarget.hurtServer(helper.getLevel(), SkillDamageSource.of(attacker, Skills.IRON_SAND_ARSENAL.get()), 0.5f);
        check(helper, HostileTargets.isMarked(attacker, sweepTarget), "Manual attacks of mixed-mode skills must mark");
        var zero = pig(helper);
        zero.hurtServer(helper.getLevel(), SkillDamageSource.of(attacker, Skills.ARC_GENERATE.get()), 0);
        check(helper, !HostileTargets.isMarked(attacker, zero), "Zero-damage skill calls must not mark");
        other.hurtServer(helper.getLevel(), SkillDamageSource.of(attacker, Skills.ARC_GENERATE.get()), 0.5f);
        check(helper, HostileTargets.isMarked(attacker, other), "Skill hits must mark another player");
        check(helper, !HostileTargets.isMarked(other, attacker), "A mark must not be shared in reverse");
    }

    private static boolean selector(Class<?> targetClass, String method, LivingEntity candidate, ServerPlayer owner) {
        try {
            var common = targetClass == CommonProgramExecutors.class;
            var signature = common ? new Class<?>[]{LivingEntity.class, LivingEntity.class, Object.class}
                    : new Class<?>[]{ServerPlayer.class, LivingEntity.class};
            var selector = targetClass.getDeclaredMethod(method, signature);
            selector.setAccessible(true);
            return (boolean) (common ? selector.invoke(null, candidate, owner, null)
                    : selector.invoke(null, owner, candidate));
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    private static void selectors(GameTestHelper helper, ServerPlayer owner, ServerPlayer target) {
        var cannon = AutoCruiseBeamCannon.Events.class;
        var magnetic = MagneticWeapon.Server.Context.class;
        check(helper, !selector(cannon, "isDetectable", target, owner), "Unmarked players must not be cruise targets");
        check(helper, !selector(magnetic, "isEnemy", target, owner), "Unmarked players must not be magnetic targets");
        check(helper, !selector(CommonProgramExecutors.class, "isHostileTo", target, owner),
                "Players start outside the common hostile filter");
        for (var candidate : List.of(target, pig(helper))) {
            check(helper, HostileTargets.mark(owner, candidate), "Explicit hostile action must admit neutral targets");
            check(helper, selector(cannon, "isDetectable", candidate, owner), "Cruise cannon must read the mark");
            check(helper, selector(magnetic, "isEnemy", candidate, owner), "Magnetic weapon must read the mark");
            check(helper, selector(CommonProgramExecutors.class, "isHostileTo", candidate, owner),
                    "Common programs must read the mark in reference-to-candidate direction");
        }
    }

    private static void terrain(GameTestHelper helper, ServerPlayer owner) {
        var level = owner.level();
        var pos = owner.blockPosition().east(3).south(2);
        var leaves = pos.east();
        level.setBlockAndUpdate(pos, Blocks.CHEST.defaultBlockState());
        level.setBlockAndUpdate(leaves, Blocks.OAK_LEAVES.defaultBlockState());
        var inventory = (Container) Objects.requireNonNull(level.getBlockEntity(pos));
        inventory.setItem(0, new ItemStack(Items.NEEDLE.get(), 3));
        var pulse = new MeltdownerBeamActions.Pulse(Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get(),
                1, 0, 1, 1, false, false, true, false, 0, null);
        owner.setData(AttachmentTypes.DESTROY_BLOCKS_ENABLED.get(), false);
        var path = new LinearSegment(Vec3.atCenterOf(pos.west(2)), Vec3.atCenterOf(leaves.east(2)));
        MeltdownerBeamActions.firePulse(level, owner, path, pulse);
        check(helper, level.getBlockEntity(pos) == inventory && inventory.getItem(0).getCount() == 3
                && level.getBlockState(leaves).is(Blocks.OAK_LEAVES), "Stale destruction permission damaged terrain");

        owner.setData(AttachmentTypes.DESTROY_BLOCKS_ENABLED.get(), true);
        var actor = new StructureDamage.ActiveActor(new StructureOperation.ActorContext(level, owner));
        for (int i = 0; i < 8; i++) {
            var cell = pos.above(i + 1);
            level.setBlockAndUpdate(cell, Blocks.DIRT.defaultBlockState());
            var request = new StructureCutDamage.Request(Vec3.atCenterOf(cell.west(4)), Vec3.atCenterOf(cell.east(8)),
                    new Vec3(0, 0, 1), 4, .1, (state, view, at) -> state.is(Blocks.DIRT),
                    StructureDamage.DropPolicy.NO_DROPS, false);
            var result = StructureDamages.service().cut(actor, request);
            check(helper, level.isEmptyBlock(cell), "Cut " + (i + 1) + " failed: " + result.detail());
        }

        var target = helper.spawn(EntityTypes.SKELETON, 5, 3, 5);
        target.setItemSlot(EquipmentSlot.CHEST,
                new ItemStack(net.minecraft.world.item.Items.DIAMOND_CHESTPLATE));
        target.setData(AttachmentTypes.LIVING_EROSION, MaterialGrid.box(0, 0, 0, 16, 4, 16));
        var aim = LivingErosion.aimPoint(target);
        check(helper, LivingErosion.contacts(target, aim.add(-1, 0, 0), aim.add(1, 0, 0), .125f),
                "Cruise beam did not intersect the remaining material");
    }

    private static void enableMeltdowner(ServerPlayer owner, Skill... skills) {
        var system = AbilitySystemServer.getSystem(owner);
        var id = owner.getUUID();
        system.setPlayerAbilityCategory(id, AbilityCategories.MELTDOWNER.get());
        system.setPlayerLevel(id, 5);
        system.setPlayerStatus(id, AbilityData.Status.NORMAL);
        system.setPlayerBaseMaxCP(id, 10_000);
        system.setPlayerAvailableCP(id, 10_000);
        for (var skill : skills) {
            system.addPlayerSkill(owner, skill.getKeyString());
            if (!skill.isEnabled(owner)) system.toggleSkill(id, skill.getKeyString());
        }
    }

    private static void beamBurst(GameTestHelper helper, ServerPlayer first, ServerPlayer second, Runnable finish) {
        var level = first.level();
        var expected = new LinkedHashMap<BlockPos, Integer>();
        for (var owner : List.of(first, second)) {
            enableMeltdowner(owner, Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get());
            DestroyBlocksSetting.setDestroyBlocksEnabled(owner, true);
            var runtime = new ServerMeltdownerProgramRuntime(owner);
            for (int i = 0; i < 16; i++) {
                var base = owner.blockPosition().offset(i % 4, 4, i / 4);
                var start = Vec3.atCenterOf(base);
                var origin = new ProgramWorldPosition(level.dimension().identifier(), start.x, start.y, start.z);
                var block = base.above(3);
                level.setBlockAndUpdate(block, Blocks.DIRT.defaultBlockState());
                var edit = BeamErosion.plan(level, block, level.getBlockState(block), start, start.add(0, 50, 0), .125);
                if (edit == null) throw new IllegalStateException("Missing erosion control");
                expected.put(block, edit.next().solid().count());
                try {
                    var action = runtime.fireElectronBeam(origin, new ProgramDirection(0, 1, 0), null, 1, true, false);
                    action.validate();
                    action.apply();
                } catch (Exception failure) {
                    throw new IllegalStateException("Beam " + i + " failed: " + failure, failure);
                }
            }
        }
        Runnable verify = () -> {
            for (var entry : expected.entrySet()) {
                var cell = ErodedBlocks.at(level, entry.getKey());
                check(helper, cell != null && cell.solid().count() == entry.getValue(),
                        "Missed or duplicate beam at " + entry.getKey() + ": expected " + entry.getValue()
                                + " remaining, got " + (cell == null ? "none" : cell.solid().count()));
            }
        };
        helper.startSequence().thenWaitUntil(verify).thenExecuteAfter(20, verify).thenExecute(finish).thenSucceed();
    }

    private static void beamReload(GameTestHelper helper, ServerPlayer owner, Runnable finish) {
        var level = owner.level();
        var chunk = new ChunkPos(2123, 2123);
        var base = chunk.getBlockAt(6, 90, 3);
        Runnable loadTerrain = () -> GameTestData.forceTickingChunk(level, chunk);
        Runnable unloadTerrain = () -> level.setChunkForced(chunk.x(), chunk.z(), false);
        var skills = new Skill[]{Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get(), Skills.PARTICLE_WAVE_CANNON.get(),
                Skills.SCATTER_BOMB.get(), Skills.MINING_BEAM.get()};
        enableMeltdowner(owner, skills);
        var profile = owner.getGameProfile();
        Runnable ready = () -> check(helper, level.isPositionEntityTicking(base)
                && level.areEntitiesLoaded(chunk.pack()), "Waiting for protected terrain: "
                + level.isPositionEntityTicking(base) + "/" + level.areEntitiesLoaded(chunk.pack())
                + ", reloading=" + owner.isRemoved());
        Runnable verify = () -> {
            for (int i = 0; i < skills.length; i++) {
                var pos = base.south(3 * i);
                var leaves = pos.east(2);
                check(helper, level.getBlockEntity(pos) instanceof Container inventory
                                && inventory.getItem(0).is(Items.NEEDLE.get()) && inventory.getItem(0).getCount() == 3
                                && ErodedBlocks.at(level, pos) == null,
                        "Protected chest changed: " + skills[i].getKey());
                check(helper, level.getBlockState(leaves).is(Blocks.OAK_LEAVES)
                                && level.getBlockState(leaves).getValue(LeavesBlock.DISTANCE) == 1
                                && ErodedBlocks.at(level, leaves) == null,
                        "Supported leaves changed: " + skills[i].getKey());
            }
            check(helper, level.getEntitiesOfClass(ItemEntity.class, new AABB(base).inflate(12)).isEmpty(),
                    "Protected beam generated drops");
        };
        loadTerrain.run();
        helper.startSequence().thenWaitUntil(ready).thenExecute(() -> {
                    DestroyBlocksSetting.setDestroyBlocksEnabled(owner, true);
                    for (int i = 0; i < skills.length; i++) {
                        var pos = base.south(3 * i);
                        var leaves = pos.east(2);
                        level.setBlockAndUpdate(pos, Blocks.CHEST.defaultBlockState());
                        var inventory = (Container) Objects.requireNonNull(level.getBlockEntity(pos));
                        inventory.setItem(0, new ItemStack(Items.NEEDLE.get(), 3));
                        level.setBlockAndUpdate(leaves.below(), Blocks.OAK_LOG.defaultBlockState());
                        level.setBlockAndUpdate(leaves, Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.DISTANCE, 1));
                        var skill = skills[i];
                        check(helper, skill.isEnabled(owner) && DestroyBlocksSetting.canDestroyBlocks(owner, skill),
                                "Beam initially unavailable: " + skill.getKey());
                        var pulse = new MeltdownerBeamActions.Pulse(skill, 1, 0, 1, 1, false, false, true, false, 0, null);
                        var path = new LinearSegment(Vec3.atCenterOf(pos.west(2)), Vec3.atCenterOf(leaves.east(2)));
                        ProgramBeamRuntime.schedule(level, owner, path, pulse, 1, 2);
                    }
                    DestroyBlocksSetting.setDestroyBlocksEnabled(owner, false);
                    DestroyBlocksSetting.setSkillDestroyBlocksEnabled(owner, Skills.MINING_BEAM.get(), false);
                }).thenExecuteAfter(12, verify).thenExecute(() -> {
                    finish.run();
                    level.setChunkForced(chunk.x(), chunk.z(), false);
                }).thenWaitUntil(() -> check(helper, level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) == null,
                        "Protected terrain did not unload")).thenExecuteAfter(40, loadTerrain)
                .thenWaitUntil(ready).thenExecuteAfter(30, () -> {
                    var rejoined = player(helper, 2, profile);
                    try {
                        check(helper, !DestroyBlocksSetting.isDestroyBlocksEnabled(rejoined)
                                        && !DestroyBlocksSetting.isSkillDestroyBlocksEnabled(rejoined, Skills.MINING_BEAM.get()),
                                "Beam permissions reset after rejoining");
                        verify.run();
                    } finally {
                        level.getServer().getPlayerList().remove(rejoined);
                        unloadTerrain.run();
                    }
                }).thenSucceed();
    }

    private static State request(ServerPlayer player, Command command) {
        var packet = new Request(command);
        ZeroDimensionTransferServer.handle(packet, new ServerReceiveContext(player.connection));
        var replies = new ArrayList<State>();
        readReplies(player, buffer -> {
            if (NetworkSystem.getPacketTypeById(VarInt.read(buffer)).packetClass() == Response.class) {
                replies.add(Response.CODEC.decode(buffer).state);
            }
        });
        if (replies.size() != 1)
            throw new IllegalStateException("Expected one transfer response, got " + replies.size());
        return replies.getFirst();
    }

    private static void readReplies(ServerPlayer player, Consumer<ByteBuf> reader) {
        var connection = player.connection.getConnection();
        var channel = (EmbeddedChannel) connection.channel();
        connection.flushChannel();
        channel.runPendingTasks();
        for (Object message; (message = channel.readOutbound()) != null; ) {
            try {
                if (!(message instanceof S2CPacket wrapper)) continue;
                var buffer = Unpooled.buffer();
                try {
                    wrapper.write(buffer);
                    reader.accept(buffer);
                } finally {
                    buffer.release();
                }
            } finally {
                ReferenceCountUtil.release(message);
            }
        }
    }

    private static void zeroDimension(GameTestHelper helper, ServerPlayer owner, ServerPlayer guest) {
        var open = Command.action(Action.OPEN);
        enableTeleport(guest);
        var denied = request(guest, open);
        check(helper, !denied.enabled() && !denied.open() && denied.message().equals("skill_unavailable"),
                "Teleport user could open zero dimension");
        enableMeltdowner(owner, Skills.ZERO_DIMENSION_POINT.get());
        var allowed = request(owner, open);
        check(helper, allowed.enabled() && allowed.open(), "Zero dimension user could not open the screen");
        var consent = new Command(Action.CONSENT, null, owner.getGameProfile().name(), -1, null, null);
        var granted = request(guest, consent);
        check(helper, !granted.open() && granted.message().equals("consent_updated")
                && ZeroDimensionTransferServer.cooperative(owner, guest), "Guest could not grant consent independently");
        request(guest, consent);
        check(helper, !ZeroDimensionTransferServer.cooperative(owner, guest), "Consent was not revoked");
        enableTeleport(owner);
        var switched = request(owner, open);
        check(helper, !switched.enabled() && !switched.open() && switched.message().equals("skill_unavailable"),
                "Category switch left zero dimension available");
        var prepare = request(owner, Command.action(Action.PREPARE));
        check(helper, prepare.session() == null && prepare.message().equals("skill_unavailable"),
                "Category switch allowed a transfer");
    }

    private static LivingEntity cruiseTarget(GameTestHelper helper, int z, boolean armored) {
        var target = helper.spawn(EntityTypes.SKELETON, 8, 3, z);
        target.setNoAi(true);
        target.setNoGravity(true);
        target.setPersistenceRequired();
        Objects.requireNonNull(target.getAttribute(Attributes.MAX_HEALTH)).setBaseValue(100);
        target.setHealth(100);
        if (armored) {
            target.setItemSlot(EquipmentSlot.CHEST, new ItemStack(net.minecraft.world.item.Items.DIAMOND_CHESTPLATE));
        }
        target.setData(AttachmentTypes.LIVING_EROSION, MaterialGrid.box(0, 0, 0, 16, 4, 16));
        helper.getLevel().setBlockAndUpdate(target.blockPosition().above(3), Blocks.STONE.defaultBlockState());
        return target;
    }

    private static ErosionFragment fragment(GameTestHelper helper, Vec3 origin) {
        var level = helper.getLevel();
        var piece = new ErosionFragment.Piece(Vec3.ZERO, new Vec3(1, 1, 1), new Quaternionf(),
                Blocks.AIR.defaultBlockState(), 0, MaterialGrid.FULL);
        check(helper, ErosionFragment.spawn(level, origin, List.of(piece), Vec3.ZERO, 0), "Fragment spawn failed");
        return level.getEntitiesOfClass(ErosionFragment.class, new AABB(origin, origin.add(1, 1, 1))).getFirst();
    }

    private static void erosionFragments(GameTestHelper helper, Runnable finish) {
        var level = helper.getLevel();
        var origin = helper.absoluteVec(new Vec3(5, 3, 7));
        var fragment = fragment(helper, origin);
        check(helper, !fragment.isPickable() && !fragment.isAttackable() && !fragment.canBeCollidedWith(null),
                "Visual fragment interferes with targeting or collision");
        check(helper, !fragment.shouldBeSaved() && !fragment.getType().canSerialize(), "Fragment can persist");
        var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        fragment.saveWithoutId(output);
        fragment.tickCount = ErosionFragment.LIFETIME_TICKS - 1;
        fragment.setOnGround(true);
        fragment.tick();
        check(helper, fragment.isAlive(), "Fragment removed before expiry");
        fragment.tickCount++;
        fragment.tick();
        check(helper, fragment.isRemoved(), "Grounded fragment outlived expiry");

        var legacy = new ErosionFragment(fragment.getType(), level);
        legacy.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), output.buildResult()));
        check(helper, !legacy.pieces().isEmpty() && level.addFreshEntity(legacy), "Old fragment did not load");
        check(helper, legacy.isRemoved() && level.getEntity(legacy.getUUID()) == null, "Old fragment survived reload");
        var killed = fragment(helper, origin);
        killed.kill(level);
        check(helper, killed.isRemoved() && level.getEntity(killed.getUUID()) == null, "Kill left a fragment");
        for (int i = 0; i < 70; i++) fragment(helper, origin);
        var nearby = level.getEntitiesOfClass(ErosionFragment.class, new AABB(origin, origin.add(1, 1, 1)));
        check(helper, nearby.size() == 64, "Fragment limit failed: " + nearby.size());
        nearby.forEach(Entity::discard);

        level.setBlockAndUpdate(BlockPos.containing(origin).below(), Blocks.STONE.defaultBlockState());
        var timed = fragment(helper, origin);
        timed.tick();
        helper.runAfterDelay(20, () -> {
            check(helper, timed.isAlive() && timed.onGround(), "Fragment did not settle");
            check(helper, level.getEntity(killed.getUUID()) == null && level.getEntity(legacy.getUUID()) == null,
                    "Removed fragment returned");
        });
        helper.runAfterDelay(ErosionFragment.LIFETIME_TICKS + 2, () -> {
            check(helper, timed.isRemoved() && level.getEntitiesOfClass(ErosionFragment.class, new AABB(origin, origin).inflate(8)).isEmpty(),
                    "Fragment survived natural expiry or reappeared");
            finish.run();
            helper.succeed();
        });
    }

    private static LivingEntity mountedTarget(GameTestHelper helper) {
        var horse = helper.spawn(EntityTypes.SKELETON_HORSE, 6, 3, 7);
        horse.setNoAi(true);
        horse.setNoGravity(true);
        horse.setPersistenceRequired();
        var rider = cruiseTarget(helper, 7, true);
        rider.setHealth(90);
        rider.setData(AttachmentTypes.LIVING_EROSION, MaterialGrid.EMPTY);
        check(helper, rider.startRiding(horse, true, false), "Skeleton failed to mount");
        horse.positionRider(rider);
        helper.getLevel().setBlockAndUpdate(horse.blockPosition().above(5), Blocks.STONE.defaultBlockState());
        return rider;
    }

    private static void erosionPulse(GameTestHelper helper, ServerPlayer owner) {
        var level = helper.getLevel();
        var skill = Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get();
        enableMeltdowner(owner, skill);
        var rider = mountedTarget(helper);
        var horse = (LivingEntity) Objects.requireNonNull(rider.getVehicle());
        var health = horse.getHealth();
        var center = rider.position().add(0, 0.05, 0);
        check(helper, horse.getBoundingBox().inflate(.125).contains(center), "Beam must overlap both hitboxes");
        var path = new LinearSegment(center.add(-4, 0, 0), center.add(3, 0, 0));
        var debris = fragment(helper, center.add(-2, -.5, -.5));
        var pulse = new MeltdownerBeamActions.Pulse(skill, 4, 0, 1, 1, false, false, false, false, 0, null);
        check(helper, !LivingErosion.contacts(rider, path.start(), path.end(), .125f),
                "Empty rider grid registered a material contact");
        MeltdownerBeamActions.firePulse(level, owner, path, pulse);
        check(helper, rider.getHealth() < 90 && horse.getHealth() == health, "Fragment, erosion or mount stole rider hit");
        var after = rider.getHealth();
        rider.setInvulnerableTime(0);
        rider.setData(AttachmentTypes.LIVING_EROSION, MaterialGrid.box(0, 0, 0, 16, 2, 16));
        center = rider.getBoundingBox().getCenter();
        MeltdownerBeamActions.firePulse(level, owner, new LinearSegment(center.add(-4, 0, 0), center.add(3, 0, 0)), pulse);
        check(helper, rider.getHealth() == after, "Narrow beam damaged a rider through missing material");
        MeltdownerBeamActions.damageAlong(level, owner, Skills.PARTICLE_WAVE_CANNON.get(),
                center.add(-4, 0, 0), center.add(3, 0, 0), .125f, 4, 0, 1, 1, false);
        check(helper, rider.getHealth() < after, "Carved material blocked cannon damage");
        check(helper, rider.getData(AttachmentTypes.LIVING_EROSION).count() == 16 * 2 * 16,
                "Cannon melted material outside its core");
        rider.setPermanentlyInvulnerable(true);
        MeltdownerBeamActions.firePulse(level, owner, path, pulse);
        check(helper, horse.getHealth() < health, "Rejected damage consumed first hit");
        horse.setInvulnerableTime(0);
        health = horse.getHealth();
        center = horse.position().add(0, .4, 0);
        MeltdownerBeamActions.firePulse(level, owner, new LinearSegment(center.add(-4, 0, 0), center.add(3, 0, 0)), pulse);
        check(helper, horse.getHealth() < health, "Rider prevented mount-only hit");
        debris.discard();
        rider.discard();
        horse.discard();
    }

    private static void erosionAim(GameTestHelper helper, ServerPlayer owner, Runnable finish) {
        var target = helper.spawn(EntityTypes.ZOMBIE, 8, 3, 7);
        target.setBaby(false);
        target.setNoAi(true);
        target.setNoGravity(true);
        target.setHealth(18);
        helper.getLevel().setBlockAndUpdate(target.blockPosition().above(3), Blocks.STONE.defaultBlockState());
        enableMeltdowner(owner, Skills.AUTO_CRUISE_BEAM_CANNON.get());
        owner.doTick();
        check(helper, flashes(owner).isEmpty(), "Cruise flash emitted at lock");
        var parts = new EnumMap<ZombieErosion.Part, MaterialGrid>(ZombieErosion.Part.class);
        for (var part : ZombieErosion.PARTS) parts.put(part, MaterialGrid.EMPTY);
        parts.put(ZombieErosion.Part.BODY, MaterialGrid.box(0, 0, 0, 16, 2, 16));
        target.setData(AttachmentTypes.ZOMBIE_EROSION, Map.copyOf(parts));
        var delay = Math.max(1, SingleHighSpeedElectronBeam.getConfiguredAttackDelayTicks(owner));
        for (int i = 1; i < delay; i++) helper.runAfterDelay(i, owner::doTick);
        helper.runAfterDelay(delay, () -> {
            var aim = LivingErosion.aimPoint(target);
            check(helper, aim.distanceTo(target.getBoundingBox().getCenter()) > .25, "Aim fixture still covers center");
            owner.doTick();
            var beams = flashes(owner);
            check(helper, target.getHealth() < 18 && beams.size() == 1, "Cruise missed the remaining torso");
            var beam = beams.getFirst();
            var end = beam.position().add(Vec3.directionFromRotation(beam.xRot(), beam.yRot()).scale(beam.length()));
            check(helper, end.distanceTo(aim) < .01, "Cruise flash missed the material selected at impact");
            check(helper, target.getData(AttachmentTypes.ZOMBIE_EROSION).get(ZombieErosion.Part.BODY).count() < 16 * 2 * 16,
                    "Cruise beam did not melt the selected material");
            target.discard();
            finish.run();
            helper.succeed();
        });
    }

    private static List<SkillVfxState.Beam> flashes(ServerPlayer player) {
        var beams = new ArrayList<SkillVfxState.Beam>();
        readReplies(player, buffer -> {
            if (NetworkSystem.getPacketTypeById(VarInt.read(buffer)).packetClass() == SkillVfxPacket.class
                    && SkillVfxPacket.CODEC.decode(buffer).state instanceof SkillVfxState.Beam beam) {
                beams.add(beam);
            }
        });
        return beams;
    }

    private static void erosionCruise(GameTestHelper helper, ServerPlayer owner, Runnable finish, String scenario) {
        var target = mountedTarget(helper);
        var horse = (LivingEntity) Objects.requireNonNull(target.getVehicle());
        var skill = Skills.AUTO_CRUISE_BEAM_CANNON.get();
        enableMeltdowner(owner, skill);
        var delay = Math.max(1, SingleHighSpeedElectronBeam.getConfiguredAttackDelayTicks(owner));
        var start = helper.getLevel().getGameTime();
        owner.doTick();
        check(helper, flashes(owner).isEmpty() && target.getHealth() == 90, "Lock emitted damage or animation");
        horse.setPos(horse.position().add(0, 0, 1));
        horse.positionRider(target);
        helper.getLevel().setBlockAndUpdate(horse.blockPosition().above(5), Blocks.STONE.defaultBlockState());
        var reject = !scenario.equals("erosion_cruise");
        if (scenario.equals("erosion_removed")) target.discard();
        else if (reject) target.setPermanentlyInvulnerable(true);
        for (int i = 1; i <= delay + 1; i++) {
            helper.runAfterDelay(i, () -> {
                owner.doTick();
                var elapsed = helper.getLevel().getGameTime() - start;
                var beams = flashes(owner);
                if (elapsed == delay && !reject) {
                    check(helper, target.getHealth() < 90 && beams.size() == 1,
                            "Impact mismatch: health=" + target.getHealth() + ", beams=" + beams.size());
                    var beam = beams.getFirst();
                    var end = beam.position().add(Vec3.directionFromRotation(beam.xRot(), beam.yRot()).scale(beam.length()));
                    check(helper, beam.fired() && beam.delayTicks() == 0 && end.distanceTo(target.getBoundingBox().getCenter()) < .01,
                            "Cruise flash delayed or aimed at stale position");
                } else {
                    check(helper, beams.isEmpty(), "Premature, rejected or duplicate flash at " + elapsed);
                    if (reject || elapsed < delay)
                        check(helper, target.getHealth() == 90, "Unexpected damage at " + elapsed);
                }
                if (elapsed > delay) {
                    target.discard();
                    horse.discard();
                    finish.run();
                    helper.succeed();
                }
            });
        }
    }

    private static void cruise(GameTestHelper helper, ServerPlayer owner, Runnable finish) {
        var targets = List.of(cruiseTarget(helper, 3, true), cruiseTarget(helper, 7, false));
        var health = new float[]{100, 100};
        var hits = new int[2];
        enableMeltdowner(owner, Skills.AUTO_CRUISE_BEAM_CANNON.get());
        helper.startSequence().thenWaitUntil(() -> {
            owner.doTick();
            for (int i = 0; i < targets.size(); i++) {
                var target = targets.get(i);
                if (target.getHealth() >= health[i]) continue;
                if (target.getLastDamageSource() instanceof SkillDamageSource source
                        && source.getSkill() == Skills.AUTO_CRUISE_BEAM_CANNON.get() && source.getEntity() == owner) {
                    hits[i]++;
                }
                health[i] = target.getHealth();
            }
            check(helper, hits[0] >= 2 && hits[1] >= 2,
                    "Cruise hits: armored=" + hits[0] + ", bare=" + hits[1] + ", health=" + Arrays.toString(health));
        }).thenExecute(() -> {
            targets.forEach(Entity::discard);
            finish.run();
        }).thenSucceed();
    }

    private static void enableTeleport(ServerPlayer owner) {
        var system = AbilitySystemServer.getSystem(owner);
        var id = owner.getUUID();
        system.setPlayerAbilityCategory(id, AbilityCategories.TELEPORT.get());
        system.setPlayerLevel(id, 5);
        system.setPlayerStatus(id, AbilityData.Status.NORMAL);
        system.setPlayerBaseMaxCP(id, 10_000);
        system.setPlayerAvailableCP(id, 10_000);
        for (var skill : List.of(Skills.SELF_TELEPORT.get(), Skills.QUICK_LOCATION_TELEPORT.get())) {
            system.addPlayerSkill(owner, skill.getKeyString());
            if (!skill.isEnabled(owner)) system.toggleSkill(id, skill.getKeyString());
        }
    }

    private static void precision(GameTestHelper helper, ServerPlayer owner) {
        enableTeleport(owner);
        var pos = owner.blockPosition().east(3);
        var point = new ProgramBlockPosition(owner.level().dimension().identifier(), pos.getX(), pos.getY(), pos.getZ());
        var runtime = new ServerTeleportProgramRuntime(owner);
        owner.getInventory().setItem(8, new ItemStack(Items.NEEDLE.get(), 6));
        try {
            for (int i = 0; i < 6; i++) {
                runtime.teleportBlockOrItem(point, 9, TeleportProgramNodeCatalog.BlockItemTeleportMode.PLACE, true, 1).apply();
            }
        } catch (Exception failure) {
            throw new IllegalStateException("Repeated needle transfer failed", failure);
        }
        var drops = owner.level().getEntitiesOfClass(ItemEntity.class, new AABB(pos));
        int count = drops.stream().map(ItemEntity::getItem).filter(stack -> stack.is(Items.NEEDLE.get()))
                .mapToInt(ItemStack::getCount).sum();
        check(helper, owner.getInventory().getItem(8).isEmpty() && count == 6, "Expected six needles, found " + count);

        var fragment = helper.spawn(org.academy.internal.common.world.entity.EntityTypes.EROSION_FRAGMENT.get(), 5, 3, 5);
        var orb = helper.spawn(EntityTypes.EXPERIENCE_ORB, 5, 3, 5);
        var query = new ServerProgramTargetResolver(owner, 16, 16);
        var all = query.entitiesAround(point.center(), 2);
        check(helper, all.contains(orb) && all.containsAll(drops) && !all.contains(fragment),
                "Precision queries must retain drops and XP but skip erosion fragments");
        var last = all.getLast();
        var single = new ServerProgramTargetResolver(owner, 16, 1);
        check(helper, single.entitiesAround(point.center(), 2, entity -> entity == last).equals(List.of(last)),
                "Entity filter must run before truncation");
    }

    private static void endPrecision(GameTestHelper helper, ServerPlayer owner, Runnable finish) {
        var end = Objects.requireNonNull(owner.level().getServer().getLevel(Level.END));
        end.setChunkForced(2, 2, true);
        helper.startSequence().thenWaitUntil(() -> check(helper,
                end.isPositionEntityTicking(new BlockPos(40, 160, 40))
                        && end.areEntitiesLoaded(ChunkPos.pack(2, 2)),
                "Waiting for End entities")).thenExecute(() -> {
            var spawned = new ArrayList<Entity>();
            try {
                check(helper, TeleportSync.teleportInstantly(owner, end, new Vec3(36.5, 160, 40.5)),
                        "Cannot reach the End");
                owner.connection.markClientLoaded();
                enableTeleport(owner);
                var origin = new ProgramBlockPosition(end.dimension().identifier(), 40, 160, 40);
                var destination = new ProgramBlockPosition(end.dimension().identifier(), 39, 160, 43);
                var fragment = Objects.requireNonNull(org.academy.internal.common.world.entity.EntityTypes.EROSION_FRAGMENT.get()
                        .create(end, EntitySpawnReason.COMMAND));
                var orb = Objects.requireNonNull(EntityTypes.EXPERIENCE_ORB.create(end, EntitySpawnReason.COMMAND));
                var drop = new ItemEntity(end, 40.5, 160, 40.5, new ItemStack(Items.NEEDLE.get(), 3));
                for (var entity : List.of(fragment, orb, drop)) {
                    entity.setPos(40.5, 160, 40.5);
                    check(helper, end.addFreshEntity(entity), "Could not spawn mixed End targets");
                    spawned.add(entity);
                }
                var query = new ServerProgramTargetResolver(owner, 16, 64);
                var targets = query.entitiesAround(origin.center(), 2);
                check(helper, targets.size() == 2 && targets.contains(orb) && targets.contains(drop),
                        "Expected drops and XP at " + origin + ", got " + targets + " for " + owner.position());
                var runtime = new ServerTeleportProgramRuntime(owner);
                for (var target : targets) {
                    var action = runtime.teleportEntity(target, destination, null, 1, TeleportProgramNodeCatalog.TargetType.ENTITY);
                    action.validate();
                    action.apply();
                }
                check(helper, drop.blockPosition().equals(orb.blockPosition()) && drop.getBlockZ() == 43
                                && drop.getBlockX() == 39 && drop.getItem().getCount() == 3 && fragment.getBlockZ() == 40,
                        "Mixed End transfer failed or moved the fragment");
                for (int i = 0; i < 72; i++) {
                    var entity = i < 64 ? EntityTypes.EXPERIENCE_ORB.create(end, EntitySpawnReason.COMMAND)
                            : EntityTypes.ENDERMAN.create(end, EntitySpawnReason.COMMAND);
                    if (entity == null)
                        throw helper.assertionException(Component.literal("Query fixture entity creation failed"));
                    entity.setPos(40.5, 160, 40.5);
                    check(helper, end.addFreshEntity(entity), "Could not fill query");
                    spawned.add(entity);
                }
                check(helper, query.entitiesAround(origin.center(), 2).size() == 64
                                && query.entitiesAround(origin.center(), 2, e -> e.getType() == EntityTypes.ENDERMAN).size() == 8,
                        "XP consumed filtered Enderman slots");
            } catch (Exception failure) {
                throw new IllegalStateException("End precision: " + failure, failure);
            } finally {
                spawned.forEach(Entity::discard);
                end.setChunkForced(2, 2, false);
                finish.run();
            }
        }).thenSucceed();
    }

    private static void automatic(GameTestHelper helper, ServerPlayer attacker, ServerPlayer other) {
        for (var skill : List.of(Skills.AUTO_CRUISE_BEAM_CANNON.get(), Skills.ELECTRICAL_CONTACT.get(),
                Skills.LIGHT_SHIELD.get())) {
            var target = pig(helper);
            target.hurtServer(helper.getLevel(), SkillDamageSource.of(attacker, skill), 0.1f);
            check(helper, !HostileTargets.isMarked(attacker, target), "Automatic skill must not mark: " + skill.getKey());
        }
        var pet = helper.spawn(EntityTypes.WOLF, 5, 3, 5);
        pet.tame(attacker);
        pet.setNoAi(true);
        pet.setNoGravity(true);
        var petTarget = pig(helper);
        petTarget.hurtServer(helper.getLevel(), pet.damageSources().mobAttack(pet), 0.1f);
        check(helper, !HostileTargets.isMarked(attacker, petTarget), "Pet attacks must not create their owner's marks");
        var suppressed = pig(helper);
        var source = SkillDamageSource.of(attacker, Skills.ARC_GENERATE.get())
                .withoutHostilityMark().withElectricalChargePoints(1);
        check(helper, !source.canMarkHostility(), "Charge copies must retain automatic-hit attribution");
        check(helper, !SkillDamageSource.from(source, source.getSkill()).canMarkHostility(),
                "Converted secondary hits must preserve the automatic flag");
        suppressed.hurtServer(helper.getLevel(), source, 0.1f);
        check(helper, !HostileTargets.isMarked(attacker, suppressed), "Explicit automatic hits must not mark");
        var reflected = pig(helper);
        reflected.hurtServer(helper.getLevel(), ReflectedSkillDamageSource.from(
                SkillDamageSource.of(other, Skills.ARC_GENERATE.get()), attacker, Skills.ARC_GENERATE.get(), other), 0.1f);
        check(helper, !HostileTargets.isMarked(attacker, reflected), "Reflected damage must not mark");
        var magnetic = pig(helper);
        try {
            var open = MagneticWeaponAttackContext.class.getDeclaredMethod(
                    "open", ServerPlayer.class, LivingEntity.class, float.class);
            open.setAccessible(true);
            try (var ignored = (MagneticWeaponAttackContext) open.invoke(null, attacker, magnetic, 1.0f)) {
                attacker.attack(magnetic);
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
        check(helper, !HostileTargets.isMarked(attacker, magnetic), "Synthetic magnetic melee must not mark");
    }

    private static void expiry(GameTestHelper helper, ServerPlayer attacker, Runnable finish) {
        var automaticTarget = pig(helper);
        var refreshedTarget = pig(helper);
        HostileTargets.mark(attacker, automaticTarget);
        HostileTargets.mark(attacker, refreshedTarget);
        helper.runAfterDelay(100, () -> {
            automaticTarget.hurtServer(helper.getLevel(),
                    SkillDamageSource.of(attacker, Skills.AUTO_CRUISE_BEAM_CANNON.get()), 0.1f);
            NeoForge.EVENT_BUS.post(new AttackEntityEvent(attacker, refreshedTarget));
        });
        helper.runAfterDelay(199, () -> check(helper, HostileTargets.isMarked(attacker, automaticTarget),
                "Mark must last for all 199 preceding ticks"));
        helper.runAfterDelay(200, () -> {
            check(helper, !HostileTargets.isMarked(attacker, automaticTarget), "Automatic damage must not extend 200-tick expiry");
            check(helper, HostileTargets.isMarked(attacker, refreshedTarget), "Manual attack must refresh an existing mark");
        });
        helper.runAfterDelay(299, () -> check(helper, HostileTargets.isMarked(attacker, refreshedTarget),
                "Refresh must grant a complete second lifetime"));
        helper.runAfterDelay(300, () -> {
            try {
                check(helper, !HostileTargets.isMarked(attacker, refreshedTarget), "Refresh replaces rather than adds duration");
                helper.succeed();
            } finally {
                finish.run();
            }
        });
    }

    private static void protection(GameTestHelper helper, ServerPlayer attacker, ServerPlayer target) {
        check(helper, !HostileTargets.mark(attacker, attacker), "Self must never be marked");
        target.setGameMode(GameType.CREATIVE);
        check(helper, !HostileTargets.mark(attacker, target), "Creative players must remain protected");
        target.setGameMode(GameType.SPECTATOR);
        check(helper, !HostileTargets.mark(attacker, target), "Spectators must remain protected");
        target.setGameMode(GameType.SURVIVAL);
        target.setData(AttachmentTypes.PVP_ENABLED.get(), false);
        check(helper, !HostileTargets.mark(attacker, target), "PVP opt-out must block marking");
        target.setData(AttachmentTypes.PVP_ENABLED.get(), true);
        HostileTargets.mark(attacker, target);
        target.setData(AttachmentTypes.PVP_ENABLED.get(), false);
        check(helper, !HostileTargets.isMarked(attacker, target), "PVP changes must immediately override marks");
        target.setData(AttachmentTypes.PVP_ENABLED.get(), true);
        var scoreboard = helper.getLevel().getScoreboard();
        var team = scoreboard.addPlayerTeam("mark-" + UUID.randomUUID().toString().substring(0, 8));
        try {
            scoreboard.addPlayerToTeam(attacker.getScoreboardName(), team);
            scoreboard.addPlayerToTeam(target.getScoreboardName(), team);
            check(helper, !HostileTargets.isMarked(attacker, target), "Joining a team must override an earlier mark");
            check(helper, !HostileTargets.mark(attacker, target), "Teammates must not acquire new marks");
        } finally {
            scoreboard.removePlayerTeam(team);
        }
    }

    private static void ctaFriendlyFire(GameTestHelper helper, ServerPlayer attacker, ServerPlayer other) {
        var pet = helper.spawn(EntityTypes.WOLF, 5, 3, 5);
        pet.tame(attacker);
        pet.setNoAi(true);
        pet.setNoGravity(true);
        check(helper, CtaFriendlyFireWhitelist.shouldProtect(attacker, pet),
                "A calm tamed entity must retain CTA friendly-fire protection");

        pet.setTarget(other);
        check(helper, !CtaFriendlyFireWhitelist.shouldProtect(attacker, pet),
                "Hostility toward any player must disable CTA friendly-fire protection");

        pet.setTarget(null);
        pet.setLastHurtMob(other);
        check(helper, !CtaFriendlyFireWhitelist.shouldProtect(attacker, pet),
                "A tamed entity that recently attacked a player must remain damageable");

        pet.setLastHurtMob(null);
        check(helper, CtaFriendlyFireWhitelist.shouldProtect(attacker, pet),
                "CTA friendly-fire protection must return after player hostility clears");
        pet.discard();
    }

    private static void cleanup(GameTestHelper helper, ServerPlayer attacker) {
        var target = pig(helper);
        HostileTargets.mark(attacker, target);
        target.discard();
        check(helper, !HostileTargets.isMarked(attacker, target), "Removed targets must no longer be marked");
        var neutralActor = pig(helper);
        var secondTarget = pig(helper);
        check(helper, HostileTargets.mark(neutralActor, secondTarget), "Public API must support non-player actors");
        check(helper, !HostileTargets.isMarked(attacker, secondTarget), "Non-player marks must remain isolated");
        var beforeLogout = pig(helper);
        HostileTargets.mark(attacker, beforeLogout);
        helper.getLevel().getServer().getPlayerList().remove(attacker);
        check(helper, !HostileTargets.isMarked(attacker, beforeLogout), "Logout must clear actor marks");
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
            var attacker = player(helper, 2);
            var other = player(helper, 8);
            Runnable finish = () -> {
                var players = helper.getLevel().getServer().getPlayerList();
                if (players.getPlayer(attacker.getUUID()) != null) players.remove(attacker);
                if (players.getPlayer(other.getUUID()) != null) players.remove(other);
            };
            if (scenario.equals("expiry")) {
                expiry(helper, attacker, finish);
                return;
            }
            if (scenario.startsWith("cut_")) {
                LaminarCombatScenarios.attack(helper, attacker, other, scenario, finish);
                return;
            }
            if (scenario.startsWith("cuts_")) {
                LaminarCombatScenarios.terrain(helper, attacker, scenario.equals("cuts_staggered"), finish);
                return;
            }
            switch (scenario) {
                case "beam_burst" -> {
                    beamBurst(helper, attacker, other, finish);
                    return;
                }
                case "beam_reload" -> {
                    beamReload(helper, attacker, finish);
                    return;
                }
                case "erosion_fragments" -> {
                    erosionFragments(helper, finish);
                    return;
                }
                case "erosion_aim" -> {
                    erosionAim(helper, attacker, finish);
                    return;
                }
                case "erosion_cruise", "erosion_rejected", "erosion_removed" -> {
                    erosionCruise(helper, attacker, finish, scenario);
                    return;
                }
                case "cruise" -> {
                    cruise(helper, attacker, finish);
                    return;
                }
                case "end_precision" -> {
                    endPrecision(helper, attacker, finish);
                    return;
                }
            }
            try {
                switch (scenario) {
                    case "erosion_pulse" -> erosionPulse(helper, attacker);
                    case "routes" -> routes(helper, attacker, other);
                    case "selectors" -> selectors(helper, attacker, other);
                    case "precision" -> precision(helper, attacker);
                    case "zero_dimension" -> zeroDimension(helper, attacker, other);
                    case "terrain" -> terrain(helper, attacker);
                    case "automatic" -> automatic(helper, attacker, other);
                    case "protection" -> protection(helper, attacker, other);
                    case "cta_friendly_fire" -> ctaFriendlyFire(helper, attacker, other);
                    case "cleanup" -> cleanup(helper, attacker);
                    default -> throw new IllegalArgumentException(scenario);
                }
                helper.succeed();
            } finally {
                finish.run();
            }
        }

        @Override
        public MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        protected MutableComponent typeDescription() {
            return Component.literal("Temporary hostile target regression");
        }
    }
}
