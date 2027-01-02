package org.academy;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.api.common.ability.sovereignty.ControlSovereignty;
import org.academy.api.common.ability.sovereignty.SovereigntyPolicy;
import org.academy.api.common.misaka.MisakaComputeAccess;
import org.academy.api.common.misaka.MisakaNAT;
import org.academy.api.common.misaka.MisakaRelayAccess;
import org.academy.api.common.profiler.AcademyProfiler;
import org.academy.api.common.util.FileUtil;
import org.academy.api.server.ability.ServerAddonHooks;
import org.academy.api.server.time.TemporalService;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.accelerator.reflection.VectorReflectionRuntime;
import org.academy.internal.common.ability.proficiency.ProficiencySkillSettings;
import org.academy.internal.common.ability.program.AbilityProgramManager;
import org.academy.internal.common.ability.program.ServerProgramScheduler;
import org.academy.internal.common.network.*;
import org.academy.internal.common.network.misaka.MisakaPackets;
import org.academy.internal.common.world.damagesource.DamageCompletionTracker;
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting;
import org.academy.internal.common.world.damagesource.FriendlyFireSetting;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.common.world.item.CoinItem;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.academy.internal.server.ability.EntityAbilityRuntime;
import org.academy.internal.server.config.AbilityConfig;
import org.academy.internal.server.config.DimensionEffectsConfig;
import org.academy.internal.server.config.GenericConfig;
import org.academy.internal.server.config.MusicConfig;
import org.academy.internal.server.entity.SurvivalDefenseRuntime;
import org.academy.internal.server.misaka.MisakaComputeDevicesBootstrap;
import org.academy.internal.server.misaka.SatelliteMisakaRelayAccess;
import org.academy.internal.server.misaka.ServerMisakaComputeAccess;
import org.academy.internal.server.misaka.WirelessForwardingMisakaNAT;
import org.academy.internal.server.music.MusicRoomManager;
import org.academy.internal.server.music.ResolveService;
import org.academy.internal.server.music.ServerJukeboxManager;
import org.academy.internal.server.music.SharedAccountService;
import org.academy.internal.server.time.TemporalRuntime;
import org.academy.internal.server.wireless.WirelessManager;
import org.academy.internal.server.world.level.storage.WorldData;
import org.academy.internal.server.world.level.storage.WorldDataStore;
import org.slf4j.Logger;
import java.nio.file.Path;

@EventBusSubscriber
public final class AcademyCraftServer {
    private static final Logger LOGGER = AcademyCraft.getLogger();
    private static final long SAVE_INTERVAL_TICKS = 20 * 60;
    private static final long SAVE_RETRY_TICKS = 20 * 30;
    private static final long SAVE_REQUEST_DELAY_TICKS = 20;
    private static Object activeToken = new Object();
    private final MinecraftServer server;
    private final AcademyCraftConfig serverConfig;
    private final WorldDataStore worldDataStore;
    private final AbilitySystemServer abilitySystemServer;
    private final DamageCompletionTracker damageCompletionTracker;
    private final AbilityConfig abilityConfig;
    private final GenericConfig genericConfig;
    private final MusicConfig musicConfig;
    private final DimensionEffectsConfig dimensionEffectsConfig;
    private final VectorReflectionRuntime vectorReflectionRuntime;
    private final TemporalRuntime temporalRuntime;
    private final Object token = new Object();
    private boolean stopped;
    private long nextSaveTick = SAVE_INTERVAL_TICKS;

    private AcademyCraftServer(MinecraftServerContext context) {
        server = context.getMinecraftServer();
        dimensionEffectsConfig = DimensionEffectsConfig.load(server.getServerDirectory()
                .resolve("config").resolve(DimensionEffectsConfig.FILE_NAME));

        var worldDataFile = server.getWorldPath(
                LevelResource.ROOT).resolve(AcademyCraft.MOD_ID + ".json"
        ).toFile();

        serverConfig = context.getAcademyCraftServerConfig();

        abilityConfig = serverConfig.getConfig(AbilityConfig.KEY);
        abilityConfig.seed("single_high_speed_electron_beam")
                .floatMap.putIfAbsent("attackDelayTicks", 10.0f);
        genericConfig = serverConfig.getConfig(GenericConfig.KEY);
        AbilitySystemServer.setDevMode(genericConfig.general.devMode);
        GenericConfig.setHackAllDamageVitalSuppressionEnabled(genericConfig.general.hackAllDamageVitalSuppression);
        serverConfig.save();

        var worldData = WorldData.getWorldData(worldDataFile);
        worldDataStore = new WorldDataStore(worldData, worldDataFile.toPath());
        temporalRuntime = new TemporalRuntime(server);
        vectorReflectionRuntime = new VectorReflectionRuntime(server);
        damageCompletionTracker = new DamageCompletionTracker();
        musicConfig = serverConfig.getConfig(MusicConfig.KEY);
        try {
            abilitySystemServer = new AbilitySystemServer(context, worldData, abilityConfig);
            activeToken = token;
            context.setAcademyCraftServer(this);
            abilitySystemServer.init();
            WirelessManager.initServer();
            EntityAbilityRuntime.install();
            NativeStructureUsePacket.initServer();
            NativeStructureMinePacket.initServer();
            SubLevelInteractPacket.initServer();
            SubLevelMiningPacket.initServer();
            EntityExecutionAckPacket.initServer();
            MisakaPackets.initServer();
            MisakaNAT.install(WirelessForwardingMisakaNAT.INSTANCE);
            MisakaRelayAccess.install(SatelliteMisakaRelayAccess.INSTANCE);
            MisakaComputeAccess.install(ServerMisakaComputeAccess.INSTANCE);
            ServerMisakaComputeAccess.INSTANCE.bindServer(server);
            MisakaComputeDevicesBootstrap.registerBuiltins();

            PvpSetting.initServer();
            FriendlyFireSetting.initServer();
            DestroyBlocksSetting.initServer();
            ProficiencySkillSettings.initServer();
            MusicSyncPackets.initServer();
            MusicRoomManager.initServer(server, musicConfig);
            ServerJukeboxManager.initServer(server, musicConfig);
            SharedAccountService.init(musicConfig);
            ResolveService.init(musicConfig);
            MusicAccountPackets.initServer();
            PlayerLeftClickSwingPacket.initServer();
            CoinItem.initServer();
            MagneticHookActionPacket.initServer();
            AbilityProgramManager.initServer();
        } catch (RuntimeException | Error failure) {
            if (activeToken == token) stop(false);
            else cleanup(temporalRuntime::shutdown);
            throw failure;
        }
    }

    public static AcademyCraftConfig loadServerConfig(Path serverDirectory) {
        var file = serverDirectory.resolve("config").resolve(AcademyCraft.MOD_ID + "-server.json").toFile();
        FileUtil.checkFile(file);
        AcademyCraftConfig.registerTypeHandler(AbilityConfig.KEY, AbilityConfig.Action.INSTANCE);
        AcademyCraftConfig.registerTypeHandler(GenericConfig.KEY, GenericConfig.Action.INSTANCE);
        AcademyCraftConfig.registerTypeHandler(SovereigntyPolicy.KEY, new SovereigntyPolicy.Action());
        AcademyCraftConfig.registerTypeHandler(MusicConfig.KEY, MusicConfig.Action.INSTANCE);
        var config = new AcademyCraftConfig(file);
        config.getConfig(GenericConfig.KEY);
        ControlSovereignty.configure(config.getConfig(SovereigntyPolicy.KEY));
        return config;
    }

    @SubscribeEvent
    public static void loadConfig(ServerAboutToStartEvent event) {
        event.getServer().getAcademyCraftServerConfig();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void init(ServerStartedEvent event) {
        new AcademyCraftServer(event.getServer());
        AcademyProfiler.registerThread(event.getServer().getRunningThread());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        var server = event.getServer();
        if (server.hasAcademyCraftServer()) server.getAcademyCraftServer().stop(true);
    }

    private static void cleanup(Runnable step) {
        try {
            step.run();
        } catch (Throwable failure) {
            LOGGER.error("Server cleanup failed", failure);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onServerStopped(ServerStoppedEvent event) {
        var server = event.getServer();
        if (!server.hasAcademyCraftServer()) return;
        var instance = server.getAcademyCraftServer();
        instance.stop(true);
        var store = instance.worldDataStore;
        try {
            store.finishSave();
        } catch (RuntimeException error) {
            LOGGER.error("Pending Academy world data save failed; retrying at shutdown", error);
        }
        try {
            store.startSave();
            store.finishSave();
        } catch (RuntimeException error) {
            LOGGER.error("Failed to flush Academy world data at shutdown", error);
        }
    }

    public static boolean isImagPhaseGenerationEnabled(ServerLevel level) {
        return isImagPhaseGenerationEnabledForServer(level.getServer());
    }

    static boolean isImagPhaseGenerationEnabledForServer(MinecraftServerContext context) {
        return context.getAcademyCraftServerConfig().<GenericConfig>getConfig(GenericConfig.KEY)
                .worldgen.generateImagPhaseLakes;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void tickAbilityPrograms(ServerTickEvent.Post event) {
        var server = event.getServer();
        SurvivalDefenseRuntime.tickAll(server);
        ServerProgramScheduler.tick(server);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        var server = event.getServer();
        var instance = server.getAcademyCraftServer();
        MusicRoomManager.tick(server);
        ServerJukeboxManager.tick(server);
        instance.saveWorldDataOnTick(server.getTickCount());
    }

    @SubscribeEvent
    public static void onLevelSave(LevelEvent.Save event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || level != level.getServer().overworld()
                || !level.getServer().hasAcademyCraftServer()) return;
        level.getServer().getAcademyCraftServer().requestWorldDataSave();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !player.serverLevel().getServer().hasAcademyCraftServer()) return;
        player.serverLevel().getServer().getAcademyCraftServer().requestWorldDataSave();
    }

    private void stop(boolean save) {
        if (stopped) return;
        stopped = true;
        var active = activeToken == token;
        cleanup(() -> ServerProgramScheduler.clear(server));
        if (active) {
            cleanup(AbilityProgramManager::clear);
            cleanup(() -> ServerAddonHooks.onServerStopping(server));
        }
        cleanup(() -> VectorReflectionRuntime.shutdown(server));
        cleanup(abilitySystemServer::onServerStopping);
        if (active) {
            cleanup(() -> MisakaNAT.install(null));
            cleanup(() -> MisakaRelayAccess.install(null));
            cleanup(() -> MisakaComputeAccess.install(null));
            cleanup(ServerMisakaComputeAccess.INSTANCE::clearServer);
            cleanup(SurvivalDefenseRuntime::shutdown);
        }
        cleanup(temporalRuntime::shutdown);
        if (save && active) cleanup(serverConfig::save);
        cleanup(() -> MusicRoomManager.shutdown(server, save));
        cleanup(() -> ServerJukeboxManager.shutdown(server));
        if (active) {
            cleanup(AcademyProfiler::stopSampling);
            cleanup(AcademyProfiler::stopZoneCapture);
        }
        cleanup(() -> AcademyProfiler.unregisterThread(server.getRunningThread()));
    }

    public AbilitySystemServer getAbilitySystemServer() {
        return abilitySystemServer;
    }

    public DamageCompletionTracker getDamageCompletionTracker() {
        return damageCompletionTracker;
    }

    public GenericConfig getGenericConfig() {
        return genericConfig;
    }

    public MusicConfig getMusicConfig() {
        return musicConfig;
    }

    public DimensionEffectsConfig getDimensionEffectsConfig() {
        return dimensionEffectsConfig;
    }

    public TemporalService getTemporalService() {
        return temporalRuntime;
    }

    public AbilityConfig getAbilityConfig() {
        return abilityConfig;
    }

    private void requestWorldDataSave() {
        nextSaveTick = Math.min(nextSaveTick, (long) server.getTickCount() + SAVE_REQUEST_DELAY_TICKS);
    }

    private void saveWorldDataOnTick(long currentTick) {
        try {
            worldDataStore.finishCompletedSave();
            if (currentTick >= nextSaveTick && !worldDataStore.isSaving()) {
                worldDataStore.startSave();
                nextSaveTick = currentTick + SAVE_INTERVAL_TICKS;
            }
        } catch (RuntimeException e) {
            LOGGER.error("Failed to save WorldData; dirty player data will be retried", e);
            nextSaveTick = currentTick + SAVE_RETRY_TICKS;
        }
    }

    public VectorReflectionRuntime getVectorReflectionRuntime() {
        return vectorReflectionRuntime;
    }
}
