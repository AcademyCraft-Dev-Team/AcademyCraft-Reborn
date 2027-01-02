package org.academy.api.server.ability;

import org.misaka.api.server.network.ServerReceiveContext;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.*;
import org.academy.api.common.ability.darkmatter.DarkmatterResourceService;
import org.academy.api.common.ability.event.AbilityOverloadEvent;
import org.academy.api.common.ability.event.AbilityRecoveryEvent;
import org.academy.api.common.data.AbilityData;
import org.academy.api.common.profiler.AcademyProfiler;
import org.academy.api.common.registries.Registries;
import org.academy.api.common.util.MathUtil;
import org.academy.api.common.wireless.WirelessUser;
import org.academy.api.server.ability.electromaster.IronSandResourceService;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.ability.development.AbilityDevelopmentAccess;
import org.academy.internal.common.ability.level0.skills.OutputControl;
import org.academy.internal.common.advancement.AbilityAdvancements;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.skilldata.SkillData;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.server.ability.*;
import org.academy.internal.server.config.AbilityConfig;
import org.academy.internal.server.world.level.storage.Player;
import org.academy.internal.server.world.level.storage.WorldData;
import org.academy.api.common.ability.program.ProgramActionRejection;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.slf4j.Logger;

import java.net.URL;
import java.security.ProtectionDomain;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public final class AbilitySystemServer {
    private static final Logger LOGGER = AcademyCraft.getLogger();
    private static final StackWalker STATE_STACK_WALKER = StackWalker.getInstance(
            StackWalker.Option.RETAIN_CLASS_REFERENCE
    );
    private static final ConcurrentHashMap<UUID, DevelopData> DEVELOP_DATA_MAP = new ConcurrentHashMap<>();
    private static volatile boolean DEV_MODE = false;
    private final Map<UUID, Set<ServerContext>> activeContexts;
    private final SkillDataManager skillDataManager;
    private final PlayerDataManager playerDataManager;
    private final PlayerCPManager playerCPManager;
    private final DarkmatterResourceManager darkmatterResourceManager;
    private final AeromanipResourceManager aeromanipResourceManager;
    private final IronSandResourceManager ironSandResourceManager;
    private final PropsManager propsManager;
    private final SyncManager syncManager;
    private final MinecraftServer minecraftServer;
    private final InitialAbilityRecommendationCache initialAbilityRecommendations =
            new InitialAbilityRecommendationCache();

    private final Deque<Runnable> bindings = new ArrayDeque<>();
    private boolean initialized;
    private boolean stopped;

    public AbilitySystemServer(MinecraftServerContext context, WorldData worldData, AbilityConfig abilityConfig) {
        minecraftServer = context.getMinecraftServer();
        syncManager = new SyncManager(context);

        playerDataManager = new PlayerDataManager(worldData, syncManager);

        playerCPManager = new PlayerCPManager(playerDataManager, abilityConfig, syncManager);

        darkmatterResourceManager = new DarkmatterResourceManager(
                playerDataManager, playerCPManager, syncManager);

        aeromanipResourceManager = new AeromanipResourceManager(
                playerDataManager, playerCPManager, syncManager);

        propsManager = new PropsManager(playerDataManager, syncManager);

        skillDataManager = new SkillDataManager(playerDataManager, syncManager);
        ironSandResourceManager = new IronSandResourceManager(playerDataManager, playerCPManager, syncManager);
        skillDataManager.setOnSkillLevelUp((uuid, levelsGained) ->
                playerCPManager.refreshCommonSkillBonuses(uuid));
        skillDataManager.setOnSkillSetChanged(playerCPManager::refreshCommonSkillBonuses);
        skillDataManager.setOnProficiencyGain((uuid, amount) -> {
            playerCPManager.addLevelProgress(uuid, amount);
            playerCPManager.refreshCommonSkillBonuses(uuid);
        });

        activeContexts = new ConcurrentHashMap<>();
    }

    public void init() {
        if (initialized || stopped) throw new IllegalStateException("Ability system already initialized or closed");
        initialized = true;
        try {
            bindSubsystem(playerDataManager, SyncTypes.ABILITY_CATEGORY);
            bindSubsystem(playerCPManager, SyncTypes.CP_DATA);
            bindSubsystem(darkmatterResourceManager, SyncTypes.DARKMATTER_STATE);
            bindSubsystem(aeromanipResourceManager, SyncTypes.AEROMANIP_RESOURCE);
            bindSubsystem(propsManager, SyncTypes.PROPS_DATA);
            bindSubsystem(skillDataManager, SyncTypes.SKILL_DATA);
            bindSubsystem(ironSandResourceManager, SyncTypes.IRON_SAND_RESOURCE);
            subscribe(playerCPManager);
            subscribe(propsManager);
            subscribe(this);
            MisakaNetworkServer.NETWORK_MANAGER.register(AbilitySystemServer.class);
            for (var category : Registries.ABILITY_CATEGORIES) {
                category.initServer(minecraftServer);
            }
            for (var skill : Registries.SKILLS) {
                skill.initServer(minecraftServer);
            }
        } catch (RuntimeException | Error failure) {
            onServerStopping();
            throw failure;
        }
    }

    public static boolean isDevMode() {
        return DEV_MODE;
    }

    public static void setDevMode(boolean devMode) {
        if (DEV_MODE != devMode) {
            DEV_MODE = devMode;
            LOGGER.warn("DEV_MODE changed to {}", devMode);
        }
    }

    @SubscribePacket
    public static void handleStopDev(StopDevPacket packet, ServerReceiveContext received) {
        var player = received.player();
        var source = packet.getSource();
        if (source instanceof DevelopmentSource.BlockDevelopmentSource(var pos)
                && player.position().distanceToSqr(Vec3.atCenterOf(pos)) > 64.0) {
            return;
        }

        var data = DEVELOP_DATA_MAP.get(player.getUUID());
        if (data != null && source.equals(data.getDeveloperSource())) {
            data.abort();
        }
    }

    public static LearnSkillPacket.Response handleLearnSkill(LearnSkillPacket payload, ServerReceiveContext received) {
        // Legacy instant-learning requests are deliberately rejected. Learning must use StartSkillDevPacket.
        return new LearnSkillPacket.Response(false);
    }

    public static StartSkillDevPacket.Response handleStartSkillDev(StartSkillDevPacket payload, ServerReceiveContext received) {
        var player = received.player();
        var source = payload.getSource();
        var developer = AbilityDeveloperSources.resolve(player, source);
        if (developer == null) {
            return new StartSkillDevPacket.Response(false, "Invalid developer");
        }
        var level = player.level();

        var skillKey = payload.getSkillName();
        var skillId = Identifier.tryParse(skillKey);
        if (skillId == null) {
            return new StartSkillDevPacket.Response(false, "Invalid skill id");
        }
        var skillRef = Registries.SKILLS.get(skillId);
        if (skillRef.isEmpty()) {
            return new StartSkillDevPacket.Response(false, "Unknown skill");
        }
        var skill = skillRef.get().value();
        if (!LearningHelper.isDevelopable(skill)) {
            return new StartSkillDevPacket.Response(false, "Skill is not available yet");
        }
        var recommendedLevel = skill.getRecommendedLevel().getLevelCode();
        if (!AbilityDevelopmentAccess.canLearnSkill(source, recommendedLevel)) {
            return new StartSkillDevPacket.Response(
                    false,
                    "Portable developer only supports level 1-3 skills"
            );
        }
        var server = level.getServer();
        var instance = server.getAcademyCraftServer().getAbilitySystemServer();
        var playerData = instance.playerDataManager.getData(player.getUUID());
        if (playerData == null) return new StartSkillDevPacket.Response(false, "Player data unavailable");
        var developData = getDevelopData(player.getUUID());
        if (developData.isDeveloping()) {
            return new StartSkillDevPacket.Response(false, "Already developing");
        }
        if (!skill.isAccessible(player)) {
            return new StartSkillDevPacket.Response(false, "Skill access is locked");
        }
        if (isPlayerUnavailableForDevelopment(player)) {
            return new StartSkillDevPacket.Response(false, "Player cannot develop abilities now");
        }

        if (!LearningHelper.isSkillAvailableForCategory(
                instance.getPlayerAbilityCategory(player.getUUID()), skill
        )) {
            return new StartSkillDevPacket.Response(false, "Skill is not available for the current category");
        }

        for (var dep : skill.getDependencies()) {
            if (!playerData.isSkillLearned(dep.getKeyString())) {
                return new StartSkillDevPacket.Response(false, "Dependencies not met");
            }
        }

        if (playerData.isSkillLearned(skillKey)) {
            return new StartSkillDevPacket.Response(false, "Already learned");
        }

        var playerLevel = instance.getPlayerLevel(player.getUUID());
        if (playerLevel < recommendedLevel) {
            return new StartSkillDevPacket.Response(false, "Level too low");
        }

        if (developer.extractEnergy(skill.getEnergyCostToLearn(), true) < skill.getEnergyCostToLearn()) {
            return new StartSkillDevPacket.Response(false, "Insufficient energy");
        }

        for (var cond : skill.getDevConditions()) {
            if (cond.accepts(player, developer)) continue;
            return new StartSkillDevPacket.Response(false, cond.getHintText());
        }

        var started = developData.start(new DevelopAction() {
            @Override
            public int getTotalTicks() {
                return 200; // 10 seconds at 20 ticks/sec
            }

            @Override
            public int getEnergyCost() {
                return skill.getEnergyCostToLearn();
            }

            @Override
            public String getTargetId() {
                return skillKey;
            }

            @Override
            public boolean validate(ServerPlayer sp, WirelessUser dev) {
                return canDevelopSkill(sp, dev, skill, source);
            }

            @Override
            public void onComplete(ServerPlayer sp, WirelessUser dev) {
                instance.addPlayerSkill(sp, skillKey);
            }
        }, source, player.level().dimension());

        return new StartSkillDevPacket.Response(started, started ? "Started" : "Already developing");
    }

    public static StartLevelDevPacket.Response handleStartLevelDev(StartLevelDevPacket payload, ServerReceiveContext received) {
        var player = received.player();
        var source = payload.getSource();
        var developer = AbilityDeveloperSources.resolve(player, source);
        if (developer == null) {
            return new StartLevelDevPacket.Response(false, "Invalid developer");
        }
        var level = player.level();

        var server = level.getServer();
        var instance = server.getAcademyCraftServer().getAbilitySystemServer();
        var playerData = instance.playerDataManager.getData(player.getUUID());
        if (playerData == null) return new StartLevelDevPacket.Response(false, "Player data unavailable");
        var currentCategory = instance.getPlayerAbilityCategory(player.getUUID());
        var initialDevelopment = currentCategory == AbilityCategories.LEVEL0.get();
        var mode = payload.getMode();
        if (!initialDevelopment && mode != StartLevelDevPacket.Mode.DIRECT) {
            return new StartLevelDevPacket.Response(
                    false,
                    "P.R.O.P.S confirmation is only available for initial development"
            );
        }
        var currentLevel = instance.getPlayerLevel(player.getUUID());
        var developData = getDevelopData(player.getUUID());
        if (developData.isDeveloping()) {
            return new StartLevelDevPacket.Response(false, "Already developing");
        }
        if (!initialDevelopment && currentLevel >= 5) {
            return new StartLevelDevPacket.Response(false, "Already max level");
        }

        if (!initialDevelopment && !instance.canPlayerLevelUp(player.getUUID())) {
            return new StartLevelDevPacket.Response(false, "Ability exp not full");
        }

        // A missing category is always the initial Level 0 development, even if a legacy save
        // contains an inconsistent CP level. Completing it repairs the player to category Level 1.
        var plan = LevelDevelopmentPlan.create(initialDevelopment, currentLevel);
        if (!AbilityDevelopmentAccess.canDevelopAbilityLevel(source, plan.targetLevel())) {
            return new StartLevelDevPacket.Response(
                    false,
                    "Ability levels 4-5 require the full-size Ability Developer"
            );
        }
        var cost = plan.energyCost();
        if (!canDevelopLevel(
                player, source, currentCategory, currentLevel,
                plan.targetLevel(), initialDevelopment, cost
        )) {
            return new StartLevelDevPacket.Response(false, "Development conditions not met");
        }
        if (developer.extractEnergy(cost, true) < cost) {
            return new StartLevelDevPacket.Response(false, "Insufficient energy");
        }

        AbilityCategory selectedInitialCategory = null;
        if (initialDevelopment) {
            var propsData = playerData.getPropsData();
            if (mode == StartLevelDevPacket.Mode.DIRECT && propsData.isStarted()) {
                mode = StartLevelDevPacket.Mode.PREVIEW;
            }
            if (mode == StartLevelDevPacket.Mode.PREVIEW) {
                if (!propsData.isStarted()) {
                    return new StartLevelDevPacket.Response(false, "P.R.O.P.S is not initialized");
                }
                var recommendation = InitialAbilitySelector.choose(
                        Registries.ABILITY_CATEGORIES,
                        propsData::get
                );
                if (recommendation != null) {
                    instance.initialAbilityRecommendations.put(
                            player.getUUID(),
                            recommendation,
                            player.level().dimension().identifier(),
                            source.cacheKey(),
                            player.level().getGameTime()
                    );
                    return new StartLevelDevPacket.Response(
                            StartLevelDevPacket.Response.Status.CONFIRMATION_REQUIRED,
                            "P.R.O.P.S confirmation required",
                            recommendation.getKey()
                    );
                }
                mode = StartLevelDevPacket.Mode.DIRECT;
            }

            if (mode == StartLevelDevPacket.Mode.ACCEPT_PROPS
                    || mode == StartLevelDevPacket.Mode.RANDOM) {
                var recommendation = instance.initialAbilityRecommendations.consume(
                        player.getUUID(),
                        player.level().dimension().identifier(),
                        source.cacheKey(),
                        player.level().getGameTime()
                );
                if (recommendation == null || !propsData.isStarted()) {
                    return new StartLevelDevPacket.Response(false, "P.R.O.P.S recommendation expired");
                }
                selectedInitialCategory = mode == StartLevelDevPacket.Mode.ACCEPT_PROPS
                        ? recommendation
                        : chooseInitialAbilityCategory();
            } else if (mode == StartLevelDevPacket.Mode.DIRECT) {
                instance.initialAbilityRecommendations.clear(player.getUUID());
                selectedInitialCategory = chooseInitialAbilityCategory();
            } else {
                return new StartLevelDevPacket.Response(false, "Invalid initial development mode");
            }
        }

        var frozenInitialCategory = selectedInitialCategory;

        var started = developData.start(new DevelopAction() {
            @Override
            public int getTotalTicks() {
                return 400; // 20 seconds
            }

            @Override
            public int getEnergyCost() {
                return cost;
            }

            @Override
            public String getTargetId() {
                return DevelopAction.LEVEL_TARGET_ID;
            }

            @Override
            public boolean validate(ServerPlayer sp, WirelessUser dev) {
                return canDevelopLevel(
                        sp, source,
                        currentCategory,
                        currentLevel,
                        plan.targetLevel(),
                        initialDevelopment,
                        cost
                );
            }

            @Override
            public void onComplete(ServerPlayer sp, WirelessUser dev) {
                if (initialDevelopment) {
                    instance.setPlayerAbilityCategory(sp.getUUID(), frozenInitialCategory);
                    instance.setPlayerLevel(sp.getUUID(), plan.targetLevel());
                    instance.setPlayerBaseMaxCP(sp.getUUID(), AbilityLevel.LEVEL1.getBasicCP());
                } else {
                    instance.setPlayerLevel(sp.getUUID(), plan.targetLevel());
                    var levels = AbilityLevel.values();
                    if (plan.targetLevel() < levels.length) {
                        instance.setPlayerBaseMaxCP(sp.getUUID(), levels[plan.targetLevel()].getBasicCP());
                    }
                }
            }
        }, source, player.level().dimension());

        return new StartLevelDevPacket.Response(started, started ? "Started" : "Already developing");
    }

    private static boolean canDevelopSkill(
            ServerPlayer player,
            WirelessUser developer,
            Skill skill,
            DevelopmentSource source
    ) {
        if (isPlayerUnavailableForDevelopment(player)) return false;
        if (!LearningHelper.isDevelopable(skill) || !skill.isAccessible(player)) return false;
        if (!AbilityDevelopmentAccess.canLearnSkill(
                source, skill.getRecommendedLevel().getLevelCode())) return false;
        var instance = getSystem(player);
        var playerData = instance.playerDataManager.getData(player.getUUID());
        if (playerData == null) return false;
        if (!LearningHelper.isSkillAvailableForCategory(instance.getPlayerAbilityCategory(player.getUUID()), skill)
                || playerData.isSkillLearned(skill.getKeyString())
                || instance.getPlayerLevel(player.getUUID()) < skill.getRecommendedLevel().getLevelCode()) {
            return false;
        }
        for (var dependency : skill.getDependencies()) {
            if (!playerData.isSkillLearned(dependency.getKeyString())) return false;
        }
        for (var condition : skill.getDevConditions()) {
            if (!condition.accepts(player, developer)) return false;
        }
        return true;
    }

    private static boolean canDevelopLevel(
            ServerPlayer player,
            DevelopmentSource source,
            AbilityCategory expectedCategory,
            int expectedLevel,
            int expectedTargetLevel,
            boolean initialDevelopment,
            int expectedCost
    ) {
        if (isPlayerUnavailableForDevelopment(player)) return false;
        if (!AbilityDevelopmentAccess.canDevelopAbilityLevel(source, expectedTargetLevel)) {
            return false;
        }
        var instance = getSystem(player);
        var currentCategory = instance.getPlayerAbilityCategory(player.getUUID());
        if (initialDevelopment) {
            return currentCategory == AbilityCategories.LEVEL0.get()
                    && LearningHelper.getEstimatedLevelUpConsumption(0) == expectedCost;
        }
        if (currentCategory != expectedCategory
                || instance.getPlayerLevel(player.getUUID()) != expectedLevel
                || expectedLevel < 0
                || expectedLevel >= 5
                || LearningHelper.getEstimatedLevelUpConsumption(expectedLevel) != expectedCost) {
            return false;
        }
        return instance.canPlayerLevelUp(player.getUUID());
    }

    private static boolean isPlayerUnavailableForDevelopment(ServerPlayer player) {
        return !player.isAlive() || player.hasDisconnected() || player.isSpectator();
    }

    private static AbilityCategory chooseInitialAbilityCategory() {
        var candidates = new ArrayList<AbilityCategory>();
        var weightedRandom = new MathUtil.WeightedRandom<AbilityCategory>();
        for (var category : Registries.ABILITY_CATEGORIES) {
            if (category == AbilityCategories.LEVEL0.get()) continue;
            candidates.add(category);
            weightedRandom.addItem(category, category.getProbability());
        }
        if (candidates.isEmpty()) {
            throw new IllegalStateException("No ability category is available for initial development");
        }
        var selected = weightedRandom.getRandomItem();
        return selected != null ? selected : candidates.get(MathUtil.RANDOM.nextInt(candidates.size()));
    }

    private static void cleanup(Runnable action) {
        try {
            action.run();
        } catch (Throwable failure) {
            LOGGER.error("Failed to release ability binding", failure);
        }
    }

    private void subscribe(Object listener) {
        bindings.push(() -> NeoForge.EVENT_BUS.unregister(listener));
        NeoForge.EVENT_BUS.register(listener);
    }

    private void bindSubsystem(AbilitySubsystem subsystem, Identifier type) {
        bindings.push(SubsystemRegistry.bind(subsystem, type));
    }

    public static void registerContext(ServerContext serverContext) {
        var player = serverContext.player;

        var instance = getSystem(player);
        if (instance.stopped || !instance.activeContexts
                .computeIfAbsent(player.getUUID(), _ -> ConcurrentHashMap.newKeySet()).add(serverContext)) return;
        try {
            NeoForge.EVENT_BUS.register(serverContext.eventListener());
            MisakaNetworkServer.NETWORK_MANAGER.register(serverContext);
        } catch (RuntimeException | Error failure) {
            instance.removeContext(serverContext);
            throw failure;
        }
    }

    public static void unregisterContext(ServerContext serverContext) {
        var player = serverContext.player;

        getSystem(player).removeContext(serverContext);
    }

    public static AbilitySystemServer getSystem(Entity entity) {
        if (entity.level() instanceof ServerLevel serverLevel) {
            return serverLevel.getServer()
                    .getAcademyCraftServer()
                    .getAbilitySystemServer();
        }
        throw new IllegalStateException("Entity is not in a ServerLevel");
    }

    public static DevelopData getDevelopData(UUID uuid) {
        return DEVELOP_DATA_MAP.computeIfAbsent(uuid, DevelopData::new);
    }

    public static void tickDevelopments(MinecraftServer server) {
        for (var entry : DEVELOP_DATA_MAP.entrySet()) {
            var data = entry.getValue();
            if (!data.isDeveloping()) continue;
            var player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null) continue;
            data.tick(player);
        }
    }

    public static float getSPReductionRate(LivingEntity entity) {
        return entity.getExistingData(AttachmentTypes.SP_REDUCTION_RATE.get()).orElse(1.0f);
    }

    public static void setSPReductionRate(LivingEntity entity, float rate) {
        var clamped = Mth.clamp(rate, 0.0f, 1.0f);
        if (Float.compare(getSPReductionRate(entity), clamped) != 0) {
            entity.setData(AttachmentTypes.SP_REDUCTION_RATE, clamped);
        }
    }

    private static int resolveIterationPoints(int configuredPoints, float baseCost) {
        if (configuredPoints > 0) return configuredPoints;
        return Math.max(1, Mth.ceil(baseCost * 0.5f));
    }

    private void removeContext(ServerContext serverContext) {
        var player = serverContext.player;
        var contexts = activeContexts.get(player.getUUID());
        if (contexts == null || !contexts.remove(serverContext)) return;

        if (contexts.isEmpty()) activeContexts.remove(player.getUUID(), contexts);

        cleanup(() -> NeoForge.EVENT_BUS.unregister(serverContext.eventListener()));
        cleanup(() -> MisakaNetworkServer.NETWORK_MANAGER.unregister(serverContext));
        cleanup(serverContext::onUnregistered);
    }

    public void schedulePlayerSync(UUID uuid, Identifier syncType) {
        syncManager.schedulePlayerSync(uuid, syncType);
    }

    public void onPlayerLogin(ServerPlayer player) {
        syncManager.onPlayerLogin(player);
        playerDataManager.onPlayerLogin(player);
        for (var sub : SubsystemRegistry.getSubsystems()) {
            sub.onPlayerLogin(player);
        }
        normalizePlayerLevelForCategory(
                player.getUUID(),
                playerDataManager.getPlayerAbilityCategory(player.getUUID())
        );
    }

    public void onPlayerLogout(ServerPlayer player) {
        try {
            if (!stopped && SubsystemRegistry.getHandler(SyncTypes.CP_DATA).orElse(null) == playerCPManager) {
                cleanup(() -> VectorReflection.Server.clearProtection(player));
                var development = DEVELOP_DATA_MAP.remove(player.getUUID());
                if (development != null) cleanup(development::abort);
                for (var sub : SubsystemRegistry.getSubsystems()) {
                    cleanup(() -> sub.onPlayerLogout(player));
                }
            }
        } finally {
            initialAbilityRecommendations.clear(player.getUUID());
            var contexts = activeContexts.get(player.getUUID());
            if (contexts != null) List.copyOf(contexts).forEach(this::removeContext);
            syncManager.onPlayerLogout(player);
        }
    }

    public SyncManager getSyncManager() {
        return syncManager;
    }

    public PropsManager getPropsManager() {
        return propsManager;
    }

    public boolean resetProps(ServerPlayer player) {
        initialAbilityRecommendations.clear(player.getUUID());
        return propsManager.reset(player);
    }

    public DarkmatterResourceManager getDarkmatterResourceManager() {
        return darkmatterResourceManager;
    }

    public DarkmatterResourceService getDarkmatterResourceService() {
        return darkmatterResourceManager;
    }

    public AeromanipResourceManager getAeromanipResourceManager() {
        return aeromanipResourceManager;
    }

    public IronSandResourceManager getIronSandResourceManager() { return ironSandResourceManager; }

    public IronSandResourceService getIronSandResourceService() {
        return ironSandResourceManager;
    }

    public Optional<Player> findPlayerData(UUID uuid) {
        return Optional.ofNullable(playerDataManager.getData(uuid));
    }

    public boolean isSkillLearned(UUID uuid, String skillKey) {
        var data = playerDataManager.getData(uuid);
        return data != null && data.isSkillLearned(skillKey);
    }

    public Optional<SkillData> skillData(UUID uuid, String skillKey) {
        return findPlayerData(uuid).map(data -> data.getSkillDataMap().get(skillKey));
    }

    public Player getPlayerData(UUID uuid) {
        return Objects.requireNonNull(playerDataManager.getData(uuid));
    }

    /** Interrupts current skill contexts once, without changing learned skills or cooldowns. */
    public void interruptActiveSkills(ServerPlayer player) {
        var contexts = activeContexts.get(player.getUUID());
        if (contexts != null) List.copyOf(contexts).forEach(ServerContext::unregister);
    }

    @SubscribeEvent
    public void onPlayerOverload(AbilityOverloadEvent event) {
        var uuid = event.getEntity().getUUID();
        var contexts = activeContexts.get(uuid);

        if (contexts != null) {
            var copy = List.copyOf(contexts);
            copy.forEach(ServerContext::unregister);
            LOGGER.info("Player {} overloaded: Force terminated {} contexts.", event.getEntity().getName().getString(), copy.size());
        }
    }

    @SubscribeEvent
    public void onOverloadRecovered(AbilityRecoveryEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var uuid = player.getUUID();
        var playerData = playerDataManager.getData(uuid);
        if (playerData == null) return;

        playerData.getSkillDataMap().forEach((skillId, data) -> {
            if (!data.isEnabled()) return;
            Registries.SKILLS.get(Identifier.parse(skillId)).ifPresent(skillRef -> {
                var skill = skillRef.value();
                var maintenanceCost = skill.getMaintenanceCost(player);
                if (maintenanceCost > 0) {
                    tryPermanentOccupation(uuid, maintenanceCost, skill);
                }
            });
        });
        LOGGER.info("player {} recovered from overload.", player.getName().getString());
    }

    public void onServerStopping() {
        if (stopped) return;
        stopped = true;
        if (SubsystemRegistry.getHandler(SyncTypes.CP_DATA).orElse(null) == playerCPManager) {
            DEVELOP_DATA_MAP.values().forEach(data -> cleanup(data::abort));
            DEVELOP_DATA_MAP.clear();
        }
        activeContexts.values().stream().flatMap(Set::stream).toList().forEach(this::removeContext);
        activeContexts.clear();
        while (!bindings.isEmpty()) cleanup(bindings.pop());
        syncManager.close();
    }

    public void addTask(Runnable runnable) {
        syncManager.addTask(runnable);
    }

    public void halt() {
        syncManager.halt();
    }

    public AbilityCategory getPlayerAbilityCategory(UUID uuid) {
        return playerDataManager.getPlayerAbilityCategory(uuid);
    }

    public void setPlayerAbilityCategory(UUID uuid, AbilityCategory abilityCategory) {
        if (!isStateMutationCallerAllowed("setPlayerAbilityCategory", AcademyCraft.class)) return;
        changePlayerAbilityCategory(uuid, abilityCategory, false);
    }

    public void replacePlayerAbilityCategory(UUID uuid, AbilityCategory abilityCategory) {
        if (!isStateMutationCallerAllowed("replacePlayerAbilityCategory", AcademyCraft.class)) return;
        changePlayerAbilityCategory(uuid, abilityCategory, true);
    }

    private void changePlayerAbilityCategory(
            UUID uuid,
            AbilityCategory abilityCategory,
            boolean clearCategorySkills
    ) {
        if (!isStateMutationCallerAllowed("changePlayerAbilityCategory", AcademyCraft.class)) return;
        initialAbilityRecommendations.clear(uuid);
        var previousCategory = playerDataManager.getPlayerAbilityCategory(uuid);
        var categoryChanged = previousCategory != abilityCategory;
        if (!categoryChanged && !clearCategorySkills) return;

        var playerData = playerDataManager.getData(uuid);
        if (playerData == null) return;
        if (!clearCategorySkills) {
            playerData.getSkillDataMap().forEach((skillId, data) -> {
                if (!data.isEnabled()) return;
                var id = Identifier.tryParse(skillId);
                if (id == null) return;
                Registries.SKILLS.get(id).ifPresent(skillReference -> {
                    var skill = skillReference.value();
                    if (LearningHelper.isSkillAvailableForCategory(abilityCategory, skill)) return;
                    skillDataManager.toggleSkill(uuid, skillId);
                    playerCPManager.releaseMaintenanceOccupation(uuid, skillId);
                });
            });
        }

        var contexts = activeContexts.get(uuid);
        if (contexts != null) {
            List.copyOf(contexts).forEach(ServerContext::unregister);
        }
        if (categoryChanged) {
            playerDataManager.setPlayerAbilityCategory(uuid, abilityCategory);
            // Resource managers reinitialize the pool for the new category on the next tick.
            playerCPManager.setCurrMP(uuid, 0.0f);
            playerCPManager.setMaxMP(uuid, 0.0f);
        }
        if (clearCategorySkills) {
            skillDataManager.clearCategorySkills(uuid);
        }
        normalizePlayerLevelForCategory(uuid, abilityCategory);
        playerCPManager.refreshCommonSkillBonuses(uuid);
        playerCPManager.releaseAllOccupations(uuid);
        var onlinePlayer = minecraftServer.getPlayerList().getPlayer(uuid);
        if (onlinePlayer != null) {
            if (clearCategorySkills) {
                AbilityAdvancements.revokeAll(onlinePlayer);
            } else {
                AbilityAdvancements.onCategoryChanged(onlinePlayer, abilityCategory);
            }
        }
    }

    private void normalizePlayerLevelForCategory(UUID uuid, AbilityCategory category) {
        var currentLevel = playerCPManager.getLevel(uuid);
        var normalizedLevel = LevelDevelopmentPlan.normalizeLevelForCategory(
                category == AbilityCategories.LEVEL0.get(),
                currentLevel
        );
        if (normalizedLevel == currentLevel) return;

        playerCPManager.setLevel(uuid, normalizedLevel);
        playerCPManager.setBaseMaxCP(
                uuid,
                AbilityLevel.fromLevelCode(normalizedLevel).getBasicCP()
        );
    }

    public float getPlayerSkillExp(UUID uuid, String skillKey) {
        return getPlayerSkillProficiency(uuid, skillKey);
    }

    /**
     * @deprecated Use {@link #addPlayerSkillProficiency(UUID, Skill, ProficiencyEvent)}.
     */
    @Deprecated
    public void addPlayerSkillExp(UUID uuid, Skill skill, SkillDataManager.ExpEvent expEvent) {
        skillDataManager.addSkillExp(uuid, skill, expEvent);
    }

    public float getPlayerSkillProficiency(UUID uuid, String skillKey) {
        return skillDataManager.getSkillProficiency(uuid, skillKey);
    }

    public boolean addPlayerSkillProficiency(UUID uuid, Skill skill, ProficiencyEvent event) {
        return skillDataManager.addSkillProficiency(uuid, skill, event);
    }

    public boolean addPlayerSkillProficiency(UUID uuid, Skill skill, float amount) {
        return skillDataManager.addSkillProficiency(uuid, skill, amount);
    }

    public boolean setPlayerSkillProficiency(UUID uuid, Skill skill, float proficiency) {
        return skillDataManager.setSkillProficiency(uuid, skill, proficiency);
    }

    public void reportSkillActivity(UUID uuid, Skill skill, SkillActivity activity) {
        skillDataManager.reportSkillActivity(uuid, skill, activity);
    }

    public <T extends SkillData> boolean updatePlayerSkillData(
            UUID uuid,
            Skill skill,
            Class<T> type,
            Consumer<T> action
    ) {
        return skillDataManager.mutate(uuid, skill.getKeyString(), type, action);
    }

    public void addPlayerSkill(ServerPlayer serverPlayer, String skillKey) {
        var playerData = playerDataManager.getData(serverPlayer.getUUID());
        if (playerData == null) return;
        var wasLearned = playerData.isSkillLearned(skillKey);
        skillDataManager.addSkill(serverPlayer, skillKey);
        if (!wasLearned && playerData.isSkillLearned(skillKey)) {
            switch (skillKey) {
                case "academy:space_folding_theorem" -> SkillSounds.SPACE_FOLDING_THEOREM_LEARN.play(serverPlayer);
                case "academy:brain_domain_development" -> SkillSounds.BRAIN_DOMAIN_DEVELOPMENT_LEARN.play(serverPlayer);
                case "academy:multiple_brain_domain_segmentation" -> SkillSounds.MULTIPLE_BRAIN_DOMAIN_SEGMENTATION_LEARN.play(serverPlayer);
                case "academy:parallel_thought_computation" -> SkillSounds.PARALLEL_THOUGHT_COMPUTATION_LEARN.play(serverPlayer);
                case "academy:complete_consciousness_analysis" -> SkillSounds.COMPLETE_CONSCIOUSNESS_ANALYSIS_LEARN.play(serverPlayer);
                case "academy:absolute_self_control" -> SkillSounds.ABSOLUTE_SELF_CONTROL_LEARN.play(serverPlayer);
                case "academy:endurance_training" -> SkillSounds.ENDURANCE_TRAINING_LEARN.play(serverPlayer);
                case "academy:physical_training" -> SkillSounds.PHYSICAL_TRAINING_LEARN.play(serverPlayer);
            }
            AbilityAdvancements.onSkillLearned(
                    serverPlayer,
                    getPlayerAbilityCategory(serverPlayer.getUUID()),
                    skillKey
            );
        }
    }

    public void removePlayerSkill(UUID uuid, String skillKey) {
        var skillId = Identifier.tryParse(skillKey);
        var skill = skillId == null ? null : Registries.SKILLS.get(skillId)
                .map(Holder.Reference::value)
                .orElse(null);
        if (skill == null
                || !isStateMutationCallerAllowed("removePlayerSkill", skill.getClass())) return;
        var wasLearned = isSkillLearned(uuid, skillKey);
        skillDataManager.removeSkill(uuid, skillKey);
        var player = minecraftServer.getPlayerList().getPlayer(uuid);
        if (wasLearned && player != null) {
            AbilityAdvancements.onSkillRemoved(player, skillKey);
        }
    }

    public void toggleSkill(UUID uuid, String skillId) {
        var id = Identifier.tryParse(skillId);
        var skill = id == null ? null : Registries.SKILLS.get(id)
                .map(Holder.Reference::value)
                .orElse(null);
        if (skill == null || !isStateMutationCallerAllowed("toggleSkill", skill.getClass())) return;
        var playerData = playerDataManager.getData(uuid);
        if (playerData == null) return;
        skillDataManager.toggleSkill(uuid, skillId);
        var skillData = playerData.getSkillDataMap().get(skillId);
        if (skillData == null || !skillData.isEnabled()) {
            playerCPManager.releaseMaintenanceOccupation(uuid, skillId);
        }
    }

    /**
     * Exchanges exact existing maintenance occupations before enabling the replacement skill.
     * Old skills become disabled on success. Their skill-specific effect cleanup belongs to the caller.
     */
    public boolean enableSkillReplacingMaintenance(ServerPlayer player, @Nullable Skill target,
            @Nullable Collection<Skill> replacedSkills) {
        if (target == null || replacedSkills == null || !minecraftServer.isSameThread() || player.level().getServer() != minecraftServer
                || !player.isAlive() || player.isSpectator() || player.hasDisconnected()
                || !isStateMutationCallerAllowed("enableSkillReplacingMaintenance", target.getClass())
                || Registries.SKILLS.get(target.getKey()).map(reference -> reference.value() != target).orElse(true)) return false;
        var uuid = player.getUUID();
        var data = playerDataManager.getData(uuid);
        if (data == null) return false;
        var targetData = data.getSkillDataMap().get(target.getKeyString());
        if (targetData == null || targetData.isEnabled() || getPlayerStatus(uuid) == AbilityData.Status.OVERLOAD
                || !LearningHelper.isSkillAvailableForCategory(getPlayerAbilityCategory(uuid), target)
                || !target.isAccessible(player) || !SkillTuning.isSkillEnabled(player, target)) return false;
        var actual = new LinkedHashMap<Skill, Float>();
        var originalStates = new LinkedHashMap<Skill, Boolean>();
        originalStates.put(target, false);
        for (var replaced : replacedSkills) {
            if (replaced == null || replaced == target
                    || !isStateMutationCallerAllowed("enableSkillReplacingMaintenance", replaced.getClass())
                    || Registries.SKILLS.get(replaced.getKey()).map(reference -> reference.value() != replaced).orElse(true)) return false;
            var runtime = data.getSkillDataMap().get(replaced.getKeyString());
            if (runtime == null) continue;
            originalStates.put(replaced, runtime.isEnabled());
            actual.put(replaced, 0.0f);
        }
        var cost = target.getMaintenanceCost(player) * SkillTuning.costMultiplier(player, target)
                * getPlayerCalculationIntensity(uuid);
        if (!Float.isFinite(cost) || cost < 0) return false;
        actual.put(target, cost);
        var exchange = playerCPManager.exchangeMaintenance(uuid, actual);
        if (exchange == null) return false;
        boolean successful = false;
        try (exchange) {
            for (var entry : originalStates.entrySet()) {
                var skill = entry.getKey();
                boolean enabled = skill == target;
                skillDataManager.mutate(uuid, skill.getKeyString(), SkillData.class, runtime -> runtime.setEnabled(enabled));
            }
            successful = target.isEnabled(player) && originalStates.keySet().stream()
                    .filter(skill -> skill != target)
                    .noneMatch(skill -> data.getSkillDataMap().get(skill.getKeyString()).isEnabled());
            if (successful) exchange.commit();
            return successful;
        } finally {
            if (!successful) for (var entry : originalStates.entrySet()) {
                skillDataManager.mutate(uuid, entry.getKey().getKeyString(), SkillData.class,
                        runtime -> runtime.setEnabled(entry.getValue()));
            }
        }
    }

    public void releaseMaintenanceOccupation(UUID uuid, String skillId) {
        var id = Identifier.tryParse(skillId);
        var skill = id == null ? null : Registries.SKILLS.get(id)
                .map(Holder.Reference::value)
                .orElse(null);
        if (skill != null
                && !isStateMutationCallerAllowed("releaseMaintenanceOccupation", skill.getClass())) return;
        playerCPManager.releaseMaintenanceOccupation(uuid, skillId);
    }

    public int getPlayerSkillLevel(UUID uuid, String skillKey) {
        return skillDataManager.getSkillLevel(uuid, skillKey);
    }

    public float getPlayerOccupiedCP(UUID uuid) {
        return playerCPManager.getOccupiedCP(uuid);
    }

    public boolean isPlayerSkillDebugMode(UUID uuid) {
        return playerCPManager.isSkillDebugMode(uuid);
    }

    public boolean togglePlayerSkillDebugMode(UUID uuid) {
        return playerCPManager.toggleSkillDebugMode(uuid);
    }

    public int getPlayerLevel(UUID uuid) {
        return playerCPManager.getLevel(uuid);
    }

    /**
     * 请求CP占用，cost为动态计算
     */
    public boolean castCpIfPossible(ServerPlayer player, Skill skill,
                                    Skill.CostCalculator calculator,
                                    Skill.SkillAction action) {
        return castCpIfPossible(player, skill, calculator, action, true, true, Skill.NO_STACK_GROUP, Skill.NO_STACK_LIMIT, false);
    }

    public boolean castCpIfPossible(ServerPlayer player, Skill skill,
                                    Skill.CostCalculator calculator,
                                    Skill.SkillAction action,
                                    String stackGroup,
                                    int stackLimit) {
        return castCpIfPossible(player, skill, calculator, action, true, true, stackGroup, stackLimit, false);
    }

    public boolean castContinuousCpIfPossible(ServerPlayer player, Skill skill,
                                              Skill.CostCalculator calculator,
                                              Skill.SkillAction action,
                                              boolean effective) {
        return castCpIfPossible(player, skill, calculator, action, false, effective, Skill.NO_STACK_GROUP, Skill.NO_STACK_LIMIT, false);
    }

    public boolean castCpAndMpIfPossible(
            ServerPlayer player,
            Skill skill,
            Skill.CostCalculator cpCalculator,
            Skill.CostCalculator mpCalculator,
            Skill.SkillAction action
    ) {
        return castCpAndMpIfPossible(
                player, skill, cpCalculator, mpCalculator, action,
                true, true, Skill.NO_STACK_GROUP, Skill.NO_STACK_LIMIT);
    }

    public boolean castCpAndMpIfPossible(
            ServerPlayer player,
            Skill skill,
            Skill.CostCalculator cpCalculator,
            Skill.CostCalculator mpCalculator,
            Skill.SkillAction action,
            String stackGroup,
            int stackLimit
    ) {
        return castCpAndMpIfPossible(
                player, skill, cpCalculator, mpCalculator, action,
                true, true, stackGroup, stackLimit);
    }

    public boolean castContinuousCpAndMpIfPossible(
            ServerPlayer player,
            Skill skill,
            Skill.CostCalculator cpCalculator,
            Skill.CostCalculator mpCalculator,
            Skill.SkillAction action,
            boolean effective
    ) {
        return castCpAndMpIfPossible(
                player, skill, cpCalculator, mpCalculator, action,
                false, effective, Skill.NO_STACK_GROUP, Skill.NO_STACK_LIMIT);
    }

    /** Preserves the ordinary cast path but reports a provably unaffordable final CP cost to the program. */
    public boolean castProgramCpIfPossible(ServerPlayer player, Skill skill,
                                           Skill.CostCalculator calculator, Skill.SkillAction action) {
        return castCpIfPossible(player, skill, calculator, action,
                true, true, Skill.NO_STACK_GROUP, Skill.NO_STACK_LIMIT, true);
    }

    private boolean castCpIfPossible(ServerPlayer player, Skill skill,
                                     Skill.CostCalculator calculator,
                                     Skill.SkillAction action,
                                     boolean discreteTrigger,
                                     boolean effective,
                                     String stackGroup,
                                     int stackLimit,
                                     boolean reportInsufficientCp) {
        var uuid = player.getUUID();
        var level = getPlayerSkillLevel(uuid, skill.getKeyString());
        var proficiency = skill.getProficiency(player);
        var milestone = skill.getEffectiveProficiencyMilestone(player);
        var ctx = new Skill.SkillContext(
                level,
                proficiency,
                milestone,
                playerCPManager.getAvailableCP(uuid),
                this
        );

        var baseCost = calculator.calculate(ctx);
        if (!Float.isFinite(baseCost) || baseCost < 0) return false;
        baseCost *= SkillTuning.costMultiplier(player, skill);
        if (!Float.isFinite(baseCost) || baseCost < 0) return false;
        var rawActualCost = Math.max(0, OutputControl.adjustCpCost(this, uuid, skill, baseCost)
                * playerCPManager.getCalculationIntensity(uuid));
        var skillPath = skill.getKey().getPath();
        final var actualCost = (("vector_reflection".equals(skillPath) || "vector_deviation".equals(skillPath))
                && CoordinatedEmpowermentQuery.isCoordinated(player))
                ? rawActualCost * 0.5f : rawActualCost;
        var iterationPoints = resolveIterationPoints(skill.getIterationTicks(player), baseCost);
        // Read after all cost modifiers and callbacks, but before a rejected occupation can change overload.
        boolean insufficientCp = reportInsufficientCp && Float.isFinite(actualCost)
                && getPlayerStatus(uuid) != AbilityData.Status.OVERLOAD
                && actualCost > playerCPManager.getAvailableCP(uuid);
        boolean paid = playerCPManager.tryOccupation(
                uuid, actualCost, skill, iterationPoints, false, stackGroup, stackLimit
        );
        if (paid) {
            EntityMotionGuard.runWithMotionSource(
                    player,
                    () -> action.execute(ctx, actualCost)
            );
            if (discreteTrigger) addPlayerSkillProficiency(uuid, skill, ProficiencyEvent.TRIGGER);
            else reportSkillActivity(uuid, skill, effective ? SkillActivity.EFFECTIVE : SkillActivity.ACTIVE);
            return true;
        }
        if (insufficientCp) throw new ProgramActionRejection(ProgramActionRejection.Reason.INSUFFICIENT_CP);
        return false;
    }

    private boolean castCpAndMpIfPossible(
            ServerPlayer player,
            Skill skill,
            Skill.CostCalculator cpCalculator,
            Skill.CostCalculator mpCalculator,
            Skill.SkillAction action,
            boolean discreteTrigger,
            boolean effective,
            String stackGroup,
            int stackLimit
    ) {
        var uuid = player.getUUID();
        var level = getPlayerSkillLevel(uuid, skill.getKeyString());
        var proficiency = skill.getProficiency(player);
        var milestone = skill.getEffectiveProficiencyMilestone(player);
        var ctx = new Skill.SkillContext(
                level,
                proficiency,
                milestone,
                playerCPManager.getAvailableCP(uuid),
                this
        );

        var baseCpCost = cpCalculator.calculate(ctx) * SkillTuning.costMultiplier(player, skill);
        var compressedAirCost = mpCalculator.calculate(ctx);
        if (!Float.isFinite(baseCpCost) || baseCpCost < 0.0f
                || !Float.isFinite(compressedAirCost) || compressedAirCost < 0.0f) return false;
        var ironSand = getPlayerAbilityCategory(uuid) == AbilityCategories.ELECTROMASTER.get();
        if (!ironSand) compressedAirCost = OutputControl.adjustResourceCost(this, uuid, skill, compressedAirCost);
        var actualCpCost = Math.max(0.0f,
                OutputControl.adjustCpCost(this, uuid, skill, baseCpCost)
                        * playerCPManager.getCalculationIntensity(uuid));
        var iterationPoints = resolveIterationPoints(skill.getIterationTicks(player), baseCpCost);
        var paid = ironSand
                ? ironSandResourceManager.tryCast(player, skill, actualCpCost, compressedAirCost, iterationPoints, stackGroup, stackLimit)
                : aeromanipResourceManager.tryCast(player, skill, actualCpCost, compressedAirCost, iterationPoints, stackGroup, stackLimit);
        if (!paid) {
            if (discreteTrigger) {
                var availableAir = aeromanipResourceManager.getCurrent(player);
                var availableCp = playerCPManager.getAvailableCP(uuid);
                var message = availableAir + 1.0e-4f < compressedAirCost
                        ? Component.translatable(ironSand ? "message.academy.iron_sand.insufficient_mass" : "message.academy.aeromanip.insufficient_air", compressedAirCost, availableAir)
                        : availableCp + 1.0e-4f < actualCpCost
                        ? Component.translatable("message.academy.aeromanip.insufficient_cp", actualCpCost, availableCp)
                        : Component.translatable("message.academy.aeromanip.cast_restricted");
                player.sendSystemMessage(message);
            }
            return false;
        }

        EntityMotionGuard.runWithMotionSource(player, () -> action.execute(ctx, actualCpCost));
        if (discreteTrigger) addPlayerSkillProficiency(uuid, skill, ProficiencyEvent.TRIGGER);
        else reportSkillActivity(uuid, skill, effective ? SkillActivity.EFFECTIVE : SkillActivity.ACTIVE);
        return true;
    }

    /**
     * 请求CP占用，cost为静态值
     */
    public boolean castCpIfPossible(ServerPlayer player, Skill skill,
                                    float cost,
                                    Skill.SkillAction action) {
        return castCpIfPossible(player, skill, _ -> cost, action);
    }

    public boolean castCpIfActionSucceeds(
            ServerPlayer player,
            Skill skill,
            float cost,
            BooleanSupplier action
    ) {
        if (!Float.isFinite(cost) || cost < 0) return false;
        var uuid = player.getUUID();
        var actualCost = Math.max(0, OutputControl.adjustCpCost(this, uuid, skill, cost)
                * playerCPManager.getCalculationIntensity(uuid));
        getPlayerSkillLevel(uuid, skill.getKeyString());
        if (!playerCPManager.tryOccupationIf(
                uuid,
                actualCost,
                skill,
                resolveIterationPoints(skill.getIterationTicks(player), cost),
                () -> EntityMotionGuard.testWithMotionSource(
                        player,
                        action
                )
        )) {
            return false;
        }
        addPlayerSkillProficiency(uuid, skill, ProficiencyEvent.TRIGGER);
        return true;
    }

    public boolean tryPermanentOccupation(UUID uuid, float amount, Skill skill) {
        if (!Float.isFinite(amount) || amount < 0) return false;
        // Single authority for the server's per-skill CP cost multiplier.
        var scaled = Math.max(0, amount * SkillTuning.costMultiplier(minecraftServer, skill));
        var actualAmount = Math.max(
                0, scaled * playerCPManager.getCalculationIntensity(uuid));
        return playerCPManager.tryOccupation(uuid, actualAmount, skill, 0, true);
    }

    public boolean tryTimedOccupation(UUID uuid, float amount, Skill skill) {
        var player = minecraftServer.getPlayerList().getPlayer(uuid);
        var iterationTicks = player != null
                ? skill.getIterationTicks(player)
                : skill.getIterationTicks(getPlayerSkillLevel(uuid, skill.getKeyString()));
        return tryTimedOccupation(uuid, amount, skill, iterationTicks);
    }

    /** Read-only base quote for the dynamic program charge, including proficiency. */
    public float quoteTimedOccupation(ServerPlayer player, float amount, Skill skill) {
        if (!Float.isFinite(amount) || amount < 0) throw new IllegalArgumentException("Invalid occupation cost");
        var adjusted = skill.adjustProficiencyCost(player, SkillProficiencyProfile.CostKind.DYNAMIC, amount);
        return Math.max(0, adjusted * playerCPManager.getCalculationIntensity(player.getUUID()));
    }

    /** Shared final-cost account. Callers apply their cost profile once before submitting debits. */
    public static AbilityResourceAccount resourceAccount(ServerPlayer player, Skill skill) {
        if (!player.level().getServer().isSameThread()) {
            throw new IllegalStateException("CP account requires its server thread");
        }
        return getSystem(player).playerCPManager.resourceAccount(player, skill);
    }

    /** Final-cost account for a skill operation with its own explicit long iteration period. */
    public static AbilityResourceAccount resourceAccount(ServerPlayer player, Skill skill, int iterationPoints) {
        if (!player.level().getServer().isSameThread()) throw new IllegalStateException("CP account requires server thread");
        return getSystem(player).playerCPManager.resourceAccount(player, skill, iterationPoints);
    }

    public boolean tryTimedOccupation(ServerPlayer player, float amount, Skill skill) {
        var adjusted = skill.adjustProficiencyCost(
                player,
                SkillProficiencyProfile.CostKind.DYNAMIC,
                amount
        );
        return tryTimedOccupation(player.getUUID(), adjusted, skill, skill.getIterationTicks(player));
    }

    /** Checks the program cost before invoking an action, charging only an accepted action. */
    public boolean tryTimedOccupationIf(ServerPlayer player, float amount, Skill skill, BooleanSupplier action) {
        if (!Float.isFinite(amount) || amount < 0) return false;
        var adjusted = skill.adjustProficiencyCost(player, SkillProficiencyProfile.CostKind.DYNAMIC, amount);
        var scaled = adjusted * SkillTuning.costMultiplier(minecraftServer, skill);
        if (!Float.isFinite(scaled) || scaled < 0) return false;
        var actual = Math.max(0, scaled * playerCPManager.getCalculationIntensity(player.getUUID()));
        return playerCPManager.tryOccupationIf(player.getUUID(), actual, skill,
                resolveIterationPoints(skill.getIterationTicks(player), scaled),
                () -> EntityMotionGuard.testWithMotionSource(player, action));
    }

    public boolean tryTimedOccupation(UUID uuid, float amount, Skill skill, int iterationPoints) {
        return tryTimedOccupation(uuid, amount, skill, iterationPoints, false);
    }

    /** Reserves the independently paid attack portion of a maintained damage skill. */
    public boolean tryTimedAttackOccupation(
            UUID uuid,
            float amount,
            Skill skill,
            int iterationPoints
    ) {
        return tryTimedOccupation(uuid, amount, skill, iterationPoints, true);
    }

    private boolean tryTimedOccupation(
            UUID uuid,
            float amount,
            Skill skill,
            int iterationPoints,
            boolean outputAdjustable
    ) {
        if (!Float.isFinite(amount) || amount < 0) return false;
        // Single authority for the server's per-skill CP cost multiplier.
        var scaled = amount * SkillTuning.costMultiplier(minecraftServer, skill);
        if (!Float.isFinite(scaled) || scaled < 0) return false;
        var adjusted = outputAdjustable
                ? OutputControl.adjustCpCost(this, uuid, skill, scaled)
                : scaled;
        var actualAmount = Math.max(
                0, adjusted * playerCPManager.getCalculationIntensity(uuid));
        return playerCPManager.tryOccupation(
                uuid,
                actualAmount,
                skill,
                resolveIterationPoints(iterationPoints, scaled),
                false
        );
    }

    /**
     * Atomically reserves every timed charge, or reserves none of them.
     */
    public boolean tryTimedOccupations(
            UUID uuid,
            Skill skill,
            List<TimedOccupationCharge> timedCharges
    ) {
        var intensity = playerCPManager.getCalculationIntensity(uuid);
        var actual = new ArrayList<PlayerCPManager.TimedOccupationCharge>(timedCharges.size());
        for (var charge : timedCharges) {
            if (!Float.isFinite(charge.amount()) || charge.amount() < 0.0f) {
                return false;
            }
            actual.add(new PlayerCPManager.TimedOccupationCharge(
                    Math.max(0.0f, charge.amount() * intensity),
                    resolveIterationPoints(charge.iterationPoints(), charge.amount())
            ));
        }
        return playerCPManager.tryTimedOccupations(uuid, skill, actual);
    }

    public boolean ensurePermanentOccupation(UUID uuid, float amount, Skill skill) {
        if (!Float.isFinite(amount) || amount < 0) return false;
        // Single authority for the server's per-skill CP cost multiplier.
        var scaled = Math.max(0, amount * SkillTuning.costMultiplier(minecraftServer, skill));
        var actualAmount = Math.max(
                0, scaled * playerCPManager.getCalculationIntensity(uuid));
        return playerCPManager.ensurePermanentOccupation(uuid, actualAmount, skill);
    }

    public boolean replacePermanentOccupation(UUID uuid, float amount, Skill skill) {
        return replacePermanentOccupations(uuid, Map.of(skill, amount));
    }

    public boolean replacePermanentOccupations(UUID uuid, Map<Skill, Float> amounts) {
        var intensity = playerCPManager.getCalculationIntensity(uuid);
        var actual = new LinkedHashMap<Skill, Float>();
        for (var entry : amounts.entrySet()) {
            float amount = entry.getValue();
            if (!Float.isFinite(amount) || amount < 0) return false;
            actual.put(entry.getKey(), Math.max(0, amount * intensity));
        }
        return playerCPManager.replacePermanentOccupationsAndTryOccupation(
                uuid,
                actual,
                null,
                0,
                0
        );
    }

    public boolean replacePermanentOccupationAndAddTimedOccupations(
            UUID uuid,
            Skill skill,
            float permanentAmount,
            List<TimedOccupationCharge> timedCharges
    ) {
        var actual = prepareMixedOccupationCharges(uuid, permanentAmount, timedCharges);
        return actual != null && playerCPManager.replacePermanentOccupationAndTryTimedOccupations(
                uuid, skill, actual.permanentAmount(), actual.timedCharges());
    }

    public boolean canReplacePermanentOccupationAndAddTimedOccupations(
            UUID uuid,
            Skill skill,
            float permanentAmount,
            List<TimedOccupationCharge> timedCharges
    ) {
        var actual = prepareMixedOccupationCharges(uuid, permanentAmount, timedCharges);
        return actual != null && playerCPManager.canReplacePermanentOccupationAndTryTimedOccupations(
                uuid, skill, actual.permanentAmount(), actual.timedCharges());
    }

    private @Nullable MixedOccupationCharges prepareMixedOccupationCharges(
            UUID uuid,
            float permanentAmount,
            List<TimedOccupationCharge> timedCharges
    ) {
        if (!Float.isFinite(permanentAmount) || permanentAmount < 0.0f) return null;
        var intensity = playerCPManager.getCalculationIntensity(uuid);
        var actualTimed = new ArrayList<PlayerCPManager.TimedOccupationCharge>(timedCharges.size());
        for (var charge : timedCharges) {
            if (!Float.isFinite(charge.amount()) || charge.amount() < 0.0f) return null;
            actualTimed.add(new PlayerCPManager.TimedOccupationCharge(
                    Math.max(0.0f, charge.amount() * intensity), charge.iterationPoints()));
        }
        return new MixedOccupationCharges(
                Math.max(0.0f, permanentAmount * intensity), List.copyOf(actualTimed));
    }

    public record TimedOccupationCharge(float amount, int iterationPoints) {
    }

    private record MixedOccupationCharges(
            float permanentAmount,
            List<PlayerCPManager.TimedOccupationCharge> timedCharges
    ) {
    }

    public boolean castWithPermanentOccupations(
            ServerPlayer player,
            Skill castSkill,
            float castCost,
            Map<Skill, Float> permanentAmounts
    ) {
        if (!Float.isFinite(castCost) || castCost < 0) {
            return false;
        }
        var uuid = player.getUUID();
        var intensity = playerCPManager.getCalculationIntensity(uuid);
        var actualPermanent = new LinkedHashMap<Skill, Float>();
        for (var entry : permanentAmounts.entrySet()) {
            float amount = entry.getValue();
            if (!Float.isFinite(amount) || amount < 0) return false;
            actualPermanent.put(entry.getKey(), Math.max(0, amount * intensity));
        }
        var actualCast = Math.max(0, OutputControl.adjustCpCost(
                this, uuid, castSkill, castCost) * intensity);
        if (!playerCPManager.replacePermanentOccupationsAndTryOccupation(
                uuid,
                actualPermanent,
                castSkill,
                actualCast,
                resolveIterationPoints(castSkill.getIterationTicks(player), castCost)
        )) {
            return false;
        }
        addPlayerSkillProficiency(uuid, castSkill, ProficiencyEvent.TRIGGER);
        return true;
    }

    public boolean canCastWithPermanentOccupations(
            ServerPlayer player,
            Skill castSkill,
            float castCost,
            Map<Skill, Float> permanentAmounts
    ) {
        if (!Float.isFinite(castCost) || castCost < 0) {
            return false;
        }
        var uuid = player.getUUID();
        var intensity = playerCPManager.getCalculationIntensity(uuid);
        var actualPermanent = new LinkedHashMap<Skill, Float>();
        for (var entry : permanentAmounts.entrySet()) {
            float amount = entry.getValue();
            if (!Float.isFinite(amount) || amount < 0) return false;
            actualPermanent.put(entry.getKey(), Math.max(0, amount * intensity));
        }
        var actualCast = Math.max(0, OutputControl.adjustCpCost(
                this, uuid, castSkill, castCost) * intensity);
        return playerCPManager.canReplacePermanentOccupationsAndTryOccupation(
                uuid,
                actualPermanent,
                castSkill,
                actualCast,
                resolveIterationPoints(castSkill.getIterationTicks(player), castCost)
        );
    }

    public void setPlayerLevel(UUID uuid, int level) {
        if (!allowCurrentCategoryMutation(uuid, "setPlayerLevel")) return;
        playerCPManager.setLevel(uuid, level);
        var player = minecraftServer.getPlayerList().getPlayer(uuid);
        if (player != null) {
            AbilityAdvancements.onLevelChanged(player, getPlayerAbilityCategory(uuid), level);
        }
    }

    public float getPlayerAbilityExp(UUID uuid) {
        return playerCPManager.getAbilityExp(uuid);
    }

    public void setPlayerAbilityExp(UUID uuid, float amount) {
        if (allowCurrentCategoryMutation(uuid, "setPlayerAbilityExp")) {
            playerCPManager.setAbilityExp(uuid, amount);
        }
    }

    public void addPlayerAbilityExp(UUID uuid, float amount) {
        playerCPManager.addLevelProgress(uuid, amount);
    }

    public boolean canPlayerLevelUp(UUID uuid) {
        return playerCPManager.canLevelUp(uuid);
    }

    public float getPlayerAvailableCP(UUID uuid) {
        return playerCPManager.getAvailableCP(uuid);
    }

    public void setPlayerAvailableCP(UUID uuid, float availableCP) {
        if (allowCurrentCategoryMutation(uuid, "setPlayerAvailableCP")) {
            playerCPManager.setAvailableCP(uuid, availableCP);
        }
    }

    public float getPlayerMaxCP(UUID uuid) {
        return playerCPManager.getMaxCP(uuid);
    }

    /** Sets a runtime source contribution without changing the player's developed CP capacity. */
    public void setPlayerEquipmentMaxCpBonus(UUID uuid, Identifier source, float bonus) {
        playerCPManager.setEquipmentMaxCpBonus(uuid, source, bonus);
    }

    /** Atomically updates multiple sources so redistributing compute cannot create an intermediate overload. */
    public void setPlayerEquipmentMaxCpBonuses(UUID uuid, Map<Identifier, Float> bonuses) {
        playerCPManager.setEquipmentMaxCpBonuses(uuid, bonuses);
    }

    public void refreshPlayerCommonSkillBonuses(UUID uuid) {
        playerCPManager.refreshCommonSkillBonuses(uuid);
    }

    public void setPlayerMaxCP(UUID uuid, float maxCP) {
        if (allowCurrentCategoryMutation(uuid, "setPlayerMaxCP")) {
            playerCPManager.setMaxCP(uuid, maxCP);
        }
    }

    public void setPlayerBaseMaxCP(UUID uuid, float maxCP) {
        if (allowCurrentCategoryMutation(uuid, "setPlayerBaseMaxCP")) {
            playerCPManager.setBaseMaxCP(uuid, maxCP);
        }
    }

    public AbilityData.Status getPlayerStatus(UUID uuid) {
        return playerCPManager.getStatus(uuid);
    }

    public void setPlayerStatus(UUID uuid, AbilityData.Status status) {
        if (allowCurrentCategoryMutation(uuid, "setPlayerStatus")) {
            playerCPManager.setStatus(uuid, status);
        }
    }

    public int getPlayerStateTimer(UUID uuid) {
        return playerCPManager.getStateTimer(uuid);
    }

    public void setPlayerStateTimer(UUID uuid, int stateTimer) {
        if (allowCurrentCategoryMutation(uuid, "setPlayerStateTimer")) {
            playerCPManager.setStateTimer(uuid, stateTimer);
        }
    }

    public int getPlayerCurrSP(UUID uuid) {
        return playerCPManager.getCurrSP(uuid);
    }

    public void setPlayerCurrSP(UUID uuid, int currSP) {
        if (allowCurrentCategoryMutation(uuid, "setPlayerCurrSP")) {
            playerCPManager.setCurrSP(uuid, currSP);
        }
    }

    public void addPlayerCurrSP(UUID uuid, int currSP) {
        if (allowCurrentCategoryMutation(uuid, "addPlayerCurrSP")) {
            playerCPManager.addCurrSP(uuid, currSP);
        }
    }

    public int getPlayerMaxSP(UUID uuid) {
        return playerCPManager.getMaxSP(uuid);
    }

    public void setPlayerMaxSP(UUID uuid, int maxSP) {
        if (allowCurrentCategoryMutation(uuid, "setPlayerMaxSP")) {
            playerCPManager.setMaxSP(uuid, maxSP);
        }
    }

    public float getPlayerFreeCPRatio(UUID uuid) {
        return playerCPManager.getFreeCPRatio(uuid);
    }

    public float getPlayerDamageMultiplier(UUID uuid) {
        return playerCPManager.getDamageMultiplier(uuid);
    }

    public float getPlayerCalculationEfficiency(UUID uuid) {
        return playerCPManager.getCalculationEfficiency(uuid);
    }

    /** Legacy CP cost multiplier. Returns 1 independently of the player's maximum CP. */
    public float getPlayerCalculationIntensity(UUID uuid) {
        return playerCPManager.getCalculationIntensity(uuid);
    }

    public float getPlayerAbilityPowerMultiplier(UUID uuid) {
        return playerCPManager.getAbilityPowerMultiplier(uuid);
    }

    /** The player ability-power multiplier derived from maximum CP, also available to non-player actors. */
    public static float abilityPowerForCapacity(float capacity) {
        return PlayerCPManager.abilityPowerForCapacity(capacity);
    }

    public float getPlayerRangeMultiplier(UUID uuid) {
        return playerCPManager.getRangeMultiplier(uuid);
    }

    public float getPlayerEffectiveDistanceMultiplier(UUID uuid) {
        return playerCPManager.getEffectiveDistanceMultiplier(uuid);
    }

    public float getPlayerCurrMP(UUID uuid) {
        return playerCPManager.getAvailableMP(uuid);
    }

    public void setPlayerCurrMP(UUID uuid, float currMP) {
        if (allowCurrentCategoryMutation(uuid, "setPlayerCurrMP")) {
            playerCPManager.setCurrMP(uuid, currMP);
        }
    }

    public void addPlayerCurrMP(UUID uuid, float addMP) {
        if (allowCurrentCategoryMutation(uuid, "addPlayerCurrMP")) {
            playerCPManager.addCurrMP(uuid, addMP);
        }
    }

    public boolean tryConsumePlayerMP(UUID uuid, float amount) {
        return playerCPManager.tryConsumeMP(uuid, amount);
    }

    public float getPlayerMaxMP(UUID uuid) {
        return playerCPManager.getTotalMaxMP(uuid);
    }

    public AbilityResourceAccount portableMpAccount(ServerPlayer player) {
        return playerCPManager.mpAccount(player);
    }

    public AbilityResourceAccount itemCpAccount(ServerPlayer player, Item item, int iterationPoints) {
        return playerCPManager.itemCpAccount(player, item, iterationPoints);
    }

    public void setPlayerMaxMP(UUID uuid, float maxMP) {
        if (allowCurrentCategoryMutation(uuid, "setPlayerMaxMP")) {
            playerCPManager.setMaxMP(uuid, maxMP);
        }
    }

    private boolean allowCurrentCategoryMutation(UUID uuid, String entryMethod) {
        var category = playerDataManager.getPlayerAbilityCategory(uuid);
        return isStateMutationCallerAllowed(entryMethod, category.getClass());
    }

    private static boolean isStateMutationCallerAllowed(String entryMethod, Class<?> owner) {
        var caller = STATE_STACK_WALKER.walk(frames -> frames
                        .dropWhile(frame -> frame.getDeclaringClass() != AbilitySystemServer.class
                                || !frame.getMethodName().equals(entryMethod))
                        .skip(1)
                        .map(StackWalker.StackFrame::getDeclaringClass)
                        .findFirst())
                .orElse(null);
        return sameStateCodeSource(caller, AcademyCraft.class)
                || sameStateCodeSource(caller, owner);
    }

    private static boolean sameStateCodeSource(@Nullable Class<?> left, @Nullable Class<?> right) {
        if (left == null || right == null) return false;
        var leftDomain = stateProtectionDomain(left);
        var rightDomain = stateProtectionDomain(right);
        if (leftDomain != null && leftDomain == rightDomain) return true;
        var leftLocation = stateCodeSourceLocation(leftDomain);
        var rightLocation = stateCodeSourceLocation(rightDomain);
        return leftLocation != null && leftLocation.equals(rightLocation);
    }

    private static @Nullable ProtectionDomain stateProtectionDomain(Class<?> type) {
        try {
            return type.getProtectionDomain();
        } catch (SecurityException ignored) {
            return null;
        }
    }

    private static @Nullable URL stateCodeSourceLocation(@Nullable ProtectionDomain domain) {
        return domain == null || domain.getCodeSource() == null
                ? null : domain.getCodeSource().getLocation();
    }

    public static final class SubsystemRegistry {
        private static final Map<Identifier, AbilitySubsystem> SYNC_ROUTERS = new ConcurrentHashMap<>();

        public static void registerSubsystem(AbilitySubsystem subsystem, Identifier syncType) {
            SYNC_ROUTERS.put(syncType, subsystem);
        }

        static Runnable bind(AbilitySubsystem subsystem, Identifier type) {
            SYNC_ROUTERS.put(type, subsystem);
            return () -> SYNC_ROUTERS.computeIfPresent(type, (_, current) -> current == subsystem ? null : current);
        }

        public static Optional<AbilitySubsystem> getHandler(Identifier type) {
            return Optional.ofNullable(SYNC_ROUTERS.get(type));
        }

        public static List<AbilitySubsystem> getSubsystems() {
            return List.copyOf(SYNC_ROUTERS.values());
        }
    }

    @EventBusSubscriber
    public static final class ServerLifecycleHooks {
        @SubscribeEvent
        public static void tickMinecraftServerThread(ServerTickEvent.Pre event) {
            AcademyProfiler.runZone("academy.server.tick", () -> {
                var server = event.getServer();
                var instance = server.getAcademyCraftServer().getAbilitySystemServer();

                AcademyProfiler.runZone("academy.server.sync.pending", () -> {
                    var syncManager = instance.getSyncManager();
                    syncManager.processPendingTasks();
                });

                AcademyProfiler.runZone("academy.server.dev", () -> tickDevelopments(server));

                var playerList = server.getPlayerList().getPlayers();
                AcademyProfiler.runZone("academy.server.players", () ->
                        playerList.forEach(serverPlayer -> {
                            if (instance.playerDataManager.getData(serverPlayer.getUUID()) == null) return;
                            AcademyProfiler.runZone("academy.server.ability.tick", () ->
                                    SubsystemRegistry.getSubsystems().forEach(abilitySubsystem -> abilitySubsystem.tick(serverPlayer)));
                            AcademyProfiler.runZone("academy.server.sync.tick", () ->
                                    instance.getSyncManager().tick(serverPlayer));
                        }));

                AcademyProfiler.runZone("academy.server.dev.sync", () -> {
                    // Send DevSyncPacket for all developing/completed players
                    var devMap = DEVELOP_DATA_MAP;
                    var keys = List.copyOf(devMap.keySet());
                    for (var uuid : keys) {
                        var data = devMap.get(uuid);
                        if (data == null || data.getState() == DevState.IDLE) continue;
                        var player = server.getPlayerList().getPlayer(uuid);
                        if (player == null) continue;
                        MisakaNetworkServer.send(player, new DevSyncPacket(
                                data.getState(), data.getProgress(), data.getTargetId(), data.getMessage()
                        ));
                        if (data.getState() != DevState.DEVELOPING) {
                            devMap.remove(uuid);
                        }
                    }
                });
            });
        }
    }
}
