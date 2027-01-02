package org.academy;

import com.google.common.reflect.TypeToken;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.entity.ClientAvatarEntity;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.FloatArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.event.lifecycle.ClientStartedEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.fluid.FluidTintSources;
import net.neoforged.neoforge.client.gui.VanillaHudLayers;
import net.neoforged.neoforge.client.registries.DependentDeferredRegister;
import net.neoforged.neoforge.client.renderstate.AvatarRenderStateModifier;
import net.neoforged.neoforge.client.renderstate.RegisterRenderStateModifiersEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.ability.ClientAddonHooks;
import org.academy.api.client.gui.UiFailures;
import org.academy.api.client.gui.environment.UiDeviceResources;
import org.academy.api.client.gui.environment.UiEnvironment;
import org.academy.api.client.gui.imgui.ImGuiUIDebugger;
import org.academy.api.client.gui.imgui.ImGuiUtilApi;
import org.academy.api.client.gui.screen.ScreenDispatcher;
import org.academy.api.client.gui.text.atlas.AtlasManager;
import org.academy.api.client.gui.text.font.FontRepository;
import org.academy.api.client.hud.HudLayoutConfig;
import org.academy.api.client.hud.terminal.TerminalHud;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.render.Render;
import org.academy.api.client.render.post.GlowEffect;
import org.academy.api.client.render.post.PostEffect;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.api.client.renderer.CylinderRenderer;
import org.academy.api.client.resources.sounds.SkillSoundClient;
import org.academy.api.client.sync.ClientSyncManager;
import org.academy.api.client.vanilla.ResizeDisplayEvent;
import org.academy.api.common.ability.AbilityDescriptionFormatter;
import org.academy.api.common.ability.program.registry.AbilityProgramSpatialRanges;
import org.academy.api.common.util.FileUtil;
import org.academy.api.common.util.UncheckedUtil;
import org.academy.api.server.ability.SkillTuning;
import org.academy.internal.client.ability.ProficiencySkillSettingsClient;
import org.academy.internal.client.ability.program.AbilityProgramEditorClient;
import org.academy.internal.client.animation.AbilityDeveloperSleepClient;
import org.academy.internal.client.animation.SkillCastAnimationClient;
import org.academy.internal.client.animation.WingFlightAnimationClient;
import org.academy.internal.client.app.misaka.MisakaDeviceQuotaApp;
import org.academy.internal.client.app.music.backend.AccountAvatarCache;
import org.academy.internal.client.app.music.backend.AlbumArtworkCache;
import org.academy.internal.client.app.music.backend.MusicPlayerBackend;
import org.academy.internal.client.app.music.ui.MusicApp;
import org.academy.internal.client.app.props.PropsApp;
import org.academy.internal.client.app.props.PropsClientState;
import org.academy.internal.client.app.props.PropsIcon;
import org.academy.internal.client.app.settings.ui.SettingsApp;
import org.academy.internal.client.app.settings.ui.SkillSettingsApp;
import org.academy.internal.client.app.tutorial.TutorialApp;
import org.academy.internal.client.commands.ClientMusicCommand;
import org.academy.internal.client.commands.ClientProfileCommand;
import org.academy.internal.client.gui.imgui.ImGuiUtilInternal;
import org.academy.internal.client.gui.screen.AbilityDeveloperLayoutEditor;
import org.academy.internal.client.gui.screen.MisakaDiningTableScreen;
import org.academy.internal.client.gui.screen.Screens;
import org.academy.internal.client.gui.text.debug.BitmapAtlasDebugger;
import org.academy.internal.client.gui.text.debug.BitmapGlyphDebug;
import org.academy.internal.client.gui.text.debug.MsdfAtlasDebugger;
import org.academy.internal.client.hud.HudManager;
import org.academy.internal.client.misaka.MisakaClientLifecycleGuard;
import org.academy.internal.client.misaka.MisakaEquipmentClient;
import org.academy.internal.client.misaka.MisakaPickupClient;
import org.academy.internal.client.particle.*;
import org.academy.internal.client.profiler.ProfilerClientHooks;
import org.academy.internal.client.render.effect.VfxContexts;
import org.academy.internal.client.render.entitycut.EntityCutClient;
import org.academy.internal.client.render.erosion.ErodedZombieModel;
import org.academy.internal.client.render.fluid.ImagPhaseFluidRenderer;
import org.academy.internal.client.render.vfx.*;
import org.academy.internal.client.renderer.blockentity.BlockEntityRenderers;
import org.academy.internal.client.renderer.blockentity.WindGenPillarRenderer;
import org.academy.internal.client.renderer.effect.LightShieldEffectRenderer;
import org.academy.internal.client.renderer.entity.EntityRenderers;
import org.academy.internal.client.renderer.entity.layers.CloudroomLayer;
import org.academy.internal.client.renderer.entity.layers.quantum.QuantumInterferenceLayer;
import org.academy.internal.client.renderer.special.*;
import org.academy.internal.client.terminal.ControlTerminalClient;
import org.academy.internal.client.time.TemporalAnimationHistory;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.academy.internal.client.world.item.ImagPhaseDowsingRodClient;
import org.academy.internal.common.ability.accelerator.Accelerator;
import org.academy.internal.common.ability.accelerator.skills.lv5.PlasmaGeneration;
import org.academy.internal.common.ability.electromaster.Electromaster;
import org.academy.internal.common.ability.electromaster.skills.lv5.ForcedEvolution;
import org.academy.internal.common.ability.proficiency.ProficiencyPolicy;
import org.academy.internal.common.ability.teleport.map.ChunkMapClientState;
import org.academy.internal.common.ability.teleport.network.InstantTeleportSyncPacket;
import org.academy.internal.common.ability.teleport.skills.lv5.SpacialExcision;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.core.particles.ParticleTypes;
import org.academy.internal.common.network.*;
import org.academy.internal.common.network.misaka.MisakaPackets;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.common.world.inventory.MenuTypes;
import org.academy.internal.common.world.item.Items;
import org.academy.internal.common.world.level.block.Blocks;
import org.academy.internal.common.world.level.block.MultiBlock;
import org.academy.internal.common.world.level.material.Fluids;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import org.misaka.api.common.network.packet.S2CPacket;
import org.slf4j.Logger;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.function.BiConsumer;

import static org.academy.AcademyCraft.academy;
import static org.academy.AcademyCraft.vanilla;

@EventBusSubscriber(Dist.CLIENT)
@Mod(value = AcademyCraft.MOD_ID, dist = Dist.CLIENT)
public final class AcademyCraftClient {
    private static final Logger LOGGER = AcademyCraft.getLogger();
    private static boolean renderInitialized = false;

    private static @Nullable UiDeviceResources uiResources;

    public AcademyCraftClient(IEventBus bus) {
        EntityRenderers.register(bus);
        BlockEntityRenderers.register(bus);
        registerParticleProviders(bus);
        var screens = DependentDeferredRegister.createMenuScreens(AcademyCraft.MOD_ID);
        screens.registerScreen(MenuTypes.MISAKA_DINING_TABLE, MisakaDiningTableScreen::new);
        screens.register(bus);
        AbilitySystemClient.SkillUpdates.register(bus);
        TemporalEntityPresentation.register(bus);
        ControlTerminalClient.register(bus);
        uiResources = new UiDeviceResources(UiEnvironment.get());
    }

    public static boolean isUiDebugEnvironment() {
        return Dev.HAS_IM_GUI && Boolean.parseBoolean(System.getenv("IS_DEV"));
    }

    public static void initMain() {
        HudLayoutConfig.init();
        ProfilerClientHooks.INSTANCE.initMain();
        TerminalHud.Companion.addApp(SettingsApp.INSTANCE);
        TerminalHud.Companion.addApp(academy("skill_settings"), SkillSettingsApp.INSTANCE);
        TerminalHud.Companion.addApp(TutorialApp.INSTANCE);
        TerminalHud.Companion.addApp(MusicApp.INSTANCE);
        PropsIcon.INSTANCE.init();
        TerminalHud.Companion.addApp(PropsApp.INSTANCE);
        TerminalHud.Companion.addApp(academy("misaka_device_quota"), MisakaDeviceQuotaApp.INSTANCE);
        PropsClientState.INSTANCE.init();

        MusicPlayerBackend.Companion.init();
        Screens.register();
        NativeStructureMiningProgressPacket.initClient();
        NativeStructureUseResultPacket.initClient();
        SubLevelStatePacket.initClient();
        SubLevelPosePacket.initClient();
        SubLevelPoseBatchPacket.initClient();
        SubLevelMiningProgressPacket.initClient();
        EntityExecutionStatePacket.initClient();
        S2CPacket.onDecoded(MisakaClientLifecycleGuard::decoded);
        MisakaPackets.initClient();
        AcceleratorVfxClient.init();
        MisakaEquipmentClient.init();
        MisakaPickupClient.init();

        AbilitySystemClient.init();
        SkillSoundClient.init();
        SkillCastAnimationClient.init();
        HudManager.INSTANCE.initMain();
        AbilityProgramEditorClient.init();
        InstantTeleportSyncPacket.initClient();
        EntityCutClient.init();
        BeamMeltClient.init();
        TemporalImmunitySyncPacket.initClient();
        SpawnVfxGraphPacket.initClient();
        SkillVfxPacket.initClient();
        MagneticSupportPacket.initClient();
        ClientAddonHooks.runClientInits();
        ProficiencyPolicy.initClient();
        AbilityDescriptionFormatter.install(ProficiencyPolicy::client,
                AbilityProgramSpatialRanges::forCategory);
        SkillTuning.initClient();
        PvpSetting.initClient();
        ProficiencySkillSettingsClient.init();
        ClientSyncManager.init();
        ImagPhaseDowsingRodClient.init();
        Accelerator.Client.registerWings();
        AcceleratorAuraVfx.register();
        VectorAccelSonicRingVfx.register();
        ZeroDimensionCutVfx.register();
        PlasmaGeneration.Client.PlasmaVfxClient.register();
        Electromaster.Client.registerSkyStrike();
    }

    public static void initRender() {
        Render.init();
        SpacialExcision.Client.Vfx.init();
        VfxGraphManager.INSTANCE.init();
        if (isUiDebugEnvironment()) {
            var root = Minecraft.getInstance().gameDirectory.toPath().resolve("vfxgraph");
            try {
                Files.createDirectories(root);
            } catch (IOException ignored) {
            }
            VfxGraphManager.INSTANCE.startFileWatcher(root);
        }
        GlowEffect.init();
        ScreenDispatcher.Companion.init();

        renderInitialized = true;
    }

    public static boolean isRenderInitialized() {
        return renderInitialized;
    }

    @SubscribeEvent
    public static void registerHudLayers(RegisterHudLayersEvent event) {
        event.registerAbove(VanillaHudLayers.HOTBAR, academy("after_hotbar"),
                HudManager.INSTANCE::extractAfterHotbar);
    }

    @SubscribeEvent
    public static void onClientStarted(ClientStartedEvent ignored) {
        ImGuiUtilInternal.INSTANCE.bootstrap();
        ImGuiUtilApi.INSTANCE.init();
        initMain();
        initRender();
    }

    @SubscribeEvent
    public static void onClientResourcesReady(ClientResourceLoadFinishedEvent ignored) {
        HudManager.INSTANCE.prepareOpening();
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post ignored) {
        InputSystem.tickMaintainedKeyBindings();
        AbilityControlTabletSpecialRenderer.tickHeldItems();
        ImagPhaseDowsingRodClient.tick();
    }

    @SubscribeEvent
    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(
                Commands.literal("academy")
                        .then(
                                Commands.literal("vfx")
                                        .then(
                                                Commands.literal("spawn")
                                                        .then(
                                                                Commands.argument("graph", StringArgument.word())
                                                                        .executes(ctx -> spawnVfx(ctx.getArgument("graph", String.class), null))
                                                                        .then(
                                                                                Commands.argument("x", FloatArgument.floatArg())
                                                                                        .then(
                                                                                                Commands.argument("y", FloatArgument.floatArg())
                                                                                                        .then(
                                                                                                                Commands.argument("z", FloatArgument.floatArg())
                                                                                                                        .executes(ctx -> spawnVfx(
                                                                                                                                ctx.getArgument("graph", String.class),
                                                                                                                                new Vector3f(
                                                                                                                                        ctx.getArgument("x", Float.class),
                                                                                                                                        ctx.getArgument("y", Float.class),
                                                                                                                                        ctx.getArgument("z", Float.class)
                                                                                                                                )
                                                                                                                        ))
                                                                                                        )
                                                                                        )
                                                                        )
                                                        )
                                        )
                        )
                        .then(Commands.literal("debug")
                                .then(Commands.literal("skillgui")
                                        .executes(_ -> setSkillGuiDebug(AbilityDeveloperLayoutEditor.toggleDebugMode()))
                                        .then(Commands.literal("on")
                                                .executes(_ -> setSkillGuiDebug(true)))
                                        .then(Commands.literal("off")
                                                .executes(_ -> setSkillGuiDebug(false)))
                                        .then(Commands.literal("toggle")
                                                .executes(_ -> setSkillGuiDebug(AbilityDeveloperLayoutEditor.toggleDebugMode())))
                                        .then(Commands.literal("reset")
                                                .executes(_ -> {
                                                    AbilityDeveloperLayoutEditor.resetSession();
                                                    notifyClient("Skill GUI layout reset to built-in defaults.");
                                                    return 1;
                                                }))
                                        .then(Commands.literal("export")
                                                .executes(_ -> {
                                                    try {
                                                        var path = AbilityDeveloperLayoutEditor.exportAll();
                                                        notifyClient("Skill GUI layout exported to " + path.toAbsolutePath());
                                                        return 1;
                                                    } catch (Exception exception) {
                                                        LOGGER.error("Unable to export skill GUI layout", exception);
                                                        notifyClient("Unable to export Skill GUI layout: " + exception.getMessage());
                                                        return 0;
                                                    }
                                                })))
                                .then(Commands.literal("textdump")
                                        .then(Commands.argument("px", FloatArgument.floatArg(1f))
                                                .then(Commands.argument("text", StringArgument.greedyString())
                                                        .executes(ctx -> textDump(
                                                                ctx.getArgument("px", Float.class),
                                                                ctx.getArgument("text", String.class)
                                                        )))))
                                .then(Commands.literal("atlasdump")
                                        .executes(_ -> atlasDump("all"))
                                        .then(Commands.literal("all")
                                                .executes(_ -> atlasDump("all")))
                                        .then(Commands.literal("bitmap")
                                                .executes(_ -> atlasDump("bitmap")))
                                        .then(Commands.literal("msdf")
                                                .executes(_ -> atlasDump("msdf"))))
                                .then(Commands.literal("font")
                                        .executes(_ -> fontDump(""))
                                        .then(Commands.argument("text", StringArgument.greedyString())
                                                .executes(ctx -> fontDump(ctx.getArgument("text", String.class)))))
                                .then(Commands.literal("imgui")
                                        .executes(_ -> setImGuiDebug(ImGuiUIDebugger.INSTANCE.toggle()))
                                        .then(Commands.literal("on")
                                                .executes(_ -> setImGuiDebug(true)))
                                        .then(Commands.literal("off")
                                                .executes(_ -> setImGuiDebug(false)))
                                        .then(Commands.literal("toggle")
                                                .executes(_ -> setImGuiDebug(ImGuiUIDebugger.INSTANCE.toggle())))))
        );
        ClientProfileCommand.register(event.getDispatcher());
        ClientMusicCommand.register(event.getDispatcher());
    }

    private static int setSkillGuiDebug(boolean enabled) {
        AbilityDeveloperLayoutEditor.setDebugMode(enabled);
        notifyClient("Skill GUI layout editor " + (enabled ? "enabled" : "disabled") + '.');
        return 1;
    }

    private static int setImGuiDebug(boolean enabled) {
        if (!Dev.HAS_IM_GUI) {
            notifyClient("ImGui UI inspector is not available on this build.");
            return 0;
        }
        ImGuiUIDebugger.INSTANCE.setEnabled(enabled);
        notifyClient("Academy UI inspector " + (enabled ? "enabled" : "disabled") + '.');
        return 1;
    }

    private static int spawnVfx(String graph, @Nullable Vector3f position) {
        var mc = Minecraft.getInstance();
        if (mc.level == null) {
            notifyClient("No world loaded.");
            return 0;
        }
        var assetId = Identifier.fromNamespaceAndPath("academy", "vfxgraph/" + graph);
        Vector3f target;
        if (position != null) {
            target = position;
        } else if (mc.getCameraEntity() != null) {
            var eye = mc.getCameraEntity().getEyePosition(mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
            target = new Vector3f((float) eye.x, (float) eye.y, (float) eye.z);
        } else {
            target = new Vector3f(0f, 64f, 0f);
        }
        try {
            VfxGraphManager.INSTANCE.spawn(assetId, target).setGameTimeLifetimeSeconds(10);
            notifyClient("Spawned vfx graph: " + assetId);
            return 1;
        } catch (Exception exception) {
            notifyClient("Unable to spawn vfx graph " + assetId + ": " + exception.getMessage());
            return 0;
        }
    }

    private static void notifyClient(String message) {
        var player = Minecraft.getInstance().player;
        if (player != null) player.sendSystemMessage(Component.literal(message));
    }

    private static int textDump(float px, String text) {
        if (!isRenderInitialized()) {
            notifyClient("Text rendering is not initialized yet.");
            return 0;
        }
        var outputDir = UiEnvironment.get().getGameDirectory().resolve("academy").resolve("debug");
        var summaries = new StringBuilder();
        var dumped = 0;
        for (var i = 0; i < text.length(); ) {
            var codepoint = text.codePointAt(i);
            i += Character.charCount(codepoint);
            dumped++;
            var font = FontRepository.INSTANCE.getFont(codepoint);
            var summary = BitmapGlyphDebug.INSTANCE.dump(font, codepoint, px, outputDir);
            summaries.append('\n').append(summary == null
                    ? String.format("U+%06X no outline", codepoint)
                    : summary);
        }
        notifyClient("Dumped " + dumped + " glyph(s) at " + px + "px to " + outputDir + summaries);
        LOGGER.info(
                "Bitmap glyph dump ({}, {}px):\n{}{}", text, px, outputDir, summaries
        );
        return 1;
    }

    private static int atlasDump(String filter) {
        if (!isRenderInitialized()) {
            notifyClient("Text rendering is not initialized yet.");
            return 0;
        }
        var outputDir = UiEnvironment.get().getGameDirectory().resolve("academy").resolve("debug");
        var dumped = new ArrayList<Path>();
        var summary = new StringBuilder();

        if (!"msdf".equals(filter)) {
            var bitmap = AtlasManager.INSTANCE.bitmapIfPresent();
            if (bitmap != null) {
                var files = BitmapAtlasDebugger.INSTANCE.dumpAtlas(bitmap, outputDir, "bitmap_atlas_page");
                dumped.addAll(files);
                summary.append("\nbitmap: ").append(files.size()).append(" page(s)");
            } else {
                summary.append("\nbitmap: no atlas built yet");
            }
        }

        if (!"bitmap".equals(filter)) {
            var atlases = AtlasManager.INSTANCE.msdfAtlases();
            if (atlases.isEmpty()) {
                summary.append("\nmsdf: no atlas built yet");
            }
            for (var entry : atlases.entrySet()) {
                var id = entry.getKey();
                var prefix = "msdf_" + id.getNamespace() + "_"
                        + id.getPath().replace('/', '_').replace('.', '_') + "_page";
                var files = MsdfAtlasDebugger.INSTANCE.dumpAtlas(entry.getValue(), outputDir, prefix);
                dumped.addAll(files);
                summary.append("\nmsdf ").append(id).append(": ").append(files.size()).append(" page(s)");
            }
        }

        notifyClient("Dumped " + dumped.size() + " atlas page(s) to " + outputDir + summary);
        LOGGER.info("Atlas dump ({}): {}{}", filter, outputDir, summary);
        return 1;
    }

    private static int fontDump(String text) {
        var repository = FontRepository.INSTANCE;
        var summary = new StringBuilder(repository.snapshot());
        var cached = repository.cachedResolutions(32);
        if (!cached.isEmpty()) {
            summary.append("\ncachedResolutions(sample)=").append(cached);
        }
        if (!text.isEmpty()) {
            for (var i = 0; i < text.length(); ) {
                var codepoint = text.codePointAt(i);
                i += Character.charCount(codepoint);
                var font = repository.getFont(codepoint);
                summary.append(String.format(
                        "%nU+%04X -> %s (glyphIndex=%d)",
                        codepoint,
                        font.getDescriptor().getIdentifier(),
                        font.glyphIndex(codepoint)
                ));
            }
        }
        LOGGER.info("Font dump: {}", summary);
        notifyClient(summary.toString());
        return 1;
    }

    @SubscribeEvent
    public static void onResizeDisplay(ResizeDisplayEvent event) {
        if (Minecraft.getInstance().isGameLoadFinished()) resize(event.getWidth(), event.getHeight());
    }

    public static void resize(int width, int height) {
        Render.resize();
        PostEffect.resize(width, height);
        HudManager.INSTANCE.rebuildHudLayouts();
    }

    @SubscribeEvent
    public static void onClientPauseChange(ClientPauseChangeEvent.Post ignored) {
        Config.INSTANCE.save();
    }

    public static void closeClientResources() {
        var failures = new UiFailures();
        failures.attempt(TemporalClientRuntime::reset);
        failures.attempt(ClientAddonHooks::runDisconnectCleanups);
        failures.attempt(ImGuiUtilApi.INSTANCE::close);
        failures.attempt(HudManager.INSTANCE::close);
        failures.attempt(AccountAvatarCache.INSTANCE::clear);
        failures.attempt(AlbumArtworkCache.INSTANCE::clear);
        var resources = uiResources;
        uiResources = null;
        if (resources != null) failures.attempt(resources::close);
        failures.attempt(SpacialExcision.Client.Vfx::close);
        failures.attempt(PostEffect::close);
        failures.attempt(() -> GlowEffect.getInstance().close());
        failures.attempt(VfxContexts::close);
        failures.attempt(VfxGraphManager.INSTANCE::close);
        failures.attempt(Render::close);
        failures.throwIfAny();
    }

    @SubscribeEvent
    public static void onClientLoggingOut(ClientPlayerNetworkEvent.LoggingOut ignored) {
        InputSystem.cancelPendingTaps();
        ChunkMapClientState.clear();
        TemporalClientRuntime.reset();
    }

    @SubscribeEvent
    public static void onExtractBlockOutlineRenderState(ExtractBlockOutlineRenderStateEvent event) {
        var state = event.getBlockState();
        var pillar = state.getBlock() == Blocks.WIND_GEN_PILLAR.get();
        var base = state.getBlock() == Blocks.WIND_GEN_BASE.get();
        var top = state.getBlock() == Blocks.WIND_GEN_TOP.get();
        if (pillar || base || top) {
            event.addCustomRenderer((
                    blockOutlineRenderState,
                    bufferSource,
                    poseStack,
                    levelRenderState
            ) -> {
                poseStack.pushPose();
                var pos = blockOutlineRenderState.pos();
                var cam = levelRenderState.cameraRenderState.pos;
                var camX = cam.x;
                var camY = cam.y;
                var camZ = cam.z;
                poseStack.translate(pos.getX() - camX + 0.5f, pos.getY() - camY, pos.getZ() - camZ + 0.5f);
                if (top) poseStack.scale(1, 1f / 16f, 1);
                if (base && state.getValue(MultiBlock.TYPE) == MultiBlock.MultiBlockType.MAIN) {
                    poseStack.scale(1, 15 / 16f, 1);
                    poseStack.translate(0, 1 / 16f, 0);
                }
                poseStack.rotate(Axis.YN.rotationDegrees(22.5f));
                bufferSource.submitCustomGeometry(poseStack, RenderTypes.lines(), (pose, buffer) -> {
                    var ps = new PoseStack();
                    ps.last().set(pose);
                    CylinderRenderer.renderCylinderWireframe(
                            ps,
                            buffer,
                            WindGenPillarRenderer.PILLAR_OUTLINE_VERTEX_BUFFER,
                            0, 0, 0, 0.4f
                    );
                });

                poseStack.popPose();
                return pillar || (
                        base && (state.getValue(MultiBlock.TYPE) == MultiBlock.MultiBlockType.SUBJECT)
                );
            });
        }
    }

    @SubscribeEvent
    public static void onEntityRenderersAddLayers(EntityRenderersEvent.AddLayers event) {
        for (var skin : event.getSkins()) {
            var renderer = event.getPlayerRenderer(skin);
            if (renderer != null) renderer.addLayer(new LightShieldEffectRenderer(renderer));
        }
        for (var type : event.getEntityTypes()) {
            var renderer = event.getRenderer(type);
            if (renderer instanceof LivingEntityRenderer<?, ?, ?>) {
                addAbilityLayers(UncheckedUtil.uncheckedCast(renderer));
            }
        }
    }

    private static <T extends LivingEntity, S extends LivingEntityRenderState, M extends EntityModel<? super S>>
    void addAbilityLayers(
            LivingEntityRenderer<T, S, M> renderer
    ) {
        renderer.addLayer(new QuantumInterferenceLayer<>(renderer));
        renderer.addLayer(new CloudroomLayer<>(renderer));
    }

    @SubscribeEvent
    public static void onRegisterRenderStateModifiers(RegisterRenderStateModifiersEvent event) {
        event.registerAvatarEntityModifier(new AvatarRenderStateModifier() {
            @Override
            public <T extends Avatar & ClientAvatarEntity> void accept(T avatar, AvatarRenderState renderState) {
                ForcedEvolution.Client.extract(avatar, renderState, renderState.partialTick);
                AbilityDeveloperSleepClient.extract(avatar, renderState);
                if (!TemporalAnimationHistory.playing(avatar)) {
                    WingFlightAnimationClient.prepareRenderState(avatar, renderState, 0.0f);
                    SkillCastAnimationClient.prepareRenderState(avatar, renderState, 0.0f);
                }
                renderState.setRenderData(LightShieldEffectRenderer.CONTEXT_KEY,
                        avatar.getData(AttachmentTypes.LIGHT_SHIELD_ACTIVE.get()));
                renderState.setRenderData(CloudroomLayer.VISIBLE,
                        CloudroomLayer.shouldReveal(avatar));
            }
        });
        event.registerEntityModifier(
                new TypeToken<LivingEntityRenderer<LivingEntity, LivingEntityRenderState, ?>>() {
                },
                living()
        );
    }

    private static BiConsumer<LivingEntity, LivingEntityRenderState> living() {
        return (livingEntity, livingEntityRenderState) -> {
            if (livingEntity instanceof Zombie) {
                livingEntityRenderState.setRenderData(ErodedZombieModel.WOUNDS,
                        livingEntity.getExistingDataOrNull(AttachmentTypes.ZOMBIE_EROSION.get()));
            }
            livingEntityRenderState.setRenderData(
                    QuantumInterferenceLayer.CONTEXT_KEY,
                    livingEntity.getExistingDataOrNull(AttachmentTypes.QUANTUM_DATA.get())
            );
            livingEntityRenderState.setRenderData(CloudroomLayer.VISIBLE,
                    CloudroomLayer.shouldReveal(livingEntity));
        };
    }

    private static void registerParticleProviders(IEventBus bus) {
        var particles = DependentDeferredRegister.createParticleProviders(AcademyCraft.MOD_ID);
        particles.registerSpriteRegistration(ParticleTypes.IMAG_PHASE_LEAVES, ImagPhaseLeavesParticle.Provider::new);
        particles.registerSpriteRegistration(ParticleTypes.IMAG_PHASE_FLUID, sprites ->
                (_, level, x, y, z, xSpeed, ySpeed, zSpeed, random) -> {
                    var particle = new ImagPhaseFluidParticle(
                            level, sprites, x, y, z, xSpeed, ySpeed, zSpeed, random
                    );
                    particle.scale(0.5F + random.nextFloat() * 0.25F);
                    int[][] colors = {
                            {245, 144, 144}, {178, 232, 243}, {209, 170, 225},
                            {243, 182, 224}, {196, 238, 156}
                    };
                    var color = colors[random.nextInt(colors.length)];
                    particle.setColor(
                            Math.clamp(color[0] + random.nextInt(-20, 20), 0, 255) / 255.0F,
                            Math.clamp(color[1] + random.nextInt(-20, 20), 0, 255) / 255.0F,
                            Math.clamp(color[2] + random.nextInt(-20, 20), 0, 255) / 255.0F
                    );
                    return particle;
                });
        particles.registerSpriteRegistration(ParticleTypes.VECTOR_BLAST, VectorBlastParticle.Provider::new);
        particles.registerSpriteRegistration(ParticleTypes.BLOOD_SPLASH, BloodSplashParticle.Provider::new);
        particles.registerSpriteRegistration(ParticleTypes.BLOOD_SPRAY_GROUND, BloodSprayParticle.Provider::new);
        particles.registerSpriteRegistration(ParticleTypes.BLOOD_SPRAY_WALL, BloodSprayParticle.Provider::new);
        particles.register(bus);
    }

    @SubscribeEvent
    public static void onRegisterSpecialModelRenderer(RegisterEvent event) {
        event.register(ClientRegistries.SPECIAL_MODEL_RENDERER_TYPE, registry -> {
            registry.register(academy("wireless_node"), WirelessNodeSpecialRenderer.Unbaked.MAP_CODEC);
            registry.register(academy("ability_control_tablet"), AbilityControlTabletSpecialRenderer.Unbaked.MAP_CODEC);
            registry.register(academy("omni_crafting_table"), OmniCraftingTableSpecialRenderer.Unbaked.MAP_CODEC);
            registry.register(academy("solar_gen"), SolarGenSpecialRenderer.Unbaked.MAP_CODEC);
            registry.register(academy("imag_phase_dowsing_rod"), ImagPhaseDowsingRodSpecialRenderer.Unbaked.MAP_CODEC);
        });
    }

    @SubscribeEvent
    public static void onRegisterClientExtensions(RegisterClientExtensionsEvent event) {
        event.registerItem(new IClientItemExtensions() {
            @Override
            public HumanoidModel.ArmPose getArmPose(
                    LivingEntity entity,
                    InteractionHand hand,
                    ItemStack stack
            ) {
                return HumanoidModel.ArmPose.CROSSBOW_HOLD;
            }
        }, Items.IMAG_PHASE_DOWSING_ROD.get());
    }

    @SubscribeEvent
    public static void onRegisterFluidModels(RegisterFluidModelsEvent event) {
        var still = new Material(vanilla("block/water_still"));
        var flowing = new Material(vanilla("block/water_flow"));
        var overlay = new Material(vanilla("block/water_overlay"));
        var model = new FluidModel.Unbaked(
                still,
                flowing,
                overlay,
                FluidTintSources.constant(0x9908050D),
                ImagPhaseFluidRenderer.INSTANCE
        );
        event.register(Fluids.IMAG_PHASE, model);
    }


    public static final class Config {
        public static final File CLIENT_CONFIG_FILE;
        public static final AcademyCraftConfig INSTANCE;

        static {
            CLIENT_CONFIG_FILE = new File(
                    Minecraft.getInstance().gameDirectory,
                    "config" + File.separator + AcademyCraft.MOD_ID + "-client" + ".json"
            );
            FileUtil.checkFile(CLIENT_CONFIG_FILE);
            INSTANCE = new AcademyCraftConfig(CLIENT_CONFIG_FILE);
        }

        private Config() {
        }
    }

}
