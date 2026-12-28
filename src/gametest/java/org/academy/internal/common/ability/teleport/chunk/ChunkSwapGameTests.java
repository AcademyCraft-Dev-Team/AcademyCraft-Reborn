package org.academy.internal.common.ability.teleport.chunk;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.MapCodec;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.TicketStorage;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.data.AbilityData;
import org.academy.api.common.vanilla.OpenScreenPacket;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.program.CapturedProgramPlayer;
import org.academy.internal.common.ability.teleport.map.ChunkMapViewService;
import org.academy.internal.common.ability.teleport.targeting.TeleportEntityLookup;
import org.academy.internal.common.ability.teleport.targeting.TeleportSafety;
import org.academy.internal.common.ability.teleport.targeting.TeleportSync;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.sounds.SoundEvents;
import org.jspecify.annotations.NonNull;
import org.misaka.api.common.network.packet.S2CPacket;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Live-world verification for the 区块跃迁 swap.
 *
 * <p>These run against a real {@link ServerLevel} inside the NeoForge GameTest harness, which is the
 * only place the risky half of the feature is observable: block entities must survive the section
 * exchange at their new coordinates, entities must move with their chunk, and swapping the same pair
 * twice must restore the original world.
 *
 * <p>Everything for a scenario runs in a single server callback. Delaying between planting and
 * swapping lets the remote test chunks unload, which would silently detach the {@link LevelChunk}
 * handles and make the swap a no-op. The chunks are held through
 * {@link ChunkTicketLeaseManager}, so these tests also exercise the production lease path.
 */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class ChunkSwapGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("chunk_swap_function");
    private static final int ROUND_TRIP_CHUNK_X = 400;
    private static final int SECTION_BYTES_CHUNK_X = 404;
    private static final int CROSS_DIMENSION_SOURCE_CHUNK_X = 408;
    private static final int CROSS_DIMENSION_TARGET_CHUNK_X = 410;
    private static final int PASSENGER_CHUNK_X = 414;
    private static final int CHUNK_A_Z = 400;

    private ChunkSwapGameTests() {
    }

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> SwapTest.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("chunk_swap"),
                new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("chunk_swap_restores_world"),
                new SwapTest(data(environment), SwapScenario.ROUND_TRIP));
        event.registerTest(AcademyCraft.academy("chunk_swap_section_byte_round_trip"),
                new SwapTest(data(environment), SwapScenario.SECTION_BYTES));
        event.registerTest(AcademyCraft.academy("chunk_swap_cross_dimension_relights_empty_section"),
                new SwapTest(data(environment), SwapScenario.CROSS_DIMENSION_LIGHT));
        event.registerTest(AcademyCraft.academy("chunk_swap_vehicle_passenger"),
                new SwapTest(data(environment), SwapScenario.VEHICLE_PASSENGER));
        event.registerTest(AcademyCraft.academy("chunk_leap_end_player_preload"),
                new SwapTest(new TestData<>(environment, Identifier.withDefaultNamespace("empty"),
                        12000, 0, true, Rotation.NONE, false, 1, 1, false, 16), SwapScenario.END_PLAYER_PRELOAD));
        event.registerTest(AcademyCraft.academy("chunk_leap_entity_map_request"),
                new SwapTest(new TestData<>(environment, Identifier.withDefaultNamespace("empty"),
                        2000, 0, true, Rotation.NONE, false, 1, 1, false, 16), SwapScenario.ENTITY_MAP_REQUEST));
        event.registerTest(AcademyCraft.academy("chunk_leap_swap_map_request"),
                new SwapTest(data(environment), SwapScenario.SWAP_MAP_REQUEST));
    }

    private static TestData<Holder<TestEnvironmentDefinition<?>>> data(
            Holder<TestEnvironmentDefinition<?>> environment) {
        return new TestData<>(environment, Identifier.withDefaultNamespace("empty"),
                400, 0, true, Rotation.NONE, false, 1, 1, false, 16);
    }

    private enum SwapScenario {
        /** Plant a marker pair, swap, then swap back and prove the world is unchanged. */
        ROUND_TRIP,
        /**
         * Exercise the write/read round-trip the cross-dimension path depends on.
         *
         * <p>Cross-dimension swaps cannot share section objects between levels, so they serialise a
         * section and read it back in place. That primitive needs a real level (its palette factory and
         * registry access), which is why it is verified here rather than in a unit test.
         */
        SECTION_BYTES,
        /**
         * Swap an empty Overworld section with a lit, non-empty Nether section and wait for both chunks to
         * finish the vanilla relight pipeline. This is the empty/non-empty transition that previously left
         * light storage without a DataLayer and killed a light worker.
         */
        CROSS_DIMENSION_LIGHT,
        VEHICLE_PASSENGER,
        END_PLAYER_PRELOAD,
        ENTITY_MAP_REQUEST,
        SWAP_MAP_REQUEST
    }

    private static final class SwapTest extends GameTestInstance {
        private static final MapCodec<SwapTest> CODEC = TestData.CODEC.xmap(SwapTest::new, SwapTest::info);
        private final SwapScenario scenario;

        private SwapTest(TestData<Holder<TestEnvironmentDefinition<?>>> info) {
            this(info, SwapScenario.ROUND_TRIP);
        }

        private SwapTest(TestData<Holder<TestEnvironmentDefinition<?>>> info, SwapScenario scenario) {
            super(info);
            this.scenario = scenario;
        }

        @Override
        public void run(GameTestHelper helper) {
            var level = helper.getLevel();
            if (scenario == SwapScenario.SWAP_MAP_REQUEST) {
                swapMapRequest(helper, level);
                return;
            }
            if (scenario == SwapScenario.ENTITY_MAP_REQUEST) {
                entityMapRequest(helper, level);
                return;
            }
            if (scenario == SwapScenario.END_PLAYER_PRELOAD) {
                endPlayerPreload(helper, level);
                return;
            }
            if (scenario == SwapScenario.CROSS_DIMENSION_LIGHT) {
                crossDimensionLight(helper, level);
                return;
            }
            if (scenario == SwapScenario.VEHICLE_PASSENGER) {
                preloadPassengerSelection(helper, level);
                return;
            }
            var chunkAX = scenario == SwapScenario.SECTION_BYTES ? SECTION_BYTES_CHUNK_X : ROUND_TRIP_CHUNK_X;
            var chunkBX = chunkAX + 1;
            var posA = new BlockPos(chunkAX << 4, 80, CHUNK_A_Z << 4);
            var posB = new BlockPos(chunkBX << 4, 80, CHUNK_A_Z << 4);

            // setChunkForced loads synchronously, so the chunks are resident on the next tick. A ticket
            // lease would also work but needs several ticks to generate, which is not what this tests.
            level.setChunkForced(chunkAX, CHUNK_A_Z, true);
            level.setChunkForced(chunkBX, CHUNK_A_Z, true);

            helper.runAfterDelay(2, () -> {
                var liveA = level.getChunkSource().getChunkNow(chunkAX, CHUNK_A_Z);
                var liveB = level.getChunkSource().getChunkNow(chunkBX, CHUNK_A_Z);
                if (liveA == null || liveB == null) {
                    release(level, chunkAX, chunkBX);
                    fail(helper, "both chunks must be loaded before the swap can run");
                    return;
                }
                try {
                    switch (scenario) {
                        case ROUND_TRIP -> roundTrip(helper, level, liveA, liveB, posA, posB,
                                chunkAX, chunkBX);
                        case SECTION_BYTES -> sectionByteRoundTrip(helper, level, liveA, posA);
                    }
                } finally {
                    release(level, chunkAX, chunkBX);
                }
            });
        }

        private void preloadPassengerSelection(GameTestHelper helper, ServerLevel level) {
            var a = new ChunkPos(PASSENGER_CHUNK_X, CHUNK_A_Z);
            var b = new ChunkPos(PASSENGER_CHUNK_X + 1, CHUNK_A_Z);
            var distant = new ChunkPos(PASSENGER_CHUNK_X + 63, CHUNK_A_Z + 63);
            var selection = Objects.requireNonNull(ChunkLeapSelection.of(level.dimension(), List.of(a, b, distant)));
            var owner = ChunkTicketLeaseManager.preloadOwner(UUID.randomUUID());
            var loading = ChunkTicketLeaseManager.loadSelection(level, owner, selection);
            helper.runAtTickTime(390, () -> ChunkTicketLeaseManager.release(owner));
            helper.startSequence().thenWaitUntil(() -> helper.assertTrue(loading.isDone(), "Waiting for swap data"))
                    .thenExecute(() -> {
                        try {
                            loading.join();
                            for (var pos : List.of(a, b, distant)) {
                                helper.assertTrue(level.areEntitiesLoaded(pos.pack())
                                                && level.getChunkSource().getChunkNow(pos.x(), pos.z()) != null,
                                        "A selected chunk was not ready for entities: " + pos);
                            }
                            vehiclePassenger(helper, level, level.getChunk(a.x(), a.z()), level.getChunk(b.x(), b.z()));
                        } finally {
                            ChunkTicketLeaseManager.release(owner);
                        }
                    });
        }

        private void vehiclePassenger(GameTestHelper helper, ServerLevel level, LevelChunk chunkA, LevelChunk chunkB) {
            var from = ChunkLeapRegion.of(level.dimension(), chunkA.getPos(), chunkA.getPos());
            var to = ChunkLeapRegion.of(level.dimension(), chunkB.getPos(), chunkB.getPos());
            var start = Vec3.atBottomCenterOf(ChunkLeapSelection.centreBlock(chunkA.getPos(), level.getMaxY() - 10));
            var cart = Objects.requireNonNull(EntityTypes.MINECART.create(level, EntitySpawnReason.COMMAND));
            try (var mock = CapturedProgramPlayer.create(level, UUID.randomUUID(), "leap-rider", start)) {
                var rider = mock.player();
                cart.setPos(start);
                cart.setNoGravity(true);
                helper.assertTrue(level.addFreshEntity(cart) && rider.startRiding(cart, true, true),
                        "The player must board the test minecart");
                helper.assertTrue(level.getEntity(cart.getUUID()) == cart && cart.chunkPosition().equals(chunkA.getPos()),
                        "The minecart must be visible in the source chunk");
                var seat = rider.position();
                rider.connection.getConnection().flushChannel();
                mock.drain();

                var disabled = ChunkRegionSwap.apply(level, chunkA, chunkB, from, to, false);
                helper.assertTrue(disabled.playersMoved().isEmpty() && rider.getVehicle() == cart
                                && cart.position().equals(start) && rider.position().equals(seat),
                        "Disabling player movement must leave the occupied cart and its rider in place");
                assertPassengerMessages(helper, mock, false);

                var enabled = ChunkRegionSwap.apply(level, chunkA, chunkB, from, to, true);
                helper.assertTrue(enabled.playersMoved().equals(List.of(rider)),
                        "Expected one carrier resync, got " + enabled.playersMoved() + ", moved="
                                + enabled.entitiesMoved() + ", cart=" + cart.position() + ", passenger=" + rider.position());
                helper.assertTrue(rider.getVehicle() == cart && cart.position().distanceToSqr(start.add(16, 0, 0)) < 1.0e-8
                                && rider.position().distanceToSqr(seat.add(16, 0, 0)) < 1.0e-8,
                        "The minecart and its rider must travel exactly one chunk together");
                assertPassengerMessages(helper, mock, true);
                rider.stopRiding();
            } finally {
                if (!cart.isRemoved()) cart.discard();
            }
            helper.succeed();
        }

        private void assertPassengerMessages(GameTestHelper helper, CapturedProgramPlayer mock, boolean moved) {
            mock.player().connection.getConnection().flushChannel();
            mock.channel().runPendingTasks();
            var signals = new ArrayList<String>();
            for (var message : List.copyOf(mock.channel().outboundMessages())) {
                if (message instanceof ClientboundBundlePacket bundle) {
                    for (Object nested : bundle.subPackets()) {
                        if (nested instanceof S2CPacket payload) {
                            signals.add("bundle");
                            // The capture helper decodes and releases only top-level Misaka wrappers.
                            mock.channel().outboundMessages().add(payload);
                        }
                    }
                } else if (message instanceof ClientboundPlayerPositionPacket) {
                    signals.add("position");
                } else if (message instanceof ClientboundSoundPacket sound
                        && sound.getSound().value() == SoundEvents.SELF_TELEPORT.get()) {
                    signals.add("sound");
                }
            }
            var notices = mock.drain(Set.of(ChunkLeapPackets.TravelPacket.class));
            helper.assertTrue(signals.equals(moved ? List.of("bundle", "position", "sound") : List.of()),
                    "Unexpected passenger notification order: " + signals);
            helper.assertTrue(notices.size() == (moved ? 1 : 0), "Unexpected passenger leap notification count");
            if (moved) {
                var packet = (ChunkLeapPackets.TravelPacket) notices.getFirst().packet();
                helper.assertTrue(packet.phase() == ChunkLeapPackets.TravelPacket.Phase.BEGIN_SWAP
                                && packet.destination().equals(mock.player().level().dimension().identifier()),
                        "The passenger must wait for the correct destination's swapped terrain");
            }
        }

        private void swapMapRequest(GameTestHelper helper, ServerLevel level) {
            var start = helper.absolutePos(new BlockPos(2, 4, 2));
            var from = new ChunkPos(start.getX() >> 4, start.getZ() >> 4);
            var to = new ChunkPos(from.x() + 24, from.z());
            var selection = ChunkLeapSelection.rectangle(level.dimension(), from, new ChunkPos(from.x() + 2, from.z() + 1));
            var target = selection.anchoredAt(level.dimension(), to);
            var sourceBlock = new BlockPos(from.getMinBlockX() + 8, level.getMaxY() - 10, from.getMinBlockZ() + 8);
            var targetBlock = sourceBlock.offset(24 * 16, 0, 0);
            var mock = CapturedProgramPlayer.create(level, UUID.randomUUID(), "leap-swap", Vec3.atBottomCenterOf(start));
            var player = mock.player();
            var op = UUID.randomUUID();
            var result = new ChunkLeapPackets.SwapResultPacket[1];
            Runnable cleanup = () -> {
                ChunkMapViewService.releasePlayer(player);
                mock.close();
            };
            helper.runAtTickTime(390, cleanup);
            try {
                enableChunkLeap(helper, player);
                level.setBlock(sourceBlock, Blocks.GOLD_BLOCK.defaultBlockState(), 3);
                DeveloperChunkLeap.place(player, sourceBlock.north(5));
                DeveloperChunkLeap.place(player, sourceBlock.south(7));
                DeveloperChunkLeap.checkPartialSelection(helper, sourceBlock.south(7), targetBlock.south(7));
                ChunkMapViewService.onViewRequest(player, new ChunkLeapPackets.ViewRequestPacket(target.bounds(), 1, 5));
                ChunkSwapService.onSwapRequest(player, new ChunkLeapPackets.SwapRequestPacket(
                        op, selection, level.dimension(), to.x(), to.z(), false));
                helper.startSequence().thenWaitUntil(() -> {
                    for (var message : mock.drain(Set.of(ChunkLeapPackets.SwapResultPacket.class))) {
                        var reply = (ChunkLeapPackets.SwapResultPacket) message.packet();
                        if (op.equals(reply.opId())) result[0] = reply;
                    }
                    helper.assertTrue(result[0] != null, "The three-by-two chunk swap must reply");
                }).thenExecute(() -> {
                    try {
                        helper.assertTrue(result[0].success(), "The swap must succeed: " + result[0].reasonKey());
                        helper.assertTrue(level.getBlockState(sourceBlock).isAir()
                                        && level.getBlockState(targetBlock).is(Blocks.GOLD_BLOCK),
                                "The request must exchange real blocks across the selected chunk pair");
                        for (var offset : List.of(-5, 7)) {
                            DeveloperChunkLeap.verify(helper, player, sourceBlock.south(offset), targetBlock.south(offset), () -> {
                                player.connection.getConnection().flushChannel();
                                return mock.drain(Set.of(OpenScreenPacket.class)).stream()
                                        .map(message -> (OpenScreenPacket) message.packet()).toList();
                            });
                        }
                    } finally {
                        cleanup.run();
                    }
                }).thenWaitUntil(() -> {
                    var tickets = level.getDataStorage().computeIfAbsent(TicketStorage.TYPE);
                    for (var chunks : List.of(selection.chunks(), target.chunks())) {
                        for (var chunk : chunks) {
                            helper.assertTrue(tickets.getTickets(chunk.pack()).stream()
                                            .noneMatch(ticket -> ticket.getType() == ChunkLeapTickets.MAP_VIEW.get()),
                                    "The swap preload and closed map must release tickets at " + chunk);
                        }
                    }
                }).thenSucceed();
            } catch (RuntimeException | Error failure) {
                cleanup.run();
                throw failure;
            }
        }

        private void enableChunkLeap(GameTestHelper helper, ServerPlayer player) {
            var system = AbilitySystemServer.getSystem(player);
            var skill = Skills.CHUNK_LEAP.get();
            system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.TELEPORT.get());
            system.setPlayerLevel(player.getUUID(), 5);
            system.setPlayerBaseMaxCP(player.getUUID(), 100_000);
            system.setPlayerAvailableCP(player.getUUID(), 100_000);
            system.setPlayerStatus(player.getUUID(), AbilityData.Status.NORMAL);
            system.addPlayerSkill(player, skill.getKeyString());
            if (!skill.isEnabled(player)) system.toggleSkill(player.getUUID(), skill.getKeyString());
            helper.assertTrue(skill.isEnabled(player), "The fixture must enable Chunk Leap");
        }

        private void entityMapRequest(GameTestHelper helper, ServerLevel source) {
            var target = source.getServer().getLevel(Level.END);
            if (target == null) throw new IllegalStateException("The End must exist for map teleport tests");
            var position = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 4, 1)));
            var sourceRegion = ChunkLeapRegion.ofChunks(source.dimension(), (int) Math.floor(position.x) >> 4,
                    (int) Math.floor(position.z) >> 4, 1, 1);
            var targetRegion = ChunkLeapRegion.ofChunks(target.dimension(), -1, 3, 1, 1);
            var sourceId = source.dimension().identifier().toString();
            var targetId = target.dimension().identifier().toString();
            var targetX = -4;
            var targetZ = 54;
            var mock = CapturedProgramPlayer.create(source, UUID.randomUUID(), "leap-map", position);
            var player = mock.player();
            var cow = Objects.requireNonNull(EntityTypes.COW.create(source, EntitySpawnReason.COMMAND));
            var uuid = cow.getUUID();
            var noProof = UUID.randomUUID();
            var protectedOp = UUID.randomUUID();
            var crossDimension = UUID.randomUUID();
            var sameDimension = UUID.randomUUID();
            var expired = UUID.randomUUID();
            var results = new HashMap<UUID, ChunkLeapPackets.TeleportResultPacket>();
            Runnable capture = () -> {
                for (var message : mock.drain(Set.of(ChunkLeapPackets.TeleportResultPacket.class))) {
                    var result = (ChunkLeapPackets.TeleportResultPacket) message.packet();
                    results.put(result.opId(), result);
                }
            };
            Runnable cleanup = () -> {
                EntityMotionGuard.release(cow, "chunk_leap_test");
                if (!cow.isRemoved()) cow.discard();
                var arrived = target.getEntity(uuid);
                if (arrived != null) arrived.discard();
                target.setChunkForced(-1, 3, false);
                mock.close();
            };
            helper.runAtTickTime(1990, cleanup);
            try {
                enableChunkLeap(helper, player);
                cow.setPos(position.x, position.y + 2, position.z);
                cow.setNoGravity(true);
                cow.setNoAi(true);
                helper.assertTrue(source.addFreshEntity(cow), "The cow must spawn at the source");
                ChunkSwapService.onEntityTeleport(player, ChunkLeapPackets.EntityTeleportPacket.forEntity(
                        noProof, uuid, sourceId, targetId, targetX, targetZ));
                ChunkMapViewService.onViewRequest(player, new ChunkLeapPackets.ViewRequestPacket(sourceRegion, 1, 5));
                helper.startSequence()
                        .thenWaitUntil(() -> helper.assertTrue(ChunkMapViewService.wasEntityAdvertised(player, sourceId, uuid),
                                "The real map must advertise the cow"))
                        .thenExecute(() -> {
                            EntityMotionGuard.imprison(cow, "chunk_leap_test", 40);
                            ChunkSwapService.onEntityTeleport(player, ChunkLeapPackets.EntityTeleportPacket.forEntity(
                                    protectedOp, uuid, sourceId, targetId, targetX, targetZ));
                            EntityMotionGuard.release(cow, "chunk_leap_test");
                            ChunkMapViewService.onViewRequest(player, new ChunkLeapPackets.ViewRequestPacket(targetRegion, 2, 5));
                            ChunkSwapService.onEntityTeleport(player, ChunkLeapPackets.EntityTeleportPacket.forEntity(
                                    crossDimension, uuid, sourceId, targetId, targetX, targetZ));
                        })
                        .thenWaitUntil(() -> {
                            capture.run();
                            helper.assertTrue(results.containsKey(crossDimension), "The cross-dimension request must finish");
                        })
                        .thenExecute(() -> {
                            assertEntityResult(helper, results.get(noProof), "chunk_leap.reason.entity_missing");
                            assertEntityResult(helper, results.get(protectedOp), "chunk_leap.reason.blocked");
                            assertEntityResult(helper, results.get(crossDimension), "");
                            var arrived = target.getEntity(uuid);
                            if (arrived == null || arrived == cow || source.getEntity(uuid) != null) {
                                throw helper.assertionException(Component.literal("Only the destination instance should retain the entity UUID"));
                            }
                            helper.assertTrue(arrived.blockPosition().getX() == targetX && arrived.blockPosition().getZ() == targetZ,
                                    "The cow must land at the requested destination column");
                            target.setChunkForced(-1, 3, true);
                        })
                        .thenWaitUntil(() -> helper.assertTrue(ChunkMapViewService.wasEntityAdvertised(player, targetId, uuid),
                                "The destination map must advertise the arrived cow"))
                        .thenExecute(() -> ChunkSwapService.onEntityTeleport(player, ChunkLeapPackets.EntityTeleportPacket.forEntity(
                                sameDimension, uuid, targetId, targetId, targetX - 1, targetZ)))
                        .thenWaitUntil(() -> {
                            capture.run();
                            helper.assertTrue(results.containsKey(sameDimension), "The same-dimension request must finish");
                        })
                        .thenExecute(() -> {
                            assertEntityResult(helper, results.get(sameDimension), "");
                            var current = target.getEntity(uuid);
                            helper.assertTrue(current != null && current.blockPosition().getX() == targetX - 1,
                                    "Same-dimension travel must move the cow to the new column");
                            ChunkMapViewService.onViewRelease(player, new ChunkLeapPackets.ViewReleasePacket(targetId));
                        })
                        .thenExecuteAfter(601, () -> {
                            helper.assertTrue(!ChunkMapViewService.wasEntityAdvertised(player, targetId, uuid)
                                            && target.getEntity(uuid) != null,
                                    "The proof must expire even though the entity is still live");
                            ChunkSwapService.onEntityTeleport(player, ChunkLeapPackets.EntityTeleportPacket.forEntity(
                                    expired, uuid, targetId, targetId, targetX, targetZ));
                        })
                        .thenWaitUntil(() -> {
                            capture.run();
                            helper.assertTrue(results.containsKey(expired), "The expired request must receive a result");
                        })
                        .thenExecute(() -> {
                            try {
                                assertEntityResult(helper, results.get(expired), "chunk_leap.reason.entity_missing");
                                var current = target.getEntity(uuid);
                                helper.assertTrue(current != null && current.blockPosition().getX() == targetX - 1,
                                        "The expired request must not move the cow");
                            } finally {
                                cleanup.run();
                            }
                        }).thenSucceed();
            } catch (RuntimeException | Error failure) {
                cleanup.run();
                throw failure;
            }
        }

        private void assertEntityResult(GameTestHelper helper, ChunkLeapPackets.TeleportResultPacket result, String reason) {
            helper.assertTrue(result != null && result.success() == reason.isEmpty() && reason.equals(result.reasonKey()),
                    "Expected entity result '" + reason + "', got " + (result == null ? "no reply" : result.reasonKey()));
        }

        private void endPlayerPreload(GameTestHelper helper, ServerLevel overworld) {
            var server = overworld.getServer();
            var end = server.getLevel(Level.END);
            if (end == null) {
                fail(helper, "the End must exist for the player preload test");
                return;
            }
            var owner = "chunk_leap_test:" + UUID.randomUUID();
            var playerRef = new ServerPlayer[1];
            Runnable cleanup = () -> {
                ChunkTicketLeaseManager.release(owner);
                var player = playerRef[0];
                if (player != null && server.getPlayerList().getPlayer(player.getUUID()) == player) {
                    server.getPlayerList().remove(player);
                    player.connection.getConnection().disconnect(Component.literal("Test complete"));
                }
            };
            helper.runAtTickTime(11990, cleanup);
            var loading = ChunkTicketLeaseManager.acquireAndLoad(end, owner,
                    ChunkLeapRegion.ofChunks(Level.END, -2, -6, 3, 3));
            helper.startSequence().thenWaitUntil(() -> helper.assertTrue(loading.isDone(), "End preload must finish"))
                    .thenExecute(() -> {
                        try {
                            helper.assertTrue(!loading.isCompletedExceptionally(),
                                    "End preload failed: " + loading.handle((value, failure) -> failure).join());
                            loading.join();
                            var profile = new GameProfile(UUID.randomUUID(), "leap-preload");
                            var cookie = CommonListenerCookie.createInitial(profile, false);
                            var player = new ServerPlayer(server, overworld, profile, cookie.clientInformation());
                            var connection = new Connection(PacketFlow.SERVERBOUND);
                            new EmbeddedChannel(connection);
                            playerRef[0] = player;
                            server.getPlayerList().placeNewPlayer(connection, player, cookie);
                            player.connection.markClientLoaded();
                            player.setNoGravity(true);
                            verifyOrdinaryEntityArrival(helper, overworld, end, player.position());
                            helper.assertTrue(TeleportSync.teleportInstantly(player, end,
                                            new Vec3(-1.5, 80.0, -70.5), 0.0f, 0.0f),
                                    "preloaded player teleport to the End must succeed");
                            player.connection.markClientLoaded();
                            ChunkTicketLeaseManager.release(owner);
                        } catch (RuntimeException | Error failure) {
                            cleanup.run();
                            throw failure;
                        }
                    })
                    .thenExecuteAfter(40, () -> {
                        try {
                            helper.assertTrue(playerRef[0].level() == end && !playerRef[0].isRemoved(),
                                    "player must remain in the End after subsequent world ticks");
                        } finally {
                            cleanup.run();
                        }
                    }).thenSucceed();
        }

        private void verifyOrdinaryEntityArrival(GameTestHelper helper, ServerLevel source, ServerLevel target, Vec3 origin) {
            var cow = EntityTypes.COW.create(source, EntitySpawnReason.COMMAND);
            if (cow == null) throw new IllegalStateException("Could not create the test entity");
            cow.setPos(origin.x, origin.y + 3, origin.z);
            cow.setNoGravity(true);
            helper.assertTrue(source.addFreshEntity(cow), "The source must admit the cow");
            var uuid = cow.getUUID();
            Entity arrived = null;
            try {
                var desired = new Vec3(-1.5, 100, -70.5);
                var safe = TeleportSafety.findSafe(cow, target, desired);
                helper.assertTrue(safe != null, "The preloaded End must offer a clear test position");
                arrived = TeleportSync.teleportInstantlyAndResolve(cow, target, Objects.requireNonNull(safe));
                helper.assertTrue(arrived != null && arrived != cow && arrived.level() == target
                                && uuid.equals(arrived.getUUID()) && arrived.position().distanceToSqr(safe) < 1.0e-8,
                        "An ordinary entity must arrive in the new level with its original UUID");
                helper.assertTrue(!TeleportEntityLookup.owns(source, uuid)
                                && TeleportEntityLookup.near(target, uuid, safe) == arrived,
                        "Cross-dimension travel must leave exactly one live instance");
                var again = TeleportSync.teleportInstantlyAndResolve(Objects.requireNonNull(arrived), target, safe.add(0, 2, 0));
                helper.assertTrue(again == arrived, "Same-dimension travel must retain the admitted instance");
            } finally {
                if (arrived != null && !arrived.isRemoved()) arrived.discard();
                if (!cow.isRemoved()) cow.discard();
            }
        }

        private void crossDimensionLight(GameTestHelper helper, ServerLevel overworld) {
            var nether = overworld.getServer().getLevel(Level.NETHER);
            if (nether == null) {
                fail(helper, "the Nether must exist for a cross-dimension swap");
                return;
            }
            var sourceChunkX = CROSS_DIMENSION_SOURCE_CHUNK_X;
            var targetChunkX = CROSS_DIMENSION_TARGET_CHUNK_X;
            overworld.setChunkForced(sourceChunkX, CHUNK_A_Z, true);
            nether.setChunkForced(targetChunkX, CHUNK_A_Z, true);
            helper.runAtTickTime(390, () -> releaseAcrossLevels(overworld, nether, targetChunkX));

            helper.runAfterDelay(2, () -> {
                var chunkA = overworld.getChunkSource().getChunkNow(sourceChunkX, CHUNK_A_Z);
                var chunkB = nether.getChunkSource().getChunkNow(targetChunkX, CHUNK_A_Z);
                if (chunkA == null || chunkB == null) {
                    releaseAcrossLevels(overworld, nether, targetChunkX);
                    fail(helper, "both cross-dimension chunks must be loaded before the swap");
                    return;
                }

                var band = ChunkVerticalBand.overlap(overworld, nether);
                var sectionY = Integer.MIN_VALUE;
                for (var candidate = band.maxSectionY(); candidate >= band.minSectionY(); candidate--) {
                    var indexA = ChunkVerticalBand.sectionIndex(overworld, candidate);
                    var indexB = ChunkVerticalBand.sectionIndex(nether, candidate);
                    if (indexA >= 0 && indexA < chunkA.getSections().length
                            && indexB >= 0 && indexB < chunkB.getSections().length
                            && chunkA.getSection(indexA).hasOnlyAir() && chunkB.getSection(indexB).hasOnlyAir()) {
                        sectionY = candidate;
                        break;
                    }
                }
                if (sectionY == Integer.MIN_VALUE) {
                    releaseAcrossLevels(overworld, nether, targetChunkX);
                    fail(helper, "the test chunks must share an empty section");
                    return;
                }

                var markerY = (sectionY << 4) + 8;
                var sourceMarker = new BlockPos((sourceChunkX << 4) + 8, markerY, (CHUNK_A_Z << 4) + 8);
                var targetMarker = new BlockPos((targetChunkX << 4) + 8, markerY, (CHUNK_A_Z << 4) + 8);
                nether.setBlock(targetMarker, Blocks.GLOWSTONE.defaultBlockState(), 3);
                var belowBand = sourceMarker.atY(band.minBlockY() - 1);
                overworld.setBlock(belowBand, Blocks.CHEST.defaultBlockState(), 3);
                var untouched = (ChestBlockEntity) Objects.requireNonNull(overworld.getBlockEntity(belowBand));
                untouched.setItem(0, new ItemStack(Items.APPLE, 4));

                var selectedSectionY = sectionY;
                helper.runAfterDelay(10, () -> {
                    helper.assertTrue(chunkA.getSection(ChunkVerticalBand.sectionIndex(overworld, selectedSectionY))
                                    .hasOnlyAir(),
                            "the source section must still be empty before the direct exchange");
                    helper.assertFalse(chunkB.getSection(ChunkVerticalBand.sectionIndex(nether, selectedSectionY))
                                    .hasOnlyAir(),
                            "the glowstone must make the target section non-empty before the direct exchange");

                    var regionA = ChunkLeapRegion.ofChunks(
                            overworld.dimension(), sourceChunkX, CHUNK_A_Z, 1, 1);
                    var regionB = ChunkLeapRegion.ofChunks(
                            nether.dimension(), targetChunkX, CHUNK_A_Z, 1, 1);
                    var result = ChunkRegionSwap.applyAcrossLevels(
                            overworld, chunkA, nether, chunkB, regionA, regionB, false);

                    helper.assertTrue(overworld.getBlockState(sourceMarker).is(Blocks.GLOWSTONE),
                            "the non-empty Nether section must move into the empty Overworld section");
                    helper.assertTrue(nether.getBlockState(targetMarker).isAir(),
                            "the Nether target must receive the empty Overworld section");
                    helper.assertTrue(overworld.getBlockEntity(belowBand) == untouched && !untouched.isRemoved()
                                    && untouched.getItem(0).getCount() == 4,
                            "block entities outside the exchanged band must not be detached");
                    helper.succeedWhen(() -> {
                        helper.assertTrue(result.lightingTask().isDone(),
                                "both exchanged chunks must finish relighting");
                        result.lightingTask().join();
                        helper.assertTrue(chunkA.isLightCorrect(),
                                "the relit Overworld chunk must be marked light-correct");
                        helper.assertTrue(chunkB.isLightCorrect(),
                                "the relit Nether chunk must be marked light-correct");
                        releaseAcrossLevels(overworld, nether, targetChunkX);
                    });
                });
            });
        }

        private static void releaseAcrossLevels(ServerLevel overworld, ServerLevel nether, int targetChunkX) {
            overworld.setChunkForced(CROSS_DIMENSION_SOURCE_CHUNK_X, CHUNK_A_Z, false);
            nether.setChunkForced(targetChunkX, CHUNK_A_Z, false);
        }

        private static void release(ServerLevel level, int chunkAX, int chunkBX) {
            level.setChunkForced(chunkAX, CHUNK_A_Z, false);
            level.setChunkForced(chunkBX, CHUNK_A_Z, false);
        }

        /** Plants a distinct block plus a filled chest in each chunk and verifies a true round trip. */
        private void roundTrip(GameTestHelper helper, ServerLevel level, LevelChunk chunkA, LevelChunk chunkB,
                               BlockPos posA, BlockPos posB, int chunkAX, int chunkBX) {
            level.setBlock(posA, Blocks.DIAMOND_BLOCK.defaultBlockState(), 3);
            level.setBlock(posB, Blocks.GOLD_BLOCK.defaultBlockState(), 3);
            var chestPos = posA.offset(1, 0, 0);
            level.setBlock(chestPos, Blocks.CHEST.defaultBlockState(), 3);
            if (!(level.getBlockEntity(chestPos) instanceof ChestBlockEntity chest)) {
                fail(helper, "the planted chest must exist before swapping");
                return;
            }
            chest.setItem(0, new ItemStack(Items.APPLE, 7));

            var regionA = ChunkLeapRegion.ofChunks(level.dimension(), chunkAX, CHUNK_A_Z, 1, 1);
            var regionB = ChunkLeapRegion.ofChunks(level.dimension(), chunkBX, CHUNK_A_Z, 1, 1);

            ChunkRegionSwap.apply(level, chunkA, chunkB, regionA, regionB, false);

            helper.assertTrue(level.getBlockState(posA).is(Blocks.GOLD_BLOCK),
                    "chunk A must now hold chunk B's gold block");
            helper.assertTrue(level.getBlockState(posB).is(Blocks.DIAMOND_BLOCK),
                    "chunk B must now hold chunk A's diamond block");

            // The chest travels with its chunk, contents intact, at the relocated coordinates.
            var movedChestPos = chestPos.offset(16, 0, 0);
            helper.assertTrue(level.getBlockState(movedChestPos).is(Blocks.CHEST),
                    "the chest must travel with its chunk");
            if (level.getBlockEntity(movedChestPos) instanceof ChestBlockEntity movedChest) {
                helper.assertTrue(movedChest.getItem(0).is(Items.APPLE) && movedChest.getItem(0).getCount() == 7,
                        "the chest must keep its exact contents after moving");
            } else {
                fail(helper, "the chest block entity must be rebuilt at its new coordinates");
                return;
            }

            // Swap back: the world must be exactly as it was.
            ChunkRegionSwap.apply(level, chunkA, chunkB, regionA, regionB, false);
            helper.assertTrue(level.getBlockState(posA).is(Blocks.DIAMOND_BLOCK),
                    "a second swap must restore the diamond block");
            helper.assertTrue(level.getBlockState(posB).is(Blocks.GOLD_BLOCK),
                    "a second swap must restore the gold block");
            helper.assertTrue(level.getBlockState(chestPos).is(Blocks.CHEST),
                    "the chest must return to its original chunk");
            if (level.getBlockEntity(chestPos) instanceof ChestBlockEntity restored) {
                helper.assertTrue(restored.getItem(0).is(Items.APPLE) && restored.getItem(0).getCount() == 7,
                        "the returned chest must keep its original contents");
            } else {
                fail(helper, "the chest must be rebuilt back at its original coordinates");
                return;
            }
            helper.succeed();
        }

        /**
         * Plants a block, serialises the containing section, reads it back, and checks the block
         * survived — the primitive the cross-dimension path is built on.
         *
         * <p>The same section is written and read in place, so the block must be identical afterwards;
         * if the palette or storage round-trip were lossy, the block would change or vanish.
         */
        private void sectionByteRoundTrip(GameTestHelper helper, ServerLevel level, LevelChunk chunk,
                                          BlockPos pos) {
            level.setBlock(pos, Blocks.EMERALD_BLOCK.defaultBlockState(), 3);
            var before = level.getBlockState(pos);
            helper.assertTrue(before.is(Blocks.EMERALD_BLOCK),
                    "the planted emerald block must exist before the round trip");

            var sectionIndex = chunk.getSectionIndex(pos.getY());
            var section = chunk.getSection(sectionIndex);

            var buffer = new FriendlyByteBuf(Unpooled.buffer(8192));
            try {
                section.write(buffer);
                var written = buffer.readableBytes();
                helper.assertTrue(written > 0, "a section must serialise to a non-empty payload");
                buffer.readerIndex(0);
                section.read(buffer);
                section.recalcBlockCounts();
            } finally {
                buffer.release();
            }

            var after = level.getBlockState(pos);
            helper.assertTrue(after.is(Blocks.EMERALD_BLOCK),
                    "the block must survive a section write/read round trip (found " + after + ")");
            helper.succeed();
        }

        private static void fail(GameTestHelper helper, String message) {
            helper.assertTrue(false, message);
        }

        @Override
        public @NonNull MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        protected @NonNull MutableComponent typeDescription() {
            return Component.literal("Chunk leap swap: " + scenario.name().toLowerCase(Locale.ROOT));
        }
    }
}
