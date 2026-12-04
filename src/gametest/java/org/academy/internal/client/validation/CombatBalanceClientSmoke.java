package org.academy.internal.client.validation;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.input.InputSystem;
import org.academy.api.common.ability.SyncTypes;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.client.ability.aeromanip.AeromanipChargeHud;
import org.academy.internal.client.hud.HudLayout;
import org.academy.internal.client.hud.HudLayoutEditorScreen;
import org.academy.internal.client.render.entitycut.EntityCutClient;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.aeromanip.charge.AeromanipChargeTier;
import org.academy.internal.common.ability.aeromanip.skills.lv1.AirflowJet;
import org.academy.internal.common.ability.aeromanip.skills.lv3.LaminarCutter;
import org.academy.internal.common.ability.darkmatter.skills.lv3.DarkmatterRadiation;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Exercises aeromanip jet and cutting, live HUD feedback, and both editable layout regions. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class CombatBalanceClientSmoke {
    private static final boolean ENABLED = Boolean.getBoolean("academy.combatBalanceSmoke");
    private static CompletableFuture<Void> prepared;
    private static int ticks;
    private static int stage;
    private static int chargeReadyAt;
    private static int exposureReadyAt;
    private static int channelStartAt;
    private static float expectedReserve;
    private static UUID exposureTarget;
    private static UUID immediateCutTarget;
    private static UUID delayedCutTarget;
    private static UUID blockedCutTarget;
    private static int jetStartedAt;
    private static int jetReleasedAt;
    private static int cutAt;
    private static volatile String capture;
    private static volatile boolean waitingForCapture;

    private CombatBalanceClientSmoke() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!ENABLED || stage == 7) return;
        var client = Minecraft.getInstance();
        var server = client.getSingleplayerServer();
        if (server == null || client.player == null || client.gui.screen() != null && stage < 2) return;
        try {
            require(++ticks < 600, "Combat HUD smoke timed out at stage " + stage);
            if (stage == 0) {
                client.options.pauseOnLostFocus = false;
                client.options.guiScale().set(2);
                client.resizeGui();
                var owner = client.player.getUUID();
                prepared = CompletableFuture.runAsync(() -> {
                    var player = server.getPlayerList().getPlayer(owner);
                    var ability = AbilitySystemServer.getSystem(player);
                    var skill = Skills.LAMINAR_CUTTER.get();
                    ability.setPlayerAbilityCategory(owner, AbilityCategories.AEROMANIP.get());
                    ability.setPlayerLevel(owner, 5);
                    ability.setPlayerAvailableCP(owner, 1000);
                    ability.setPlayerCurrMP(owner, 128);
                    player.getInventory().clearContent();
                    expectedReserve = equipReserve(player);
                    ability.addPlayerSkill(player, skill.getKeyString());
                    ability.getPlayerData(owner).getSkillDataMap().get(skill.getKeyString()).setEnabled(true);
                    for (var extra : Set.of(Skills.AIRFLOW_JET.get(), Skills.TURBULENT_CAVITATION.get())) {
                        ability.addPlayerSkill(player, extra.getKeyString());
                        ability.getPlayerData(owner).getSkillDataMap().get(extra.getKeyString()).setEnabled(true);
                    }
                    player.teleportTo(player.level(), 8.5, 230, 8.5, Set.of(), 0f, 0f, true);
                    player.setNoGravity(true);
                    player.setDeltaMovement(Vec3.ZERO);
                    ability.schedulePlayerSync(owner, SyncTypes.SKILL_DATA);
                    ability.schedulePlayerSync(owner, SyncTypes.CP_DATA);
                }, server);
                stage = 8;
                return;
            }
            if (stage >= 8) {
                verifyJetAndCavitation(client);
                return;
            }
            if (stage == 1) {
                if (!prepared.isDone()) return;
                prepared.join();
                if (!AbilitySystemClient.canUseSkill(Skills.LAMINAR_CUTTER.get())) return;
                charge(InputConstants.PRESS);
                stage = 2;
                return;
            }
            if (stage == 2) {
                var gear = Component.translatable("hud.academy.laminar_status.air",
                        "128.0", Float.toString(expectedReserve)).getString();
                if (!AeromanipChargeHud.laminarStatus().contains(gear)) return;
                if (chargeReadyAt == 0) chargeReadyAt = ticks;
                if (ticks - chargeReadyAt < 3) return;
                if (capture == null && !waitingForCapture) {
                    waitingForCapture = true;
                    capture = "combat-balance-charge.png";
                }
                stage = 3;
                return;
            }
            if (stage == 3 && !waitingForCapture) {
                charge(InputConstants.RELEASE);
                var screen = new HudLayoutEditorScreen(null);
                client.gui.setScreen(screen);
                exerciseLayout(screen, client, HudLayout.Region.DARKMATTER_COMBAT);
                exerciseLayout(screen, client, HudLayout.Region.AEROMANIP_CHARGE);
                waitingForCapture = true;
                capture = "combat-balance-layout.png";
                stage = 4;
                return;
            }
            if (stage == 4 && !waitingForCapture) {
                client.gui.setScreen(null);
                var owner = client.player.getUUID();
                prepared = CompletableFuture.runAsync(() -> {
                    var player = server.getPlayerList().getPlayer(owner);
                    var level = player.level();
                    player.teleportTo(level, 8.5, 200, 8.5, Set.of(), 0f, 0f, true);
                    var ability = AbilitySystemServer.getSystem(player);
                    var skill = Skills.DARKMATTER_RADIATION.get();
                    ability.setPlayerAbilityCategory(owner, AbilityCategories.DARKMATTER.get());
                    ability.setPlayerLevel(owner, 5);
                    ability.addPlayerSkill(player, Skills.DARKMATTER_GENERATION.get().getKeyString());
                    ability.addPlayerSkill(player, skill.getKeyString());
                    ability.getPlayerData(owner).getSkillDataMap().get(skill.getKeyString()).setEnabled(true);
                    var matter = ability.getDarkmatterResourceManager();
                    require(matter.debugSetPools(player, 300, 0, 0, 0), "Could not initialize MP for interference");
                    matter.setAlphaPoints(player, 0);
                    require(matter.getAlpha(player) == 0, "Could not select beta phase");
                    ability.schedulePlayerSync(owner, SyncTypes.SKILL_DATA);
                    var target = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
                    require(target != null, "Could not prepare the exposure target");
                    target.setNoAi(true);
                    target.setNoGravity(true);
                    target.setPersistenceRequired();
                    target.setPos(8.5, 200, 11.5);
                    level.addFreshEntity(target);
                    exposureTarget = target.getUUID();
                }, server);
                stage = 5;
                return;
            }
            if (stage == 5) {
                if (!prepared.isDone()) return;
                prepared.join();
                if (!AbilitySystemClient.canUseSkill(Skills.DARKMATTER_RADIATION.get())) return;
                InputSystem.handleKey(InputConstants.PRESS,
                        new KeyEvent(InputConstants.KEY_N, 0, InputConstants.MOD_CONTROL),
                        new CallbackInfo("combatBalanceToggle", true));
                channelStartAt = ticks;
                stage = 6;
                return;
            }
            if (stage == 6 && DarkmatterRadiation.Client.aimedExposure() > 0) {
                if (exposureReadyAt == 0) exposureReadyAt = ticks;
                if (ticks - exposureReadyAt < 3) return;
                waitingForCapture = true;
                capture = "combat-balance-exposure.png";
                stage = 7;
            } else if (stage == 6 && ticks == channelStartAt + 12) {
                var owner = client.player.getUUID();
                server.execute(() -> {
                    var player = server.getPlayerList().getPlayer(owner);
                    var target = player.level().getEntity(exposureTarget);
                    AcademyCraft.LOGGER.info("COMBAT_EXPOSURE_PROBE channel={} alpha={} aim={} target={}",
                            DarkmatterRadiation.Server.isChanneling(player),
                            AbilitySystemServer.getSystem(player).getDarkmatterResourceManager().getAlpha(player),
                            player.getLookAngle(), target);
                });
            }
        } catch (Throwable failure) {
            stage = 7;
            AcademyCraft.LOGGER.error("COMBAT_BALANCE_CLIENT_FAILED", failure);
            client.stop();
        }
    }

    private static void verifyJetAndCavitation(Minecraft client) {
        if (!prepared.isDone()) return;
        prepared.join();
        var server = client.getSingleplayerServer();
        var owner = client.player.getUUID();
        switch (stage) {
            case 8 -> {
                if (!AbilitySystemClient.canUseSkillSilently(Skills.AIRFLOW_JET.get())) return;
                jet(InputConstants.PRESS);
                jetStartedAt = ticks;
                stage = 9;
            }
            case 9 -> {
                if (ticks - jetStartedAt < 75) return;
                prepared = CompletableFuture.runAsync(() -> {
                    var player = server.getPlayerList().getPlayer(owner);
                    var air = AbilitySystemServer.getSystem(player).getAeromanipResourceManager();
                    require(AirflowJet.Server.isActive(player) && air.getIntrinsicAmount(player) <= 96.0f
                                    && player.getZ() > 18.5,
                            "Held full charge must thrust automatically and continue past its first payment");
                }, server);
                stage = 10;
            }
            case 10 -> {
                jet(InputConstants.RELEASE);
                jetReleasedAt = ticks;
                stage = 11;
            }
            case 11 -> {
                if (ticks - jetReleasedAt < 4) return;
                prepared = CompletableFuture.runAsync(() -> {
                    var player = server.getPlayerList().getPlayer(owner);
                    require(!AirflowJet.Server.isActive(player), "Releasing the key must stop thrust");
                    player.teleportTo(player.level(), 8.5, 200, 8.5, Set.of(), 0f, 0f, true);
                    player.setDeltaMovement(Vec3.ZERO);
                    var ability = AbilitySystemServer.getSystem(player);
                    var multiplier = ability.getPlayerDamageMultiplier(owner);
                    var cutDamage = 6.0f * ability.getPlayerAbilityPowerMultiplier(owner) * multiplier + 1.0f;
                    immediateCutTarget = spawnCutTarget(player, 7.4, cutDamage + multiplier);
                    delayedCutTarget = spawnCutTarget(player, 9.6, cutDamage + 3 * multiplier);
                    blockedCutTarget = spawnCutTarget(player, 8.5, cutDamage + 2.5f * multiplier);
                    var blocked = (LivingEntity) player.level().getEntity(blockedCutTarget);
                    EntityMotionGuard.imprison(blocked, "combat_balance_smoke", 40);
                }, server);
                stage = 12;
            }
            case 12 -> {
                if (client.level.getEntitiesOfClass(LivingEntity.class, client.player.getBoundingBox().inflate(12),
                        target -> target.getUUID().equals(immediateCutTarget)
                                || target.getUUID().equals(delayedCutTarget)).size() < 2) return;
                prepared = CompletableFuture.runAsync(() -> {
                    var player = server.getPlayerList().getPlayer(owner);
                    var immediate = (LivingEntity) player.level().getEntity(immediateCutTarget);
                    var delayed = (LivingEntity) player.level().getEntity(delayedCutTarget);
                    var blocked = (LivingEntity) player.level().getEntity(blockedCutTarget);
                    var origin = player.getEyePosition().add(0, -0.8, 0);
                    require(LaminarCutter.Server.tryProgramCast(player, origin, new Vec3(0, 0, 1),
                            12, 1, -1, AeromanipChargeTier.INSTANT), "Laminar Cutter must cast");
                    require(killedByCavitation(immediate) && delayed.isAlive() && blocked.isAlive(),
                            "Only the first target must die to initial cavitation");
                }, server);
                cutAt = ticks;
                stage = 13;
            }
            case 13 -> {
                var immediateRendered = EntityCutClient.hasRenderedReplacement(immediateCutTarget);
                var delayedRendered = EntityCutClient.hasRenderedReplacement(delayedCutTarget);
                var blockedRendered = EntityCutClient.hasRenderedReplacement(blockedCutTarget);
                if (!immediateRendered || !delayedRendered || !blockedRendered) {
                    if (ticks - cutAt < 40) return;
                    var diagnostics = EntityCutClient.diagnostics();
                    throw new IllegalStateException("Cavitation cuts did not render: immediate=" + immediateRendered
                            + ", delayed=" + delayedRendered + ", blocked=" + blockedRendered + ", " + diagnostics);
                }
                prepared = CompletableFuture.runAsync(() -> {
                    var player = server.getPlayerList().getPlayer(owner);
                    var delayed = (LivingEntity) player.level().getEntity(delayedCutTarget);
                    require(killedByCavitation(delayed), "The displaced target must die to delayed cavitation");
                    var blocked = (LivingEntity) player.level().getEntity(blockedCutTarget);
                    require(killedByCavitation(blocked) && blocked.position().equals(new Vec3(8.5, 200, 13)),
                            "The immobilized target must die to delayed cavitation without moving");
                    player.setNoGravity(false);
                    AbilitySystemServer.getSystem(player).setPlayerCurrMP(owner, 128);
                }, server);
                stage = 14;
            }
            case 14 -> {
                AcademyCraft.LOGGER.info("AEROMANIP_JET_AND_CAVITATION_SMOKE_PASSED");
                stage = 1;
            }
        }
    }

    private static UUID spawnCutTarget(ServerPlayer player, double x, float health) {
        var level = player.level();
        var target = EntityTypes.COW.create(level, EntitySpawnReason.COMMAND);
        require(target != null, "Could not prepare the cavitation target");
        target.setNoGravity(true);
        target.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0);
        target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        target.setHealth(health);
        target.setPos(x, 200, 13);
        require(level.addFreshEntity(target), "Could not add the cavitation target");
        return target.getUUID();
    }

    private static boolean killedByCavitation(LivingEntity target) {
        return target != null && !target.isAlive() && target.getLastDamageSource() instanceof SkillDamageSource source
                && source.getSkill() == Skills.TURBULENT_CAVITATION.get();
    }

    private static void jet(int action) {
        require(InputSystem.triggerPrimaryBindingForSkill(Skills.AIRFLOW_JET.get(),
                new InputSystem.BindingContext(InputSystem.InputType.KEYBOARD, InputConstants.KEY_R,
                        action, 0)), "Airflow Jet key did not execute");
    }

    private static void charge(int action) {
        require(InputSystem.triggerPrimaryBindingForSkill(Skills.LAMINAR_CUTTER.get(),
                new InputSystem.BindingContext(InputSystem.InputType.KEYBOARD, InputConstants.KEY_V,
                        action, InputConstants.MOD_ALT)), "Laminar charge key did not execute");
    }

    private static float equipReserve(ServerPlayer player) {
        var id = AcademyCraft.academy("compressed_air_canister");
        if (!BuiltInRegistries.ITEM.containsKey(id)) return 0.0f;
        var components = new CompoundTag();
        components.putFloat("academy:stored_mp", 30.0f);
        var item = new CompoundTag();
        item.putString("id", id.toString());
        item.put("components", components);
        var ops = player.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        player.getInventory().setItem(0, ItemStack.CODEC.parse(ops, item).getOrThrow());
        return 30.0f;
    }

    private static void exerciseLayout(HudLayoutEditorScreen screen, Minecraft client, HudLayout.Region region) {
        var rect = region.rect(client);
        var x = rect.getX() + rect.getWidth() / 2.0;
        var y = rect.getY() + rect.getHeight() / 2.0;
        var initial = region.getTranslateX();
        var initialScale = region.getScaleXY();
        var left = new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0);
        screen.mouseClicked(new MouseButtonEvent(x, y, left), false);
        var moved = new MouseButtonEvent(x - 12, y, left);
        screen.mouseDragged(moved, -12, 0);
        screen.mouseReleased(moved);
        require(region.getTranslateX() < initial, region + " did not move");
        screen.mouseScrolled(x - 12, y, 0, 1);
        require(region.getScaleXY() > initialScale, region + " did not scale");
        var right = new MouseButtonInfo(InputConstants.MOUSE_BUTTON_RIGHT, 0);
        screen.mouseClicked(new MouseButtonEvent(x - 12, y, right), false);
        require(region.getHidden(), region + " did not hide");
        screen.mouseClicked(new MouseButtonEvent(x - 12, y, right), false);
        require(!region.getHidden(), region + " did not reappear");
    }

    @SubscribeEvent
    public static void capture(RenderFrameEvent.Post event) {
        if (!ENABLED || capture == null) return;
        var name = capture;
        capture = null;
        var client = Minecraft.getInstance();
        Screenshot.grab(client.gameDirectory, name, client.gameRenderer.mainRenderTarget(), 1, _ -> {
            waitingForCapture = false;
            if (name.endsWith("exposure.png")) client.execute(() -> {
                AcademyCraft.LOGGER.info("COMBAT_BALANCE_CLIENT_PASSED");
                client.stop();
            });
        });
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
