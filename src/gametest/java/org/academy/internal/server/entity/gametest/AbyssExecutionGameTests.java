package org.academy.internal.server.entity.gametest;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.entity.*;
import org.academy.api.server.ability.AbilityCpAccount;
import org.academy.api.server.damage.HealthLossGuards;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.academy.internal.common.entitycontrol.TrueHealthOffsetRuntime;
import org.academy.internal.common.world.damagesource.CTAEntityActuallyHurt;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.mixin.common.LivingHealthDataAccessor;
import java.util.List;
import java.util.function.Consumer;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class AbyssExecutionGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("abyss_execution_function");
    private AbyssExecutionGameTests() {}
    @SubscribeEvent public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> ExecutionTest.CODEC);
    }
    @SubscribeEvent public static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("abyss_execution"),
                new TestEnvironmentDefinition.AllOf(List.of()));
        var data = new TestData<>(environment, Identifier.withDefaultNamespace("empty"),
                180, 0, true, Rotation.NONE, false, 1, 1, false, 16);
        event.registerTest(AcademyCraft.academy("abyss_execution"), new ExecutionTest(data));
    }
    private static void verify(GameTestHelper helper) {
        var level = helper.getLevel();
        var actor = helper.spawn(EntityTypes.COW, 2, 3, 2);
        actor.setNoAi(true);
        actor.setNoGravity(true);
        verifyHealth(helper, actor);
        var target = new StubbornCow(level);
        target.setNoAi(true);
        target.setNoGravity(true);
        target.setPos(helper.absoluteVec(new net.minecraft.world.phys.Vec3(4, 3, 2)));
        level.addFreshEntity(target);
        target.stubborn = true;
        int id = target.getId();
        var uuid = target.getUUID();
        var source = SkillDamageSource.of(actor, Skills.CROSSING_THE_ABYSS.get(), DamageTypes.CTA);
        verifyProviderReinsertion(helper, actor, source);
        var handle = EntityExecutionService.authorize(actor, target, source, TYPE, 5);
        helper.assertTrue(handle != null && EntityExecutionService.isPreparing(target), "Preparation not authorized");
        helper.assertTrue(EntityExecutionService.authorize(actor, target, source, TYPE, 5) == null, "Duplicate execution admitted");
        helper.assertTrue(target.isAlive() && level.getEntity(uuid) == target, "Preparation removed target early");
        var canceled = helper.spawn(EntityTypes.COW, 6, 3, 2);
        canceled.setNoAi(true);
        var cancelledHandle = EntityExecutionService.authorize(actor, canceled, source, TYPE, 5);
        helper.assertTrue(cancelledHandle != null, "Cancel case rejected");
        cancelledHandle.cancel();
        var totem = new CountingCow(level);
        totem.setPos(helper.absoluteVec(new net.minecraft.world.phys.Vec3(8, 3, 2)));
        level.addFreshEntity(totem);
        totem.setNoAi(true);
        totem.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.TOTEM_OF_UNDYING));
        int[] deathEvents = {0};
        Consumer<LivingDeathEvent> cancelDeath = event -> {
            if (event.getEntity() != totem) return;
            deathEvents[0]++;
            event.setCanceled(true);
            if (deathEvents[0] == 1) totem.die(event.getSource());
        };
        NeoForge.EVENT_BUS.addListener(cancelDeath);
        var totemHandle = EntityExecutionService.authorize(actor, totem, source, TYPE, 5);
        helper.assertTrue(totemHandle != null, "Totem case rejected");
        helper.runAfterDelay(30, () -> {
            NeoForge.EVENT_BUS.unregister(cancelDeath);
            helper.assertTrue(handle.receipt().deathSettled(), "Stubborn death not settled: " + handle.receipt());
            helper.assertTrue(!handle.receipt().worldReferencesRemain(), "Stubborn references remain: " + handle.receipt());
            helper.assertTrue(handle.state() == EntityExecutionState.VERIFIED, "Execution not verified: " + handle.receipt());
            if (net.neoforged.fml.ModList.get().isLoaded("academy_inverse_reasoning")) {
                helper.assertTrue(handle.receipt().providerReports().stream().anyMatch(report ->
                                report.contains("Java instance guards") && report.contains("bound=true")
                                        && report.contains("failed=false")),
                        "Loaded Agent did not verify real instance dispatch: " + handle.receipt());
            }
            helper.assertTrue(target.deathCalls == 1 && target.lootCalls == 1, "Death/loot repeated or skipped");
            helper.assertTrue(target.getHealth() == 0 && !target.isAlive(), "Terminal health resurrected");
            helper.assertTrue(level.getEntity(id) == null && level.getEntity(uuid) == null,
                    "World lookup retained the pre-die ID after target identity changed");
            helper.assertTrue(handle.receipt().residualIndexes().isEmpty(), "Index verification missed stale identity");
            helper.assertTrue(totemHandle.receipt().deathSettled() && level.getEntity(totem.getUUID()) == null,
                    "Totem or canceled death prevented authorized execution");
            helper.assertTrue(deathEvents[0] == 1 && totem.lootCalls == 1,
                    "Synchronous death reentry duplicated events or loot");
            totem.die(source);
            helper.assertTrue(deathEvents[0] == 1 && totem.lootCalls == 1,
                    "A terminal instance repeated its death settlement");
            helper.assertTrue(canceled.isAlive() && !EntityExecutionService.isTerminal(canceled), "Cancellation killed target");
            var replacement = new Cow(EntityTypes.COW, level);
            replacement.setUUID(uuid);
            replacement.setPos(target.position());
            helper.assertTrue(!level.addFreshEntity(replacement) && level.getEntity(uuid) == null,
                    "Committed UUID was admitted again");
            var neighbor = new Cow(EntityTypes.COW, level);
            neighbor.setPos(target.position());
            helper.assertTrue(level.addFreshEntity(neighbor), "Unrelated same-type neighbor was suppressed");
            verifyPlayerRespawn(helper, actor, source);
            helper.runAfterDelay(20, () -> {
                helper.assertTrue(target.deathCalls == 1 && target.lootCalls == 1, "Cleanup repeated death settlement");
                neighbor.discard();
                canceled.discard();
                actor.discard();
                helper.succeed();
            });
        });
    }
    private static void verifyProviderReinsertion(GameTestHelper helper, Cow actor, DamageSource source) {
        var level = helper.getLevel();
        var target = helper.spawn(EntityTypes.COW, 4, 3, 6);
        target.setNoAi(true);
        var registration = EntityExecutionService.registerProvider(new EntityExecutionProvider() {
            private boolean inserted;
            @Override public Identifier id() { return AcademyCraft.academy("test_reinsert_after_cleanup"); }
            @Override public EntityExecutionProviderResult commit(EntityExecutionContext context) {
                return new EntityExecutionProviderResult(false, "No external references");
            }
            @Override public EntityExecutionProviderResult inspect(EntityExecutionContext context) {
                if (context.target() == target && !inserted) {
                    inserted = true;
                    var manager = ((org.academy.mixin.common.ServerLevelEntityManagerAccessor) level)
                            .academy$getEntityManager();
                    var lookup = ((org.academy.mixin.common.ExecutionPersistentManagerAccess) manager)
                            .academy$executionLookup();
                    ((org.academy.mixin.common.ExecutionEntityLookupAccess) lookup)
                            .academy$executionByUuid().put(target.getUUID(), target);
                }
                return new EntityExecutionProviderResult(false, "Inspected");
            }
        });
        var handle = EntityExecutionService.authorize(actor, target, source, TYPE, 2);
        helper.assertTrue(handle != null, "Reinsertion case rejected");
        helper.runAfterDelay(4, () -> {
            helper.assertTrue(handle.receipt().worldReferencesRemain()
                            && !handle.receipt().residualIndexes().isEmpty(),
                    "Provider reinsertion escaped the final residual scan");
        });
        helper.runAfterDelay(25, () -> {
            try { registration.close(); } catch (Exception error) { throw new IllegalStateException(error); }
            helper.assertTrue(handle.state() == EntityExecutionState.VERIFIED,
                    "Reinserted references did not clear on retry");
        });
    }

    private static void verifyPlayerRespawn(GameTestHelper helper, Cow actor, DamageSource source) {
        var level = helper.getLevel();
        var profile = new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "abyss-respawn");
        var cookie = net.minecraft.server.network.CommonListenerCookie.createInitial(profile, false);
        var player = new net.minecraft.server.level.ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND) {
            @Override public boolean isMemoryConnection() { return true; }
        };
        new io.netty.channel.embedded.EmbeddedChannel(connection);
        net.neoforged.neoforge.network.registration.NetworkRegistry.configureMockConnection(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.connection.markClientLoaded();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var position = helper.absoluteVec(new net.minecraft.world.phys.Vec3(10, 3, 5));
        player.snapTo(position.x, position.y, position.z, 0, 0);
        player.setNoGravity(true);
        var cutPlane = new org.academy.api.common.effect.CutPlane(player.getBoundingBox().getCenter(),
                new net.minecraft.world.phys.Vec3(1, .35, 0));
        Consumer<LivingDeathEvent> cancelPlayerDeath = event -> {
            if (event.getEntity() == player) event.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(cancelPlayerDeath);
        try (var cut = org.academy.api.server.effect.EntityCutEffects.prepare(player, cutPlane)) {
            player.setHealth(0);
            player.die(source);
            helper.assertTrue(!cut.complete(true), "Cancelled player death confirmed a cut at zero health");
        } finally {
            NeoForge.EVENT_BUS.unregister(cancelPlayerDeath);
        }
        player.setHealth(player.getMaxHealth());
        var permanent = VitalSuppressionService.acquireCommitted(player,
                AcademyCraft.academy("respawn_abyss"), VitalSuppressionService.UNTIL_RELEASED, 10);
        var timed = VitalSuppressionService.acquireCommitted(player,
                AcademyCraft.academy("respawn_zero_dimension"), 1200, 8);
        player.getAttribute(Attributes.MAX_ABSORPTION).setBaseValue(20);
        player.setAbsorptionAmount(10);
        var shield = ShieldSuppressionService.acquireCommitted(player,
                AcademyCraft.academy("respawn_abyss"), ShieldSuppressionService.UNTIL_RELEASED, 4);
        helper.assertTrue(permanent.isActive() && timed.isActive() && shield.isActive()
                        && player.getHealth() == 8 && player.getAbsorptionAmount() == 4,
                "Player suppression fixture did not apply both lifetimes and shield ceiling");
        helper.assertTrue(TrueHealthOffsetRuntime.install(player, 6), "Player health offset fixture failed");
        var execution = EntityExecutionService.authorize(actor, player, source, TYPE, 3);
        helper.assertTrue(execution != null, "Player execution rejected");
        helper.runAfterDelay(8, () -> {
            helper.assertTrue(execution.receipt().deathSettled() && player.getHealth() == 0,
                    "Player did not enter real death");
            var restored = level.getServer().getPlayerList().respawn(player, false, Entity.RemovalReason.KILLED);
            restored.connection.markClientLoaded();
            helper.assertTrue(restored != player && restored.getUUID().equals(player.getUUID())
                    && !EntityExecutionService.isTerminal(restored) && restored.getHealth() > 0,
                    "Execution poisoned the respawned player instance");
            helper.assertTrue(!permanent.isActive() && !timed.isActive() && !shield.isActive()
                            && !VitalSuppressionService.isSuppressed(restored)
                            && !ShieldSuppressionService.isSuppressed(restored)
                            && ((org.academy.internal.common.entitycontrol.HealthOffsetAccess) restored)
                                    .academy$getHealthOffset() == null,
                    "Respawn retained a health, shield or offset suppression");
            restored.setHealth(1);
            restored.heal(restored.getMaxHealth());
            restored.getAttribute(Attributes.MAX_ABSORPTION).setBaseValue(20);
            restored.setAbsorptionAmount(10);
            helper.assertTrue(restored.getHealth() == restored.getMaxHealth() && restored.getAbsorptionAmount() == 10,
                    "Respawned player cannot regain full health and absorption");
            try (var cut = org.academy.api.server.effect.EntityCutEffects.prepare(restored, cutPlane)) {
                restored.setHealth(0);
                restored.die(source);
                helper.assertTrue(cut.complete(true), "Accepted ordinary player death did not confirm a cut");
            }
            level.getServer().getPlayerList().remove(restored);
        });
    }

    private static void verifyHealth(GameTestHelper helper, LivingEntity actor) {
        var subject = helper.spawn(EntityTypes.COW, 3, 3, 5);
        subject.setNoAi(true);
        subject.getAttribute(Attributes.MAX_HEALTH).setBaseValue(40);
        subject.setHealth(40);
        var first = VitalSuppressionService.acquire(subject, AcademyCraft.academy("vital_first"), 100);
        var second = VitalSuppressionService.acquire(subject, AcademyCraft.academy("vital_second"), 100);
        var accessor = LivingHealthDataAccessor.academy$healthAccessor();
        var source = SkillDamageSource.of(actor, Skills.CROSSING_THE_ABYSS.get(), DamageTypes.CTA);
        helper.assertTrue(new CTAEntityActuallyHurt(subject).actuallyHurt(source, 10, true),
                "Real damage was rejected");
        helper.assertTrue(subject.getEntityData().get(accessor) == 30 && subject.getHealth() == 30,
                "A ten-point hit did not settle forty health to thirty");
        verifyAbsorbedSubmission(helper, source, subject);
        verifyNestedSubmissions(helper);
        verifyOffsetAcquisition(helper);
        verifyStringHealthStorage(helper);
        verifyConstantHealthAcquisition(helper, source);
        for (int i = 0; i < 100; i++) helper.assertTrue(subject.getHealth() == 30, "Read mutated health");
        subject.heal(100);
        subject.setHealth(40);
        subject.getEntityData().set(accessor, 40f);
        subject.getEntityData().set(accessor, 40f, true);
        helper.assertTrue(subject.getHealth() == 30 && subject.getEntityData().get(accessor) == 30,
                "setHealth or downstream setter admitted healing");
        try {
            var field = SynchedEntityData.class.getDeclaredField("itemsById");
            field.setAccessible(true);
            var items = (SynchedEntityData.DataItem<?>[]) field.get(subject.getEntityData());
            @SuppressWarnings("unchecked") var item = (SynchedEntityData.DataItem<Float>) items[accessor.id()];
            item.setValue(25f);
            item.setValue(40f);
            helper.assertTrue(item.getValue() == 25 && subject.getHealth() == 25, "DataItem setter bypassed ceiling");
        } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
        helper.assertTrue(!VitalSuppressionService.commitHealthWrite(subject, 5, value -> false), "Rejected writer reported success");
        helper.assertTrue(VitalSuppressionService.projectedHealth(subject, Float.NaN) == 25, "Rejected writer lowered ceiling");
        first.close();
        subject.heal(100);
        helper.assertTrue(subject.getHealth() == 25, "One source released another source");
        second.close();
        helper.assertTrue(subject.getEntityData().get(accessor) == 25, "Suppression hid physical healing");
        subject.heal(10);
        helper.assertTrue(subject.getHealth() == 35, "Healing did not resume");
        var expiry = VitalSuppressionService.acquire(subject, AcademyCraft.academy("vital_expiry"), 3);
        subject.setHealth(25);
        subject.heal(100);
        helper.runAfterDelay(4, () -> {
            helper.assertTrue(!expiry.isActive() && subject.getHealth() == 25, "Expired lease exposed hidden healing");
            subject.heal(10);
            helper.assertTrue(subject.getHealth() == 35, "Expired lease still blocks healing");
            subject.discard();
        });
    }
    private static void verifyAbsorbedSubmission(GameTestHelper helper, DamageSource source,
                                                 LivingEntity otherSubject) {
        var protectedSubject = helper.spawn(EntityTypes.COW, 3, 3, 7);
        protectedSubject.setNoAi(true);
        protectedSubject.getAttribute(Attributes.MAX_HEALTH).setBaseValue(40);
        protectedSubject.setHealth(40);
        var sourceId = AcademyCraft.academy("vital_absorbed");
        var lease = VitalSuppressionService.acquire(protectedSubject, sourceId, 100);
        var account = new AbilityCpAccount(20);
        HealthLossGuards.set(protectedSubject, sourceId, account, 1, true);
        try {
            helper.assertTrue(!new CTAEntityActuallyHurt(protectedSubject).actuallyHurt(source, 10, true),
                    "Fully absorbed damage reported health loss");
            helper.assertTrue(protectedSubject.getHealth() == 40
                            && VitalSuppressionService.projectedHealth(protectedSubject, Float.NaN) == 40,
                    "Resource absorption lowered the committed shadow");
            helper.assertTrue(account.current() == 10, "Nested setters charged absorption more than once");
            VitalSuppressionService.rawRead(protectedSubject, () -> {
                helper.assertTrue(VitalSuppressionService.isRawRead(protectedSubject), "Raw scope was not entered");
                helper.assertTrue(!VitalSuppressionService.isRawRead(otherSubject), "Raw scope leaked to another entity");
                helper.assertTrue(Float.isNaN(VitalSuppressionService.projectedHealth(protectedSubject, Float.NaN)),
                        "The raw subject was projected recursively");
                helper.assertTrue(VitalSuppressionService.projectedHealth(otherSubject, Float.NaN) == 30,
                        "Another entity lost its projection inside the raw scope");
                VitalSuppressionService.rawRead(protectedSubject, () -> {
                    helper.assertTrue(VitalSuppressionService.isRawRead(protectedSubject), "Nested raw scope was lost");
                    return null;
                });
                helper.assertTrue(VitalSuppressionService.isRawRead(protectedSubject), "Nested scope cleared its parent");
                return null;
            });
            helper.assertTrue(!VitalSuppressionService.isRawRead(protectedSubject), "Raw scope leaked after return");
            try {
                VitalSuppressionService.rawRead(protectedSubject, () -> {
                    throw new IllegalStateException("Expected raw-reader failure");
                });
                throw new AssertionError("Raw-reader exception was swallowed");
            } catch (IllegalStateException expected) {
                helper.assertTrue(!VitalSuppressionService.isRawRead(protectedSubject),
                        "Raw scope leaked after a reader exception");
            }
        } finally {
            HealthLossGuards.set(protectedSubject, sourceId, account, 1, false);
            lease.close();
            protectedSubject.discard();
        }
    }

    private static void verifyStringHealthStorage(GameTestHelper helper) {
        var subject = new StringHealthCow(helper.getLevel());
        var accessor = org.academy.mixin.common.LivingHealthDataAccessor.academy$healthAccessor();
        float vanilla = subject.getEntityData().get(accessor);
        helper.assertTrue(EntityControlApi.describeTrueHealthLocator(subject).endsWith("#compatValue")
                        && EntityControlApi.getAuthoritativeHealth(subject) == 36.5F,
                "Encoded health getter did not resolve its backing String");
        helper.assertTrue(EntityControlApi.setTrueHealth(subject, 23.25)
                        && subject.compatValue.equals(Float.toHexString(23.25F))
                        && subject.getHealth() == 23.25F && subject.getEntityData().get(accessor) == vanilla,
                "True-health write did not change the String backing slot independently of vanilla health");
        subject.discard();
    }

    private static void verifyConstantHealthAcquisition(GameTestHelper helper, DamageSource source) {
        var accessor = LivingHealthDataAccessor.academy$healthAccessor();
        var subject = new ConstantHealthCow(helper.getLevel());
        subject.setNoAi(true);
        subject.setNoGravity(true);
        subject.getAttribute(Attributes.MAX_HEALTH).setBaseValue(40);
        subject.setHealth(40);
        subject.setPos(helper.absoluteVec(new net.minecraft.world.phys.Vec3(9, 3, 7)));
        helper.getLevel().addFreshEntity(subject);
        helper.assertTrue(EntityControlApi.hasConstantHealthReader(subject) && subject.getHealth() == 40,
                "Literal getter was not identified as independent of its health storage");
        float committed = org.academy.api.server.damage.HealthDamageObservations.observe(subject, source, () -> {
            subject.setHealth(30);
            return org.academy.api.server.damage.HealthDamageObservations.committedDamageHealth(subject, source);
        });
        helper.assertTrue(committed == 30 && subject.getEntityData().get(accessor) == 30,
                "Constant getter concealed an actually accepted physical write");
        var lease = VitalSuppressionService.acquireCommitted(subject, AcademyCraft.academy("vital_constant"), 100, committed);
        boolean agent = net.neoforged.fml.ModList.get().isLoaded("academy_inverse_reasoning");
        try {
            helper.assertTrue(lease.isActive() == agent,
                    "Constant reader was claimed without a working direct getter projection");
            if (agent) {
                helper.assertTrue(subject.getHealth() == 30
                                && VitalSuppressionService.rawRead(subject, subject::getHealth) == 40,
                        "Agent did not project the reduced health while preserving the raw constant");
                subject.setHealth(40);
                helper.assertTrue(subject.getHealth() == 30 && subject.getEntityData().get(accessor) == 30,
                        "Constant getter setter admitted healing behind its projected value");
                var protection = AcademyCraft.academy("vital_constant_protection");
                var account = new AbilityCpAccount(20);
                HealthLossGuards.set(subject, protection, account, 1, true);
                try {
                    float absorbed = org.academy.api.server.damage.HealthDamageObservations.observe(subject, source, () -> {
                        subject.setHealth(20);
                        return org.academy.api.server.damage.HealthDamageObservations.committedDamageHealth(subject, source);
                    });
                    helper.assertTrue(Float.isNaN(absorbed) && account.current() == 10
                                    && subject.getHealth() == 30 && subject.getEntityData().get(accessor) == 30,
                            "Constant getter protection charged twice or invented accepted health loss");
                } finally {
                    HealthLossGuards.set(subject, protection, account, 1, false);
                }
                subject.setHealth(20);
                helper.assertTrue(subject.getHealth() == 20 && subject.getEntityData().get(accessor) == 20,
                        "A second committed write did not lower the constant reader ceiling");
            }
        } finally {
            lease.close();
            subject.discard();
        }

        var rejecting = new ConstantHealthCow(helper.getLevel());
        rejecting.setNoAi(true);
        rejecting.setNoGravity(true);
        rejecting.getAttribute(Attributes.MAX_HEALTH).setBaseValue(40);
        rejecting.setHealth(40);
        rejecting.setPos(helper.absoluteVec(new net.minecraft.world.phys.Vec3(11, 3, 7)));
        helper.getLevel().addFreshEntity(rejecting);
        rejecting.rejectWrites = true;
        float rejected = org.academy.api.server.damage.HealthDamageObservations.observe(rejecting, source, () -> {
            rejecting.setHealth(30);
            return org.academy.api.server.damage.HealthDamageObservations.committedDamageHealth(rejecting, source);
        });
        helper.assertTrue(Float.isNaN(rejected), "No-op setter generated a damage receipt");
        var invalid = VitalSuppressionService.acquireCommitted(rejecting, AcademyCraft.academy("vital_rejected"), 100, 30);
        try {
            helper.assertTrue(!invalid.isActive() && rejecting.getHealth() == 40
                            && rejecting.getEntityData().get(accessor) == 40,
                    "A declared decrease without accepted storage created suppression");
        } finally {
            invalid.close();
            rejecting.discard();
        }
    }

    private static void verifyNestedSubmissions(GameTestHelper helper) {
        var subject = helper.spawn(EntityTypes.COW, 5, 3, 7);
        subject.setNoAi(true);
        subject.getAttribute(Attributes.MAX_HEALTH).setBaseValue(40);
        subject.setHealth(40);
        var lease = VitalSuppressionService.acquire(subject, AcademyCraft.academy("vital_nested"), 100);
        try {
            boolean accepted = VitalSuppressionService.commitHealthWrite(subject, 40, ignored -> {
                subject.setHealth(30);
                subject.setHealth(40);
                return subject.getEntityData().get(LivingHealthDataAccessor.academy$healthAccessor()) == 30;
            });
            helper.assertTrue(accepted && subject.getHealth() == 30
                            && VitalSuppressionService.projectedHealth(subject, Float.NaN) == 30,
                    "An outer submission allowed a nested decrease to be healed before commit");
            lease.close();
            helper.assertTrue(subject.getEntityData().get(LivingHealthDataAccessor.academy$healthAccessor()) == 30,
                    "Nested submission hid recovery in physical storage");
        } finally {
            lease.close();
            subject.discard();
        }
    }

    private static void verifyOffsetAcquisition(GameTestHelper helper) {
        var subject = helper.spawn(EntityTypes.COW, 7, 3, 7);
        subject.setNoAi(true);
        subject.getAttribute(Attributes.MAX_HEALTH).setBaseValue(40);
        subject.setHealth(40);
        helper.assertTrue(TrueHealthOffsetRuntime.install(subject, 30), "Pre-existing health projection was rejected");
        helper.assertTrue(subject.getHealth() == 30
                        && subject.getEntityData().get(LivingHealthDataAccessor.academy$healthAccessor()) == 40,
                "Projection test did not retain a distinct physical value");
        var lease = VitalSuppressionService.acquire(subject, AcademyCraft.academy("vital_offset"), 100);
        try {
            helper.assertTrue(lease.isActive()
                            && subject.getEntityData().get(LivingHealthDataAccessor.academy$healthAccessor()) == 30,
                    "Acquiring suppression did not reconcile the pre-existing projection");
            lease.close();
            TrueHealthOffsetRuntime.clear(subject);
            helper.assertTrue(subject.getHealth() == 30, "Releasing projection revealed hidden healing");
        } finally {
            lease.close();
            TrueHealthOffsetRuntime.clear(subject);
            subject.discard();
        }
    }

    private static final class CountingCow extends Cow {
        private int lootCalls;
        private CountingCow(Level level) { super(EntityTypes.COW, level); }
        @Override public void dropAllDeathLoot(ServerLevel level, DamageSource source) {
            lootCalls++;
            super.dropAllDeathLoot(level, source);
        }
    }
    private static final class StringHealthCow extends Cow {
        private String compatValue = Float.toHexString(36.5F);
        private StringHealthCow(Level level) { super(EntityTypes.COW, level); }
        @Override public float getHealth() { return decodeHealth(); }
        @Override public void setHealth(float ignored) {}
        private float decodeHealth() { return Float.parseFloat(compatValue); }
    }

    private static final class ConstantHealthCow extends Cow {
        private boolean rejectWrites;
        private ConstantHealthCow(Level level) { super(EntityTypes.COW, level); }
        @Override public float getHealth() { return 40; }
        @Override public void setHealth(float health) { if (!rejectWrites) super.setHealth(health); }
    }
    private static final class StubbornCow extends Cow {
        private boolean stubborn;
        private int deathCalls;
        private int lootCalls;
        private StubbornCow(Level level) { super(EntityTypes.COW, level); }
        @Override public void die(DamageSource source) {
            deathCalls++;
            setId(getId() + 1_000_000);
        }
        @Override public void remove(Entity.RemovalReason reason) { if (!stubborn) super.remove(reason); }
        @Override public void dropAllDeathLoot(ServerLevel level, DamageSource source) {
            lootCalls++;
            super.dropAllDeathLoot(level, source);
        }
    }
    private static final class ExecutionTest extends GameTestInstance {
        private static final MapCodec<ExecutionTest> CODEC = TestData.CODEC.xmap(ExecutionTest::new, ExecutionTest::info);
        private ExecutionTest(TestData<Holder<TestEnvironmentDefinition<?>>> info) { super(info); }
        @Override public void run(GameTestHelper helper) { verify(helper); }
        @Override public MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected MutableComponent typeDescription() { return Component.literal("Abyss execution and health setters"); }
    }
}
