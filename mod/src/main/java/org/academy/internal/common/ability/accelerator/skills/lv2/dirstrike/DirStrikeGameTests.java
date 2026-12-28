package org.academy.internal.common.ability.accelerator.skills.lv2.dirstrike;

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
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.gametest.GameTestData;

import java.util.List;
import java.util.Objects;

@EventBusSubscriber
public final class DirStrikeGameTests extends GameTestInstance {
    private static final MapCodec<DirStrikeGameTests> CODEC = TestData.CODEC.xmap(DirStrikeGameTests::new, DirStrikeGameTests::info);

    private DirStrikeGameTests(TestData<Holder<TestEnvironmentDefinition<?>>> info) {
        super(info);
    }

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, AcademyCraft.academy("dir_strike_surface_test"), () -> CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        var id = AcademyCraft.academy("dir_strike_surface");
        var environment = event.registerEnvironment(id, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(id, new DirStrikeGameTests(GameTestData.of(environment, Identifier.withDefaultNamespace("empty"),
                40, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    @Override
    public void run(GameTestHelper helper) {
        var ground = new BlockPos(4, 3, 4);
        var origin = helper.absolutePos(ground);
        helper.setBlock(ground, Blocks.GRASS_BLOCK);
        for (var cover : List.of(Blocks.LEAF_LITTER, Blocks.SHORT_GRASS, Blocks.PINK_PETALS, Blocks.FERN)) {
            helper.setBlock(ground.above(), cover);
            helper.assertBlockPresent(cover, ground.above());
            if (!Objects.equals(origin, DirStrike.findSurface(helper.getLevel(), origin, 0, 0))) {
                helper.fail(Component.literal("Expected the grass block under " + cover));
            }
        }
        helper.setBlock(ground.above(), Blocks.STONE);
        if (!Objects.equals(origin.above(), DirStrike.findSurface(helper.getLevel(), origin, 0, 0))) {
            helper.fail(Component.literal("Expected the solid upper surface"));
        }
        helper.setBlock(ground.above(), Blocks.LEAF_LITTER);
        helper.setBlock(ground.east(), Blocks.STONE);
        helper.setBlock(ground.east().above(2), Blocks.GLOWSTONE);
        helper.succeedWhen(() -> {
            var level = helper.getLevel();
            var buried = LightCoordsUtil.getLightCoords(level, origin.east());
            var exposed = LightCoordsUtil.getLightCoords(level, DirStrike.liftedLightPosition(origin).east());
            helper.assertTrue(LightCoordsUtil.smoothBlock(buried) == 0, "Buried side must be dark");
            helper.assertTrue(LightCoordsUtil.smoothBlock(exposed) == 224, "Lifted side must sample light level 14");
        });
    }

    @Override
    public MapCodec<? extends GameTestInstance> codec() {
        return CODEC;
    }

    @Override
    protected MutableComponent typeDescription() {
        return Component.literal("DirStrike ground cover");
    }
}
