package org.academy.internal.client.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.cow.Cow;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.entity.EntityExecutionHandle;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.accelerator.skills.lv5.CrossingTheAbyss;
import org.academy.api.server.entity.EntityExecutionState;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.world.damagesource.DamageTypes;

/** Opt-in real network/VFX/ACK check in a copied quick-play world. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class AbyssExecutionClientSmoke {
    private static boolean started;
    private static boolean opened;
    private static boolean backedUp;
    private static int startupTicks;
    private static volatile int targetId = -1;
    private static volatile EntityExecutionHandle execution;
    private static volatile String failure;
    private static boolean observed;
    private static boolean toggleSent;
    private static boolean screenshotRequested;
    private static volatile boolean screenshotSaved;
    private static int ticks;
    private static int preparingFrames;
    private AbyssExecutionClientSmoke() {}
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if (!Boolean.getBoolean("academy.abyssSmoke")) return;
        var client = Minecraft.getInstance();
        if (client.level == null) {
            if (!client.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString().startsWith("abyss-client-smoke"))
                throw new IllegalStateException("Isolated smoke directory required");
            if (++startupTicks % 100 == 0)
                AcademyCraft.LOGGER.info("ABYSS_CLIENT_STARTUP screen={}", client.gui.screen());
            if (startupTicks >= 1200) throw new IllegalStateException("Abyss smoke never entered copied world");
            if (!backedUp && client.gui.screen() instanceof net.minecraft.client.gui.screens.BackupConfirmScreen screen) {
                var label = net.minecraft.network.chat.Component.translatable("selectWorld.backupJoinConfirmButton").getString();
                for (var child : screen.children()) {
                    if (child instanceof net.minecraft.client.gui.components.Button button
                            && button.getMessage().getString().equals(label)) {
                        backedUp = true;
                        button.onPress(new net.minecraft.client.input.InputWithModifiers() {
                            @Override public int input() { return 257; }
                            @Override public int modifiers() { return 0; }
                        });
                        break;
                    }
                }
                return;
            }
            if (!opened && client.isGameLoadFinished() && client.gui.overlay() == null
                    && client.gui.screen() instanceof net.minecraft.client.gui.screens.TitleScreen) {
                if (!client.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString().startsWith("abyss-client-smoke")
                        || !new java.io.File(client.gameDirectory, "saves/New World/level.dat").isFile())
                    throw new IllegalStateException("Copied smoke world required");
                opened = true;
                client.options.pauseOnLostFocus = false;
                client.createWorldOpenFlows().openWorld("New World", client::stop);
            }
            return;
        }
        if (client.player == null || client.getSingleplayerServer() == null) return;
        if (!started) {
            if (client.gui.overlay() != null) return;
            client.options.pauseOnLostFocus = false;
            if (!client.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString().startsWith("abyss-client-smoke"))
                throw new IllegalStateException("Isolated smoke directory required");
            verifyOrphanCleanup(client);
            started = true;
            var playerId = client.player.getUUID();
            client.getSingleplayerServer().execute(() -> {
                try {
                    var player = client.getSingleplayerServer().getPlayerList().getPlayer(playerId);
                    var system = AbilitySystemServer.getSystem(player);
                    system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.ACCELERATOR.get());
                    system.setPlayerLevel(player.getUUID(), 5);
                    system.addPlayerSkill(player, Skills.CROSSING_THE_ABYSS.get().getKeyString());
                    var data = system.getPlayerData(player.getUUID());
                    data.setAcademyMaxCp(1000);
                    data.getCpData().setMaxCP(1000);
                    data.getCpData().setAvailableCP(1000);
                    var cow = new Cow(EntityTypes.COW, player.level());
                    cow.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(40);
                    cow.setHealth(40);
                    cow.setNoAi(true);
                    cow.setNoGravity(true);
                    cow.setPersistenceRequired();
                    var direction = player.getLookAngle().multiply(1, 0, 1).normalize();
                    cow.setPos(player.position().add(direction.scale(4)));
                    for (var pos : net.minecraft.core.BlockPos.betweenClosed(player.blockPosition().offset(-6, 0, -6),
                            player.blockPosition().offset(6, 5, 6))) {
                        player.level().setBlockAndUpdate(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                    }
                    player.level().addFreshEntity(cow);
                    targetId = cow.getId();
                } catch (Throwable error) { failure = error.toString(); }
            });
        }
        if (++ticks > 1000 || failure != null) throw new IllegalStateException("Abyss smoke failed: " + failure);
        var target = client.level.getEntity(targetId);
        if (!toggleSent && target instanceof Cow) {
            toggleSent = true;
            if (!client.player.getData(org.academy.internal.common.attachment.AttachmentTypes.CROSSING_THE_ABYSS_ACTIVE.get()))
                org.misaka.MisakaNetworkClient.send(CrossingTheAbyss.TogglePacket.INSTANCE);
        }
        if (!observed && target instanceof Cow && client.player.getData(
                org.academy.internal.common.attachment.AttachmentTypes.CROSSING_THE_ABYSS_ACTIVE.get())) {
            observed = true;
            client.getSingleplayerServer().execute(() -> {
                try {
                    var player = client.getSingleplayerServer().getPlayerList().getPlayer(client.player.getUUID());
                    var living = (Cow) player.level().getEntity(targetId);
                    var source = SkillDamageSource.of(player, Skills.CROSSING_THE_ABYSS.get(), DamageTypes.CTA);
                    new org.academy.internal.common.world.damagesource.CTAEntityActuallyHurt(living)
                            .actuallyHurt(source, 10, true);
                    float health = living.getHealth();
                    living.heal(100);
                    if (!(health < 40) || living.getHealth() != health
                            || !org.academy.api.server.entity.VitalSuppressionService.isSuppressed(living))
                        throw new IllegalStateException("Active skill failed: health=" + health + " healed=" + living.getHealth()
                                + " active=" + CrossingTheAbyss.Server.isActive(player)
                                + " enabled=" + Skills.CROSSING_THE_ABYSS.get().isEnabled(player)
                                + " attached=" + player.getData(org.academy.internal.common.attachment.AttachmentTypes.CROSSING_THE_ABYSS_ACTIVE.get())
                                + " cp=" + AbilitySystemServer.getSystem(player).getPlayerAvailableCP(player.getUUID()));
                    execution = CrossingTheAbyss.Server.trySeparate(player, living, 1.0f);
                    if (execution == null) failure = "skill entry rejected";
                    else if (CrossingTheAbyss.Server.trySeparate(player, living, 1.0f) != null)
                        failure = "duplicate skill execution admitted";
                } catch (Throwable error) { failure = error.toString(); }
            });
        }
        if (execution != null && execution.state() == EntityExecutionState.PREPARING
                && ++preparingFrames >= 6 && !screenshotRequested) {
            screenshotRequested = true;
            Screenshot.grab(client.gameDirectory, "abyss-preparing.png", client.gameRenderer.mainRenderTarget(), 1,
                    message -> screenshotSaved = true);
        }
        if (execution != null && execution.state() == EntityExecutionState.VERIFIED) {
            if (!observed || !screenshotSaved || client.level.getEntity(targetId) != null
                    || !execution.receipt().deathSettled() || execution.receipt().worldReferencesRemain())
                throw new IllegalStateException("Abyss client did not verify cleanup: " + execution.receipt());
            AcademyCraft.LOGGER.info("ABYSS_CLIENT_SMOKE_PASSED {}", execution.receipt());
            client.stop();
        }
    }
    private static void verifyOrphanCleanup(Minecraft client) {
        var level = client.level;
        var storage = (org.academy.mixin.client.MisakaClientLevelStorageAccess) level;
        var manager = (org.academy.mixin.client.MisakaClientEntityManagerAccess) storage.academy$sisterEntityStorage();
        var lookup = (org.academy.mixin.common.ExecutionEntityLookupAccess) manager.academy$sisterLookup();
        var ticks = (org.academy.mixin.common.ExecutionEntityTickListAccess) storage.academy$sisterTickingEntities();
        int reusedId = -1_000_000;
        if (level.getEntity(reusedId) != null || level.getEntity(reusedId - 1) != null) {
            throw new IllegalStateException("Client regression fixture ID already occupied");
        }
        var orphan = new Cow(EntityTypes.COW, level);
        orphan.setId(reusedId);
        orphan.setPos(client.player.position());
        level.addEntity(orphan);
        lookup.academy$executionById().remove(reusedId);
        lookup.academy$executionByUuid().remove(orphan.getUUID());
        var replacement = new Cow(EntityTypes.COW, level);
        replacement.setId(reusedId);
        replacement.setPos(client.player.position());
        level.addEntity(replacement);
        ticks.academy$executionActive().put(reusedId - 1, orphan);
        if (!org.academy.internal.server.entity.EntityExecutionWorldCleanup.sectionContains(
                manager.academy$sisterSections(), orphan)
                || !org.academy.internal.server.entity.EntityExecutionWorldCleanup.tickListContains(
                storage.academy$sisterTickingEntities(), orphan)) {
            throw new IllegalStateException("Orphan cleanup regression fixture has no residual indexes");
        }
        org.academy.internal.client.ability.EntityExecutionClient.accept(
                new org.academy.internal.common.network.EntityExecutionStatePacket(java.util.UUID.randomUUID(),
                        orphan.getUUID(), level.dimension().identifier(), reusedId,
                        org.academy.internal.common.network.EntityExecutionStatePacket.REMOVED,
                        orphan.position(), 0, orphan.getBbWidth(), orphan.getBbHeight(), 0));
        if (org.academy.internal.server.entity.EntityExecutionWorldCleanup.sectionContains(
                manager.academy$sisterSections(), orphan)
                || org.academy.internal.server.entity.EntityExecutionWorldCleanup.tickListContains(
                storage.academy$sisterTickingEntities(), orphan)
                || level.getEntity(reusedId) != replacement || !replacement.isAlive()
                || org.academy.api.server.entity.EntityExecutionService.isTerminal(replacement)) {
            throw new IllegalStateException("Orphan cleanup retained stale indexes or removed a new UUID instance");
        }
        var typedOrphan = new Cow(EntityTypes.COW, level);
        typedOrphan.setId(reusedId - 2);
        typedOrphan.setPos(client.player.position());
        level.addEntity(typedOrphan);
        lookup.academy$executionById().remove(typedOrphan.getId());
        lookup.academy$executionByUuid().remove(typedOrphan.getUUID());
        ticks.academy$executionActive().values().removeIf(value -> value == typedOrphan);
        ticks.academy$executionPassive().values().removeIf(value -> value == typedOrphan);
        var sections = (org.academy.mixin.common.ExecutionEntitySectionsAccess) manager.academy$sisterSections();
        java.util.List<Entity> typedCache = null;
        for (var section : sections.academy$executionSections().values()) {
            var instances = (org.academy.mixin.common.ExecutionClassInstancesAccess)
                    ((org.academy.mixin.common.ExecutionEntitySectionAccess) section).academy$executionStorage();
            if (instances.academy$executionAllInstances().stream().noneMatch(value -> value == typedOrphan)) continue;
            instances.academy$executionAllInstances().removeIf(value -> value == typedOrphan);
            for (var values : instances.academy$executionByClass().values()) {
                values.removeIf(value -> value == typedOrphan);
            }
            typedCache = instances.academy$executionByClass().computeIfAbsent(Cow.class,
                    ignored -> new java.util.ArrayList<>());
            typedCache.add(typedOrphan);
        }
        if (typedCache == null || !org.academy.internal.server.entity.EntityExecutionWorldCleanup.sectionContains(
                manager.academy$sisterSections(), typedOrphan)
                || org.academy.internal.server.entity.EntityExecutionWorldCleanup.tickListContains(
                storage.academy$sisterTickingEntities(), typedOrphan)) {
            throw new IllegalStateException("Typed-cache-only regression fixture is invalid");
        }
        org.academy.internal.client.ability.EntityExecutionClient.accept(
                new org.academy.internal.common.network.EntityExecutionStatePacket(java.util.UUID.randomUUID(),
                        typedOrphan.getUUID(), level.dimension().identifier(), typedOrphan.getId(),
                        org.academy.internal.common.network.EntityExecutionStatePacket.REMOVED,
                        typedOrphan.position(), 0, typedOrphan.getBbWidth(), typedOrphan.getBbHeight(), 0));
        if (typedCache.stream().anyMatch(value -> value == typedOrphan)
                || org.academy.internal.server.entity.EntityExecutionWorldCleanup.sectionContains(
                manager.academy$sisterSections(), typedOrphan) || level.getEntity(reusedId) != replacement) {
            throw new IllegalStateException("Typed-cache-only execution residue survived cleanup");
        }
        var playerUuid = client.player.getUUID();
        org.academy.internal.client.ability.EntityExecutionClient.accept(
                new org.academy.internal.common.network.EntityExecutionStatePacket(java.util.UUID.randomUUID(),
                        playerUuid, level.dimension().identifier(), client.player.getId(),
                        org.academy.internal.common.network.EntityExecutionStatePacket.REMOVED,
                        client.player.position(), 0, client.player.getBbWidth(), client.player.getBbHeight(), 0));
        var respawn = new net.minecraft.client.player.RemotePlayer(level, client.player.getGameProfile());
        if (org.academy.internal.client.ability.EntityExecutionClient.rejectAdmission(respawn)
                || org.academy.api.server.entity.EntityExecutionService.isTerminal(respawn)
                || org.academy.api.server.entity.EntityExecutionService.isTerminal(client.player)
                || level.getEntity(client.player.getId()) != client.player) {
            throw new IllegalStateException("Client cleanup affected a same-UUID player respawn");
        }
        replacement.discard();
        AcademyCraft.LOGGER.info("ABYSS_ORPHAN_CLEANUP_PASSED lookup_missing=true reused_numeric_id=true typed_cache_only=true player_respawn=true");
    }
}
