package org.academy.internal.server.ability;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.SkillProficiencyProfile;
import org.academy.api.common.ability.SyncTypes;
import org.academy.api.common.ability.sovereignty.ControlSovereignty;
import org.academy.api.server.ability.AbilityResourceAccount;
import org.academy.api.server.ability.AbilitySubsystem;
import org.academy.api.server.ability.SkillAvailability;
import org.academy.api.server.damage.HealthDamageObservations;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.electromaster.IronSandTuning;
import org.academy.internal.common.ability.electromaster.migration.ElectromasterSkillMigration;
import org.academy.internal.common.ability.electromaster.skills.lv4.IronSandArsenal;
import org.academy.internal.common.ability.electromaster.skills.lv5.ForcedEvolution;
import org.academy.internal.common.attribute.PlayerAttributeRuntime;
import org.academy.internal.server.ability.electromaster.IronSandResourceService;
import org.academy.internal.server.damage.DefenseFeedbackSuppression;
import org.academy.internal.server.damage.HealthLossGuards;

import java.util.*;

public final class IronSandResourceManager implements AbilitySubsystem, IronSandResourceService {
    public static final Identifier DEFENSE_SOURCE = AcademyCraft.academy("iron_sand_defense");
    public static final TagKey<Biome> RICH_BIOMES = TagKey.create(Registries.BIOME, AcademyCraft.academy("iron_sand_rich"));
    private final PlayerDataManager dataManager;
    private final PlayerCPManager cpManager;
    private final SyncManager sync;
    private final Set<UUID> defending = new HashSet<>();
    private final Map<UUID, Long> recoveryTicks = new HashMap<>();

    public IronSandResourceManager(PlayerDataManager dataManager, PlayerCPManager cpManager, SyncManager sync) {
        this.dataManager = dataManager;
        this.cpManager = cpManager;
        this.sync = sync;
    }

    private void installGuard(ServerPlayer player) {
        double rate = IronSandTuning.massCostMultiplier(Skills.IRON_SAND_ARSENAL.get().getEffectiveProficiencyMilestone(player));
        HealthLossGuards.set(player, DEFENSE_SOURCE, account(player), (current, requested, available) ->
                        ForcedEvolution.age(player) < 0 ? HealthLossGuards.resolve(current, requested, available, rate)
                                : guardHit(current, requested, available, rate, cpManager.getMaxMP(player.getUUID()),
                                HealthDamageObservations.guardPayment(player, DEFENSE_SOURCE)),
                resolution -> onAbsorbed(player, resolution), () -> isDefenseActive(player));
    }

    static HealthLossGuards.Resolution guardHit(double current, double requested, double available,
                                                double rate, double capacity, double paid) {
        var normal = HealthLossGuards.resolve(current, requested, available, rate);
        double remaining = Math.max(0, capacity * .30 - paid);
        double loss = current - Math.max(0, requested);
        if (!(capacity > 0) || !Double.isFinite(capacity) || !(loss > 0) || !Double.isFinite(loss)
                || !(rate > 0) || !Double.isFinite(rate) || !Double.isFinite(available)
                || available < remaining || loss * rate <= remaining) return normal;
        return new HealthLossGuards.Resolution(current, loss, remaining, true);
    }

    private static void onAbsorbed(ServerPlayer player, HealthLossGuards.Resolution resolution) {
        if (ForcedEvolution.age(player) >= 0) {
            HealthDamageObservations.recordGuardPayment(player, DEFENSE_SOURCE, resolution.cost());
        }
        if (resolution.fullyAbsorbed()) DefenseFeedbackSuppression.suppress(player);
        IronSandArsenal.Server.absorbed(player, PlayerAttributeRuntime.currentDamageSource());
    }

    private boolean available(ServerPlayer player) {
        return SkillAvailability.isLearnedAndAvailable(player, Skills.IRON_SAND_ARSENAL.get());
    }

    @Override
    public void onPlayerLogin(ServerPlayer player) {
        var data = dataManager.getData(player.getUUID());
        if (data == null) return;
        if (!data.isElectromasterMigrated()) {
            if (ElectromasterSkillMigration.merge(data.getMutableSkillDataMap())) {
                data.setPersistedSkillEnabled(ElectromasterSkillMigration.IRON_SAND, true);
                data.removePersistedSkillEnabled(ElectromasterSkillMigration.SHIELD);
                sync.schedulePlayerSync(player.getUUID(), SyncTypes.SKILL_DATA);
            }
            data.setElectromasterMigrated(true);
        }
        cpManager.releaseMaintenanceOccupation(player.getUUID(), Skills.FORCED_EVOLUTION.get().getKeyString());
        cpManager.releaseMaintenanceOccupation(player.getUUID(), ElectromasterSkillMigration.SHIELD);
        cpManager.releaseMaintenanceOccupation(player.getUUID(), ElectromasterSkillMigration.IRON_SAND);
        PlayerAttributeRuntime.syncTrueResistanceModifier(player,
                AcademyCraft.academy("electromagnetic_shield_true_resistance"), 0, false);
        setDefense(player, false);
        reconcileCapacity(player);
    }

    @Override
    public void onPlayerLogout(ServerPlayer player) {
        setDefense(player, false);
        recoveryTicks.remove(player.getUUID());
    }

    @Override
    public void tick(ServerPlayer player) {
        reconcileCapacity(player);
        if (!available(player) || !player.isAlive() || player.isSpectator()) {
            setDefense(player, false);
            if (!player.isAlive() && dataManager.getPlayerAbilityCategory(player.getUUID()) == AbilityCategories.ELECTROMASTER.get()) {
                cpManager.setCurrMP(player.getUUID(), 0);
            }
            return;
        }
        var now = (long) player.level().getServer().getTickCount();
        var previous = recoveryTicks.put(player.getUUID(), now);
        if (previous == null || previous != now) {
            int age = ForcedEvolution.age(player);
            account(player).recover(IronSandTuning.recoveryPerTick(cpManager.getAbilityPowerMultiplier(player.getUUID()),
                    player.level().getBiome(player.blockPosition()).is(RICH_BIOMES)) * ForcedEvolution.Phase.at(age).recovery(age));
        }
        if (isDefenseActive(player)) {
            if (maintainDefense(player)) {
                ControlSovereignty.maintain(player, Skills.IRON_SAND_ARSENAL.get().getKey(), true);
                installGuard(player);
                IronSandArsenal.Server.interceptNearby(player);
            } else {
                setDefense(player, false);
            }
        }
    }

    @Override
    public void processSync(ServerPlayer player) {
    }

    @Override
    public void reconcileCapacity(ServerPlayer player) {
        if (dataManager.getPlayerAbilityCategory(player.getUUID()) != AbilityCategories.ELECTROMASTER.get()) return;
        var data = dataManager.getData(player.getUUID());
        if (data == null) return;
        var cp = data.getCpData();
        var capacity = available(player) ? (float) IronSandTuning.capacity(cpManager.getAbilityPowerMultiplier(player.getUUID()),
                Skills.IRON_SAND_ARSENAL.get().getEffectiveProficiencyMilestone(player)) : 0;
        int age = ForcedEvolution.age(player);
        capacity *= ForcedEvolution.Phase.at(age).capacity(age);
        var current = cp.getCurrMP();
        if (capacity > 0 && !data.isIronSandInitialized()) {
            data.setIronSandInitialized(true);
            current = capacity;
        }
        current = Float.isFinite(current) ? Math.clamp(current, 0, capacity) : 0;
        if (cp.getMaxMP() != capacity || cp.getCurrMP() != current) {
            cp.setMaxMP(capacity);
            cp.setCurrMP(current);
            changed(player.getUUID());
        }
    }

    @Override
    public AbilityResourceAccount account(ServerPlayer player) {
        if (dataManager.getPlayerAbilityCategory(player.getUUID()) == AbilityCategories.ELECTROMASTER.get()) {
            return cpManager.mpAccount(player);
        }
        return new AbilityResourceAccount() {
            @Override
            public double current() {
                return 0;
            }

            @Override
            public double capacity() {
                return 0;
            }

            @Override
            public boolean tryConsume(double amount) {
                return Double.isFinite(amount) && amount == 0;
            }

            @Override
            public double recover(double amount) {
                return 0;
            }
        };
    }

    @Override
    public float getCurrent(ServerPlayer player) {
        return (float) account(player).current();
    }

    @Override
    public boolean adjustsCost() {
        return false;
    }

    @Override
    public Component insufficientResource(ServerPlayer player, float required) {
        return Component.translatable("message.academy.iron_sand.insufficient_mass", required, getCurrent(player));
    }

    public boolean tryCast(ServerPlayer player, Skill skill, float cpCost, float massCost,
                           int iterationTicks, String stackGroup, int stackLimit) {
        if (!available(player)) return false;
        reconcileCapacity(player);
        if (!cpManager.tryOccupationAndConsumeMP(player.getUUID(), cpCost, massCost, skill,
                iterationTicks, false, stackGroup, stackLimit)) return false;
        changed(player.getUUID());
        return true;
    }

    @Override
    public boolean isDefenseActive(ServerPlayer player) {
        return defending.contains(player.getUUID());
    }

    @Override
    public boolean setDefense(ServerPlayer player, boolean enabled) {
        if (enabled && (!SkillAvailability.requestExecution(player, Skills.IRON_SAND_ARSENAL.get(), false) || !player.isAlive() || player.isSpectator() || !maintainDefense(player)))
            return false;
        if (enabled) defending.add(player.getUUID());
        else {
            defending.remove(player.getUUID());
            cpManager.releaseMaintenanceOccupation(player.getUUID(), ElectromasterSkillMigration.IRON_SAND);
        }
        ControlSovereignty.maintain(player, Skills.IRON_SAND_ARSENAL.get().getKey(), enabled);
        if (enabled) installGuard(player);
        else HealthLossGuards.remove(player, DEFENSE_SOURCE);
        IronSandArsenal.Server.syncData(player);
        return true;
    }

    private boolean maintainDefense(ServerPlayer player) {
        var skill = Skills.IRON_SAND_ARSENAL.get();
        return AbilitySystemServer.getSystem(player).ensurePermanentOccupation(player.getUUID(),
                skill.adjustProficiencyCost(player, SkillProficiencyProfile.CostKind.MAINTENANCE,
                        IronSandTuning.DEFENSE_MAINTENANCE_CP), skill);
    }

    private void changed(UUID uuid) {
        var data = dataManager.getData(uuid);
        if (data != null) data.markDirty();
        sync.schedulePlayerSync(uuid, SyncTypes.CP_DATA);
    }
}
