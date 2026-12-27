package org.academy.addon.common.mentalout.gametest;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.storage.ServerLevelData;
import net.neoforged.neoforge.gametest.GameTestHolder;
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
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

import static org.academy.AcademyServices.ABILITIES;
import static org.academy.AcademyServices.ABILITY_TESTS;

@GameTestHolder("academy")
public final class MentalDefenseGameTests {
    private static final ResourceLocation TYPE = AcademyCraft.academy("mental_defense_function");
    private static final ResourceLocation SOURCE = AcademyCraft.academy("test_mental_defense");
    private static boolean feedbackRegistered;

    @GameTestGenerator
    public static Collection<TestFunction> tests() {
        return GameTestData.suite(MentalDefenseGameTests::registerTests);
    }

    private static void registerTests(GameTestData.Suite event) {
        var environment = event.registerEnvironment(TYPE);
        event.registerTest(AcademyCraft.academy("mental_defense"), new Instance(GameTestData.of(
                environment, ResourceLocation.withDefaultNamespace("empty"), 40, 0, true,
                Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static ServerPlayer player(GameTestHelper helper, List<Component> feedback) {
        var profile = new GameProfile(UUID.randomUUID(), "mental-test");
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(), profile, cookie.clientInformation()) {
            @Override
            public void displayClientMessage(Component message, boolean actionBar) {
                feedback.add(message);
            }
        };
        var connection = new Connection(PacketFlow.SERVERBOUND);
        GameTestData.connect(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.spawnInvulnerableTime = 0;
        return player;
    }

    private static ControlHandle freeze(ServerPlayer controller, LivingEntity subject) {
        return MentalControlApi.apply(ControlRequest.permanent(
                controller, subject, SOURCE, 100, new ControlDirective.FreezeAi()));
    }

    private static void verify(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        var originalTime = level.getGameTime();
        var registry = BuiltInRegistries.ENTITY_TYPE;
        var originalTags = new HashMap<TagKey<EntityType<?>>, List<Holder<EntityType<?>>>>();
        registry.getTags().forEach(tag -> originalTags.put(tag.getFirst(), tag.getSecond().stream().toList()));
        var testTags = new HashMap<>(originalTags);
        testTags.put(MentalControlTags.IMMUNE, List.of(
                BuiltInRegistries.ENTITY_TYPE.wrapAsHolder(EntityType.COW), BuiltInRegistries.ENTITY_TYPE.wrapAsHolder(EntityType.PIG),
                BuiltInRegistries.ENTITY_TYPE.wrapAsHolder(EntityType.CHICKEN)));
        testTags.put(MentalControlTags.RESISTANCE, List.of(
                BuiltInRegistries.ENTITY_TYPE.wrapAsHolder(EntityType.SHEEP), BuiltInRegistries.ENTITY_TYPE.wrapAsHolder(EntityType.PLAYER)));
        var feedback = new ArrayList<Component>();
        var players = new ArrayList<ServerPlayer>();
        var entities = new ArrayList<LivingEntity>();
        try {
            registry.bindTags(testTags);
            var controller = player(helper, feedback);
            players.add(controller);
            var playerSubject = player(helper, new ArrayList<>());
            players.add(playerSubject);
            var system = ABILITIES.system(controller);
            ABILITY_TESTS.initialize(helper, controller, AddonAbilityCategories.MENTALOUT.get(), 5, 10000);
            system.addPlayerSkill(controller, AddonSkills.MENTAL_INTERVENTION.get().getKeyString());

            var cow = helper.spawn(EntityType.COW, new BlockPos(2, 2, 2));
            var pig = helper.spawn(EntityType.PIG, new BlockPos(3, 2, 2));
            var chicken = helper.spawn(EntityType.CHICKEN, new BlockPos(4, 2, 2));
            var sheep = helper.spawn(EntityType.SHEEP, new BlockPos(5, 2, 2));
            var rosterOnly = helper.spawn(EntityType.SHEEP, new BlockPos(6, 2, 2));
            var plain = helper.spawn(EntityType.RABBIT, new BlockPos(7, 2, 2));
            entities.addAll(List.of(cow, pig, chicken, sheep, rosterOnly, plain));
            if (!feedbackRegistered) {
                MentalControlFeedbackApi.registerImmuneFeedback(ResourceLocation.withDefaultNamespace("cow"),
                        (unused, subject) -> subject.getCustomName() == null ? null
                                : Component.literal("immune:" + subject.getCustomName().getString()));
                MentalControlFeedbackApi.registerImmuneFeedback(ResourceLocation.withDefaultNamespace("pig"),
                        (unused, unused2) -> {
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
                MentalControlFeedbackApi.registerImmuneFeedback(ResourceLocation.withDefaultNamespace("cow"), (unused, unused2) -> fallback);
                throw new AssertionError("Duplicate registration must fail");
            } catch (IllegalArgumentException expected) {
            }

            for (var subject : List.of(sheep, rosterOnly)) {
                helper.assertTrue(MentaloutControlContext.addTarget(controller, subject)
                        == MentaloutControlContext.ToggleResult.ADDED, "Tagged target must allow intervention");
            }
            var mobHandle = freeze(controller, sheep);
            var playerHandle = freeze(controller, playerSubject);
            var plainHandle = freeze(controller, plain);
            var perception = MentalPerceptionRuntime.apply(controller, sheep, plain, SOURCE, 100, Long.MAX_VALUE);
            var start = level.getGameTime();

            for (var elapsed = 0; elapsed <= 501; elapsed++) {
                ((ServerLevelData) level.getLevelData()).setGameTime(start + elapsed);
                MentalControlRuntime.tick(server);
                MentalPerceptionRuntime.tick(server);
                MentalResistanceManager.tick(server);
                if (elapsed == 200) {
                    mobHandle.close();
                    mobHandle = freeze(controller, sheep);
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
                    try {
                        freeze(controller, sheep);
                        throw new AssertionError("Active resistance must reject a new lease");
                    } catch (ControlApplyException expected) {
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
            registry.bindTags(originalTags);
        }
    }

    private static final class Instance extends GameTestData.Instance {
        private Instance(GameTestData info) {
            super(info);
        }

        @Override
        public void run(GameTestHelper helper) {
            verify(helper);
        }

    }
}
