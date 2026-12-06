package org.academy.validation;

import java.util.List;
import java.util.UUID;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.server.ability.EntityAbilityService;
import org.academy.api.server.damage.LivingDamageIntentEvent;
import org.academy.api.server.entity.CombatControllers;
import org.academy.api.server.entity.VitalSuppressionService;
import org.academy.inverse.neoforge.boss.AcceleratorBoss;
import org.academy.mixin.common.LivingHealthDataAccessor;

/** Gameplay fixtures for 1.20.1 controller shapes. Only this source set supplies their instances. */
final class CompatibilityDuels implements AutoCloseable {
    private final ServerLevel level;
    private final Vec3 origin;
    private final AutoCloseable source;
    private Body body;
    private ProbeBoss boss;
    private Entity external;
    private int index, age, skillHits;
    private boolean hostile;
    private static final Identifier REFLECTION = Identifier.parse("academy:vector_reflection");

    CompatibilityDuels(ServerLevel level, Vec3 origin) {
        this.level = level;
        this.origin = origin;
        CombatControllers.register(EntityTypes.IRON_GOLEM, (instance, observer) ->
                instance instanceof Body b && !(b instanceof TruthBody) && b.aimedAt(observer) ? b : null);
        CombatControllers.register(EntityTypes.INTERACTION, (instance, observer) ->
                instance == external && body instanceof TruthBody b && b.aimedAt(observer) ? b : null);
        source = CombatControllers.registerSource(world -> world == level && external != null ? List.of(external) : List.of());
    }

    void onHit(LivingDamageIntentEvent event) {
        if (body != null && event.getEntity() == body && event.source().getEntity() == boss
                && event.source() instanceof org.academy.api.common.damage.SkillDamageSource && event.damage() > 0) skillHits++;
    }

    boolean tick() {
        if (body == null) start();
        if (++age > 180) throw new AssertionError("Timed out " + body.getClass() + " target=" + boss.getTarget() + " hits=" + skillHits);
        if (!hostile && age >= 30) {
            check(boss.getTarget() == null && boss.wing() == 0, "Neutral acquired");
            body.aim(boss);
            hostile = true;
        }
        if (!hostile || boss.getTarget() != body || boss.wing() == 0 || skillHits == 0) return false;
        check(body instanceof FlashBody || body.getHealth() < 1000, "No loss from boss attack");
        verifyDefense();
        AcademyCraft.LOGGER.info("ACCELERATOR_DUEL {} bossSkillHits={} instance={} controller={}",
                body.getClass().getSimpleName(), skillHits, body.getId(), external == null ? "indexed" : "world source");
        EntityAbilityService.stopAll(boss);
        boss.discard();
        body.discard();
        if (external != null) external.discard();
        external = null;
        body = null;
        return ++index == 4;
    }

    private void start() {
        boss = new ProbeBoss(level);
        boss.setPos(origin);
        level.addFreshEntity(boss);
        body = switch (index) {
            case 0 -> new FlashBody(level);
            case 1 -> new RuneBody(level);
            case 2 -> new StringBody(level);
            case 3 -> new TruthBody(level);
            default -> throw new AssertionError();
        };
        body.setPos(origin.add(4, 0, 0));
        body.setNoGravity(true);
        body.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        body.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);
        body.setHealth(1000);
        level.addFreshEntity(body);
        if (body instanceof TruthBody) {
            external = EntityTypes.INTERACTION.create(level, EntitySpawnReason.COMMAND);
            external.setPos(body.position());
            check(level.getEntity(external.getUUID()) == null, "External identity leaked into vanilla index");
        }
        age = skillHits = 0;
        hostile = false;
    }

    private void verifyDefense() {
        float baseline = boss.getHealth();
        var wallet = EntityAbilityService.inspect(boss).orElseThrow().cp();
        float candidate = switch (index) { case 0 -> Float.POSITIVE_INFINITY; case 1 -> 0; case 2 -> 1; default -> -7; };
        check(EntityAbilityService.isRunning(boss, REFLECTION) && baseline > 0 && storage(boss) == baseline, "Initial receiver");
        boss.answer = candidate;
        boss.testRead = true;
        double before = wallet.current();
        body.strike(level, boss, 1200);
        double paid = before - wallet.current();
        check(paid > 0 && boss.isAlive() && body.lastReadAtAttack == baseline && boss.getHealth() == baseline,
                "Paid defense " + paid + " with attack-time getter " + body.lastReadAtAttack);
        float raw = VitalSuppressionService.rawRead(boss, boss::getHealth);
        boss.setHealth(baseline - 19);
        float seen = body.readOpponent(boss);
        check(raw == candidate && seen == baseline && storage(boss) == baseline
                && VitalSuppressionService.protectedHealth(boss) == baseline, "Armed getter " + raw + "/" + seen + "/" + storage(boss));
        boss.testRead = false;
        var hold = wallet.reserve(wallet.current(), 50);
        check(hold != null && wallet.current() == 0, "Could not occupy CP");
        body.strike(level, boss, 8);
        check(!EntityAbilityService.isRunning(boss, REFLECTION) && Float.isNaN(VitalSuppressionService.protectedHealth(boss)), "Ledger still armed");
        boss.setHealth(baseline - 19);
        boss.testRead = true;
        float unprotected = body.readOpponent(boss);
        check(unprotected == candidate && storage(boss) == baseline - 19, "Unprotected read " + unprotected + "/" + storage(boss));
        boss.testRead = false;
        wallet.release(hold);
        AcademyCraft.LOGGER.info("ACCELERATOR_DEFENSE {} incoming=1200 cpPaid={} raw={} armedRead={} armedStored={} exhaustedRead={} exhaustedStored={}",
                body.getClass().getSimpleName(), paid, raw, seen, baseline, unprotected, storage(boss));
    }

    private static float storage(LivingEntity entity) {
        return entity.getEntityData().get(LivingHealthDataAccessor.academy$healthAccessor());
    }

    @Override public void close() {
        try { source.close(); } catch (Exception e) { throw new IllegalStateException(e); }
    }
    private static void check(boolean ok, String detail) { if (!ok) throw new AssertionError(detail); }

    static final class ProbeBoss extends AcceleratorBoss {
        boolean testRead;
        float answer;
        ProbeBoss(ServerLevel level) { super(TYPE.get(), level); }
        @Override public float getHealth() { return testRead ? answer : super.getHealth(); }
    }

    private abstract static class Body extends IronGolem {
        float lastReadAtAttack;
        Body(ServerLevel level) { super(EntityTypes.IRON_GOLEM, level); }
        @Override protected void registerGoals() {}
        abstract void aim(LivingEntity enemy);
        abstract boolean aimedAt(LivingEntity enemy);
        float readOpponent(LivingEntity enemy) { return enemy.getHealth(); }
        net.minecraft.world.damagesource.DamageSource attackSource() { return damageSources().mobAttack(this); }
        void strike(ServerLevel level, LivingEntity enemy, float damage) {
            lastReadAtAttack = readOpponent(enemy);
            enemy.invulnerableTime = 0;
            enemy.hurtServer(level, attackSource(), damage);
        }
    }
    private static final class Brain { LivingEntity target; }
    private static final class FlashBody extends Body {
        final Brain controller = new Brain();
        FlashBody(ServerLevel level) { super(level); }
        void aim(LivingEntity enemy) { controller.target = enemy; }
        boolean aimedAt(LivingEntity enemy) { return controller.target == enemy; }
        @Override public float getHealth() { return getMaxHealth(); }
        @Override public double getAttributeValue(net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute) {
            return attribute.equals(Attributes.MAX_HEALTH) ? Double.POSITIVE_INFINITY : super.getAttributeValue(attribute);
        }
        @Override void strike(ServerLevel level, LivingEntity enemy, float damage) {
            teleportTo(enemy.getX() + 1, enemy.getY(), enemy.getZ());
            super.strike(level, enemy, damage);
        }
    }
    private static final class RuneBody extends Body {
        LivingEntity lock;
        private int rune;
        RuneBody(ServerLevel level) { super(level); }
        void aim(LivingEntity enemy) { lock = enemy; }
        boolean aimedAt(LivingEntity enemy) { return lock == enemy; }
        @Override net.minecraft.world.damagesource.DamageSource attackSource() { return damageSources().indirectMagic(this, this); }
        @Override public void setHealth(float value) { super.setHealth(value); rune = Float.floatToIntBits(super.getHealth()) ^ 0x721a; }
        @Override public float getHealth() { return rune == 0 ? super.getHealth() : Float.intBitsToFloat(rune ^ 0x721a); }
    }
    private static final class StringBody extends Body {
        private String life;
        StringBody(ServerLevel level) { super(level); }
        void aim(LivingEntity enemy) { setTarget(enemy); }
        boolean aimedAt(LivingEntity enemy) { return false; } // Exercises the vanilla Mob target path.
        @Override public void setHealth(float value) { super.setHealth(value); life = Float.toString(super.getHealth()); }
        @Override public float getHealth() { return life == null ? super.getHealth() : Float.parseFloat(life); }
    }
    private static final class TruthState { UUID target; float health; }
    private static final class TruthBody extends Body {
        final TruthState truth = new TruthState();
        TruthBody(ServerLevel level) { super(level); }
        void aim(LivingEntity enemy) { truth.target = enemy.getUUID(); }
        boolean aimedAt(LivingEntity enemy) { return enemy.getUUID().equals(truth.target); }
        @Override void strike(ServerLevel level, LivingEntity enemy, float damage) {
            if (aimedAt(enemy) && distanceToSqr(enemy) < 32 * 32) super.strike(level, enemy, damage);
        }
        @Override public void setHealth(float value) { super.setHealth(value); if (truth != null) truth.health = super.getHealth(); }
        @Override public float getHealth() { return truth == null ? super.getHealth() : truth.health; }
    }
}
