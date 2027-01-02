package org.academy.internal.server.world.level.storage;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.annotations.SerializedName;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.data.CommonSkillData;
import org.academy.api.common.ability.data.SkillData;
import org.academy.api.common.ability.program.ProgramSharedVariables;
import org.academy.api.common.data.AbilityData;
import org.academy.api.common.registries.Registries;
import org.academy.api.server.ability.AbilityPlayerData;
import org.academy.api.server.ability.PlayerExtensionData;
import org.jspecify.annotations.Nullable;

import java.net.URL;
import java.security.ProtectionDomain;
import java.util.*;

public final class PlayerData implements AbilityPlayerData {
    private static final StackWalker STATE_STACK_WALKER = StackWalker.getInstance(
            StackWalker.Option.RETAIN_CLASS_REFERENCE
    );
    private static final Map<String, String> LEGACY_SKILL_ALIASES = Map.ofEntries(
            Map.entry("pulse_charge", "current_recharge"),
            Map.entry("vector_reduction", "vector_deviation"),
            Map.entry("lightning_spear", "thunder_lance"),
            Map.entry("thunder_clap", "thunderclap"),
            Map.entry("penetrate_teleport", "piercing_teleportation"),
            Map.entry("cut_through", "piercing_teleportation"),
            Map.entry("area_teleport_setup", "area_teleport_select"),
            Map.entry("area_teleport_start", "area_teleport_select"),
            Map.entry("assault_jet", "jet_strike"),
            Map.entry("brain_development_lv1", "brain_domain_development"),
            Map.entry("brain_development_lv2", "multiple_brain_domain_segmentation"),
            Map.entry("brain_development_lv3", "parallel_thought_computation"),
            Map.entry("brain_development_lv4", "complete_consciousness_analysis"),
            Map.entry("brain_development_lv5", "absolute_self_control"),
            Map.entry("level0_passive_lv1", "brain_domain_development"),
            Map.entry("level0_passive_lv2", "multiple_brain_domain_segmentation"),
            Map.entry("level0_passive_lv3", "parallel_thought_computation"),
            Map.entry("level0_passive_lv4", "complete_consciousness_analysis"),
            Map.entry("level0_passive_lv5", "absolute_self_control"),
            Map.entry("spreading_blast", "scatter_bomb"),
            Map.entry("kinetic_superposition", "kinetic_energy_applied"),
            Map.entry("directed_shock", "kinetic_energy_applied"),
            Map.entry("bioelectric_surge", "bioelectric_operation"),
            Map.entry("electron_barrier", "light_shield"),
            Map.entry("air_cushion", "laminar_buffer"),
            Map.entry("breathing_film", "breathing_bubble"),
            Map.entry("pressure_lock", "turbulent_cavitation"),
            Map.entry("atmosphere_blast_gun", "rejecting_wind"),
            Map.entry("wind_corridor", "high_speed_jet"),
            Map.entry("atmospheric_dominion", "adiabatic_compression")
    );
    private static final Set<String> RETIRED_SKILLS = Set.of(
            "academy:hell_flare",
            "academy:hyper_accelerate",
            "academy:chain_fusion"
    );
    @SerializedName("skillData")
    private final Map<String, SkillData> skillDataMap = new HashMap<>();
    @SerializedName("skillActivationStates")
    private final Map<String, Boolean> skillActivationStates = new HashMap<>();
    @SerializedName("retainedSkillProficiencies")
    private final Map<String, Float> retainedSkillProficiencies = new HashMap<>();
    @SerializedName("abilityProgramBooks")
    private @Nullable Map<String, String> abilityProgramBooks = new HashMap<>();
    @SerializedName("programStarterDismissed")
    private boolean programStarterDismissed;
    @SerializedName("programSharedVariables")
    private @Nullable Map<String, Map<String, ProgramSharedVariables.SavedValue>> programSharedVariables = new HashMap<>();
    @SerializedName("skills")
    private @Nullable Set<String> legacySkills;
    @SerializedName("abilityCategory")
    private @Nullable String abilityCategory;
    private transient @Nullable ResourceLocation abilityCategoryId;
    @SerializedName("propsData")
    private @Nullable PropsData propsData = new PropsData();

    @SerializedName("cpOccupations")
    private List<AbilityData.CpOccupationData> cpOccupations = new ArrayList<>();
    @SerializedName("cpData")
    private AbilityData cpData = new AbilityData();
    @SerializedName("legacyStates")
    private @Nullable Map<String, JsonElement> legacyStates;
    @SerializedName("addonStates")
    private @Nullable Map<String, JsonElement> addonStates = new HashMap<>();
    private transient @Nullable Map<ResourceLocation, Object> runtimeExtensions;
    @SerializedName("electromasterMigrated")
    private boolean electromasterMigrated;
    @SerializedName("ironSandInitialized")
    private boolean ironSandInitialized;

    public boolean isElectromasterMigrated() {
        return electromasterMigrated;
    }

    public void setElectromasterMigrated(boolean value) {
        electromasterMigrated = value;
        markDirty();
    }

    public boolean isIronSandInitialized() {
        return ironSandInitialized;
    }

    public void setIronSandInitialized(boolean value) {
        ironSandInitialized = value;
        markDirty();
    }

    @SerializedName("appliedCommonSkillMaxCpBonus")
    private float appliedCommonSkillMaxCpBonus;
    @SerializedName("maxCpInitialized")
    private boolean maxCpInitialized;

    @SerializedName("academyMaxCp")
    private float academyMaxCp;
    @SerializedName("challengeCpBonus")
    private float challengeCpBonus;

    @SerializedName("level")
    private @Nullable Integer legacyLevel;
    @SerializedName("computingPower")
    private @Nullable Float legacyComputingPower;
    @SerializedName("maxComputingPower")
    private @Nullable Float legacyMaxComputingPower;
    @SerializedName("computingPowerRecoverySpeed")
    private @Nullable Float legacyComputingPowerRecoverySpeed;

    private transient volatile boolean isDirty = false;
    private transient boolean skillActivationSyncDirty;

    static String canonicalizeSkillId(String skillId) {
        if (skillId.isBlank()) return skillId;

        var separator = skillId.indexOf(':');
        if (separator >= 0) {
            var namespace = skillId.substring(0, separator);
            if (!AcademyCraft.MOD_ID.equals(namespace)) return skillId;
        }
        var path = separator >= 0 ? skillId.substring(separator + 1) : skillId;
        var targetPath = LEGACY_SKILL_ALIASES.getOrDefault(path, PlayerExtensionData.resolveSkillPath(path));
        return AcademyCraft.MOD_ID + ":" + targetPath;
    }

    private static void mergeSkillData(SkillData target, SkillData source) {
        target.setProficiency(Math.max(target.getProficiency(), source.getProficiency()));
        target.setEnabled(target.isEnabled() || source.isEnabled());
    }

    private static int resolveMaxSkillLevel(String skillId) {
        var id = ResourceLocation.tryParse(skillId);
        if (id == null) return 3;
        return Registries.SKILLS.getHolder(id)
                .map(reference -> reference.value().getMaxSkillLevel())
                .orElse(3);
    }

    public void markDirty() {
        isDirty = true;
    }

    public void clean() {
        isDirty = false;
    }

    public boolean isDirty() {
        return isDirty;
    }

    public @Nullable String getAbilityCategory() {
        return abilityCategory;
    }

    public @Nullable ResourceLocation getAbilityCategoryId() {
        if (abilityCategoryId == null && abilityCategory != null) {
            abilityCategoryId = ResourceLocation.tryParse(abilityCategory);
        }
        return abilityCategoryId;
    }

    public void setAbilityCategory(String abilityCategory) {
        if (!isStateMutationCallerAllowed("setAbilityCategory")) return;
        if (!Objects.equals(this.abilityCategory, abilityCategory)) {
            this.abilityCategory = abilityCategory;
            abilityCategoryId = null;
            markDirty();
        }
    }

    public Map<String, SkillData> getSkillDataMap() {
        return Collections.unmodifiableMap(skillDataMap);
    }

    public Map<String, SkillData> getMutableSkillDataMap() {
        return isStateMutationCallerAllowed("getMutableSkillDataMap") ? skillDataMap : Map.of();
    }

    public Optional<Boolean> getPersistedSkillEnabled(String skillId) {
        return Optional.ofNullable(skillActivationStates.get(skillId));
    }

    public boolean setPersistedSkillEnabled(String skillId, boolean enabled) {
        if (!isStateMutationCallerAllowed("setPersistedSkillEnabled")) return false;
        if (skillId.isBlank()) return false;
        var previous = skillActivationStates.put(skillId, enabled);
        if (previous != null && previous == enabled) return false;
        skillActivationSyncDirty = true;
        markDirty();
        return true;
    }

    public boolean removePersistedSkillEnabled(String skillId) {
        if (!isStateMutationCallerAllowed("removePersistedSkillEnabled")) return false;
        if (skillActivationStates.remove(skillId) == null) return false;
        skillActivationSyncDirty = true;
        markDirty();
        return true;
    }

    public boolean consumeSkillActivationSyncDirty() {
        if (!isStateMutationCallerAllowed("consumeSkillActivationSyncDirty")) return false;
        var dirty = skillActivationSyncDirty;
        skillActivationSyncDirty = false;
        return dirty;
    }

    void retainLegacyState(String name, JsonElement state) {
        if (legacyStates == null) legacyStates = new HashMap<>();
        legacyStates.putIfAbsent(name, state);
    }

    public @Nullable JsonElement getLegacyState(String name) {
        return legacyStates == null ? null : legacyStates.get(name);
    }

    public void clearLegacyState(String name) {
        if (legacyStates != null && legacyStates.remove(name) != null) {
            if (legacyStates.isEmpty()) legacyStates = null;
            markDirty();
        }
    }

    public <T> void setExtension(PlayerExtensionData.Key<T> key, T value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        runtimeExtensions().put(key.id(), value);
        markDirty();
    }

    public <T> T getExtension(PlayerExtensionData.Key<T> key) {
        Objects.requireNonNull(key, "key");
        var cache = runtimeExtensions();
        var existing = cache.get(key.id());
        if (key.type().isInstance(existing)) {
            return key.type().cast(existing);
        }
        T loaded;
        var raw = addonStatesMap().get(key.id().toString());
        if (raw == null || raw.isJsonNull()) {
            loaded = null;
        } else {
            try {
                loaded = WorldData.createGson().fromJson(raw, key.type());
            } catch (RuntimeException ignored) {
                loaded = null;
            }
        }
        if (loaded == null) loaded = key.defaultFactory().get();
        cache.put(key.id(), loaded);
        return loaded;
    }

    void prepareExtensionsForSave(Gson gson) {
        if (runtimeExtensions == null || runtimeExtensions.isEmpty()) return;
        var target = addonStatesMap();
        for (var entry : runtimeExtensions.entrySet()) {
            target.put(entry.getKey().toString(), gson.toJsonTree(entry.getValue()));
        }
    }

    private Map<String, JsonElement> addonStatesMap() {
        if (addonStates == null) addonStates = new HashMap<>();
        return addonStates;
    }

    private Map<ResourceLocation, Object> runtimeExtensions() {
        if (runtimeExtensions == null) runtimeExtensions = new HashMap<>();
        return runtimeExtensions;
    }

    private boolean repairExtensions() {
        var changed = false;
        for (var key : PlayerExtensionData.all()) {
            changed |= repairExtension(key);
        }
        return changed;
    }

    private <T> boolean repairExtension(PlayerExtensionData.Key<T> key) {
        if (!addonStatesMap().containsKey(key.id().toString())
                && (runtimeExtensions == null || !runtimeExtensions.containsKey(key.id()))) {
            return false;
        }
        var value = getExtension(key);
        return key.repairer().test(value);
    }

    public boolean isSkillLearned(String skillId) {
        return skillDataMap.containsKey(skillId);
    }

    public void retainSkillProficiency(String skillId, SkillData data) {
        retainedSkillProficiencies.merge(skillId, data.getProficiency(), Math::max);
        markDirty();
    }

    public void restoreRetainedSkillProficiency(String skillId, SkillData data) {
        var retained = retainedSkillProficiencies.get(skillId);
        if (retained != null) data.setProficiency(Math.max(data.getProficiency(), retained));
    }

    public Map<String, Float> getRetainedSkillProficiencies() {
        return retainedSkillProficiencies;
    }

    public @Nullable String getAbilityProgramBook(String category) {
        return abilityProgramBooks().get(category);
    }

    public boolean isProgramStarterDismissed() {
        return programStarterDismissed;
    }

    public void dismissProgramStarter() {
        if (programStarterDismissed) return;
        programStarterDismissed = true;
        markDirty();
    }

    public Map<String, String> getAbilityProgramBooks() {
        return Map.copyOf(abilityProgramBooks());
    }

    public void setAbilityProgramBook(String category, String encodedBook) {
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(encodedBook, "encodedBook");
        var previous = abilityProgramBooks().put(category, encodedBook);
        if (!Objects.equals(previous, encodedBook)) markDirty();
    }

    public void removeAbilityProgramBook(String category) {
        if (abilityProgramBooks().remove(category) != null) markDirty();
    }

    public Map<String, ProgramSharedVariables.SavedValue> getProgramSharedVariables(String category) {
        var values = sharedVariables().get(category);
        if (values == null) return Map.of();
        var valid = new HashMap<>(values);
        return Map.copyOf(valid);
    }

    public void setProgramSharedVariable(
            String category, String name, ProgramSharedVariables.SavedValue value
    ) {
        sharedVariables().computeIfAbsent(category, unused -> new HashMap<>()).put(name, value);
        markDirty();
    }

    public void removeProgramSharedVariable(String category, String name) {
        var values = sharedVariables().get(category);
        if (values == null || values.remove(name) == null) return;
        if (values.isEmpty()) sharedVariables().remove(category);
        markDirty();
    }

    public void clearProgramSharedVariables(String category) {
        if (sharedVariables().remove(category) != null) markDirty();
    }

    private Map<String, Map<String, ProgramSharedVariables.SavedValue>> sharedVariables() {
        if (programSharedVariables == null) programSharedVariables = new HashMap<>();
        return programSharedVariables;
    }

    public AbilityData getCpData() {
        return cpData;
    }

    public void setCpData(AbilityData cpData) {
        if (!isStateMutationCallerAllowed("setCpData")) return;
        if (!Objects.equals(this.cpData, cpData)) {
            this.cpData = cpData;
            markDirty();
        }
    }

    public List<AbilityData.CpOccupationData> getCpOccupations() {
        return Collections.unmodifiableList(cpOccupations);
    }

    public List<AbilityData.CpOccupationData> getMutableCpOccupations() {
        return isStateMutationCallerAllowed("getMutableCpOccupations") ? cpOccupations : List.of();
    }

    public void setCpOccupations(List<AbilityData.CpOccupationData> cpOccupations) {
        if (!isStateMutationCallerAllowed("setCpOccupations")) return;
        this.cpOccupations = cpOccupations;
        markDirty();
    }

    private static boolean isStateMutationCallerAllowed(String entryMethod) {
        var caller = STATE_STACK_WALKER.walk(frames -> frames
                .dropWhile(frame -> frame.getDeclaringClass() != PlayerData.class
                        || !frame.getMethodName().equals(entryMethod))
                .skip(1)
                .map(StackWalker.StackFrame::getDeclaringClass)
                .findFirst()).orElse(null);
        return sameStateCodeSource(caller, AcademyCraft.class);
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

    public float getAppliedCommonSkillMaxCpBonus() {
        return appliedCommonSkillMaxCpBonus;
    }

    public void setAppliedCommonSkillMaxCpBonus(float bonus) {
        if (Float.compare(appliedCommonSkillMaxCpBonus, bonus) != 0) {
            appliedCommonSkillMaxCpBonus = bonus;
            markDirty();
        }
    }

    public boolean isMaxCpInitialized() {
        return maxCpInitialized;
    }

    public float getAcademyMaxCp() {
        return academyMaxCp;
    }

    public void setAcademyMaxCp(float maxCp) {
        if (!isStateMutationCallerAllowed("setAcademyMaxCp")) return;
        if (!Float.isFinite(maxCp) || maxCp < 100.0f) return;
        if (Float.compare(academyMaxCp, maxCp) != 0) {
            academyMaxCp = maxCp;
            markDirty();
        }
    }

    public void setMaxCpInitialized(boolean initialized) {
        if (maxCpInitialized != initialized) {
            maxCpInitialized = initialized;
            markDirty();
        }
    }

    public float getChallengeCpBonus() {
        return Mth.clamp(challengeCpBonus, 0.0f, 200.0f);
    }

    public boolean addChallengeCpBonus(float amount) {
        if (!Float.isFinite(amount) || amount <= 0.0f) return false;
        var next = Mth.clamp(getChallengeCpBonus() + amount, 0.0f, 200.0f);
        if (Float.compare(challengeCpBonus, next) == 0) return false;
        challengeCpBonus = next;
        markDirty();
        return true;
    }

    public PropsData getPropsData() {
        if (propsData == null) propsData = new PropsData();
        return propsData;
    }

    boolean migrateLegacyData() {
        var changed = migrateAbilityCategory();
        changed |= migrateSkillData();
        changed |= migrateLegacySkillSet();
        changed |= migrateSkillActivationStates();
        changed |= migrateRetainedSkillProficiencies();
        changed |= repairAbilityProgramBooks();
        changed |= removeRetiredSkills();
        changed |= migrateOccupations();
        changed |= migrateLegacyAbilityData();
        changed |= migrateInheritedProficiencies();
        changed |= repairExtensions();
        changed |= getPropsData().repair();
        if (changed) markDirty();
        return changed;
    }

    private Map<String, String> abilityProgramBooks() {
        if (abilityProgramBooks == null) abilityProgramBooks = new HashMap<>();
        return abilityProgramBooks;
    }

    private boolean repairAbilityProgramBooks() {
        if (abilityProgramBooks == null) {
            abilityProgramBooks = new HashMap<>();
            return true;
        }
        return abilityProgramBooks.entrySet().removeIf(entry ->
                ResourceLocation.tryParse(entry.getKey()) == null
                        || entry.getValue().isBlank());
    }

    private boolean migrateAbilityCategory() {
        if (abilityCategory == null || abilityCategory.isBlank() || abilityCategory.indexOf(':') >= 0) {
            return false;
        }
        abilityCategory = AcademyCraft.MOD_ID + ":" + abilityCategory;
        abilityCategoryId = null;
        return true;
    }

    private boolean migrateSkillData() {
        var original = new ArrayList<>(skillDataMap.entrySet());
        var changed = false;
        for (var entry : original) {
            var sourceId = entry.getKey();
            var targetId = canonicalizeSkillId(sourceId);
            var sourceData = entry.getValue();
            if (sourceData.hasLegacyProgress()) {
                sourceData.migrateLegacyProgress(resolveMaxSkillLevel(targetId));
                changed = true;
            }
            if (sourceId.equals(targetId)) continue;

            sourceData = skillDataMap.remove(sourceId);
            if (sourceData == null) continue;
            var targetData = skillDataMap.get(targetId);
            if (targetData == null) {
                skillDataMap.put(targetId, sourceData);
            } else {
                mergeSkillData(targetData, sourceData);
            }
            changed = true;
        }
        return changed;
    }

    private boolean migrateLegacySkillSet() {
        if (legacySkills == null) return false;
        for (var legacySkill : legacySkills) {
            skillDataMap.putIfAbsent(canonicalizeSkillId(legacySkill), new CommonSkillData());
        }
        legacySkills = null;
        return true;
    }

    private boolean migrateSkillActivationStates() {
        var original = new ArrayList<>(skillActivationStates.entrySet());
        var migrated = new HashMap<String, Boolean>();
        var changed = false;
        for (var entry : original) {
            var sourceId = entry.getKey();
            var enabled = entry.getValue();
            var targetId = canonicalizeSkillId(sourceId);
            changed |= !sourceId.equals(targetId);
            migrated.merge(targetId, enabled, Boolean::logicalOr);
        }
        for (var entry : skillDataMap.entrySet()) {
            var data = entry.getValue();
            if (migrated.containsKey(entry.getKey())) continue;
            migrated.put(entry.getKey(), data.isEnabled());
            changed = true;
        }
        if (!changed && migrated.equals(skillActivationStates)) return false;
        skillActivationStates.clear();
        skillActivationStates.putAll(migrated);
        return true;
    }

    private boolean removeRetiredSkills() {
        var changed = skillDataMap.keySet().removeIf(RETIRED_SKILLS::contains);
        changed |= skillActivationStates.keySet().removeIf(RETIRED_SKILLS::contains);
        changed |= cpOccupations.removeIf(occupation ->
                RETIRED_SKILLS.contains(canonicalizeSkillId(occupation.getSkillId()))
        );
        return changed;
    }

    private boolean migrateOccupations() {
        var changed = false;
        var migrated = new ArrayList<AbilityData.CpOccupationData>(cpOccupations.size());
        for (var occupation : cpOccupations) {
            var targetId = canonicalizeSkillId(occupation.getSkillId());
            changed |= !targetId.equals(occupation.getSkillId());
            var stackGroup = occupation.getStackGroup().equals(occupation.getSkillId())
                    ? targetId
                    : occupation.getStackGroup();
            migrated.add(new AbilityData.CpOccupationData(
                    occupation.getAmount(),
                    occupation.getIterationTicks(),
                    targetId,
                    occupation.isPermanent(),
                    stackGroup
            ));
        }
        if (changed) cpOccupations = migrated;
        return changed;
    }

    private boolean migrateLegacyAbilityData() {
        var changed = legacyLevel != null
                || legacyComputingPower != null
                || legacyMaxComputingPower != null
                || legacyComputingPowerRecoverySpeed != null;
        if (!changed) return false;

        if (legacyLevel != null) {
            cpData.setLevel(AbilityLevel.fromLevelCode(Mth.clamp(legacyLevel, 0, 6)));
        }
        if (legacyMaxComputingPower != null && Float.isFinite(legacyMaxComputingPower)) {
            cpData.setMaxCP(Math.max(0.0f, legacyMaxComputingPower));
        }
        if (legacyComputingPower != null && Float.isFinite(legacyComputingPower)) {
            cpData.setAvailableCP(Math.max(0.0f, legacyComputingPower), cpData.getMaxCP());
        }

        legacyLevel = null;
        legacyComputingPower = null;
        legacyMaxComputingPower = null;
        legacyComputingPowerRecoverySpeed = null;
        return true;
    }

    private boolean migrateInheritedProficiencies() {
        var changed = false;
        for (var mapping : PlayerExtensionData.inheritedProficiencies().entrySet()) {
            var source = skillDataMap.get(mapping.getKey());
            if (source != null && !skillDataMap.containsKey(mapping.getValue())) {
                var inherited = new CommonSkillData();
                inherited.setProficiency(source.getProficiency());
                skillDataMap.put(mapping.getValue(), inherited);
                changed = true;
            }
        }
        return changed;
    }

    private boolean migrateRetainedSkillProficiencies() {
        if (retainedSkillProficiencies.isEmpty()) return false;
        var migrated = new HashMap<String, Float>();
        retainedSkillProficiencies.forEach((skillId, proficiency) -> {
            if (!Float.isFinite(proficiency)) return;
            migrated.merge(
                    canonicalizeSkillId(skillId),
                    Mth.clamp(proficiency, SkillData.MIN_PROFICIENCY, SkillData.MAX_PROFICIENCY),
                    Math::max
            );
        });
        if (migrated.equals(retainedSkillProficiencies)) return false;
        retainedSkillProficiencies.clear();
        retainedSkillProficiencies.putAll(migrated);
        return true;
    }
}
