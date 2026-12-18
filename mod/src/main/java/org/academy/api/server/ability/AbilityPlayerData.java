package org.academy.api.server.ability;

import com.google.gson.JsonElement;
import org.academy.api.common.ability.data.SkillData;
import org.academy.api.common.ability.program.ProgramSharedVariables;
import org.academy.api.common.data.AbilityData;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;

public interface AbilityPlayerData {
    void markDirty();

    Map<String, SkillData> getSkillDataMap();

    Map<String, SkillData> getMutableSkillDataMap();

    @Nullable JsonElement getLegacyState(String name);

    void clearLegacyState(String name);

    <T> void setExtension(PlayerExtensionData.Key<T> key, T value);

    <T> T getExtension(PlayerExtensionData.Key<T> key);

    boolean isSkillLearned(String skillId);

    Map<String, ProgramSharedVariables.SavedValue> getProgramSharedVariables(String category);

    void setProgramSharedVariable(String category, String name, ProgramSharedVariables.SavedValue value);

    void removeProgramSharedVariable(String category, String name);

    void clearProgramSharedVariables(String category);

    AbilityData getCpData();

    List<AbilityData.CpOccupationData> getCpOccupations();

    void setAcademyMaxCp(float maxCp);
}
