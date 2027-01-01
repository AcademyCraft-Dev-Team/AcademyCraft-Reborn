package org.academy.internal.client.data;

import net.minecraft.client.data.models.BlockModelGenerators;
import net.minecraft.client.data.models.ItemModelGenerators;
import net.minecraft.client.data.models.ModelProvider;
import net.minecraft.client.data.models.model.*;
import net.minecraft.client.renderer.item.properties.conditional.CustomModelDataProperty;
import net.minecraft.client.resources.model.UnbakedModel;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.Holder;
import net.minecraft.data.PackOutput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.client.model.generators.template.ExtendedModelTemplateBuilder;
import org.academy.AcademyCraft;
import org.academy.internal.client.renderer.special.*;
import org.academy.internal.client.resources.model.cuboid.CoinModelGenerator;
import org.academy.internal.common.world.item.Items;
import org.academy.internal.common.world.level.block.Blocks;

import java.util.Set;
import java.util.stream.Stream;

import static net.minecraft.client.data.models.model.TexturedModel.createDefault;
import static org.academy.AcademyCraft.academy;

public final class AcademyCraftModelProvider extends ModelProvider {
    public AcademyCraftModelProvider(PackOutput output) {
        super(output, AcademyCraft.MOD_ID);
    }

    private static void registerTrivialBlockWithItem(
            BlockModelGenerators blockModels,
            Block block,
            TexturedModel.Provider modelProvider
    ) {
        blockModels.createTrivialBlock(block, modelProvider);
        blockModels.registerSimpleItemModel(block, ModelLocationUtils.getModelLocation(block));
    }

    @Override
    protected Stream<? extends Holder<Block>> getKnownBlocks() {
        var manual = Set.of(
                Blocks.HIBERNATION_POD, Blocks.PHASED_IRON, Blocks.INERT_AIM_DIFFUSION_FIELD,
                Blocks.GEOTHERMAL_GEN, Blocks.AEROSPACE_SIGNAL_CABIN, Blocks.SATELLITE_LAUNCH_PAD,
                Blocks.ENERGY_LASER_TOWER, Blocks.MISAKA_DINING_TABLE
        );
        return Blocks.BLOCKS.getEntries().stream().filter(block -> !manual.contains(block));
    }

    @Override
    protected Stream<? extends Holder<Item>> getKnownItems() {
        var manual = Set.of(
                Items.HIBERNATION_POD, Items.PHASED_IRON, Items.INERT_AIM_DIFFUSION_FIELD,
                Items.GEOTHERMAL_GEN, Items.AEROSPACE_SIGNAL_CABIN, Items.SATELLITE_LAUNCH_PAD,
                Items.ENERGY_LASER_TOWER, Items.MISAKA_DINING_TABLE, Items.ACADEMY_CONTROL_TERMINAL,
                Items.CALCULATION_ASSIST_ELECTRODE, Items.ELECTROMAGNETIC_LOCKING_GOGGLES,
                Items.CLOCKWORK_BANDAGE, Items.MISAKA_TOWER, Items.MISAKA_TOWER_PROMAX,
                Items.NETWORK_RELAY_SATELLITE, Items.HYPER_NETWORK_RELAY_SATELLITE,
                Items.LASER_DESIGNATOR, Items.MISAKA_SISTER_SPAWN_EGG, Items.FAVOR_ADJUSTMENT_TOOL
        );
        return Items.ITEMS.getEntries().stream().filter(item -> !manual.contains(item));
    }

    @Override
    protected void registerModels(BlockModelGenerators blockModels, ItemModelGenerators itemModels) {
        var providerW = createDefault(
                _ ->
                        new TextureMapping().put(
                                TextureSlot.ALL, new Material(academy("break_w").withPrefix("block/"))
                        ), ModelTemplates.CUBE_ALL);
        var providerDB = createDefault(
                _ ->
                        new TextureMapping().put(
                                TextureSlot.ALL, new Material(academy("break_db").withPrefix("block/"))
                        ), ModelTemplates.CUBE_ALL);
        var providerBlack = createDefault(
                _ ->
                        new TextureMapping().put(
                                TextureSlot.ALL, new Material(academy("black").withPrefix("block/"))
                        ), ModelTemplates.CUBE_ALL);
        var imagPhaseVegetation = createDefault(
                _ -> new TextureMapping()
                        .put(
                                TextureSlot.PARTICLE,
                                new Material(academy("imag_phase_vegetation_side").withPrefix("block/"))
                        )
                        .put(
                                TextureSlot.NORTH,
                                new Material(academy("imag_phase_vegetation_side").withPrefix("block/"))
                        )
                        .put(
                                TextureSlot.SOUTH,
                                new Material(academy("imag_phase_vegetation_side").withPrefix("block/"))
                        )
                        .put(
                                TextureSlot.EAST,
                                new Material(academy("imag_phase_vegetation_side").withPrefix("block/"))
                        )
                        .put(
                                TextureSlot.WEST,
                                new Material(academy("imag_phase_vegetation_side").withPrefix("block/"))
                        )
                        .put(
                                TextureSlot.UP,
                                new Material(academy("imag_phase_vegetation_top").withPrefix("block/"))
                        )
                        .put(
                                TextureSlot.DOWN,
                                new Material(AcademyCraft.vanilla("deepslate_top").withPrefix("block/"))
                        ),
                ModelTemplates.CUBE
        );
        var imagPhaseLog = createDefault(
                _ -> new TextureMapping()
                        .put(
                                TextureSlot.END,
                                new Material(academy("imag_phase_log_top").withPrefix("block/"))
                        )
                        .put(
                                TextureSlot.SIDE,
                                new Material(academy("imag_phase_log").withPrefix("block/"))
                        ),
                ModelTemplates.CUBE_COLUMN
        );
        var imagPhaseLogHorizontal = createDefault(
                _ -> new TextureMapping()
                        .put(
                                TextureSlot.END,
                                new Material(academy("imag_phase_log_top").withPrefix("block/"))
                        )
                        .put(
                                TextureSlot.SIDE,
                                new Material(academy("imag_phase_log").withPrefix("block/"))
                        ),
                ModelTemplates.CUBE_COLUMN_HORIZONTAL
        );

        blockModels.createTrivialBlock(Blocks.WIRELESS_NODE.get(), providerW);
        blockModels.createTrivialBlock(Blocks.WIND_GEN_BASE.get(), providerDB);
        blockModels.createTrivialBlock(Blocks.WIND_GEN_TOP.get(), providerW);
        blockModels.createTrivialBlock(Blocks.WIND_GEN_PILLAR.get(), providerW);
        blockModels.createTrivialBlock(Blocks.OMNI_CRAFTING_TABLE.get(), providerDB);
        blockModels.createTrivialBlock(Blocks.SOLAR_GEN.get(), providerDB);
        blockModels.createTrivialBlock(Blocks.ABILITY_DEVELOPER.get(), providerDB);
        blockModels.createTrivialBlock(Blocks.IMAG_PHASE.get(), providerBlack);
        blockModels.createTrivialBlock(Blocks.COMPRESSED_AIR_PLATFORM.get(), providerW);

        registerTrivialBlockWithItem(
                blockModels,
                Blocks.LABORATORY_LIGHT_WALL_PANEL.get(),
                TexturedModel.COLUMN
        );
        registerTrivialBlockWithItem(
                blockModels,
                Blocks.LABORATORY_GRAY_WALL_PANEL.get(),
                TexturedModel.COLUMN
        );
        registerTrivialBlockWithItem(
                blockModels,
                Blocks.LABORATORY_DARK_WALL_PANEL.get(),
                TexturedModel.COLUMN
        );
        registerTrivialBlockWithItem(blockModels, Blocks.LABORATORY_LIGHT_BRICKS.get(), TexturedModel.CUBE);
        registerTrivialBlockWithItem(blockModels, Blocks.LABORATORY_DARK_BRICKS.get(), TexturedModel.CUBE);
        registerTrivialBlockWithItem(blockModels, Blocks.LABORATORY_LIGHT_GRATE.get(), TexturedModel.CUBE);
        registerTrivialBlockWithItem(blockModels, Blocks.LABORATORY_GRAY_GRATE.get(), TexturedModel.CUBE);
        registerTrivialBlockWithItem(blockModels, Blocks.LABORATORY_DARK_GRATE.get(), TexturedModel.CUBE);
        blockModels.createTrapdoor(Blocks.LABORATORY_METAL_TRAPDOOR.get());

        var vegetationBlock = Blocks.IMAG_PHASE_VEGETATION.get();
        blockModels.createTrivialBlock(vegetationBlock, imagPhaseVegetation);
        blockModels.registerSimpleItemModel(vegetationBlock, ModelLocationUtils.getModelLocation(vegetationBlock));

        var leavesBlock = Blocks.IMAG_PHASE_LEAVES.get();
        blockModels.createTrivialBlock(leavesBlock, TexturedModel.LEAVES);
        blockModels.registerSimpleItemModel(leavesBlock, ModelLocationUtils.getModelLocation(leavesBlock));

        var logBlock = Blocks.IMAG_PHASE_LOG.get();
        blockModels.createRotatedPillarWithHorizontalVariant(
                logBlock,
                imagPhaseLog,
                imagPhaseLogHorizontal
        );
        blockModels.registerSimpleItemModel(logBlock, ModelLocationUtils.getModelLocation(logBlock));

        var lichenBlock = Blocks.IMAG_PHASE_LICHEN.get();
        blockModels.createMultifaceBlockStates(lichenBlock);
        blockModels.registerSimpleFlatItemModel(lichenBlock);

        blockModels.createTrivialBlock(Blocks.CAT_ENGINE.get(), createDefault(
                _ ->
                        new TextureMapping().put(
                                TextureSlot.ALL, new Material(academy("cat_engine").withPrefix("block/"))
                        ), ModelTemplates.CUBE_ALL)
        );

        itemModels.generateFlatItem(Items.ICON.get(), ModelTemplates.FLAT_ITEM);
        itemModels.generateFlatItem(Items.COMPRESSED_AIR_CANISTER.get(), ModelTemplates.FLAT_ITEM);
        itemModels.generateFlatItem(Items.IRON_SAND_UNIT.get(), ModelTemplates.FLAT_ITEM);
        itemModels.generateFlatItem(Items.CAT_ENGINE.get(), ModelTemplates.FLAT_ITEM);
        itemModels.generateFlatItem(Items.DATA_TERMINAL.get(), ModelTemplates.FLAT_ITEM);
        itemModels.generateFlatItem(Items.TUTORIAL.get(), ModelTemplates.FLAT_ITEM);
        itemModels.generateFlatItem(Items.IMAG_PHASE_INGOT.get(), ModelTemplates.FLAT_ITEM);
        itemModels.generateFlatItem(Items.IMAG_PHASE_CRYSTAL.get(), ModelTemplates.FLAT_ITEM);
        itemModels.generateFlatItem(Items.IMAG_PHASE_POLYMER.get(), ModelTemplates.FLAT_ITEM);
        itemModels.generateFlatItem(Items.IMAG_PHASE_PLATE.get(), ModelTemplates.FLAT_ITEM);
        itemModels.generateFlatItem(Items.IMAG_PHASE_CIRCUIT.get(), ModelTemplates.FLAT_ITEM);
        itemModels.generateFlatItem(Items.NEEDLE.get(), ModelTemplates.FLAT_ITEM);
        itemModels.generateFlatItem(Items.EMPTY_UNIT.get(), ModelTemplates.FLAT_ITEM);
        itemModels.generateFlatItem(Items.SPATIAL_STORAGE_UNIT.get(), ModelTemplates.FLAT_ITEM);
        itemModels.generateFlatItem(Items.IMAG_PHASE_UNIT.get(), ModelTemplates.FLAT_ITEM);
        itemModels.itemModelOutput.accept(Items.PAPER_AIRPLANE.get(), ItemModelUtils.plainModel(
                ModelTemplates.FLAT_ITEM.create(
                        ModelLocationUtils.getModelLocation(Items.PAPER_AIRPLANE.get()),
                        new TextureMapping().put(
                                TextureSlot.LAYER0,
                                new Material(AcademyCraft.vanilla("paper").withPrefix("item/"))
                        ),
                        itemModels.modelOutput
                )
        ));
        itemModels.itemModelOutput.accept(Items.MAGNETIC_HOOK.get(), ItemModelUtils.conditional(
                new CustomModelDataProperty(0),
                ItemModelUtils.plainModel(academy("item/magnetic_hook_open")),
                ItemModelUtils.plainModel(academy("item/magnetic_hook"))
        ));
        itemModels.generateFlatItem(Items.ABILITY_DEVELOPER.get(), ModelTemplates.FLAT_HANDHELD_ITEM);
        itemModels.generateFlatItem(Items.WIND_GEN_BASE.get(), ModelTemplates.FLAT_HANDHELD_ITEM);
        itemModels.generateFlatItem(Items.WIND_GEN_TOP.get(), ModelTemplates.FLAT_HANDHELD_ITEM);
        itemModels.generateFlatItem(Items.WIND_GEN_PILLAR.get(), ModelTemplates.FLAT_ITEM);

        {
            var screenItem = Items.WIND_GEN_BASE_SCREEN.get();
            itemModels.itemModelOutput.accept(screenItem, ItemModelUtils.plainModel(
                    ModelTemplates.FLAT_ITEM.create(
                            ModelLocationUtils.getModelLocation(screenItem),
                            new TextureMapping().put(
                                    TextureSlot.LAYER0,
                                    new Material(academy("screen").withPrefix("item/"))
                            ),
                            itemModels.modelOutput
                    )
            ));
        }

        {
            var coinItem = Items.COIN.get();
            var modelTemplate =
                    ExtendedModelTemplateBuilder
                            .builder()
                            .parent(CoinModelGenerator.COIN_ITEM_MODEL_ID)
                            .requiredTextureSlot(TextureSlot.PARTICLE)
                            .requiredTextureSlot(TextureSlot.BACK)
                            .requiredTextureSlot(TextureSlot.FRONT)
                            .guiLight(UnbakedModel.GuiLight.FRONT)
                            .transform(ItemDisplayContext.GROUND, transformVecBuilder -> {
                                transformVecBuilder.translation(0, 2, 0);
                                transformVecBuilder.scale(0.25f);
                            })
                            .transform(ItemDisplayContext.HEAD, transformVecBuilder -> {
                                transformVecBuilder.rotation(0, 180, 0);
                                transformVecBuilder.translation(0, 13, 7);
                                transformVecBuilder.scale(0.5f);
                            })
                            .transform(ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, transformVecBuilder -> {
                                transformVecBuilder.translation(0, 2, 1);
                                transformVecBuilder.scale(0.275f);
                            })
                            .transform(ItemDisplayContext.FIRST_PERSON_RIGHT_HAND, transformVecBuilder -> {
                                transformVecBuilder.rotation(0, -90, 25);
                                transformVecBuilder.translation(1.13f, 3.2f, 1.13f);
                                transformVecBuilder.scale(0.34f);
                            })
                            .transform(ItemDisplayContext.FIXED, transformVecBuilder -> {
                                transformVecBuilder.rotation(0, 180, 0);
                                transformVecBuilder.scale(0.5f);
                            })
                            .build();
            itemModels.itemModelOutput.accept(coinItem, ItemModelUtils.plainModel(
                    modelTemplate.create(
                            ModelLocationUtils.getModelLocation(coinItem),
                            new TextureMapping()
                                    .put(TextureSlot.PARTICLE, TextureMapping.getItemTexture(coinItem))
                                    .put(TextureSlot.FRONT, TextureMapping.getItemTexture(coinItem))
                                    .put(TextureSlot.BACK, TextureMapping.getItemTexture(coinItem, "_back")),
                            itemModels.modelOutput)
            ));
        }

        itemModels.generateFlatItem(Items.WIND_GEN_FAN_ITEM.get(), ModelTemplates.FLAT_ITEM);
        itemModels.itemModelOutput.accept(
                Items.WIRELESS_NODE.get(),
                ItemModelUtils.specialModel(
                        AcademyCraft.vanilla("block").withPrefix("block/"),
                        WirelessNodeSpecialRenderer.Unbaked.INSTANCE
                )
        );
        itemModels.itemModelOutput.accept(
                Items.ABILITY_CONTROL_TABLET.get(),
                ItemModelUtils.specialModel(
                        academy("ability_control_tablet").withPrefix("item/"),
                        AbilityControlTabletSpecialRenderer.Unbaked.INSTANCE
                )
        );
        itemModels.itemModelOutput.accept(
                Items.IMAG_PHASE_DOWSING_ROD.get(),
                ItemModelUtils.specialModel(
                        academy("imag_phase_dowsing_rod").withPrefix("item/"),
                        ImagPhaseDowsingRodSpecialRenderer.Unbaked.INSTANCE
                )
        );
        itemModels.itemModelOutput.accept(
                Items.OMNI_CRAFTING_TABLE.get(),
                ItemModelUtils.specialModel(
                        AcademyCraft.vanilla("block").withPrefix("block/"),
                        OmniCraftingTableSpecialRenderer.Unbaked.INSTANCE
                )
        );
        itemModels.itemModelOutput.accept(
                Items.SOLAR_GEN.get(),
                ItemModelUtils.specialModel(
                        AcademyCraft.vanilla("block").withPrefix("block/"),
                        SolarGenSpecialRenderer.Unbaked.INSTANCE
                )
        );
    }
}
