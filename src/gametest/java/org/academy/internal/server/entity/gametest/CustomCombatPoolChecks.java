package org.academy.internal.server.entity.gametest;

import inversefixtures.ProofCombatCow;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.academy.api.server.entity.CombatHealthAdapters;
import org.academy.api.server.entity.ShieldSuppressionService;
import org.academy.api.server.entity.VitalSuppressionService;
import org.academy.internal.common.entitycontrol.EntityControlApi;

/** Called with an already enabled Abyss owner; all pools are inferred from fixture bytecode. */
final class CustomCombatPoolChecks {
    static void verify(GameTestHelper helper, ServerPlayer player) {
        if (!net.neoforged.fml.ModList.get().isLoaded("academy_inverse_reasoning")) return;
        var subject = new ProofCombatCow(helper.getLevel());
        subject.getAttribute(Attributes.MAX_HEALTH).setBaseValue(40);
        subject.setHealth(40); subject.setNoAi(true); subject.setNoGravity(true);
        subject.setPos(helper.absoluteVec(new net.minecraft.world.phys.Vec3(8, 4, 4)));
        helper.getLevel().addFreshEntity(subject);
        try {
            helper.assertTrue(CombatHealthAdapters.resolve(subject) != null,
                    "A proven alternate health getter did not become the authoritative combat pool");
            var source = player.damageSources().playerAttack(player);
            subject.hurtServer(helper.getLevel(), source, 6);
            helper.assertTrue(subject.getLife() == 34 && subject.getHealth() == 34
                            && VitalSuppressionService.isSuppressed(subject),
                    "Custom direct damage did not use the proved health getter/setter");
            subject.setLife(40);
            helper.assertTrue(subject.getLife() == 34, "Custom setter bypassed its health ceiling");
            subject.rejectWrites = true;
            subject.hurtServer(helper.getLevel(), source, 4);
            helper.assertTrue(subject.getLife() == 30 && subject.getHealth() == 30
                            && EntityControlApi.getAuthoritativeHealth(subject) == 34,
                    "Refused custom storage prevented the expected health projection");
            subject.absorbDamage(source, 5);
            helper.assertTrue(subject.getBarrier() == 15 && subject.getLife() == 30,
                    "Custom shield intent was lost or charged against health");
            subject.absorbDamage(source, 4);
            helper.assertTrue(subject.getBarrier() == 11 && subject.getLife() == 30,
                    "Repeated custom shield intent double-counted or ignored the projected shield");
            helper.assertTrue(ShieldSuppressionService.snapshot(subject).stream().anyMatch(pool ->
                            pool.pool().getNamespace().equals("academy_inverse_reasoning")),
                    "Proved custom shield was not registered through the common pool API");
            subject.hurtEnergy(source, 5);
            subject.setEnergyShield(100);
            helper.assertTrue(subject.getEnergyShield() == 100 && subject.getLife() == 30,
                    "Name-only energy shield was mistaken for a combat shield or health pool");
        } finally { subject.discard(); }
    }
}
