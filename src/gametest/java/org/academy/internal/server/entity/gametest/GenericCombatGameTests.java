package org.academy.internal.server.entity.gametest;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.damage.DamageComposition;
import org.academy.api.server.damage.ShieldDamageCommitEvent;
import org.academy.api.server.entity.AnalyzedShieldPools;
import org.academy.api.server.entity.ShieldSuppressionLease;
import org.academy.api.server.entity.ShieldSuppressionService;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorProjectileCollisionPolicy;
import org.jspecify.annotations.NonNull;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/** Real transformed-data and collision-path checks shared by GameTest and the graphical client. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class GenericCombatGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("generic_combat_function");
    private GenericCombatGameTests() {}

    @SubscribeEvent public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent public static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("generic_combat"),
                new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("generic_combat"), new Instance(new TestData<>(environment,
                Identifier.withDefaultNamespace("empty"), 80, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    public static void verify(ServerLevel level, BlockPos origin, boolean requireHydra) {
        verifyShield(level);
        var owner = EntityTypes.COW.create(level, EntitySpawnReason.COMMAND);
        check(owner != null, "Collision owner creation");
        owner.setNoAi(true);
        owner.setPos(Vec3.atBottomCenterOf(origin).add(-10, 8, 0));
        level.addFreshEntity(owner);
        try {
            verifyPair(level, origin, new UnsafeProjectile(level), new UnsafeProjectile(level), owner);
            var mortarType = BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.parse("twilightforest:hydra_mortar")).orElse(null);
            var hydraType = BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.parse("twilightforest:hydra")).orElse(null);
            if (mortarType == null || hydraType == null) {
                check(!requireHydra, "Real Twilight Forest Hydra and mortar are required");
                return;
            }
            var hydra = hydraType.create(level, EntitySpawnReason.COMMAND);
            check(hydra instanceof Mob, "Real Hydra creation");
            ((Mob) hydra).setNoAi(true);
            hydra.setPos(Vec3.atBottomCenterOf(origin).add(-20, 8, 0));
            level.addFreshEntity(hydra);
            try {
                verifyPair(level, origin, (Projectile) Objects.requireNonNull(mortarType.create(level, EntitySpawnReason.COMMAND)),
                        (Projectile) Objects.requireNonNull(mortarType.create(level, EntitySpawnReason.COMMAND)), hydra);
                AcademyCraft.LOGGER.info("GENERIC_COMBAT_HYDRA_PASSED owner={} mortar={}",
                        hydra.getClass().getName(), mortarType);
            } finally { hydra.discard(); }
        } finally { owner.discard(); }
        AcademyCraft.LOGGER.info("GENERIC_COMBAT_REGRESSION_PASSED");
    }

    private static void verifyShield(ServerLevel level) {
        var shield = new ShieldFixture(level);
        var leases = new ArrayList<ShieldSuppressionLease>();
        var receipts = new ArrayList<ShieldDamageCommitEvent>();
        Consumer<ShieldDamageCommitEvent> listener = event -> {
            if (event.getEntity() != shield || !event.pool().equals(AnalyzedShieldPools.POOL)) return;
            receipts.add(event);
            leases.add(ShieldSuppressionService.acquireCommitted(shield, TYPE, 60, event.pool(), event.remaining()));
        };
        NeoForge.EVENT_BUS.addListener(listener);
        try {
            check(AnalyzedShieldPools.ADAPTER.supports(shield), "Generic fixture discovery without an adapter registration");
            shield.store(100);
            check(DamageComposition.hurt(shield, level, level.damageSources().generic(), 17, 0), "Normal attack entry");
            check(receipts.size() == 1 && shield.remaining() == 83, "One committed 100 -> 83 shield receipt");
            shield.store(300);
            check(shield.remaining() == 83, "Synchronized storage ceiling");
            shield.getEntityData().set(ShieldFixture.RESOURCE, 999f);
            check(shield.remaining() == 83, "Direct synchronized write ceiling");
            try {
                var getItem = SynchedEntityData.class.getDeclaredMethod("getItem", EntityDataAccessor.class);
                getItem.setAccessible(true);
                @SuppressWarnings("unchecked")
                var item = (SynchedEntityData.DataItem<Float>) getItem.invoke(shield.getEntityData(), ShieldFixture.RESOURCE);
                item.setValue(999f);
                check(shield.remaining() == 83 && item.getValue() == 83, "Direct data-item write ceiling");
            } catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
            shield.store(Float.NaN);
            check(shield.remaining() == 83, "Non-finite write ceiling");
            shield.store(50);
            shield.store(90);
            check(shield.remaining() == 50, "Committed reduction tightens the ceiling");
            leases.forEach(ShieldSuppressionLease::close);
            shield.store(100);
            check(shield.remaining() == 100, "Release restores ordinary replenishment");
            DamageComposition.hurt(shield, level, level.damageSources().generic(), 150, 0);
            shield.store(100);
            check(shield.remaining() == 0, "Overkill depletion remains suppressed");
            shield.tick();
            check(shield.isRemoved(), "Analyzed depletion executes the original removal lifecycle");
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
            leases.forEach(ShieldSuppressionLease::close);
            shield.discard();
        }
    }

    private static void verifyPair(ServerLevel level, BlockPos origin, Projectile incoming, Projectile peer, Entity owner) {
        check(incoming != null && peer != null, "Projectile creation");
        var start = Vec3.atBottomCenterOf(origin).add(0, 8, 0);
        incoming.setPos(start);
        incoming.setOwner(owner);
        incoming.setNoGravity(true);
        incoming.setDeltaMovement(2, 0, 0);
        peer.setPos(start.add(1, 0, 0));
        peer.setNoGravity(true);
        level.addFreshEntity(incoming);
        level.addFreshEntity(peer);
        try {
            check(VectorProjectileCollisionPolicy.blocksUnsafeHit(incoming, peer), "Generic asymmetric-owner collision classification");
            try {
                var unsafeImpact = incoming.getClass().getDeclaredMethod("onHitEntity", EntityHitResult.class);
                unsafeImpact.setAccessible(true);
                try {
                    unsafeImpact.invoke(incoming, new EntityHitResult(peer));
                    throw new IllegalStateException("Regression fixture did not expose its original null-owner failure");
                } catch (InvocationTargetException expected) {
                    check(expected.getCause() instanceof NullPointerException, "Original impact failure must be the null-owner dereference");
                }
            } catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
            var scan = ProjectileUtil.getHitResultOnMoveVector(incoming, candidate -> true);
            check(!(scan instanceof EntityHitResult hit) || hit.getEntity() != peer,
                    "Common collision query rejects unsafe peers even with a permissive caller predicate");
            // This is the real ThrowableProjectile tick and canHitEntity route, including foreign overrides.
            incoming.tick();
            check(!incoming.isRemoved() && incoming.getX() > start.x + 1, "Unsafe peer collision is filtered before impact dispatch");
            peer.setOwner(owner);
            check(!VectorProjectileCollisionPolicy.blocksUnsafeHit(incoming, peer), "Owned-peer collisions retain their original handling");
            peer.setOwner(null);
            incoming.setOwner(null);
            check(!VectorProjectileCollisionPolicy.blocksUnsafeHit(incoming, peer), "Ownerless-source handling");
        } finally {
            incoming.discard();
            peer.discard();
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    public static final class ShieldFixture extends Entity {
        static final EntityDataAccessor<Float> RESOURCE = SynchedEntityData.defineId(ShieldFixture.class, EntityDataSerializers.FLOAT);
        ShieldFixture(Level level) { super(EntityTypes.INTERACTION, level); }
        float remaining() { return entityData.get(RESOURCE); }
        void store(float value) { entityData.set(RESOURCE, value); }
        @Override protected void defineSynchedData(SynchedEntityData.Builder builder) { builder.define(RESOURCE, 100f); }
        @Override public void tick() { if (remaining() <= 0) discard(); }
        @Override public boolean hurtServer(@NonNull ServerLevel level, @NonNull DamageSource source, float damage) {
            store(remaining() - damage);
            return true;
        }
        @Override protected void readAdditionalSaveData(@NonNull ValueInput input) {}
        @Override protected void addAdditionalSaveData(@NonNull ValueOutput output) {}
    }

    private static final class UnsafeProjectile extends ThrowableProjectile {
        UnsafeProjectile(Level level) { super(EntityTypes.SNOWBALL, level); }
        @Override protected void defineSynchedData(SynchedEntityData.@NonNull Builder builder) {}
        @Override protected void readAdditionalSaveData(@NonNull ValueInput input) {}
        @Override protected void addAdditionalSaveData(@NonNull ValueOutput output) {}
        @Override public boolean isPickable() { return true; }
        @Override protected boolean canHitEntity(@NonNull Entity candidate) {
            return candidate != getOwner() && candidate.isPickable();
        }
        @Override protected void onHitEntity(@NonNull EntityHitResult hit) {
            if (getOwner() != null && hit.getEntity() instanceof UnsafeProjectile peer) {
                check(peer.getOwner().is(getOwner()), "Fixture deliberately reproduces the owner dereference");
            }
        }
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);
        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) { super(info); }
        @Override public void run(GameTestHelper helper) {
            verify(helper.getLevel(), helper.absolutePos(BlockPos.ZERO), Boolean.getBoolean("academy.requireHydraRegression"));
            helper.succeed();
        }
        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("Generic shield and projectile regression"); }
    }
}
