package org.academy.internal.server.world.imaginarydistrict;

import net.minecraft.server.level.ServerLevel;
import java.util.Collection;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.gametest.framework.GameTestGenerator;
import org.academy.api.common.gametest.GameTestData;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.neoforged.neoforge.event.EventHooks;
import org.academy.AcademyCraft;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.world.ChunkSections;
import org.academy.internal.common.world.level.block.ImaginaryDistrictPhase;
import org.academy.internal.common.world.level.levelgen.structure.ImaginaryDistrictFragmentChunk;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@GameTestHolder("academy")
public final class ImaginaryDistrictExplosionGameTests {
    private static final ResourceLocation ID = AcademyCraft.academy("imaginary_district_explosion");

    private ImaginaryDistrictExplosionGameTests() {}

    @GameTestGenerator
    public static Collection<TestFunction> gameTests() {
        return GameTestData.suite(ImaginaryDistrictExplosionGameTests::registerTests);
    }

    private static void registerTests(GameTestData.Suite event) {
        var environment = event.registerEnvironment(ID);
        var data = GameTestData.of(environment, ResourceLocation.withDefaultNamespace("empty"),
                40, 0, true, Rotation.NONE, false, 1, 1, false, 16);
        event.registerTest(ID, new Instance(data));
    }

    private static void verifyLaboratory(GameTestHelper helper) {
        var level = helper.getLevel();
        var pickaxe = new ItemStack(Items.DIAMOND_PICKAXE);
        var phased = org.academy.internal.common.world.level.block.Blocks.PHASED_IRON.get();
        helper.assertTrue(pickaxe.isCorrectToolForDrops(phased.defaultBlockState()), "Phase iron must be mineable");
        var laboratory = org.academy.internal.common.world.level.block.Blocks.BLOCKS.getEntries().stream()
                .filter(block -> block.getId().getPath().startsWith("laboratory_")).toList();
        helper.assertValueEqual(laboratory.size(), 9, "Laboratory block count");
        for (var entry : laboratory) {
            var block = entry.get();
            var id = entry.getId();
            helper.assertTrue(block.asItem() instanceof BlockItem item && item.getBlock() == block, "Missing item for " + id);
            helper.assertTrue(pickaxe.isCorrectToolForDrops(block.defaultBlockState()), "Wrong tool for " + id);
            helper.assertTrue(level.getRecipeManager().byKey(id).isPresent(), "Missing recipe for " + id);
            var category = id.getPath().equals("laboratory_metal_trapdoor") ? "redstone" : "building_blocks";
            var advancement = level.getServer().getAdvancements().get(id.withPrefix("recipes/" + category + "/"));
            helper.assertTrue(advancement != null && advancement.value().rewards().recipes().contains(id),
                    "Missing recipe unlock for " + id);
        }
    }

    private static void detonate(ServerLevel level, Explosion explosion, List<BlockPos> targets) {
        explosion.getToBlow().clear();
        explosion.getToBlow().addAll(targets);
        EventHooks.onExplosionDetonate(level, explosion, new ArrayList<>(), 8.0);
    }

    private static void verifySectionCopy(GameTestHelper helper, LevelChunkSection section) {
        var wire = Blocks.REDSTONE_WIRE.defaultBlockState();
        var states = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, wire, PalettedContainer.Strategy.SECTION_STATES);
        for (int power = 1; power < 16; power++) {
            states.set(power, 0, 0, wire.setValue(RedStoneWireBlock.POWER, power));
        }
        var original = new LevelChunkSection(states, section.getBiomes());
        var size = states.getSerializedSize();
        var masked = ChunkSections.copy(original);
        masked.setBlockState(0, 0, 0, Blocks.AIR.defaultBlockState());
        helper.assertTrue(masked.getBlockState(0, 0, 0).isAir(), "Mask could not grow a full section palette");
        helper.assertTrue(states.getSerializedSize() == size && original.getBlockState(0, 0, 0) == wire,
                "Mask resized the live chunk palette");
        for (int power = 1; power < 16; power++) {
            helper.assertTrue(masked.getBlockState(power, 0, 0) == states.get(power, 0, 0), "Mask changed another block");
        }
    }

    private static void verify(GameTestHelper helper) {
        var level = helper.getLevel();
        verifyLaboratory(helper);
        var template = helper.absolutePos(new BlockPos(2, 1, 2));
        var visible = template.above();
        var pool = template.above(2);
        var iron = template.above(3);
        var field = template.above(4);
        var normal = template.above(5);
        var phaseIron = org.academy.internal.common.world.level.block.Blocks.PHASED_IRON.get();
        var phaseField = org.academy.internal.common.world.level.block.Blocks.INERT_AIM_DIFFUSION_FIELD.get();
        var chunk = level.getChunkAt(template);
        verifySectionCopy(helper, chunk.getSection(chunk.getSectionIndex(template.getY())));
        var templates = AttachmentTypes.IMAGINARY_DISTRICT_TEMPLATE_BLOCKS.get();
        var fragments = AttachmentTypes.IMAGINARY_DISTRICT_FRAGMENT.get();
        var oldTemplates = chunk.getExistingDataOrNull(templates);
        var oldFragment = chunk.getExistingDataOrNull(fragments);
        var explosion = new Explosion(level, null, template.getX() + 0.5, template.getY() + 0.5, template.getZ() + 0.5, 4.0F, false,
                Explosion.BlockInteraction.DESTROY);
        var protectedBlocks = List.of(template, visible, pool, iron, field);
        var original = List.of(Blocks.DIRT, Blocks.DIRT, Blocks.WATER, phaseIron, phaseField);
        for (int i = 0; i < protectedBlocks.size(); i++) {
            level.setBlock(protectedBlocks.get(i), original.get(i).defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        level.setBlock(normal, Blocks.DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
        try {
            chunk.setData(templates, Set.of(template));
            chunk.setData(fragments, Optional.of(new ImaginaryDistrictFragmentChunk(template, Set.of(pool), Set.of(visible))));
            var drops = new ArrayList<ItemStack>();
            for (var pos : protectedBlocks) {
                level.getBlockState(pos).onExplosionHit(level, pos, explosion, (stack, cell) -> drops.add(stack));
            }
            helper.assertTrue(drops.isEmpty(), "Protected blocks produced explosion drops");
            detonate(level, explosion, List.of());
            detonate(level, explosion, List.of(normal));
            var keep = new Explosion(level, null, iron.getX() + 0.5, iron.getY() + 0.5, iron.getZ() + 0.5, 4.0F, false,
                    Explosion.BlockInteraction.KEEP);
            detonate(level, keep, List.of(iron));
            helper.assertTrue(!ImaginaryDistrictPhase.blocksChange(level, iron), "Non-destructive explosion locked phase iron");
            var snapshot = List.of(template, visible, pool, iron, normal);
            detonate(level, explosion, snapshot);
            helper.assertTrue(!ImaginaryDistrictPhase.isProtected(level, iron), "Explosion changed permanent protection");
            helper.assertTrue(!ImaginaryDistrictPhase.blocksChange(level, field), "Unrelated phase block was locked");
            detonate(level, explosion, Arrays.asList(normal, field));
            for (int i = 0; i < protectedBlocks.size(); i++) {
                var pos = protectedBlocks.get(i);
                helper.assertTrue(!level.destroyBlock(pos, true), "Explosion destroyed a protected block");
                helper.assertTrue(!level.setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL), "Explosion replaced a protected block");
                helper.assertTrue(level.getBlockState(pos).is(original.get(i)), "Protected state was lost");
            }
            var targets = new ArrayList<>(protectedBlocks);
            targets.add(normal);
            detonate(level, explosion, targets);
            helper.assertTrue(explosion.getToBlow().equals(List.of(normal)), "Mutable event did not preserve only the ordinary block");
            level.getBlockState(normal).onExplosionHit(level, normal, explosion, (stack, pos) -> drops.add(stack));
            helper.assertTrue(level.getBlockState(normal).isAir() && !drops.isEmpty(), "Ordinary explosion was suppressed");
        } finally {
            if (oldTemplates == null) chunk.removeData(templates);
            else chunk.setData(templates, oldTemplates);
            if (oldFragment == null) chunk.removeData(fragments);
            else chunk.setData(fragments, oldFragment);
        }
        helper.runAfterDelay(1, () -> {
            helper.assertTrue(level.destroyBlock(iron, false), "Temporary explosion protection leaked into the next tick");
            helper.succeed();
        });
    }

    private static final class Instance extends GameTestData.Instance {
        private Instance(GameTestData info) { super(info); }
        @Override public void run(GameTestHelper helper) { verify(helper); }
    }
}
