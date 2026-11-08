package org.academy.internal.common.compat;

/** Duck interface installed only on Iron's Spellbooks' audited shield entity. */
public interface IronsShieldAccess {
    float academy$rawShieldHealth();
    void academy$writeShieldHealth(float amount);
    void academy$shieldHealthCeiling(float ceiling);
}
