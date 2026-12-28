package org.academy.internal.server.entity.gametest;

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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.damage.DamageComposition;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.damage.HealthDamageObservations;
import org.academy.api.server.entity.EntityDeathService;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv5.CrossingTheAbyss;
import org.academy.internal.common.ability.program.CapturedProgramPlayer;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;
import org.academy.internal.server.entity.EntityDeathRuntime;
import org.academy.mixin.common.LivingEntityDamageInvoker;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import static org.academy.internal.common.entitycontrol.GameTestAttributes.requireAttribute;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class DamageCompletionGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("damage_completion_function");

    private DamageCompletionGameTests() {}

    @SubscribeEvent
    public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> CompletionTest.CODEC);
    }

    @SubscribeEvent
    public static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(TYPE, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("damage_completion"), new CompletionTest(new TestData<>(environment,
                Identifier.withDefaultNamespace("empty"), 100, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    /** Retained through the client/server animation window, then explicitly released. */
    public static Fixture verify(ServerPlayer player) {
        var fixture = prepare(player);
        try {
            damage(fixture);
            fixture.verifyOwnedNativeDeath();
            return fixture;
        } catch (RuntimeException | Error failure) {
            fixture.close();
            throw failure;
        }
    }

    /** Client probes wait for tracking admission before triggering the same damage cases. */
    public static Fixture prepare(ServerPlayer player) {
        var fixture = new Fixture(player);
        try {
            var system = AbilitySystemServer.getSystem(player);
            system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.ACCELERATOR.get());
            system.setPlayerLevel(player.getUUID(), 5);
            system.setPlayerBaseMaxCP(player.getUUID(), 1000);
            system.setPlayerAvailableCP(player.getUUID(), 1000);
            var skill = Skills.CROSSING_THE_ABYSS.get();
            system.addPlayerSkill(player, skill.getKeyString());
            if (!skill.isEnabled(player)) system.toggleSkill(player.getUUID(), skill.getKeyString());
            player.setData(AttachmentTypes.CROSSING_THE_ABYSS_ACTIVE.get(), true);
            fixture.spawn(false, new Vec3(2, 0, 2));
            fixture.spawn(true, new Vec3(4, 0, 2));
            fixture.spawn(false, new Vec3(6, 0, 2));
            fixture.spawn(false, new Vec3(8, 0, 2));
            fixture.spawn(false, new Vec3(10, 0, 2));
            fixture.spawn(true, new Vec3(12, 0, 2));
            fixture.spawn(false, new Vec3(2, 0, 4));
            return fixture;
        } catch (RuntimeException | Error failure) {
            fixture.close();
            throw failure;
        }
    }

    public static void damage(Fixture fixture) {
        var player = fixture.player;
        var melee = player.damageSources().playerAttack(player);
        var surviving = fixture.targets.getFirst();
        surviving.rewriteCompletion = true;
        require(DamageComposition.hurt(surviving, player.level(), melee, 5, 0), "Projection must accept the hit");
        require(surviving.getHealth() == 35 && surviving.hurtTime > 0, "Projected loss must publish hurt state");
        require(surviving.postCalls == 1 && surviving.declaredHealth == 35 && surviving.declaredDamage == 5,
                "Damage declaration must follow the accepted health write exactly once");
        require(surviving.getLastDamageSource() == melee && surviving.getLastHurtByMob() == player,
                "Projected damage must retain vanilla attribution");

        var lethal = fixture.targets.get(1);
        lethal.throwDamageCallback = true;
        require(DamageComposition.hurt(lethal, player.level(), melee, 50, 0), "Lethal projection must commit");
        fixture.verifyDeath(lethal, melee);

        var custom = fixture.targets.get(2);
        custom.throwDamageCallback = true;
        var customSource = SkillDamageSource.of(player, Skills.WHITE_WING.get(), DamageTypes.CTA);
        require(SkillDamageUtil.applyVerifiedTrueHealth(custom, customSource, 50), "Custom lethal damage must commit");
        fixture.verifyDeath(custom, customSource);

        var ordinaryLethal = fixture.targets.get(3);
        require(DamageComposition.hurt(ordinaryLethal, player.level(), melee, 50, 0), "Ordinary lethal damage must commit");
        fixture.verifyDeath(ordinaryLethal, melee);

        var nested = fixture.targets.get(4);
        nested.nestedDamage = true;
        require(DamageComposition.hurt(nested, player.level(), melee, 5, 0), "Outer nested damage must commit");
        require(nested.getHealth() == 28 && nested.postCalls == 2 && nested.hurtNotifications == 2
                        && nested.damageReceipts.contains(5.0f) && nested.damageReceipts.contains(7.0f),
                "A completion callback's nested hit must retain separate damage receipts");

        var projected = fixture.targets.get(5);
        require(DamageComposition.hurt(projected, player.level(), melee, 5, 0)
                        && projected.getHealth() == 35 && projected.hurtTime > 0
                        && projected.postCalls == 1 && projected.declaredDamage == 5,
                "A refused ordinary hurt path must publish the accepted projected loss and its hurt state");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    public static final class Fixture implements AutoCloseable {
        private final ServerPlayer player;
        private final List<CompletionCow> targets = new ArrayList<>();
        private final Consumer<LivingDamageEvent.Post> damage = event -> {
            if (!(event.getEntity() instanceof CompletionCow cow) || !targets.contains(cow)) return;
            cow.postCalls++;
            cow.declaredHealth = cow.getHealth();
            cow.declaredDamage = event.getHealthDamage();
            cow.damageReceipts.add(event.getHealthDamage());
            cow.damageSource = event.getSource();
            if (cow.throwDamageCallback) throw new IllegalStateException("Expected damage notification failure");
        };
        private final Consumer<LivingDeathEvent> death = event -> {
            if (!(event.getEntity() instanceof CompletionCow cow) || !targets.contains(cow)) return;
            cow.deathEvents++;
            cow.deathSource = event.getSource();
            cow.declaredDead = ((LivingEntityDamageInvoker) (Object) cow).academy$isDead() && cow.lootCalls == 1;
            cow.duplicateKillDeclaration = HealthDamageObservations
                    .claimSkillKillNotification(cow);
            event.setCanceled(true);
            cow.setHealth(40);
            EntityDeathService.completeLethalDamage(
                    (ServerLevel) cow.level(), cow, event.getSource());
            throw new IllegalStateException("Expected death notification failure");
        };

        private Fixture(ServerPlayer player) {
            this.player = player;
            NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, damage);
            NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, true, LivingDeathEvent.class, death);
        }

        private void spawn(boolean refuseHurt, Vec3 offset) {
            var cow = new CompletionCow(player.level(), refuseHurt);
            cow.setNoAi(true);
            cow.setNoGravity(true);
            requireAttribute(cow, Attributes.MAX_HEALTH).setBaseValue(40);
            cow.setHealth(40);
            cow.setPos(player.position().add(offset));
            require(player.level().addFreshEntity(cow), "Completion fixture admission failed");
            targets.add(cow);
        }

        private void verifyDeath(CompletionCow cow, DamageSource source) {
            require(cow.getHealth() == 0 && !cow.isAlive() && !cow.isRemoved()
                            && EntityDeathRuntime.isLethal(cow),
                    "Notification failures must preserve the committed death and its animation window");
            require(cow.deathEvents == 1 && cow.deathCalls == 1 && cow.lootCalls == 1 && cow.declaredDead,
                    "Death receipt must follow death and loot exactly once");
            require(!cow.duplicateKillDeclaration, "Completed skill kill notification must be claimed exactly once");
            require(cow.deathSource == source && cow.damageSource == source && source.getEntity() == player,
                    "Generic damage/death receipts must preserve the original source and killer");
            require(cow.postCalls == 1 && cow.declaredHealth == 0 && cow.declaredDamage == 40,
                    "Lethal damage declaration must report the actual committed health loss");
            require(cow.hurtNotifications == 1, "Damage completion callback must execute exactly once");
        }

        public int survivingId() { return targets.get(5).getId(); }
        public int lethalId() { return targets.get(1).getId(); }

        private void verifyOwnedNativeDeath() {
            CrossingTheAbyss.Server.forceDeactivate(player);
            var target = targets.get(6);
            var source = SkillDamageSource.of(player, Skills.ARC_GENERATE.get(), DamageTypes.ELECTRO_DAMAGE);
            require(DamageComposition.hurt(target, player.level(), source, 50, 0),
                    "Owned ordinary damage must complete its native death path");
            verifyDeath(target, source);
        }

        public void verifyCleanup() {
            for (var cow : targets) {
                if (cow.getHealth() == 0) require(cow.isRemoved()
                                && player.level().getEntity(cow.getUUID()) == null,
                        "Death animation window must finish with index cleanup");
            }
        }

        @Override public void close() {
            NeoForge.EVENT_BUS.unregister(damage);
            NeoForge.EVENT_BUS.unregister(death);
            CrossingTheAbyss.Server.forceDeactivate(player);
            targets.forEach(Cow::discard);
        }
    }

    private static final class CompletionCow extends Cow {
        private final boolean refuseHurt;
        private boolean throwDamageCallback, declaredDead, nestedDamage, rewriteCompletion, duplicateKillDeclaration;
        private int postCalls, deathEvents, deathCalls, lootCalls, hurtNotifications;
        private float declaredHealth, declaredDamage;
        private DamageSource damageSource, deathSource;
        private final List<Float> damageReceipts = new ArrayList<>();

        private CompletionCow(Level level, boolean refuseHurt) {
            super(EntityTypes.COW, level);
            this.refuseHurt = refuseHurt;
        }

        @Override public boolean hurtServer(@NonNull ServerLevel level, @NonNull DamageSource source, float amount) {
            return !refuseHurt && super.hurtServer(level, source, amount);
        }

        @Override public void onDamageTaken(@NonNull DamageContainer completion) {
            hurtNotifications++;
            if (rewriteCompletion) completion.setNewDamage(999);
            if (nestedDamage) {
                nestedDamage = false;
                invulnerableTime = 0;
                var source = completion.getSource();
                DamageComposition.hurt(this, (ServerLevel) level(),
                        new DamageSource(source.typeHolder(), source.getDirectEntity(), source.getEntity()), 7, 0);
            }
            if (throwDamageCallback) throw new AssertionError("Expected completion callback failure");
        }

        @Override public void die(@NonNull DamageSource source) { deathCalls++; super.die(source); }
        @Override protected void dropAllDeathLoot(@NonNull ServerLevel level, @NonNull DamageSource source) {
            lootCalls++;
            super.dropAllDeathLoot(level, source);
        }
    }

    private static final class CompletionTest extends GameTestInstance {
        private static final MapCodec<CompletionTest> CODEC = TestData.CODEC.xmap(CompletionTest::new, CompletionTest::info);
        private CompletionTest(TestData<Holder<TestEnvironmentDefinition<?>>> info) { super(info); }
        @Override public void run(GameTestHelper helper) {
            var origin = helper.absolutePos(new BlockPos(3, 3, 3));
            var player = CapturedProgramPlayer.create(helper.getLevel(), UUID.randomUUID(), "damage-receipt",
                    new Vec3((origin.getX() & ~15) + 1.5, origin.getY(), (origin.getZ() & ~15) + 5.5));
            var chunk = player.player().chunkPosition();
            var owned = helper.getLevel().setChunkForced(chunk.x(), chunk.z(), true);
            try {
                var fixture = verify(player.player());
                helper.runAfterDelay(25, () -> {
                    try (fixture; player) { fixture.verifyCleanup(); helper.succeed(); }
                    finally {
                        if (owned) helper.getLevel().setChunkForced(chunk.x(), chunk.z(), false);
                    }
                });
            } catch (RuntimeException | Error failure) {
                if (owned) helper.getLevel().setChunkForced(chunk.x(), chunk.z(), false);
                player.close();
                throw failure;
            }
        }
        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("Committed damage and death receipts"); }
    }
}
