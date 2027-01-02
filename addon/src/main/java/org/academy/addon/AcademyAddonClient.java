package org.academy.addon;

import com.google.common.reflect.TypeToken;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.entity.ClientAvatarEntity;
import net.minecraft.client.renderer.entity.NoopRenderer;
import net.minecraft.client.renderer.entity.ThrownItemRenderer;
import net.minecraft.client.renderer.entity.ThrownTridentRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.resources.model.EquipmentClientInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.registries.DependentDeferredRegister;
import net.neoforged.neoforge.client.renderstate.AvatarRenderStateModifier;
import net.neoforged.neoforge.client.renderstate.RegisterRenderStateModifiersEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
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

import java.util.ArrayList;
import java.util.List;

import static org.academy.AcademyCraft.academy;
import static org.academy.AcademyPresentation.PRESENTATION;

@Mod(value = AcademyAddon.MOD_ID, dist = Dist.CLIENT)
public final class AcademyAddonClient {
    public AcademyAddonClient(IEventBus bus) {
        registerRenderers(bus);
        bus.addListener(AcademyAddonClient::addLayers);
        bus.addListener(AcademyAddonClient::registerAvatarState);
        bus.addListener(AcademyAddonClient::registerSpecialRenderer);
        bus.addListener(AcademyAddonClient::registerExtensions);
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
            var renderer = event.getPlayerRenderer(skin);
            if (renderer != null) renderer.addLayer(new DarkmatterSixWingLayer(renderer));
        }
    }

    private static void registerAvatarState(RegisterRenderStateModifiersEvent event) {
        event.registerAvatarEntityModifier(new AvatarRenderStateModifier() {
            @Override
            public <T extends Avatar & ClientAvatarEntity> void accept(T avatar, AvatarRenderState state) {
                var playback = PRESENTATION.playback(avatar.getId());
                if (playback == null) playback = PRESENTATION.sample(avatar, 0.0f);
                DarkmatterSixWingLayer.apply(avatar, state, DarkmatterSixWingLayer.sample(avatar, playback));
            }
        });
        event.registerEntityModifier(
                new TypeToken<ThrownTridentRenderer>() {
                },
                (trident, state) -> state.setRenderData(
                        DarkmatterTridentSpecialRenderer.PROJECTILE_CONTEXT_KEY,
                        trident.getWeaponItem().is(AddonItems.DARKMATTER_TRIDENT.get())
                )
        );
    }

    private static void registerRenderers(IEventBus bus) {
        var blocks = DependentDeferredRegister.createBlockEntityRenderers(AcademyCraft.MOD_ID);
        blocks.registerRenderer(AddonBlockEntityTypes.DARKMATTER_BLOCK,
                DarkmatterBlockRenderer::new);
        blocks.register(bus);
        var entities = DependentDeferredRegister.createEntityRenderers(AcademyCraft.MOD_ID);
        entities.registerRenderer(AddonEntityTypes.DARKMATTER_CUT_SLASH, DarkmatterCutSlashRenderer::new);
        entities.registerRenderer(AddonEntityTypes.DARKMATTER_FEATHER_PROJECTILE, NoopRenderer::new);
        entities.registerRenderer(AddonEntityTypes.DARKMATTER_CREATURE_PROJECTILE,
                context -> new ThrownItemRenderer<>(context, 0.35f, true));
        entities.registerRenderer(AddonEntityTypes.DARKMATTER_SPEAR_PROJECTILE,
                context -> new ThrownItemRenderer<>(context, 1.25f, true));
        entities.registerRenderer(AddonEntityTypes.DARKMATTER_BEETLE, DarkmatterBeetleRenderer::new);
        entities.register(bus);
    }

    private static void registerSpecialRenderer(RegisterEvent event) {
        event.register(ClientRegistries.SPECIAL_MODEL_RENDERER_TYPE, academy("darkmatter_trident"),
                () -> DarkmatterTridentSpecialRenderer.Unbaked.MAP_CODEC);
    }

    private static void registerExtensions(RegisterClientExtensionsEvent event) {
        event.registerItem(new IClientItemExtensions() {
                               @Override
                               public int getArmorLayerTintColor(ItemStack stack, EquipmentClientInfo.Layer layer,
                                                                 int layerIdx, int fallbackColor) {
                                   return 0;
                               }
                           }, AddonItems.DARK_MATTER_HELMET.get(), AddonItems.DARK_MATTER_CHESTPLATE.get(),
                AddonItems.DARK_MATTER_LEGGINGS.get(), AddonItems.DARK_MATTER_BOOTS.get());
    }
}
