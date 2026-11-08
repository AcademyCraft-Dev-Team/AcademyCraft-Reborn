package org.academy.internal.common.compat;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.entity.PartEntity;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.entity.ShieldPoolAdapter;
import org.academy.api.server.entity.ShieldSuppressionService;

/** Explicit shield-HP integration, with no Iron's Spellbooks compile/runtime dependency. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class IronsShieldPoolAdapter implements ShieldPoolAdapter {
    public static final Identifier POOL = Identifier.fromNamespaceAndPath("irons_spellbooks", "shield_health");
    public static final IronsShieldPoolAdapter INSTANCE = new IronsShieldPoolAdapter();

    private IronsShieldPoolAdapter() {}

    @SubscribeEvent
    public static void onServerStarting(ServerStartingEvent event) {
        ShieldSuppressionService.register(INSTANCE);
    }

    @Override public Identifier id() { return POOL; }

    @Override public boolean supports(Entity subject) {
        return canonicalSubject(subject) instanceof IronsShieldAccess;
    }

    @Override public Entity canonicalSubject(Entity subject) {
        if (subject instanceof PartEntity<?> part && part.getParent() instanceof IronsShieldAccess) {
            return part.getParent();
        }
        return subject;
    }

    @Override public float current(Entity subject) {
        float stored = ((IronsShieldAccess) canonicalSubject(subject)).academy$rawShieldHealth();
        // Iron's takeDamage can leave negative HP; its tick treats every value <= 0 as broken.
        return Float.isFinite(stored) ? Math.max(0.0f, stored) : stored;
    }

    @Override public void writeCurrent(Entity subject, float amount) {
        ((IronsShieldAccess) canonicalSubject(subject)).academy$writeShieldHealth(amount);
    }

    @Override public void setCeiling(Entity subject, float ceiling) {
        ((IronsShieldAccess) canonicalSubject(subject)).academy$shieldHealthCeiling(ceiling);
    }
}
