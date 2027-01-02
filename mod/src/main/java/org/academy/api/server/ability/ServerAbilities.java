package org.academy.api.server.ability;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.academy.api.common.ability.AbilityCategory;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.data.SkillData;
import org.academy.api.common.data.AbilityData;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public interface ServerAbilities {
    void bindSubsystem(AbilitySubsystem subsystem, ResourceLocation type, Runnable release);

    AbilitySync getSyncManager();

    AbilityPlayers getPlayerDataManager();

    AbilityCapacity getPlayerCPManager();

    AbilityPlayerData getPlayerData(UUID uuid);

    AbilityCategory getPlayerAbilityCategory(UUID uuid);

    boolean setPlayerSkillProficiency(UUID uuid, Skill skill, float proficiency);

    <T extends SkillData> boolean updatePlayerSkillData(UUID uuid, Skill skill, Class<T> type, Consumer<T> action);

    void addPlayerSkill(ServerPlayer serverPlayer, String skillKey);

    void releaseMaintenanceOccupation(UUID uuid, String skillId);

    int getPlayerLevel(UUID uuid);

    boolean castCpIfPossible(ServerPlayer player, Skill skill, Skill.CostCalculator calculator, Skill.SkillAction action);

    boolean castCpIfPossible(ServerPlayer player, Skill skill, float cost, Skill.SkillAction action);

    boolean castCpIfActionSucceeds(ServerPlayer player, Skill skill, float cost, BooleanSupplier action);

    boolean tryTimedOccupation(UUID uuid, float amount, Skill skill);

    boolean tryTimedOccupation(UUID uuid, float amount, Skill skill, int iterationPoints);

    boolean tryTimedOccupation(ServerPlayer player, float amount, Skill skill);

    boolean ensurePermanentOccupation(UUID uuid, float amount, Skill skill);

    boolean replacePermanentOccupation(UUID uuid, float amount, Skill skill);

    boolean replacePermanentOccupations(UUID uuid, Map<Skill, Float> amounts);

    boolean replacePermanentOccupationAndAddTimedOccupations(UUID uuid, Skill skill, float permanentAmount, List<TimedOccupationCharge> timedCharges);

    boolean canReplacePermanentOccupationAndAddTimedOccupations(UUID uuid, Skill skill, float permanentAmount, List<TimedOccupationCharge> timedCharges);

    boolean castWithPermanentOccupations(ServerPlayer player, Skill castSkill, float castCost, Map<Skill, Float> permanentAmounts);

    boolean canCastWithPermanentOccupations(ServerPlayer player, Skill castSkill, float castCost, Map<Skill, Float> permanentAmounts);

    void setPlayerLevel(UUID uuid, int level);

    float getPlayerAvailableCP(UUID uuid);

    void setPlayerAvailableCP(UUID uuid, float availableCP);

    float getPlayerMaxCP(UUID uuid);

    AbilityData.Status getPlayerStatus(UUID uuid);

    float getPlayerDamageMultiplier(UUID uuid);

    float getPlayerCalculationIntensity(UUID uuid);

    float getPlayerAbilityPowerMultiplier(UUID uuid);

    record TimedOccupationCharge(float amount, int iterationPoints) {
    }
}
