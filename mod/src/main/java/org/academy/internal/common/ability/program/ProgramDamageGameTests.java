package org.academy.internal.common.ability.program;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import org.academy.api.common.ability.program.ProgramActionTransaction;
import org.academy.api.common.attribute.PlayerAttributes;
import org.academy.api.common.damage.DamageComposition;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.academy.api.server.damage.LivingDamageIntentEvent;
import org.academy.api.server.entity.EntityExecutionService;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.world.damagesource.DamagePenetrationGameTests;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.academy.internal.server.damage.HealthLossGuards;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

public final class ProgramDamageGameTests {
    private ProgramDamageGameTests() {
    }

    public static void verify(GameTestHelper helper, ServerPlayer player, LivingEntity target, ServerPlayer defender) {
        var system = AbilitySystemServer.getSystem(player);
        var id = player.getUUID();
        system.setPlayerAbilityCategory(id, AbilityCategories.ACCELERATOR.get());
        system.setPlayerLevel(id, 5);
        var skill = Skills.CROSSING_THE_ABYSS.get();
        system.addPlayerSkill(player, skill.getKeyString());
        if (!skill.isEnabled(player)) system.toggleSkill(id, skill.getKeyString());
        player.setData(AttachmentTypes.CROSSING_THE_ABYSS_ACTIVE.get(), true);
        helper.assertTrue(!ProgramSpacePolicy.canProject(player) && !ProgramSpacePolicy.hasCrossed(player),
                "Damage mode granted projection or a temporary chunk lease");
        DamagePenetrationGameTests.reset(player, false, 0);
        DamagePenetrationGameTests.reset(target, true, 50);
        DamagePenetrationGameTests.reset(defender, true, 50);
        defender.snapTo(target.position());
        var victim = defender.getUUID();
        system.setPlayerAbilityCategory(victim, AbilityCategories.ACCELERATOR.get());
        system.setPlayerLevel(victim, 4);
        var reflection = Skills.VECTOR_REFLECTION.get();
        system.addPlayerSkill(defender, reflection.getKeyString());
        var data = system.getPlayerData(victim);
        data.setAcademyMaxCp(1000);
        data.getCpData().setMaxCP(1000);
        data.getCpData().setAvailableCP(1000);
        Objects.requireNonNull(defender.getAttribute(PlayerAttributes.TRUE_RESISTANCE)).setBaseValue(2);
        reflection.toggle(defender);
        helper.assertTrue(VectorReflection.Server.usesFullInstanceProtection(defender), "Reflection not active");
        var cp = system.getPlayerAvailableCP(victim);
        var source = SkillDamageSource.of(player, Skills.VECTOR_BLAST.get(), DamageTypes.VEC);
        var calls = new int[3];
        Consumer<LivingDamageIntentEvent> intent = event -> {
            if (event.getEntity() == target || event.getEntity() == defender) {
                if (event.projectionApplied()) calls[2]++;
                else calls[0]++;
            }
        };
        Consumer<LivingIncomingDamageEvent> incoming = event -> {
            if (event.getEntity() == target || event.getEntity() == defender) {
                calls[1]++;
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(intent);
        NeoForge.EVENT_BUS.addListener(incoming);
        try {
            var action = ProgramDamage.bind(() -> {
                var origin = ProgramDamage.capture();
                helper.assertTrue(origin != null, "Missing abyss action");
                helper.assertTrue(ProgramDamage.hurt(origin, target, source, 25, 10, null, () -> false),
                        "Abyss hit rejected");
                helper.assertTrue(target.getHealth() == 975 && target.getAbsorptionAmount() == 50,
                        "Original skill amount must lower health exactly once");
                target.setHealth(1000);
                helper.assertTrue(target.getHealth() == 975, "Abyss ceiling missing");
                helper.assertTrue(ProgramDamage.hurt(origin, target, source, 30, 0, null, () -> false)
                        && target.getHealth() == 945, "Abyss hit did not accumulate");
                target.setHealth(1000);
                helper.assertTrue(target.getHealth() == 945, "Healing bypassed the abyss ceiling");
                helper.assertTrue(target.getEntityData().get(LivingEntity.DATA_HEALTH_ID) == 945,
                        "Physical health did not follow projection");
                helper.assertTrue(!ProgramDamage.hurt(origin, defender, source, 25, 0, null, () -> false),
                        "Program bypassed reflection on activation");
                VectorReflection.Server.maintainProtection(defender);
                helper.assertTrue(defender.getHealth() == 1000 && defender.getAbsorptionAmount() == 50
                                && defender.getData(AttachmentTypes.VECTOR_OWNER_HEALTH).health() == 1000
                                && defender.getEntityData().get(LivingEntity.DATA_HEALTH_ID) == 1000
                                && system.getPlayerAvailableCP(victim) < cp,
                        "Reflection: health=" + defender.getHealth() + ", absorption=" + defender.getAbsorptionAmount()
                                + ", owner=" + defender.getData(AttachmentTypes.VECTOR_OWNER_HEALTH).health()
                                + ", stored=" + defender.getEntityData().get(LivingEntity.DATA_HEALTH_ID)
                                + ", CP=" + cp + " -> " + system.getPlayerAvailableCP(victim));
                helper.assertTrue(!ProgramDamage.hurt(origin, defender, source, 10, 0, null, () -> false)
                                && defender.getHealth() == 1000 && ProgramDamage.suppressedTargets(player) == 1,
                        "Program suppressed a protected target");
                return ProgramActionTransaction.Undo.NONE;
            }, player, UUID.randomUUID(), 1, skill.getKey());
            action.apply();
            ProgramDamage.release(player);
            helper.assertTrue(!SkillDamageUtil.applyVerifiedTrueHealth(defender, source, 1000)
                            && defender.getHealth() == 1000 && !EntityExecutionService.isTerminal(defender)
                            && ProgramDamage.suppressedTargets(player) == 0,
                    "Direct lethal abyss loss bypassed reflection");
            reflection.toggle(defender);
            VectorReflection.Server.clearProtection(defender);
            helper.assertTrue(SkillDamageUtil.applyVerifiedTrueHealth(defender, source, 25)
                            && defender.getHealth() == 975 && defender.getAbsorptionAmount() == 50,
                    "Resistance reduced abyss loss after reflection stopped");
            target.setHealth(1000);
            helper.assertTrue(target.getHealth() == 1000, "Released ceiling still clamps healing");
            var composed = SkillDamageSource.of(player, Skills.ELECTRICAL_CONTACT.get());
            helper.assertTrue(DamageComposition.hurt(
                            target, helper.getLevel(), composed, 20, 10) && target.getHealth() == 980,
                    "Composed attack entered vanilla damage");
            var result = HealthLossGuards.protectDeath(target, 1,
                    () -> SkillDamageUtil.applyVerifiedTrueHealth(target, source, 1000));
            helper.assertTrue(result.value() && !result.preventedDeath() && target.dead
                            && target.getHealth() == 0 && !target.isAlive(),
                    "Lethal abyss loss must complete without defensive admission: result=" + result
                            + ", dead=" + target.dead + ", health=" + target.getHealth());
            helper.assertTrue(calls[0] == 0 && calls[1] == 0, "Abyss loss entered ordinary damage callbacks");
            helper.assertTrue(calls[2] == 5, "Each abyss hit must publish exactly one projection, got " + calls[2]);
        } catch (Exception failure) {
            throw new IllegalStateException("Abyss settlement failed: " + failure, failure);
        } finally {
            NeoForge.EVENT_BUS.unregister(intent);
            NeoForge.EVENT_BUS.unregister(incoming);
            ProgramDamage.release(player);
            if (VectorReflection.Server.usesFullInstanceProtection(defender)) reflection.toggle(defender);
            VectorReflection.Server.clearProtection(defender);
        }
    }
}
