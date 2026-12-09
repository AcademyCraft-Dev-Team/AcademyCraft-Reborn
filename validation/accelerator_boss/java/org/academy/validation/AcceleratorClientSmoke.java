package org.academy.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.attribute.PlayerAttributes;
import org.academy.api.server.ability.EntityAbilityService;
import org.academy.api.server.ability.AbilityCpAccount;
import org.academy.api.server.damage.HealthLossGuards;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.inverse.neoforge.boss.AcceleratorBoss;
import java.util.concurrent.CompletableFuture;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class AcceleratorClientSmoke {
    private static final String MODEL_TEST_NAME = "Accelerator CP Test";
    private static int ticks, phase;
    private static volatile int actorId;
    private static volatile boolean screenshot;
    private static volatile int expectedCp;
    private static int displayedCp = -1;
    private static CompletableFuture<?> pending;
    private static AcceleratorBoss actor;
    private static Mob target;
    private static boolean sustain;
    private static Vec3 anchor;
    private static final java.util.Set<AcceleratorBoss.Move> seen = java.util.EnumSet.noneOf(AcceleratorBoss.Move.class);
    private static int plasmaShots;
    private static int whiteTicks;
    private static volatile int abyssTicks;
    private static volatile boolean abyssObserved;
    private static float firstProjection;
    private static LockedGolem locked;
    private static net.minecraft.world.entity.Marker proxy;
    private static LivingEntity proxyTarget;
    private static StalledGolem stalled;
    private static int zeroTicks;
    private static volatile boolean executionObserved;
    private static CompatibilityDuels duels;
    private static GetterDuels getterDuels;
    private static PlayerRetaliation retaliation;
    private static volatile ChatSummon chatSummon;
    private static volatile boolean duelsFinished;
    private static volatile Throwable duelFailure;
    private static boolean proxyRegistered;
    private static boolean infinity;
    private static boolean unbounded;
    private static volatile boolean infinityFinished;
    private static int infinityHits;
    private static boolean sawUnboundedAfterAbyss;
    private static final java.util.Set<String> wingHits = new java.util.HashSet<>();
    private static final float[] shockwaveDamage = new float[4];
    private static final float[] bloodflowDamage = new float[4];

    @SubscribeEvent(receiveCanceled = true)
    public static void readBossBar(CustomizeGuiOverlayEvent.BossEventProgress event) {
        if (phase < 20 || phase > 22) return;
        if (event.getBossEvent().getName().getContents() instanceof TranslatableContents name
                && AcceleratorBoss.BAR_NAME.equals(name.getKey()) && name.getArgs().length > 1
                && name.getArgs()[0] instanceof Component title && MODEL_TEST_NAME.equals(title.getString())
                && name.getArgs()[1] instanceof String cp) {
            displayedCp = Integer.parseInt(cp);
        }
    }

    @SubscribeEvent public static void recordHit(org.academy.api.server.damage.LivingDamageIntentEvent event) {
        if (duels != null) duels.onHit(event);
        if (getterDuels != null) getterDuels.onHit(event);
        if (retaliation != null) retaliation.onHit(event);
        if (chatSummon != null) chatSummon.onHit(event);
        if (infinity && event.getEntity() == locked && event.source().getEntity() == actor) infinityHits++;
        if (sustain && event.getEntity() == target && event.source().getEntity() == actor
                && event.source() instanceof org.academy.api.common.damage.SkillDamageSource source) {
            var name = source.getSkill().getKey().getPath();
            int wing = actor.wing();
            wingHits.add(wing + "/" + name);
            if (name.equals("kinetic_energy_applied")) {
                shockwaveDamage[wing] = Math.max(shockwaveDamage[wing], event.damage());
            } else if (name.equals("bloodflow_reverse")) {
                bloodflowDamage[wing] = Math.max(bloodflowDamage[wing], event.damage());
            }
        }
    }
    @SubscribeEvent
    public static void recordBattleMusic(net.neoforged.neoforge.client.event.sound.PlayStreamingSourceEvent event) {
        var summon = chatSummon;
        if (summon != null) summon.onStream(event);
    }
    @SubscribeEvent
    public static void recordBattleChat(net.neoforged.neoforge.event.ServerChatEvent event) {
        var summon = chatSummon;
        if (summon != null) summon.onChat(event);
    }
    @SubscribeEvent public static void sustain(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
        if ((duels != null || getterDuels != null || retaliation != null || chatSummon != null)
                && !duelsFinished && duelFailure == null) {
            try {
                duelsFinished = chatSummon != null ? chatSummon.tick() : retaliation != null ? retaliation.tick()
                        : getterDuels != null ? getterDuels.tick() : duels.tick();
            }
            catch (Throwable failure) { duelFailure = failure; }
        }
        if (stalled != null && (zeroTicks > 0 || actor.getTarget() == stalled)) {
            if (zeroTicks++ == 0) stalled.setHealth(0);
            if (stalled.isRemoved() && zeroTicks >= 25) executionObserved = true;
        }
        if (locked != null) {
            abyssTicks++;
            var vitals = locked.getHealth();
            if (unbounded && abyssTicks >= 200 && infinityHits > 0 && vitals == Float.POSITIVE_INFINITY)
                sawUnboundedAfterAbyss = true;
            if (infinity && (abyssTicks % 108 == 0 || abyssTicks == 1))
                AcademyCraft.LOGGER.info("ACCELERATOR_INFINITY_STEP ticks={} aimed={} retarget={} live={} removed={} terminal={} wing={} pose={} distance={} hits={} candidate={} direct={} projected={}",
                        abyssTicks, actor.getTarget() == locked, proxyTarget == actor, locked.isAlive(), locked.isRemoved(),
                        org.academy.api.server.entity.EntityExecutionService.isTerminal(locked), actor.wing(), actor.move(), actor.distanceTo(locked),
                        infinityHits, org.academy.api.server.entity.CombatControllers.nearest((ServerLevel) actor.level(), actor, 80, e -> e == locked) != null,
                        vitals, org.academy.api.server.entity.VitalSuppressionService.projectedHealth(locked, vitals));
            if (Float.isFinite(vitals) && vitals > 0 && vitals < 1000 && firstProjection == 0) {
                firstProjection = vitals;
                float raw = org.academy.api.server.entity.VitalSuppressionService.rawRead(locked, locked::getHealth);
                locked.setHealth(1000);
                locked.heal(1000);
                float after = locked.getHealth();
                abyssObserved = after <= vitals && vitals > 0 && raw == (infinity ? Float.POSITIVE_INFINITY : 1000)
                        && actor.getTarget() == locked && abyssTicks >= 108;
                AcademyCraft.LOGGER.info("ACCELERATOR_ABYSS raw={} getter={} afterHeal={} elapsed={}", raw, vitals, after, abyssTicks);
            }
            if (infinity && locked.isRemoved() && ((ServerLevel) actor.level()).getEntity(locked.getUUID()) == null
                    && org.academy.api.server.entity.EntityExecutionService.isTerminal(locked)) {
                infinityFinished = true;
            }
        }
        if (!sustain) return;
        seen.add(actor.move());
        if (actor.wing() == 3) whiteTicks++;
        if (target.tickCount % 216 == 0)
            AcademyCraft.LOGGER.info("ACCELERATOR_STAGE wing={} pose={} targetHp={} distance={} charges={}",
                    actor.wing(), actor.move(), target.getHealth(), actor.distanceTo(target), plasmaShots);
        target.teleportTo(anchor.x, anchor.y, anchor.z);
        target.setDeltaMovement(Vec3.ZERO);
        target.setOnGround(false);
        if (target.isAlive()) target.setHealth(target.getMaxHealth());
    }
    @SubscribeEvent public static void plasma(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if (sustain && !event.getLevel().isClientSide()
                && event.getEntity() instanceof org.academy.internal.common.world.entity.skill.Plasma) plasmaShots++;
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (phase == 99 || !mc.gameDirectory.toPath().toAbsolutePath().normalize().endsWith("accelerator-boss-smoke")) return;
        try {
            if (++ticks > 3400) throw new AssertionError("Timed out in phase " + phase + " at " + mc.gui.screen());
            if (mc.gui.screen() instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen setup) setup.onClose();
            if (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null) return;
            mc.options.pauseOnLostFocus = false;
            if (mc.gui.screen() != null) mc.gui.setScreen(null);
            if (pending != null) {
                if (!pending.isDone()) return;
                pending.join();
                pending = null;
            }
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            switch (phase) {
                case 0 -> {
                    mc.gui.setScreen(null);
                    pending = server.submit(() -> prepare(server.getPlayerList().getPlayer(id)));
                    phase++;
                    ticks = 0;
                }
                case 1 -> {
                    String only = System.getProperty("academy.bossCheck", "");
                    if (!only.isEmpty() && ticks >= 24) {
                        if ("model".equals(only)) {
                            pending = server.submit(() -> {
                                target.discard();
                                actor.setCustomName(Component.literal(MODEL_TEST_NAME));
                                actor.setYRot(180);
                                actor.setYBodyRot(180);
                                actor.setYHeadRot(180);
                                var level = (ServerLevel) actor.level();
                                level.setBlockAndUpdate(actor.blockPosition().offset(-1, 2, -1), Blocks.LIGHT.defaultBlockState());
                                level.setBlockAndUpdate(actor.blockPosition().offset(1, 1, -2), Blocks.LIGHT.defaultBlockState());
                                expectedCp = (int) EntityAbilityService.snapshot(actor).availableCp();
                            });
                            phase = 20;
                            ticks = 0;
                            return;
                        }
                        pending = server.submit(() -> {
                            var p = server.getPlayerList().getPlayer(id);
                            target.discard();
                            if (only.equals("infinity")) {
                                infinity = true;
                                startAbyss(p);
                            } else {
                                EntityAbilityService.stopAll(actor);
                                actor.discard();
                                if (only.equals("retaliation")) retaliation = new PlayerRetaliation(p);
                                else if (only.equals("getters")) getterDuels = new GetterDuels(p.level(), p.position().add(0, 0, 5));
                                else if (only.equals("summon")) chatSummon = new ChatSummon(p);
                                else duels = new CompatibilityDuels(p.level(), p.position().add(0, 0, 5));
                            }
                        });
                        phase = only.equals("infinity") ? 10 : 11;
                        ticks = 0;
                        return;
                    }
                    if (ticks < 120 || !(mc.level.getEntity(actorId) instanceof AcceleratorBoss boss)) return;
                    require(boss.wing() == 0, "Unprovoked boss entered combat");
                    capture(mc, "accelerator-full.png");
                    phase++;
                }
                case 20 -> {
                    if (ticks < 40 || displayedCp != expectedCp) return;
                    capture(mc, "accelerator-model.png");
                    phase = 21;
                }
                case 21 -> {
                    if (!screenshot) return;
                    pending = server.submit(() -> {
                        var cp = EntityAbilityService.inspect(actor).orElseThrow().cp();
                        var before = (int) cp.current();
                        require(cp.tryConsume(123), "Model fixture could not spend CP");
                        expectedCp = (int) cp.current();
                        require(before - expectedCp == 123, "Unexpected server CP debit");
                    });
                    phase = 22;
                }
                case 22 -> {
                    if (displayedCp != expectedCp) return;
                    AcademyCraft.LOGGER.info("ACCELERATOR_MODEL_CP_SYNC paid=123 cp={}", displayedCp);
                    AcademyCraft.LOGGER.info("ACCELERATOR_SMOKE_PASS");
                    phase = 99;
                    mc.stop();
                }
                case 2 -> {
                    if (!screenshot) return;
                    pending = server.submit(() -> {
                        require(EntityAbilityService.snapshot(actor).capacity() == 100_000, "Incorrect CP");
                        require(actor.getAttributeValue(PlayerAttributes.NEURAL_ACTIVITY) == 2000, "Incorrect neural activity");
                        checkPassives(server.getPlayerList().getPlayer(id));
                        EntityAbilityService.stop(actor, Identifier.parse("academy:vector_reflection"));
                        actor.setHealth(actor.getMaxHealth() * .64f);
                        require(Math.round(actor.getHealth() / actor.getMaxHealth() * 100) == 64, "Could not stage the 64% HUD");
                        target.setTarget(actor);
                    });
                    ticks = 0;
                    phase++;
                }
                case 3 -> {
                    if (!(mc.level.getEntity(actorId) instanceof AcceleratorBoss boss) || boss.wing() != 1
                            || !boss.getData(AttachmentTypes.ACTIVATED_STORM_WING)
                            || ticks < 12 || boss.move() != AcceleratorBoss.Move.RIGHT && boss.move() != AcceleratorBoss.Move.LEFT) return;
                    capture(mc, "accelerator-combat.png");
                    phase++;
                }
                case 4 -> {
                    if (!screenshot || ticks < 73) return;
                    pending = server.submit(() -> {
                        require(target.getHealth() < 1000, "Volley did not damage the aggressor");
                        require(EntityAbilityService.inspect(actor).orElseThrow().profile().skills().stream()
                                .allMatch(s -> EntityAbilityService.inspect(actor).orElseThrow().milestone(s) == 3), "Proficiency missing");
                        sustain = true;
                        target.setNoGravity(true);
                        anchor = target.position().add(0, 2.5, 0);
                        HealthLossGuards.set(target, Identifier.parse("academy:smoke_fixture"),
                                new AbilityCpAccount(1000000), .001, true);
                        server.tickRateManager().setTickRate(60);
                    });
                    phase++;
                }
                case 5 -> {
                    if (!(mc.level.getEntity(actorId) instanceof AcceleratorBoss boss) || boss.wing() != 2
                            || !boss.getData(AttachmentTypes.ACTIVATED_BLACK_WING)) return;
                    capture(mc, "accelerator-black.png");
                    phase++;
                }
                case 6 -> {
                    if (!screenshot || !(mc.level.getEntity(actorId) instanceof AcceleratorBoss boss) || boss.wing() != 3) return;
                    capture(mc, "accelerator-white.png");
                    phase++;
                }
                case 7 -> {
                    if (!screenshot || whiteTicks < 103) return;
                    pending = server.submit(() -> {
                        require(seen.contains(AcceleratorBoss.Move.AIR) && seen.contains(AcceleratorBoss.Move.RETREAT)
                                && seen.contains(AcceleratorBoss.Move.PLASMA) && plasmaShots == 6, "Missing escalation: " + seen + ", charges=" + plasmaShots);
                        AcademyCraft.LOGGER.info("ACCELERATOR_WING_HITS {} charges={}", wingHits, plasmaShots);
                        require(wingHits.containsAll(java.util.Set.of("2/black_wing", "2/white_wing", "3/black_wing", "3/white_wing",
                                "1/bloodflow_reverse", "2/bloodflow_reverse", "3/bloodflow_reverse", "3/vector_blast")), "Expected wing/skill hits: " + wingHits);
                        AcademyCraft.LOGGER.info("ACCELERATOR_SHOCKWAVE_DAMAGE storm={} black={} white={}",
                                shockwaveDamage[1], shockwaveDamage[2], shockwaveDamage[3]);
                        require(Math.abs(shockwaveDamage[1] - 29) < 0.01f
                                && Math.abs(shockwaveDamage[2] - 1479) < 0.01f
                                && Math.abs(shockwaveDamage[3] - 1479) < 0.01f,
                                "Expected 29 -> 1479 -> 1479 shockwave damage");
                        AcademyCraft.LOGGER.info("ACCELERATOR_BLOODFLOW_DAMAGE storm={} black={} white={}",
                                bloodflowDamage[1], bloodflowDamage[2], bloodflowDamage[3]);
                        var base = org.academy.internal.common.ability.accelerator.skills.lv5.BloodflowReverse.Server.calculateDamage(0);
                        var percentage = org.academy.internal.common.ability.accelerator.skills.lv5.BloodflowReverse.Server
                                .calculateDamage(target.getMaxHealth()) - base;
                        require(Math.abs(bloodflowDamage[1] - 2 * (base + percentage)) < 0.01f
                                && Math.abs(bloodflowDamage[2] - 2 * (51 * base + percentage)) < 0.01f
                                && Math.abs(bloodflowDamage[3] - bloodflowDamage[2]) < 0.01f,
                                "Bloodflow must include active kinetic doubling and wing power");
                        sustain = false;
                        target.discard();
                        startAbyss(server.getPlayerList().getPlayer(id));
                    });
                    phase++;
                }
                case 8 -> {
                    if (!screenshot) return;
                    if (!abyssObserved && abyssTicks <= 280) return;
                    require(abyssObserved, "Abyss did not lower and retain actual health in combat");
                    pending = server.submit(() -> {
                        proxyTarget = null;
                        proxy.discard();
                        locked.discard();
                        locked = null;
                        var level = (ServerLevel) actor.level();
                        stalled = new StalledGolem(level);
                        stalled.setNoAi(true);
                        stalled.setNoGravity(true);
                        stalled.setPos(actor.position().add(3, 0, 0));
                        level.addFreshEntity(stalled);
                        stalled.setTarget(actor);
                    });
                    ticks = 0;
                    phase++;
                }
                case 9 -> {
                    if (!executionObserved && ticks < 250) return;
                    require(executionObserved, "Stalled zero-health opponent survived execution");
                    AcademyCraft.LOGGER.info("ACCELERATOR_ZERO_EXECUTION removed after {} ticks", zeroTicks);
                    pending = server.submit(() -> {
                        stalled = null;
                        infinity = true;
                        startAbyss(server.getPlayerList().getPlayer(id));
                    });
                    phase++;
                }
                case 10 -> {
                    if (!infinityFinished && abyssTicks <= 1400) return;
                    require(infinityFinished, "Infinite target still indexed after " + abyssTicks + " ticks");
                    require(unbounded ? sawUnboundedAfterAbyss && !abyssObserved : abyssObserved, "Missing infinite-target hit or getter projection");
                    AcademyCraft.LOGGER.info("ACCELERATOR_INFINITY max={} terminal=true unindexed=true directProjection={} elapsed={}",
                            unbounded ? "Infinity" : "1000", abyssObserved, abyssTicks);
                    if (!unbounded) {
                        pending = server.submit(() -> {
                            proxyTarget = null;
                            proxy.discard();
                            unbounded = true;
                            startAbyss(server.getPlayerList().getPlayer(id));
                        });
                        return;
                    }
                    pending = server.submit(() -> {
                        proxyTarget = null;
                        proxy.discard();
                        locked = null;
                        EntityAbilityService.stopAll(actor);
                        actor.discard();
                        var player = server.getPlayerList().getPlayer(id);
                        duels = new CompatibilityDuels(player.level(), player.position().add(0, 0, 5));
                    });
                    phase++;
                    ticks = 0;
                }
                case 11 -> {
                    if (chatSummon != null) {
                        if (ticks % 4 == 0) chatSummon.sampleAudio(mc.getSoundManager().soundEngine);
                        switch (ticks) {
                            case 30 -> mc.getConnection().sendChat(ChatSummon.PHRASE + "？");
                            case 55, 95 -> mc.getConnection().sendChat(ChatSummon.PHRASE);
                        }
                    }
                    if (duelFailure != null) throw new AssertionError("Compatibility duel", duelFailure);
                    if (!duelsFinished) return;
                    if (duels != null) duels.close();
                    AcademyCraft.LOGGER.info("ACCELERATOR_SMOKE_PASS");
                    phase = 99;
                    mc.stop();
                }
            }
        } catch (Throwable error) {
            AcademyCraft.LOGGER.error("ACCELERATOR_SMOKE_FAIL", error);
            phase = 99;
            mc.stop();
        }
    }
    private static void checkPassives(ServerPlayer player) {
        var level = (ServerLevel) actor.level();
        var kinetic = Identifier.parse("academy:kinetic_energy_applied");
        require(EntityAbilityService.isRunning(actor, kinetic), "Kinetic not maintained");
        require(!actor.isNoAi() && org.academy.api.common.entitycontrol.MentalImmunity.isImmune(actor), "AI or mental immunity");
        for (var source : org.academy.api.server.time.TemporalPauseSource.values())
            require(org.academy.api.server.time.TemporalApi.get(actor).isImmune(actor, source), "Temporal immunity " + source);
        var original = actor.position();
        org.academy.internal.common.entitycontrol.EntityMotionGuard.runWithMotionSource(target,
                () -> actor.teleportTo(original.x + 2, original.y, original.z));
        require(actor.position().equals(original), "External teleport moved reflector");
        require(!actor.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.WITHER, 100)), "Wither passed filter");
        target.setTarget(actor);
        float bossHp = actor.getHealth(), targetHp = target.getHealth();
        actor.setHealth(1);
        require(actor.getHealth() == bossHp, "Direct health write escaped reflection");
        actor.kill(level);
        require(actor.isAlive() && actor.getHealth() == bossHp, "Kill escaped reflection");
        double cp = EntityAbilityService.snapshot(actor).availableCp();
        actor.hurtServer(level, target.damageSources().mobAttack(target), 8);
        float reflected = targetHp - target.getHealth();
        require(actor.getHealth() == bossHp && reflected == 8
                && EntityAbilityService.snapshot(actor).availableCp() == cp,
                "Reflection HP/return/CP: " + actor.getHealth() + "/" + reflected + "/" + EntityAbilityService.snapshot(actor).availableCp());
        var heavy = EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.COMMAND);
        heavy.setPos(target.position());
        level.addFreshEntity(heavy);
        actor.invulnerableTime = 0;
        actor.hurtServer(level, heavy.damageSources().mobAttack(heavy), 1200);
        require(actor.getHealth() == bossHp && !heavy.isAlive() && EntityAbilityService.snapshot(actor).availableCp() < cp,
                "Heavy reflection HP/attacker/CP: " + actor.getHealth() + "/" + heavy.getHealth() + "/" + EntityAbilityService.snapshot(actor).availableCp());
        heavy.discard();
        float actorCost = (float) (cp - EntityAbilityService.snapshot(actor).availableCp());
        checkPlayerReference(player, actorCost);
        var arrow = EntityTypes.ARROW.create(level, EntitySpawnReason.COMMAND);
        arrow.setOwner(target);
        arrow.setPos(actor.getBoundingBox().getCenter().add(1, 0, 0));
        arrow.setDeltaMovement(-2, 0, 0);
        level.addFreshEntity(arrow);
        arrow.tick();
        require(arrow.getOwner() == actor && arrow.getDeltaMovement().x > 2.3, "Projectile did not return with player momentum");
        arrow.discard();
        var start = actor.getBoundingBox().getCenter().add(0, 0, 6);
        var segment = new org.academy.internal.common.ability.shared.linear.LinearSegment(start, start.add(0, 0, -12));
        var railgun = org.academy.internal.common.ability.Skills.RAILGUN.get();
        var payload = org.academy.internal.common.ability.shared.linear.LinearAttackPayload.builder(target, railgun,
                org.academy.api.common.damage.SkillDamageSource.of(target, railgun), .3f).damage(e -> 10).build();
        var returned = org.academy.internal.common.ability.shared.linear.LinearReflectionResolver.resolve(level, segment, payload);
        require(returned.isReflected() && returned.reflectionCandidate().orElseThrow().reflector() == actor
                && returned.returnSegment().orElseThrow().direction().dot(segment.direction()) < -.999,
                "Linear vector attack did not reverse at the boss");
        target.setHealth(targetHp);
        target.invulnerableTime = 0;
        var blood = org.academy.internal.common.ability.Skills.BLOODFLOW_REVERSE.get();
        var profile = EntityAbilityService.inspect(actor).orElseThrow();
        var bloodTarget = EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.COMMAND);
        bloodTarget.setPos(target.position().add(2, 0, 0));
        level.addFreshEntity(bloodTarget);
        float bloodHp = bloodTarget.getHealth();
        org.academy.api.server.ability.accelerator.VectorCombatEffects.reverseBloodflow(
                new org.academy.api.server.ability.AbilityActorContext(actor, blood, 1, 1, 3, profile.cp()), bloodTarget);
        require(bloodTarget.getHealth() < bloodHp && bloodTarget.hasEffect(net.minecraft.world.effect.MobEffects.SLOWNESS)
                && bloodTarget.hasEffect(net.minecraft.world.effect.MobEffects.WEAKNESS)
                && bloodTarget.hasEffect(net.minecraft.world.effect.MobEffects.MINING_FATIGUE), "Bloodflow damage/debuff");
        bloodTarget.discard();
        target.invulnerableTime = 0;
        var speed = actor.getAttributeValue(Attributes.MOVEMENT_SPEED);
        EntityAbilityService.stop(actor, kinetic);
        require(actor.getAttributeValue(Attributes.MOVEMENT_SPEED) < speed, "Missing kinetic attribute");
        target.hurtServer(level, actor.damageSources().mobAttack(actor), 8);
        float base = targetHp - target.getHealth();
        target.setHealth(targetHp);
        target.invulnerableTime = 0;
        EntityAbilityService.tryCast(actor, org.academy.api.server.ability.AbilityCastRequest.autonomous(kinetic, null));
        float beforeBoost = target.getHealth();
        target.hurtServer(level, actor.damageSources().mobAttack(actor), 8);
        float boosted = beforeBoost - target.getHealth();
        require(base > 0 && boosted > 2 * base, "Missing kinetic hit bonus: " + base + " -> " + boosted);
        var wallet = EntityAbilityService.inspect(actor).orElseThrow().cp();
        var reserved = wallet.reserve(wallet.current(), 1000);
        require(reserved != null && wallet.current() == 0, "Could not stage CP depletion");
        actor.hurtServer(level, target.damageSources().mobAttack(target), 8);
        require(!EntityAbilityService.isRunning(actor, Identifier.parse("academy:vector_reflection"))
                && Float.isNaN(org.academy.api.server.entity.VitalSuppressionService.protectedHealth(actor)), "CP depletion retained protected getter");
        actor.setHealth(bossHp - 10);
        require(actor.getHealth() == bossHp - 10, "CP depletion retained health writer protection");
        wallet.release(reserved);
        actor.setHealth(bossHp);
        AcademyCraft.LOGGER.info("ACCELERATOR_CP_EXHAUSTED released ledger and admitted health write");
        target.invulnerableTime = 0;
        target.setHealth(targetHp);
        AcademyCraft.LOGGER.info("ACCELERATOR_PASSIVES HP={} return={} CP={} -> {} melee={} -> {}",
                bossHp, reflected, cp, EntityAbilityService.snapshot(actor).availableCp(), base, boosted);
    }
    private static void checkPlayerReference(ServerPlayer player, float actorCost) {
        var system = org.academy.api.server.ability.AbilitySystemServer.getSystem(player);
        var skill = org.academy.internal.common.ability.Skills.VECTOR_REFLECTION.get();
        var id = player.getUUID();
        var data = system.getPlayerData(id);
        player.setGameMode(GameType.SURVIVAL);
        var server = player.level().getServer();
        var commandContext = server.createCommandSourceStack().withEntity(player);
        for (String command : java.util.List.of("difficulty normal", "academy set_category academy:accelerator",
                "academy level 5", "academy learn academy:vector_reflection", "academy set_exp academy:vector_reflection 3000"))
            server.getCommands().performPrefixedCommand(commandContext, command);
        data.setAcademyMaxCp(100000);
        data.getCpData().setMaxCP(100000);
        data.getCpData().setAvailableCP(100000);
        var packet = org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection.TogglePacket.INSTANCE;
        packet.setPacketListener(player.connection);
        if (!skill.isEnabled(player)) org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection.Server.toggleReflection(packet);
        require(skill.isEnabled(player), "Player did not enable reflection, category=" + system.getPlayerAbilityCategory(id).getKey()
                + ", available=" + system.getPlayerAvailableCP(id) + ", learned=" + data.isSkillLearned(skill.getKeyString()));
        org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection.Server.maintainProtection(player);
        var level = player.level();
        var attacker = EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.COMMAND);
        attacker.setPos(player.position().add(2, 0, 0));
        attacker.setTarget(player);
        level.addFreshEntity(attacker);
        float hp = player.getHealth(), initial = system.getPlayerAvailableCP(id);
        var low = org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection.Server
                .hurtServer(player, level, attacker.damageSources().mobAttack(attacker), 8);
        require(player.getHealth() == hp && attacker.getHealth() == attacker.getMaxHealth() - 8
                && low.getLeft() && initial == system.getPlayerAvailableCP(id), "Player low-hit reference HP=" + player.getHealth() + "/" + hp
                        + " attacker=" + attacker.getHealth() + " CP=" + initial + "/" + system.getPlayerAvailableCP(id) + " low=" + low
                        + " milestone=" + skill.getProficiencyMilestone(player) + " max=" + system.getPlayerMaxCP(id));
        var heavy = EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.COMMAND);
        heavy.setPos(player.position().add(-2, 0, 0));
        heavy.setTarget(player);
        level.addFreshEntity(heavy);
        org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection.Server
                .hurtServer(player, level, heavy.damageSources().mobAttack(heavy), 1200);
        float paid = initial - system.getPlayerAvailableCP(id);
        require(player.getHealth() == hp && Math.abs(paid - actorCost) <= Math.ulp(initial), "Player vs NPC high-hit CP: " + paid + " vs " + actorCost);
        AcademyCraft.LOGGER.info("ACCELERATOR_PLAYER_PARITY low=8 high=1200 actualCp={} bossCp={}", paid, actorCost);
        attacker.discard();
        heavy.discard();
        if (skill.isEnabled(player)) org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection.Server.toggleReflection(packet);
        org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection.Server.clearProtection(player);
        player.setGameMode(GameType.CREATIVE);
    }
    private static void prepare(ServerPlayer player) {
        var level = player.level();
        int x = player.getBlockX(), y = level.getMaxY() - 40, z = player.getBlockZ();
        for (var e : level.getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(80),
                e -> e instanceof AcceleratorBoss || e.getType() == EntityTypes.IRON_GOLEM && e.isNoAi())) {
            if (e instanceof AcceleratorBoss) EntityAbilityService.stopAll(e);
            e.discard();
        }
        for (int dx = -10; dx <= 10; dx++) for (int dz = -7; dz <= 16; dz++)
            level.setBlockAndUpdate(new BlockPos(x + dx, y - 1, z + dz), Blocks.SMOOTH_STONE.defaultBlockState());
        player.setGameMode(GameType.CREATIVE);
        player.connection.teleport(x + .5, y, z + .5, 0, 0);
        actor = AcceleratorBoss.TYPE.get().create(level, EntitySpawnReason.COMMAND);
        actor.snapTo(x + .5, y, z + 6, 180, 0);
        actor.setYHeadRot(180);
        level.addFreshEntity(actor);
        actorId = actor.getId();
        target = EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.COMMAND);
        target.setNoAi(true);
        target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);
        target.setHealth(1000);
        target.snapTo(x + .5, y, z + 9, 180, 0);
        level.addFreshEntity(target);
    }
    private static void capture(Minecraft mc, String name) {
        screenshot = false;
        Screenshot.grab(mc.gameDirectory, name, mc.gameRenderer.mainRenderTarget(), 1, msg -> screenshot = true);
    }
    private static class LockedGolem extends net.minecraft.world.entity.animal.golem.IronGolem {
        boolean lockedWrites;
        LockedGolem(ServerLevel level) { super(EntityTypes.IRON_GOLEM, level); }
        @Override public float getHealth() { return 1000; }
        @Override public void setHealth(float health) { if (!lockedWrites) super.setHealth(health); }
    }
    private static final class InfiniteGolem extends LockedGolem {
        InfiniteGolem(ServerLevel level) { super(level); }
        @Override public float getHealth() { return Float.POSITIVE_INFINITY; }
        @Override public double getAttributeValue(net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute) {
            return unbounded && attribute.equals(Attributes.MAX_HEALTH) ? Double.POSITIVE_INFINITY : super.getAttributeValue(attribute);
        }
    }

    private static final class StalledGolem extends net.minecraft.world.entity.animal.golem.IronGolem {
        StalledGolem(ServerLevel level) { super(EntityTypes.IRON_GOLEM, level); }
        @Override protected void tickDeath() {}
    }

    private static void startAbyss(ServerPlayer player) {
        abyssTicks = 0;
        infinityFinished = false;
        infinityHits = 0;
        abyssObserved = false;
        firstProjection = 0;
        locked = infinity ? new InfiniteGolem(player.level()) : new LockedGolem(player.level());
        locked.setNoAi(true);
        locked.setNoGravity(true);
        locked.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);
        locked.setHealth(1000);
        locked.lockedWrites = true;
        locked.setPos(actor.position().add(3, 0, 0));
        player.level().addFreshEntity(locked);
        proxy = EntityTypes.MARKER.create(player.level(), EntitySpawnReason.COMMAND);
        proxy.setPos(actor.position().add(3, 0, 0));
        player.level().addFreshEntity(proxy);
        if (!proxyRegistered) {
            org.academy.api.server.entity.CombatControllers.register(EntityTypes.MARKER, (instance, observer) ->
                    instance == proxy && proxyTarget == observer ? locked : null);
            proxyRegistered = true;
        }
        var source = player.level().getServer().createCommandSourceStack().withEntity(player);
        try {
            var list = new net.minecraft.commands.arguments.selector.EntitySelectorParser(
                    new com.mojang.brigadier.StringReader("@e"), true).parse().findEntities(source);
            require(list.contains(proxy) && list.contains(locked), "Selector could not enumerate fixture");
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException ex) { throw new AssertionError(ex); }
        require(org.academy.api.server.entity.CombatControllers.nearest(player.level(), actor, 80, e -> e == locked) == null,
                "Neutral instance was acquired");
        proxyTarget = actor;
        var contact = org.academy.api.server.entity.CombatControllers.nearest(player.level(), actor, 80, e -> e == locked);
        require(contact != null && contact.instance() == proxy && contact.attacker() == locked && locked.getTarget() == null,
                "Proxy failed to resolve its live controller");
        player.level().getServer().tickRateManager().setTickRate(40);
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
