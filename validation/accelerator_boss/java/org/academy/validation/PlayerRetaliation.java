package org.academy.validation;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import org.academy.AcademyCraft;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.ability.EntityAbilityService;
import org.academy.api.server.ability.HostileTargets;
import org.academy.api.server.damage.LivingDamageIntentEvent;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.shared.linear.LinearAttackPayload;
import org.academy.internal.common.ability.shared.linear.LinearReflectionResolver;
import org.academy.internal.common.ability.shared.linear.LinearSegment;
import org.academy.inverse.neoforge.boss.AcceleratorBoss;

final class PlayerRetaliation {
    private static final Identifier REFLECTION = Identifier.parse("academy:vector_reflection");
    private enum Attack { CREATIVE, MELEE, PROJECTILE, BEAM }
    private final ServerPlayer player;
    private AcceleratorBoss boss;
    private int encounter;
    private int ticks;
    private int skillHits;
    private net.minecraft.world.entity.projectile.Projectile arrow;

    PlayerRetaliation(ServerPlayer player) {
        this.player = player;
        player.level().getServer().setDifficulty(Difficulty.NORMAL, true);
    }

    void onHit(LivingDamageIntentEvent event) {
        if (event.getEntity() == player && event.source().getEntity() == boss
                && event.source() instanceof SkillDamageSource source && !REFLECTION.equals(source.getSkill().getKey())) {
            skillHits++;
        }
    }

    boolean tick() {
        Attack attack = Attack.values()[encounter];
        if (boss == null) {
            start(attack);
            return false;
        }
        ticks++;
        if (ticks > 100) throw new AssertionError("No retaliation after " + attack
                + ", target=" + boss.getTarget() + ", rawTarget=" + boss.getTargetUnchecked() + ", skillHits=" + skillHits
                + ", marked=" + HostileTargets.isMarked(player, boss) + ", canAttack=" + boss.canAttack(player)
                + ", difficulty=" + player.level().getDifficulty() + ", invulnerable=" + player.isInvulnerable()
                + ", creative=" + player.isCreative() + ", health=" + player.getHealth());
        if (ticks <= 15) check(boss.getTarget() == null && boss.wing() == 0, "Boss attacked before provocation");
        if (ticks == 15) strike(attack);
        if (ticks < 25) return false;
        check(boss.getHealth() == 500, "Reflection lost health after " + attack);
        if (attack == Attack.CREATIVE) {
            check(boss.getTarget() == null && boss.wing() == 0, "Boss targeted a creative player");
        } else {
            if (boss.getTarget() != player || skillHits == 0) return false;
            if (attack == Attack.PROJECTILE) check(arrow.getOwner() == boss, "Arrow was not reflected");
        }
        AcademyCraft.LOGGER.info("ACCELERATOR_PLAYER_RETALIATION attack={} wing={} skillHits={} hp={}",
                attack, boss.wing(), skillHits, boss.getHealth());
        if (arrow != null) { arrow.discard(); arrow = null; }
        EntityAbilityService.stopAll(boss);
        boss.discard();
        boss = null;
        return ++encounter == Attack.values().length;
    }

    private void start(Attack attack) {
        player.setGameMode(attack == Attack.CREATIVE ? GameType.CREATIVE : GameType.SURVIVAL);
        player.setInvulnerable(false);
        player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);
        player.setHealth(1000);
        boss = AcceleratorBoss.TYPE.get().create(player.level(), EntitySpawnReason.COMMAND);
        var pos = player.position().add(0, 0, 2.6);
        boss.snapTo(pos.x, pos.y, pos.z, 180, 0);
        player.level().addFreshEntity(boss);
        ticks = 0;
        skillHits = 0;
    }

    private void strike(Attack attack) {
        check(EntityAbilityService.isRunning(boss, REFLECTION), "Boss reflection is inactive");
        switch (attack) {
            case CREATIVE, MELEE -> player.attack(boss);
            case PROJECTILE -> {
                arrow = EntityTypes.ARROW.create(player.level(), EntitySpawnReason.COMMAND);
                arrow.setOwner(player);
                var start = player.getEyePosition();
                arrow.setPos(start);
                arrow.setDeltaMovement(boss.getBoundingBox().getCenter().subtract(start).normalize().scale(2));
                player.level().addFreshEntity(arrow);
            }
            case BEAM -> {
                var skill = Skills.RAILGUN.get();
                var start = player.getEyePosition();
                var payload = LinearAttackPayload.builder(player, skill, SkillDamageSource.of(player, skill), .3f)
                        .damage(_ -> 10).build();
                var direction = boss.getBoundingBox().getCenter().subtract(start).normalize();
                var segment = new LinearSegment(start, start.add(direction.scale(4)));
                var result = LinearReflectionResolver.resolve(player.level(), segment, payload);
                check(result.reflectionCandidate().orElseThrow().reflector() == boss, "Beam did not reach the boss");
            }
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
