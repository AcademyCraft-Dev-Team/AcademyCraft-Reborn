package org.academy.addon;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.entity.NoopRenderer;
import net.minecraft.client.renderer.entity.ThrownItemRenderer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import org.academy.addon.client.darkmatter.DarkmatterClientState;
import org.academy.addon.client.hud.ability.ControlledTargetsHud;
import org.academy.addon.client.mentalout.*;
import org.academy.addon.client.renderer.blockentity.DarkmatterBlockRenderer;
import org.academy.addon.client.renderer.entity.DarkmatterBeetleRenderer;
import org.academy.addon.client.renderer.entity.DarkmatterCutSlashRenderer;
import org.academy.addon.client.renderer.entity.layers.DarkmatterSixWingLayer;
import org.academy.addon.client.renderer.special.DarkmatterTridentSpecialRenderer;
import org.academy.addon.common.darkmatter.Darkmatter.Client.DarkmatterSlashVfx;
import org.academy.addon.common.darkmatter.Darkmatter.Client.InterferenceFieldClient;
import org.academy.addon.common.darkmatter.skills.lv2.DarkmatterPhaseTuning;
import org.academy.addon.common.darkmatter.skills.lv3.DarkmatterRadiation;
import org.academy.addon.common.mentalout.Mentalout;
import org.academy.addon.common.network.DarkmatterVisualPacket;
import org.academy.addon.registry.*;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.ability.ClientAddonHooks;
import org.academy.api.client.hud.HudLayers;
import org.academy.api.client.hud.HudLayout;
import org.jspecify.annotations.Nullable;
import java.util.ArrayList;
import java.util.List;
import static org.academy.AcademyCraft.academy;
import static org.academy.AcademyPresentation.PRESENTATION;

@Mod(value = AcademyAddon.MOD_ID, dist = Dist.CLIENT)
public final class AcademyAddonClient {
    public AcademyAddonClient(IEventBus bus) {
        bus.addListener(AcademyAddonClient::registerRenderers);
        bus.addListener(AcademyAddonClient::addLayers);
        bus.addListener(DarkmatterBlockRenderer::registerBuffers);
        bus.addListener(AcademyAddonClient::registerExtensions);
        bus.addListener(AcademyAddonClient::registerItemProperties);
        ClientAddonHooks.registerClientInit(AcademyAddonClient::init);
        ClientAddonHooks.registerWingFlightPoseOverride(avatar ->
                avatar.getData(AddonAttachmentTypes.DARKMATTER_SIX_WINGS.get())
                        ? avatar.getData(AddonAttachmentTypes.SIX_WING_FLIGHT.get()).playerPose
                        : null);
        ClientAddonHooks.registerWorldInteractionBlocker(attempted -> MentalIntrusionClientState.blocksWorldInteraction()
                || PlayerControlClientState.blocksWorldInteraction(attempted));
        HudLayers.register(ControlledTargetsHud.Companion);
        ClientAddonHooks.registerCombatStatus(HudLayout.Region.DARKMATTER_COMBAT.getConfigKey(),
                AcademyAddonClient::combatStatus);
        ClientAddonHooks.registerCategoryHudBadge(academy("darkmatter"), () ->
                "α" + Math.round(DarkmatterClientState.alpha() * 100) + "%  β" +
                        Math.round(DarkmatterClientState.beta() * 100) + "%");
        ClientAddonHooks.registerFogUpdate(AddonCamera::updateFog);
        ClientAddonHooks.registerCameraCapture(state -> WideAreaInterferenceClientState.captureRenderCamera(
                state.pos, state.viewRotationMatrix, state.projectionMatrix));
        ClientAddonHooks.registerFrameStart(InterferenceFieldClient::beginFrame);
        ClientAddonHooks.registerInterferenceFields(InterferenceFieldClient::fields);
        ClientAddonHooks.registerHasOutlinedTargets(WideAreaInterferenceClientState::isRtsView);
        ClientAddonHooks.registerHasOutlinedTargets(MentaloutRosterClientState::hasControlledTargets);
        ClientAddonHooks.registerEntityOutline(entity -> {
            if (WideAreaInterferenceClientState.shouldOutline(entity)) {
                return WideAreaInterferenceClientState.outlineColor(entity);
            }
            return MentaloutRosterClientState.isControlledTarget(entity.getUUID()) ? 0xFFFF7A18 : null;
        });
        ClientAddonHooks.registerDisconnectCleanup(DarkmatterClientState::clearLocal);
        ClientAddonHooks.registerDisconnectCleanup(MentaloutRosterClientState::clearLocal);
        ClientAddonHooks.registerDisconnectCleanup(MentalIntrusionClientState::clearLocal);
        ClientAddonHooks.registerDisconnectCleanup(MentalResistanceClientState::clearLocal);
        ClientAddonHooks.registerDisconnectCleanup(PlayerControlClientState::clearLocal);
        ClientAddonHooks.registerDisconnectCleanup(WideAreaInterferenceClientState::close);
        ClientAddonHooks.registerDisconnectCleanup(InterferenceFieldClient::close);
    }

    private static List<String> combatStatus() {
        if (AbilitySystemClient.getCategory() != AddonAbilityCategories.DARKMATTER.get()) return List.of();
        var target = DarkmatterPhaseTuning.Client.activePresetTarget();
        var channeling = DarkmatterRadiation.Client.channelActive();
        if (!AbilitySystemClient.isActiveHUD() && target < 0 && !channeling) return List.of();
        var lines = new ArrayList<String>(3);
        int alpha = Math.round(DarkmatterClientState.alpha() * 100);
        lines.add("α " + alpha + "%   β " + (100 - alpha) + "%");
        if (target >= 0) {
            lines.add(Component.translatable("hud.academy.darkmatter_status.preset", target, 100 - target).getString());
        }
        int exposure = DarkmatterRadiation.Client.aimedExposure();
        if (exposure >= 0) {
            lines.add(Component.translatable("hud.academy.darkmatter_status.exposure", exposure).getString());
        } else if (channeling) {
            lines.add(Component.translatable("hud.academy.darkmatter_status.channeling").getString());
        }
        return lines;
    }

    private static void init() {
        DarkmatterClientState.init();
        DarkmatterVisualPacket.initClient();
        Mentalout.Client.init();
        PRESENTATION.registerSlash(DarkmatterSlashVfx::spawn);
        PRESENTATION.registerToggle(
                AddonSkills.DARKMATTER_SHAPING.get(), "auto_repair",
                "app.academy.skill_settings.advanced.darkmatter_auto_repair",
                AddonAbilityProfiles.AUTO_REPAIR);
    }

    private static void addLayers(EntityRenderersEvent.AddLayers event) {
        for (var skin : event.getSkins()) {
            PlayerRenderer renderer = event.getSkin(skin);
            if (renderer != null) renderer.addLayer(new DarkmatterSixWingLayer(renderer));
        }
    }

    private static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(AddonBlockEntityTypes.DARKMATTER_BLOCK.get(),
                DarkmatterBlockRenderer::new);
        event.registerEntityRenderer(AddonEntityTypes.DARKMATTER_CUT_SLASH.get(), DarkmatterCutSlashRenderer::new);
        event.registerEntityRenderer(AddonEntityTypes.DARKMATTER_FEATHER_PROJECTILE.get(), NoopRenderer::new);
        event.registerEntityRenderer(AddonEntityTypes.DARKMATTER_CREATURE_PROJECTILE.get(),
                context -> new ThrownItemRenderer<>(context, 0.35f, true));
        event.registerEntityRenderer(AddonEntityTypes.DARKMATTER_SPEAR_PROJECTILE.get(),
                context -> new ThrownItemRenderer<>(context, 1.25f, true));
        event.registerEntityRenderer(AddonEntityTypes.DARKMATTER_BEETLE.get(), DarkmatterBeetleRenderer::new);
    }

    private static void registerItemProperties(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            copyItemProperties(Items.BOW, AddonItems.DARKMATTER_BOW.get(), "pull", "pulling");
            copyItemProperties(Items.CROSSBOW, AddonItems.DARKMATTER_CROSSBOW.get(), "pull", "pulling", "charged", "firework");
            copyItemProperties(Items.TRIDENT, AddonItems.DARKMATTER_TRIDENT.get(), "throwing");
        });
    }

    private static void copyItemProperties(Item source, Item destination, String... properties) {
        var stack = new ItemStack(source);
        for (var name : properties) {
            var id = ResourceLocation.withDefaultNamespace(name);
            var property = ItemProperties.getProperty(stack, id);
            if (property != null) ItemProperties.register(destination, id, property);
        }
    }

    private static void registerExtensions(RegisterClientExtensionsEvent event) {
        event.registerItem(new IClientItemExtensions() {
            private @Nullable DarkmatterTridentSpecialRenderer renderer;

                               @Override
                               public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (renderer == null) renderer = new DarkmatterTridentSpecialRenderer(Minecraft.getInstance());
                return renderer;
            }
        }, AddonItems.DARKMATTER_TRIDENT.get());
        event.registerItem(new IClientItemExtensions() {
            @Override
            public int getArmorLayerTintColor(ItemStack stack, LivingEntity entity, ArmorMaterial.Layer layer,
                                                                 int layerIdx, int fallbackColor) {
                                   return 0;
                               }
                           }, AddonItems.DARK_MATTER_HELMET.get(), AddonItems.DARK_MATTER_CHESTPLATE.get(),
                AddonItems.DARK_MATTER_LEGGINGS.get(), AddonItems.DARK_MATTER_BOOTS.get());
    }
}
