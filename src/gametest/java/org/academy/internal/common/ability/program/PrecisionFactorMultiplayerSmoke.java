package org.academy.internal.common.ability.program;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockBehavior;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockProfile;
import org.academy.api.common.data.AbilityData;
import org.academy.api.common.entitycontrol.MentalControlRosterApi;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.darkmatter.DarkmatterBlocks;
import org.academy.api.server.ability.mentalout.MentaloutEffects;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.electromaster.skills.lv3.CurrentRecharge;
import org.academy.internal.server.ability.DarkmatterEntanglementData;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class PrecisionFactorMultiplayerSmoke {
    public static final String ROLE = System.getProperty("academy.factorSmokeRole", "");
    public static final String PRIVATE = "precision_hidden_fixture";
    public static final String PUBLIC = "precision_visible_fixture";
    private static int ticks;
    private static boolean setup;
    private static boolean done;
    private static BlockPos chargeSource;
    private static long chargeTime;
    private static boolean firstSourceExpired;

    private PrecisionFactorMultiplayerSmoke() {}

    public static Path root() {
        var root = Path.of(System.getProperty("academy.factorSmokeRoot")).toAbsolutePath().normalize();
        require(root.getParent().getFileName().toString().equals("run")
                && root.getFileName().toString().startsWith("precision-factor-multiplayer-"), "Unrelated fixture directory");
        return root;
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        if (!ROLE.equals("server") || done) return;
        var server = event.getServer();
        try {
            require(++ticks < 4_800, "Timeout waiting for real clients");
            require("127.0.0.1".equals(server.getLocalIp()), "Fixture server did not bind to loopback");
            require(server.getServerDirectory().toRealPath().equals(root().resolve("server").toRealPath()),
                    "Server is outside the fixture directory");
            if (Boolean.getBoolean("academy.factorLedgerRestart")) {
                verifyLedgerRestart(server);
                finish(server, "PASS\nrestart_persisted_unloaded_endpoint=true\n");
                return;
            }
            var actor = server.getPlayerList().getPlayerByName("PrecisionActor");
            var observer = server.getPlayerList().getPlayerByName("PrecisionWatch");
            if (actor == null || observer == null) return;
            if (!setup) {
                setup(actor, observer);
                setup = true;
                return;
            }
            if (!verifyRedstone(actor)) return;
            var actorResult = root().resolve("actor-result.txt");
            var observerResult = root().resolve("observer-result.txt");
            if (!Files.isRegularFile(actorResult) || !Files.isRegularFile(observerResult)) return;
            require(Files.readString(actorResult).startsWith("PASS") && Files.readString(observerResult).startsWith("PASS"),
                    "A remote client rejected the chat or visibility result");
            require(historyContains(actor, PRIVATE) && !historyContains(observer, PRIVATE)
                    && historyContains(actor, PUBLIC) && historyContains(observer, PUBLIC), "Chat prefix leaked or suppressed public chat");
            finish(server, "PASS\nreal_tcp_clients=2\nprivate_sender_only=true\nredstone_overlap_and_expiry=true\n");
        } catch (Exception failure) {
            AcademyCraft.LOGGER.error("Precision factor multiplayer verification failed", failure);
            finish(server, "FAIL\n" + failure);
        }
    }

    private static void setup(ServerPlayer actor, ServerPlayer observer) throws Exception {
        require(!actor.connection.getConnection().isMemoryConnection() && !observer.connection.getConnection().isMemoryConnection(),
                "Remote connections are required");
        var level = actor.level();
        level.getServer().setDifficulty(Difficulty.NORMAL, true);
        observer.teleportTo(actor.getX() + 1, actor.getY(), actor.getZ());
        var pos = actor.blockPosition().offset(3, 0, 0);
        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        var passage = new DarkmatterBlockBehavior.AccessRule(false, List.of(observer.getUUID()));
        var visibility = new DarkmatterBlockBehavior.AccessRule(false, List.of(actor.getUUID()));
        var behavior = new DarkmatterBlockBehavior(Optional.of(Identifier.parse("minecraft:stone_slab")), 1, Optional.empty(),
                0, 20, DarkmatterBlockBehavior.Effect.NONE, passage, visibility);
        require(DarkmatterBlocks.place(actor, pos, new DarkmatterBlockProfile(16, 45, false, behavior)), "Darkmatter block placement failed");
        ProgramChatActions.replacePrefix(actor.getUUID(), PRIVATE);
        var system = AbilitySystemServer.getSystem(actor);
        system.setPlayerAbilityCategory(actor.getUUID(), AbilityCategories.MENTALOUT.get());
        system.setPlayerLevel(actor.getUUID(), 5);
        system.setPlayerStatus(actor.getUUID(), AbilityData.Status.NORMAL);
        system.setPlayerBaseMaxCP(actor.getUUID(), 2_000);
        system.setPlayerAvailableCP(actor.getUUID(), 2_000);
        for (var skill : List.of(Skills.MENTAL_INTERVENTION.get(), Skills.TARGET_MISIDENTIFICATION.get())) {
            system.addPlayerSkill(actor, skill.getKeyString());
            if (!skill.isEnabled(actor)) system.toggleSkill(actor.getUUID(), skill.getKeyString());
        }
        var subject = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
        require(subject != null, "Could not create fixture subject");
        subject.setNoAi(true);
        subject.snapTo(actor.position().add(0, 0, 2));
        require(level.addFreshEntity(subject), "Could not spawn fixture subject");
        require(MentaloutEffects.offsetAttention(actor, observer, subject), "Offset attention was rejected");
        require(subject.getUUID().equals(MentaloutEffects.takeAttention(observer)) && MentaloutEffects.takeAttention(observer) == null,
                "Offset attention was not consumed exactly once");
        require(MentaloutEffects.enroll(actor, List.of(subject)) && MentalControlRosterApi.subjects(actor).contains(subject),
                "Mental intervention did not use the ordinary controlled list");
        subject.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_PICKAXE));
        require(MentaloutEffects.disarm(actor, subject) && !MentaloutEffects.disarm(actor, subject), "Disarm duplicated equipment");
        require(level.getEntitiesOfClass(ItemEntity.class, subject.getBoundingBox().inflate(5),
                item -> item.getItem().is(Items.IRON_PICKAXE)).size() == 1, "Incorrect number of real equipment drops");
        subject.snapTo(Vec3.atBottomCenterOf(pos.offset(64, 0, 0)));
        MentaloutEffects.release(actor, Set.of(subject.getUUID()));
        require(!MentalControlRosterApi.subjects(actor).contains(subject), "Remote mental control release failed");
        setupRedstone(actor, pos.offset(0, 1, 5));
        Files.writeString(root().resolve("ready.txt"), pos.getX() + " " + pos.getY() + " " + pos.getZ());
    }

    private static void setupRedstone(ServerPlayer actor, BlockPos source) {
        var level = actor.level();
        var system = AbilitySystemServer.getSystem(actor);
        system.setPlayerAbilityCategory(actor.getUUID(), AbilityCategories.ELECTROMASTER.get());
        system.setPlayerLevel(actor.getUUID(), 5);
        system.setPlayerStatus(actor.getUUID(), AbilityData.Status.NORMAL);
        var skill = Skills.CURRENT_RECHARGE.get();
        system.addPlayerSkill(actor, skill.getKeyString());
        if (!skill.isEnabled(actor)) system.toggleSkill(actor.getUUID(), skill.getKeyString());
        require(skill.isEnabled(actor), "Current recharge was not enabled for the fixture");
        for (int i = 0; i <= 4; i++) {
            level.setBlockAndUpdate(source.east(i).below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(source.east(i), Blocks.AIR.defaultBlockState());
        }
        level.setBlockAndUpdate(source, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(source.east(), Blocks.REDSTONE_WIRE.defaultBlockState());
        level.setBlockAndUpdate(source.east(2),
                Blocks.REPEATER.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
        level.setBlockAndUpdate(source.east(3),
                Blocks.PISTON.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST));
        chargeSource = source;
        chargeTime = level.getGameTime();
        CurrentRecharge.Server.startRedstoneCharge(actor, List.of(source), 15);
        CurrentRecharge.Server.startRedstoneCharge(actor, List.of(source), 45);
    }

    private static boolean verifyRedstone(ServerPlayer actor) {
        var level = actor.level();
        var age = level.getGameTime() - chargeTime;
        if (!firstSourceExpired && age >= 25) {
            require(level.getBlockState(chargeSource.east()).getValue(RedStoneWireBlock.POWER) > 0
                            && level.getBlockState(chargeSource.east(2)).getValue(BlockStateProperties.POWERED)
                            && level.getBlockState(chargeSource.east(3)).getValue(BlockStateProperties.EXTENDED),
                    "Wire, repeater or piston lost signal while the second source was active");
            firstSourceExpired = true;
        }
        if (age < 55) return false;
        require(level.getBlockState(chargeSource.east()).getValue(RedStoneWireBlock.POWER) == 0
                        && !level.getBlockState(chargeSource.east(2)).getValue(BlockStateProperties.POWERED)
                        && !level.getBlockState(chargeSource.east(3)).getValue(BlockStateProperties.EXTENDED),
                "Wire, repeater or piston stayed powered after both charges expired");
        return true;
    }

    private static boolean historyContains(ServerPlayer player, String text) {
        for (int index = 0; index < ProgramChatHistory.MAX_MESSAGES; index++) {
            if (text.equals(ProgramChatHistory.read(player.getUUID(), index))) return true;
        }
        return false;
    }

    private static void verifyLedgerRestart(MinecraftServer server) throws IOException {
        var world = server.getWorldPath(LevelResource.ROOT);
        require(world.toRealPath().startsWith(root().resolve("server").toRealPath()), "Unrelated restart world");
        var expected = Files.readAllLines(world.resolve("precision-factor-ledger-expected.txt"));
        require(expected.size() == 2, "Invalid restart fixture marker");
        var owner = UUID.fromString(expected.get(0));
        var endpoint = UUID.fromString(expected.get(1));
        var remote = server.getLevel(Level.NETHER);
        var pos = new BlockPos(320_000, 104, 320_000);
        require(remote != null && !hasChunkAt(remote, pos), "Restart endpoint chunk was loaded");
        var ledger = DarkmatterEntanglementData.get(server);
        var address = new DarkmatterEntanglementData.Location(remote.dimension().identifier(), pos);
        require(endpoint.equals(ledger.find(owner, address)), "Restart lost the unloaded endpoint address");
        require(ledger.read(owner).equals(new DarkmatterEntanglementData.Balance(12, 7, 5)),
                "Restart lost the unloaded endpoint balance");
    }

    private static void finish(MinecraftServer server, String text) {
        done = true;
        try {
            Files.writeString(root().resolve("server-result.txt"), text);
        } catch (Exception failure) {
            AcademyCraft.LOGGER.error("Could not write precision factor verification result", failure);
        }
        server.halt(false);
    }

    public static void require(boolean valid, String message) {
        if (!valid) throw new IllegalStateException(message);
    }
}
