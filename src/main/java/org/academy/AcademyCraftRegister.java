package org.academy;

import org.academy.api.server.wireless.WirelessManager;
import org.academy.api.server.ability.AbilitySystemServer;
import org.misaka.MisakaNetworkServer;
import org.academy.api.common.ability.sovereignty.ControlSovereignty;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeModificationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NewRegistryEvent;
import net.neoforged.neoforge.transfer.energy.ItemAccessEnergyHandler;
import net.neoforged.neoforge.transfer.item.VanillaContainerWrapper;
import org.academy.api.common.ability.AbilityCategory;
import org.academy.api.common.ability.event.AbilitySystemFinalizedEvent;
import org.academy.api.common.attribute.PlayerAttributes;
import org.academy.api.common.entitycontrol.MentalControlApi;
import org.academy.api.common.entitycontrol.PlayerNavigationApi;
import org.academy.api.common.registries.AcademyRegistrationsReadyEvent;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.development.AbilityRegistrationFinalizer;
import org.academy.internal.common.ability.development.AbilityRegistrationValidator;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapTickets;
import org.academy.internal.common.ability.mentalout.control.*;
import org.academy.internal.common.ability.program.registry.AbilityProgramNodeTypes;
import org.academy.internal.common.arc.PathModifierTypes;
import org.academy.internal.common.arc.PathTypes;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.compatibility.MisakaEquipmentCuriosCompat;
import org.academy.internal.common.compatibility.SpatialStorageCuriosCompat;
import org.academy.internal.common.core.particles.ParticleTypes;
import org.academy.internal.common.compatibility.MagneticHookCuriosCompat;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.network.syncher.EntityDataSerializers;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.structure.space.NativeStructureTickets;
import org.academy.internal.common.structure.upgrade.StructureUpgradeBootstrap;
import org.academy.internal.common.sublevel.SubLevelEnhancementBootstrap;
import org.academy.internal.common.sublevel.pipeline.SubLevelPipelineBootstrap;
import org.academy.internal.common.sync.DataTypes;
import org.academy.internal.common.sync.SyncKeys;
import org.academy.internal.common.world.effect.StatusEffects;
import org.academy.internal.common.world.entity.EntityTypes;
import org.academy.internal.common.world.entity.ability.DarkmatterBeetle;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.inventory.MenuTypes;
import org.academy.internal.common.world.item.AbilityControlTabletItem;
import org.academy.internal.common.world.item.ItemDataComponents;
import org.academy.internal.common.world.item.Items;
import org.academy.internal.common.world.item.MisakaEquipmentItem;
import org.academy.internal.common.world.item.crafting.RecipeSerializers;
import org.academy.internal.common.world.level.block.Blocks;
import org.academy.internal.common.world.level.block.entity.BlockEntityTypes;
import org.academy.internal.common.world.level.levelgen.feature.Features;
import org.academy.internal.common.world.level.levelgen.structure.ImaginaryDistrictStructures;
import org.academy.internal.common.world.level.material.Fluids;
import org.academy.internal.server.misaka.MisakaComputeDevicesBootstrap;

import static org.academy.AcademyCraft.MOD_ID;
import static org.academy.AcademyCraft.MOD_NAME;
import static org.academy.api.common.registries.Registries.*;

public final class AcademyCraftRegister {
    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MOD_ID);
    @SuppressWarnings("unused")
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> CREATIVE_MODE_TAB =
            CREATIVE_MODE_TABS.register("all", () -> CreativeModeTab.builder()
                    .icon(() -> new ItemStack(Items.ICON))
                    .displayItems((_, output) -> {
                        for (var key : Items.ITEMS.getEntries()) {
                            var item = key.get();
                            if (!(item == Items.ICON.get())) {
                                output.accept(item);
                            }
                        }
                    }).title(Component.literal(MOD_NAME)).build());

    private AcademyCraftRegister() {
    }

    public static void register(IEventBus modEventBus) {
        Fluids.FLUID_TYPES.register(modEventBus);
        Fluids.FLUIDS.register(modEventBus);
        Blocks.BLOCKS.register(modEventBus);
        Features.FEATURES.register(modEventBus);
        ImaginaryDistrictStructures.register(modEventBus);
        ItemDataComponents.DATA_COMPONENTS.register(modEventBus);
        // Entity types before items so spawn eggs can resolve EntityType holders at item construction.
        EntityTypes.ENTITY_TYPES.register(modEventBus);
        Items.ITEMS.register(modEventBus);
        RecipeSerializers.RECIPE_SERIALIZERS.register(modEventBus);
        BlockEntityTypes.BLOCK_ENTITY_TYPES.register(modEventBus);
        EntityDataSerializers.ENTITY_DATA_SERIALIZERS.register(modEventBus);
        SkillSounds.register(modEventBus);
        MenuTypes.MENU_TYPES.register(modEventBus);
        ParticleTypes.PARTICLE_TYPES.register(modEventBus);
        StatusEffects.MOB_EFFECTS.register(modEventBus);
        PlayerAttributes.ATTRIBUTES.register(modEventBus);

        CREATIVE_MODE_TABS.register(modEventBus);

        AttachmentTypes.REGISTER.register(modEventBus);
        ControlSovereignty.Attachments.REGISTER.register(modEventBus);

        AbilityCategories.ABILITY_CATEGORIES.register(modEventBus);
        PacketTypes.PACKET_TYPES.register(modEventBus);
        PacketTypes.registerChannels(modEventBus);
        Skills.SKILLS.register(modEventBus);
        ChunkLeapTickets.TICKET_TYPES.register(modEventBus);
        NativeStructureTickets.TICKET_TYPES.register(modEventBus);
        SubLevelEnhancementBootstrap.register(modEventBus);
        SubLevelPipelineBootstrap.register(modEventBus);
        StructureUpgradeBootstrap.register(modEventBus);
        AbilityProgramNodeTypes.REGISTER.register(modEventBus);

        DataTypes.SYNC_DATA_TYPES.register(modEventBus);
        SyncKeys.SYNC_KEYS.register(modEventBus);
        PathTypes.PATH_TYPES.register(modEventBus);
        PathModifierTypes.PATH_MODIFIER_TYPES.register(modEventBus);

        modEventBus.addListener(AcademyCraftRegister::onNewRegistry);
        modEventBus.addListener(AcademyCraftRegister::onCommonSetup);
        modEventBus.addListener(AcademyCraftRegister::onEntityAttributes);
        modEventBus.addListener(AcademyCraftRegister::onEntityAttributeModification);
        modEventBus.addListener(AcademyCraftRegister::onRegisterCapabilities);
    }

    private static void onNewRegistry(NewRegistryEvent event) {
        event.register(ABILITY_CATEGORIES);
        event.register(SKILLS);
        event.register(PROGRAM_NODE_TYPES);
        event.register(DAMAGE_PROFILES);
        event.register(SYNC_KEYS);
        event.register(DATA_TYPES);
        event.register(PATH_TYPES);
        event.register(PATH_MODIFIER_TYPES);
    }

    private static void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            var rpc = MisakaNetworkServer.FUTURE_MANAGER;
            rpc.register(PacketTypes.GET_CURRENT_NODE, WirelessManager::onGetCurrentNode);
            rpc.register(PacketTypes.GET_AVAILABLE_NODES, WirelessManager::onGetAvailableNodes);
            rpc.register(PacketTypes.LEARN_SKILL, AbilitySystemServer::handleLearnSkill);
            rpc.register(PacketTypes.START_SKILL_DEV, AbilitySystemServer::handleStartSkillDev);
            rpc.register(PacketTypes.START_LEVEL_DEV, AbilitySystemServer::handleStartLevelDev);
            AbilityRegistrationFinalizer.resolve();
            MisakaComputeDevicesBootstrap.registerBuiltins();
            if (ModList.get().isLoaded("curios")) {
                MagneticHookCuriosCompat.register();
                SpatialStorageCuriosCompat.register();
                MisakaEquipmentCuriosCompat.register();
            }
            MentalControlApi.registerAdapter(
                    Identifier.fromNamespaceAndPath(MOD_ID, "warden"),
                    100,
                    new WardenMentalControlAdapter()
            );
            MentalControlApi.registerAdapter(
                    Identifier.fromNamespaceAndPath(MOD_ID, "wither"),
                    100,
                    new WitherMentalControlAdapter()
            );
            MentalControlApi.registerAdapter(
                    Identifier.fromNamespaceAndPath(MOD_ID, "ender_dragon"),
                    100,
                    new EnderDragonMentalControlAdapter()
            );
            MentalControlApi.registerAdapter(
                    Identifier.fromNamespaceAndPath(MOD_ID, "vanilla_mob"),
                    Integer.MIN_VALUE,
                    new VanillaMobMentalControlAdapter()
            );
            MentalControlApi.registerAdapter(
                    Identifier.fromNamespaceAndPath(MOD_ID, "server_player"),
                    200,
                    new ServerPlayerMentalControlAdapter()
            );
            PlayerNavigationApi.registerAdapter(
                    Identifier.fromNamespaceAndPath(MOD_ID, "vanilla_player"),
                    0,
                    new DefaultPlayerNavigationAdapter()
            );
            NeoForge.EVENT_BUS.post(new AbilitySystemFinalizedEvent());
            AbilityRegistrationValidator.validate();
            ABILITY_CATEGORIES.forEach(AbilityCategory::seal);
            NeoForge.EVENT_BUS.post(new AcademyRegistrationsReadyEvent());
        });
    }

    private static void onEntityAttributes(EntityAttributeCreationEvent event) {
        event.put(EntityTypes.DARKMATTER_BEETLE.get(), DarkmatterBeetle.createAttributes().build());
        event.put(EntityTypes.MISAKA_SISTER.get(), MisakaSisterEntity.createAttributes().build());
    }

    private static void onEntityAttributeModification(EntityAttributeModificationEvent event) {
        event.add(net.minecraft.world.entity.EntityTypes.PLAYER, PlayerAttributes.MUSCLE_STRENGTH);
        event.add(net.minecraft.world.entity.EntityTypes.PLAYER, PlayerAttributes.ENDURANCE);
        event.add(net.minecraft.world.entity.EntityTypes.PLAYER, PlayerAttributes.DEXTERITY);
        event.add(net.minecraft.world.entity.EntityTypes.PLAYER, PlayerAttributes.PERCEPTION);
        event.add(net.minecraft.world.entity.EntityTypes.PLAYER, PlayerAttributes.NEURAL_ACTIVITY);
        event.add(net.minecraft.world.entity.EntityTypes.PLAYER, PlayerAttributes.PRECISION_OPERATION_RANGE_MULTIPLIER);
        for (var type : event.getTypes()) {
            if (!event.has(type, PlayerAttributes.TRUE_RESISTANCE)) event.add(type, PlayerAttributes.TRUE_RESISTANCE);
        }
    }

    private static void onRegisterCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.Item.BLOCK, BlockEntityTypes.MISAKA_DINING_TABLE.get(),
                (table, side) -> VanillaContainerWrapper.of(table));
        event.registerBlockEntity(Capabilities.Energy.BLOCK, BlockEntityTypes.WIRELESS_NODE.get(),
                (node, side) -> node.fePort(side));
        event.registerItem(
                Capabilities.Energy.ITEM,
                (_, access) -> new ItemAccessEnergyHandler(
                        access,
                        ItemDataComponents.ENERGY.get(),
                        AbilityControlTabletItem.ENERGY_CAPACITY,
                        AbilityControlTabletItem.ENERGY_CAPACITY,
                        AbilityControlTabletItem.ENERGY_CAPACITY
                ),
                Items.ABILITY_CONTROL_TABLET.get()
        );
        event.registerItem(Capabilities.Energy.ITEM, (_, access) -> new ItemAccessEnergyHandler(
                        access, ItemDataComponents.ENERGY.get(), MisakaEquipmentItem.ENERGY_CAPACITY,
                        MisakaEquipmentItem.ENERGY_CAPACITY, MisakaEquipmentItem.ENERGY_CAPACITY),
                Items.CALCULATION_ASSIST_ELECTRODE.get(), Items.ELECTROMAGNETIC_LOCKING_GOGGLES.get(),
                Items.CLOCKWORK_BANDAGE.get());
    }
}
