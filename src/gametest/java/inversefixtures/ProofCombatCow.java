package inversefixtures;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.level.Level;

/** Foreign-package fixture: the Agent must prove these pools without a hard-coded mod adapter. */
public final class ProofCombatCow extends Cow {
    private float life = 40;
    private float barrier = 20;
    private float energyShield = 100;
    public boolean rejectWrites;
    public ProofCombatCow(Level level) { super(EntityTypes.COW, level); }
    public float getLife() { return life; }
    public void setLife(float value) { if (!rejectWrites) life = value; }
    public float getBarrier() { return barrier; }
    public void setBarrier(float value) { if (!rejectWrites) barrier = value; }
    public float getEnergyShield() { return energyShield; }
    public void setEnergyShield(float value) { energyShield = value; }
    @Override public float getHealth() { return getLife(); }
    @Override public void setHealth(float value) { setLife(value); }
    @Override public boolean isAlive() { return getLife() > 0; }
    @Override public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        setLife(getLife() - amount);
        return true;
    }
    public void absorbDamage(DamageSource source, float amount) { setBarrier(getBarrier() - amount); }
    public void hurtEnergy(DamageSource source, float amount) { setEnergyShield(getEnergyShield() - amount); }
}
