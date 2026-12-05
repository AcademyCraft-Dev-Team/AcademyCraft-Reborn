package org.academy.internal.server.ability.gametest;

import com.mojang.serialization.MapCodec;
import com.google.gson.Gson;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.PlayLevelSoundEvent;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.AbilityActorProfile;
import org.academy.api.common.ability.WhiteWingAction;
import org.academy.api.common.ability.vector.WingBladeGeometry;
import org.academy.api.common.ability.vector.EffectOperation;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.ability.*;
import org.academy.api.server.ability.accelerator.ExternalStatusFilter;
import org.academy.api.server.damage.DefenseFeedbackSuppression;
import org.academy.api.server.damage.HealthLossGuards;
import org.academy.api.server.ability.vector.VectorOperationService;
import org.academy.api.server.team.TeamRelations;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.reflection.ExternalAttachmentFields;
import org.academy.internal.common.ability.accelerator.skills.lv4.ReflectionFilter;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.WhiteWingActionsRuntime;
import org.academy.internal.common.world.damagesource.CTAEntityActuallyHurt;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorProjectileRedirects;
import org.academy.internal.common.ability.program.CapturedProgramPlayer;
import org.academy.mixin.common.LivingHealthDataAccessor;

/** Real-world damage, terrain collision and maintained non-player dispatch. Agent support is optional. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class WhiteWingGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("white_wing_function");
    private static final Identifier FILTER_FIELDS_ID = Identifier.fromNamespaceAndPath("wing_guard_test", "filter_fields");
    private static final AttachmentType<FilterFields> FILTER_FIELDS = AttachmentType.builder(FilterFields::new).build();
    private WhiteWingGameTests() {}

    @SubscribeEvent public static void registerTypes(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> WingTest.CODEC);
        event.register(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, FILTER_FIELDS_ID, () -> FILTER_FIELDS);
    }

    @SubscribeEvent public static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("white_wing"),
                new TestEnvironmentDefinition.AllOf(List.of()));
        var data = new TestData<>(environment, Identifier.withDefaultNamespace("empty"),
                300, 0, true, Rotation.NONE, false, 1, 1, false, 16);
        event.registerTest(AcademyCraft.academy("white_wing"), new WingTest(data));
    }

    private static void verify(GameTestHelper helper) {
        var entities = new ArrayList<LivingEntity>();
        var actor = helper.spawn(EntityTypes.HUSK, 2, 5, 2);
        actor.setNoAi(true);
        actor.setNoGravity(true);
        actor.setYRot(0);
        actor.setXRot(0);
        entities.add(actor);
        verifyGuard(helper, actor);
        verifyCasterFilter(helper, actor);
        verifyGuardTargets(helper, actor);
        verifyProjectiles(helper, actor);
        verifyExecutor(helper, actor);

        var origin = actor.getEyePosition();
        var tip = WingBladeGeometry.slashPoint(origin, actor.getLookAngle(), 0, .6, WingBladeGeometry.SLASH_RANGE);
        var near = cow(helper, entities, origin.lerp(tip, .12));
        var far = cow(helper, entities, origin.lerp(tip, .8));
        var beyond = cow(helper, entities, origin.lerp(tip, 1.25));
        var leftEdge = cow(helper, entities, WingBladeGeometry.slashPoint(origin, actor.getLookAngle(), 0, 0, 31));
        var rightEdge = cow(helper, entities, WingBladeGeometry.slashPoint(origin, actor.getLookAngle(), 3, 1, 31));
        var outside = cow(helper, entities, origin.add(28 * Math.sin(Math.toRadians(75)), 0,
                28 * Math.cos(Math.toRadians(75))));
        var rear = cow(helper, entities, origin.add(0, 0, -6));
        var blockedTip = WingBladeGeometry.slashPoint(origin, actor.getLookAngle(), 1, .6, WingBladeGeometry.SLASH_RANGE);
        var blocked = cow(helper, entities, origin.lerp(blockedTip, .8));
        var wall = BlockPos.containing(origin.lerp(blockedTip, .4));
        for (var position : BlockPos.betweenClosed(wall.offset(-1, -2, -1), wall.offset(1, 2, 1)))
            helper.getLevel().setBlockAndUpdate(position, Blocks.STONE.defaultBlockState());
        var slash = VectorWingActions.slash(context(actor, new AbilityCpAccount(100)), target -> true, segment -> {});
        var farHits = new int[1];
        for (int tick = 1; tick <= WingBladeGeometry.SLASH_TICKS; tick++) helper.runAfterDelay(tick, () -> {
            float health = far.getHealth();
            slash.tick();
            if (far.getHealth() < health) {
                farHits[0]++;
                helper.assertTrue(far.hurtTime > 0 && far.hurtDuration > 0,
                        "Confirmed wing hit did not restore its vanilla hurt animation");
            }
        });
        helper.runAfterDelay(WingBladeGeometry.SLASH_TICKS + 2, () -> {
            slash.stop();
            helper.assertTrue(near.getHealth() < 200, "Near target missed the real radial wing blade");
            helper.assertTrue(far.getHealth() < 200, "Far target missed the real radial wing blade");
            helper.assertTrue(farHits[0] == 1, "One fan sector reapplied damage to the same distant target");
            helper.assertTrue(leftEdge.getHealth() < 200 && rightEdge.getHealth() < 200,
                    "The 32-block fan missed one of its 120-degree edges");
            helper.assertTrue(outside.getHealth() == 200 && rear.getHealth() == 200,
                    "The fan damaged an entity outside its forward arc");
            helper.assertTrue(blocked.getHealth() == 200, "Wing blade crossed an intervening solid wall");
            helper.assertTrue(beyond.getHealth() == 200, "Wing blade exceeded its authoritative range");
            verifyDash(helper, entities);
        });
    }

    private static void verifyDuration(GameTestHelper helper) {
        var actor = helper.spawn(EntityTypes.HUSK, 2, 5, 2);
        actor.setNoAi(true);
        actor.setNoGravity(true);
        var guard = VectorGuardActions.protectTargets(context(actor, new AbilityCpAccount(60)), List.of(actor),
                () -> true, (context, projectile, request) -> true, impact -> {});
        helper.assertTrue(guard.tick(), "Guard did not start");
        helper.runAfterDelay(199, () -> helper.assertTrue(guard.tick() && HealthLossGuards.hasProtection(actor),
                "Guard expired before ten seconds"));
        helper.runAfterDelay(200, () -> {
            helper.assertTrue(!DefenseFeedbackSuppression.isHurtFeedbackSuppressed(actor),
                    "Guard still suppressed feedback at expiration before refreshing");
            helper.assertTrue(!guard.tick() && !HealthLossGuards.hasProtection(actor),
                    "Guard remained active after ten seconds");
            actor.discard();
            verify(helper);
        });
    }

    private static void verifyGuard(GameTestHelper helper, LivingEntity actor) {
        var entities = new ArrayList<LivingEntity>();
        var subject = cow(helper, entities, actor.position().add(4, 0, 0));
        var source = SkillDamageSource.of(actor, Skills.WHITE_WING.get(), DamageTypes.CTA);
        var full = new AbilityCpAccount(120);
        var guard = VectorGuardActions.protect(context(actor, full), subject, target -> true,
                (context, projectile, request) -> true, impact -> {});
        guard.tick();
        subject.hurtServer(helper.getLevel(), actor.damageSources().mobAttack(actor), 10);
        helper.assertTrue(subject.getHealth() == 200 && full.current() == 100,
                "Full guard did not settle ordinary incoming damage against its CP");
        helper.assertTrue(subject.hurtTime == 0 && subject.hurtDuration == 0,
                "Guarded ordinary hit left a hurt animation");
        new CTAEntityActuallyHurt(subject).actuallyHurt(source, 10, true);
        helper.assertTrue(subject.getHealth() == 200 && full.current() == 80,
                "Full guard did not settle real true damage against its CP");
        guard.stop();
        helper.assertTrue(!HealthLossGuards.hasProtection(subject), "Stopped guard retained a health writer hook");

        var partial = new AbilityCpAccount(120);
        partial.tryConsume(116);
        guard = VectorGuardActions.protect(context(actor, partial), subject, target -> true,
                (context, projectile, request) -> true, impact -> {});
        guard.tick();
        new CTAEntityActuallyHurt(subject).actuallyHurt(source, 5, true);
        helper.assertTrue(Math.abs(subject.getHealth() - 197) < .001 && partial.current() == 0,
                "Partial guard did not leave exactly the unpaid damage");
        helper.assertTrue(subject.hurtTime == 0 && subject.hurtDuration == 0,
                "Partial guard left a true-damage hurt animation");
        guard.stop();

        var rejected = new AbilityCpAccount(60);
        var impacts = new ArrayList<VectorGuardActions.GuardImpact>();
        guard = VectorGuardActions.protect(context(actor, rejected), subject, target -> true,
                (context, projectile, request) -> true, impacts::add);
        guard.tick();
        helper.assertTrue(!HealthLossGuards.commit(subject, subject.getHealth(), 190, value -> false),
                "Rejected health writer reported success");
        helper.assertTrue(rejected.current() == 60 && impacts.isEmpty(),
                "Rejected health writer retained payment or published an impact");
        subject.setHealth(194);
        helper.assertTrue(subject.getHealth() == 197 && rejected.current() == 54,
                "The ordinary setHealth path bypassed guard protection");
        subject.getEntityData().set(LivingHealthDataAccessor.academy$healthAccessor(), 195.0f);
        helper.assertTrue(subject.getHealth() == 197 && rejected.current() == 50,
                "The synchronized health setter bypassed guard protection");
        subject.setHealth(Float.NaN);
        helper.assertTrue(subject.getHealth() == 197 && rejected.current() == 50,
                "An invalid setter submission changed protected health or cost CP");
        guard.stop();
        subject.setHealth(194);
        helper.assertTrue(subject.getHealth() == 194, "Guard cleanup still intercepted a later submission");
        subject.discard();
    }

    private static void verifyCasterFilter(GameTestHelper helper, LivingEntity actor) {
        var subject = cow(helper, new ArrayList<>(), actor.position().add(4, 0, 0));
        var withoutFields = cow(helper, new ArrayList<>(), actor.position().add(6, 0, 0));
        var status = ExternalStatusFilter.register(new ExternalStatusFilter.Status(
                AcademyCraft.academy("white_wing_test_status"), MobEffectCategory.HARMFUL, "test.white_wing.status"));
        var fields = new FilterFields();
        subject.setData(FILTER_FIELDS, fields);
        subject.addEffect(new MobEffectInstance(MobEffects.POISON, 100));
        try (var captured = CapturedProgramPlayer.create(helper.getLevel(), UUID.randomUUID(), "WingGuardTest", actor.position())) {
            var caster = captured.player();
            var system = AbilitySystemServer.getSystem(caster);
            var id = caster.getUUID();
            var skill = Skills.REFLECTION_FILTER.get();
            system.setPlayerAbilityCategory(id, AbilityCategories.ACCELERATOR.get());
            system.setPlayerLevel(id, 5);
            var data = new Gson().fromJson("""
                    {"mode":"POSITIVE_FILTER","whitelist":["minecraft:slowness"],
                     "blacklist":["wing_guard_test:attachment/filter_fields/dose"]}
                    """, ReflectionFilter.Data.class);
            data.setEnabled(true);
            system.getPlayerData(id).getMutableSkillDataMap().put(skill.getKeyString(), data);
            helper.assertTrue(skill.isEnabled(caster), "Caster test filter was unavailable");

            var guard = VectorGuardActions.protectTargets(context(caster, new AbilityCpAccount(0)),
                    List.of(subject, withoutFields), () -> true, (context, projectile, request) -> true, impact -> {});
            var hurtSounds = new int[1];
            Consumer<PlayLevelSoundEvent.AtEntity> soundListener = event -> {
                if (event.getEntity() == subject) hurtSounds[0]++;
            };
            NeoForge.EVENT_BUS.addListener(soundListener);
            try {
                helper.assertTrue(guard.tick(), "Player guard failed to start");
                helper.assertTrue(subject.getActiveEffects().isEmpty(), "Guard did not purge an existing blocked effect");
                helper.assertTrue(!subject.addEffect(new MobEffectInstance(MobEffects.POISON, 100))
                                && subject.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 100))
                                && subject.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100)),
                        "Guard did not apply the caster's mode and whitelist");
                withoutFields.forceAddEffect(new MobEffectInstance(MobEffects.POISON, 100), null);
                helper.assertTrue(!withoutFields.hasEffect(MobEffects.POISON)
                                && ExternalStatusFilter.blocks(withoutFields, status)
                                && !withoutFields.hasData(FILTER_FIELDS),
                        "Guard did not filter a fieldless mob without creating an attachment");
                fields.write(5);
                helper.assertTrue(fields.dose == 0, "Guard did not block a field present on the protected mob");
                subject.hurtServer(helper.getLevel(), actor.damageSources().mobAttack(actor), 4);
                helper.assertTrue(subject.getHealth() == 196 && hurtSounds[0] == 0
                                && subject.hurtTime == 0 && subject.hurtDuration == 0,
                        "Unpaid ordinary damage did not settle silently during guard");
            } finally {
                guard.stop();
                NeoForge.EVENT_BUS.unregister(soundListener);
            }
            fields.write(5);
            helper.assertTrue(fields.dose == 5 && !ExternalStatusFilter.blocks(withoutFields, status)
                            && withoutFields.addEffect(new MobEffectInstance(MobEffects.POISON, 100)),
                    "Guard cleanup retained a field or status filter");
            subject.invulnerableTime = 0;
            subject.hurtServer(helper.getLevel(), actor.damageSources().mobAttack(actor), 4);
            helper.assertTrue(subject.hurtTime > 0, "Guard cleanup retained hurt animation suppression");
        } finally {
            subject.discard();
            withoutFields.discard();
        }
    }

    private static final class FilterFields implements ExternalAttachmentFields.Storage {
        private Object binding;
        private int dose;

        void write(int requested) {
            dose = ExternalAttachmentFields.guard(this, "dose", dose, requested);
        }

        @Override public Object academy$getExternalBinding() { return binding; }
        @Override public void academy$setExternalBinding(Object binding) { this.binding = binding; }
    }

    private static void verifyExecutor(GameTestHelper helper, LivingEntity actor) {
        var skill = Skills.WHITE_WING.get().getKey();
        EntityAbilityService.assign(actor, new AbilityActorProfile(TYPE, AbilityCategories.ACCELERATOR.get().getKey(),
                5, 1000, 1, 1, List.of(skill)));
        var request = AbilityCastRequest.autonomous(skill, null);
        helper.assertTrue(EntityAbilityService.tryCast(actor, request) == AbilityCastResult.ACCEPTED,
                "Maintained NPC white-wing executor rejected activation");
        helper.assertTrue(WhiteWingActionsRuntime.active(actor), "NPC activation did not enter its maintained session");
        var state = EntityAbilityService.inspect(actor).orElseThrow();
        var actorContext = context(actor, state.cp());
        double available = state.cp().current();
        var pending = WhiteWingActionsRuntime.tryAction(actorContext, WhiteWingAction.GUARD, null, target -> true, 1);
        helper.assertTrue(pending != null && state.cp().current() < available, "Action reservation was not charged");
        pending.stop();
        helper.assertTrue(state.cp().current() == available && !HealthLossGuards.hasProtection(actor),
                "Cancel before the first action tick failed to refund exactly its reservation");
        helper.assertTrue(EntityAbilityService.tryAction(actor, WhiteWingAction.GUARD.id(), request) == AbilityCastResult.ACCEPTED,
                "NPC sub-action dispatcher rejected guard after cancellation");
        double committedActionCost = available - state.cp().current();
        WhiteWingActionsRuntime.tick(actor);
        helper.assertTrue(WhiteWingActionsRuntime.isGuarding(actor) && HealthLossGuards.hasProtection(actor),
                "NPC sub-action did not install its owned protection");
        EntityAbilityService.setEnabled(actor, skill, false);
        helper.assertTrue(!EntityAbilityService.isRunning(actor, skill) && !WhiteWingActionsRuntime.active(actor)
                        && !WhiteWingActionsRuntime.isGuarding(actor) && !HealthLossGuards.hasProtection(actor)
                        && WhiteWingActionsRuntime.epoch(actor) == -1
                        && state.cp().current() == state.cp().capacity() - committedActionCost,
                "Disabling NPC white wings retained action, maintenance, flight or resource state");
    }

    private static void verifyGuardTargets(GameTestHelper helper, LivingEntity actor) {
        var entities = new ArrayList<LivingEntity>();
        var selected = cow(helper, entities, actor.position().add(24, 0, 0));
        selected.setPos(actor.position().add(24, 0, 0));
        var unselected = cow(helper, entities, actor.position().add(18, 0, 18));
        var stranger = cow(helper, entities, actor.position().add(3, .7, 0));
        var scoreboard = helper.getLevel().getScoreboard();
        var team = scoreboard.addPlayerTeam("wing-" + actor.getId());
        scoreboard.addPlayerToTeam(actor.getScoreboardName(), team);
        scoreboard.addPlayerToTeam(selected.getScoreboardName(), team);
        scoreboard.addPlayerToTeam(unselected.getScoreboardName(), team);
        var account = new AbilityCpAccount(60);
        var guard = VectorGuardActions.protectArea(context(actor, account), target -> TeamRelations.areAllied(actor, target),
                () -> true, (context, projectile, request) -> true, impact -> {});
        guard.tick();
        helper.assertTrue(HealthLossGuards.hasProtection(selected) && !HealthLossGuards.hasProtection(unselected)
                        && !HealthLossGuards.hasProtection(stranger),
                "Area guard used a cube, excluded the 24-block boundary or protected an unrelated entity");
        unselected.setHealth(199);
        selected.setHealth(199);
        helper.assertTrue(unselected.getHealth() == 199 && selected.getHealth() == 200 && account.current() == 58,
                "Area guard did not use its spherical boundary");
        selected.setPos(actor.position().add(24.01, 0, 0));
        unselected.setPos(actor.position().add(10, 0, 0));
        selected.setHealth(199);
        helper.assertTrue(selected.getHealth() == 199 && account.current() == 58,
                "Guard paid for an ally beyond its live 24-block boundary");
        guard.tick();
        helper.assertTrue(!HealthLossGuards.hasProtection(selected) && HealthLossGuards.hasProtection(unselected),
                "Area guard did not refresh its members");
        guard.stop();

        account = new AbilityCpAccount(60);
        guard = VectorGuardActions.protectTargets(context(actor, account), List.of(selected, stranger, stranger),
                () -> true, (context, projectile, request) -> true, impact -> {});
        guard.tick();
        selected.setHealth(198);
        helper.assertTrue(selected.getHealth() == 199 && account.current() == 58
                        && HealthLossGuards.hasProtection(stranger) && !HealthLossGuards.hasProtection(unselected)
                        && !HealthLossGuards.hasProtection(actor),
                "Collection guard did not protect exactly the selected living entities");
        guard.stop();
        scoreboard.removePlayerTeam(team);
        for (var entity : entities) entity.discard();
    }

    private static void verifyProjectiles(GameTestHelper helper, LivingEntity actor) {
        var enemy = helper.spawn(EntityTypes.HUSK, 6, 5, 2);
        enemy.setNoAi(true);
        enemy.setNoGravity(true);
        var friendly = helper.spawn(EntityTypes.HUSK, 7, 5, 2);
        friendly.setNoAi(true);
        friendly.setNoGravity(true);
        var scoreboard = helper.getLevel().getScoreboard();
        var team = scoreboard.addPlayerTeam("wing-arrow-" + actor.getId());
        scoreboard.addPlayerToTeam(actor.getScoreboardName(), team);
        scoreboard.addPlayerToTeam(friendly.getScoreboardName(), team);
        var account = new AbilityCpAccount(60);
        var guard = VectorGuardActions.protect(context(actor, account), null, target -> true,
                (context, projectile, request) -> true, impact -> {});
        guard.tick();
        var arrows = new ArrayList<Arrow>();
        var unknown = arrow(helper, actor, enemy, new UnsupportedArrow(helper.getLevel()));
        arrows.add(unknown);
        helper.assertTrue(!VectorOperationService.describe(unknown).supports(EffectOperation.REDIRECT_EXISTING)
                        && !VectorGuardActions.intercept(unknown) && account.current() == 60,
                "Unknown projectile flight was mutated or charged without an executable provider");
        var allied = arrow(helper, actor, friendly, new Arrow(EntityTypes.ARROW, helper.getLevel()));
        arrows.add(allied);
        helper.assertTrue(!VectorGuardActions.intercept(allied) && account.current() == 60
                        && allied.getOwner() == friendly && allied.getDeltaMovement().z == 12,
                "Guard altered or charged a teammate's incoming arrow");
        for (int i = 0; i < 5; i++) {
            var incoming = arrow(helper, actor, enemy, new Arrow(EntityTypes.ARROW, helper.getLevel()));
            arrows.add(incoming);
            boolean intercepted = VectorGuardActions.intercept(incoming);
            helper.assertTrue(intercepted == (i < 4), "Guard exceeded or missed its four-deflection tick limit");
            if (intercepted) helper.assertTrue(VectorProjectileRedirects.isRedirected(incoming)
                            && incoming.getOwner() == actor && incoming.getDeltaMovement().z < 0,
                    "Swept high-speed interception failed to redirect the original native arrow");
        }
        helper.assertTrue(account.current() == 12, "Arrow interception did not match Vector Reflection's speed-based cost");
        helper.assertTrue(!VectorGuardActions.intercept(arrows.get(2)) && account.current() == 12,
                "An already redirected arrow was charged a second time");
        helper.assertTrue(arrows.getLast().getOwner() == enemy && arrows.getLast().getDeltaMovement().z == 12,
                "The fifth same-tick arrow changed despite the deflection budget");
        guard.stop();
        for (var projectile : arrows) projectile.discard();
        scoreboard.removePlayerTeam(team);
        enemy.discard();
        friendly.discard();
    }

    private static Arrow arrow(GameTestHelper helper, LivingEntity protectedActor, LivingEntity owner, Arrow arrow) {
        arrow.setOwner(owner);
        arrow.setNoGravity(true);
        arrow.setPos(protectedActor.getBoundingBox().getCenter().add(0, 0, -6));
        arrow.setDeltaMovement(new Vec3(0, 0, 12));
        helper.assertTrue(helper.getLevel().addFreshEntity(arrow), "Failed to load the projectile regression fixture");
        return arrow;
    }

    private static void verifyDash(GameTestHelper helper, List<LivingEntity> entities) {
        var actor = helper.spawn(EntityTypes.HUSK, 2, 5, 12);
        actor.setNoAi(true);
        actor.setYRot(0);
        actor.setXRot(0);
        entities.add(actor);
        var start = actor.position();
        var wall = BlockPos.containing(start.add(0, 0, 5));
        for (var position : BlockPos.betweenClosed(wall.offset(-6, -3, 0), wall.offset(6, 5, 0)))
            helper.getLevel().setBlockAndUpdate(position, Blocks.STONE.defaultBlockState());
        var target = cow(helper, entities, start.add(-1, actor.getBbHeight() * .5, 2));
        var blocked = new AtomicBoolean();
        var dash = VectorWingActions.dash(context(actor, new AbilityCpAccount(100)), candidate -> true,
                segment -> blocked.compareAndSet(false, segment.blocked()));
        helper.assertTrue(actor.isNoGravity(), "Dash did not acquire its owned gravity lease");
        for (int tick = 1; tick <= WingBladeGeometry.DASH_TICKS; tick++) helper.runAfterDelay(tick, dash::tick);
        helper.runAfterDelay(WingBladeGeometry.DASH_TICKS + 2, () -> {
            dash.stop();
            helper.assertTrue(blocked.get() && actor.getZ() < wall.getZ() - .25,
                    "Dash tunneled its body through a solid wall");
            helper.assertTrue(helper.getLevel().noCollision(actor) && !actor.isNoGravity(),
                    "Dash left its body embedded or retained the gravity lease");
            helper.assertTrue(target.getHealth() < 200, "Dash missed a target on its swept body path");
            for (var entity : entities) { EntityAbilityService.stopAll(entity); entity.discard(); }
            AcademyCraft.LOGGER.info("WHITE_WING_GAME_TEST_PASSED native_addon={}",
                    net.neoforged.fml.ModList.get().isLoaded("academy_inverse_reasoning"));
            helper.succeed();
        });
    }

    private static AbilityActorContext context(LivingEntity actor, AbilityResourceAccount account) {
        return new AbilityActorContext(actor, Skills.WHITE_WING.get(), 1, 1, 0, account);
    }

    private static LivingEntity cow(GameTestHelper helper, List<LivingEntity> entities, Vec3 center) {
        var cow = helper.spawn(EntityTypes.COW, 1, 5, 1);
        cow.setNoAi(true);
        cow.setNoGravity(true);
        cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);
        cow.setHealth(200);
        cow.setPos(center.subtract(0, cow.getBbHeight() * .5, 0));
        entities.add(cow);
        return cow;
    }

    private static final class WingTest extends GameTestInstance {
        private static final MapCodec<WingTest> CODEC = TestData.CODEC.xmap(WingTest::new, WingTest::info);
        private WingTest(TestData<Holder<TestEnvironmentDefinition<?>>> info) { super(info); }
        @Override public void run(GameTestHelper helper) { verifyDuration(helper); }
        @Override public MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected MutableComponent typeDescription() { return Component.literal("White wing damage, guard, dash and NPC lifecycle"); }
    }

    private static final class UnsupportedArrow extends Arrow {
        private UnsupportedArrow(Level level) { super(EntityTypes.ARROW, level); }
        @Override public void tick() { }
    }
}
