package org.academy.internal.common.entitycontrol;

import org.academy.api.server.damage.HealthDamageObservations;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HealthGetterStorageCalibrationTest {

    @Test
    void calibratesAndWritesInverseAccumulationBoss() {
        var boss = new InverseAccumulationBoss();
        assertTrue(HealthGetterStorage.writeCalibratedForTest(boss, InverseAccumulationBoss.class, boss::getHealth, 320.0f));
        assertEquals(320.0f, boss.getHealth(), 0.05f);
        assertEquals(180.0f, boss.totalDamageTaken, 0.05f);

        assertTrue(HealthGetterStorage.writeCalibratedForTest(boss, InverseAccumulationBoss.class, boss::getHealth, 0.0f));
        assertEquals(0.0f, boss.getHealth(), 0.05f);
        assertTrue(boss.totalDamageTaken >= 500.0f);
        HealthGetterStorage.clearCalibrated(boss);
    }

    @Test
    void calibratesAndWritesSignInvertedBoss() {
        var boss = new SignInvertedBoss();
        assertTrue(HealthGetterStorage.writeCalibratedForTest(boss, SignInvertedBoss.class, boss::getHealth, 125.0f));
        assertEquals(125.0f, boss.getHealth(), 0.05f);
        assertEquals(-125.0f, boss.negHp, 0.05f);

        assertTrue(HealthGetterStorage.writeCalibratedForTest(boss, SignInvertedBoss.class, boss::getHealth, 0.0f));
        assertEquals(0.0f, boss.getHealth(), 0.05f);
        HealthGetterStorage.clearCalibrated(boss);
    }

    @Test
    void pushesPastZeroOnStrictNegativeZeroLethalBoundary() {
        var boss = new StrictNegativeZeroBoss();
        assertTrue(HealthGetterStorage.writeCalibratedForTest(boss, StrictNegativeZeroBoss.class, boss::getHealth, 50.0f));
        assertEquals(50.0f, boss.getHealth(), 1.0f);

        assertTrue(HealthGetterStorage.writeCalibratedForTest(boss, StrictNegativeZeroBoss.class, boss::getHealth, 0.0f));
        assertEquals(0.0f, boss.getHealth(), 0.05f);
        assertTrue(boss.rawHp < 0, "Lethal write must push past zero when only strictly negative values yield 0 HP");
        HealthGetterStorage.clearCalibrated(boss);
    }

    @Test
    void evictsStaleCalibratedSlotOnPhaseSwitch() {
        var boss = new MultiPhaseStorageBoss();
        assertTrue(HealthGetterStorage.writeCalibratedForTest(boss, MultiPhaseStorageBoss.class, boss::getHealth, 250.0f));
        assertEquals(250.0f, boss.getHealth(), 0.05f);

        boss.secondPhase = true;
        assertTrue(HealthGetterStorage.writeCalibratedForTest(boss, MultiPhaseStorageBoss.class, boss::getHealth, 180.0f));
        assertEquals(180.0f, boss.getHealth(), 0.05f);
        HealthGetterStorage.clearCalibrated(boss);
    }

    @Test
    void bypassDamageCapPreservesCapOutsideAcademyScope() {
        assertFalse(HealthDamageObservations.isAcademyAttackActive());
        assertEquals(21.0f, HealthDamageObservations.bypassDamageCap(200.0f, 21.0f, 200.0f), 0.001f);
        assertEquals(5.0f, HealthDamageObservations.bypassDamageCap(5.0f, 21.0f, 5.0f), 0.001f);
        assertEquals(21.0, HealthDamageObservations.bypassDamageCap(21.0, 200.0, 200.0), 0.001);
    }

    /**
     * Simulates legendary_monsters IAnimatedBoss: getHealth() = max(0, maxHealth - totalDamageTaken).
     */
    static final class InverseAccumulationBoss {
        private final float maxHealth = 500.0f;
        private float totalDamageTaken = 0.0f;

        public float getMaxHealth() {
            return maxHealth;
        }

        public float getHealth() {
            return Math.max(0.0f, getMaxHealth() - this.totalDamageTaken);
        }
    }

    /**
     * Simulates sign-inverted storage: positive health is stored as a negative number (-negHp).
     */
    static final class SignInvertedBoss {
        private float negHp = -200.0f;

        public float getHealth() {
            return Math.max(0.0f, -this.negHp);
        }
    }

    /**
     * Simulates strict negative-to-zero boundary (hp < 0 ? 0 : hp, plus +1 offset at 0).
     */
    static final class StrictNegativeZeroBoss {
        private int rawHp = 100;

        public float getHealth() {
            return this.rawHp < 0 ? 0.0f : (this.rawHp + 1.0f);
        }
    }

    /**
     * Simulates a multi-phase boss that switches backing health fields mid-fight.
     */
    static final class MultiPhaseStorageBoss {
        boolean secondPhase;
        private float phase1Damage = 0.0f;
        private float phase2Hp = 300.0f;

        public float getHealth() {
            return secondPhase ? Math.max(0.0f, phase2Hp) : Math.max(0.0f, 400.0f - phase1Damage);
        }
    }
}
