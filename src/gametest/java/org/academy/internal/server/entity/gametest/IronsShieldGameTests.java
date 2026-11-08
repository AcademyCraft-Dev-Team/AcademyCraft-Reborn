package org.academy.internal.server.entity.gametest;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.entity.PartEntity;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.damage.ShieldDamageCommitEvent;
import org.academy.api.server.damage.ShieldDamageIntentEvent;
import org.academy.api.server.entity.ShieldSuppressionLease;
import org.academy.api.server.entity.ShieldSuppressionService;
import org.academy.internal.common.compat.IronsShieldAccess;
import org.academy.internal.common.compat.IronsShieldPoolAdapter;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Runs only with the real third-party mod present, never substitutes a mock shield class. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class IronsShieldGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("irons_shield_function");
    private static final Identifier SOURCE = AcademyCraft.academy("irons_shield_test");

    private IronsShieldGameTests() {}

    @SubscribeEvent public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent public static void registerTests(RegisterGameTestsEvent event) {
        if (!ModList.get().isLoaded("irons_spellbooks")) return;
        var environment = event.registerEnvironment(AcademyCraft.academy("irons_shield"),
                new TestEnvironmentDefinition.AllOf(List.of()));
        var data = new TestData<>(environment, Identifier.withDefaultNamespace("empty"),
                80, 0, true, Rotation.NONE, false, 1, 1, false, 16);
        event.registerTest(AcademyCraft.academy("irons_shield"), new Instance(data));
    }

    @SuppressWarnings("unchecked")
    private static void verify(GameTestHelper helper) {
        Entity shield = null;
        var actor = helper.spawn(EntityTypes.HUSK, 1, 4, 1);
        actor.setNoAi(true);
        actor.setNoGravity(true);
        float actorHealth = actor.getHealth();
        var leases = new ArrayList<ShieldSuppressionLease>();
        var receipts = new ArrayList<ShieldDamageCommitEvent>();
        var intents = new ArrayList<ShieldDamageIntentEvent>();
        Consumer<ShieldDamageCommitEvent> listener = event -> {
            if (!event.pool().equals(IronsShieldPoolAdapter.POOL) || event.source().getEntity() != actor) return;
            receipts.add(event);
            leases.add(ShieldSuppressionService.acquireCommitted(event.getEntity(), SOURCE, 40,
                    event.pool(), event.remaining()));
        };
        Consumer<ShieldDamageIntentEvent> authorizeIntent = event -> {
            if (!event.pool().equals(IronsShieldPoolAdapter.POOL) || event.source().getEntity() != actor) return;
            intents.add(event);
            leases.add(ShieldSuppressionService.acquireCommitted(event.getEntity(), SOURCE, 40,
                    event.pool(), Math.max(0f, event.before() - event.damage())));
        };
        NeoForge.EVENT_BUS.addListener(listener);
        NeoForge.EVENT_BUS.addListener(authorizeIntent);
        try {
            // These exact classes/signatures were verified against the installed 3.16.2 artifact.
            var shieldClass = Class.forName("io.redspace.ironsspellbooks.entity.spells.shield.ShieldEntity");
            var baseClass = Class.forName("io.redspace.ironsspellbooks.entity.spells.AbstractShieldEntity");
            shield = (Entity) shieldClass.getConstructor(Level.class, float.class).newInstance(helper.getLevel(), 100f);
            shield.setPos(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(4, 4, 4))));
            helper.getLevel().addFreshEntity(shield);
            helper.assertTrue(shield instanceof IronsShieldAccess, "Optional Iron shield mixin was not applied");
            var adapter = IronsShieldPoolAdapter.INSTANCE;
            var parts = (PartEntity<?>[]) shieldClass.getMethod("getParts").invoke(shield);
            helper.assertTrue(parts.length == 25 && adapter.canonicalSubject(parts[0]) == shield,
                    "Real multipart shield was not resolved to its one storage pool");
            var source = actor.damageSources().mobAttack(actor);
            parts[0].hurtServer(helper.getLevel(), source, 17f);
            helper.assertTrue(receipts.size() == 1 && receipts.getFirst().before() == 100f
                            && receipts.getFirst().remaining() == 83f && adapter.current(shield) == 83f,
                    "Real shield damage did not publish one attributed 100 -> 83 receipt");
            baseClass.getMethod("setHealth", float.class).invoke(shield, 300f);
            helper.assertTrue(adapter.current(shield) == 83f, "Real shield setter bypassed the ceiling");
            shieldClass.getMethod("takeDamage", DamageSource.class, float.class, Vec3.class)
                    .invoke(shield, source, 8f, null);
            helper.assertTrue(receipts.size() == 2 && adapter.current(shield) == 75f,
                    "Second committed hit failed to lower the shield ceiling");
            var storageField = baseClass.getDeclaredField("DATA_HEALTH_ID");
            storageField.setAccessible(true);
            var storage = (EntityDataAccessor<Float>) storageField.get(null);
            shield.getEntityData().set(storage, 999f);
            helper.assertTrue((float) baseClass.getMethod("getHealth").invoke(shield) == 75f,
                    "Direct synced-data replenishment escaped the shield getter ceiling");
            baseClass.getMethod("setHealth", float.class).invoke(shield, Float.NaN);
            helper.assertTrue(adapter.current(shield) == 75f, "Non-finite shield setter escaped the ceiling");
            baseClass.getMethod("setHealth", float.class).invoke(shield, 55f);
            baseClass.getMethod("setHealth", float.class).invoke(shield, 95f);
            helper.assertTrue(adapter.current(shield) == 55f,
                    "A direct committed shield reduction did not lower the replenishment ceiling");
            shield.setInvulnerable(true);
            shieldClass.getMethod("takeDamage", DamageSource.class, float.class, Vec3.class)
                    .invoke(shield, source, 10f, null);
            helper.assertTrue(adapter.current(shield) == 45f && receipts.size() == 2 && intents.size() == 3,
                    "A refused original shield write did not settle the authorized expected damage exactly once");
            shield.setInvulnerable(false);
            helper.assertTrue(actor.getHealth() == actorHealth, "Shield-only settlement changed the actor's health");
            leases.forEach(ShieldSuppressionLease::close);
            baseClass.getMethod("setHealth", float.class).invoke(shield, 100f);
            helper.assertTrue(adapter.current(shield) == 100f, "Closing suppression did not unlock the real shield pool");
            shieldClass.getMethod("takeDamage", DamageSource.class, float.class, Vec3.class)
                    .invoke(shield, source, 150f, null);
            helper.assertTrue(adapter.current(shield) == 0f
                            && (float) baseClass.getMethod("getHealth").invoke(shield) == 0f
                            && receipts.size() == 3 && intents.size() == 4,
                    "Real negative overkill storage was not settled as one depleted shield pool");
            baseClass.getMethod("setHealth", float.class).invoke(shield, 100f);
            helper.assertTrue(adapter.current(shield) == 0f, "A depleted suppressed shield refilled before its removal tick");
            shield.tick();
            helper.assertTrue(shield.isRemoved(), "A depleted real Iron shield did not destroy itself");
            AcademyCraft.LOGGER.info("IRONS_SHIELD_GAME_TEST_PASSED real_class={} parts={} receipts={} intents={}",
                    shield.getClass().getName(), parts.length, receipts.size(), intents.size());
            helper.succeed();
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Installed Iron's Spellbooks shield API changed", error);
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
            NeoForge.EVENT_BUS.unregister(authorizeIntent);
            leases.forEach(ShieldSuppressionLease::close);
            if (shield != null) shield.discard();
            actor.discard();
        }
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);
        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) { super(info); }
        @Override public void run(GameTestHelper helper) { verify(helper); }
        @Override public MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected MutableComponent typeDescription() { return Component.literal("Real Iron shield pool and multipart damage"); }
    }
}
