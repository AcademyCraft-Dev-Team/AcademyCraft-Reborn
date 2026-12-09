package org.academy.validation;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.ability.EntityAbilityService;
import org.academy.api.server.damage.LivingDamageIntentEvent;
import org.academy.api.server.entity.VitalSuppressionService;
import org.academy.inverse.neoforge.boss.AcceleratorBoss;
import org.academy.mixin.common.LivingHealthDataAccessor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class GetterDuels {
    private static final float INITIAL = 1000;
    private static final Identifier REFLECTION = Identifier.parse("academy:vector_reflection");
    private final ServerLevel level;
    private final Vec3 origin;
    private AcceleratorBoss boss;
    private Opponent opponent;
    private int encounter, ticks, strikes, hits, preliminaryHits;
    private float bossHealth, controlLoss;
    private boolean sawAbyss;
    private final Map<UUID, Float> faithVault = new HashMap<>();
    private final StringBuilder failures = new StringBuilder();

    GetterDuels(ServerLevel level, Vec3 origin) {
        this.level = level;
        this.origin = origin;
    }

    void onHit(LivingDamageIntentEvent event) {
        if (opponent != null && event.getEntity() == opponent && event.source().getEntity() == boss
                && event.source() instanceof SkillDamageSource && event.damage() > 0) hits++;
    }

    boolean tick() {
        if (opponent == null) start();
        ticks++;
        if (ticks == 350) {
            var cp = EntityAbilityService.inspect(boss).orElseThrow().cp();
            throw new AssertionError("Timed out in " + opponent.getClass().getSimpleName()
                    + ": hits=" + hits + ", abyss=" + sawAbyss + ", strikes=" + strikes
                    + ", move=" + boss.move() + ", locked=" + (boss.getTarget() == opponent)
                    + ", getter=" + opponent.getHealth() + ", backing=" + opponent.backing()
                    + ", protected=" + VitalSuppressionService.protectedHealth(opponent) + ", cp=" + cp.current());
        }
        if (ticks < 20) return false;
        check(EntityAbilityService.isRunning(boss, REFLECTION), "Boss reflection inactive");
        if (ticks == 20) {
            bossHealth = boss.getHealth();
            check(bossHealth == 500 && bossHealth == boss.getMaxHealth() && boss.getTarget() == null, "Unexpected starting boss state");
            opponent.setTarget(boss);
        }
        if (ticks == 20 || ticks % 16 == 0) {
            if (opponent.strike(level, boss)) strikes++;
        }
        check(boss.isAlive() && boss.getHealth() == bossHealth && storedBossHealth() == bossHealth,
                "Boss HP changed at tick " + ticks + ": " + boss.getHealth() + "/" + storedBossHealth());
        if (!sawAbyss && boss.move() == AcceleratorBoss.Move.ABYSS) {
            preliminaryHits = hits;
            check(hits > 0 && opponent.getHealth() == INITIAL && opponent.backing() == INITIAL
                    && VitalSuppressionService.rawRead(opponent, opponent::getHealth) == INITIAL, "Ordinary round did not stall");
            sawAbyss = true;
        }
        if (!sawAbyss || hits <= preliminaryHits || !VitalSuppressionService.isSuppressed(opponent)) return false;
        float getter = opponent.getHealth();
        float raw = VitalSuppressionService.rawRead(opponent, opponent::getHealth);
        float backing = opponent.backing();
        if (hits - preliminaryHits < 3 && getter == INITIAL) return false;
        boolean locked = boss.getTarget() == opponent;
        opponent.setHealth(INITIAL);
        if (strikes == 0 || !locked || !(getter > 0 && getter < INITIAL) || raw != getter || backing != raw
                || opponent.getHealth() != getter || opponent.backing() != backing
                || VitalSuppressionService.rawRead(opponent, opponent::getHealth) != raw)
            failures.append(" ").append(opponent.getClass().getSimpleName()).append(" (see ACCELERATOR_GETTER_DUEL)");
        AcademyCraft.LOGGER.info("ACCELERATOR_GETTER_DUEL {} tick={} strikes={} aimed={} controlLoss={} bossBefore={} bossAfter={} bossStored={} ordinaryHits={} abyssHits={} initial={} getter={} rawGetter={} backing={}",
                opponent.getClass().getSimpleName(), ticks, strikes, locked, controlLoss, bossHealth, boss.getHealth(), storedBossHealth(),
                preliminaryHits, hits - preliminaryHits, INITIAL, getter, raw, backing);
        EntityAbilityService.stopAll(boss);
        boss.discard();
        opponent.discard();
        faithVault.clear();
        opponent = null;
        if (++encounter != 2) return false;
        check(failures.isEmpty(), "Duel assertions:" + failures);
        return true;
    }

    private float storedBossHealth() {
        return boss.getEntityData().get(LivingHealthDataAccessor.academy$healthAccessor());
    }

    private void start() {
        ticks = strikes = hits = preliminaryHits = 0;
        sawAbyss = false;
        boss = AcceleratorBoss.TYPE.get().create(level, EntitySpawnReason.COMMAND);
        boss.setPos(origin);
        level.addFreshEntity(boss);
        opponent = encounter == 0 ? new Steve(level) : new Faith(level, faithVault);
        opponent.setPos(origin.add(3, 0, 0));
        opponent.setNoGravity(true);
        opponent.getAttribute(Attributes.MAX_HEALTH).setBaseValue(INITIAL);
        opponent.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        opponent.initialize(INITIAL - 17);
        check(opponent.getHealth() == INITIAL - 17, "Getter does not follow its backing store");
        opponent.initialize(INITIAL);
        opponent.initializeDisplay();
        opponent.setHealth(7);
        check(opponent.getHealth() == INITIAL && opponent.backing() == INITIAL, "Unrestricted vanilla setter");
        level.addFreshEntity(opponent);
        var control = EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.COMMAND);
        control.setPos(origin.add(2, 0, 0));
        level.addFreshEntity(control);
        try {
            float before = control.getHealth();
            check(opponent.strike(level, control), "Control out of reach");
            controlLoss = before - control.getHealth();
            check(controlLoss > 0, "Attack did not damage unprotected receiver");
        } finally {
            control.discard();
        }
    }

    private static void check(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }

    private abstract static class Opponent extends IronGolem {
        Opponent(ServerLevel level) { super(EntityTypes.IRON_GOLEM, level); }
        void initializeDisplay() { super.setHealth(backing()); }
        @Override protected void registerGoals() {}
        @Override public void setHealth(float value) {}
        abstract void initialize(float value);
        abstract float backing();
        abstract boolean strike(ServerLevel level, LivingEntity target);
    }

    private static final class Steve extends Opponent {
        Steve(ServerLevel level) { super(level); }
        // The vanilla proxy's synchronized name carries the UUID-bound string to its vanilla client.
        @Override void initialize(float value) {
            setCustomName(Component.literal(Integer.toHexString(Float.floatToRawIntBits(value) ^ getUUID().hashCode())));
        }
        @Override float backing() {
            var encoded = getCustomName();
            return encoded == null ? INITIAL : Float.intBitsToFloat(Integer.parseUnsignedInt(encoded.getString(), 16) ^ getUUID().hashCode());
        }
        @Override public float getHealth() { return backing(); }
        @Override boolean strike(ServerLevel level, LivingEntity target) {
            if (distanceToSqr(target) > 4 * 4) return false;
            target.hurtServer(level, damageSources().mobAttack(this), 0);
            float hp = target.getHealth();
            target.setHealth(hp - Math.max(1f / 12, Math.abs(Math.max(target.getMaxHealth(), hp) / 240)));
            return true;
        }
    }

    private static final class Faith extends Opponent {
        private final Map<UUID, Float> vault;
        private final Map<UUID, Float> lastTargetHealth = new HashMap<>();
        Faith(ServerLevel level, Map<UUID, Float> vault) {
            super(level);
            this.vault = vault;
        }
        @Override void initialize(float value) { vault.put(getUUID(), value); }
        @Override float backing() { return vault == null ? INITIAL : vault.getOrDefault(getUUID(), INITIAL); }
        @Override public float getHealth() { return backing(); }
        @Override boolean strike(ServerLevel level, LivingEntity target) {
            if (distanceToSqr(target) > 4.8 * 4.8) return false;
            float hp = target.getHealth();
            float next = Math.max(0, Math.min(hp, lastTargetHealth.getOrDefault(target.getUUID(), hp)) - 52);
            lastTargetHealth.put(target.getUUID(), next);
            target.invulnerableTime = 0;
            target.hurtServer(level, damageSources().mobAttack(this), 52);
            target.setHealth(Math.min(target.getHealth(), next));
            return true;
        }
    }
}
