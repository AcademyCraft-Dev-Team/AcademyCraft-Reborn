package org.academy.internal.server.entity.gametest;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import org.academy.AcademyCraft;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.entity.EntityExecutionService;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.world.damagesource.CTAEntityActuallyHurt;
import org.academy.internal.common.world.damagesource.DamageTypes;

/** Reflection is restricted to this test of the actual installed, unchanged third-party artifact. */
final class AliceBossDamageChecks {
    private AliceBossDamageChecks() {}

    static void verify(GameTestHelper helper, ServerPlayer player) {
        if (!ModList.get().isLoaded("academy_alice")) return;
        try {
            var bossClass = Class.forName("cn.academy.alice.world.entity.IzayoiBoss");
            var type = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.fromNamespaceAndPath("academy_alice", "izayoi_boss"));
            if (type == null) throw new IllegalStateException("Real Alice boss entity type is unavailable");
            var constructor = bossClass.getConstructor(EntityType.class, Level.class);
            var phase = bossClass.getDeclaredField("phase");
            var retreats = bossClass.getDeclaredField("retreatsRemaining");
            var retreating = bossClass.getDeclaredField("retreating");
            var internalWrite = bossClass.getDeclaredField("internalHealthWrite");
            var allowRemoval = bossClass.getDeclaredField("allowRemoval");
            for (var field : new java.lang.reflect.Field[]{phase, retreats, retreating, internalWrite, allowRemoval})
                field.setAccessible(true);
            var control = (LivingEntity) constructor.newInstance(type, helper.getLevel());
            var activeAttachment = org.academy.internal.common.attachment.AttachmentTypes.CROSSING_THE_ABYSS_ACTIVE.get();
            boolean wasActive = player.getData(activeAttachment);
            try {
                player.setData(activeAttachment, false);
                phase.setInt(control, 0);
                retreats.setInt(control, 3);
                retreating.setBoolean(control, false);
                control.getAttribute(Attributes.MAX_HEALTH).setBaseValue(300);
                control.getAttribute(Attributes.ARMOR).setBaseValue(0);
                control.getAttribute(Attributes.ARMOR_TOUGHNESS).setBaseValue(0);
                internalWrite.setBoolean(control, true);
                control.setHealth(300);
                internalWrite.setBoolean(control, false);
                ((Mob) control).setNoAi(true);
                control.setNoGravity(true);
                control.setPos(helper.absoluteVec(new net.minecraft.world.phys.Vec3(12, 4, 8)));
                helper.getLevel().addFreshEntity(control);
                var ordinary = player.damageSources().playerAttack(player);
                helper.assertTrue(!org.academy.internal.common.authority.VectorIntegrityRuntime.isVectorDamage(ordinary),
                        "An inactive Accelerator ordinary attack entered the protected damage branch");
                org.academy.api.common.damage.DamageComposition.hurt(control, helper.getLevel(), ordinary, 120, 0);
                helper.assertTrue(Math.abs(control.getHealth() - 255) < .05f,
                        "Ordinary attack without Abyss lost the real boss's 15% phase defense: " + control.getHealth());
                new CTAEntityActuallyHurt(control).actuallyHurt(ordinary, 120, true);
                helper.assertTrue(Math.abs(control.getHealth() - 210) < .05f,
                        "Ordinary-source CTA without Abyss lost the original external wrapper: " + control.getHealth());
            } finally {
                player.setData(activeAttachment, wasActive);
                allowRemoval.setBoolean(control, true);
                control.discard();
            }
            float[] maxima = {300, 666, 777, 1000};
            var source = SkillDamageSource.of(player, Skills.WHITE_WING.get(), DamageTypes.CTA);
            for (int stage = 0; stage < maxima.length; stage++) {
                for (boolean withdrawing : new boolean[]{false, true}) {
                    var boss = (LivingEntity) constructor.newInstance(type, helper.getLevel());
                    try {
                        phase.setInt(boss, stage);
                        retreats.setInt(boss, 3 - stage);
                        retreating.setBoolean(boss, withdrawing);
                        boss.getAttribute(Attributes.MAX_HEALTH).setBaseValue(maxima[stage]);
                        internalWrite.setBoolean(boss, true);
                        boss.setHealth(maxima[stage]);
                        internalWrite.setBoolean(boss, false);
                        ((Mob) boss).setNoAi(true);
                        boss.setNoGravity(true);
                        boss.setPos(helper.absoluteVec(new net.minecraft.world.phys.Vec3(12, 4, 8)));
                        helper.getLevel().addFreshEntity(boss);
                        float hit = maxima[stage] * .2f;
                        helper.assertTrue(new CTAEntityActuallyHurt(boss).actuallyHurt(source, hit, true),
                                "Real Alice CTA was short-circuited in phase " + stage + ", retreat=" + withdrawing);
                        float expected = maxima[stage] - hit;
                        helper.assertTrue(Math.abs(boss.getHealth() - expected) < .05f,
                                "Real Alice phase cap changed final intended damage: phase=" + stage
                                        + " retreat=" + withdrawing + " health=" + boss.getHealth() + " expected=" + expected);
                        boss.setHealth(maxima[stage]);
                        helper.assertTrue(Math.abs(boss.getHealth() - expected) < .05f,
                                "Real Alice restored health above the active source ceiling");
                        if (withdrawing) {
                            helper.assertTrue(org.academy.api.common.damage.DamageComposition.hurt(boss, helper.getLevel(),
                                            player.damageSources().playerAttack(player), 1, 0),
                                    "Real retreat override returned before the owned damage call-site scope");
                            expected -= 1;
                            helper.assertTrue(Math.abs(boss.getHealth() - expected) < .05f,
                                    "Retreating real boss escaped the attributed ordinary call-site ceiling");
                        }
                        int id = boss.getId();
                        var uuid = boss.getUUID();
                        new CTAEntityActuallyHurt(boss).actuallyHurt(source, expected + 1, true);
                        helper.assertTrue(EntityExecutionService.isTerminal(boss) && boss.getHealth() == 0
                                        && helper.getLevel().getEntity(id) == null && helper.getLevel().getEntity(uuid) == null,
                                "Real Alice zero-health instance survived: phase=" + stage + " retreat=" + withdrawing);
                    } finally {
                        allowRemoval.setBoolean(boss, true);
                        boss.discard();
                    }
                }
            }
            AcademyCraft.LOGGER.info("ALICE_BOSS_DAMAGE_GAME_TEST_PASSED real_class={} phases=4 retreat_states=2 inactive_controls=2", bossClass.getName());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Installed Alice boss API changed", failure);
        }
    }
}
