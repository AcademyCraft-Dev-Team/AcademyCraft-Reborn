package org.academy.internal.common.world.entity.misaka.gametest;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.level.entity.EntityLookup;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import org.academy.AcademyCraft;
import org.academy.api.common.gametest.GameTestData;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.academy.internal.common.world.damagesource.CTAEntityActuallyHurt;
import org.academy.internal.common.world.entity.EntityTypes;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.entity.misaka.MisakaSisterRosterSync;
import org.academy.internal.common.world.entity.misaka.protection.MisakaTrackedEntityState;
import org.academy.internal.common.world.entity.misaka.protection.MisakaVitalState;
import org.academy.internal.server.damage.HealthLossGuards;
import org.academy.internal.server.misaka.MisakaLoadedSisterIndex;
import org.academy.internal.server.world.level.storage.MisakaSisterRoster;
import org.jspecify.annotations.Nullable;
import org.misaka.api.common.network.packet.S2CPacket;

import java.lang.reflect.Field;
import java.util.*;

@EventBusSubscriber
@GameTestHolder("academy")
public final class MisakaProtectionGameTests {
    private static @Nullable MisakaSisterEntity attackedDuringEvent;

    private MisakaProtectionGameTests() {}

    @GameTestGenerator
    public static Collection<TestFunction> gameTests() {
        return GameTestData.suite(MisakaProtectionGameTests::registerTests);
    }

    private static void registerTests(GameTestData.Suite event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("misaka_protection"));
        event.registerTest(AcademyCraft.academy("misaka_protection"), new Instance(GameTestData.of(environment, ResourceLocation.withDefaultNamespace("empty"), 160, 0, true,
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
        var id = LivingEntity.DATA_HEALTH_ID;
        for (float value : new float[]{0, 1, 8, 100, Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY}) {
            sister.setHealth(value);
            sister.getEntityData().set(id, value);
            near(helper, 20, sister.getHealth(), "unauthorized setter/data write " + value);
            helper.assertFalse(sister.isIncapacitated(), "unauthorized 1 HP must not trigger incap");
        }
        Objects.requireNonNull(sister.getAttribute(Attributes.MAX_HEALTH)).setBaseValue(0);
        near(helper, 20, sister.getMaxHealth(), "unauthorized maximum reduction");
        Objects.requireNonNull(sister.getAttribute(Attributes.MAX_HEALTH)).setBaseValue(100);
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
            helper.assertTrue(sister.hurt(sister.damageSources().generic(), 5), "ordinary damage accepted");
        } finally {
            attackedDuringEvent = null;
        }
        near(helper, 15, sister.getHealth(), "ordinary damage committed once");
        sister.heal(2);
        near(helper, 17, sister.getHealth(), "legitimate healing");
        var carrier = FakePlayerFactory.getMinecraft(helper.getLevel());
        carrier.moveTo(sister.position());
        helper.assertTrue(sister.startRiding(carrier, true), "Pick up before incapacitation");
        sister.invulnerableTime = 0;
        helper.assertTrue(sister.hurt(sister.damageSources().generic(), 100), "lethal damage accepted");
        near(helper, 1, sister.getHealth(), "lethal damage reaches floor");
        helper.assertTrue(sister.isIncapacitated(), "only accepted 1 HP enters incap");
        helper.assertFalse(sister.isPassenger() || carrier.hasPassenger(sister), "Incapacitation releases the passenger");
        helper.assertTrue(sister.isAlive(), "downed sister is alive");
        helper.assertFalse(sister.isDeadOrDying(), "downed sister is not dead");
    }

    private static void unrelatedAttributes(GameTestHelper helper) {
        var cow = helper.spawn(EntityType.COW, 7, 2, 2);
        cow.setNoAi(true);
        var sister = spawn(helper, 9);
        var modifier = new AttributeModifier(AcademyCraft.academy("misaka_attribute_regression"),
                0.05, AttributeModifier.Operation.ADD_VALUE);
        for (var attribute : List.of(Objects.requireNonNull(cow.getAttribute(Attributes.MOVEMENT_SPEED)),
                Objects.requireNonNull(cow.getAttribute(Attributes.MAX_HEALTH)), Objects.requireNonNull(sister.getAttribute(Attributes.MOVEMENT_SPEED)),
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
        helper.assertFalse(MisakaVitalState.beforeAttributeMutation(Objects.requireNonNull(sister.getAttribute(Attributes.MAX_HEALTH))),
                "Protected maximum health still requires the attribute hook");
    }

    @SubscribeEvent
    private static void corruptDuringDamage(LivingDamageEvent.Pre event) {
        if (attackedDuringEvent == null || event.getEntity() != attackedDuringEvent) return;
        var sister = attackedDuringEvent;
        sister.setHealth(1);
        Objects.requireNonNull(sister.getAttribute(Attributes.MAX_HEALTH)).setBaseValue(1);
        sister.dead = true;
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
        var restored = EntityTypes.MISAKA_SISTER.get().create(helper.getLevel());
        if (restored == null) {
            throw new GameTestAssertException("dimension replacement factory");
        }
        restored.restoreFrom(sister);
        near(helper, 10, restored.getHealth(), "save and restore preserve accepted health without an implicit heal");
        helper.assertFalse(restored.isIncapacitated(), "saved recovered state remains recovered");
    }

    private static void identityAndState(GameTestHelper helper, MisakaSisterEntity sister) {
        var identity = Objects.requireNonNull(sister.getMisakaUuid(), "Admitted sister lacks roster identity");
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

    private static void tracking(GameTestHelper helper, MisakaSisterEntity sister) {
        var level = helper.getLevel();
        var profile = new GameProfile(UUID.randomUUID(), "tracking-test");
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = GameTestData.connect(connection);
        new ServerGamePacketListenerImpl(level.getServer(), connection, player, cookie);
        try {
            var tracker = level.getChunkSource().chunkMap.entityMap.get(sister.getId());
            var observers = ((MisakaTrackedEntityState) tracker).academy$seenBy();
            player.setPos(sister.position());
            player.setChunkTrackingView(ChunkTrackingView.of(sister.chunkPosition(), 6));
            tracker.updatePlayer(player);
            helper.assertTrue(observers.contains(player.connection), "A visible sister must start tracking");
            tracker.removePlayer(player);
            helper.assertTrue(observers.contains(player.connection), "Direct removal must keep a visible sister tracked");
            player.setPos(sister.position().add(1500, 0, 1500));
            tracker.updatePlayer(player);
            helper.assertFalse(observers.contains(player.connection), "Leaving tracking range must end tracking");
            player.setPos(sister.position());
            tracker.updatePlayer(player);
            helper.assertTrue(observers.contains(player.connection), "Returning to range must restart tracking");
            player.setChunkTrackingView(ChunkTrackingView.EMPTY);
            tracker.updatePlayer(player);
            helper.assertFalse(observers.contains(player.connection), "Dropping the chunk must end tracking");
            var removals = channel.outboundMessages().stream()
                    .filter(ClientboundBundlePacket.class::isInstance)
                    .map(ClientboundBundlePacket.class::cast)
                    .filter(bundle -> {
                        Iterator<?> packets = bundle.subPackets().iterator();
                        return packets.hasNext() && packets.next() instanceof S2CPacket && packets.hasNext()
                                && packets.next() instanceof ClientboundRemoveEntitiesPacket removal
                                && removal.getEntityIds().contains(sister.getId());
                    }).count();
            helper.assertTrue(removals == 2, "Each tracking stop must announce removal before the vanilla packet");
        } finally {
            channel.finishAndReleaseAll();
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
        sister.kill();
        sister.die(sister.damageSources().genericKill());
        assertActive(helper, sister, "discard/kill/die");
        near(helper, 20, sister.getHealth(), "death API cannot consume health");
        helper.assertFalse(sister.isIncapacitated(), "death API cannot cause incap");

        sister.dead = true;
        sister.deathTime = 100;
        sister.removalReason = Entity.RemovalReason.CHANGED_DIMENSION;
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

        var manager = helper.getLevel().entityManager;
        var sections = manager.sectionStorage;
        var section = sections.getSection(SectionPos.asLong(sister.blockPosition()));
        if (section == null) {
            throw new GameTestAssertException("registered section");
        }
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
        for (var type = owner; type != null; type = type.getSuperclass()) {
            try { return type.getDeclaredField(name); } catch (NoSuchFieldException ignored) {}
        }
        throw new NoSuchFieldException(owner.getName() + "." + name);
    }

    private static void near(GameTestHelper helper, float expected, float actual, String reason) {
        helper.assertTrue(Float.isFinite(actual) && Math.abs(expected - actual) < 0.001f,
                reason + ": expected=" + expected + ", actual=" + actual);
    }

    private static final class Instance extends GameTestData.Instance {

        private Instance(GameTestData info) { super(info); }

        @Override
        public void run(GameTestHelper helper) {
            unrelatedAttributes(helper);
            health(helper, spawn(helper, 1));
            trueDamage(helper, spawn(helper, 3));
            var stable = spawn(helper, 5);
            tracking(helper, stable);
            identityAndState(helper, stable);
            lifecycle(helper, stable);
            helper.runAfterDelay(3, () -> {
                assertActive(helper, stable, "independent maintenance");
                helper.assertFalse(stable.dead, "raw dead flag repaired");
                helper.assertTrue(stable.deathTime == 0, "raw death timer repaired");
                helper.assertTrue(stable.removalReason == null, "raw removal repaired");
                helper.succeed();
            });
        }

    }
}
