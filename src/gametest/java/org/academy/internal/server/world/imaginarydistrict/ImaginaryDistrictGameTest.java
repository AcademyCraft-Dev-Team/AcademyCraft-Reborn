package org.academy.internal.server.world.imaginarydistrict;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.level.block.entity.HibernationPodBlockEntity;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class ImaginaryDistrictGameTest {
    private static final Identifier ID = AcademyCraft.academy("imaginary_district_templates");

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, ID, () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTest(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(ID, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(ID, new Instance(new TestData<>(environment, Identifier.withDefaultNamespace("empty"),
                160, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    public static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);

        public Instance(TestData<net.minecraft.core.Holder<TestEnvironmentDefinition<?>>> data) {
            super(data);
        }

        @Override
        public MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        protected MutableComponent typeDescription() {
            return Component.literal("Imaginary District template placement and hibernation pods");
        }

        @Override
        public void run(GameTestHelper helper) {
            var level = helper.getLevel();
            verifyLocate(helper, level);
            var rotations = EnumSet.noneOf(Rotation.class);
            var required = EnumSet.allOf(ImaginaryDistrictLayout.Module.class);
            HibernationPodBlockEntity opened = null;
            for (long sample = 0; sample < 256 && (rotations.size() < Rotation.values().length || !required.isEmpty()); sample++) {
                long seed = sample * 0x9E3779B97F4A7C15L;
                var base = new BlockPos(16384 + rotations.size() * 256 + required.size() * 1280, 80, 16384);
                var plan = ImaginaryDistrictLayout.plan(base, seed);
                boolean newRotation = rotations.add(plan.pieces().getFirst().rotation());
                boolean newModule = required.removeAll(plan.pieces().stream().map(ImaginaryDistrictLayout.Piece::module).toList());
                if (!newRotation && !newModule) continue;

                helper.assertTrue(ImaginaryDistrictPlacement.place(level, plan), "Templates must place for seed " + seed);
                helper.assertTrue(plan.pods().size() == 2 || plan.pods().size() == 3, "A ruin has two or three pods");
                helper.assertTrue(plan.pods().stream().distinct().count() == plan.pods().size(), "Each pod uses its own socket");
                var entrance = plan.pieces().getFirst();
                helper.assertTrue(ImaginaryDistrictAnchor.safeLanding(level, entrance.at(0, 1, 3)), "Entry has a standing platform");
                var last = plan.pieces().getFirst();
                for (var piece : plan.pieces().subList(1, plan.pieces().size())) {
                    if (piece.module() == ImaginaryDistrictLayout.Module.OBSERVATION
                            || piece.module() == ImaginaryDistrictLayout.Module.MAINTENANCE) {
                        for (int y = 1; y <= 3; y++) {
                            helper.assertTrue(level.getBlockState(piece.at(0, y, 0)).isAir(), "Branch opening must be clear");
                            helper.assertTrue(level.getBlockState(piece.at(0, y, -1)).isAir(), "Branch joins its passage");
                        }
                        continue;
                    }
                    for (int y = 1; y <= 3; y++) {
                        helper.assertTrue(level.getBlockState(piece.at(0, y, 0)).isAir(), "Main connection must be clear");
                        helper.assertTrue(level.getBlockState(last.at(0, y + last.module().rise, last.module().length - 1)).isAir(),
                                "Outgoing opening must meet incoming height");
                    }
                    last = piece;
                }
                for (BlockPos pos : plan.pods()) {
                    var main = level.getBlockEntity(pos);
                    helper.assertTrue(main instanceof HibernationPodBlockEntity, "Socket must contain a pod");
                    var pod = (HibernationPodBlockEntity) main;
                    for (int part = 0; part < 3; part++) {
                        var segment = (HibernationPodBlockEntity) level.getBlockEntity(pos.above(part));
                        helper.assertTrue(segment != null && segment.mainEntity() == pod, "Every subject resolves to its main pod");
                    }
                    helper.assertTrue(pod.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING) == plan.podFacing(),
                            "Pod faces the aisle after rotation");
                    helper.assertTrue(ImaginaryDistrictAnchor.safeLanding(level, pos.relative(plan.podFacing(), 2)),
                            "Sister has a clear walk-out aisle");
                    if (opened == null) {
                        level.setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, true);
                        helper.assertTrue(pod.tryOpen(null), "A new pod opens");
                        helper.assertTrue(!pod.tryOpen(null), "A second click cannot spawn another Sister");
                        opened = pod;
                    }
                }
            }
            helper.assertTrue(rotations.size() == Rotation.values().length && required.isEmpty(), "All modules and rotations exercised");
            var pod = opened;
            helper.assertTrue(pod != null, "A pod was opened");
            var pos = pod.getBlockPos();
            helper.runAfterDelay(HibernationPodBlockEntity.OPENING_TICKS + 3, () -> {
                helper.assertTrue(pod.openPhase() == HibernationPodBlockEntity.OpenPhase.OPENED, "The pod finishes the opening animation");
                var sisters = level.getEntitiesOfClass(MisakaSisterEntity.class, new AABB(pos).inflate(5));
                level.setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, false);
                helper.assertTrue(sisters.size() == 1 && !sisters.getFirst().isInvisible(), "Exactly one visible Sister walks out");
                helper.succeed();
            });
        }

        private static void verifyLocate(GameTestHelper helper, ServerLevel level) {
            var near = placeAnchor(level, new BlockPos(8198, 80, 8198));
            var far = placeAnchor(level, new BlockPos(8230, 80, 8198));
            ImaginaryDistrictData.get(level.getServer()).index(near);
            ImaginaryDistrictLocate.onChunkLoad(new ChunkEvent.Load(level.getChunkAt(far.wall()), false));

            var source = level.getServer().createCommandSourceStack()
                    .withLevel(level).withPosition(Vec3.atBottomCenterOf(near.landing().north(4))).withSuppressedOutput();
            var dispatcher = level.getServer().getCommands().getDispatcher();
            String command = "locate structure academy:imaginary_district";
            try {
                helper.assertTrue(dispatcher.execute(command, source) == 4, "Locate finds an old visited ruin");
                level.setBlockAndUpdate(near.landing(), Blocks.STONE.defaultBlockState());
                helper.assertTrue(far.landing().equals(ImaginaryDistrictLocate.find(level, near.landing())),
                        "Locate skips a blocked entrance and finds an indexed legacy chunk");
                helper.assertTrue(dispatcher.execute(command, source) == 32, "Locate reports the real cave landing distance");
            } catch (CommandSyntaxException failure) {
                throw new IllegalStateException("Unable to execute the vanilla locate command", failure);
            }
            try {
                dispatcher.execute(command, source.withPermission(PermissionSet.NO_PERMISSIONS));
                helper.fail("Locate must retain the vanilla gamemaster permission");
            } catch (CommandSyntaxException expected) {
                // Brigadier hides the root command for this permission set.
            }
            helper.assertTrue(ImaginaryDistrictLocate.find(level.getServer().getLevel(Level.NETHER), near.landing()) == null,
                    "The Nether cannot return an Overworld entrance");
        }

        private static ImaginaryDistrictAnchor placeAnchor(ServerLevel level, BlockPos wall) {
            for (int x = -1; x <= 1; x++) {
                for (int y = 0; y <= 2; y++) {
                    level.setBlockAndUpdate(wall.offset(x, y, 0), Blocks.STONE.defaultBlockState());
                    level.setBlockAndUpdate(wall.offset(x, y, -1), Blocks.AIR.defaultBlockState());
                }
            }
            level.setBlockAndUpdate(wall.north().below(), Blocks.STONE.defaultBlockState());
            var anchor = new ImaginaryDistrictAnchor(wall, Direction.NORTH, 17);
            level.getChunkAt(wall).setData(AttachmentTypes.IMAGINARY_DISTRICT_ANCHOR, Optional.of(anchor));
            return anchor;
        }
    }
}
