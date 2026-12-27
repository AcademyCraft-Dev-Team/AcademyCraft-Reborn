package org.academy.internal.common.ability.accelerator.skills.lv2.dirstrike;

import java.util.Collection;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import org.academy.AcademyCraft;
import org.academy.api.common.gametest.GameTestData;

import java.util.List;

@GameTestHolder("academy")
public final class DirStrikeGameTests extends GameTestData.Instance {

    private DirStrikeGameTests(GameTestData info) {
        super(info);
    }

    @GameTestGenerator
    public static Collection<TestFunction> gameTests() {
        return GameTestData.suite(DirStrikeGameTests::registerTests);
    }

    private static void registerTests(GameTestData.Suite event) {
        var id = AcademyCraft.academy("dir_strike_surface");
        var environment = event.registerEnvironment(id);
        event.registerTest(id, new DirStrikeGameTests(GameTestData.of(environment, ResourceLocation.withDefaultNamespace("empty"),
                40, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    @Override
    public void run(GameTestHelper helper) {
        var ground = new BlockPos(4, 3, 4);
        var origin = helper.absolutePos(ground);
        helper.setBlock(ground, Blocks.GRASS_BLOCK);
        for (var cover : List.of(Blocks.DANDELION, Blocks.SHORT_GRASS, Blocks.PINK_PETALS, Blocks.FERN)) {
            helper.setBlock(ground.above(), cover);
            helper.assertBlockPresent(cover, ground.above());
            if (!origin.equals(DirStrike.findSurface(helper.getLevel(), origin, 0, 0))) {
                helper.fail("Expected the grass block under " + cover);
            }
        }
        helper.setBlock(ground.above(), Blocks.STONE);
        if (!origin.above().equals(DirStrike.findSurface(helper.getLevel(), origin, 0, 0))) {
            helper.fail("Expected the solid upper surface");
        }
        helper.setBlock(ground.above(), Blocks.DANDELION);
        helper.setBlock(ground.east(), Blocks.STONE);
        helper.setBlock(ground.east().above(2), Blocks.GLOWSTONE);
        helper.succeedWhen(() -> {
            var level = helper.getLevel();
            var buried = level.getBrightness(LightLayer.BLOCK, origin.east());
            var exposed = level.getBrightness(LightLayer.BLOCK, DirStrike.liftedLightPosition(origin).east());
            helper.assertTrue(buried == 0, "Buried side must be dark");
            helper.assertTrue(exposed == 14, "Lifted side must sample light level 14");
        });
    }

}
