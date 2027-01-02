package org.academy.internal.server.ability;

import org.academy.internal.server.util.PlayerSnapshotSync;
import net.minecraft.advancements.AdvancementType;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.AdvancementEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.LearningHelper;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.AbilityResourceItem;
import org.academy.api.common.ability.SyncTypes;
import org.academy.api.common.ability.event.AbilityOverloadEvent;
import org.academy.api.common.ability.event.AbilityRecoveryEvent;
import org.academy.api.common.ability.pakcet.SyncAbilityDataPacket;
import org.academy.api.common.data.AbilityData;
import org.academy.api.common.registries.Registries;
import org.academy.api.server.ability.SkillTuning;
import org.academy.api.server.ability.AbilityResourceAccount;
import org.academy.api.server.ability.CpSponsorshipService;
import org.academy.api.server.ability.PortableAbilityResources;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.attribute.PlayerAttributeRuntime;
import org.academy.internal.common.world.level.block.AbilityDeveloperSleep;
import org.academy.internal.server.config.AbilityConfig;
import org.academy.internal.server.misaka.MisakaComputeIndex;
import org.academy.internal.server.misaka.MisakaComputeUsageTracker;
import org.academy.internal.server.misaka.MisakaDeviceQuotaSync;
import org.academy.internal.server.misaka.MisakaEquipmentRuntime;
import org.academy.internal.server.misaka.MisakaOrbitalCharge;
import org.academy.internal.server.misaka.ServerMisakaComputeAccess;
import org.academy.internal.server.world.level.storage.Player;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

public class PlayerCPManager implements AbilitySubsystem {
    private static final StackWalker STATE_STACK_WALKER = StackWalker.getInstance(
            StackWalker.Option.RETAIN_CLASS_REFERENCE
    );
    static final float BASE_MAX_CP = 100.0f;
    static final float MAX_SKILL_PROFICIENCY_CP_BONUS = 300.0f;
    static final float MAX_CHALLENGE_CP_BONUS = 200.0f;
    static final int OVERLOAD_TICKS = 200;
    static final float RECOVERED_CP_PER_SP = 10.0f;
    private static final float TICKS_PER_ITERATION_POINT = 20.0f;
    private static final int FOOD_SP_RECOVERY_TICKS_PER_NUTRITION = 20 * 10;
    private static final float CP_EPSILON = 1.0e-4f;
    private static final float CP_COST_MULTIPLIER = 1.0f;

    private final PlayerDataManager playerDataManager;
    private final PlayerSnapshotSync<SyncAbilityDataPacket> snapshots =
            new PlayerSnapshotSync<>(SyncAbilityDataPacket::sameState);
    private final SyncManager syncManager;
    private final AbilityConfig abilityConfig;
    private final Set<UUID> skillDebugPlayers = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<UUID, Float> cpIterationProgress = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Float> debugMaxCpOverrides = new ConcurrentHashMap<>();
    private final Map<UUID, Map<Identifier, Float>> equipmentMaxCpBonuses = new HashMap<>();
    private final Map<UUID, MpView> lastMpViews = new HashMap<>();

    public PlayerCPManager(PlayerDataManager manager, AbilityConfig config, SyncManager syncManager) {
        playerDataManager = manager;
        this.syncManager = syncManager;
        this.abilityConfig = config;
    }

    private static void enterOverload(AbilityData cpData, ServerPlayer player) {
        cpData.setStatus(AbilityData.Status.OVERLOAD);
        cpData.setStateTimer(OVERLOAD_TICKS);
        NeoForge.EVENT_BUS.post(new AbilityOverloadEvent(player));
    }

    static boolean advanceTimedOccupationIterations(
            @Nullable List<AbilityData.@Nullable CpOccupationData> occupations,
            int recoverySteps
    ) {
        if (occupations == null || occupations.isEmpty() || recoverySteps <= 0) return false;
        var changed = false;
        for (var occupation : occupations) {
            if (occupation == null || occupation.isPermanent()) continue;
            var previous = occupation.getIterationTicks();
            var next = Math.max(previous - recoverySteps, 0);
            if (next == previous) continue;
            occupation.setIterationTicks(next);
            changed = true;
        }
        return changed;
    }

    static CpRecoveryPlan planCpRecovery(float requestedCp, float remainderCp, int currentSp) {
        return planCpRecovery(requestedCp, remainderCp, currentSp, RECOVERED_CP_PER_SP);
    }

    static CpRecoveryPlan planCpRecovery(float requestedCp, float remainderCp, int currentSp,
                                         float recoveredCpPerSp) {
        var safeRecoveredCpPerSp = Float.isFinite(recoveredCpPerSp) && recoveredCpPerSp > 0.0f
                ? recoveredCpPerSp : RECOVERED_CP_PER_SP;
        if (!Float.isFinite(requestedCp) || requestedCp <= 0.0f || currentSp <= 0) {
            return new CpRecoveryPlan(
                    0.0f,
                    normalizeRecoveryRemainder(remainderCp, safeRecoveredCpPerSp),
                    0
            );
        }
        var normalizedRemainder = normalizeRecoveryRemainder(remainderCp, safeRecoveredCpPerSp);
        var recoverableBeforeEmpty = currentSp * safeRecoveredCpPerSp - normalizedRemainder;
        var recovered = Math.clamp(recoverableBeforeEmpty, 0.0f, requestedCp);
        if (recovered <= CP_EPSILON) {
            return new CpRecoveryPlan(0.0f, normalizedRemainder, 0);
        }

        var accumulated = normalizedRemainder + recovered;
        var spCost = Math.min(currentSp,
                Mth.floor((accumulated + CP_EPSILON) / safeRecoveredCpPerSp));
        var nextRemainder = accumulated - spCost * safeRecoveredCpPerSp;
        if (nextRemainder < CP_EPSILON) nextRemainder = 0.0f;
        return new CpRecoveryPlan(
                recovered,
                normalizeRecoveryRemainder(nextRemainder, safeRecoveredCpPerSp),
                spCost
        );
    }

    private static float normalizeRecoveryRemainder(float remainderCp, float recoveredCpPerSp) {
        if (!Float.isFinite(remainderCp) || remainderCp <= 0.0f) return 0.0f;
        var normalized = remainderCp % recoveredCpPerSp;
        return normalized < CP_EPSILON ? 0.0f : normalized;
    }

    static boolean isAutomaticSkillDebugPlayer(String playerName) {
        return "Dev".equals(playerName) || "Dusk_ark".equals(playerName);
    }

    static int getCpIterationRate(boolean skillDebugMode) {
        return skillDebugMode ? 5 : 1;
    }

    static boolean isAtomicReplacementAffordable(float available, float released, float required) {
        if (!Float.isFinite(available)
                || !Float.isFinite(released) || released < 0
                || !Float.isFinite(required) || required < 0) {
            return false;
        }
        if (required <= released) return true;
        var additionalRequired = required - released;
        return Float.isFinite(additionalRequired) && available >= additionalRequired;
    }

    static boolean isMaintenanceExchangeAffordable(float available, float released, float required) {
        if (!isAtomicReplacementAffordable(available, released, required)) return false;
        var credited = available + released;
        return required == 0 ? Float.isFinite(credited) && credited >= 0
                : Skill.hasSufficientCpToEnable(credited, required, 1);
    }

    private static int getSkillLevel(
            Player playerData,
            Skill skill
    ) {
        var data = playerData.getSkillDataMap().get(skill.getKeyString());
        return data == null ? 0 : skill.getLevelForProficiency(data.getProficiency());
    }

    static int foodSpRecoveryDurationTicks(int nutrition) {
        return (int) Math.min(
                Integer.MAX_VALUE,
                (long) Math.max(0, nutrition) * FOOD_SP_RECOVERY_TICKS_PER_NUTRITION
        );
    }

    static float normalizeDebugMaxCP(float maxCP) {
        return Float.isFinite(maxCP) ? Math.max(0.0f, maxCP) : 0.0f;
    }

    static float resolveEffectiveMaxCP(float naturalMaxCP, @Nullable Float debugOverride) {
        return debugOverride == null
                ? normalizeDebugMaxCP(naturalMaxCP)
                : normalizeDebugMaxCP(debugOverride);
    }

    static float calculationEfficiency(float maxCp) {
        return Float.isFinite(maxCp) ? Math.max(0.0f, maxCp) * 0.0005f : 0.0f;
    }

    static float abilityLevelCpBonus(int level) {
        if (level >= 5) return 300.0f;
        if (level == 4) return 140.0f;
        if (level == 3) return 60.0f;
        if (level == 2) return 20.0f;
        return 0.0f;
    }

    static float initialPersistentMaxCp(float storedMaxCp, float derivedBonus) {
        var safeStored = normalizeDebugMaxCP(storedMaxCp);
        var safeDerived = normalizeDebugMaxCP(derivedBonus);
        return Math.max(safeStored, BASE_MAX_CP + safeDerived);
    }

    static float applyDerivedMaxCpGrowth(float storedMaxCp, float appliedBonus, float desiredBonus) {
        var safeStored = normalizeDebugMaxCP(storedMaxCp);
        var safeApplied = normalizeDebugMaxCP(appliedBonus);
        var safeDesired = normalizeDebugMaxCP(desiredBonus);
        return Math.max(BASE_MAX_CP, safeStored + Math.max(0.0f, safeDesired - safeApplied));
    }

    @Override
    public void onPlayerLogin(ServerPlayer player) {
        snapshots.remove(player.getUUID());
        if (isAutomaticSkillDebugPlayer(player.getScoreboardName())) {
            skillDebugPlayers.add(player.getUUID());
        }
        MisakaComputeIndex.get(player.level().getServer()).putPlayerName(player.getGameProfile().name(), player.getUUID());
        refreshCommonSkillBonuses(player.getUUID());
        syncManager.schedulePlayerSync(player.getUUID(), SyncTypes.CP_DATA);
        ServerMisakaComputeAccess.INSTANCE.tickPlayer(player);
        MisakaDeviceQuotaSync.sync(player);
    }

    @Override
    public void onPlayerLogout(ServerPlayer player) {
        snapshots.remove(player.getUUID());
        lastMpViews.remove(player.getUUID());
        for (var source : List.copyOf(equipmentMaxCpBonuses.getOrDefault(player.getUUID(), Map.of()).keySet())) {
            setEquipmentMaxCpBonus(player.getUUID(), source, 0);
        }
        skillDebugPlayers.remove(player.getUUID());
        cpIterationProgress.remove(player.getUUID());
        MisakaComputeIndex.get(player.level().getServer()).removePlayerName(player.getGameProfile().name());
        ServerMisakaComputeAccess.INSTANCE.clearPlayer(player.getUUID());
        MisakaComputeUsageTracker.clearPlayer(player.getUUID());
        MisakaOrbitalCharge.clear(player.getUUID());
        MisakaEquipmentRuntime.clear(player.getUUID());
    }

    @Override
    public void tick(ServerPlayer player) {
        var playerData = playerDataManager.getData(player.getUUID());
        if (playerData == null) return;

        var cpData = playerData.getCpData();
        var occupations = playerData.getMutableCpOccupations();

        var category = playerDataManager.getPlayerAbilityCategory(player.getUUID());
        var builtin = AbilityCategories.isBuiltin(category);
        var dirty = false;
        if (builtin) {
            dirty |= restoreAcademyMaxCp(playerData, debugMaxCpOverrides.get(player.getUUID()), equipmentMaxCpBonus(player.getUUID()));
            dirty |= releaseInvalidOccupations(cpData, occupations, skillId -> {
                var id = Identifier.tryParse(skillId);
                return id != null && (PortableAbilityResources.isItemOccupation(id)
                        || Registries.SKILLS.get(id)
                        .map(reference -> LearningHelper.isSkillAvailableForCategory(category, reference.value()))
                        .orElse(false));
            }, getMaxCP(player.getUUID()));
        }

        var bonuses = getBonuses(player.getUUID());
        if (bonuses.overloadImmune() && cpData.getStatus() != AbilityData.Status.NORMAL) {
            cpData.setStatus(AbilityData.Status.NORMAL);
            cpData.setStateTimer(0);
            dirty = true;
        }

        dirty |= switch (cpData.getStatus()) {
            case NORMAL -> tickNormal(cpData, player, bonuses.overloadImmune());
            case PERSONAL_REALITY_OVERLOAD -> {
                tickWarning(cpData, player, bonuses.overloadImmune());
                yield true;
            }
            case OVERLOAD -> builtin
                    ? recoverOverload(cpData, occupations, player)
                    : tickOverload(cpData, occupations, player);
        };

        if (cpData.getStatus() != AbilityData.Status.OVERLOAD) {
            dirty |= builtin
                    ? recoverOccupations(player, cpData, occupations)
                    : processOccupations(player, cpData, occupations);
        }

        dirty |= cpData.tickFoodSpRecovery();

        AbilityDeveloperSleep.refreshNightSleepStatus(player);
        if (AbilityDeveloperSleep.shouldRecoverSp(player)
                && cpData.getCurrSP() < cpData.getMaxSP()) {
            cpData.addSP(1);
            dirty = true;
        }

        var mpView = mpView(player);
        var previousMpView = lastMpViews.put(player.getUUID(), mpView);
        if (dirty || cpData.isDirty() || !mpView.equals(previousMpView)) {
            playerData.markDirty();
            syncManager.schedulePlayerSync(player.getUUID(), SyncTypes.CP_DATA);
        }
    }

    @Override
    public void processSync(ServerPlayer serverPlayer) {
        var player = playerDataManager.getData(serverPlayer.getUUID());
        if (player == null) return;
        var cpData = player.getCpData();
        var mpView = mpView(serverPlayer);
        var displayed = cpData.copyWithMaxCP(getMaxCP(serverPlayer.getUUID()));
        displayed.setMaxMP(mpView.capacity());
        displayed.setCurrMP(mpView.current());
        var packet = new SyncAbilityDataPacket(
                displayed,
                getCalculationIntensity(serverPlayer.getUUID()),
                player.getMutableCpOccupations()
        );
        snapshots.sync(serverPlayer.getUUID(), serverPlayer.level().getServer().getTickCount(), packet, false,
                update -> MisakaNetworkServer.send(serverPlayer, update));
        cpData.clearDirty();
    }

    private boolean tickNormal(AbilityData cpData, ServerPlayer player, boolean overloadImmune) {
        if (overloadImmune || cpData.getAvailableCP() > 0.0f) return false;
        enterOverload(cpData, player);
        return true;
    }

    private void tickWarning(AbilityData cpData, ServerPlayer player, boolean overloadImmune) {
        if (overloadImmune) {
            cpData.setStatus(AbilityData.Status.NORMAL);
            cpData.setStateTimer(0);
            return;
        }
        enterOverload(cpData, player);
    }

    private boolean enterOverloadIfDepleted(UUID uuid, AbilityData cpData) {
        if (cpData.getAvailableCP() > 0.0f
                || cpData.getStatus() == AbilityData.Status.OVERLOAD
                || getBonuses(uuid).overloadImmune()) {
            return false;
        }
        cpData.setStatus(AbilityData.Status.OVERLOAD);
        cpData.setStateTimer(OVERLOAD_TICKS);
        var player = syncManager.getOnlinePlayer(uuid);
        if (player != null) NeoForge.EVENT_BUS.post(new AbilityOverloadEvent(player));
        syncManager.schedulePlayerSync(uuid, SyncTypes.CP_DATA);
        return true;
    }

    private boolean tickOverload(AbilityData cpData, List<AbilityData.CpOccupationData> occupations, ServerPlayer player) {
        return recoverOverload(cpData, occupations, player);
    }

    private boolean recoverOverload(AbilityData cpData, List<AbilityData.CpOccupationData> occupations, ServerPlayer player) {
        cpData.tickStateTimer();
        if (cpData.getStateTimer() <= 0) {
            cpData.setStatus(AbilityData.Status.NORMAL);
            cpData.setStateTimer(0);

            occupations.clear();
            var maxCP = getMaxCP(player.getUUID());
            cpData.setAvailableCP(maxCP, maxCP);

            NeoForge.EVENT_BUS.post(new AbilityRecoveryEvent(player));
            return true;
        }
        return false;
    }

    private boolean processOccupations(ServerPlayer player, AbilityData cpData, List<AbilityData.CpOccupationData> occupations) {
        return recoverOccupations(player, cpData, occupations);
    }

    private boolean recoverOccupations(ServerPlayer player, AbilityData cpData, List<AbilityData.CpOccupationData> occupations) {
        var dirty = releaseInactiveMaintenanceOccupations(player, cpData, occupations);
        var hasTimedOccupation = occupations.stream().anyMatch(occupation -> !occupation.isPermanent());
        if (!hasTimedOccupation) {
            cpIterationProgress.remove(player.getUUID());
            return dirty;
        }

        var debugMode = isSkillDebugMode(player.getUUID());
        var recoverySteps = 0;
        if (debugMode || cpData.getCurrSP() > 0) {
            var recoveryRate = (float) (getCpIterationRate(debugMode)
                    * PlayerAttributeRuntime.neuralIterationMultiplier(player)
                    * getBonuses(player.getUUID()).iterationMultiplier());
            float progress = cpIterationProgress.merge(player.getUUID(), recoveryRate, Float::sum);
            recoverySteps = Mth.floor(progress / TICKS_PER_ITERATION_POINT);
            if (recoverySteps > 0) {
                cpIterationProgress.put(
                        player.getUUID(),
                        progress - recoverySteps * TICKS_PER_ITERATION_POINT
                );
            }
        }

        if (cpData.getStatus() != AbilityData.Status.OVERLOAD && recoverySteps > 0) {
            dirty |= advanceTimedOccupationIterations(occupations, recoverySteps);
        }

        var it = occupations.iterator();
        while (it.hasNext()) {
            var occupation = it.next();

            if (occupation.isPermanent()) continue;
            if (!occupation.isFree()) continue;
            var recovered = occupation.getAmount();
            if (!debugMode) {
                var plan = planCpRecovery(
                        recovered,
                        cpData.getSpRecoveryCpRemainder(),
                        cpData.getCurrSP(),
                        getBonuses(player.getUUID()).recoveredCpPerSp()
                );
                recovered = plan.recoveredCp();
                if (recovered <= CP_EPSILON) continue;
                cpData.setSpRecoveryCpRemainder(plan.remainderCp());
                if (plan.spCost() > 0) cpData.addSP(-plan.spCost());
            }

            cpData.setAvailableCP(
                    cpData.getAvailableCP() + recovered,
                    getMaxCP(player.getUUID())
            );
            var remaining = occupation.getAmount() - recovered;
            if (remaining <= CP_EPSILON) it.remove();
            else occupation.setAmount(remaining);
            dirty = true;
        }
        return dirty;
    }

    private boolean releaseInactiveMaintenanceOccupations(
            ServerPlayer player,
            AbilityData cpData,
            List<AbilityData.CpOccupationData> occupations
    ) {
        var released = 0.0f;
        var iterator = occupations.iterator();
        while (iterator.hasNext()) {
            var occupation = iterator.next();
            if (!occupation.isPermanent()) continue;
            if ("academy:darkmatter_generation".equals(occupation.getSkillId())
                    && cpData.getCurrMP() > CP_EPSILON) continue;
            var id = Identifier.tryParse(occupation.getSkillId());
            var enabled = id != null && Registries.SKILLS.get(id)
                    .map(reference -> reference.value().isEnabled(player))
                    .orElse(false);
            if (enabled) continue;
            released += occupation.getAmount();
            iterator.remove();
        }
        if (released <= 0.0f) return false;
        cpData.setAvailableCP(cpData.getAvailableCP() + released, getMaxCP(player.getUUID()));
        return true;
    }

    public boolean isSkillDebugMode(UUID uuid) {
        return skillDebugPlayers.contains(uuid);
    }

    public boolean toggleSkillDebugMode(UUID uuid) {
        if (skillDebugPlayers.remove(uuid)) return false;
        skillDebugPlayers.add(uuid);
        return true;
    }

    public boolean tryOccupation(UUID uuid, float amount, Skill skill, int iterationTicks, boolean isPermanent) {
        return tryOccupation(uuid, amount, skill, iterationTicks, isPermanent, null, Skill.NO_STACK_LIMIT);
    }

    /** Final-cost CP account with occupation-specific rollback for synchronous effect submissions. */
    public AbilityResourceAccount resourceAccount(ServerPlayer player, Skill skill) {
        return resourceAccount(player, skill, Math.max(1, skill.getIterationTicks(player)));
    }

    public AbilityResourceAccount resourceAccount(ServerPlayer player, Skill skill, int iterationPoints) {
        return resourceAccount(player, skill.getKeyString(), iterationPoints,
                data -> getMaxStacks(player.getUUID(), skill, getSkillLevel(data, skill)));
    }

    public AbilityResourceAccount itemCpAccount(ServerPlayer player, Item item, int iterationPoints) {
        if (!(item instanceof AbilityResourceItem)) throw new IllegalArgumentException("Item is not an MP reservoir");
        return resourceAccount(player, PortableAbilityResources.occupationId(item), iterationPoints,
                data -> Skill.NO_STACK_LIMIT);
    }

    private AbilityResourceAccount resourceAccount(ServerPlayer player, String sourceId, int iterationPoints,
                                                   ToIntFunction<Player> stackLimit) {
        if (iterationPoints < 1) throw new IllegalArgumentException("Invalid iteration points");
        var uuid = player.getUUID();
        return new AbilityResourceAccount() {
            @Override public double current() {
                return player.isAlive() && !player.hasDisconnected() ? getAvailableCP(uuid) : 0;
            }
            @Override public double capacity() { return getMaxCP(uuid); }
            @Override public boolean tryConsume(double amount) {
                var payment = debit(amount);
                if (payment == null) return false;
                payment.commit();
                return true;
            }
            @Override public @Nullable Debit debit(double amount) {
                if (!player.level().getServer().isSameThread()) throw new IllegalStateException("CP requires the server thread");
                if (!Double.isFinite(amount) || amount < 0 || amount > current() || amount > Float.MAX_VALUE) return null;
                var data = playerDataManager.getData(uuid);
                if (data == null || data.getCpData().getStatus() == AbilityData.Status.OVERLOAD) return null;
                var occupations = data.getMutableCpOccupations();
                var limit = stackLimit.applyAsInt(data);
                if (limit != Skill.NO_STACK_LIMIT && countTimedStacks(occupations, sourceId) >= limit) return null;
                var cp = data.getCpData();
                var occupation = new AbilityData.CpOccupationData((float) amount,
                        iterationPoints, sourceId, false);
                occupations.add(occupation);
                cp.setAvailableCP(cp.getAvailableCP() - occupation.getAmount(), getMaxCP(uuid));
                data.markDirty();
                return new Debit() {
                    private boolean completed;
                    @Override public double amount() { return occupation.getAmount(); }
                    @Override public void commit() {
                        if (completed) return;
                        completed = true;
                        enterOverloadIfDepleted(uuid, cp);
                        syncManager.schedulePlayerSync(uuid, SyncTypes.CP_DATA);
                    }
                    @Override public void rollback() {
                        if (completed) return;
                        completed = true;
                        if (occupations.remove(occupation)) {
                            cp.setAvailableCP(cp.getAvailableCP() + occupation.getAmount(), getMaxCP(uuid));
                            data.markDirty();
                            syncManager.schedulePlayerSync(uuid, SyncTypes.CP_DATA);
                        }
                    }
                };
            }
            @Override public double recover(double amount) {
                if (!Double.isFinite(amount) || amount <= 0) return 0;
                var data = playerDataManager.getData(uuid);
                if (data == null) return 0;
                var occupations = data.getMutableCpOccupations();
                double remaining = amount;
                for (int index = occupations.size() - 1; index >= 0 && remaining > 0; index--) {
                    var occupation = occupations.get(index);
                    if (occupation.isPermanent() || !sourceId.equals(occupation.getSkillId())) continue;
                    var released = Math.min(remaining, occupation.getAmount());
                    remaining -= released;
                    if (released >= occupation.getAmount()) occupations.remove(index);
                    else occupation.setAmount((float) (occupation.getAmount() - released));
                }
                var recovered = amount - remaining;
                if (recovered > 0) {
                    var cp = data.getCpData();
                    cp.setAvailableCP((float) (cp.getAvailableCP() + recovered), getMaxCP(uuid));
                    data.markDirty();
                    syncManager.schedulePlayerSync(uuid, SyncTypes.CP_DATA);
                }
                return recovered;
            }
        };
    }

    public boolean tryOccupation(UUID uuid, float amount, Skill skill, int iterationTicks,
                                 boolean isPermanent, @Nullable String stackGroup, int stackLimit) {
        return tryOccupationAndConsumeMP(
                uuid, amount, 0.0f, skill, iterationTicks, isPermanent, stackGroup, stackLimit);
    }

    public boolean tryOccupationAndConsumeMP(
            UUID uuid,
            float cpAmount,
            float mpAmount,
            Skill skill,
            int iterationTicks,
            boolean isPermanent,
            @Nullable String stackGroup,
            int stackLimit
    ) {
        return tryOccupationAndConsumeMP(syncManager.getOnlinePlayer(uuid), uuid, cpAmount, mpAmount, skill,
                iterationTicks, isPermanent, stackGroup, stackLimit);
    }

    public boolean tryOccupationAndConsumeMP(ServerPlayer player, float cpAmount, float mpAmount, Skill skill,
                                             int iterationTicks, boolean isPermanent, @Nullable String stackGroup, int stackLimit) {
        return tryOccupationAndConsumeMP(player, player.getUUID(), cpAmount, mpAmount, skill,
                iterationTicks, isPermanent, stackGroup, stackLimit);
    }

    private boolean tryOccupationAndConsumeMP(@Nullable ServerPlayer player, UUID uuid, float cpAmount, float mpAmount,
                                              @Nullable Skill skill, int iterationTicks, boolean isPermanent,
                                              @Nullable String stackGroup, int stackLimit) {
        var playerData = playerDataManager.getData(uuid);
        if (playerData == null || skill == null
                || !Float.isFinite(cpAmount) || cpAmount < 0.0f
                || !Float.isFinite(mpAmount) || mpAmount < 0.0f) return false;

        var cpData = playerData.getCpData();
        var occupations = playerData.getMutableCpOccupations();
        var skillData = playerData.getSkillDataMap().get(skill.getKeyString());
        var level = (skillData != null) ? skill.getLevelForProficiency(skillData.getProficiency()) : 0;

        if (cpData.getStatus() == AbilityData.Status.OVERLOAD) return false;
        if (enterOverloadIfDepleted(uuid, cpData)) return false;
        var mpAccount = mpAmount > 0 ? (player == null ? intrinsicMpAccount(uuid) : mpAccount(player)) : null;
        var available = cpData.getAvailableCP();
        var ownCost = isPermanent ? cpAmount : Math.min(available, cpAmount);
        if (!canAffordCombinedCost(available, mpAccount == null ? 0 : (float) mpAccount.current(), ownCost, mpAmount)) return false;

        var hasDedicatedStackGroup = stackGroup != null && !stackGroup.isBlank();
        var normalizedStackGroup = hasDedicatedStackGroup ? stackGroup : skill.getKeyString();
        var maxStacks = hasDedicatedStackGroup
                ? (stackLimit == Skill.NO_STACK_LIMIT ? Skill.NO_STACK_LIMIT : Math.max(0, stackLimit))
                : getMaxStacks(uuid, skill, level);
        if (!isPermanent && maxStacks != Skill.NO_STACK_LIMIT) {
            var currentStacks = countTimedStacks(occupations, normalizedStackGroup);
            if (currentStacks >= maxStacks) return false;
        }

        if (cpAmount <= 0.0f && mpAmount <= 0.0f) return true;
        BooleanSupplier charge = () -> {
            if (mpAccount != null && !mpAccount.tryConsume(mpAmount)) return false;
            if (ownCost > 0.0f) {
                var duration = !isPermanent && iterationTicks <= 0
                        ? Math.max(1, Mth.ceil(cpAmount * 0.5f)) : iterationTicks;
                occupations.add(new AbilityData.CpOccupationData(
                        ownCost, duration, skill.getKeyString(), isPermanent, normalizedStackGroup));
                cpData.setAvailableCP(cpData.getAvailableCP() - ownCost, getMaxCP(uuid));
                enterOverloadIfDepleted(uuid, cpData);
            }
            playerData.markDirty();
            return true;
        };
        return cpAmount > ownCost + CP_EPSILON
                ? CpSponsorshipService.tryPayShortfallIf(uuid, cpAmount - ownCost, charge)
                : charge.getAsBoolean();
    }

    static boolean canAffordCombinedCost(
            float availableCp,
            float currentMp,
            float cpCost,
            float mpCost
    ) {
        if (!Float.isFinite(availableCp) || !Float.isFinite(currentMp)
                || !Float.isFinite(cpCost) || !Float.isFinite(mpCost)
                || cpCost < 0.0f || mpCost < 0.0f) return false;
        return availableCp + CP_EPSILON >= cpCost && currentMp + CP_EPSILON >= mpCost;
    }

    static long countTimedStacks(@Nullable List<AbilityData.CpOccupationData> occupations, @Nullable String stackGroup) {
        if (occupations == null || stackGroup == null || stackGroup.isBlank()) return 0;
        return occupations.stream()
                .filter(occupation -> !occupation.isPermanent())
                .filter(occupation -> stackGroup.equals(occupation.getStackGroup()))
                .count();
    }

    public void releaseMaintenanceOccupation(UUID uuid, String skillId) {
        modify(uuid, cpData -> {
            var playerData = playerDataManager.getData(uuid);
            if (playerData == null) return;
            var occupations = playerData.getMutableCpOccupations();

            var it = occupations.iterator();
            while (it.hasNext()) {
                var occ = it.next();
                if (occ.isPermanent() && skillId.equals(occ.getSkillId())) {
                    cpData.setAvailableCP(cpData.getAvailableCP() + occ.getAmount(), getMaxCP(uuid));
                    it.remove();
                }
            }
        });
    }

    public void releaseAllOccupations(UUID uuid) {
        modify(uuid, cpData -> {
            var playerData = playerDataManager.getData(uuid);
            if (playerData == null) return;
            var occupations = playerData.getMutableCpOccupations();
            occupations.clear();
            cpIterationProgress.remove(uuid);
            var maxCP = getMaxCP(uuid);
            cpData.setAvailableCP(maxCP, maxCP);
        });
        syncManager.schedulePlayerSync(uuid, SyncTypes.CP_DATA);
    }

    public boolean ensurePermanentOccupation(UUID uuid, float amount, Skill skill) {
        var playerData = playerDataManager.getData(uuid);
        if (playerData == null) return false;

        var matching = playerData.getMutableCpOccupations().stream()
                .filter(occupation -> occupation.isPermanent()
                        && skill.getKeyString().equals(occupation.getSkillId()))
                .toList();
        if (matching.size() == 1 && Float.compare(matching.getFirst().getAmount(), amount) == 0) {
            return true;
        }
        return replacePermanentOccupationsAndTryOccupation(
                uuid, Map.of(skill, amount), null, 0.0f, 0);
    }

    public boolean replacePermanentOccupationsAndTryOccupation(
            UUID uuid,
            Map<Skill, Float> permanentAmounts,
            @Nullable Skill timedSkill,
            float timedAmount,
            int iterationTicks
    ) {
        var plan = createAtomicOccupationPlan(
                uuid,
                permanentAmounts,
                timedSkill,
                timedAmount,
                iterationTicks
        );
        if (plan == null) return false;

        var playerData = plan.playerData();
        var cpData = playerData.getCpData();
        var occupations = playerData.getMutableCpOccupations();
        occupations.removeIf(occupation -> occupation.isPermanent()
                && plan.replacementIds().contains(occupation.getSkillId()));
        for (var entry : plan.permanentAmounts().entrySet()) {
            if (entry.getValue() <= 0) continue;
            occupations.add(new AbilityData.CpOccupationData(
                    entry.getValue(),
                    0,
                    entry.getKey().getKeyString(),
                    true
            ));
        }
        if (plan.timedAmount() > 0) {
            occupations.add(new AbilityData.CpOccupationData(
                    plan.timedAmount(),
                    plan.iterationTicks(),
                    Objects.requireNonNull(plan.timedSkill(), "Missing skill for timed occupation").getKeyString(),
                    false
            ));
        }
        cpData.setAvailableCP(plan.availableAfterRelease() - plan.totalRequired(), getMaxCP(uuid));
        enterOverloadIfDepleted(uuid, cpData);
        playerData.markDirty();
        syncManager.schedulePlayerSync(uuid, SyncTypes.CP_DATA);
        return true;
    }

    public interface MaintenanceExchange extends AutoCloseable {
        void commit();
        @Override void close();
    }

    /** Provisional, source-exact maintenance exchange. Complete it within the same server-thread call. */
    public @Nullable MaintenanceExchange exchangeMaintenance(UUID uuid, Map<Skill, Float> actualAmounts) {
        var plan = createAtomicOccupationPlan(uuid, actualAmounts, null, 0, 0, false);
        if (plan == null) return null;
        var data = plan.playerData();
        var cp = data.getCpData();
        var occupations = data.getMutableCpOccupations();
        var previous = occupations.stream().filter(occupation -> occupation.isPermanent()
                && plan.replacementIds().contains(occupation.getSkillId())).toList();
        var added = new ArrayList<AbilityData.CpOccupationData>();
        for (var entry : plan.permanentAmounts().entrySet()) {
            if (entry.getValue() > 0) added.add(new AbilityData.CpOccupationData(
                    entry.getValue(), 0, entry.getKey().getKeyString(), true));
        }
        occupations.removeAll(previous);
        occupations.addAll(added);
        cp.setAvailableCP(plan.availableAfterRelease() - plan.totalRequired(), getMaxCP(uuid));
        return new MaintenanceExchange() {
            private boolean completed;
            @Override public void commit() {
                if (completed) return;
                completed = true;
                data.markDirty();
                syncManager.schedulePlayerSync(uuid, SyncTypes.CP_DATA);
            }
            @Override public void close() {
                if (completed) return;
                completed = true;
                occupations.removeAll(added);
                occupations.addAll(previous);
                float restored = 0;
                for (var occupation : previous) restored += occupation.getAmount();
                cp.setAvailableCP(cp.getAvailableCP() + plan.totalRequired() - restored, getMaxCP(uuid));
                data.markDirty();
                syncManager.schedulePlayerSync(uuid, SyncTypes.CP_DATA);
            }
        };
    }

    public boolean canReplacePermanentOccupationsAndTryOccupation(
            UUID uuid,
            Map<Skill, Float> permanentAmounts,
            @Nullable Skill timedSkill,
            float timedAmount,
            int iterationTicks
    ) {
        return createAtomicOccupationPlan(
                uuid,
                permanentAmounts,
                timedSkill,
                timedAmount,
                iterationTicks
        ) != null;
    }

    public boolean replacePermanentOccupationAndTryTimedOccupations(
            UUID uuid,
            Skill skill,
            float permanentAmount,
            List<TimedOccupationCharge> timedCharges
    ) {
        var plan = createMixedOccupationPlan(uuid, skill, permanentAmount, timedCharges, false);
        return plan != null && applyMixedOccupationPlan(uuid, plan);
    }

    private boolean applyMixedOccupationPlan(UUID uuid, MixedOccupationPlan plan) {
        var playerData = plan.playerData();
        var cpData = playerData.getCpData();
        var occupations = playerData.getMutableCpOccupations();
        occupations.removeIf(occupation -> occupation.isPermanent()
                && plan.skill().getKeyString().equals(occupation.getSkillId()));
        if (plan.permanentAmount() > 0.0f) {
            occupations.add(new AbilityData.CpOccupationData(
                    plan.permanentAmount(), 0, plan.skill().getKeyString(), true));
        }
        for (var charge : plan.timedCharges()) {
            if (charge.amount() <= 0.0f) continue;
            occupations.add(new AbilityData.CpOccupationData(
                    charge.amount(), charge.iterationTicks(), plan.skill().getKeyString(), false));
        }
        cpData.setAvailableCP(plan.availableAfterRelease() - plan.totalRequired(), getMaxCP(uuid));
        enterOverloadIfDepleted(uuid, cpData);
        playerData.markDirty();
        syncManager.schedulePlayerSync(uuid, SyncTypes.CP_DATA);
        return true;
    }

    public boolean tryTimedOccupations(
            UUID uuid,
            @Nullable Skill skill,
            @Nullable List<TimedOccupationCharge> timedCharges
    ) {
        var playerData = playerDataManager.getData(uuid);
        if (playerData == null || skill == null || timedCharges == null) return false;
        var permanentAmount = playerData.getMutableCpOccupations().stream()
                .filter(AbilityData.CpOccupationData::isPermanent)
                .filter(occupation -> skill.getKeyString().equals(occupation.getSkillId()))
                .mapToDouble(AbilityData.CpOccupationData::getAmount)
                .sum();
        if (!Double.isFinite(permanentAmount) || permanentAmount > Float.MAX_VALUE) return false;
        var plan = createMixedOccupationPlan(uuid, skill, (float) permanentAmount, timedCharges, true);
        if (plan == null) return false;
        return plan.shortfall() > 0.0f
                ? CpSponsorshipService.tryPayShortfallIf(uuid, plan.shortfall(), () -> applyMixedOccupationPlan(uuid, plan))
                : applyMixedOccupationPlan(uuid, plan);
    }

    public boolean canReplacePermanentOccupationAndTryTimedOccupations(
            UUID uuid,
            Skill skill,
            float permanentAmount,
            List<TimedOccupationCharge> timedCharges
    ) {
        return createMixedOccupationPlan(uuid, skill, permanentAmount, timedCharges, false) != null;
    }

    private @Nullable MixedOccupationPlan createMixedOccupationPlan(
            UUID uuid,
            @Nullable Skill skill,
            float permanentAmount,
            @Nullable List<@Nullable TimedOccupationCharge> timedCharges,
            boolean allowTimedShortfall
    ) {
        var playerData = playerDataManager.getData(uuid);
        if (playerData == null || skill == null || timedCharges == null
                || !Float.isFinite(permanentAmount) || permanentAmount < 0.0f) return null;
        var cpData = playerData.getCpData();
        if (cpData.getStatus() == AbilityData.Status.OVERLOAD || enterOverloadIfDepleted(uuid, cpData)) return null;

        var normalizedCharges = new ArrayList<TimedOccupationCharge>(timedCharges.size());
        var timedTotal = 0.0f;
        for (var charge : timedCharges) {
            if (charge == null || !Float.isFinite(charge.amount()) || charge.amount() < 0.0f) return null;
            if (charge.amount() <= 0.0f) continue;
            var iterationTicks = charge.iterationTicks() > 0
                    ? charge.iterationTicks()
                    : Math.max(1, Mth.ceil(charge.amount() * 0.5f));
            normalizedCharges.add(new TimedOccupationCharge(charge.amount(), iterationTicks));
            timedTotal += charge.amount();
            if (!Float.isFinite(timedTotal)) return null;
        }

        var occupations = playerData.getMutableCpOccupations();
        var maxStacks = getMaxStacks(uuid, skill, getSkillLevel(playerData, skill));
        if (maxStacks != Skill.NO_STACK_LIMIT) {
            var currentStacks = occupations.stream()
                    .filter(occupation -> !occupation.isPermanent())
                    .filter(occupation -> skill.getKeyString().equals(occupation.getSkillId()))
                    .count();
            if (currentStacks + normalizedCharges.size() > maxStacks) return null;
        }

        var released = occupations.stream()
                .filter(AbilityData.CpOccupationData::isPermanent)
                .filter(occupation -> skill.getKeyString().equals(occupation.getSkillId()))
                .mapToDouble(AbilityData.CpOccupationData::getAmount)
                .sum();
        var totalRequired = permanentAmount + timedTotal;
        if (!Float.isFinite(totalRequired)) return null;
        var available = cpData.getAvailableCP();
        var shortfall = 0.0f;
        if (!isAtomicReplacementAffordable(available, (float) released, totalRequired)) {
            if (!allowTimedShortfall || !Float.isFinite(available) || available <= 0 || available >= timedTotal) return null;
            shortfall = timedTotal - available;
            var fraction = (double) available / timedTotal;
            normalizedCharges.replaceAll(charge -> new TimedOccupationCharge(
                    (float) (charge.amount() * fraction), charge.iterationTicks()));
            totalRequired = permanentAmount + available;
        }
        return new MixedOccupationPlan(
                playerData,
                skill,
                permanentAmount,
                List.copyOf(normalizedCharges),
                available + (float) released,
                totalRequired,
                shortfall
        );
    }

    private @Nullable AtomicOccupationPlan createAtomicOccupationPlan(
            UUID uuid,
            Map<Skill, Float> permanentAmounts,
            @Nullable Skill timedSkill,
            float timedAmount,
            int iterationTicks
    ) {
        return createAtomicOccupationPlan(uuid, permanentAmounts, timedSkill, timedAmount, iterationTicks, true);
    }

    private @Nullable AtomicOccupationPlan createAtomicOccupationPlan(
            UUID uuid, @Nullable Map<@Nullable Skill, @Nullable Float> permanentAmounts, @Nullable Skill timedSkill,
            float timedAmount, int iterationTicks, boolean enterOverload
    ) {
        var playerData = playerDataManager.getData(uuid);
        if (playerData == null || permanentAmounts == null) return null;

        var cpData = playerData.getCpData();
        if (cpData.getStatus() == AbilityData.Status.OVERLOAD) return null;
        if (enterOverload && enterOverloadIfDepleted(uuid, cpData)) return null;
        if (!Float.isFinite(timedAmount) || timedAmount < 0) return null;
        if (timedAmount > 0 && timedSkill == null) return null;

        var replacementIds = new HashSet<String>();
        var replacementTotal = 0.0f;
        for (var entry : permanentAmounts.entrySet()) {
            var skill = entry.getKey();
            var amount = entry.getValue();
            if (skill == null || amount == null || !Float.isFinite(amount) || amount < 0) return null;
            if (!replacementIds.add(skill.getKeyString())) return null;
            replacementTotal += amount;
            if (!Float.isFinite(replacementTotal)) return null;
        }

        var occupations = playerData.getMutableCpOccupations();
        if (timedAmount > 0) {
            var maxStacks = getMaxStacks(
                    uuid,
                    timedSkill,
                    getSkillLevel(playerData, timedSkill)
            );
            if (maxStacks != Skill.NO_STACK_LIMIT) {
                var currentStacks = occupations.stream()
                        .filter(occupation -> !occupation.isPermanent())
                        .filter(occupation -> timedSkill.getKeyString().equals(occupation.getSkillId()))
                        .count();
                if (currentStacks >= maxStacks) return null;
            }
        }

        var released = 0.0f;
        for (var occupation : occupations) {
            if (occupation.isPermanent() && replacementIds.contains(occupation.getSkillId())) {
                released += occupation.getAmount();
            }
        }
        var totalRequired = replacementTotal + timedAmount;
        var affordable = enterOverload
                ? isAtomicReplacementAffordable(cpData.getAvailableCP(), released, totalRequired)
                : isMaintenanceExchangeAffordable(cpData.getAvailableCP(), released, totalRequired);
        if (!Float.isFinite(totalRequired) || !affordable) {
            return null;
        }
        var effectiveIterationTicks = timedAmount <= 0
                ? 0
                : iterationTicks > 0
                ? iterationTicks
                : Math.max(1, Mth.ceil(timedAmount * 0.5f));
        return new AtomicOccupationPlan(
                playerData,
                Map.copyOf(permanentAmounts),
                Set.copyOf(replacementIds),
                timedSkill,
                timedAmount,
                effectiveIterationTicks,
                cpData.getAvailableCP() + released,
                totalRequired
        );
    }

    public boolean tryOccupationIf(
            UUID uuid,
            float amount,
            Skill skill,
            int iterationTicks,
            @Nullable BooleanSupplier action
    ) {
        var playerData = playerDataManager.getData(uuid);
        if (playerData == null || action == null || !Float.isFinite(amount) || amount < 0) return false;
        var cpData = playerData.getCpData();
        if (cpData.getStatus() == AbilityData.Status.OVERLOAD
                || enterOverloadIfDepleted(uuid, cpData)) return false;

        var skillData = playerData.getSkillDataMap().get(skill.getKeyString());
        var level = skillData == null ? 0 : skill.getLevelForProficiency(skillData.getProficiency());
        var maxStacks = getMaxStacks(uuid, skill, level);
        if (maxStacks != Skill.NO_STACK_LIMIT) {
            var currentStacks = playerData.getMutableCpOccupations().stream()
                    .filter(occupation -> !occupation.isPermanent())
                    .filter(occupation -> skill.getKeyString().equals(occupation.getSkillId()))
                    .count();
            if (currentStacks >= maxStacks) return false;
        }
        var available = cpData.getAvailableCP();
        if (amount > available) {
            return CpSponsorshipService.tryPayShortfallIf(uuid, amount - available,
                    () -> action.getAsBoolean() && tryOccupation(uuid, available, skill, iterationTicks, false));
        }
        return action.getAsBoolean() && tryOccupation(uuid, amount, skill, iterationTicks, false);
    }

    int getMaxStacks(UUID uuid, Skill skill, int skillLevel) {
        var base = SkillTuning.maxStacks(abilityConfig, skill, skill.getMaxStacks(skillLevel));
        return base == Skill.NO_STACK_LIMIT
                ? Skill.NO_STACK_LIMIT
                : Math.max(0, base + getBonuses(uuid).stackBonus());
    }

    @SubscribeEvent
    public void onPlayerEat(LivingEntityUseItemEvent.Finish event) {
        if (event.getEntity() instanceof ServerPlayer player && !player.level().isClientSide()) {
            var itemStack = event.getItem();
            if (itemStack.has(DataComponents.FOOD)) {
                var food = itemStack.get(DataComponents.FOOD);
                if (food != null) {
                    var saturationGained = food.nutrition() * food.saturation() * 2.0f;
                    var immediateRecovery = Math.max(0, (int) (saturationGained * 5));
                    var durationTicks = foodSpRecoveryDurationTicks(food.nutrition());
                    modify(player.getUUID(), data -> {
                        if (immediateRecovery > 0) data.addSP(immediateRecovery);
                        data.addFoodSpRecoveryTicks(durationTicks);
                    });
                }
            }
        }
    }

    @SubscribeEvent
    public void onAdvancementEarn(AdvancementEvent.AdvancementEarnEvent event) {
        var display = event.getAdvancement().value().display().orElse(null);
        if (display != null && display.getType() == AdvancementType.CHALLENGE) {
            var uuid = event.getEntity().getUUID();
            var playerData = playerDataManager.getData(uuid);
            if (playerData != null && playerData.addChallengeCpBonus(5.0f)) {
                refreshCommonSkillBonuses(uuid);
            }
        }
    }

    private void modify(UUID uuid, Consumer<AbilityData> action) {
        var playerData = playerDataManager.getData(uuid);
        if (playerData != null) {
            var cpData = playerData.getCpData();
            action.accept(cpData);
            if (cpData.isDirty()) {
                playerData.markDirty();
            }
        }
    }

    private <T> T query(UUID uuid, Function<AbilityData, T> mapper, T defaultValue) {
        var playerData = playerDataManager.getData(uuid);
        if (playerData == null) {
            return defaultValue;
        }
        return mapper.apply(playerData.getCpData());
    }

    public int getLevel(UUID uuid) {
        return query(uuid, AbilityData::getLevel, AbilityLevel.LEVEL0).getLevelCode();
    }

    public void setLevel(UUID uuid, int levelCode) {
        modify(uuid, cpData -> {
            cpData.setLevel(AbilityLevel.fromLevelCode(levelCode));
            cpData.setAbilityExp(0);
        });
        refreshCommonSkillBonuses(uuid);
    }

    public float getLevelBasicCP(int levelCode) {
        return BASE_MAX_CP;
    }

    public void setMaxCP(@Nullable UUID uuid, float newMaxCP) {
        if (uuid == null) return;
        var safeMaxCP = normalizeDebugMaxCP(newMaxCP);
        debugMaxCpOverrides.put(uuid, safeMaxCP);
        modify(uuid, cpData -> cpData.setAvailableCP(cpData.getAvailableCP(), safeMaxCP));
        syncManager.schedulePlayerSync(uuid, SyncTypes.CP_DATA);
    }

    public void setBaseMaxCP(UUID uuid, float newBaseMaxCP) {
        refreshCommonSkillBonuses(uuid);
    }

    public float getAbilityExp(UUID uuid) {
        return query(uuid, AbilityData::getAbilityExp, 0f);
    }

    public void setAbilityExp(UUID uuid, float amount) {
        modify(uuid, cpData -> cpData.setAbilityExp(amount));
    }

    public float getAbilityExpMax(UUID uuid) {
        var playerData = playerDataManager.getData(uuid);
        if (playerData == null) return 1f;

        var categoryId = playerData.getAbilityCategory();
        if (categoryId == null) return 1f;

        var categoryRef = Registries.ABILITY_CATEGORIES.get(Identifier.parse(categoryId));
        return categoryRef.map(category -> LearningHelper.getAbilityExpRequirement(category.value(), getLevel(uuid)))
                .orElse(1f);
    }

    public boolean canLevelUp(UUID uuid) {
        var level = getLevel(uuid);
        if (level >= 5) return false;
        if (playerDataManager.getPlayerAbilityCategory(uuid) == AbilityCategories.LEVEL0.get()) return level == 0;
        return getAbilityExp(uuid) >= getAbilityExpMax(uuid);
    }

    public void addLevelProgress(UUID uuid, float amount) {
        modify(uuid, cpData -> {
            var playerData = playerDataManager.getData(uuid);
            if (playerData == null) return;

            var mul = 1.0f;
            var categoryId = playerData.getAbilityCategory();
            if (categoryId != null) {
                var categoryRef = Registries.ABILITY_CATEGORIES.get(Identifier.parse(categoryId));
                if (categoryRef.isPresent()) {
                    mul = categoryRef.get().value().getProgIncrRate();
                }
            }
            cpData.setAbilityExp(Math.min(getAbilityExpMax(uuid), cpData.getAbilityExp() + amount * mul));
        });
    }

    public float getMaxCP(UUID uuid) {
        var playerData = playerDataManager.getData(uuid);
        var naturalMaxCP = BASE_MAX_CP;
        if (playerData != null && AbilityCategories.isBuiltin(playerDataManager.getPlayerAbilityCategory(uuid))) {
            naturalMaxCP = academyMaxCp(playerData);
        } else if (playerData != null) {
            naturalMaxCP = playerData.isMaxCpInitialized()
                    ? normalizeDebugMaxCP(playerData.getCpData().getMaxCP())
                    : initialPersistentMaxCp(
                    playerData.getCpData().getMaxCP(),
                    Math.max(
                            playerData.getAppliedCommonSkillMaxCpBonus(),
                            getDerivedMaxCpBonus(uuid)
                    )
            );
        }
        return resolveEffectiveMaxCP(naturalMaxCP, debugMaxCpOverrides.get(uuid)) + equipmentMaxCpBonus(uuid);
    }

    private float equipmentMaxCpBonus(UUID uuid) {
        float total = 0;
        for (float bonus : equipmentMaxCpBonuses.getOrDefault(uuid, Map.of()).values()) total += bonus;
        return total;
    }

    public void setEquipmentMaxCpBonus(UUID uuid, Identifier source, float bonus) {
        setEquipmentMaxCpBonuses(uuid, Map.of(source, bonus));
    }

    public void setEquipmentMaxCpBonuses(UUID uuid, Map<Identifier, Float> requested) {
        var playerData = playerDataManager.getData(uuid);
        if (playerData == null) return;
        var previous = equipmentMaxCpBonuses.getOrDefault(uuid, Map.of());
        var bonuses = new HashMap<>(previous);
        for (var entry : requested.entrySet()) {
            float safe = Float.isFinite(entry.getValue()) ? Math.clamp(entry.getValue(), 0, 100_000) : 0;
            if (safe > 0) bonuses.put(entry.getKey(), safe);
            else bonuses.remove(entry.getKey());
        }
        if (previous.equals(bonuses)) return;
        float oldMaximum = getMaxCP(uuid);
        if (bonuses.isEmpty()) equipmentMaxCpBonuses.remove(uuid);
        else equipmentMaxCpBonuses.put(uuid, bonuses);
        float maximum = getMaxCP(uuid);
        double occupations = playerData.getMutableCpOccupations().stream()
                .mapToDouble(AbilityData.CpOccupationData::getAmount).sum();
        float available = Math.clamp(playerData.getCpData().getAvailableCP() + maximum - oldMaximum,
                0f, (float) Math.max(0, maximum - occupations));
        playerData.getCpData().setAvailableCP(available, maximum);
        enterOverloadIfDepleted(uuid, playerData.getCpData());
        playerData.markDirty();
        syncManager.schedulePlayerSync(uuid, SyncTypes.CP_DATA);
    }

    public float getAvailableCP(UUID uuid) {
        return query(uuid, AbilityData::getAvailableCP, 0f);
    }

    public void setAvailableCP(UUID uuid, float availableCP) {
        var safeCP = Float.isFinite(availableCP) ? availableCP : 0f;
        modify(uuid, cpData -> {
            if (Float.compare(cpData.getAvailableCP(), safeCP) != 0) {
                cpData.setAvailableCP(safeCP, getMaxCP(uuid));
                enterOverloadIfDepleted(uuid, cpData);
            }
        });
    }

    public float getOccupiedCP(UUID uuid) {
        return getMaxCP(uuid) - getAvailableCP(uuid);
    }

    public AbilityData.Status getStatus(UUID uuid) {
        return query(uuid, AbilityData::getStatus, AbilityData.Status.NORMAL);
    }

    public void setStatus(UUID uuid, AbilityData.Status status) {
        var caller = STATE_STACK_WALKER.walk(frames -> frames
                .dropWhile(frame -> frame.getDeclaringClass() != PlayerCPManager.class
                        || !frame.getMethodName().equals("setStatus"))
                .skip(1)
                .map(StackWalker.StackFrame::getDeclaringClass)
                .findFirst())
                .orElse(null);
        var callerDomain = caller == null ? null : caller.getProtectionDomain();
        var academyDomain = AcademyCraft.class.getProtectionDomain();
        var allowed = callerDomain != null && callerDomain == academyDomain;
        if (!allowed && callerDomain != null && callerDomain.getCodeSource() != null) {
            var callerLocation = callerDomain.getCodeSource().getLocation();
            var academyLocation = academyDomain == null || academyDomain.getCodeSource() == null
                    ? null : academyDomain.getCodeSource().getLocation();
            allowed = callerLocation != null && callerLocation.equals(academyLocation);
        }
        if (!allowed) return;

        modify(uuid, cpData -> cpData.setStatus(status));
    }

    public int getStateTimer(UUID uuid) {
        return query(uuid, AbilityData::getStateTimer, 0);
    }

    public void setStateTimer(UUID uuid, int stateTimer) {
        var caller = STATE_STACK_WALKER.walk(frames -> frames
                .dropWhile(frame -> frame.getDeclaringClass() != PlayerCPManager.class
                        || !frame.getMethodName().equals("setStateTimer"))
                .skip(1)
                .map(StackWalker.StackFrame::getDeclaringClass)
                .findFirst())
                .orElse(null);
        var callerDomain = caller == null ? null : caller.getProtectionDomain();
        var academyDomain = AcademyCraft.class.getProtectionDomain();
        var allowed = callerDomain != null && callerDomain == academyDomain;
        if (!allowed && callerDomain != null && callerDomain.getCodeSource() != null) {
            var callerLocation = callerDomain.getCodeSource().getLocation();
            var academyLocation = academyDomain == null || academyDomain.getCodeSource() == null
                    ? null : academyDomain.getCodeSource().getLocation();
            allowed = callerLocation != null && callerLocation.equals(academyLocation);
        }
        if (!allowed) return;

        modify(uuid, cpData -> cpData.setStateTimer(stateTimer));
    }

    public int getCurrSP(UUID uuid) {
        return query(uuid, AbilityData::getCurrSP, 0);
    }

    public void setCurrSP(UUID uuid, int currSP) {
        modify(uuid, cpData -> cpData.setCurrSP(currSP));
    }

    public void addCurrSP(UUID uuid, int addSP) {
        modify(uuid, cpData -> cpData.addSP(addSP));
    }

    public int getMaxSP(UUID uuid) {
        return query(uuid, AbilityData::getMaxSP, 0);
    }

    public void setMaxSP(UUID uuid, int maxSP) {
        modify(uuid, cpData -> cpData.setMaxSP(maxSP));
    }

    public float getFreeCPRatio(UUID uuid) {
        var maxCP = getMaxCP(uuid);
        if (maxCP <= 0) return 0f;
        return getAvailableCP(uuid) / maxCP;
    }

    public float getDamageMultiplier(UUID uuid) {
        var ratio = Mth.clamp(getFreeCPRatio(uuid), 0, 1);
        var cpMultiplier = ratio >= 0.5f
                ? 1.0f
                : 0.25f + (ratio / 0.5f) * 0.75f;
        return cpMultiplier * getAbilityPowerMultiplier(uuid);
    }

    public float getCalculationEfficiency(UUID uuid) {
        return calculationEfficiency(getMaxCP(uuid));
    }

    public float getCalculationIntensity(UUID uuid) {
        return CP_COST_MULTIPLIER;
    }

    /** Compatibility multiplier for CP settlement. Capacity contributes to ability power instead. */
    public static float calculationIntensity(float capacity) {
        return CP_COST_MULTIPLIER;
    }

    public float getAbilityPowerMultiplier(UUID uuid) {
        return abilityPowerForCapacity(getMaxCP(uuid));
    }

    public static float abilityPowerForCapacity(float capacity) {
        return 1.0f + calculationEfficiency(capacity);
    }

    public void refreshCommonSkillBonuses(UUID uuid) {
        var playerData = playerDataManager.getData(uuid);
        if (playerData == null) return;

        var changed = updateAcademyMaxCp(playerData, getDerivedMaxCpBonus(uuid));
        changed |= restoreAcademyMaxCp(playerData, debugMaxCpOverrides.get(uuid), equipmentMaxCpBonus(uuid));
        if (changed) syncManager.schedulePlayerSync(uuid, SyncTypes.CP_DATA);
    }

    static float academyMaxCp(Player playerData) {
        var recorded = playerData.getAcademyMaxCp();
        var baseline = Float.isFinite(recorded) && recorded >= BASE_MAX_CP
                ? recorded : playerData.getCpData().getMaxCP();
        return initialPersistentMaxCp(baseline, playerData.getAppliedCommonSkillMaxCpBonus());
    }

    static boolean updateAcademyMaxCp(Player playerData, float desiredBonus) {
        var applied = normalizeDebugMaxCP(playerData.getAppliedCommonSkillMaxCpBonus());
        var desired = normalizeDebugMaxCP(desiredBonus);
        var previous = academyMaxCp(playerData);
        var next = playerData.isMaxCpInitialized()
                ? applyDerivedMaxCpGrowth(previous, applied, desired)
                : initialPersistentMaxCp(previous, Math.max(applied, desired));
        var tracked = Math.max(applied, desired);
        var changed = Float.compare(playerData.getAcademyMaxCp(), next) != 0
                || Float.compare(playerData.getAppliedCommonSkillMaxCpBonus(), tracked) != 0
                || !playerData.isMaxCpInitialized();
        playerData.setAcademyMaxCp(next);
        playerData.setAppliedCommonSkillMaxCpBonus(tracked);
        playerData.setMaxCpInitialized(true);
        return changed;
    }

    static boolean restoreAcademyMaxCp(Player playerData, @Nullable Float debugOverride) {
        return restoreAcademyMaxCp(playerData, debugOverride, 0);
    }

    static boolean restoreAcademyMaxCp(Player playerData, @Nullable Float debugOverride, float equipmentBonus) {
        var cpData = playerData.getCpData();
        var restored = academyMaxCp(playerData);
        var changed = Float.compare(playerData.getAcademyMaxCp(), restored) != 0;
        playerData.setAcademyMaxCp(restored);
        var oldMaximum = normalizeDebugMaxCP(cpData.getMaxCP());
        var available = normalizeDebugMaxCP(cpData.getAvailableCP());
        var effectiveMax = resolveEffectiveMaxCP(restored, debugOverride) + equipmentBonus;
        var adjusted = Math.clamp(available + (restored - oldMaximum), 0.0f, effectiveMax);
        if (Float.compare(cpData.getMaxCP(), restored) != 0) {
            cpData.setMaxCP(restored);
            changed = true;
        }
        if (Float.compare(cpData.getAvailableCP(), adjusted) != 0) {
            cpData.setAvailableCP(adjusted, effectiveMax);
            changed = true;
        }
        return changed;
    }

    static boolean releaseInvalidOccupations(
            AbilityData cpData, List<AbilityData.@Nullable CpOccupationData> occupations,
            Predicate<String> availableSkill, float maximum
    ) {
        var changed = false;
        double released = 0.0;
        var iterator = occupations.iterator();
        while (iterator.hasNext()) {
            var occupation = iterator.next();
            if (occupation != null) {
                var amount = occupation.getAmount();
                var skillId = occupation.getSkillId();
                if (Float.isFinite(amount) && amount > 0.0f
                        && skillId != null && availableSkill.test(skillId)) continue;
                if (Float.isFinite(amount) && amount > 0.0f) released += amount;
            }
            iterator.remove();
            changed = true;
        }
        if (released > 0.0) {
            cpData.setAvailableCP((float) Math.min(maximum,
                    normalizeDebugMaxCP(cpData.getAvailableCP()) + released), maximum);
        }
        return changed;
    }

    private float getDerivedMaxCpBonus(UUID uuid) {
        var playerData = playerDataManager.getData(uuid);
        if (playerData == null) return 0.0f;
        var category = playerDataManager.getPlayerAbilityCategory(uuid);

        var skillBonus = 0.0f;
        for (var entry : playerData.getSkillDataMap().entrySet()) {
            var id = Identifier.tryParse(entry.getKey());
            if (id == null) continue;
            var skill = Registries.SKILLS.get(id).map(Holder.Reference::value).orElse(null);
            if (skill == null || !LearningHelper.isSkillAvailableForCategory(category, skill)) continue;
            skillBonus += CommonSkillBonuses.reachedProficiencyThresholds(
                    entry.getValue().getProficiency()
            ) * 10.0f;
        }
        skillBonus = Math.min(skillBonus, MAX_SKILL_PROFICIENCY_CP_BONUS);

        return skillBonus
                + Math.min(playerData.getChallengeCpBonus(), MAX_CHALLENGE_CP_BONUS)
                + abilityLevelCpBonus(getLevel(uuid))
                + getBonuses(uuid).maxCp();
    }

    private CommonSkillBonuses.Bonuses getBonuses(UUID uuid) {
        var playerData = playerDataManager.getData(uuid);
        if (playerData == null) return CommonSkillBonuses.NONE;

        var category = playerDataManager.getPlayerAbilityCategory(uuid);
        return CommonSkillBonuses.calculate(
                playerData.getSkillDataMap(),
                getLevel(uuid),
                category.supportsCommonSkills()
        );
    }

    public float getRangeMultiplier(UUID uuid) {
        var ratio = Mth.clamp(getFreeCPRatio(uuid), 0, 1);
        if (ratio >= 0.5f) return 1.0f;
        return 0.50f + (ratio / 0.5f) * 0.50f;
    }

    public float getEffectiveDistanceMultiplier(UUID uuid) {
        var ratio = Mth.clamp(getFreeCPRatio(uuid), 0, 1);
        if (ratio >= 0.5f) return 1.0f;
        return 0.40f + (ratio / 0.5f) * 0.60f;
    }

    public float getCurrMP(UUID uuid) {
        return query(uuid, AbilityData::getCurrMP, 0f);
    }

    public void setCurrMP(UUID uuid, float currMP) {
        modify(uuid, cpData -> cpData.setCurrMP(currMP));
    }

    public void addCurrMP(UUID uuid, float addMP) {
        modify(uuid, cpData -> cpData.addMP(addMP));
    }

    public float getMaxMP(UUID uuid) {
        return query(uuid, AbilityData::getMaxMP, 0f);
    }

    public void setMaxMP(UUID uuid, float maxMP) {
        modify(uuid, cpData -> cpData.setMaxMP(maxMP));
    }

    public boolean tryConsumeMP(UUID uuid, float amount) {
        var player = syncManager.getOnlinePlayer(uuid);
        return (player == null ? intrinsicMpAccount(uuid) : mpAccount(player)).tryConsume(amount);
    }

    public AbilityResourceAccount mpAccount(ServerPlayer player) {
        var intrinsic = intrinsicMpAccount(player.getUUID());
        var type = PortableAbilityResources.resourceType(playerDataManager.getPlayerAbilityCategory(player.getUUID()));
        return type == null ? intrinsic : PortableAbilityResources.account(player, type, intrinsic,
                () -> {
                    player.getInventory().setChanged();
                    syncManager.schedulePlayerSync(player.getUUID(), SyncTypes.CP_DATA);
                });
    }

    private AbilityResourceAccount intrinsicMpAccount(UUID uuid) {
        return new AbilityResourceAccount() {
            @Override public double current() { return getCurrMP(uuid); }
            @Override public double capacity() { return getMaxMP(uuid); }
            @Override public boolean tryConsume(double amount) {
                if (!Double.isFinite(amount) || amount < 0 || amount > current() + CP_EPSILON) return false;
                if (amount > 0) {
                    setCurrMP(uuid, (float) Math.max(0, current() - amount));
                    syncManager.schedulePlayerSync(uuid, SyncTypes.CP_DATA);
                }
                return true;
            }
            @Override public double recover(double amount) {
                if (!Double.isFinite(amount) || amount <= 0) return 0;
                double received = Math.clamp(capacity() - current(), 0.0, amount);
                if (received > 0) {
                    setCurrMP(uuid, (float) (current() + received));
                    syncManager.schedulePlayerSync(uuid, SyncTypes.CP_DATA);
                }
                return received;
            }
        };
    }

    public float getAvailableMP(UUID uuid) {
        var player = syncManager.getOnlinePlayer(uuid);
        return player == null ? getCurrMP(uuid) : mpView(player).current();
    }

    public float getTotalMaxMP(UUID uuid) {
        var player = syncManager.getOnlinePlayer(uuid);
        return player == null ? getMaxMP(uuid) : mpView(player).capacity();
    }

    private MpView mpView(ServerPlayer player) {
        var account = mpAccount(player);
        return new MpView((float) account.current(), (float) account.capacity());
    }

    private record MpView(float current, float capacity) {
    }

    record CpRecoveryPlan(float recoveredCp, float remainderCp, int spCost) {
    }

    private record AtomicOccupationPlan(
            Player playerData,
            Map<Skill, Float> permanentAmounts,
            Set<String> replacementIds,
            @Nullable Skill timedSkill,
            float timedAmount,
            int iterationTicks,
            float availableAfterRelease,
            float totalRequired
    ) {
    }

    public record TimedOccupationCharge(float amount, int iterationTicks) {
    }

    private record MixedOccupationPlan(
            Player playerData,
            Skill skill,
            float permanentAmount,
            List<TimedOccupationCharge> timedCharges,
            float availableAfterRelease,
            float totalRequired,
            float shortfall
    ) {
    }
}
