package org.academy.addon.common.mentalout.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.tags.TagKey;
import net.minecraft.tags.TagLoader;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.storage.ServerLevelData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.addon.common.mentalout.control.MentalControlRuntime;
import org.academy.addon.common.mentalout.control.MentalPerceptionRuntime;
import org.academy.addon.common.mentalout.control.MentaloutControlContext;
import org.academy.addon.common.mentalout.resistance.MentalResistanceManager;
import org.academy.addon.registry.AddonAbilityCategories;
import org.academy.addon.registry.AddonSkills;
import org.academy.api.common.entitycontrol.*;
import org.academy.api.common.gametest.GameTestData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

import static org.academy.AcademyServices.ABILITIES;
import static org.academy.AcademyServices.ABILITY_TESTS;

@EventBusSubscriber
public final class MentalDefenseGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("mental_defense_function");
    private static final Identifier SOURCE = AcademyCraft.academy("test_mental_defense");
    private static boolean feedbackRegistered;

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(TYPE);
        var data = GameTestData.of(environment, Identifier.withDefaultNamespace("empty"), 40, 0, true,
                Rotation.NONE, false, 1, 1, false, 16);
        event.registerTest(AcademyCraft.academy("mental_defense"), new Instance(data));
    }

    private static ServerPlayer player(GameTestHelper helper, List<Component> feedback) {
        var profile = new GameProfile(UUID.randomUUID(), "mental-test");
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(), profile, cookie.clientInformation()) {
            @Override
            public void sendOverlayMessage(Component message) {
                feedback.add(message);
            }
        };
        var connection = new Connection(PacketFlow.SERVERBOUND);
        GameTestData.connect(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    private static ControlHandle freeze(ServerPlayer controller, LivingEntity subject) {
        return MentalControlApi.apply(ControlRequest.permanent(
                controller, subject, SOURCE, 100, new ControlDirective.FreezeAi()));
    }

    private static List<Holder<EntityType<?>>> holders(EntityType<?>... types) {
        var holders = new ArrayList<Holder<EntityType<?>>>(types.length);
        for (var type : types) holders.add(BuiltInRegistries.ENTITY_TYPE.wrapAsHolder(type));
        return List.copyOf(holders);
    }

    private static void verify(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        var originalTime = level.getGameTime();
        var registry = BuiltInRegistries.ENTITY_TYPE;
        var originalTags = new HashMap<TagKey<EntityType<?>>, List<Holder<EntityType<?>>>>();
        for (var tag : registry.listTags().toList()) {
            originalTags.put(tag.key(), tag.stream().toList());
        }
        var testTags = new HashMap<>(originalTags);
        testTags.put(MentalControlTags.IMMUNE, holders(EntityTypes.COW, EntityTypes.PIG, EntityTypes.CHICKEN));
        testTags.put(MentalControlTags.RESISTANCE, holders(EntityTypes.SHEEP, EntityTypes.PLAYER));
        var feedback = new ArrayList<Component>();
        var players = new ArrayList<ServerPlayer>();
        var entities = new ArrayList<LivingEntity>();
        try {
            var replacement = new TagLoader.LoadResult<>(registry.key(), testTags);
            registry.prepareTagReload(replacement).apply();
            var controller = player(helper, feedback);
            players.add(controller);
            var playerSubject = player(helper, new ArrayList<>());
            players.add(playerSubject);
            var system = ABILITIES.system(controller);
            ABILITY_TESTS.initialize(helper, controller, AddonAbilityCategories.MENTALOUT.get(), 5, 10000);
            system.addPlayerSkill(controller, AddonSkills.MENTAL_INTERVENTION.get().getKeyString());

            var cow = helper.spawn(EntityTypes.COW, new BlockPos(2, 2, 2));
            var pig = helper.spawn(EntityTypes.PIG, new BlockPos(3, 2, 2));
            var chicken = helper.spawn(EntityTypes.CHICKEN, new BlockPos(4, 2, 2));
            var sheep = helper.spawn(EntityTypes.SHEEP, new BlockPos(5, 2, 2));
            var rosterOnly = helper.spawn(EntityTypes.SHEEP, new BlockPos(6, 2, 2));
            var plain = helper.spawn(EntityTypes.RABBIT, new BlockPos(7, 2, 2));
            entities.addAll(List.of(cow, pig, chicken, sheep, rosterOnly, plain));
            if (!feedbackRegistered) {
                MentalControlFeedbackApi.registerImmuneFeedback(Identifier.withDefaultNamespace("cow"),
                        (_, subject) -> subject.getCustomName() == null ? null
                                : Component.literal("immune:" + subject.getCustomName().getString()));
                MentalControlFeedbackApi.registerImmuneFeedback(Identifier.withDefaultNamespace("pig"),
                        (_, _) -> {
                            throw new IllegalStateException("Expected feedback fallback test");
                        });
                feedbackRegistered = true;
            }
            cow.setCustomName(Component.literal("first"));
            helper.assertTrue(MentaloutControlContext.toggleTarget(controller, cow)
                    == MentaloutControlContext.ToggleResult.UNSUPPORTED, "Immune cow must reject intervention");
            helper.assertTrue(MentalControlRuntime.notifyInterventionBlocked(controller, cow), "Must report immunity");
            helper.assertTrue(feedback.getLast().getString().equals("immune:first"), "Custom text must reach controller");
            cow.setCustomName(Component.literal("second"));
            helper.assertTrue(MentalControlFeedbackApi.immuneFeedback(controller, cow).getString().equals("immune:second"),
                    "Provider must inspect the actual target instance");
            var fallback = Component.translatable("message.academy.entity_control.protected_target");
            cow.setCustomName(null);
            helper.assertTrue(MentalControlFeedbackApi.immuneFeedback(controller, cow).equals(fallback), "Null fallback");
            helper.assertTrue(MentalControlFeedbackApi.immuneFeedback(controller, pig).equals(fallback), "Exception fallback");
            helper.assertTrue(MentalControlFeedbackApi.immuneFeedback(controller, chicken).equals(fallback), "Missing fallback");
            try {
                MentalControlFeedbackApi.registerImmuneFeedback(Identifier.withDefaultNamespace("cow"), (_, _) -> fallback);
                throw new AssertionError("Duplicate registration must fail");
            } catch (IllegalArgumentException expected) {
                helper.assertTrue(expected.getMessage() != null, "Duplicate registration must explain the rejection");
            }

            for (var subject : List.of(sheep, rosterOnly)) {
                helper.assertTrue(MentaloutControlContext.addTarget(controller, subject)
                        == MentaloutControlContext.ToggleResult.ADDED, "Tagged target must allow intervention");
            }
            var mobHandle = freeze(controller, sheep);
            MentaloutGameTests.closeOnFinish(helper, mobHandle);
            var playerHandle = freeze(controller, playerSubject);
            MentaloutGameTests.closeOnFinish(helper, playerHandle);
            var plainHandle = freeze(controller, plain);
            MentaloutGameTests.closeOnFinish(helper, plainHandle);
            var perception = MentalPerceptionRuntime.apply(controller, sheep, plain, SOURCE, 100, Long.MAX_VALUE);
            MentaloutGameTests.closeOnFinish(helper, perception);
            var start = level.getGameTime();

            for (var elapsed = 0; elapsed <= 501; elapsed++) {
                ((ServerLevelData) level.getLevelData()).setGameTime(start + elapsed);
                MentalControlRuntime.tick(server);
                MentalPerceptionRuntime.tick(server);
                MentalResistanceManager.tick(server);
                if (elapsed == 200) {
                    mobHandle.close();
                    mobHandle = freeze(controller, sheep);
                    MentaloutGameTests.closeOnFinish(helper, mobHandle);
                }
                if (elapsed == 400) {
                    helper.assertTrue(!mobHandle.isClosed() && !playerHandle.isClosed(), "Exactly 20 seconds must not break");
                }
                if (elapsed == 401) {
                    helper.assertTrue(mobHandle.isClosed() && playerHandle.isClosed(), "Mobs and players must break");
                    helper.assertTrue(perception.isClosed(), "Automatic resistance must close perception");
                    helper.assertTrue(MentalControlApi.resistanceRemainingTicks(sheep) == 100, "Block must last 100 ticks");
                    helper.assertTrue(!MentalControlApi.supports(sheep, ControlCapability.FREEZE_AI), "Block must deny controls");
                    helper.assertTrue(MentaloutControlContext.subjects(controller).contains(sheep), "Roster must remain");
                    helper.assertTrue(MentalControlRuntime.evaluateIntervention(sheep, ControlCapability.FREEZE_AI).supported(),
                            "Intervention must be exempt from automatic block");
                    try (var unexpected = freeze(controller, sheep)) {
                        throw new AssertionError("Active resistance accepted lease " + unexpected.id());
                    } catch (ControlApplyException expected) {
                        helper.assertTrue(expected.reason() == ControlRejectionReason.PROTECTED_PLAYER,
                                "Resistance must reject the lease as protected");
                    }
                }
                if (elapsed == 500) {
                    helper.assertTrue(MentalControlApi.resistanceRemainingTicks(sheep) == 1, "Last block tick");
                }
            }
            helper.assertTrue(MentalControlApi.resistanceRemainingTicks(sheep) == 0, "Block must expire at 5 seconds");
            freeze(controller, sheep).close();
            helper.assertTrue(!plainHandle.isClosed(), "Untagged entity must retain control");
            helper.assertTrue(MentalControlApi.resistanceRemainingTicks(rosterOnly) == 0, "Intervention alone must not count");
            helper.assertTrue(MentaloutControlContext.subjects(controller).contains(rosterOnly), "Intervention must remain");
            plainHandle.close();
            MindDestructionRegression.verify(helper, controller, cow, sheep, plain, playerSubject);
            helper.succeed();
        } finally {
            MentalResistanceManager.clear();
            for (var entity : entities) {
                MentalControlRuntime.releaseBySubject(server, entity.getUUID());
                MentalPerceptionRuntime.releaseEntity(entity.getUUID());
                entity.discard();
            }
            for (var player : players) server.getPlayerList().remove(player);
            ((ServerLevelData) level.getLevelData()).setGameTime(originalTime);
            var restored = new TagLoader.LoadResult<>(registry.key(), originalTags);
            registry.prepareTagReload(restored).apply();
        }
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);

        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) {
            super(info);
        }

        @Override
        public void run(GameTestHelper helper) {
            verify(helper);
        }

        @Override
        public MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        protected MutableComponent typeDescription() {
            return Component.literal("Mental defense regression");
        }
    }
}
