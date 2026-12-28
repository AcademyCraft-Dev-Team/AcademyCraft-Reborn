package org.academy.internal.server.entity.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.damage.ShieldDamageCommitEvent;
import org.academy.api.server.damage.ShieldDamageIntentEvent;
import org.academy.api.server.entity.*;
import org.academy.internal.common.ability.darkmatter.resource.DarkmatterAbsorption;
import org.academy.internal.common.world.damagesource.TrueDamageCompatibility;
import org.jspecify.annotations.NonNull;

import java.util.*;
import java.util.function.Consumer;

import static org.academy.internal.common.entitycontrol.GameTestAttributes.requireAttribute;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class ShieldSuppressionGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("shield_suppression_function");
    private static final Identifier SOURCE = AcademyCraft.academy("shield_suppression_test");
    private static final Identifier CUSTOM_POOL = AcademyCraft.academy("test_custom_shield");
    private static final Map<Entity, float[]> CUSTOM = new IdentityHashMap<>();
    private static final Map<Entity, Entity> ALIASES = new IdentityHashMap<>();
    private static final List<BrokenAdapter> BROKEN = List.of(new BrokenAdapter("supports"),
            new BrokenAdapter("current"), new BrokenAdapter("ceiling"), new BrokenAdapter("write"));
    private static final ShieldPoolAdapter ADAPTER = new ShieldPoolAdapter() {
        public @NonNull Identifier id() { return CUSTOM_POOL; }
        public @NonNull Entity canonicalSubject(@NonNull Entity subject) { return ALIASES.getOrDefault(subject, subject); }
        public boolean supports(@NonNull Entity subject) { return CUSTOM.containsKey(canonicalSubject(subject)); }
        public float current(@NonNull Entity subject) { return CUSTOM.get(canonicalSubject(subject))[0]; }
        public void writeCurrent(@NonNull Entity subject, float amount) {
            var data = CUSTOM.get(canonicalSubject(subject));
            if (data.length < 3 || data[2] == 0) data[0] = Math.min(amount, data[1]);
        }
        public void setCeiling(@NonNull Entity subject, float ceiling) { CUSTOM.get(canonicalSubject(subject))[1] = ceiling; }
    };

    @SubscribeEvent public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> ShieldTest.CODEC);
    }
    @SubscribeEvent public static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("shield_suppression"),
                new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("shield_suppression"), new ShieldTest(new TestData<>(environment,
                Identifier.withDefaultNamespace("empty"), 60, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static void verify(GameTestHelper helper) {
        ShieldSuppressionService.register(ADAPTER);
        var subject = helper.spawn(EntityTypes.COW, 2, 3, 2);
        subject.setNoAi(true);
        subject.setNoGravity(true);
        requireAttribute(subject, Attributes.MAX_ABSORPTION).setBaseValue(12);
        subject.setAbsorptionAmount(8);
        var leases = new ArrayList<ShieldSuppressionLease>();
        var receipts = new ArrayList<ShieldDamageCommitEvent>();
        Consumer<ShieldDamageCommitEvent> listener = event -> {
            if (event.getEntity() != subject) return;
            receipts.add(event);
            leases.add(ShieldSuppressionService.acquireCommitted(subject, SOURCE, 20, event.pool(), event.remaining()));
        };
        NeoForge.EVENT_BUS.addListener(listener);
        try {
            float health = subject.getHealth();
            var source = subject.damageSources().generic();
            subject.hurtServer(helper.getLevel(), source, 3);
            helper.assertTrue(receipts.size() == 1 && receipts.getFirst().before() == 8 && receipts.getFirst().remaining() == 5,
                    "Nested vanilla setters did not publish exactly one actual shield receipt");
            helper.assertTrue(subject.getHealth() == health && subject.getAbsorptionAmount() == 5 && subject.getMaxAbsorption() == 5,
                    "A fully absorbed hit reduced health or failed to cap the remaining shield");
            subject.setAbsorptionAmount(12);
            helper.assertTrue(subject.getAbsorptionAmount() == 5, "Shield setter refilled a suppressed pool");
            subject.invulnerableTime = 0;
            subject.hurtServer(helper.getLevel(), source, 2);
            helper.assertTrue(receipts.size() == 2 && subject.getAbsorptionAmount() == 3 && subject.getHealth() == health,
                    "Repeated absorbed hit double-charged or leaked damage to health");
            subject.setAbsorptionAmount(0);
            subject.setAbsorptionAmount(12);
            helper.assertTrue(subject.getAbsorptionAmount() == 0, "Zero shield ceiling was not terminal for replenishment");
            leases.forEach(ShieldSuppressionLease::close);
            subject.setAbsorptionAmount(8);
            helper.assertTrue(subject.getAbsorptionAmount() == 8 && subject.getMaxAbsorption() == 12,
                    "Closing shield leases failed to restore refill permission and the natural maximum");
            receipts.clear();
            ShieldSuppressionService.observeDamage(subject, source, () -> {
                try (var reconciled = ShieldSuppressionService.acquireExpected(subject, SOURCE, 20,
                        ShieldSuppressionService.ABSORPTION, 5)) {
                    helper.assertTrue(reconciled.isActive() && subject.getAbsorptionAmount() == 5 && receipts.isEmpty(),
                            "Reconciliation re-entered damage listeners and replaced its own lease token");
                }
                return null;
            });
            helper.assertTrue(receipts.isEmpty() && !ShieldSuppressionService.isSuppressed(subject),
                    "An enclosing damage observation misattributed reconciliation or retained an unreachable lease");
            subject.setAbsorptionAmount(8);

            CUSTOM.put(subject, new float[]{9, Float.POSITIVE_INFINITY});
            receipts.clear();
            ShieldSuppressionService.observeDamage(subject, source, () -> {
                CUSTOM.get(subject)[0] = 6;
                return null;
            });
            helper.assertTrue(receipts.size() == 1 && receipts.getFirst().pool().equals(CUSTOM_POOL)
                            && CUSTOM.get(subject)[1] == 6 && subject.getAbsorptionAmount() == 8 && subject.getHealth() == health,
                    "Third-party adapter loss was confused with vanilla absorption or health");
            ADAPTER.writeCurrent(subject, 9);
            helper.assertTrue(CUSTOM.get(subject)[0] == 6, "Custom shield adapter refilled its suppressed pool");
            leases.forEach(ShieldSuppressionLease::close);
            helper.assertTrue(CUSTOM.get(subject)[1] == Float.POSITIVE_INFINITY, "Adapter ceiling did not release");
            CUSTOM.put(subject, new float[]{8, Float.POSITIVE_INFINITY, 1});
            try (var rejected = ShieldSuppressionService.acquireCommitted(subject, SOURCE, 20, CUSTOM_POOL, 3)) {
                helper.assertTrue(!rejected.isActive(), "A rejected physical write was accepted as a committed receipt");
            }
            try (var expected = ShieldSuppressionService.acquireExpected(subject, SOURCE, 20, CUSTOM_POOL, 3)) {
                helper.assertTrue(expected.isActive() && CUSTOM.get(subject)[0] == 8
                                && ShieldSuppressionService.projected(subject, CUSTOM_POOL, 8) == 3
                                && ShieldSuppressionService.snapshot(subject).stream().anyMatch(pool ->
                                pool.pool().equals(CUSTOM_POOL) && pool.amount() == 3),
                        "Authorized expected shield damage failed to project through a rejected writer");
                var intents = new ArrayList<ShieldDamageIntentEvent>();
                Consumer<ShieldDamageIntentEvent> intentListener = event -> {
                    if (event.getEntity() == subject) intents.add(event);
                };
                NeoForge.EVENT_BUS.addListener(intentListener);
                try {
                    var intentScope = ShieldSuppressionService.beginDamage(subject, source, CUSTOM_POOL, 2);
                    helper.assertTrue(intents.isEmpty(), "Shield intent ran before the original damage operation");
                    intentScope.close();
                    intentScope.close();
                }
                finally { NeoForge.EVENT_BUS.unregister(intentListener); }
                helper.assertTrue(intents.size() == 1 && intents.getFirst().before() == 3
                                && intents.getFirst().damage() == 2 && intents.getFirst().pool().equals(CUSTOM_POOL)
                                && subject.getHealth() == health && subject.getAbsorptionAmount() == 8,
                        "Pool-specific intent lost its previous projection or changed another resource pool");
            }
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
            leases.forEach(ShieldSuppressionLease::close);
            CUSTOM.remove(subject);
        }
        verifyDarkmatter(helper);
        verifyHurtNotification(helper);
        verifyBrokenProviders(helper, subject);
        subject.setAbsorptionAmount(8);
        var expiring = ShieldSuppressionService.acquireCommitted(subject, SOURCE, 2, 8);
        helper.runAfterDelay(3, () -> {
            helper.assertTrue(!expiring.isActive(), "Shield lease did not expire");
            subject.setAbsorptionAmount(10);
            helper.assertTrue(subject.getAbsorptionAmount() == 10, "Expired shield still prevented replenishment");
            subject.discard();
            helper.succeed();
        });
    }

    private static void verifyHurtNotification(GameTestHelper helper) {
        var subject = new NotificationCow(helper.getLevel());
        requireAttribute(subject, Attributes.MAX_ABSORPTION).setBaseValue(12);
        subject.setAbsorptionAmount(8);
        CUSTOM.put(subject, new float[]{8, Float.POSITIVE_INFINITY});
        ALIASES.put(subject.alias, subject);
        var intents = new ArrayList<ShieldDamageIntentEvent>();
        var receipts = new ArrayList<ShieldDamageCommitEvent>();
        var leases = new ArrayList<ShieldSuppressionLease>();
        Consumer<ShieldDamageIntentEvent> intentListener = event -> {
            if (event.getEntity() != subject) return;
            intents.add(event);
            leases.add(ShieldSuppressionService.acquireExpected(subject, SOURCE, 20, event.pool(),
                    Math.max(0, event.before() - event.damage())));
        };
        Consumer<ShieldDamageCommitEvent> receiptListener = event -> { if (event.getEntity() == subject) receipts.add(event); };
        NeoForge.EVENT_BUS.addListener(intentListener);
        NeoForge.EVENT_BUS.addListener(receiptListener);
        float health = subject.getHealth();
        try {
            TrueDamageCompatibility.notifyCustomHurt(subject, helper.getLevel(), subject.damageSources().generic(), 3);
            helper.assertTrue(subject.notifications == 1 && intents.isEmpty() && receipts.isEmpty(),
                    "A custom-hurt notification emitted shield damage or expected intent through a direct/canonical target");
            helper.assertTrue(subject.getAbsorptionAmount() == 8 && CUSTOM.get(subject)[0] == 8
                            && subject.getHealth() == health && !ShieldSuppressionService.isSuppressed(subject),
                    "CTA's non-mutating notification failed to restore the original shield or acquired suppression");
        } finally {
            NeoForge.EVENT_BUS.unregister(intentListener);
            NeoForge.EVENT_BUS.unregister(receiptListener);
            leases.forEach(ShieldSuppressionLease::close);
            CUSTOM.remove(subject);
            ALIASES.remove(subject.alias);
            subject.discard();
        }
    }

    private static final class NotificationCow extends Cow {
        private final Entity alias;
        private int notifications;
        private NotificationCow(Level level) {
            super(EntityTypes.COW, level);
            alias = new ItemEntity(EntityTypes.ITEM, level);
        }
        @Override public boolean hurtServer(@NonNull ServerLevel level, @NonNull DamageSource source, float amount) {
            notifications++;
            float before = getAbsorptionAmount();
            try (var _ = ShieldSuppressionService.beginDamage(this, source, ShieldSuppressionService.ABSORPTION, amount);
                 var _ = ShieldSuppressionService.beginDamage(alias, source, CUSTOM_POOL, amount)) {
                setAbsorptionAmount(before - amount);
                ShieldSuppressionService.declareDamage(this, ShieldSuppressionService.ABSORPTION, source, amount);
                ShieldSuppressionService.declareDamage(this, ShieldSuppressionService.ABSORPTION, source, before, amount);
                ShieldSuppressionService.declareDamage(alias, CUSTOM_POOL, source, amount);
                ShieldSuppressionService.declareDamage(alias, CUSTOM_POOL, source, before, amount);
            }
            return true;
        }
    }

    private static void verifyBrokenProviders(GameTestHelper helper, LivingEntity subject) {
        for (var adapter : BROKEN) {
            adapter.subject = subject;
            ShieldSuppressionService.register(adapter);
        }
        var source = subject.damageSources().generic();
        var ran = new boolean[1];
        ShieldSuppressionService.observeDamage(subject, source, () -> { ran[0] = true; return null; });
        helper.assertTrue(ran[0] && !ShieldSuppressionService.isRawRead(subject),
                "A failing adapter blocked damage execution or leaked its raw-read scope");
        for (var adapter : BROKEN) try (var lease = ShieldSuppressionService.acquireCommitted(subject, SOURCE, 20, adapter.id(), 5)) {
            helper.assertTrue(!lease.isActive(), "Failing shield provider acquired an active lease");
        }
        var expected = new IllegalStateException("actual damage fixture");
        try {
            ShieldSuppressionService.observeDamage(subject, source, () -> { throw expected; });
            throw new IllegalStateException("Actual damage exception was swallowed");
        } catch (IllegalStateException failure) {
            helper.assertTrue(failure == expected, "Provider isolation replaced the actual damage failure");
        }
        var receipts = new ArrayList<ShieldDamageCommitEvent>();
        Consumer<ShieldDamageCommitEvent> listener = event -> { if (event.getEntity() == subject) receipts.add(event); };
        NeoForge.EVENT_BUS.addListener(listener);
        try {
            ShieldSuppressionService.observeDamage(subject, source, () -> { subject.setAbsorptionAmount(7); return null; });
            helper.assertTrue(receipts.size() == 1 && receipts.getFirst().remaining() == 7,
                    "A broken provider contaminated another pool's next damage receipt");
            receipts.clear();
            subject.setAbsorptionAmount(6);
            helper.assertTrue(receipts.isEmpty(), "Failed provider observation leaked damage attribution outside its scope");
            for (var adapter : BROKEN) helper.assertTrue(adapter.failures == 1, "A disabled adapter was invoked repeatedly");
        } finally { NeoForge.EVENT_BUS.unregister(listener); }
    }

    private static final class BrokenAdapter implements ShieldPoolAdapter {
        private final String operation;
        private Entity subject;
        private int failures;
        private BrokenAdapter(String operation) { this.operation = operation; }
        public @NonNull Identifier id() { return AcademyCraft.academy("test_broken_shield_" + operation); }
        public boolean supports(@NonNull Entity subject) {
            if (subject != this.subject) return false;
            fail("supports");
            return true;
        }
        public float current(@NonNull Entity subject) { fail("current"); return 8; }
        public void writeCurrent(@NonNull Entity subject, float amount) { fail("write"); }
        public void setCeiling(@NonNull Entity subject, float ceiling) { fail("ceiling"); }
        private void fail(String operation) {
            if (this.operation.equals(operation)) { failures++; throw new IllegalStateException("Expected provider fixture: " + operation); }
        }
    }

    private static void verifyDarkmatter(GameTestHelper helper) {
        var profile = new GameProfile(UUID.randomUUID(), "shield-storage");
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(), profile, cookie.clientInformation());
        DarkmatterAbsorption.grantAtLeast(player, 10);
        float health = player.getHealth();
        player.setAbsorptionAmount(6);
        try (var lease = ShieldSuppressionService.acquireCommitted(player, SOURCE, 20, 6)) {
            DarkmatterAbsorption.grantAtLeast(player, 10);
            helper.assertTrue(lease.isActive() && player.getAbsorptionAmount() == 6 && player.getMaxAbsorption() == 6
                            && player.getHealth() == health, "Darkmatter vanilla shield bypassed its independent ceiling");
        }
        DarkmatterAbsorption.grantAtLeast(player, 10);
        helper.assertTrue(player.getAbsorptionAmount() == 10, "Darkmatter shield remained capped after release");
        player.discard();
    }

    private static final class ShieldTest extends GameTestInstance {
        private static final MapCodec<ShieldTest> CODEC = TestData.CODEC.xmap(ShieldTest::new, ShieldTest::info);
        private ShieldTest(TestData<Holder<TestEnvironmentDefinition<?>>> info) { super(info); }
        @Override public void run(@NonNull GameTestHelper helper) { verify(helper); }
        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("Independent vanilla and adapter shield suppression"); }
    }
}
