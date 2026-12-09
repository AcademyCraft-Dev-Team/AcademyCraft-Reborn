package org.academy.validation;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.renderer.state.level.WeatherRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.gui.LoadingErrorScreen;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.gui.screen.UiScreen;
import org.academy.api.client.gui.widget.ButtonWidget;
import org.academy.api.client.gui.widget.TextWidget;
import org.academy.api.client.gui.widget.Widget;
import org.academy.api.client.gui.widget.WidgetContainer;
import org.academy.api.common.entitycontrol.ControlCapability;
import org.academy.api.common.entitycontrol.ControlDirective;
import org.academy.api.common.entitycontrol.MentalControlApi;
import org.academy.api.common.entitycontrol.MentalImmunity;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.SkillAvailability;
import org.academy.api.server.entity.EntityExecutionService;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalChannel;
import org.academy.api.server.time.TemporalField;
import org.academy.api.server.time.TemporalFieldLease;
import org.academy.api.server.time.TemporalImmunityPolicy;
import org.academy.api.server.time.TemporalPauseSource;
import org.academy.api.server.time.TemporalScope;
import org.academy.internal.client.time.TemporalClientClocks;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.academy.internal.client.time.TemporalWeatherPresentation;
import org.academy.internal.client.terminal.ControlTerminalClient;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.ability.effect.TimedSkillEffectRuntime;
import org.academy.internal.common.network.ControlTerminalPackets.*;
import org.academy.internal.common.world.item.Items;
import org.academy.internal.server.entity.EntityExecutionWorldCleanup;
import org.academy.internal.server.misaka.MisakaLoadedSisterIndex;
import org.academy.internal.server.terminal.ControlTerminal;
import org.academy.internal.server.world.level.storage.MisakaSisterRoster;
import org.academy.mixin.common.ExecutionEntityLookupAccess;
import org.academy.mixin.common.ExecutionPersistentManagerAccess;
import org.academy.mixin.common.LivingEntityDamageInvoker;
import org.academy.mixin.common.PersistentEntitySectionManagerAccessor;
import org.academy.mixin.common.ServerLevelEntityManagerAccessor;

import java.util.concurrent.CompletableFuture;
import java.util.Set;
import java.util.UUID;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class ControlTerminalSmoke {
    private static final String LANGUAGE = System.getProperty("academy.controlTerminal.language", "en_us");
    private static final boolean HEAD_ONLY = Boolean.getBoolean("academy.controlTerminal.headOnly");
    private static boolean opened;
    private static boolean stopped;
    private static volatile boolean screenshotSaved;
    private static int ticks;
    private static int phase;
    private static int wait;
    private static Mob subject;
    private static Mob immune;
    private static Mob ally;
    private static CompletableFuture<Void> serverStep;
    private static CompletableFuture<Void> languageReload;
    private static boolean castCompleted;
    private static int baseDeathId;
    private static float deathAge;
    private static boolean delayedDeath;
    private static double frozenWeather;
    private static long frozenDimensionTime;
    private static int survivalStartTick;
    private static long survivalStartWorldTime;
    private static int observedRenderRate;
    private static TemporalFieldLease[] clockFields;
    private static long[] serverTimes;
    private static long frozenClientDay;
    private static int allyId;
    private static double previousAllyAge;
    private static TemporalFieldLease allyAcceleration;
    private static boolean observedAllyAcceleration;
    private static Mob turningMob;
    private static int turningMobId;
    private static float turningHeadYaw = 100.0F;
    private static float lastRenderedHeadYaw;
    private static int headSamples;

    private ControlTerminalSmoke() {}

    @SubscribeEvent
    public static void moveTurningMob(EntityTickEvent.Post event) {
        if (event.getEntity() != turningMob) return;
        turningMob.setPos(turningMob.position().add(0.04, 0, 0));
        turningMob.setYBodyRot(turningHeadYaw - 55);
        turningMob.setYHeadRot(turningHeadYaw);
    }

    @SubscribeEvent
    public static void sampleRenderClock(RenderFrameEvent.Pre event) {
        var delta = Minecraft.getInstance().getDeltaTracker();
        float actual = delta.getGameTimeDeltaTicks();
        float base = TemporalClientClocks.simulationTracker(delta).getGameTimeDeltaTicks();
        if (base <= 0) return;
        double rate = actual / base;
        if (rate == 0.0D) observedRenderRate |= 1;
        if (Math.abs(rate - 0.25D) < 0.001D) observedRenderRate |= 2;
        if (Math.abs(rate - 2.0D) < 0.001D) observedRenderRate |= 4;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        if (stopped) return;
        try {
            require(++ticks < 1800, "Timed out at phase " + phase);
            var server = client.getSingleplayerServer();
            if (server == null || client.player == null || client.level == null) {
                if (client.gui.screen() instanceof AccessibilityOnboardingScreen screen) screen.onClose();
                if (client.gui.screen() instanceof LoadingErrorScreen warning) {
                    for (var widget : warning.children()) {
                        if (widget instanceof Button button
                                && button.getMessage().getString().equals("Proceed to main menu")) {
                            button.onPress(new MouseButtonEvent(0, 0, new MouseButtonInfo(0, 0)));
                            break;
                        }
                    }
                }
                if (!opened && client.isGameLoadFinished() && client.gui.overlay() == null
                        && client.gui.screen() instanceof TitleScreen screen) {
                    if (languageReload != null) {
                        if (!languageReload.isDone()) return;
                        languageReload.join();
                    } else if (!client.getLanguageManager().getSelected().equals(LANGUAGE)) {
                        client.getLanguageManager().setSelected(LANGUAGE);
                        client.options.languageCode = LANGUAGE;
                        languageReload = client.reloadResourcePacks();
                        return;
                    }
                    opened = true;
                    client.options.pauseOnLostFocus = false;
                    client.createWorldOpenFlows().createFreshLevel("control-terminal-" + System.currentTimeMillis(),
                            new LevelSettings("Control terminal validation", GameType.CREATIVE,
                                    new LevelSettings.DifficultySettings(Difficulty.NORMAL, false, false),
                                    true, WorldDataConfiguration.DEFAULT),
                            new WorldOptions(7314L, false, false), WorldPresets::createNormalWorldDimensions, screen);
                }
                return;
            }
            if (serverStep != null) {
                if (!serverStep.isDone()) return;
                serverStep.join();
                serverStep = null;
            }
            if (wait-- > 0) return;
            var id = client.player.getUUID();
            switch (phase) {
                case 0 -> {
                    if (HEAD_ONLY) {
                        phase = 25;
                        wait = 15;
                        break;
                    }
                    serverStep = server.submit(() -> prepare(server.getPlayerList().getPlayer(id)));
                    wait = 25;
                }
                case 1 -> {
                    client.gui.setScreen(null);
                    require(!client.player.isCreative(), "Terminal GUI fixture was not in survival");
                    client.options.keyShift.setDown(true);
                    var click = new InputEvent.InteractionKeyMappingTriggered(1, client.options.keyUse,
                            net.minecraft.world.InteractionHand.MAIN_HAND);
                    ControlTerminalClient.interact(click);
                    client.options.keyShift.setDown(false);
                    require(click.isCanceled(), "Terminal did not consume the item-use input");
                    wait = 10;
                }
                case 2 -> {
                    var screen = client.gui.screen();
                    require(screen instanceof UiScreen && screen.getTitle().getString().equals(
                            Component.translatable("item.academy.academy_control_terminal").getString()), "Terminal GUI did not open");
                    click((UiScreen) screen, "mode.teleport");
                    wait = 3;
                }
                case 3 -> {
                    click((UiScreen) client.gui.screen(), client.level.dimension().identifier() + "  \u25be", false);
                    wait = 3;
                }
                case 4 -> {
                    var name = LANGUAGE.equals("en_us") ? "control-terminal-teleport.png"
                            : "control-terminal-teleport-" + LANGUAGE + ".png";
                    Screenshot.grab(client.gameDirectory, name, client.gameRenderer.mainRenderTarget(),
                            1, message -> screenshotSaved = true);
                    wait = 15;
                }
                case 5 -> {
                    require(screenshotSaved, "Client screenshot was not captured");
                    client.gui.setScreen(null);
                    serverStep = server.submit(() -> dimension(server.getPlayerList().getPlayer(id)));
                    wait = 3;
                }
                case 6 -> {
                    serverStep = server.submit(() -> entityTime(server.getPlayerList().getPlayer(id)));
                    wait = 3;
                }
                case 7 -> {
                    serverStep = server.submit(() -> mental(server.getPlayerList().getPlayer(id)));
                    wait = 3;
                }
                case 8 -> {
                    serverStep = server.submit(() -> verifyStupor(server.getPlayerList().getPlayer(id)));
                    wait = 5;
                }
                case 9 -> {
                    serverStep = server.submit(() -> impression(server.getPlayerList().getPlayer(id)));
                    wait = 3;
                }
                case 10, 11, 12, 13, 14 -> {
                    int step = phase - 10;
                    serverStep = server.submit(() -> faction(server.getPlayerList().getPlayer(id), step));
                    wait = 3;
                }
                case 15 -> {
                    serverStep = server.submit(() -> removalAndTeleport(server.getPlayerList().getPlayer(id)));
                    wait = 5;
                }
                case 16 -> {
                    serverStep = server.submit(() -> dropsAndNamedTeleport(server.getPlayerList().getPlayer(id)));
                    wait = 5;
                }
                case 17 -> {
                    serverStep = server.submit(() -> pauseWeather(server.getPlayerList().getPlayer(id)));
                    wait = 8;
                }
                case 18 -> {
                    frozenWeather = TemporalWeatherPresentation.sample(client.level, 0.0F);
                    require(frozenWeather == TemporalWeatherPresentation.sample(client.level, 1.0F),
                            "Frozen precipitation advanced between frames");
                    frozenDimensionTime = client.level.getGameTime();
                    require(precipitationOffset(client, 0.0F, false) == precipitationOffset(client, 1.0F, false),
                            "Frozen rain texture scrolled");
                    makeSnowy(client);
                    require(precipitationOffset(client, 0.0F, true) == precipitationOffset(client, 1.0F, true),
                            "Frozen snow texture scrolled");
                    wait = 5;
                }
                case 19 -> {
                    require(frozenWeather == TemporalWeatherPresentation.sample(client.level, 0.0F),
                            "Frozen precipitation advanced between ticks");
                    require(client.level.getGameTime() == frozenDimensionTime && (observedRenderRate & 1) != 0,
                            "The client dimension time or render clock advanced during terminal freeze");
                    serverStep = server.submit(() -> startSlowDeathAndCast(server.getPlayerList().getPlayer(id)));
                    wait = 12;
                }
                case 20 -> {
                    double start = TemporalWeatherPresentation.sample(client.level, 0.0F);
                    require(TemporalWeatherPresentation.sample(client.level, 1.0F) - start == 0.25D,
                            "Precipitation was not rendered at one-quarter speed");
                    require(precipitationOffset(client, 0.0F, true) != precipitationOffset(client, 1.0F, true),
                            "Slow snow texture did not advance");
                    require((observedRenderRate & 2) != 0, "The client render clock did not observe quarter speed");
                    var clientAlly = client.level.getEntity(allyId);
                    require(clientAlly != null, "The accelerated animation fixture was not tracked");
                    previousAllyAge = TemporalEntityPresentation.sampleAge(clientAlly, 0.99F);
                    serverStep = server.submit(() -> verifyImmuneCast(server.getPlayerList().getPlayer(id)));
                }
                case 21 -> {
                    var clientAlly = client.level.getEntity(allyId);
                    if (clientAlly != null) {
                        double age = TemporalEntityPresentation.sampleAge(clientAlly, 0.99F);
                        require(age >= previousAllyAge, "Accelerated animation age moved backwards");
                        double span = TemporalEntityPresentation.sampleAge(clientAlly, 1.0F)
                                - TemporalEntityPresentation.sampleAge(clientAlly, 0.0F);
                        if (Math.abs(span - 1.5D) < 1.0E-6D) observedAllyAcceleration = true;
                        previousAllyAge = age;
                    }
                    var entity = client.level.getEntity(baseDeathId);
                    if (entity instanceof LivingEntity living) {
                        if (living.deathTime >= 10 && !delayedDeath) {
                            // Deliberately introduce the client/server death-phase skew under test.
                            living.deathTime -= 4;
                            delayedDeath = true;
                        }
                        var pose = (LivingEntityRenderState) client.getEntityRenderDispatcher().extractEntity(living, 1.0F);
                        require(pose.deathTime >= deathAge, "Slowed death animation moved backwards");
                        deathAge = pose.deathTime;
                        return;
                    }
                    require(delayedDeath && deathAge >= 20, "Slowed entity disappeared before finishing its death animation");
                    require(observedAllyAcceleration, "The entity renderer did not advance one and a half ticks per tick");
                    serverStep = server.submit(() -> {
                        var player = server.getPlayerList().getPlayer(id);
                        allyAcceleration.close();
                        restoreWorldRate(player);
                        var temporal = TemporalApi.get(player);
                        clockFields = new TemporalFieldLease[] {
                                temporal.acquireField(TemporalField.scale(TemporalScope.save(),
                                        Set.of(TemporalChannel.SERVER_CLOCK), 0)),
                                temporal.acquireField(TemporalField.scale(TemporalScope.dimension(Level.NETHER),
                                        Set.of(TemporalChannel.LEVEL_CLOCK), 2)),
                                temporal.acquireField(TemporalField.scale(TemporalScope.dimension(Level.OVERWORLD),
                                        Set.of(TemporalChannel.CLIENT_CLOCK), 2))
                        };
                    });
                    wait = 5;
                }
                case 22 -> {
                    frozenClientDay = client.level.getDefaultClockTime();
                    serverStep = server.submit(() -> {
                        serverTimes = clockTimes(server);
                    });
                    wait = 25;
                }
                case 23 -> {
                    require(client.level.getDefaultClockTime() == frozenClientDay, "Client's global clock did not freeze");
                    require(observedRenderRate == 7, "Client renderer did not receive all requested rates");
                    serverStep = server.submit(() -> {
                        long[] after = clockTimes(server);
                        long elapsed = after[0] - serverTimes[0];
                        require(elapsed >= 10 && after[1] - serverTimes[1] == 2 * elapsed,
                                "Derived dimension failed to advance independently of the overworld");
                        require(after[2] == serverTimes[2], "Global world clock advanced while frozen");
                        var player = server.getPlayerList().getPlayer(id);
                        configure(player, Mode.TELEPORT, Ai.STUPOR, 100);
                        ControlTerminal.handle(player, new Request(Action.TELEPORT, Mode.TELEPORT, Ai.STUPOR,
                                100, false, false, "", "", Level.NETHER.identifier().toString(), 0, 85, 0));
                    });
                    wait = 30;
                }
                case 24 -> {
                    require(client.level.dimension().equals(Level.NETHER), "Client did not enter the accelerated dimension");
                    long clientTime = client.level.getGameTime();
                    serverStep = server.submit(() -> {
                        long[] current = clockTimes(server);
                        long serverTolerance = Math.max(10, (current[1] - current[0]) / 3);
                        require(Math.abs(clientTime - current[1]) < serverTolerance,
                                "Client did not synchronize the active dimension's native game time");
                        for (var field : clockFields) field.close();
                        removeReflectedPlayer(server.getPlayerList().getPlayer(id));
                    });
                    wait = 5;
                }
                case 25 -> {
                    AcademyCraft.LOGGER.info("CONTROL_TERMINAL_SMOKE_PASSED");
                    stopped = true;
                    client.stop();
                }
                case 26 -> {
                    serverStep = server.submit(() -> startTurningMob(server.getPlayerList().getPlayer(id)));
                    wait = 6;
                }
                case 27 -> {
                    sampleTurningMob(client);
                    if (++headSamples < 55) return;
                    requireHeadYaw(100.0F);
                    headSamples = 0;
                    serverStep = server.submit(() -> {
                        turningHeadYaw = 179.0F;
                    });
                }
                case 28 -> {
                    sampleTurningMob(client);
                    if (++headSamples < 24) return;
                    requireHeadYaw(179.0F);
                    headSamples = 0;
                    serverStep = server.submit(() -> {
                        turningHeadYaw = -170.0F;
                    });
                }
                case 29 -> {
                    sampleTurningMob(client);
                    if (++headSamples < 24) return;
                    requireHeadYaw(-170.0F);
                    AcademyCraft.LOGGER.info("CONTROL_TERMINAL_HEAD_SMOKE_PASSED");
                    stopped = true;
                    client.stop();
                }
                default -> throw new IllegalStateException("Unknown phase " + phase);
            }
            phase++;
        } catch (Throwable failure) {
            AcademyCraft.LOGGER.error("CONTROL_TERMINAL_SMOKE_FAILED", failure);
            stopped = true;
            client.stop();
        }
    }

    private static void prepare(ServerPlayer player) {
        player.setGameMode(GameType.SURVIVAL);
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ACADEMY_CONTROL_TERMINAL));
        require(ControlTerminal.canUse(player), "The survival operator could not use the terminal");
        var guest = FakePlayerFactory.get(player.level(), new GameProfile(UUID.randomUUID(), "terminal-guest"));
        guest.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ACADEMY_CONTROL_TERMINAL));
        require(!ControlTerminal.canUse(guest), "A player without operator permission could use the terminal");
        BlockPos platform = player.blockPosition().above(12);
        for (BlockPos position : BlockPos.betweenClosed(platform.offset(-7, 0, -7), platform.offset(7, 0, 7))) {
            player.level().setBlockAndUpdate(position, Blocks.STONE.defaultBlockState());
        }
        player.teleportTo(platform.getX() + 0.5, platform.getY() + 1, platform.getZ() + 0.5);
        player.setYRot(0);
        player.setXRot(0);
        subject = EntityTypes.ZOMBIE.create(player.level(), EntitySpawnReason.COMMAND);
        immune = EntityTypes.ZOMBIE.create(player.level(), EntitySpawnReason.COMMAND);
        ally = EntityTypes.ZOMBIE.create(player.level(), EntitySpawnReason.COMMAND);
        require(subject != null && immune != null && ally != null, "Could not spawn fixtures");
        subject.setNoAi(true);
        immune.setNoAi(true);
        ally.setNoAi(true);
        subject.snapTo(player.getX(), player.getY(), player.getZ() + 3, 0, 0);
        immune.snapTo(player.getX() + 3, player.getY(), player.getZ() + 3, 0, 0);
        ally.snapTo(player.getX() - 3, player.getY(), player.getZ() + 3, 0, 0);
        immune.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.ACADEMY_CONTROL_TERMINAL));
        require(player.level().addFreshEntity(subject) && player.level().addFreshEntity(immune)
                && player.level().addFreshEntity(ally), "Fixtures were not admitted");
    }

    private static void startTurningMob(ServerPlayer player) {
        turningMob = EntityTypes.ZOMBIE.create(player.level(), EntitySpawnReason.COMMAND);
        require(turningMob != null, "Could not create slow head fixture");
        turningMob.setNoAi(true);
        turningMob.setNoGravity(true);
        turningMob.snapTo(player.getX() - 3, player.getY() + 4, player.getZ(), 0, 0);
        require(player.level().addFreshEntity(turningMob), "Could not spawn slow head fixture");
        turningMobId = turningMob.getId();
        TemporalApi.get(player).acquireField(TemporalField.scale(
                TemporalScope.entities(Set.of(turningMob.getUUID())), Set.of(TemporalChannel.ENTITY), 0.25));
    }

    private static void sampleTurningMob(Minecraft client) {
        var turning = client.level.getEntity(turningMobId);
        require(turning != null, "The slow moving head fixture was not tracked");
        for (int sample = 0; sample <= 2; sample++) {
            var pose = (LivingEntityRenderState) client.getEntityRenderDispatcher().extractEntity(turning, sample / 2.0F);
            float yaw = Mth.wrapDegrees(pose.yRot + pose.bodyRot);
            float step = Mth.wrapDegrees(yaw - lastRenderedHeadYaw);
            require(step >= -0.1F,
                    "The slow moving mob looked backwards: " + lastRenderedHeadYaw + " -> " + yaw);
            require(headSamples == 0 || step <= 20.0F,
                    "The slow moving mob snapped between frames: " + lastRenderedHeadYaw + " -> " + yaw);
            lastRenderedHeadYaw = yaw;
        }
    }

    private static void requireHeadYaw(float target) {
        require(Math.abs(Mth.wrapDegrees(lastRenderedHeadYaw - target)) <= 1.0F,
                "Client head did not reach the server's direction: expected " + target + ", saw " + lastRenderedHeadYaw);
    }

    private static void dimension(ServerPlayer player) {
        configure(player, Mode.DIMENSION_TIME, Ai.STUPOR, 100);
        ControlTerminal.handle(player, Request.click(Action.LEFT));
        var temporal = TemporalApi.get(player);
        require(temporal.effectiveScale(player.level(), TemporalChannel.LEVEL_CLOCK) == 0, "Dimension clock did not pause");
        require(temporal.effectiveScale(subject, TemporalChannel.ENTITY) == 0, "Unprotected entity did not pause");
        require(temporal.effectiveScale(immune, TemporalChannel.ENTITY) == 1, "Equipped terminal did not confer immunity");
        ControlTerminal.handle(player, Request.click(Action.RESET));
        require(temporal.effectiveScale(player.level(), TemporalChannel.LEVEL_CLOCK) == 1, "Dimension clock did not reset");
    }

    private static void entityTime(ServerPlayer player) {
        player.setYRot(0);
        player.setXRot(0);
        configure(player, Mode.ENTITY_TIME, Ai.STUPOR, 100);
        ControlTerminal.handle(player, Request.click(Action.LEFT));
        var temporal = TemporalApi.get(player);
        require(temporal.effectiveScale(subject, TemporalChannel.ENTITY) == 0, "Aimed entity did not pause");
        require(temporal.effectiveScale(immune, TemporalChannel.ENTITY) == 1, "Unselected entity was affected");
    }

    private static void mental(ServerPlayer player) {
        configure(player, Mode.ENTITY_TIME, Ai.STUPOR, 100);
        ControlTerminal.handle(player, Request.click(Action.RIGHT));
        require(TemporalApi.get(player).effectiveScale(subject, TemporalChannel.ENTITY) == 1, "Entity did not resume");
        configure(player, Mode.AI, Ai.STUPOR, 100);
    }

    private static void verifyStupor(ServerPlayer player) {
        ControlTerminal.handle(player, Request.click(Action.RIGHT));
        require(MentalControlApi.effectiveDirective(subject, ControlCapability.FREEZE_AI).isPresent(),
                "Aimed entity did not receive Mental Stupor");
    }

    private static void impression(ServerPlayer player) {
        configure(player, Mode.AI, Ai.IMPRESSION, 100);
        aim(player, subject);
        ControlTerminal.handle(player, Request.click(Action.RIGHT));
        require(MentalControlApi.effectiveDirective(subject, ControlCapability.RELATION_CONTROL)
                .orElse(null) instanceof ControlDirective.ImpressionAlliance, "Impression did not create an alliance");
    }

    private static void faction(ServerPlayer player, int step) {
        if (step == 0) {
            configure(player, Mode.AI, Ai.FACTION, 100);
            ControlTerminal.handle(player, factionRequest(Action.ADD_FACTION, Ai.FACTION, "alpha"));
            ControlTerminal.handle(player, factionRequest(Action.ADD_FACTION, Ai.FACTION, "beta"));
        }
        if (step < 3) {
            var member = step == 0 ? subject : step == 1 ? ally : immune;
            ControlTerminal.handle(player, factionRequest(Action.CONFIGURE, Ai.FACTION, step < 2 ? "alpha" : "beta"));
            aim(player, member);
            ControlTerminal.handle(player, Request.click(Action.RIGHT));
            return;
        }
        if (step == 3) {
            require(ControlTerminal.shareFaction(subject, ally) && !ControlTerminal.shareFaction(subject, immune),
                    "Faction memberships did not match the presets");
            ControlTerminal.handle(player, factionRequest(Action.CONFIGURE, Ai.MISIDENTIFICATION, "alpha"));
        }
        aim(player, step == 3 ? subject : immune);
        if (step == 3) {
            ControlTerminal.handle(player, Request.click(Action.RIGHT));
            return;
        }
        var immunitySource = AcademyCraft.academy("control_terminal_smoke");
        var feedback = Component.literal("Mental immunity fixture");
        MentalImmunity.set(ally, immunitySource, feedback, true);
        try {
            require(MentalImmunity.isImmune(ally), "Faction fixture did not gain mental immunity");
            ControlTerminal.handle(player, Request.click(Action.RIGHT));
            require(forcedTarget(subject) instanceof ControlDirective.ForceTarget(var subjectTarget)
                            && subjectTarget.equals(immune.getUUID())
                            && forcedTarget(ally) == null
                            && forcedTarget(immune) instanceof ControlDirective.ForceTarget(var immuneTarget)
                            && (immuneTarget.equals(subject.getUUID()) || immuneTarget.equals(ally.getUUID())),
                    "Faction misidentification did not skip the immune member and affect both groups");
        } finally {
            MentalImmunity.set(ally, immunitySource, feedback, false);
        }
    }

    private static ControlDirective forcedTarget(Mob mob) {
        return MentalControlApi.effectiveDirective(mob, ControlCapability.FORCE_TARGET).orElse(null);
    }

    private static Request factionRequest(Action action, Ai ai, String name) {
        return new Request(action, Mode.AI, ai, 100, false, true, name, "", "", 0, 0, 0);
    }

    private static void aim(ServerPlayer player, Mob target) {
        var delta = target.getBoundingBox().getCenter().subtract(player.getEyePosition());
        player.setYRot((float) Math.toDegrees(Math.atan2(-delta.x, delta.z)));
        player.setXRot((float) Math.toDegrees(Math.atan2(-delta.y, delta.horizontalDistance())));
    }

    private static void removalAndTeleport(ServerPlayer player) {
        configure(player, Mode.REMOVE, Ai.STUPOR, 100);
        aim(player, subject);
        var id = subject.getUUID();
        subject.setHealth(0);
        ((LivingEntityDamageInvoker) subject).academy$setDead(true);
        require(!subject.isAlive() && subject.isDeadOrDying(), "Fixture was not dying");
        var level = player.level();
        var manager = ((ServerLevelEntityManagerAccessor) level).academy$getEntityManager();
        var lookup = (ExecutionEntityLookupAccess) ((ExecutionPersistentManagerAccess) manager).academy$executionLookup();
        lookup.academy$executionById().remove(subject.getId());
        lookup.academy$executionByUuid().remove(id);
        var sections = ((PersistentEntitySectionManagerAccessor<?>) manager).academy$getSectionStorage();
        require(level.getEntity(id) == null && level.getEntity(subject.getId()) == null
                && EntityExecutionWorldCleanup.sectionContains(sections, subject), "Fixture was not a spatial orphan");
        ControlTerminal.handle(player, Request.click(Action.RIGHT));
        require(EntityExecutionService.isTerminal(subject) && !subject.isAlive() && subject.isDeadOrDying()
                && ((LivingEntityDamageInvoker) subject).academy$isDead() && subject.getHealth() == 0
                && EntityExecutionWorldCleanup.residualIndexes(level, subject, id).isEmpty(),
                "Aimed spatial orphan or its indexes remained");
        require(immune.isAlive() && level.getEntity(immune.getUUID()) == immune, "Nearby entity was affected");

        var sister = org.academy.internal.common.world.entity.EntityTypes.MISAKA_SISTER.get()
                .create(player.level(), EntitySpawnReason.COMMAND);
        require(sister != null, "Could not create Misaka sister fixture");
        sister.snapTo(player.getX() + 4, player.getY(), player.getZ(), 0, 0);
        require(player.level().addFreshEntity(sister), "Misaka sister fixture was not admitted");
        var rosterId = sister.getMisakaUuid();
        var roster = MisakaSisterRoster.get(player.level().getServer());
        require(rosterId != null && roster.get(rosterId).isPresent(), "Misaka sister was not registered");
        ControlTerminal.handle(player, new Request(Action.REMOVE, Mode.REMOVE, Ai.STUPOR, 100, false, false,
                "", sister.getUUID().toString(), "", 0, 0, 0));
        require(sister.isRemoved() && !sister.isAlive() && roster.get(rosterId).isEmpty()
                && MisakaLoadedSisterIndex.getByMisakaUuid(rosterId) == null, "Misaka sister retirement was incomplete");

        configure(player, Mode.TELEPORT, Ai.STUPOR, 100);
        ControlTerminal.handle(player, new Request(Action.TELEPORT, Mode.TELEPORT, Ai.STUPOR, 100, false, false,
                "", immune.getUUID().toString(), Level.NETHER.identifier().toString(), 0, 85, 0));
        require(immune.isRemoved(), "Entity was not transferred to Nether");
    }

    private static void dropsAndNamedTeleport(ServerPlayer player) {
        var level = player.level();
        var position = player.position().add(3, 0, 0);
        for (boolean drops : new boolean[] {false, true}) {
            var pig = EntityTypes.PIG.create(level, EntitySpawnReason.COMMAND);
            require(pig != null, "Could not create loot fixture");
            pig.snapTo(position.x, position.y, position.z, 0, 0);
            require(level.addFreshEntity(pig), "Loot fixture was not admitted");
            var bounds = pig.getBoundingBox().inflate(2);
            var before = level.getEntitiesOfClass(ItemEntity.class, bounds).size();
            ControlTerminal.handle(player, new Request(Action.CONFIGURE, Mode.REMOVE, Ai.STUPOR, 100, drops, false,
                    "", "", "", 0, 0, 0));
            ControlTerminal.handle(player, new Request(Action.REMOVE, Mode.REMOVE, Ai.STUPOR, 100, drops, false,
                    "", pig.getUUID().toString(), "", 0, 0, 0));
            require(pig.isRemoved(), "Loot fixture was not removed");
            var after = level.getEntitiesOfClass(ItemEntity.class, bounds).size();
            require(drops ? after > before : after == before, "Unexpected drops with toggle set to " + drops);
        }
        ally.setCustomName(Component.literal("Terminal Destination"));
        configure(player, Mode.TELEPORT, Ai.STUPOR, 100);
        ControlTerminal.handle(player, new Request(Action.FOLLOW, Mode.TELEPORT, Ai.STUPOR, 100, false, false,
                "", "Terminal Destination", "", 0, 0, 0));
        require(player.position().distanceToSqr(ally.position()) < 0.01, "Teleport by custom entity name failed");
    }

    private static void armReflection(ServerPlayer player) {
        var system = AbilitySystemServer.getSystem(player);
        var id = player.getUUID();
        system.setPlayerAbilityCategory(id, AbilityCategories.ACCELERATOR.get());
        system.setPlayerLevel(id, 5);
        var skill = Skills.VECTOR_REFLECTION.get();
        system.addPlayerSkill(player, skill.getKeyString());
        var data = system.getPlayerData(id);
        data.setAcademyMaxCp(1000);
        data.getCpData().setMaxCP(1000);
        data.getCpData().setAvailableCP(1000);
        if (!skill.isEnabled(player)) skill.toggle(player);
        VectorReflection.Server.maintainProtection(player);
        require(VectorReflection.Server.isActive(player), "Reflection fixture did not activate");
    }

    private static void pauseWeather(ServerPlayer player) {
        player.level().getServer().setWeatherParameters(0, 1_000, true, false);
        configure(player, Mode.DIMENSION_TIME, Ai.STUPOR, 100);
        ControlTerminal.handle(player, Request.click(Action.LEFT));
    }

    private static long[] clockTimes(net.minecraft.server.MinecraftServer server) {
        return new long[] {server.overworld().getGameTime(), server.getLevel(Level.NETHER).getGameTime(),
                server.overworld().getDefaultClockTime()};
    }

    private static void makeSnowy(Minecraft client) {
        var camera = client.gameRenderer.mainCamera().blockPosition();
        var biome = client.level.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.SNOWY_PLAINS);
        int centerX = SectionPos.blockToSectionCoord(camera.getX());
        int centerZ = SectionPos.blockToSectionCoord(camera.getZ());
        for (int x = centerX - 2; x <= centerX + 2; x++) {
            for (int z = centerZ - 2; z <= centerZ + 2; z++) {
                if (client.level.hasChunk(x, z)) {
                    client.level.getChunk(x, z).fillBiomesFromNoise((qx, qy, qz, climate) -> biome, Climate.empty());
                }
            }
        }
    }

    private static float precipitationOffset(Minecraft client, float phase, boolean snow) {
        var state = new WeatherRenderState();
        client.level.setRainLevel(1.0F);
        client.levelRenderer.weatherEffectRenderer().extractRenderState(
                client.level, phase, client.gameRenderer.mainCamera().position(), state);
        var columns = snow ? state.snowColumns : state.rainColumns;
        require(!columns.isEmpty(), "Fixture did not produce " + (snow ? "snow" : "rain") + " geometry");
        return columns.getFirst().vOffset();
    }

    private static void startSlowDeathAndCast(ServerPlayer player) {
        configure(player, Mode.DIMENSION_TIME, Ai.STUPOR, 25);
        ControlTerminal.handle(player, Request.click(Action.RIGHT));
        var temporal = TemporalApi.get(player);
        allyId = ally.getId();
        try (var immunity = temporal.acquireImmunity(ally, Set.of(TemporalPauseSource.ACADEMY_PAUSE),
                TemporalImmunityPolicy.ALL_RATES)) {
            require(temporal.effectiveScale(ally, TemporalChannel.ENTITY) == 1.0D,
                    "Academy-scoped immunity did not cover the terminal's dimension field");
        }
        require(temporal.effectiveScale(ally, TemporalChannel.ENTITY) == 0.25D,
                "Released Academy immunity continued to exempt the target");
        var victim = EntityTypes.PIG.create(player.level(), EntitySpawnReason.COMMAND);
        require(victim != null, "Could not create slowed death fixture");
        victim.snapTo(player.getX() + 3, player.getY(), player.getZ(), 0, 0);
        require(player.level().addFreshEntity(victim), "Slowed death fixture did not spawn");
        baseDeathId = victim.getId();
        victim.kill(player.level());
        armReflection(player);
        player.setGameMode(GameType.SURVIVAL);
        var kinetic = Skills.KINETIC_ENERGY_APPLIED.get();
        AbilitySystemServer.getSystem(player).addPlayerSkill(player, kinetic.getKeyString());
        if (!kinetic.isEnabled(player)) kinetic.toggle(player);
        survivalStartTick = player.tickCount;
        survivalStartWorldTime = player.level().getGameTime();
        require(TimedSkillEffectRuntime.schedule(player, 6, () -> castCompleted = true), "Skill scheduling failed");
    }

    private static void verifyImmuneCast(ServerPlayer player) {
        require(VectorReflection.Server.isActive(player) && player.gameMode() == GameType.SURVIVAL,
                "Reflection fixture was not a protected survival player");
        require(TemporalApi.get(player).effectiveScale(player, TemporalChannel.ENTITY) == 1.0D,
                "Reflection did not exempt the caster from terminal slow time");
        require(SkillAvailability.requestExecution(player, Skills.KINETIC_ENERGY_APPLIED.get(), false),
                "Reflection caster failed the ability execution gate during terminal slow time");
        require(castCompleted && player.tickCount - survivalStartTick > player.level().getGameTime() - survivalStartWorldTime,
                "Delayed skill did not use the immune player's logical time");
        allyAcceleration = TemporalApi.get(player).acquireField(TemporalField.scale(
                TemporalScope.entities(Set.of(ally.getUUID())), Set.of(TemporalChannel.ENTITY), 6));
    }

    private static void restoreWorldRate(ServerPlayer player) {
        player.setGameMode(GameType.CREATIVE);
        ControlTerminal.handle(player, Request.click(Action.RESET));
    }

    private static void removeReflectedPlayer(ServerPlayer player) {
        armReflection(player);
        var id = player.getUUID();
        configure(player, Mode.REMOVE, Ai.STUPOR, 100);
        ControlTerminal.handle(player, new Request(Action.REMOVE, Mode.REMOVE, Ai.STUPOR, 100, false, false,
                "", id.toString(), "", 0, 0, 0));
        require(!VectorReflection.Server.isActive(player) && player.getHealth() == 0 && !player.isAlive(),
                "Terminal did not deactivate and clear the reflected player");
    }

    private static void configure(ServerPlayer player, Mode mode, Ai ai, int step) {
        ControlTerminal.handle(player, new Request(Action.CONFIGURE, mode, ai, step, false, false,
                "", "", "", 0, 0, 0));
    }

    private static void click(UiScreen screen, String key) {
        click(screen, key, true);
    }

    private static void click(UiScreen screen, String text, boolean translate) {
        var label = translate ? Component.translatable("screen.academy.control_terminal." + text).getString() : text;
        var widget = findButton(screen.getRoot(), label);
        require(widget != null, "Button missing: " + label);
        var x = widget.getAbsoluteX() + widget.getWidth() / 2;
        var y = widget.getAbsoluteY() + widget.getHeight() / 2;
        var mouse = new MouseButtonEvent(x, y, new MouseButtonInfo(0, 0));
        screen.mouseMoved(x, y);
        require(screen.mouseClicked(mouse, false), "Button rejected click: " + label);
        screen.mouseReleased(mouse);
    }

    private static ButtonWidget findButton(Widget widget, String label) {
        if (!(widget instanceof WidgetContainer container)) return null;
        if (widget instanceof ButtonWidget button && container.getChildren().get("label") instanceof TextWidget text
                && text.getText().equals(label)) return button;
        for (var child : container.getChildren().values()) {
            var match = findButton(child, label);
            if (match != null) return match;
        }
        return null;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
