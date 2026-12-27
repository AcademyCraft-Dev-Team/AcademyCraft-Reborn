package org.academy.internal.client.data;

import net.minecraft.client.renderer.block.model.BlockModel;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.PackOutput;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.MultifaceBlock;
import net.neoforged.neoforge.client.model.generators.BlockStateProvider;
import net.neoforged.neoforge.client.model.generators.CustomLoaderBuilder;
import net.neoforged.neoforge.client.model.generators.ItemModelBuilder;
import net.neoforged.neoforge.common.data.ExistingFileHelper;
import org.academy.AcademyCraft;
import org.academy.internal.client.resources.model.cuboid.CoinModelGenerator;
import org.academy.internal.common.world.item.Items;
import org.academy.internal.common.world.level.block.Blocks;

public final class AcademyCraftModelProvider extends BlockStateProvider {
    public AcademyCraftModelProvider(PackOutput output, ExistingFileHelper helper) {
        super(output, AcademyCraft.MOD_ID, helper);
    }

    @Override
    protected void registerStatesAndModels() {
        placeholder(Blocks.WIRELESS_NODE.get(), "break_w");
        placeholder(Blocks.WIND_GEN_BASE.get(), "break_db");
        placeholder(Blocks.WIND_GEN_TOP.get(), "break_w");
        placeholder(Blocks.WIND_GEN_PILLAR.get(), "break_w");
        placeholder(Blocks.OMNI_CRAFTING_TABLE.get(), "break_db");
        placeholder(Blocks.SOLAR_GEN.get(), "break_db");
        placeholder(Blocks.ABILITY_DEVELOPER.get(), "break_db");
        placeholder(Blocks.IMAG_PHASE.get(), "black");
        placeholder(Blocks.COMPRESSED_AIR_PLATFORM.get(), "break_w");
        simpleBlock(Blocks.CAT_ENGINE.get(), models().cubeAll("cat_engine", modLoc("item/cat_engine")));

        wallPanel(Blocks.LABORATORY_LIGHT_WALL_PANEL.get());
        wallPanel(Blocks.LABORATORY_GRAY_WALL_PANEL.get());
        wallPanel(Blocks.LABORATORY_DARK_WALL_PANEL.get());
        simpleBlockWithItem(Blocks.LABORATORY_LIGHT_BRICKS.get(), cubeAll(Blocks.LABORATORY_LIGHT_BRICKS.get()));
        simpleBlockWithItem(Blocks.LABORATORY_DARK_BRICKS.get(), cubeAll(Blocks.LABORATORY_DARK_BRICKS.get()));
        grate(Blocks.LABORATORY_LIGHT_GRATE.get());
        grate(Blocks.LABORATORY_GRAY_GRATE.get());
        grate(Blocks.LABORATORY_DARK_GRATE.get());

        var trapdoor = Blocks.LABORATORY_METAL_TRAPDOOR.get();
        trapdoorBlockWithRenderType(trapdoor, blockTexture(trapdoor), false, mcLoc("cutout"));
        simpleBlockItem(trapdoor, models().getExistingFile(modLoc("block/laboratory_metal_trapdoor_bottom")));

        var side = modLoc("block/imag_phase_vegetation_side");
        simpleBlockWithItem(Blocks.IMAG_PHASE_VEGETATION.get(), models().cube(
                "imag_phase_vegetation", mcLoc("block/deepslate_top"), modLoc("block/imag_phase_vegetation_top"),
                side, side, side, side
        ).texture("particle", side));
        var leaves = Blocks.IMAG_PHASE_LEAVES.get();
        simpleBlockWithItem(leaves, models().withExistingParent("imag_phase_leaves", mcLoc("block/leaves"))
                .texture("all", blockTexture(leaves)).renderType(mcLoc("cutout_mipped")));
        var log = Blocks.IMAG_PHASE_LOG.get();
        logBlock(log);
        simpleBlockItem(log, models().getExistingFile(modLoc("block/imag_phase_log")));
        lichen();
        items();
    }

    private void placeholder(Block block, String texture) {
        simpleBlock(block, models().cubeAll(BuiltInRegistries.BLOCK.getKey(block).getPath(), modLoc("block/" + texture)));
    }

    private void wallPanel(Block block) {
        var texture = blockTexture(block);
        simpleBlockWithItem(block, models().cubeColumn(BuiltInRegistries.BLOCK.getKey(block).getPath(),
                texture.withSuffix("_side"), texture.withSuffix("_top")));
    }

    private void grate(Block block) {
        simpleBlockWithItem(block, models().cubeAll(BuiltInRegistries.BLOCK.getKey(block).getPath(), blockTexture(block))
                .renderType(mcLoc("cutout")));
    }

    private void lichen() {
        var block = Blocks.IMAG_PHASE_LICHEN.get();
        var builder = getMultipartBuilder(block);
        var model = models().getExistingFile(modLoc("block/imag_phase_lichen"));
        for (var direction : Direction.values()) {
            var x = switch (direction) {
                case UP -> 270;
                case DOWN -> 90;
                default -> 0;
            };
            var y = direction.getAxis().isVertical() ? 0 : (int) direction.getOpposite().toYRot();
            var part = builder.part().modelFile(model).rotationX(x).rotationY(y)
                    .uvLock(direction != Direction.NORTH).addModel().useOr();
            part.nestedGroup().condition(MultifaceBlock.getFaceProperty(direction), true).end();
            var empty = part.nestedGroup();
            for (var face : Direction.values()) {
                empty.condition(MultifaceBlock.getFaceProperty(face), false);
            }
            empty.end().end();
        }
        flat("imag_phase_lichen", blockTexture(block));
    }

    private void items() {
        itemModels().basicItem(Items.ICON.get());
        itemModels().basicItem(Items.COMPRESSED_AIR_CANISTER.get());
        itemModels().basicItem(Items.IRON_SAND_UNIT.get());
        itemModels().basicItem(Items.CAT_ENGINE.get());
        itemModels().basicItem(Items.DATA_TERMINAL.get());
        itemModels().basicItem(Items.TUTORIAL.get());
        itemModels().basicItem(Items.IMAG_PHASE_INGOT.get());
        itemModels().basicItem(Items.IMAG_PHASE_CRYSTAL.get());
        itemModels().basicItem(Items.IMAG_PHASE_POLYMER.get());
        itemModels().basicItem(Items.IMAG_PHASE_PLATE.get());
        itemModels().basicItem(Items.IMAG_PHASE_CIRCUIT.get());
        itemModels().basicItem(Items.NEEDLE.get());
        itemModels().basicItem(Items.EMPTY_UNIT.get());
        itemModels().basicItem(Items.SPATIAL_STORAGE_UNIT.get());
        itemModels().basicItem(Items.IMAG_PHASE_UNIT.get());
        itemModels().basicItem(Items.WIND_GEN_PILLAR.get());
        itemModels().basicItem(Items.WIND_GEN_FAN_ITEM.get());
        itemModels().handheldItem(Items.ABILITY_DEVELOPER.get());
        itemModels().handheldItem(Items.WIND_GEN_BASE.get());
        itemModels().handheldItem(Items.WIND_GEN_TOP.get());
        flat("paper_airplane", mcLoc("item/paper"));
        flat("wind_gen_base_screen", modLoc("item/screen"));
        itemModels().withExistingParent("wireless_node", modLoc("item/block_entity"));
        itemModels().withExistingParent("solar_gen", modLoc("item/block_entity"));
        coin();
    }

    private void flat(String name, ResourceLocation texture) {
        itemModels().withExistingParent(name, mcLoc("item/generated")).texture("layer0", texture);
    }

    private void coin() {
        var model = itemModels().getBuilder("coin")
                .customLoader((parent, helper) -> new CustomLoaderBuilder<ItemModelBuilder>(
                        CoinModelGenerator.COIN_ITEM_MODEL_ID, parent, helper, false) {
                }).end()
                .texture("front", modLoc("item/coin"))
                .texture("back", modLoc("item/coin_back"))
                .texture("particle", "#front")
                .guiLight(BlockModel.GuiLight.FRONT);
        var transforms = model.transforms();
        transforms.transform(ItemDisplayContext.GROUND).translation(0, 2, 0).scale(0.25f).end();
        transforms.transform(ItemDisplayContext.HEAD).rotation(0, 180, 0).translation(0, 13, 7).scale(0.5f).end();
        transforms.transform(ItemDisplayContext.THIRD_PERSON_RIGHT_HAND).translation(0, 2, 1).scale(0.275f).end();
        transforms.transform(ItemDisplayContext.FIRST_PERSON_RIGHT_HAND)
                .rotation(0, -90, 25).translation(1.13f, 3.2f, 1.13f).scale(0.34f).end();
        transforms.transform(ItemDisplayContext.FIXED).rotation(0, 180, 0).scale(0.5f).end();
        transforms.end();
    }
}
