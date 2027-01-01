package org.academy.internal.common.world.entity.misaka.gametest;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.gametest.GameTestData;
import org.academy.api.server.ability.AbilityCastRequest;
import org.academy.api.server.ability.AbilityCastResult;
import org.academy.api.server.ability.EntityAbilityCastEvent;
import org.academy.api.server.ability.EntityAbilityService;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.world.entity.EntityTypes;
import org.academy.internal.common.world.entity.misaka.MisakaPersonality;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.entity.misaka.MisakaSisterRosterSync;
import org.academy.internal.common.world.entity.misaka.WanderStyle;
import org.academy.internal.server.ability.EntityAbilityRuntime;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

@EventBusSubscriber
public final class MisakaAbilityGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("misaka_ability_function");

    @SubscribeEvent
    private static void type(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> AbilityTest.CODEC);
    }

    @SubscribeEvent
    private static void tests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("misaka/abilities"),
                new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("misaka_abilities"), new AbilityTest(new TestData<>(
                environment, Level.OVERWORLD, Identifier.withDefaultNamespace("empty"), 160, 0, true, Rotation.NONE, false, 1, 1, false, 32)));
    }

    public static void verifyApi(ServerLevel level, Vec3 position) {
        var actor = golem(level, position);
        var target = golem(level, position.add(3, 0, 0));
        actor.setTarget(target);
        try {
            EntityAbilityService.assign(actor, EntityAbilityRuntime.sisterProfile());
            var arc = Skills.ARC_GENERATE.get().getKey();
            Consumer<EntityAbilityCastEvent> cancel = event -> {
                if (event.actor() == actor) event.setCanceled(true);
            };
            NeoForge.EVENT_BUS.addListener(cancel);
            try {
                require(EntityAbilityService.tryCast(actor, AbilityCastRequest.autonomous(arc, target)) == AbilityCastResult.CANCELED, "Cast hook cancels");
                require(EntityAbilityService.snapshot(actor).availableCp() == 100, "Canceled casts cost no CP");
            } finally {
                NeoForge.EVENT_BUS.unregister(cancel);
            }
            float health = target.getHealth();
            require(EntityAbilityService.tryCast(actor, AbilityCastRequest.autonomous(arc, target)) == AbilityCastResult.ACCEPTED, "Other living entity casts arc");
            require(target.getHealth() < health, "Arc deals damage");
            require(EntityAbilityService.inspect(actor).orElseThrow().cp().current() < 100, "Cast reserves CP");
            require(EntityAbilityService.tryCast(actor, AbilityCastRequest.autonomous(arc, target)) == AbilityCastResult.COOLDOWN, "Cooldown rejects a duplicate");
            EntityAbilityService.setEnabled(actor, arc, false);
            require(EntityAbilityService.tryCast(actor, AbilityCastRequest.autonomous(arc, target)) == AbilityCastResult.DISABLED, "Disabled skill cannot cast");

            EntityAbilityService.assign(actor, EntityAbilityRuntime.sisterProfile());
            target.damageCooldownTime = 0;
            health = target.getHealth();
            require(EntityAbilityService.tryCast(actor, AbilityCastRequest.autonomous(Skills.THUNDER_LANCE.get().getKey(), target)) == AbilityCastResult.ACCEPTED, "Lance casts");
            require(target.getHealth() < health, "Lance damages");

            EntityAbilityService.assign(actor, EntityAbilityRuntime.sisterProfile());
            var contact = Skills.ELECTRICAL_CONTACT.get().getKey();
            require(EntityAbilityService.tryCast(actor, AbilityCastRequest.autonomous(contact, null)) == AbilityCastResult.ACCEPTED, "Contact starts");
            require(EntityAbilityService.inspect(actor).orElseThrow().cp().current() == 90, "Contact occupies ten CP");
            target.snapTo(position.x + 1, position.y, position.z, 0, 0);
            target.damageCooldownTime = 0;
            health = target.getHealth();
            for (int i = 0; i < 20; i++) EntityAbilityService.tick(actor);
            require(target.getHealth() < health, "Contact pulses: before=" + health + ", after=" + target.getHealth()
                    + ", running=" + EntityAbilityService.isRunning(actor, contact)
                    + ", allowed=" + EntityAbilityService.mayTarget(actor, target) + ", distance=" + actor.distanceTo(target));
            EntityAbilityService.stop(actor, contact);
            require(EntityAbilityService.inspect(actor).orElseThrow().cp().current() == 100, "Stop releases maintenance");

            EntityAbilityService.assign(actor, EntityAbilityRuntime.sisterProfile());
            target.snapTo(position.x + 3, position.y, position.z, 0, 0);
            target.damageCooldownTime = 0;
            health = target.getHealth();
            var nova = Skills.LIGHTNING_NOVA.get().getKey();
            require(EntityAbilityService.tryCast(actor, AbilityCastRequest.autonomous(nova, null)) == AbilityCastResult.ACCEPTED, "Nova starts");
            require(EntityAbilityService.tryCast(actor, AbilityCastRequest.autonomous(nova, null)) == AbilityCastResult.BUSY, "One nova per caster");
            for (int i = 0; i < 201; i++) EntityAbilityService.tick(actor);
            require(target.getHealth() < health, "Nova wave hits");
            require(!EntityAbilityService.isRunning(actor, nova), "Nova ends cleanly");
            require(EntityAbilityService.inspect(actor).orElseThrow().cp().current() == 100, "Timed CP recovers");

            var sister = sister(level, position.add(6, 0, 0), MisakaPersonality.TIMID);
            try {
                require(!EntityAbilityService.mayTarget(sister, sister), "Self protection");
                var other = sister(level, position.add(7, 0, 0), MisakaPersonality.COLD);
                try {
                    require(!EntityAbilityService.mayTarget(sister, other), "Sisters are protected");
                } finally {
                    parkUntilWorldUnload(other);
                }
                var record = sister.rosterRecord().orElseThrow();
                sister.damageCooldownTime = 0;
                require(sister.hurtServer(level, sister.damageSources().generic(), 100.0f), "Fixture receives real damage");
                require(sister.getHealth() == 1.0f && sister.isIncapacitated(), "Legal damage enters downed state");
                require(EntityAbilityService.tryCast(sister, AbilityCastRequest.autonomous(arc, target)) == AbilityCastResult.INACTIVE, "Downed actors cannot cast");
                sister.heal(sister.getMaxHealth());
                require(sister.getHealth() > 1.0f && !sister.isIncapacitated(), "Legal healing recovers fixture");
                record.awakened = false;
                MisakaSisterRosterSync.syncFromRecord(sister, record);
                require(EntityAbilityService.tryCast(sister, AbilityCastRequest.autonomous(arc, target)) == AbilityCastResult.INACTIVE, "Unawakened actors cannot cast");
            } finally {
                parkUntilWorldUnload(sister);
            }
        } finally {
            actor.discard();
            target.discard();
        }
    }

    public static List<Scenario> spawnRetaliation(ServerLevel level, Vec3 origin) {
        var scenarios = new ArrayList<Scenario>();
        var base = BlockPos.containing(origin);
        for (int x = -12; x <= 36; x++)
            for (int z = -12; z <= 12; z++) {
                level.setBlockAndUpdate(base.offset(x, -1, z), Blocks.STONE.defaultBlockState());
            }
        for (var personality : MisakaPersonality.values()) {
            var position = origin.add((personality.ordinal() % 2) * 9 - 6, 0, Math.floorDiv(personality.ordinal(), 2) * 10 - 5);
            var center = new ChunkPos((int) Math.floor(position.x) >> 4, (int) Math.floor(position.z) >> 4);
            var forced = new ArrayList<ChunkPos>();
            for (int x = -1; x <= 1; x++)
                for (int z = -1; z <= 1; z++) {
                    var chunk = new ChunkPos(center.x() + x, center.z() + z);
                    if (GameTestData.forceTickingChunk(level, chunk)) {
                        forced.add(chunk);
                    }
                }
            var sister = sister(level, position, personality);
            var target = golem(level, position.add(3, 0, 0));
            target.setTarget(sister);
            scenarios.add(new Scenario(sister, target, target.getHealth(), forced));
        }
        return scenarios;
    }

    public static void finishRetaliation(List<Scenario> scenarios) {
        try {
            for (var scenario : scenarios)
                AcademyCraft.LOGGER.info("Retaliation probe {} ticks={} active={} cp={} health={} sister={} target={} aggro={}",
                        scenario.sister().getPersonality(), scenario.sister().tickCount, EntityAbilityService.canAct(scenario.sister()),
                        EntityAbilityService.snapshot(scenario.sister()), scenario.aggressor().getHealth(), scenario.sister().position(),
                        scenario.aggressor().position(), scenario.aggressor().getTarget() == scenario.sister());
            for (var scenario : scenarios) {
                require(scenario.aggressor().getHealth() < scenario.health(), scenario.sister().getPersonality() + " retaliates when targeted");
                require(EntityAbilityService.inspect(scenario.sister()).orElseThrow().cp().current() < 90,
                        scenario.sister().getPersonality() + " uses an active skill, not just contact");
            }
        } finally {
            for (var scenario : scenarios) {
                var level = (ServerLevel) scenario.sister().level();
                parkUntilWorldUnload(scenario.sister());
                scenario.aggressor().discard();
                for (var chunk : scenario.forcedChunks()) level.setChunkForced(chunk.x(), chunk.z(), false);
            }
        }
    }

    public static MisakaSisterEntity sister(ServerLevel level, Vec3 position, MisakaPersonality personality) {
        var sister = Objects.requireNonNull(EntityTypes.MISAKA_SISTER.get().create(level, EntitySpawnReason.COMMAND));
        sister.snapTo(position.x, position.y, position.z, 0, 0);
        level.addFreshEntity(sister);
        var record = sister.rosterRecord().orElseThrow();
        record.awakened = true;
        record.personality = personality;
        record.wanderStyle = WanderStyle.FREE_MOVE;
        sister.getFoodData().setFoodLevel(20);
        MisakaSisterRosterSync.syncFromRecord(sister, record);
        return sister;
    }

    private static IronGolem golem(ServerLevel level, Vec3 position) {
        var golem = Objects.requireNonNull(net.minecraft.world.entity.EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.COMMAND));
        golem.snapTo(position.x, position.y, position.z, 0, 0);
        golem.setNoAi(true);
        level.addFreshEntity(golem);
        return golem;
    }

    public static void parkUntilWorldUnload(MisakaSisterEntity sister) {
        EntityAbilityService.stopAll(sister);
        sister.setNoAi(true);
        sister.setTarget(null);
        sister.getNavigation().stop();
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    public record Scenario(MisakaSisterEntity sister, Mob aggressor, float health, List<ChunkPos> forcedChunks) {
    }

    private static final class AbilityTest extends GameTestInstance {
        private static final MapCodec<AbilityTest> CODEC = TestData.CODEC.xmap(AbilityTest::new, AbilityTest::info);

        private AbilityTest(TestData<Holder<TestEnvironmentDefinition<?>>> data) {
            super(data);
        }

        public void run(GameTestHelper helper) {
            var origin = helper.absoluteVec(new Vec3(2, 2, 2));
            verifyApi(helper.getLevel(), origin);
            var scenarios = spawnRetaliation(helper.getLevel(), origin);
            helper.runAfterDelay(70, () -> {
                finishRetaliation(scenarios);
                helper.succeed();
            });
        }

        public MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        protected MutableComponent typeDescription() {
            return Component.literal("Living actor abilities and sister retaliation");
        }
    }
}
