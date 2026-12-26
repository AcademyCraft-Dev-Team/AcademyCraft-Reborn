package org.academy.internal.server.time.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.entity.SurvivalDefense;
import org.academy.api.server.entity.SurvivalDefenseProfile;
import org.academy.api.server.time.*;
import org.academy.internal.server.time.TemporalEntityTracking;
import org.academy.internal.server.time.TemporalRuntime;
import org.jspecify.annotations.NonNull;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

import java.net.URI;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Real leases/tick dispatch with a foreign artifact attempting unauthorized close calls. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class TemporalAuthorityGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("temporal_authority_function");
    private TemporalAuthorityGameTests() {}

    @SubscribeEvent public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent public static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("time/authority"),
                new TestEnvironmentDefinition.AllOf(List.of()));
        var data = new TestData<>(environment, Identifier.withDefaultNamespace("empty"),
                30, 0, true, Rotation.NONE, false, 1, 1, false, 16);
        event.registerTest(AcademyCraft.academy("time_rate_immunity_authority"), new Instance(data));
    }

    private static void verify(GameTestHelper helper) {
        verifyPlayerImmunity(helper);
        var target = helper.spawn(EntityTypes.HUSK, 1, 3, 1);
        var control = helper.spawn(EntityTypes.HUSK, 3, 3, 1);
        target.setNoAi(true);
        control.setNoAi(true);
        target.setNoGravity(true);
        control.setNoGravity(true);
        var service = TemporalApi.get(target);
        var source = TemporalPauseSource.EXTERNAL_COMPATIBILITY;
        var leases = new ArrayList<AutoCloseable>();
        Runnable cleanup = () -> {
            for (var lease : leases) {
                try { lease.close(); } catch (Exception error) { throw new IllegalStateException(error); }
            }
            target.discard();
            control.discard();
        };
        helper.runAtTickTime(29, cleanup);
        try {
            var legacy = service.acquireImmunity(target, source);
            leases.add(legacy);
            helper.assertTrue(legacy.policy() == TemporalImmunityPolicy.HARD_PAUSE,
                    "Legacy immunity silently changed its policy");
            var scope = TemporalScope.entities(Set.of(target.getUUID(), control.getUUID()));
            var channels = Set.of(TemporalChannel.ENTITY, TemporalChannel.ACADEMY_SCHEDULER);
            for (double scale : new double[]{0, 1e-12, 1.0 / 24.0, .5, 1, 8}) {
                try (var field = service.acquireField(new TemporalField(scope, channels, scale, source))) {
                    double expected = scale == 0 ? 1 : scale;
                    helper.assertTrue(Math.abs(service.effectiveScale(target, TemporalChannel.ENTITY) - expected) < 1e-13,
                            "Legacy hard-pause contract changed at scale=" + scale);
                    try (var all = service.acquireImmunity(target, Set.of(source), TemporalImmunityPolicy.ALL_RATES)) {
                        helper.assertTrue(service.isRateImmune(target, source)
                                        && service.effectiveScale(target, TemporalChannel.ENTITY) == 1
                                        && service.effectiveScale(target, TemporalChannel.ACADEMY_SCHEDULER) == 1,
                                "Rate immunity did not neutralize scale=" + scale);
                        closeFromForeignArtifact(all);
                        closeFromForeignArtifact(field);
                        helper.assertTrue(all.isActive() && field.isActive(), "Foreign close removed a live owned contribution");
                    }
                    helper.assertTrue(!service.isRateImmune(target, source) && legacy.isActive(),
                            "Closing all-rates lease changed the independent hard-pause lease");
                }
            }
            var survival = SurvivalDefense.acquire(target, SurvivalDefenseProfile.absolute(1));
            leases.add(survival);
            closeFromForeignArtifact(survival);
            helper.assertTrue(survival.isActive(), "Foreign close removed a survival-defense lease");
            survival.close();
            helper.assertTrue(!survival.isActive(), "Legitimate survival owner could not release its lease");
            var rates = service.acquireImmunity(target, Set.of(source), TemporalImmunityPolicy.ALL_RATES);
            leases.add(rates);
            var rateField = service.acquireField(new TemporalField(scope, channels, .0001, source));
            leases.add(rateField);
            int targetTicks = target.tickCount;
            int controlTicks = control.tickCount;
            helper.runAfterDelay(4, () -> {
                try {
                    helper.assertTrue(target.tickCount - targetTicks >= 3, "Full-rate immune entity stalled in real dispatch");
                    helper.assertTrue(control.tickCount - controlTicks <= 1, "Non-immune control escaped the slow field");
                    rates.close();
                    helper.assertTrue(!rates.isActive() && !service.isRateImmune(target, source)
                                    && service.isImmune(target, source)
                                    && Math.abs(service.effectiveScale(target, TemporalChannel.ENTITY) - .0001) < 1e-12,
                            "Owned close did not restore positive slowdown while retaining the legacy lease");
                    AcademyCraft.LOGGER.info("TEMPORAL_AUTHORITY_GAME_TEST_PASSED rates=6 foreign_close=preserved real_ticks={}",
                            target.tickCount - targetTicks);
                    cleanup.run();
                    helper.succeed();
                } catch (Throwable error) {
                    cleanup.run();
                    throw error;
                }
            });
        } catch (Throwable error) {
            cleanup.run();
            throw new IllegalStateException("Temporal ownership validation failed", error);
        }
    }

    private static void verifyPlayerImmunity(GameTestHelper helper) {
        var player = new FakePlayer(helper.getLevel(), new GameProfile(UUID.randomUUID(), "time-immunity"));
        var runtime = (TemporalRuntime) TemporalApi.get(player);
        var playerId = player.getUUID();
        var scope = TemporalScope.entities(Set.of(playerId));
        var channels = Set.of(TemporalChannel.ENTITY, TemporalChannel.ACADEMY_SCHEDULER);
        player.setGameMode(GameType.SURVIVAL);
        for (var source : TemporalPauseSource.values()) {
            for (double scale : new double[]{0.0D, 0.5D, 4.0D}) {
                try (var field = runtime.acquireField(new TemporalField(scope, channels, scale, source))) {
                    var unprotectedTicks = new int[1];
                    runtime.dispatchPlayerSimulationTicks(player, () -> unprotectedTicks[0]++);
                    if (scale == 0.0D) {
                        helper.assertValueEqual(unprotectedTicks[0], 0, "Frozen player ran a simulation tick");
                        helper.assertTrue(TemporalEntityTracking.blockMotion(player),
                                "Hard-pause fixture did not establish a movement lock");
                    }
                    var debugId = runtime.addDebugImmunity(List.of(player), Set.of(source));
                    try {
                        helper.assertTrue(runtime.isRateImmune(player, source)
                                        && runtime.effectiveScale(player, TemporalChannel.ENTITY) == 1.0D
                                        && !TemporalEntityTracking.blockMotion(player),
                                "Debug immunity did not clear time control at " + source + " scale=" + scale);
                        helper.assertTrue(runtime.clientStateSnapshot().masks().getOrDefault(playerId, 0)
                                        == (1 << source.ordinal()),
                                "Debug immunity did not publish the requested source");
                    } finally {
                        runtime.removeDebugImmunity(debugId);
                    }

                    for (var mode : List.of(GameType.CREATIVE, GameType.SPECTATOR)) {
                        player.setGameMode(mode);
                        helper.assertTrue(runtime.isImmune(player, source) && runtime.isRateImmune(player, source)
                                        && runtime.effectiveScale(player, TemporalChannel.ENTITY) == 1.0D
                                        && runtime.effectiveScale(player, TemporalChannel.ACADEMY_SCHEDULER) == 1.0D
                                        && !runtime.isPlayerSimulationPaused(player)
                                        && !TemporalEntityTracking.blockMotion(player),
                                mode + " did not ignore " + source + " scale=" + scale);
                        var ticks = new int[1];
                        runtime.dispatchPlayerSimulationTicks(player, () -> ticks[0]++);
                        helper.assertValueEqual(ticks[0], 1, "Automatic immunity must tick at the normal rate");
                    }

                    player.setGameMode(GameType.SURVIVAL);
                    helper.assertTrue(!runtime.isTimeStopImmune(player)
                                    && Math.abs(runtime.effectiveScale(player, TemporalChannel.ENTITY) - scale) < 1e-12,
                            "Leaving an immune mode did not restore " + source + " scale=" + scale);
                }
            }
        }
    }

    static void closeFromForeignArtifact(AutoCloseable lease) throws Exception {
        ForeignCloser.TYPE.getMethod("close", AutoCloseable.class).invoke(null, lease);
    }

    private static final class ForeignCloser extends ClassLoader {
        private static final Class<?> TYPE = new ForeignCloser().define();
        private ForeignCloser() { super(TemporalAuthorityGameTests.class.getClassLoader()); }
        private Class<?> define() {
            try {
                var writer = new ClassWriter(0);
                var name = "org/academy/fixture/UntrustedLeaseCloser";
                writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
                var method = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                        "close", "(Ljava/lang/AutoCloseable;)V", null, new String[]{"java/lang/Exception"});
                method.visitCode();
                method.visitVarInsn(Opcodes.ALOAD, 0);
                method.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/lang/AutoCloseable", "close", "()V", true);
                method.visitInsn(Opcodes.RETURN);
                method.visitMaxs(1, 1);
                method.visitEnd();
                writer.visitEnd();
                var bytes = writer.toByteArray();
                var domain = new ProtectionDomain(new CodeSource(URI.create("file:/untrusted-temporal-fixture.jar").toURL(),
                        (Certificate[]) null), null);
                return defineClass(name.replace('/', '.'), bytes, 0, bytes.length, domain);
            } catch (Exception error) { throw new IllegalStateException(error); }
        }
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);
        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) { super(info); }
        @Override public void run(@NonNull GameTestHelper helper) { verify(helper); }
        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("Source-scoped time-rate immunity and owned lease close"); }
    }
}
