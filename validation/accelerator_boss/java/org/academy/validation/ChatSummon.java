package org.academy.validation;

import com.mojang.blaze3d.audio.Channel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.sound.PlayStreamingSourceEvent;
import net.neoforged.neoforge.event.ServerChatEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.damage.LivingDamageIntentEvent;
import org.academy.inverse.neoforge.boss.AcceleratorBoss;

import java.util.HashSet;
import java.util.UUID;

final class ChatSummon {
    static final String PHRASE = "绝对能力者计划";
    private static final int TIMEOUT = 20 * 60 * 10;
    private static final String TRACK = "academy_inverse_reasoning:music.hidden_boss_battle";

    private final ServerPlayer player;
    private final ServerLevel level;
    private final Vec3 origin;
    private final HashSet<UUID> existingBosses = new HashSet<>();
    private AcceleratorBoss boss;
    private int ticks;
    private int skillHits;
    private volatile int stage;
    private int elapsed;
    private volatile Channel channel;
    private volatile int streamStarts;
    private volatile boolean playing;
    private volatile boolean paused;
    private boolean sawNonMatch;
    private int triggerMessages;
    private Vec3 nearby;
    private long departureStartTick;

    ChatSummon(ServerPlayer player) {
        this.player = player;
        level = player.level();
        origin = player.position();
        level.getServer().setDifficulty(Difficulty.NORMAL, true);
        player.setGameMode(GameType.SURVIVAL);
        player.setInvulnerable(false);
        player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);
        player.setHealth(1000);
    }

    void onChat(ServerChatEvent event) {
        if (event.getPlayer() != player) return;
        if (event.getRawText().equals(PHRASE)) triggerMessages++;
        else if (event.getRawText().equals(PHRASE + "？")) sawNonMatch = true;
    }

    void onHit(LivingDamageIntentEvent event) {
        if (boss != null && event.getEntity() == player && event.source().getEntity() == boss
                && event.source() instanceof SkillDamageSource) skillHits++;
    }

    void onStream(PlayStreamingSourceEvent event) {
        if (!event.getSound().getIdentifier().toString().equals(TRACK)) return;
        channel = event.getChannel();
        streamStarts++;
    }

    void sampleAudio(net.minecraft.client.sounds.SoundEngine engine) {
        if (channel == null || stage > 2) return;
        engine.executor.execute(() -> {
            var current = channel;
            playing = current.playing();
            paused = !playing && !current.stopped();
        });
    }

    boolean tick() {
        ticks++;
        switch (stage) {
            case 0 -> {
                var bosses = level.getEntities(AcceleratorBoss.TYPE.get(), candidate -> candidate.isAlive()
                        && candidate.distanceToSqr(origin) < 25 * 25 && !existingBosses.contains(candidate.getUUID()));
                if (!sawNonMatch && triggerMessages == 0) {
                    bosses.forEach(candidate -> {
                        existingBosses.add(candidate.getUUID());
                        candidate.discard();
                    });
                    return false;
                }
                if (triggerMessages == 0) check(bosses.isEmpty(), "Non-matching chat spawned a boss");
                check(bosses.size() <= 1, "Repeated chat spawned another boss");
                if (!bosses.isEmpty() && boss == null) {
                    boss = bosses.getFirst();
                    AcademyCraft.LOGGER.info("ACCELERATOR_CHAT_SPAWN boss={} position={}", boss.getUUID(), boss.position());
                    check(boss.distanceToSqr(player) < 64, "Boss did not appear near the sender");
                }
                check(ticks <= 240, "No hostile skill or playing music after chat, messages=" + triggerMessages
                        + ", hits=" + skillHits + ", streams=" + streamStarts
                        + ", boss=" + (boss == null ? null : boss.getUUID() + "/" + boss.tickCount + "/" + boss.wing()
                        + "/" + boss.getTarget() + "/" + boss.canAttack(player) + "/" + boss.distanceTo(player))
                        + ", player=" + player.isAlive() + "/" + player.isInvulnerable() + "/" + player.isCreative());
                if (!sawNonMatch || triggerMessages < 2 || ticks < 100 || skillHits == 0 || boss.getTarget() != player || !playing) return false;
                AcademyCraft.LOGGER.info("ACCELERATOR_CHAT_COMBAT boss={} skillHits={} target={}",
                        boss.getUUID(), skillHits, player.getScoreboardName());
                player.setGameMode(GameType.SPECTATOR);
                enter(1);
            }
            case 1 -> {
                check(ticks - elapsed <= 120, "Battle music did not pause after leaving combat");
                if (!paused || boss.wing() != 0) return false;
                check(streamStarts == 1, "Audio stream restarted before combat resumed");
                player.setGameMode(GameType.SURVIVAL);
                enter(2);
            }
            case 2 -> {
                check(ticks - elapsed <= 150, "Battle music did not resume");
                if (!playing || boss.wing() == 0) return false;
                check(streamStarts == 1, "Battle music restarted instead of resuming");
                AcademyCraft.LOGGER.info("ACCELERATOR_CHAT_MUSIC started=true paused=true resumed=true streamStarts={}", streamStarts);
                moveFarAway();
                enter(3);
            }
            case 3 -> {
                if (ticks - elapsed < 120) return false;
                check(boss.getTarget() == null, "Boss retained a target outside chasing range");
                boss.setNoGravity(true);
                boss.setDeltaMovement(Vec3.ZERO);
                nearby = boss.position().add(63.5, 0, 0);
                player.setGameMode(GameType.SPECTATOR);
                player.connection.teleport(nearby.x, nearby.y, nearby.z, 0, 0);
                enter(4);
            }
            case 4 -> {
                player.setDeltaMovement(Vec3.ZERO);
                if (boss.distanceToSqr(player) > 64 * 64) {
                    check(ticks - elapsed < 60, "Player did not re-enter the departure radius");
                    player.connection.teleport(nearby.x, nearby.y, nearby.z, 0, 0);
                    return false;
                }
                if (ticks - elapsed < 15) return false;
                departureStartTick = level.getGameTime();
                moveFarAway();
                level.getServer().tickRateManager().requestGameToSprint(TIMEOUT + 30);
                enter(5);
            }
            case 5 -> {
                long absent = level.getGameTime() - departureStartTick;
                if (!boss.isRemoved()) {
                    check(ticks - elapsed <= TIMEOUT + 200,
                            "Boss remained beyond ten minutes: worldTicks=" + absent + ", distance=" + boss.distanceTo(player));
                    return false;
                }
                check(Math.abs(absent - TIMEOUT) <= 2 && boss.getRemovalReason() == net.minecraft.world.entity.Entity.RemovalReason.DISCARDED
                        && level.getEntity(boss.getUUID()) == null,
                        "Unexpected departure: worldTicks=" + absent + ", serverTicks=" + (ticks - elapsed)
                                + ", reason=" + boss.getRemovalReason());
                level.getServer().tickRateManager().stopSprinting();
                AcademyCraft.LOGGER.info("ACCELERATOR_CHAT_DEPARTURE ticks={} discarded=true", absent);
                return true;
            }
            default -> throw new AssertionError("Unexpected chat validation stage");
        }
        return false;
    }

    private void moveFarAway() {
        player.connection.teleport(origin.x + 1024, origin.y, origin.z, 0, 0);
        player.setGameMode(GameType.SPECTATOR);
    }

    private void enter(int nextStage) {
        stage = nextStage;
        elapsed = ticks;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
