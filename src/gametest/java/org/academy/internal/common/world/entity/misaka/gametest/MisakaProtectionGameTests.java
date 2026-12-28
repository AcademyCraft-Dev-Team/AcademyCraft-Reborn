package org.academy.internal.common.world.entity.misaka.gametest;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.level.entity.EntityLookup;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.damage.HealthLossGuards;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.academy.internal.common.world.damagesource.CTAEntityActuallyHurt;
import org.academy.internal.common.world.entity.EntityTypes;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.entity.misaka.MisakaSisterRosterSync;
import org.academy.internal.common.world.entity.misaka.protection.MisakaVitalState;
import org.academy.internal.server.misaka.MisakaLoadedSisterIndex;
import org.academy.internal.server.world.level.storage.MisakaSisterRoster;
import org.academy.mixin.common.EntityStateAccessor;
import org.academy.mixin.common.LivingEntityDamageInvoker;
import org.academy.mixin.common.LivingHealthDataAccessor;
import org.academy.mixin.common.PersistentEntitySectionManagerAccessor;
import org.academy.mixin.common.ServerLevelEntityManagerAccessor;
import org.jspecify.annotations.NonNull;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.academy.internal.common.entitycontrol.GameTestAttributes.requireAttribute;

/** Real mapped methods, backing fields, callbacks and collection views; no privileged test bypass. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class MisakaProtectionGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("misaka_protection_function");
    private static MisakaSisterEntity attackedDuringEvent;

    private MisakaProtectionGameTests() {}

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("misaka_protection"),
                new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("misaka_protection"), new Instance(new TestData<>(
                environment, Identifier.withDefaultNamespace("empty"), 160, 0, true,
                Rotation.NONE, false, 1, 1, false, 32)));
    }

    private static MisakaSisterEntity spawn(GameTestHelper helper, int x) {
        var sister = helper.spawn(EntityTypes.MISAKA_SISTER.get(), x, 2, 2);
        sister.setNoAi(true);
        sister.setNoGravity(true);
        near(helper, 20, sister.getHealth(), "initial health");
        near(helper, 20, sister.getMaxHealth(), "initial maximum");
        return sister;
    }

    private static void health(GameTestHelper helper, MisakaSisterEntity sister) {
        var id = LivingHealthDataAccessor.academy$healthAccessor();
        for (float value : new float[]{0, 1, 8, 100, Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY}) {
            sister.setHealth(value);
            sister.getEntityData().set(id, value);
            near(helper, 20, sister.getHealth(), "unauthorized setter/data write " + value);
            helper.assertFalse(sister.isIncapacitated(), "unauthorized 1 HP must not trigger incap");
        }
        sister.getAttribute(Attributes.MAX_HEALTH).setBaseValue(0);
        near(helper, 20, sister.getMaxHealth(), "unauthorized maximum reduction");
        sister.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        near(helper, 20, sister.getMaxHealth(), "unauthorized maximum increase");
        sister.addEffect(new MobEffectInstance(MobEffects.HEALTH_BOOST, 200, 0));
        near(helper, 24, sister.getMaxHealth(), "legitimate maximum-health effect");
        sister.heal(4);
        near(helper, 24, sister.getHealth(), "healing after legitimate maximum increase");
        sister.removeEffect(MobEffects.HEALTH_BOOST);
        near(helper, 20, sister.getMaxHealth(), "legitimate effect removal");
        near(helper, 20, sister.getHealth(), "maximum reduction and current health commit together");

        var items = (Object[]) field(sister.getEntityData(), "itemsById");
        write(items[id.id()], "value", Float.NaN);
        near(helper, 20, sister.getHealth(), "raw reflected storage cannot replace the ledger");
        MisakaVitalState.maintain(sister);
        near(helper, 20, sister.getEntityData().get(id), "raw storage is repaired");
        write(items[id.id()], "value", "invalid health storage");
        near(helper, 20, sister.getHealth(), "invalid raw type cannot break the protected getter");
        MisakaVitalState.maintain(sister);
        near(helper, 20, sister.getEntityData().get(id), "invalid raw type is repaired");

        attackedDuringEvent = sister;
        try {
            helper.assertTrue(sister.hurtServer(helper.getLevel(), sister.damageSources().generic(), 5), "ordinary damage accepted");
        } finally {
            attackedDuringEvent = null;
        }
        near(helper, 15, sister.getHealth(), "ordinary damage committed once");
        sister.heal(2);
        near(helper, 17, sister.getHealth(), "legitimate healing");
        var carrier = FakePlayerFactory.getMinecraft(helper.getLevel());
        carrier.snapTo(sister.position());
        helper.assertTrue(sister.startRiding(carrier, true, true), "Pick up before incapacitation");
        sister.invulnerableTime = 0;
        helper.assertTrue(sister.hurtServer(helper.getLevel(), sister.damageSources().generic(), 100), "lethal damage accepted");
        near(helper, 1, sister.getHealth(), "lethal damage reaches floor");
        helper.assertTrue(sister.isIncapacitated(), "only accepted 1 HP enters incap");
        helper.assertFalse(sister.isPassenger() || carrier.hasPassenger(sister), "Incapacitation releases the passenger");
        helper.assertTrue(sister.isAlive(), "downed sister is alive");
        helper.assertFalse(sister.isDeadOrDying(), "downed sister is not dead");
    }

    private static void unrelatedAttributes(GameTestHelper helper) {
        var cow = helper.spawn(net.minecraft.world.entity.EntityTypes.COW, 7, 2, 2);
        cow.setNoAi(true);
        var sister = spawn(helper, 9);
        var modifier = new AttributeModifier(AcademyCraft.academy("misaka_attribute_regression"),
                0.05, AttributeModifier.Operation.ADD_VALUE);
        for (var attribute : List.of(requireAttribute(cow, Attributes.MOVEMENT_SPEED),
                requireAttribute(cow, Attributes.MAX_HEALTH), requireAttribute(sister, Attributes.MOVEMENT_SPEED),
                new AttributeInstance(Attributes.MAX_HEALTH, ignored -> {}))) {
            helper.assertTrue(MisakaVitalState.beforeAttributeMutation(attribute),
                    "Unprotected attributes need no authenticated caller");
            double initial = attribute.getValue();
            for (int i = 0; i < 1000; i++) {
                attribute.addTransientModifier(modifier);
                helper.assertTrue(attribute.removeModifier(modifier.id()), "Movement-style modifier removal succeeds");
                helper.assertFalse(attribute.removeModifier(modifier.id()), "Absent modifier removal stays false");
            }
            helper.assertTrue(attribute.getValue() == initial, "Repeated modifiers preserve the initial value");
        }
        helper.assertFalse(MisakaVitalState.beforeAttributeMutation(sister.getAttribute(Attributes.MAX_HEALTH)),
                "Protected maximum health still requires the attribute hook");
    }

    @SubscribeEvent
    private static void corruptDuringDamage(LivingDamageEvent.Pre event) {
        if (attackedDuringEvent == null || event.getEntity() != attackedDuringEvent) return;
        var sister = attackedDuringEvent;
        sister.setHealth(1);
        requireAttribute(sister, Attributes.MAX_HEALTH).setBaseValue(1);
        ((LivingEntityDamageInvoker) sister).academy$setDead(true);
        sister.deathTime = 100;
        sister.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
    }

    private static void trueDamage(GameTestHelper helper, MisakaSisterEntity sister) {
        helper.assertFalse(MisakaVitalState.trueDamage(sister, sister.damageSources().generic(), 1),
                "direct vital true-damage submission has no engine permit");
        helper.assertFalse(Objects.requireNonNull(HealthLossGuards.maintenance(sister,
                        () -> EntityControlApi.forceSetTrueHealth(sister, 1))),
                "resource maintenance is not health authorization");
        try {
            var writer = CTAEntityActuallyHurt.class.getDeclaredMethod("apply", ServerLevel.class,
                    DamageSource.class, float.class);
            writer.setAccessible(true);
            helper.assertFalse((boolean) writer.invoke(new CTAEntityActuallyHurt(sister), helper.getLevel(),
                    sister.damageSources().generic(), 100.0f), "reflection cannot skip true-damage reduction pipeline");
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
        near(helper, 20, sister.getHealth(), "rejected true-health entry points preserve the accepted snapshot");
        helper.assertTrue(new CTAEntityActuallyHurt(sister).actuallyHurt(sister.damageSources().generic(), 100, true),
                "verified true damage must not reject a lethal hit because of the floor");
        near(helper, 1, sister.getHealth(), "true damage floor");
        helper.assertTrue(sister.isIncapacitated(), "true damage incap");
        var server = helper.getLevel().getServer();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack()
                        .withLevel(helper.getLevel()).withSuppressedOutput(),
                "academy misaka recover " + sister.getSerial());
        near(helper, 10, sister.getHealth(), "command recovery commits half maximum");
        helper.assertFalse(sister.isIncapacitated(), "committed recovery leaves incap");
        helper.assertFalse(sister.rosterRecord().orElseThrow().incapacitated, "recovery syncs the roster");
        var restored = EntityTypes.MISAKA_SISTER.get().create(helper.getLevel(), EntitySpawnReason.DIMENSION_TRAVEL);
        if (restored == null) throw helper.assertionException(Component.literal("dimension replacement factory"));
        restored.restoreFrom(sister);
        near(helper, 10, restored.getHealth(), "save and restore preserve accepted health without an implicit heal");
        helper.assertFalse(restored.isIncapacitated(), "saved recovered state remains recovered");
    }

    private static void identityAndState(GameTestHelper helper, MisakaSisterEntity sister) {
        var identity = sister.getMisakaUuid();
        if (identity == null) throw helper.assertionException(Component.literal("Admitted sister lacks roster identity"));
        int serial = sister.getSerial();
        var record = sister.rosterRecord().orElseThrow();
        var roster = MisakaSisterRoster.get(helper.getLevel().getServer());
        var other = roster.all().stream().filter(candidate -> !candidate.misakaUuid.equals(identity)).findFirst().orElseThrow();
        sister.bindToRecord(other);
        MisakaSisterRosterSync.syncFromRecord(sister, other);
        helper.assertTrue(identity.equals(sister.getMisakaUuid()) && serial == sister.getSerial(),
                "public bind and sync cannot replace admitted roster identity");
        helper.assertTrue(sister.rosterRecord().orElseThrow() == record, "roster lookup retains original identity");
        record.incapacitated = true;
        MisakaSisterRosterSync.syncFromRecord(sister, record);
        helper.assertFalse(sister.isIncapacitated(), "raw roster incap cannot replace the health state");
        try {
            var serialField = MisakaSisterEntity.class.getDeclaredField("SERIAL");
            var incapField = MisakaSisterEntity.class.getDeclaredField("INCAPACITATED");
            serialField.setAccessible(true);
            incapField.setAccessible(true);
            var serialKey = (EntityDataAccessor<?>) serialField.get(null);
            var incapKey = (EntityDataAccessor<?>) incapField.get(null);
            var items = (Object[]) field(sister.getEntityData(), "itemsById");
            write(items[serialKey.id()], "value", "invalid serial");
            write(items[incapKey.id()], "value", "invalid incap");
            write(sister, "misakaUuid", other.misakaUuid);
            write(sister, "pendingSerial", other.serial);
            helper.assertTrue(serial == sister.getSerial() && identity.equals(sister.getMisakaUuid()),
                    "raw identity corruption cannot redirect lookups");
            helper.assertFalse(sister.isIncapacitated(), "invalid raw incap type is isolated");
            sister.getName();
            MisakaVitalState.maintain(sister);
            helper.assertTrue(Integer.valueOf(serial).equals(sister.getEntityData().get(serialKey)), "serial mirror repaired");
            helper.assertTrue(Boolean.FALSE.equals(sister.getEntityData().get(incapKey)), "incap mirror repaired");
            helper.assertTrue(identity.equals(field(sister, "misakaUuid")), "raw roster UUID repaired");
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    private static void lifecycle(GameTestHelper helper, MisakaSisterEntity sister) {
        for (var reason : Entity.RemovalReason.values()) {
            sister.remove(reason);
            assertActive(helper, sister, "direct remove " + reason);
            sister.setRemoved(reason);
            assertActive(helper, sister, "direct setRemoved " + reason);
        }
        sister.discard();
        sister.kill(helper.getLevel());
        sister.die(sister.damageSources().genericKill());
        assertActive(helper, sister, "discard/kill/die");
        near(helper, 20, sister.getHealth(), "death API cannot consume health");
        helper.assertFalse(sister.isIncapacitated(), "death API cannot cause incap");

        ((LivingEntityDamageInvoker) sister).academy$setDead(true);
        sister.deathTime = 100;
        ((EntityStateAccessor) sister).academy$setRemovalReason(Entity.RemovalReason.CHANGED_DIMENSION);
        helper.assertTrue(sister.isAlive(), "corrupt raw death/removal cannot alter alive");
        helper.assertFalse(sister.isDeadOrDying(), "corrupt raw death cannot alter dying");
        helper.assertFalse(sister.isRemoved(), "forged raw lifecycle reason cannot alter removed");
        helper.assertTrue(sister.getRemovalReason() == null, "forged raw reason is hidden");
        helper.assertTrue(sister.shouldBeSaved(), "forged removal reason cannot suppress persistence");
        MisakaVitalState.maintain(sister);

        var callback = (EntityInLevelCallback) field(sister, "levelCallback");
        callback.onRemove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        assertActive(helper, sister, "direct callback");
        sister.setLevelCallback(EntityInLevelCallback.NULL);
        helper.assertTrue(field(sister, "levelCallback") == callback, "foreign callback replacement rejected");

        var manager = ((ServerLevelEntityManagerAccessor) helper.getLevel()).academy$getEntityManager();
        @SuppressWarnings("unchecked")
        var sections = ((PersistentEntitySectionManagerAccessor<Entity>) manager).academy$getSectionStorage();
        var section = sections.getSection(SectionPos.asLong(sister.blockPosition()));
        if (section == null) throw helper.assertionException(Component.literal("registered section"));
        section.remove(sister);
        helper.assertTrue(section.getEntities().anyMatch(entity -> entity == sister), "section deletion rejected");
        @SuppressWarnings("unchecked")
        var lookup = (EntityLookup<Entity>) field(manager, "visibleEntityStorage");
        lookup.remove(sister);
        assertActive(helper, sister, "lookup deletion");
        var byUuid = (Map<?, ?>) field(lookup, "byUuid");
        byUuid.remove(sister.getUUID());
        byUuid.values().remove(sister);
        byUuid.entrySet().removeIf(entry -> entry.getValue() == sister);
        var iterator = byUuid.values().iterator();
        while (iterator.hasNext()) if (iterator.next() == sister) iterator.remove();
        assertActive(helper, sister, "map view/iterator deletion");
        MisakaLoadedSisterIndex.remove(sister);
        helper.assertTrue(MisakaLoadedSisterIndex.getBySerial(sister.getSerial()) == sister,
                "custom index deletion rejected");
    }

    private static void assertActive(GameTestHelper helper, MisakaSisterEntity sister, String operation) {
        helper.assertFalse(sister.isRemoved(), operation + " must be rejected");
        helper.assertTrue(helper.getLevel().getEntity(sister.getUUID()) == sister, operation + " preserves UUID index");
        helper.assertTrue(helper.getLevel().getEntity(sister.getId()) == sister, operation + " preserves numeric index");
    }

    private static Object field(Object target, String name) {
        try {
            var field = declaredField(target.getClass(), name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    private static void write(Object target, String name, Object value) {
        try {
            var field = declaredField(target.getClass(), name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    private static Field declaredField(Class<?> owner, String name) throws NoSuchFieldException {
        Objects.requireNonNull(owner, "owner");
        for (var type = owner; type != null; type = type.getSuperclass()) {
            try { return type.getDeclaredField(name); } catch (NoSuchFieldException ignored) {}
        }
        throw new NoSuchFieldException(owner.getName() + "." + name);
    }

    private static void near(GameTestHelper helper, float expected, float actual, String reason) {
        helper.assertTrue(Float.isFinite(actual) && Math.abs(expected - actual) < 0.001f,
                reason + ": expected=" + expected + ", actual=" + actual);
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);

        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) { super(info); }

        @Override
        public void run(@NonNull GameTestHelper helper) {
            unrelatedAttributes(helper);
            health(helper, spawn(helper, 1));
            trueDamage(helper, spawn(helper, 3));
            var stable = spawn(helper, 5);
            identityAndState(helper, stable);
            lifecycle(helper, stable);
            helper.runAfterDelay(3, () -> {
                assertActive(helper, stable, "independent maintenance");
                helper.assertFalse(((LivingEntityDamageInvoker) stable).academy$isDead(), "raw dead flag repaired");
                helper.assertTrue(stable.deathTime == 0, "raw death timer repaired");
                helper.assertTrue(((EntityStateAccessor) stable).academy$getRemovalReason() == null, "raw removal repaired");
                helper.succeed();
            });
        }

        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("Misaka survival protection"); }
    }
}
