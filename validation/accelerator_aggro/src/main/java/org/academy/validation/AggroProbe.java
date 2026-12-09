package org.academy.validation;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.ability.EntityAbilityService;
import org.academy.api.server.ability.HostileTargets;
import org.academy.api.server.damage.LivingDamageIntentEvent;
import org.academy.inverse.neoforge.boss.AcceleratorBoss;

@Mod("aggro_probe")
@EventBusSubscriber(modid = "aggro_probe")
public class AggroProbe {
    private enum Case { PLAYER_OFF, PLAYER_ON, MOB_OFF, MOB_ON, TEAM, CREATIVE, SPECTATOR, DISTANCE }
    private static final Identifier REFLECT = Identifier.parse("academy:vector_reflection");
    private static BlockPos arena;
    private static AcceleratorBoss boss;
    private static LivingEntity attacker;
    private static int index, tick, hits, clientTicks;
    private static float hpBefore, hpAfter;
    private static boolean opened;
    private static volatile boolean finished;
    private static volatile Throwable failure;

    @SubscribeEvent public static void client(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        if (failure != null || finished || ++clientTicks > 2300) {
            if (!finished) LogUtils.getLogger().error("ACCELERATOR_AGGRO_FAIL case={} tick={}", index, tick, failure);
            client.stop();
            return;
        }
        if (!opened && client.gui.screen() instanceof TitleScreen title && client.gui.overlay() == null && client.isGameLoadFinished()) {
            opened = true;
            client.options.pauseOnLostFocus = false;
            client.createWorldOpenFlows().createFreshLevel("aggro-" + System.currentTimeMillis(),
                    new LevelSettings("Retaliation", GameType.SURVIVAL,
                            new LevelSettings.DifficultySettings(Difficulty.NORMAL, false, false), true, WorldDataConfiguration.DEFAULT),
                    new WorldOptions(92384L, false, false), WorldPresets::createNormalWorldDimensions, title);
        }
        if (client.player != null && client.gui.screen() != null) client.gui.setScreen(null);
    }

    @SubscribeEvent public static void damage(LivingDamageIntentEvent e) {
        if (e.getEntity() == attacker && e.source().getEntity() == boss && e.damage() > 0
                && e.source() instanceof SkillDamageSource skill && !REFLECT.equals(skill.getSkill().getKey())) hits++;
    }

    @SubscribeEvent public static void server(ServerTickEvent.Post event) {
        if (finished || failure != null || event.getServer().getPlayerList().getPlayers().isEmpty()) return;
        try {
            runCase(event.getServer().getPlayerList().getPlayers().getFirst());
        } catch (Throwable t) {
            failure = t;
        }
    }

    private static void runCase(ServerPlayer player) {
        var level = player.level();
        var which = Case.values()[index];
        if (arena == null) {
            arena = player.blockPosition().above(28);
            for (var pos : BlockPos.betweenClosed(arena.offset(-11,-1,-11), arena.offset(11,-1,11)))
                level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        }
        if (tick++ == 0) {
            player.setGameMode(which == Case.CREATIVE ? GameType.CREATIVE
                    : which == Case.SPECTATOR ? GameType.SPECTATOR : GameType.SURVIVAL);
            player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(500);
            player.setHealth(500);
            player.snapTo(arena.getX() + .5, arena.getY(), arena.getZ() + .5, 0, 0);
            boss = AcceleratorBoss.TYPE.get().create(level, EntitySpawnReason.COMMAND);
            boss.snapTo(player.getX(), player.getY(), player.getZ() + 2, 180, 0);
            level.addFreshEntity(boss);
            attacker = player;
            if (which == Case.MOB_ON || which == Case.MOB_OFF || which == Case.DISTANCE) {
                var golem = EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.COMMAND);
                golem.setPos(player.position());
                level.addFreshEntity(golem);
                attacker = golem;
            }
            if (which == Case.TEAM) {
                var board = level.getScoreboard();
                var team = board.addPlayerTeam("aggro_allies");
                board.addPlayerToTeam(player.getScoreboardName(), team);
                board.addPlayerToTeam(boss.getScoreboardName(), team);
            }
            hits = 0;
        }
        if (tick == 10 && (which == Case.PLAYER_OFF || which == Case.MOB_OFF)) {
            EntityAbilityService.inspect(boss).orElseThrow().setEnabled(REFLECT, false);
            EntityAbilityService.stop(boss, REFLECT);
        }
        if (tick <= 25) require(boss.getTarget() == null && !boss.inCombat(), "Unprovoked target");
        if (tick == 25) {
            boolean reflection = EntityAbilityService.isRunning(boss, REFLECT);
            require(reflection == (which != Case.PLAYER_OFF && which != Case.MOB_OFF), "Unexpected reflection state");
            hpBefore = boss.getHealth();
            if (attacker instanceof Mob mob) {
                require(mob.getTarget() == null, "Mob acquired a target before striking");
                if (which == Case.DISTANCE) {
                    mob.setPos(boss.position().add(85, 0, 0));
                    boss.hurtServer(level, mob.damageSources().mobAttack(mob), 3);
                } else {
                    mob.setPos(boss.position().add(0, 0, 1.5));
                    mob.doHurtTarget(level, boss);
                }
            } else player.attack(boss);
            hpAfter = boss.getHealth();
            require(HostileTargets.isMarked(boss, attacker) == (which.ordinal() <= Case.MOB_ON.ordinal()),
                    "Unexpected attack memory immediately after contact: " + which);
            if (which == Case.PLAYER_OFF || which == Case.MOB_OFF) require(hpAfter < hpBefore, "Hit did not land");
            if (which == Case.PLAYER_ON || which == Case.MOB_ON) require(hpAfter == hpBefore, "Reflection lost HP");
        }
        if (tick < 26) return;
        boolean positive = which.ordinal() <= Case.MOB_ON.ordinal();
        if (positive) {
            if (boss.getTarget() != attacker || !boss.inCombat() || boss.wing() == 0 || hits < 1) {
                require(tick < 75, "No real combat: target=" + boss.getTarget() + " hits=" + hits + " hp=" + hpAfter);
                return;
            }
        } else {
            require(boss.getTarget() == null && !boss.inCombat() && hits == 0, "Illegal retaliation");
            if (tick < 55) return;
        }
        LogUtils.getLogger().info("ACCELERATOR_AGGRO case={} tick={} target={} attacker={} combat={} skillHits={} hp={}->{}",
                which, tick, boss.getTarget() == null ? "none" : boss.getTarget().getUUID(), attacker.getUUID(),
                boss.inCombat(), hits, hpBefore, hpAfter);
        if (which == Case.TEAM) level.getScoreboard().removePlayerTeam(level.getScoreboard().getPlayerTeam("aggro_allies"));
        EntityAbilityService.stopAll(boss);
        boss.discard();
        if (attacker != player) attacker.discard();
        tick = 0;
        if (++index == Case.values().length) {
            LogUtils.getLogger().info("ACCELERATOR_AGGRO_PASS");
            finished = true;
        }
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
