package org.academy.api.server.ability;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.academy.api.common.ability.AbilityCategory;
import org.academy.api.common.ability.AbilityFactorProfile;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.program.ProgramTargetResolver;

import java.util.List;

public interface AbilityTests {
    boolean hasHealthOffset(LivingEntity entity);

    List<AbilityFactorProfile> builtinProfiles();

    void resetDamage(LivingEntity target, boolean protection, float absorption);

    void verifyPenetration(GameTestHelper helper, ServerPlayer attacker, LivingEntity target, List<Hit> hits);

    void initialize(GameTestHelper helper, ServerPlayer player, AbilityCategory category, int level, float capacity);

    ServerPlayer player(GameTestHelper helper, int x);

    void check(GameTestHelper helper, boolean condition, String message);

    void verifyNormals(GameTestHelper helper, ServerPlayer player, List<ProgramTargetResolver> runtimes);

    void clearHealthOffset(LivingEntity entity);

    void afterEntityTick(EntityTickEvent.Post event);

    long healthOffset(LivingEntity entity);

    long lastHit(LivingEntity entity);

    record Hit(ResourceKey<DamageType> type, Skill skill) {
    }
}
