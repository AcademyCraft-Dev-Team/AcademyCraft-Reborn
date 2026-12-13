package org.academy.internal.server.ability.gametest;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.PlayLevelSoundEvent;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.entity.VitalSuppressionService;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorIncomingDamageCoordinator;
import org.academy.internal.common.ability.accelerator.skills.lv3.VectorDeviation;
import org.academy.internal.common.ability.accelerator.skills.lv4.ReflectionFilter;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.entitycontrol.HealthOffsetAccess;
import org.academy.internal.common.sounds.SoundEvents;
import org.academy.internal.common.world.damagesource.CTAEntityActuallyHurt;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.academy.internal.server.ability.gametest.HostileTargetGameTests.check;
import static org.academy.internal.server.ability.gametest.HostileTargetGameTests.player;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class VectorDefenseGameTests {
    private static final Identifier TEST = AcademyCraft.academy("vector_filter_feedback");

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, AcademyCraft.academy("vector_filter_feedback_function"),
                () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(TEST, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(TEST, new Instance(new TestData<>(environment, Identifier.withDefaultNamespace("empty"),
                80, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static void prepare(ServerPlayer player) {
        var system = AbilitySystemServer.getSystem(player);
        var id = player.getUUID();
        system.setPlayerAbilityCategory(id, AbilityCategories.ACCELERATOR.get());
        system.setPlayerLevel(id, 4);
        system.setPlayerBaseMaxCP(id, 10_000);
        system.setPlayerAvailableCP(id, 10_000);
        system.addPlayerSkill(player, Skills.VECTOR_DEVIATION.get().getKeyString());
        system.addPlayerSkill(player, Skills.VECTOR_REFLECTION.get().getKeyString());
        system.setPlayerSkillProficiency(id, Skills.VECTOR_DEVIATION.get(), 3000);
    }

    private static void deviation(ServerPlayer player) {
        var packet = VectorDeviation.TogglePacket.INSTANCE;
        packet.setPacketListener(player.connection);
        VectorDeviation.Server.handleToggle(packet);
    }

    private static void reflection(ServerPlayer player) {
        var packet = VectorReflection.TogglePacket.INSTANCE;
        packet.setPacketListener(player.connection);
        VectorReflection.Server.toggleReflection(packet);
    }

    private static void updateFilter(ServerPlayer player, List<String> whitelist, List<String> blacklist) {
        var packet = new ReflectionFilter.UpdatePacket("POSITIVE_FILTER", whitelist, blacklist, false);
        packet.setPacketListener(player.connection);
        ReflectionFilter.Server.handleUpdate(packet);
    }

    private static void verifyAdmission(GameTestHelper helper, ServerPlayer player) {
        var system = AbilitySystemServer.getSystem(player);
        var id = player.getUUID();
        var key = Skills.REFLECTION_FILTER.get().getKeyString();
        player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 200));
        deviation(player);
        check(helper, VectorDeviation.Server.usesFullHealthProtection(player) && player.hasEffect(MobEffects.SLOWNESS)
                        && player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 200)),
                "Full deviation must not filter potions without a learned filter");
        reflection(player);
        VectorReflection.Events.onPlayerTick(new PlayerTickEvent.Post(player));
        check(helper, VectorReflection.Server.isActive(player) && player.getActiveEffects().isEmpty()
                        && ReflectionFilter.getReflectionMaintenanceCost(player) == 40
                        && !system.getPlayerData(id).isSkillLearned(key),
                "Default reflection must work without granting the filter during activation or maintenance");
        reflection(player);
        system.addPlayerSkill(player, key);
        updateFilter(player, List.of("minecraft:weakness"), List.of("minecraft:speed"));
        check(helper, ReflectionFilter.getReflectionMaintenanceCost(player) == 70,
                "Learned filter mode and exception costs must survive reads");
    }

    private static void verifyEffects(GameTestHelper helper, ServerPlayer player) {
        var system = AbilitySystemServer.getSystem(player);
        var id = player.getUUID();
        var key = Skills.REFLECTION_FILTER.get().getKeyString();
        var skill = Skills.VECTOR_DEVIATION.get();
        var speed = player.getAttributeValue(Attributes.MOVEMENT_SPEED);
        system.setPlayerSkillProficiency(id, skill, 2000);
        player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 200));
        deviation(player);
        check(helper, VectorDeviation.Server.isActive(player) && player.hasEffect(MobEffects.SLOWNESS)
                        && player.getAttributeValue(Attributes.MOVEMENT_SPEED) < speed,
                "Lower proficiency deviation should keep existing potions");
        system.toggleSkill(id, key);
        system.setPlayerSkillProficiency(id, skill, 3000);
        VectorReflection.Server.maintainProtection(player);
        check(helper, VectorDeviation.Server.usesFullHealthProtection(player) && player.hasEffect(MobEffects.SLOWNESS),
                "A disabled filter must not protect full deviation");
        deviation(player);
        system.toggleSkill(id, key);
        deviation(player);
        check(helper, player.getActiveEffects().isEmpty() && player.getAttributeValue(Attributes.MOVEMENT_SPEED) == speed,
                "Direct deviation must remove the old effect and its attribute, not just hide it");
        check(helper, !player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 200))
                        && !player.addEffect(new MobEffectInstance(MobEffects.SPEED, 200))
                        && player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 200)),
                "Full deviation must use the configured mode, blacklist and whitelist");
        updateFilter(player, List.of(), List.of("minecraft:weakness"));
        check(helper, player.getActiveEffects().isEmpty(), "Editing a filter must purge newly blocked effects");
        system.toggleSkill(id, key);
        player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 200));
        system.toggleSkill(id, key);
        VectorReflection.Server.maintainProtection(player);
        check(helper, player.getActiveEffects().isEmpty(), "Maintenance must apply a re-enabled filter");
    }

    private static void verifySound(GameTestHelper helper, ServerPlayer player, DamageSource source) {
        var sounds = new ArrayList<SoundEvent>();
        Consumer<PlayLevelSoundEvent> listener = event -> {
            if (event.getLevel() != player.level() || event.getSound() == null) return;
            var sound = event.getSound().value();
            if (sound == SoundEvents.VECTOR_DEVIATION.get() || sound == SoundEvents.VECTOR_REFLECTION.get()) {
                sounds.add(sound);
            }
        };
        NeoForge.EVENT_BUS.addListener(listener);
        try {
            VectorIncomingDamageCoordinator.interceptVectorDefense(player, source, 2);
            VectorIncomingDamageCoordinator.interceptVectorDefense(player, source, 2);
            check(helper, sounds.equals(List.of(SoundEvents.VECTOR_DEVIATION.get())),
                    "Expected one throttled deviation cue for " + source + ", heard " + sounds);
            sounds.clear();
            reflection(player);
            VectorIncomingDamageCoordinator.interceptVectorDefense(player, source, 2);
            check(helper, sounds.equals(List.of(SoundEvents.VECTOR_REFLECTION.get())),
                    "Expected the reflection cue for " + source + ", heard " + sounds);
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
        }
    }

    private static void verifyTrueDamage(GameTestHelper helper, ServerPlayer player) {
        var attacker = helper.spawn(EntityTypes.HUSK, 5, 3, 5);
        var types = helper.getLevel().registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE);
        var cta = new DamageSource(types.getOrThrow(DamageTypes.CTA), attacker);
        var vec = new DamageSource(types.getOrThrow(DamageTypes.VEC), attacker);
        player.setHealth(2);
        deviation(player);
        check(helper, VectorDeviation.Server.usesFullHealthProtection(player), "Full deviation not armed");
        verifyBlocked(helper, player, cta);
        reflection(player);
        check(helper, VectorReflection.Server.isActive(player), "Reflection not armed");
        verifyBlocked(helper, player, vec);
        reflection(player);
        check(helper, SkillDamageUtil.applyVerifiedTrueHealth(player, cta, 1)
                        && CTAEntityActuallyHurt.readTrueHealth(player) < 2,
                "Unprotected control hit failed after deactivation");
    }

    private static void verifyBlocked(GameTestHelper helper, ServerPlayer player, DamageSource source) {
        var system = AbilitySystemServer.getSystem(player);
        float before = system.getPlayerAvailableCP(player.getUUID());
        check(helper, !SkillDamageUtil.applyVerifiedTrueHealth(player, source, 12)
                        && player.isAlive() && player.getHealth() == 2 && CTAEntityActuallyHurt.readTrueHealth(player) == 2
                        && ((HealthOffsetAccess) player).academy$getHealthOffset() == null
                        && !VitalSuppressionService.isSuppressed(player),
                "Blocked true damage left a projection or bypassed vector defense: " + source);
        check(helper, system.getPlayerAvailableCP(player.getUUID()) < before, "Vector defense skipped CP cost: " + source);
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);

        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) {
            super(info);
        }

        @Override
        public void run(GameTestHelper helper) {
            // Separate actors keep the two incoming sources out of each other's sound cooldown.
            var melee = player(helper, 2);
            var environment = player(helper, 8);
            var defended = player(helper, 11);
            try {
                prepare(melee);
                verifyAdmission(helper, melee);
                verifyEffects(helper, melee);
                var attacker = helper.spawn(EntityTypes.HUSK, 4, 3, 5);
                verifySound(helper, melee, melee.damageSources().mobAttack(attacker));
                prepare(environment);
                deviation(environment);
                verifySound(helper, environment, environment.damageSources().cactus());
                prepare(defended);
                verifyTrueDamage(helper, defended);
                helper.succeed();
            } finally {
                for (var subject : List.of(melee, environment, defended)) {
                    VectorDeviation.Server.forceDeactivate(subject);
                    VectorReflection.Server.forceDeactivate(subject);
                    helper.getLevel().getServer().getPlayerList().remove(subject);
                }
            }
        }

        @Override
        public MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        protected MutableComponent typeDescription() {
            return Component.literal("Vector defense filter and sound feedback");
        }
    }
}
