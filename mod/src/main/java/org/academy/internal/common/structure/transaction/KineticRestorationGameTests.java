package org.academy.internal.common.structure.transaction;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.structure.StructureCaptureRequest;
import org.academy.api.common.structure.StructureDynamics;
import org.academy.api.common.structure.StructureRef;
import org.academy.api.common.structure.StructureTransactions;
import org.academy.internal.common.structure.StructureBackendRouter;
import org.academy.internal.common.structure.upgrade.lifecycle.LiveStructureProvenance;
import org.academy.internal.common.structure.upgrade.lifecycle.SkillStructureRestoration;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@EventBusSubscriber
public final class KineticRestorationGameTests extends GameTestInstance {
    private static final Identifier TYPE = AcademyCraft.academy("kinetic_restoration");
    private static final MapCodec<KineticRestorationGameTests> CODEC =
            TestData.CODEC.xmap(KineticRestorationGameTests::new, KineticRestorationGameTests::info);

    private KineticRestorationGameTests(TestData<Holder<TestEnvironmentDefinition<?>>> info) {
        super(info);
    }

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(TYPE, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(TYPE, new KineticRestorationGameTests(new TestData<>(environment, Level.OVERWORLD, Identifier.withDefaultNamespace("empty"),
                2400, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    @Override
    public MapCodec<? extends GameTestInstance> codec() {
        return CODEC;
    }

    @Override
    protected MutableComponent typeDescription() {
        return Component.literal("Kinetic throw automatic restoration and chunk reload");
    }

    @Override
    public void run(GameTestHelper helper) {
        var sequence = helper.startSequence();
        for (var unload : List.of(false, true)) {
            var scenario = new Scenario(helper, unload ? 552 : 520);
            helper.runAtTickTime(2390, scenario::release);
            sequence.thenExecute(scenario::load)
                    .thenExecuteAfter(10, scenario::capture)
                    .thenWaitUntil(scenario::captured)
                    .thenExecute(scenario::launch);
            if (unload) {
                sequence.thenExecuteAfter(5, scenario::release)
                        .thenWaitUntil(scenario::unloaded)
                        .thenExecuteAfter(120, scenario::returnToChunk);
            }
            sequence.thenWaitUntil(scenario::restored)
                    .thenExecute(scenario::verify)
                    .thenExecute(scenario::release)
                    .thenWaitUntil(scenario::unloaded)
                    .thenExecute(scenario::load)
                    .thenExecuteAfter(140, scenario::verify)
                    .thenExecute(scenario::release);
        }
        sequence.thenSucceed();
    }

    private static final class Scenario {
        private final GameTestHelper helper;
        private final ServerLevel level;
        private final int chunk;
        private final BlockPos center;
        private @Nullable UUID transaction;
        private @Nullable StructureRef reference;

        private Scenario(GameTestHelper helper, int chunk) {
            this.helper = helper;
            this.level = helper.getLevel();
            this.chunk = chunk;
            center = new BlockPos(chunk * 16 + 7, 80, chunk * 16 + 7);
        }

        private void load() {
            level.setChunkForced(chunk, chunk, true);
        }

        private void release() {
            level.setChunkForced(chunk, chunk, false);
        }

        private void unloaded() {
            helper.assertTrue(level.getChunkSource().getChunkNow(chunk, chunk) == null,
                    "Host chunk still loaded: " + SkillStructureRestoration.detail(level.getServer(), Objects.requireNonNull(reference)));
        }

        private void returnToChunk() {
            unloaded();
            AcademyCraft.LOGGER.info("Returning to unloaded chunk {}: {}", chunk,
                    SkillStructureRestoration.detail(level.getServer(), Objects.requireNonNull(reference)));
            load();
        }

        private void capture() {
            for (var pos : BlockPos.betweenClosed(center.offset(-6, -1, -6), center.offset(6, -1, 6))) {
                level.setBlock(pos, Blocks.GLOWSTONE.defaultBlockState(), 2);
            }
            var seed = center.above(2);
            level.setBlock(seed, Blocks.IRON_BLOCK.defaultBlockState(), 2);
            level.setBlock(seed.east(), Blocks.CHEST.defaultBlockState(), 2);
            var chest = (ChestBlockEntity) Objects.requireNonNull(level.getBlockEntity(seed.east()));
            chest.setItem(0, new ItemStack(Items.DIAMOND, 19));
            var request = new StructureCaptureRequest(List.of(seed, seed.east()), 8, 8, StructureCaptureRequest.ALLOW, true)
                    .withSkillCreation(UUID.randomUUID(), AcademyCraft.academy("kinetic_throw"));
            var capture = StructureTransactions.capture(level, request);
            helper.assertTrue(capture.pending() || capture.succeeded(), "Physical capture rejected: " + capture);
            transaction = capture.transactionId();
        }

        private void captured() {
            var result = StructureTransactions.poll(level.getServer(), Objects.requireNonNull(transaction)).orElseThrow();
            helper.assertTrue(!result.pending(), "Capture pending");
            if (!result.succeeded()) throw new IllegalStateException("Capture failed: " + result);
            reference = result.structure().orElseThrow();
            helper.assertTrue(StructureDynamics.motion(level, reference).isPresent(), "Body not active");
        }

        private void launch() {
            var seed = center.above(2);
            helper.assertTrue(level.isEmptyBlock(seed) && level.isEmptyBlock(seed.east()), "Source not cleared");
            var structure = Objects.requireNonNull(reference);
            helper.assertTrue(LiveStructureProvenance.metadata(level.getServer(), structure).isPresent(), "Missing skill mark");
            helper.assertTrue(StructureBackendRouter.launch(level, structure, new Vec3(1, 0, 0), 3), "Launch rejected");
            AcademyCraft.LOGGER.info("Kinetic restoration launched {} at {}", structure, center);
        }

        private void restored() {
            var server = level.getServer();
            var structure = Objects.requireNonNull(reference);
            helper.assertTrue(LiveStructureProvenance.metadata(server, structure).isEmpty(),
                    "Still waiting for " + structure.backend() + ": " + SkillStructureRestoration.detail(server, structure));
        }

        private void verify() {
            var server = level.getServer();
            var structure = Objects.requireNonNull(reference);
            helper.assertTrue(LiveStructureProvenance.liveReference(server, structure).isEmpty(), "Physical body survived");
            int iron = 0;
            int chests = 0;
            for (var pos : BlockPos.betweenClosed(center.offset(-7, 0, -7), center.offset(8, 5, 8))) {
                if (level.getBlockState(pos).is(Blocks.IRON_BLOCK)) iron++;
                if (!(level.getBlockEntity(pos) instanceof ChestBlockEntity chest)) continue;
                chests++;
                helper.assertTrue(chest.getItem(0).is(Items.DIAMOND) && chest.countItem(Items.DIAMOND) == 19,
                        "Restored chest inventory changed");
            }
            helper.assertTrue(iron == 1 && chests == 1, "Wrong restored counts: " + iron + " iron, " + chests + " chests");
            helper.assertTrue(level.getEntitiesOfClass(ItemEntity.class, new AABB(center).inflate(9)).isEmpty(),
                    "Restoration leaked item drops");
            AcademyCraft.LOGGER.info("Kinetic restoration verified {} at {}: {}", structure.backend(), center,
                    SkillStructureRestoration.statistics(server));
        }
    }
}
