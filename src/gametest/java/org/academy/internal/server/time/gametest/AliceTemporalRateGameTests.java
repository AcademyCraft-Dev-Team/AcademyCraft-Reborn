package org.academy.internal.server.time.gametest;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.MapCodec;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.time.*;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.jspecify.annotations.NonNull;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Test-only installation of actual Alice sessions; no third-party class or JAR is changed. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class AliceTemporalRateGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("alice_temporal_rate_function");
    private AliceTemporalRateGameTests() {}

    @SubscribeEvent public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent public static void registerTests(RegisterGameTestsEvent event) {
        if (!ModList.get().isLoaded("academy_alice")) return;
        var environment = event.registerEnvironment(AcademyCraft.academy("time/alice_authority"),
                new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("time_alice_rate_immunity_authority"), new Instance(new TestData<>(environment,
                Identifier.withDefaultNamespace("empty"), 40, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static void verify(GameTestHelper helper) {
        var level = helper.getLevel();
        var profile = new GameProfile(UUID.randomUUID(), "time-authority");
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND) {
            @Override public boolean isMemoryConnection() { return true; }
        };
        var channel = new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.connection.markClientLoaded();
        // The GameTest server may default to creative, which Alice deliberately excludes.
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(helper.absoluteVec(new Vec3(2, 3, 2)));
        player.setNoGravity(true);
        var control = helper.spawn(EntityTypes.COW, 3, 3, 2);
        control.setNoAi(true);
        control.setNoGravity(true);
        try {
            var system = AbilitySystemServer.getSystem(player);
            system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.ACCELERATOR.get());
            system.setPlayerLevel(player.getUUID(), 5);
            system.addPlayerSkill(player, Skills.VECTOR_REFLECTION.get().getKeyString());
            var data = system.getPlayerData(player.getUUID());
            data.setAcademyMaxCp(10000);
            data.getCpData().setMaxCP(10000);
            data.getCpData().setAvailableCP(10000);
            Skills.VECTOR_REFLECTION.get().toggle(player);
            VectorReflection.Server.maintainProtection(player);
            helper.assertTrue(VectorReflection.Server.isActive(player), "Real reflection did not activate");
            var service = TemporalApi.get(player);
            var lease = reflectionLease(player);
            if (lease == null || !lease.isActive() || lease.policy() != TemporalImmunityPolicy.ALL_RATES) {
                throw helper.assertionException(Component.literal("Reflection did not acquire its own all-rates lease"));
            }
            TemporalAuthorityGameTests.closeFromForeignArtifact(lease);
            helper.assertTrue(lease.isActive(), "Foreign code closed the actual reflection lease");
            try (var domain = new AliceDomain(player)) {
                int[] accelerations = {1, 2, 19, 20, 1_000_000, 1_000_000_000};
                for (int index = 0; index < accelerations.length; index++) {
                    domain.setAcceleration(accelerations[index], index >= 4 ? Integer.MAX_VALUE : 20);
                    double expected = index == 3 ? 0 : 1.0 / accelerations[index];
                    helper.assertTrue(Math.abs(domain.scale(control) - expected) <= 1e-15,
                            "Actual Alice fixture did not affect ordinary control at acceleration=" + accelerations[index]);
                    domain.refreshProbe(player);
                    helper.assertTrue(VectorReflection.Server.isActive(player) && reflectionLease(player) == lease
                                    && lease.isActive(), "Alice hard-stop probe modified the protected reflection lifecycle");
                    for (var temporalChannel : List.of(TemporalChannel.ENTITY, TemporalChannel.ACADEMY_SCHEDULER)) {
                        helper.assertTrue(service.effectiveScale(player, temporalChannel) == 1,
                                "Actual Alice RETURN contribution affected protected player: acceleration=" + accelerations[index]);
                        helper.assertTrue(Math.abs(service.effectiveScale(control, temporalChannel) - expected) <= 1e-15,
                                "Coremod removed the actual Alice contribution from an ordinary entity");
                    }
                    if (expected > 0) helper.assertTrue(Math.abs(domain.scale(player) - expected) <= 1e-15,
                            "Protected test subject was excluded by Alice before reaching the shared gate");
                }
            }
            helper.assertTrue(service.effectiveScale(control, TemporalChannel.ENTITY) == 1,
                    "Actual Alice test domain was not cleaned up");
            AcademyCraft.LOGGER.info("ALICE_TEMPORAL_AUTHORITY_GAME_TEST_PASSED actual_sessions=6 max_acceleration=1000000000 reflection_lease=preserved ordinary_effects=preserved");
            helper.succeed();
        } catch (Exception error) {
            AcademyCraft.LOGGER.error("Actual Alice time-rate immunity validation failed", error);
            if (error instanceof RuntimeException failure) throw failure;
            throw new IllegalStateException("Actual Alice time-rate immunity validation failed: " + error, error);
        } finally {
            if (Skills.VECTOR_REFLECTION.get().isEnabled(player)) Skills.VECTOR_REFLECTION.get().toggle(player);
            control.discard();
            level.getServer().getPlayerList().remove(player);
            channel.finishAndReleaseAll();
        }
    }

    private static TemporalImmunityLease reflectionLease(ServerPlayer player) throws ReflectiveOperationException {
        var runtime = player.level().getServer().getAcademyCraftServer().getVectorReflectionRuntime();
        var anchors = (Map<?, ?>) field(runtime.getClass(), "anchors").get(runtime);
        var anchor = anchors.get(player.getUUID());
        return anchor == null ? null : (TemporalImmunityLease) field(anchor.getClass(), "temporalImmunity").get(anchor);
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        var field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    /** Keeps the raw contribution active for one synchronous test; restores all replaced state. */
    private static final class AliceDomain implements AutoCloseable {
        private final Class<?> time = Class.forName("cn.academy.alice.ability.eternal.EternalTime");
        private final Map<Object, Object> servers;
        private final Object server, previous, session;
        private final JsonObject timeRules;
        private final JsonElement previousMaximum;
        private final Field acceleration;

        @SuppressWarnings({"unchecked", "rawtypes"})
        private AliceDomain(ServerPlayer owner) throws ReflectiveOperationException {
            server = owner.level().getServer();
            servers = (Map<Object, Object>) field(time, "SERVERS").get(null);
            var dataType = Class.forName(time.getName() + "$ServerData");
            var dataConstructor = dataType.getDeclaredConstructor();
            dataConstructor.setAccessible(true);
            var data = dataConstructor.newInstance();
            var skillType = Class.forName("cn.academy.alice.ability.eternal.EternalSkillId");
            Object overture = Enum.valueOf((Class) skillType, "OVERTURE");
            var sessionType = Class.forName(time.getName() + "$Session");
            var constructor = sessionType.getDeclaredConstructor(ServerPlayer.class, skillType);
            constructor.setAccessible(true);
            session = constructor.newInstance(owner, overture);
            ((Map<UUID, Object>) field(dataType, "sessions").get(data)).put(owner.getUUID(), session);
            acceleration = field(sessionType, "acceleration");
            var config = Class.forName("cn.academy.alice.ability.eternal.EternalConfig");
            timeRules = ((JsonObject) config.getMethod("rules").invoke(null)).getAsJsonObject("time");
            previousMaximum = timeRules.get("overture_max");
            previous = servers.put(server, data);
        }

        private void setAcceleration(int value, int maximum) throws IllegalAccessException {
            timeRules.addProperty("overture_max", maximum);
            acceleration.setInt(session, value);
        }

        private double scale(Entity entity) throws ReflectiveOperationException {
            return (double) time.getMethod("entityScale", Entity.class, TemporalChannel.class)
                    .invoke(null, entity, TemporalChannel.ENTITY);
        }

        private void refreshProbe(ServerPlayer player) throws ReflectiveOperationException {
            Class.forName("cn.academy.alice.compat.EternalVectorTimeCompatibility")
                    .getMethod("refresh", ServerPlayer.class).invoke(null, player);
        }

        @Override public void close() {
            if (previous == null) servers.remove(server); else servers.put(server, previous);
            if (previousMaximum == null) timeRules.remove("overture_max");
            else timeRules.add("overture_max", previousMaximum);
        }
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);
        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) { super(info); }
        @Override public void run(@NonNull GameTestHelper helper) { verify(helper); }
        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("Actual Alice time contributions and reflection authority"); }
    }
}
