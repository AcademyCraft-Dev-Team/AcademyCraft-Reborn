package org.academy.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameType;
import org.academy.AcademyCraft;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.render.vfxgraph.runtime.ActiveEffect;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalChannel;
import org.academy.api.server.time.TemporalField;
import org.academy.api.server.time.TemporalFieldLease;
import org.academy.api.server.time.TemporalPauseSource;
import org.academy.api.server.time.TemporalScope;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv5.PlasmaGeneration;
import org.academy.internal.server.time.TemporalRuntime;
import org.joml.Vector3f;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

final class TemporalPlasmaPresentationSmoke {
    private static final TemporalPauseSource SOURCE = TemporalPauseSource.ACADEMY_PAUSE;
    private CompletableFuture<Void> setup;
    private TemporalFieldLease field;
    private UUID immunity;
    private int stage;
    private int startTick;
    private int frozenSamples;
    private Vector3f frozenPosition;

    boolean tick(Minecraft client, MinecraftServer server) {
        var skill = Skills.PLASMA_GENERATION.get();
        var playerId = client.player.getUUID();
        if (setup == null) {
            setup = server.submit(() -> {
                var player = server.getPlayerList().getPlayer(playerId);
                var system = AbilitySystemServer.getSystem(player);
                system.setPlayerAbilityCategory(playerId, skill.getCategory());
                system.setPlayerLevel(playerId, 5);
                system.setPlayerBaseMaxCP(playerId, 100_000f);
                system.setPlayerAvailableCP(playerId, 100_000f);
                system.addPlayerSkill(player, skill.getKeyString());
                if (!skill.isEnabled(player)) system.toggleSkill(playerId, skill.getKeyString());
                player.setGameMode(GameType.SURVIVAL);
                var time = (TemporalRuntime) TemporalApi.get(player);
                immunity = time.addDebugImmunity(List.of(player), Set.of(SOURCE));
                field = time.acquireField(TemporalField.pause(TemporalScope.dimension(player.level().dimension()),
                        Set.of(TemporalChannel.LEVEL_CLOCK, TemporalChannel.ENTITY), SOURCE));
            });
            return false;
        }
        if (!setup.isDone()) return false;
        setup.join();
        switch (stage) {
            case 0 -> {
                if (client.gameMode.getPlayerMode() != GameType.SURVIVAL
                        || !TemporalClientRuntime.isImmune(client.player)
                        || !AbilitySystemClient.canUseSkillSilently(skill)) return false;
                PlasmaGeneration.Client.onChargeStart();
                stage++;
            }
            case 1 -> {
                if (effect("charge") == null) return false;
                startTick = client.player.tickCount;
                stage++;
            }
            case 2 -> {
                if (client.player.tickCount - startTick < PlasmaGeneration.TICKS_PER_STAGE + 10) return false;
                PlasmaGeneration.Client.onFire();
                stage++;
            }
            case 3 -> {
                var projectile = effect("projectile");
                if (projectile == null) return false;
                if (frozenPosition == null) frozenPosition = new Vector3f(projectile.cullingCenter());
                if (frozenPosition.distanceSquared(projectile.cullingCenter()) > 1.0E-6f) {
                    throw new IllegalStateException("Plasma moved visually during time stop");
                }
                if (++frozenSamples == 8) {
                    server.execute(() -> field.close());
                    stage++;
                }
            }
            case 4 -> {
                var projectile = effect("projectile");
                if (projectile == null || frozenPosition.distanceSquared(projectile.cullingCenter()) < 1.0f) return false;
                server.execute(() -> ((TemporalRuntime) TemporalApi.get(server)).removeDebugImmunity(immunity));
                AcademyCraft.LOGGER.info("TEMPORAL_PLASMA_PRESENTATION_SMOKE_PASSED frozen={} resumed={}",
                        frozenPosition, projectile.cullingCenter());
                return true;
            }
            default -> throw new IllegalStateException("Unknown plasma smoke stage");
        }
        return false;
    }

    int stage() {
        return stage;
    }

    private static ActiveEffect effect(String name) {
        var key = "academy:vfxgraph/plasma_cannon_" + name;
        return VfxGraphManager.INSTANCE.activeEffects().stream()
                .filter(effect -> !effect.isStopped() && effect.assetKey().equals(key))
                .findFirst().orElse(null);
    }
}
