package org.academy.addon;

import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import org.academy.AcademyCraftRegister;
import org.academy.addon.common.darkmatter.modifier.DarkmatterModifierRuntime;
import org.academy.addon.common.darkmatter.skills.lv5.DarkmatterSixWings;
import org.academy.addon.common.darkmatter.targeting.DarkmatterTargeting;
import org.academy.addon.common.event.DarkmatterEquipmentEvents;
import org.academy.addon.common.mentalout.MentaloutControlRosterBackend;
import org.academy.addon.common.mentalout.control.*;
import org.academy.addon.common.mentalout.precision.PrecisionOperationRuntime;
import org.academy.addon.common.mentalout.skills.lv4.PainSuppression;
import org.academy.addon.common.world.entity.ability.DarkmatterBeetle;
import org.academy.addon.common.world.item.DarkmatterArmorMaterial;
import org.academy.addon.common.world.level.block.entity.RealShapingOrigins;
import org.academy.addon.registry.*;
import org.academy.addon.server.ability.DarkmatterBlockViews;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.entitycontrol.*;
import org.academy.api.server.ability.ServerAddonHooks;
import org.academy.api.server.command.CommandExtensions;
import org.academy.api.server.damage.DamageRuleExtensions;

import static org.academy.AcademyCraft.academy;
import static org.academy.AcademyServices.ABILITIES;
import static org.academy.api.server.damage.DamageRuleExtensions.IncomingStage.*;

public final class AcademyAddonRegister {
    private AcademyAddonRegister() {
    }

    static void register(IEventBus bus) {
        AddonAbilityProfiles.register();
        ABILITIES.registerRestriction(
                AddonSkillNames.MENTAL_TAKEOVER,
                policy -> !policy.allowMentalTakeoverExtendedControls());
        AddonSkillSounds.register(bus);
        ServerAddonHooks.registerTemporalProtection((level, pos) ->
                RealShapingOrigins.get(level, pos) != null);
        ServerAddonHooks.registerChunkObserver(
                DarkmatterBlockViews::sendChunk,
                DarkmatterBlockViews::forObserver);
        AddonBlocks.BLOCKS.register(bus);
        AddonItemDataComponents.DATA_COMPONENTS.register(bus);
        DarkmatterArmorMaterial.MATERIALS.register(bus);
        AddonItems.ITEMS.register(bus);
        AddonRecipeSerializers.RECIPE_SERIALIZERS.register(bus);
        AddonBlockEntityTypes.BLOCK_ENTITY_TYPES.register(bus);
        AddonEntityTypes.ENTITY_TYPES.register(bus);
        AddonAttachmentTypes.REGISTER.register(bus);
        AddonAbilityCategories.ABILITY_CATEGORIES.register(bus);
        AddonPacketTypes.PACKET_TYPES.register(bus);
        AddonSkills.SKILLS.register(bus);
        AddonPrograms.registerNodes(bus);
        bus.addListener(AcademyAddonRegister::attributes);
        bus.addListener(AcademyAddonRegister::creativeTab);
        bus.addListener(AcademyAddonRegister::commonSetup);
    }

    private static void attributes(EntityAttributeCreationEvent event) {
        event.put(AddonEntityTypes.DARKMATTER_BEETLE.get(), DarkmatterBeetle.createAttributes().build());
    }

    private static void creativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTab() != AcademyCraftRegister.CREATIVE_MODE_TAB.get()) return;
        for (var item : AddonItems.ITEMS.getEntries()) event.accept(item.get());
    }

    private static void commonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            registerControl();
            Skill.registerCastCostModifier((player, skill, baseCost, cost, unused) ->
                    DarkmatterSixWings.Server.adjustCategoryCost(player, skill, baseCost, cost));
            DarkmatterStateStore.init();
            AddonPrograms.setup();
            registerDamageRules();
            ServerAddonHooks.registerFlightBlocker(DarkmatterSixWings.Server::isActive);
            ServerAddonHooks.registerAllyPredicate(DarkmatterTargeting::areAllied);
            ServerAddonHooks.registerFriendlySkillDamageBlocker((target, source) ->
                    DarkmatterTargeting.isNetworkMember(target) && DarkmatterTargeting.isDarkmatterDamage(source));
            ServerAddonHooks.registerWorldActionBlocker(MentalControlRuntime::isFrozen);
            ServerAddonHooks.registerWorldActionBlocker(PlayerControlSessionManager::blocksUntrustedWorldAction);
            ServerAddonHooks.registerServerStoppingListener(PrecisionOperationRuntime::clear);
            CommandExtensions.registerDebugSubcommand(DarkmatterDebugCommands::register);
            CommandExtensions.registerDebugSubcommand(ControlDebugCommands::register);
        });
    }

    private static void registerControl() {
        MentalControlApi.registerBackend(new MentalControlRuntimeBackend());
        MentalPerceptionApi.registerBackend(new MentalPerceptionRuntimeBackend());
        GroupControlApi.registerBackend(new GroupControlRuntimeBackend());
        MentalControlRosterApi.registerBackend(new MentaloutControlRosterBackend());
        MentalControlApi.registerAdapter(academy("warden"), 100, new WardenMentalControlAdapter());
        MentalControlApi.registerAdapter(academy("wither"), 100, new WitherMentalControlAdapter());
        MentalControlApi.registerAdapter(academy("ender_dragon"), 100, new EnderDragonMentalControlAdapter());
        MentalControlApi.registerAdapter(academy("vanilla_mob"), Integer.MIN_VALUE, new VanillaMobMentalControlAdapter());
        MentalControlApi.registerAdapter(academy("server_player"), 200, new ServerPlayerMentalControlAdapter());
        PlayerNavigationApi.registerAdapter(academy("vanilla_player"), 0, new DefaultPlayerNavigationAdapter());
    }

    private static void registerDamageRules() {
        DamageRuleExtensions.registerIncoming(BEFORE_VECTOR_BOUNDARY, MentalControlEvents::onLivingAttacked);
        DamageRuleExtensions.registerIncoming(AFTER_VECTOR_BOUNDARY, DarkmatterEquipmentEvents.Events::onMatterDamageConversion);
        DamageRuleExtensions.registerIncoming(AFTER_VECTOR_BOUNDARY, DarkmatterSixWings.Events::onIncomingDamage);
        DamageRuleExtensions.registerIncoming(AFTER_PROGRAM_TRIGGER, DarkmatterEquipmentEvents.Events::onIncomingDamage);
        DamageRuleExtensions.registerIncoming(AFTER_CROSSING_ABYSS, DarkmatterModifierRuntime.Events::onIncomingDamage);
        DamageRuleExtensions.registerAppliedPre(DarkmatterSixWings.Events::onDarkmatterDamageApplied);
        DamageRuleExtensions.registerPvpBypass(DarkmatterTargeting::shouldBypassPvpCheck);
        DamageRuleExtensions.registerLifecycle(new DamageRuleExtensions.DamageLifecycleHook() {
            @Override
            public void onIncoming(LivingEntity target) {
                PainSuppression.Server.sync(target);
            }

            @Override
            public void beforeDamage(LivingEntity target, DamageContainer container) {
                PainSuppression.Server.beforeDamage(target, container);
            }

            @Override
            public void afterDamage(LivingEntity target, DamageContainer container) {
                PainSuppression.Server.afterDamage(target, container);
            }

            @Override
            public void onResistanceApplied(LivingEntity target) {
                PainSuppression.Server.onResistanceApplied(target);
            }
        });
    }
}
