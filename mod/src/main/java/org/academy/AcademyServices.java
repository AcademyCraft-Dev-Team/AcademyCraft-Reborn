package org.academy;

import com.google.gson.Gson;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.academy.api.common.ability.AbilityCategory;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.program.ProgramTargetResolver;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.ability.*;
import org.academy.api.server.ability.AbilityResourceAccount;
import org.academy.api.server.ability.AbilitySubsystem;
import org.academy.api.server.ability.ServerContext;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv1.VectorBlast;
import org.academy.internal.common.ability.accelerator.skills.lv3.VectorDeviation;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.ability.aeromanip.skills.lv3.RejectingWind;
import org.academy.internal.common.ability.aeromanip.skills.lv4.Flight;
import org.academy.internal.common.ability.electromaster.arc.ElectromasterArcEffects;
import org.academy.internal.common.ability.electromaster.skills.lv1.ArcGenerate;
import org.academy.internal.common.ability.level0.skills.OutputControl;
import org.academy.internal.common.ability.meltdowner.skills.lv1.SingleHighSpeedElectronBeam;
import org.academy.internal.common.ability.proficiency.ProficiencyPolicy;
import org.academy.internal.common.attribute.BlockLootPlayerContext;
import org.academy.internal.common.attribute.PlayerAttributeRuntime;
import org.academy.internal.common.damage.AbilityHitEffects;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.academy.internal.common.entitycontrol.HealthOffsetAccess;
import org.academy.internal.common.entitycontrol.TrueHealthOffsetRuntime;
import org.academy.internal.common.erosion.ErodedBlocks;
import org.academy.internal.common.world.damagesource.DamagePenetrationGameTests;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting;
import org.academy.internal.common.world.damagesource.FriendlyFireSetting;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;
import org.academy.internal.common.world.damagesource.TrueDamageCompatibility;
import org.academy.internal.common.world.item.ItemDataComponents;
import org.academy.internal.common.world.item.SpatialStorageUnitItem;
import org.academy.internal.server.ability.AbilityBlockDrops;
import org.academy.internal.server.ability.AbilityEffectPolicy;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.academy.internal.server.ability.HostileTargets;
import org.academy.internal.server.ability.electromaster.MagneticFieldEffects;
import org.academy.internal.server.ability.gametest.AbilityGameTestSetup;
import org.academy.internal.server.ability.gametest.HostileTargetGameTests;
import org.academy.internal.server.ability.gametest.SkillRepairGameTests;
import org.academy.internal.server.commands.AcademyCraftCommand;
import org.academy.internal.server.config.AbilityConfig;
import org.academy.internal.server.damage.HealthLossGuards;
import org.academy.internal.server.entity.HealthRecovery;
import org.academy.internal.server.storage.SpatialStorageSavedData;
import org.academy.internal.server.storage.SpatialStorageService;
import org.academy.internal.server.team.TeamRelations;
import org.academy.internal.server.terminal.ControlTerminal;
import org.academy.internal.server.world.level.storage.PlayerData;
import org.academy.internal.server.world.level.storage.WorldData;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoublePredicate;
import java.util.function.Predicate;
import java.util.function.Supplier;

public final class AcademyServices {
    public static final java.util.function.Supplier<net.neoforged.neoforge.attachment.AttachmentType<java.util.Optional<org.academy.api.common.ability.AbilityActorState>>> ABILITY_ACTOR =
            () -> org.academy.internal.common.attachment.AttachmentTypes.ABILITY_ACTOR.get();

    public static final org.academy.api.common.ability.program.ProgramCatalogs PROGRAM_CATALOGS =
            new org.academy.internal.common.ability.program.AddonProgramCatalogs();

    public static final org.academy.api.common.ability.program.ProgramRuntime PROGRAM_RUNTIME =
            new org.academy.internal.common.ability.program.AddonProgramRuntime();

    private AcademyServices() {}

    public static final Abilities ABILITIES = new Abilities() {
        @Override
        public void registerContext(ServerContext serverContext) {
            AbilitySystemServer.registerContext(serverContext);
        }

        @Override
        public ServerAbilities system(Entity entity) {
            return AbilitySystemServer.getSystem(entity);
        }

        @Override
        public void registerSubsystem(AbilitySubsystem subsystem, Identifier syncType) {
            AbilitySystemServer.SubsystemRegistry.registerSubsystem(subsystem, syncType);
        }

        @Override
        public IntegerArgumentType abilityLevelArgument() {
            return AcademyCraftCommand.abilityLevelArgument();
        }

        @Override
        public CompletableFuture<Suggestions> suggestLearnedSkills(CommandContext<CommandSourceStack> context, SuggestionsBuilder builder) {
            return AcademyCraftCommand.suggestLearnedSkills(context, builder);
        }

        @Override
        public ServerAbilities system(CommandContext<CommandSourceStack> context) {
            return AcademyCraftCommand.CommandUtils.getSystem(context);
        }

        @Override
        public void registerExtension(String key) {
            AbilityConfig.registerExtension(key);
        }

        @Override
        public void registerRestriction(String skill, Predicate<Abilities.Policy> restriction) {
            ProficiencyPolicy.registerRestriction(skill, restriction::test);
        }

        @Override
        public Abilities.Policy serverPolicy(ServerPlayer player) {
            return ProficiencyPolicy.server(player);
        }

        @Override
        public Abilities.Policy clientPolicy() {
            return ProficiencyPolicy.client();
        }

        @Override
        public Gson createGson() {
            return WorldData.createGson();
        }

        @Override
        public AbilitySave getWorldData(File file) {
            return WorldData.getWorldData(file);
        }

        @Override
        public ServerAbilities system(MinecraftServerContext context) {
            return context.getAcademyCraftServer().getAbilitySystemServer();
        }

        @Override
        public AbilitySettings settings(MinecraftServerContext context) {
            return context.getAcademyCraftServer().getAbilityConfig();
        }

        @Override
        public AbilitySave readSave(String json) {
            return WorldData.createGson().fromJson(json, WorldData.class);
        }

        @Override
        public AbilityPlayerData readPlayer(String json) {
            return WorldData.createGson().fromJson(json, PlayerData.class);
        }
    };

    public static final Combat COMBAT = new Combat() {
        @Override
        public void syncTrueResistanceModifier(Player player, Identifier id, double amount, boolean enabled) {
            PlayerAttributeRuntime.syncTrueResistanceModifier(player, id, amount, enabled);
        }

        @Override
        public int electricalInterruptionTicks(LivingEntity target) {
            return AbilityHitEffects.electricalInterruptionTicks(target);
        }

        @Override
        public void banHeal(LivingEntity entity, double ceiling) {
            EntityControlApi.banHeal(entity, ceiling);
        }

        @Override
        public void allowHeal(LivingEntity entity) {
            EntityControlApi.allowHeal(entity);
        }

        @Override
        public void capTrueHealthTemporarily(LivingEntity entity, double value, long durationTicks) {
            EntityControlApi.capTrueHealthTemporarily(entity, value, durationTicks);
        }

        @Override
        public boolean canApplyMotionFrom(Entity source, Entity target) {
            return EntityMotionGuard.canApplyMotionFrom(source, target);
        }

        @Override
        public boolean blocksTeleport(Entity source, Entity target) {
            return EntityMotionGuard.wouldBlockTeleportFrom(source, target);
        }

        @Override
        public boolean isHostileTarget(LivingEntity actor, LivingEntity target) {
            return HostileTargets.isHostile(actor, target);
        }

        @Override
        public void runInternalCorrection(Entity entity, Runnable action) {
            EntityMotionGuard.runInternalCorrection(entity, action);
        }

        @Override
        public void runWithMotionSource(Entity source, Runnable action) {
            EntityMotionGuard.runWithMotionSource(source, action);
        }

        @Override
        public boolean isImmunePlayer(@Nullable Player player) {
            return DamageTypes.isImmunePlayer(player);
        }

        @Override
        public boolean canDestroyBlocks(ServerPlayer player) {
            return DestroyBlocksSetting.canDestroyBlocks(player);
        }

        @Override
        public boolean canDestroyBlocks(ServerPlayer player, Skill skill) {
            return DestroyBlocksSetting.canDestroyBlocks(player, skill);
        }

        @Override
        public boolean isFriendlyFireEnabled(Player player) {
            return FriendlyFireSetting.isFriendlyFireEnabled(player);
        }

        @Override
        public boolean preventsFriendlyFire(Player attacker, LivingEntity target) {
            return FriendlyFireSetting.shouldPrevent(attacker, target);
        }

        @Override
        public void trySetPvpEnabled(ServerPlayer player, boolean enabled) {
            PvpSetting.trySetPvpEnabled(player, enabled);
        }

        @Override
        public boolean allowsPvp(@org.jspecify.annotations.Nullable Player attacker, LivingEntity target) {
            return PvpSetting.protectionReason(attacker, target) == PvpSetting.ProtectionReason.NONE;
        }

        @Override
        public boolean preventsPvp(Player attacker, LivingEntity target) {
            return PvpSetting.shouldPrevent(attacker, target);
        }

        @Override
        public boolean preventsPvp(Player attacker, Entity target) {
            return PvpSetting.shouldPrevent(attacker, target);
        }

        @Override
        public boolean apply(ServerPlayer attacker, LivingEntity target, Skill skill, ResourceKey<DamageType> type, float amount) {
            return SkillDamageUtil.apply(attacker, target, skill, type, amount);
        }

        @Override
        public boolean apply(ServerPlayer attacker, LivingEntity target, Skill skill, ResourceKey<DamageType> type, float amount, float maximumHealthPart) {
            return SkillDamageUtil.apply(attacker, target, skill, type, amount, maximumHealthPart);
        }

        @Override
        public boolean applyDirect(ServerLevel level, LivingEntity target, SkillDamageSource source, float amount) {
            return SkillDamageUtil.applyDirect(level, target, source, amount);
        }

        @Override
        public boolean applyDirect(ServerLevel level, LivingEntity target, DamageSource source, float amount) {
            return SkillDamageUtil.applyDirect(level, target, source, amount);
        }

        @Override
        public boolean applyVerifiedTrueHealth(LivingEntity target, DamageSource source, float amount) {
            return SkillDamageUtil.applyVerifiedTrueHealth(target, source, amount);
        }

        @Override
        public boolean isHurtProbe(LivingEntity target, DamageSource source) {
            return TrueDamageCompatibility.isHurtProbe(target, source);
        }

        @Override
        public boolean deniesBlockDestruction(Level effectLevel) {
            return AbilityEffectPolicy.blockDestruction(effectLevel) == AbilityEffectPolicy.Decision.DENY;
        }

        @Override
        public boolean markHostile(LivingEntity attacker, LivingEntity target) {
            return HostileTargets.mark(attacker, target);
        }

        @Override
        public boolean isHostile(LivingEntity attacker, LivingEntity target) {
            return HostileTargets.isMarked(attacker, target);
        }

        @Override
        public <T> ProtectedResult<T> protectDeath(LivingEntity subject, float remainingHealth, Supplier<T> action) {
            return wrap(HealthLossGuards.protectDeath(subject, remainingHealth, action));
        }

        @Override
        public void setLossGuard(LivingEntity subject, Identifier source, AbilityResourceAccount account, double costPerHealth, boolean enabled) {
            HealthLossGuards.set(subject, source, account, costPerHealth, enabled);
        }

        @Override
        public float previewHealth(LivingEntity subject, float current, float requested) {
            return HealthLossGuards.preview(subject, current, requested);
        }

        @Override
        public boolean commitHealth(LivingEntity subject, float current, float requested, DoublePredicate writer) {
            return HealthLossGuards.commit(subject, current, requested, writer);
        }

        @Override
        public float restoreHealth(LivingEntity entity, float amount) {
            return HealthRecovery.restore(entity, amount);
        }

        @Override
        public boolean areAllied(Entity first, Entity second) {
            return TeamRelations.areAllied(first, second);
        }

        @Override
        public boolean bypassesMentalProtection(ServerPlayer actor, Identifier source) {
            return ControlTerminal.bypassesMentalProtection(actor, source);
        }

        @Override
        public ResourceKey<DamageType> darkmatterDamage() {
            return DamageTypes.DM_DAMAGE;
        }

        @Override
        public ResourceKey<DamageType> mentalDamage() {
            return DamageTypes.MENTAL_DAMAGE;
        }

        @Override
        public ResourceKey<DamageType> ctaDamage() {
            return DamageTypes.CTA;
        }
    };

    public static final WorldActions WORLD_ACTIONS = new WorldActions() {
        @Override
        public @Nullable ServerPlayer lootPlayer() {
            return BlockLootPlayerContext.current();
        }

        @Override
        public boolean withBlockDrops(ServerPlayer player, BooleanSupplier action) {
            return AbilityBlockDrops.run(player, action);
        }

        @Override
        public boolean harvestBlock(ServerLevel level, BlockPos pos, ServerPlayer controller, Entity breaker, ItemInstance tool, Consumer<List<ItemStack>> onDrops) {
            return AbilityBlockDrops.harvestBlock(level, pos, controller, breaker, tool, onDrops);
        }

        @Override
        public void blockChanged(LevelChunk chunk, BlockPos pos, BlockState after) {
            ErodedBlocks.changed(chunk, pos, after);
        }

        @Override
        public boolean storageEnabled(ItemStack stack) {
            return SpatialStorageUnitItem.isEnabled(stack);
        }

        @Override
        public List<ItemStack> carriedUnits(ServerPlayer player) {
            return SpatialStorageService.carriedUnits(player);
        }

        @Override
        public boolean collect(ServerPlayer player, ItemStack drop) {
            return SpatialStorageService.collect(player, drop);
        }

        @Override
        public boolean consumeStoredItem(MinecraftServer server, ItemStack unit, Predicate<ItemStack> filter) {
            return consume(server, unit, filter);
        }
    };

    public static final SkillActions SKILL_ACTIONS = new SkillActions() {
        @Override
        public boolean tryAutomatedAttackVectorBlast(ServerPlayer player) {
            return VectorBlast.Server.tryAutomatedAttack(player);
        }

        @Override
        public boolean isActiveVectorDeviation(ServerPlayer player) {
            return VectorDeviation.Server.isActive(player);
        }

        @Override
        public boolean isActiveVectorReflection(ServerPlayer player) {
            return VectorReflection.Server.isActive(player);
        }

        @Override
        public void spawnGlowCircle(ServerPlayer player, Vec3 direction, Vec3 position) {
            VectorReflection.Server.spawnGlowCircle(player, direction, position);
        }

        @Override
        public boolean tryPlayReflectionSound(LivingEntity player) {
            return VectorReflection.Server.tryPlayReflectionSound(player);
        }

        @Override
        public boolean tryAutomatedAttackRejectingWind(ServerPlayer player) {
            return RejectingWind.Server.tryAutomatedAttack(player);
        }

        @Override
        public void refreshFlightPermission(ServerPlayer player) {
            Flight.Server.refreshFlightPermission(player);
        }

        @Override
        public void spawnShieldInterceptRing(ServerLevel level, Vec3 center, Vec3 direction) {
            ElectromasterArcEffects.spawnShieldInterceptRing(level, center, direction);
        }

        @Override
        public boolean tryAutomatedAttackArcGenerate(ServerPlayer player) {
            return ArcGenerate.Server.tryAutomatedAttack(player);
        }

        @Override
        public <T> T callWithoutOutputAdjustment(Supplier<T> action) {
            return OutputControl.callWithoutOutputAdjustment(action);
        }

        @Override
        public void runWithoutOutputAdjustment(Runnable action) {
            OutputControl.runWithoutOutputAdjustment(action);
        }

        @Override
        public boolean isOutputAdjustmentBypassed() {
            return OutputControl.isOutputAdjustmentBypassed();
        }

        @Override
        public boolean tryAutomatedAttackSingleHighSpeedElectronBeam(ServerPlayer player) {
            return SingleHighSpeedElectronBeam.Server.tryAutomatedAttack(player);
        }

        @Override
        public void setPassives(LivingEntity subject, boolean enabled) {
            MagneticFieldEffects.setPassives(subject, enabled);
        }

        @Override
        public Skill vectorBlast() {
            return Skills.VECTOR_BLAST.get();
        }

        @Override
        public Skill arcGenerate() {
            return Skills.ARC_GENERATE.get();
        }

        @Override
        public Skill singleHighSpeedElectronBeam() {
            return Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get();
        }

        @Override
        public Skill rejectingWind() {
            return Skills.REJECTING_WIND.get();
        }

        @Override
        public Skill flight() {
            return Skills.FLIGHT.get();
        }

        @Override
        public Skill stormWing() {
            return Skills.STORM_WING.get();
        }

        @Override
        public Skill blackWing() {
            return Skills.BLACK_WING.get();
        }

        @Override
        public Skill whiteWing() {
            return Skills.WHITE_WING.get();
        }

        @Override
        public Skill platinumWing() {
            return Skills.PLATINUM_WING.get();
        }

        @Override
        public Skill outputControl() {
            return Skills.OUTPUT_CONTROL.get();
        }

        @Override
        public AbilityCategory accelerator() {
            return AbilityCategories.ACCELERATOR.get();
        }

        @Override
        public AbilityCategory electromaster() {
            return AbilityCategories.ELECTROMASTER.get();
        }

        @Override
        public AbilityCategory meltdowner() {
            return AbilityCategories.MELTDOWNER.get();
        }

        @Override
        public AbilityCategory aeromanip() {
            return AbilityCategories.AEROMANIP.get();
        }
    };

    public static final AbilityTests ABILITY_TESTS = new AbilityTests() {
        @Override
        public boolean hasHealthOffset(LivingEntity entity) {
            return ((HealthOffsetAccess) entity).academy$getHealthOffset() != null;
        }

        @Override
        public List<org.academy.api.common.ability.AbilityFactorProfile> builtinProfiles() {
            return List.of(
                    new org.academy.internal.common.ability.accelerator.Accelerator().getDevelopmentProfile().orElseThrow(),
                    new org.academy.internal.common.ability.electromaster.Electromaster().getDevelopmentProfile().orElseThrow(),
                    new org.academy.internal.common.ability.teleport.Teleport().getDevelopmentProfile().orElseThrow(),
                    new org.academy.internal.common.ability.meltdowner.Meltdowner().getDevelopmentProfile().orElseThrow(),
                    new org.academy.internal.common.ability.aeromanip.Aeromanip().getDevelopmentProfile().orElseThrow());
        }

        @Override
        public void resetDamage(LivingEntity target, boolean protection, float absorption) {
            DamagePenetrationGameTests.reset(target, protection, absorption);
        }

        @Override
        public void verifyPenetration(GameTestHelper helper, ServerPlayer attacker, LivingEntity target, List<Hit> hits) {
            DamagePenetrationGameTests.verifyPenetration(helper, attacker, target, hits.stream().map(hit -> new DamagePenetrationGameTests.Hit(hit.type(), hit.skill())).toList());
        }

        @Override
        public void initialize(GameTestHelper helper, ServerPlayer player, AbilityCategory category, int level, float capacity) {
            AbilityGameTestSetup.initialize(helper, player, category, level, capacity);
        }

        @Override
        public ServerPlayer player(GameTestHelper helper, int x) {
            return HostileTargetGameTests.player(helper, x);
        }

        @Override
        public void check(GameTestHelper helper, boolean condition, String message) {
            HostileTargetGameTests.check(helper, condition, message);
        }

        @Override
        public void verifyNormals(GameTestHelper helper, ServerPlayer player, List<ProgramTargetResolver> runtimes) {
            SkillRepairGameTests.verifyNormals(helper, player, runtimes);
        }

        @Override
        public void clearHealthOffset(LivingEntity entity) {
            TrueHealthOffsetRuntime.clear(entity);
        }

        @Override
        public void afterEntityTick(EntityTickEvent.Post event) {
            TrueHealthOffsetRuntime.afterEntityTick(event);
        }

        @Override
        public long healthOffset(LivingEntity entity) {
            return ((HealthOffsetAccess) entity).academy$getHealthOffset().encodedOffset;
        }

        @Override
        public long lastHit(LivingEntity entity) {
            return ((HealthOffsetAccess) entity).academy$getHealthOffset().lastHit;
        }
    };

    private static <T> Combat.ProtectedResult<T> wrap(HealthLossGuards.ProtectedResult<T> result) {
        return new Combat.ProtectedResult<>(result.value(), result.preventedDeath());
    }

    private static boolean consume(MinecraftServer server, ItemStack unit, Predicate<ItemStack> filter) {
        var id = unit.get(ItemDataComponents.SPATIAL_STORAGE_ID.get());
        return id != null && SpatialStorageSavedData.get(server).consumeOne(id, resource -> filter.test(resource.toStack()));
    }
}
