package org.academy.internal.server.ability.gametest;

import com.mojang.serialization.MapCodec;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.accelerator.skills.lv5.BloodflowReverse;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.academy.internal.common.core.particles.ParticleTypes;
import org.academy.api.common.gametest.GameTestData;

import java.util.List;
import java.util.Objects;

import static org.academy.internal.server.ability.gametest.HostileTargetGameTests.check;
import static org.academy.internal.server.ability.gametest.HostileTargetGameTests.player;

@EventBusSubscriber
public final class BloodflowReverseGameTests {
    private BloodflowReverseGameTests() {
    }

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, AcademyCraft.academy("bloodflow_reverse_test"), () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        var id = AcademyCraft.academy("bloodflow_reverse");
        var environment = event.registerEnvironment(id, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(id, new Instance(GameTestData.of(environment, Identifier.withDefaultNamespace("empty"),
                80, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static void hit(GameTestHelper helper, ServerPlayer actor, LivingEntity target, boolean lethal) {
        var channel = (EmbeddedChannel) actor.connection.getConnection().channel();
        var before = target.getHealth();
        var start = channel.outboundMessages().size();
        BloodflowReverse.Server.applyHit(actor, target, 2);
        channel.flushOutbound();
        var packets = channel.outboundMessages().stream().skip(start)
                .filter(ClientboundLevelParticlesPacket.class::isInstance)
                .map(ClientboundLevelParticlesPacket.class::cast).toList();
        var label = lethal ? "lethal" : "non-lethal";
        check(helper, target.getHealth() < before && target.isDeadOrDying() == lethal, label + " health");
        check(helper, target.hasEffect(MobEffects.SLOWNESS) && target.hasEffect(MobEffects.WEAKNESS)
                && target.hasEffect(MobEffects.MINING_FATIGUE), label + " effects");
        check(helper, packets.stream().anyMatch(p -> p.particle() == ParticleTypes.BLOOD_SPLASH.get()
                && p.count() == 12), label + " splash");
        check(helper, packets.stream().anyMatch(p -> p.particle() == ParticleTypes.BLOOD_SPRAY_GROUND.get()
                && p.count() == 0 && p.yDist() == 1 && p.yMaxSpeed() == 1), label + " ground spray");
        check(helper, packets.stream().anyMatch(p -> p.particle() == ParticleTypes.BLOOD_SPRAY_WALL.get()
                && p.count() == 0 && p.zDist() == -1 && p.zMaxSpeed() == 1), label + " wall spray");
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);

        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) {
            super(info);
        }

        @Override
        public void run(GameTestHelper helper) {
            var actor = player(helper, 5);
            try {
                for (int x = 3; x <= 7; x++) {
                    for (int z = 6; z <= 10; z++) helper.setBlock(x, 2, z, Blocks.STONE);
                    for (int y = 3; y <= 6; y++) helper.setBlock(x, y, 10, Blocks.STONE);
                }
                var cow = helper.spawn(EntityTypes.COW, 5, 3, 8);
                Objects.requireNonNull(cow.getAttribute(Attributes.MAX_HEALTH)).setBaseValue(500);
                cow.setHealth(500);
                hit(helper, actor, cow, false);
                cow.discard();
                var exact = helper.spawn(EntityTypes.COW, 5, 3, 8);
                var fullHealth = 200.0f / 0.95f;
                Objects.requireNonNull(exact.getAttribute(Attributes.MAX_HEALTH)).setBaseValue(fullHealth);
                exact.setHealth(fullHealth);
                check(helper, BloodflowReverse.Server.calculateDamage(exact.getMaxHealth()) == exact.getHealth(),
                        "Exact full-health damage fixture");
                actor.snapTo(exact.getX(), exact.getY(), exact.getZ() - 7, 0, 8);
                check(helper, BloodflowReverse.findCastTarget(actor, 1, 1) == null, "Base range");
                check(helper, BloodflowReverse.findCastTarget(actor, 2, 1) == exact, "Extended range");
                check(helper, BloodflowReverse.findCastTarget(actor, 2, 0.5f) == null, "Tuned range");
                hit(helper, actor, exact, true);
                exact.discard();
                hit(helper, actor, helper.spawn(EntityTypes.ZOMBIE, 5, 3, 8), true);
                var system = AbilitySystemServer.getSystem(actor);
                var id = actor.getUUID();
                system.setPlayerAbilityCategory(id, AbilityCategories.ACCELERATOR.get());
                system.setPlayerMaxCP(id, 4000);
                system.setPlayerAvailableCP(id, 4000);
                check(helper, system.getPlayerDamageMultiplier(id) == 3f, "Two points of ability power");
                var powered = helper.spawn(EntityTypes.COW, 5, 3, 8);
                Objects.requireNonNull(powered.getAttribute(Attributes.MAX_HEALTH)).setBaseValue(1000);
                powered.setHealth(1000);
                BloodflowReverse.Server.applyHit(actor, powered, 2);
                check(helper, Math.abs(powered.getHealth() - 350f) < 0.001f,
                        "Expected 600 fixed plus 50 maximum-health damage, remaining=" + powered.getHealth());
                helper.succeed();
            } finally {
                helper.getLevel().getServer().getPlayerList().remove(actor);
            }
        }

        @Override
        public MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        protected MutableComponent typeDescription() {
            return Component.literal("Bloodflow Reverse damage and particle delivery");
        }
    }
}
