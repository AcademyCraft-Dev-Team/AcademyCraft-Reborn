package org.academy.internal.client.validation;

import java.nio.file.Files;
import java.util.List;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Husk;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.api.common.ability.AbilityActorProfile;
import org.academy.api.common.ability.WhiteWingAction;
import org.academy.api.common.ability.vector.WingBladeGeometry;
import org.academy.api.server.ability.*;
import org.academy.api.server.damage.HealthLossGuards;
import org.academy.internal.client.render.vfx.WhiteWingVfxClient;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv5.CrossingTheAbyss;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.WhiteWingActionsRuntime;

/** Opt-in copied-world network/render smoke. Never edits a regular gameplay directory. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class WhiteWingClientSmoke {
    private static final boolean ENABLED = Boolean.getBoolean("academy.whiteWingSmoke");
    private static final String[] SCENES = {"idle", "guard", "slash", "slash_near", "slash_edge", "dash"};
    private static final String[] GRAPHS = {"white_wings", "white_wing_guard", "white_wing_slash",
            "white_wing_slash", "white_wing_slash", "white_wing_dash"};
    private static final int[] ACTIONS = {-1, 2, 0, 0, 0, 1};
    private static final String RUN = Long.toString(ProcessHandle.current().pid());
    private static boolean opened;
    private static boolean started;
    private static boolean finished;
    private static int startupTicks;
    private static int ticks;
    private static int stage;
    private static int visibleFrames;
    private static int phaseTick = -1;
    private static long submittedTriangles;
    private static boolean requested;
    private static volatile boolean saved;
    private static volatile Throwable failure;
    private static volatile int actorId = -1;
    private static volatile int desiredStage;
    private static volatile int serverStage = -1;
    private static volatile boolean cleaned;
    private static volatile MinecraftServer server;
    private static Husk actor;
    private static net.minecraft.server.level.ServerPlayer observer;
    private static Husk impactTarget;
    private static volatile int impactTargetId = -1;
    private static long actionReadyTick = -1;
    private static long guardImpactTick = -1;
    private static volatile boolean guardImpactDelivered;

    private WhiteWingClientSmoke() {}

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if (!ENABLED || finished) return;
        var client = Minecraft.getInstance();
        try {
            isolated(client);
            if (failure != null) throw new IllegalStateException("White-wing smoke worker failed", failure);
            if (client.level == null) { openCopiedWorld(client); return; }
            if (client.player == null || client.getSingleplayerServer() == null || client.gui.overlay() != null) return;
            require(++ticks < 1600, "White-wing smoke timed out at " + stage);
            if (!started) {
                started = true;
                server = client.getSingleplayerServer();
                var playerId = client.player.getUUID();
                client.options.pauseOnLostFocus = false;
                client.options.setCameraType(CameraType.FIRST_PERSON);
                client.options.fov().set(65);
                client.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
                if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
                server.execute(() -> {
                    try { prepare(server.getPlayerList().getPlayer(playerId)); }
                    catch (Throwable error) { failure = error; }
                });
            }
            if (saved) {
                if (stage == 3) client.setCameraEntity(client.player);
                saved = false;
                requested = false;
                visibleFrames = 0;
                phaseTick = -1;
                stage++;
                desiredStage = stage;
                submittedTriangles = VfxGraphManager.INSTANCE.instancingStatistics().materialTriangles();
            }
            if (stage == 1 && guardImpactDelivered
                    && client.level.getEntity(actorId) instanceof Husk guarded) {
                require(guarded.hurtTime == 0 && guarded.hurtDuration == 0,
                        "Guarded actor played its client hurt animation");
            }
            if (stage == SCENES.length && cleaned && !WhiteWingVfxClient.hasState(actorId)) {
                var subject = client.level.getEntity(actorId);
                require(subject != null && subject.isAlive(), "Smoke actor died during presentation");
                require(client.options.getCameraType() == CameraType.FIRST_PERSON
                        && !client.player.isDeadOrDying(), "Smoke lost its living unobstructed observer viewpoint");
                require(VfxGraphManager.INSTANCE.activeEffects().stream().noneMatch(effect ->
                        effect.assetKey().contains("vfxgraph/white_wing") && !effect.isExpired()),
                        "White-wing client cleanup retained a graph effect");
                AcademyCraft.LOGGER.info("WHITE_WING_CLIENT_SMOKE_PASSED actor={} scenes={} screenshots=white-wing-{}-*.png native_addon={}",
                        actorId, List.of(SCENES), RUN,
                        net.neoforged.fml.ModList.get().isLoaded("academy_inverse_reasoning"));
                finished = true;
                client.stop();
            }
        } catch (Throwable error) { fail(client, error); }
    }

    private static void openCopiedWorld(Minecraft client) {
        require(++startupTicks < 1400, "White-wing smoke never entered its copied world");
        if (client.gui.screen() instanceof net.minecraft.client.gui.screens.BackupConfirmScreen screen) {
            var label = net.minecraft.network.chat.Component.translatable("selectWorld.backupJoinConfirmButton").getString();
            for (var child : screen.children()) if (child instanceof net.minecraft.client.gui.components.Button button
                    && button.getMessage().getString().equals(label)) {
                button.onPress(new net.minecraft.client.input.InputWithModifiers() {
                    @Override public int input() { return 257; }
                    @Override public int modifiers() { return 0; }
                });
                return;
            }
        }
        if (!opened && client.isGameLoadFinished() && client.gui.overlay() == null
                && client.gui.screen() instanceof net.minecraft.client.gui.screens.TitleScreen) {
            require(Files.isRegularFile(client.gameDirectory.toPath().resolve("saves/New World/level.dat")),
                    "Copied New World is required");
            opened = true;
            client.options.pauseOnLostFocus = false;
            client.createWorldOpenFlows().openWorld("New World", client::stop);
        }
    }

    private static void prepare(net.minecraft.server.level.ServerPlayer player) {
        require(player != null, "Missing integrated-server player");
        observer = player;
        var level = player.level();
        var base = new BlockPos(player.blockPosition().getX(), Math.max(80, player.blockPosition().getY()),
                player.blockPosition().getZ());
        for (var position : BlockPos.betweenClosed(base.offset(-18, 0, -24), base.offset(18, 10, 36))) {
            level.setBlockAndUpdate(position, position.getY() == base.getY()
                    ? Blocks.OBSIDIAN.defaultBlockState() : Blocks.AIR.defaultBlockState());
        }
        level.getServer().setWeatherParameters(6000, 0, false, false);
        level.dimensionType().defaultClock().ifPresent(clock -> level.getServer().clockManager().setTotalTicks(clock, 6000));
        player.setGameMode(GameType.CREATIVE);
        CrossingTheAbyss.Server.forceDeactivate(player);
        player.setHealth(player.getMaxHealth());
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        player.setNoGravity(true);
        float observerYaw = (float) Math.toDegrees(Math.atan2(5, 10));
        player.connection.teleport(base.getX() + 5.5, base.getY() + 2.5, base.getZ() - 9.5, observerYaw, 10);
        actor = new Husk(EntityTypes.HUSK, level);
        actor.setPos(base.getX() + .5, base.getY() + 1, base.getZ() + .5);
        actor.setNoAi(true);
        actor.setNoGravity(true);
        actor.setInvulnerable(true);
        actor.setPersistenceRequired();
        actor.setYRot(0);
        actor.setXRot(0);
        actor.setYHeadRot(0);
        actor.setYBodyRot(0);
        level.addFreshEntity(actor);
        var skill = Skills.WHITE_WING.get().getKey();
        EntityAbilityService.assign(actor, new AbilityActorProfile(AcademyCraft.academy("white_wing_smoke"),
                AbilityCategories.ACCELERATOR.get().getKey(), 5, 5000, 1, 1, List.of(skill)));
        require(EntityAbilityService.tryCast(actor, AbilityCastRequest.autonomous(skill, null)) == AbilityCastResult.ACCEPTED,
                "NPC white-wing activation was rejected");
        actorId = actor.getId();
        serverStage = 0;
        AcademyCraft.LOGGER.info("WHITE_WING_CLIENT_SCENE_READY actor={} origin={}", actorId, actor.position());
    }

    @SubscribeEvent public static void serverTick(ServerTickEvent.Post event) {
        if (!ENABLED || finished || event.getServer() != server || actor == null || failure != null) return;
        try {
            require(actor.isAlive() && !actor.isRemoved(), "Presentation actor became unavailable");
            long now = actor.level().getGameTime();
            if (guardImpactTick >= 0 && now >= guardImpactTick && serverStage == 1 && desiredStage == 1) {
                require(HealthLossGuards.hasProtection(actor), "Guard impact arrived before its protection was active");
                var health = actor.getHealth();
                actor.setInvulnerable(false);
                try {
                    actor.hurtServer(observer.level(), actor.damageSources().generic(), 3);
                } finally {
                    actor.setInvulnerable(true);
                }
                require(actor.getHealth() == health, "Guard failed to absorb the client smoke hit");
                guardImpactDelivered = true;
                guardImpactTick = -1;
            }
            if (desiredStage <= serverStage) return;
            if (desiredStage == SCENES.length) {
                EntityAbilityService.setEnabled(actor, Skills.WHITE_WING.get().getKey(), false);
                require(!WhiteWingActionsRuntime.active(actor) && !HealthLossGuards.hasProtection(actor)
                        && WhiteWingActionsRuntime.epoch(actor) == -1, "Server shutdown retained its white-wing session");
                serverStage = desiredStage;
                cleaned = true;
                return;
            }
            var action = WhiteWingAction.values()[ACTIONS[desiredStage]];
            // Let maintained guard expire and wait for the preceding stroke/halo fade before a new action.
            if (WhiteWingActionsRuntime.isGuarding(actor) || WhiteWingActionsRuntime.isDashing(actor)) return;
            var state = EntityAbilityService.inspect(actor).orElseThrow();
            var context = new AbilityActorContext(actor, Skills.WHITE_WING.get(), state.profile().abilityPower(),
                    state.profile().damageMultiplier(), state.milestone(Skills.WHITE_WING.get().getKey()), state.cp());
            var check = WhiteWingActionsRuntime.check(context, action, null, 1);
            if (check == AbilityCastResult.BUSY || check == AbilityCastResult.COOLDOWN) return;
            if (actionReadyTick < 0) {
                prepareView(desiredStage);
                actionReadyTick = now + 15;
            }
            if (now < actionReadyTick) return;
            var result = EntityAbilityService.tryAction(actor, action.id(),
                    AbilityCastRequest.autonomous(Skills.WHITE_WING.get().getKey(), null));
            if (result == AbilityCastResult.BUSY) return;
            require(result == AbilityCastResult.ACCEPTED, "Presentation action rejected " + action + " " + result);
            serverStage = desiredStage;
            actionReadyTick = -1;
            if (action == WhiteWingAction.GUARD) guardImpactTick = now + 5;
        } catch (Throwable error) { failure = error; }
    }

    private static void prepareView(int scene) {
        if (impactTarget != null) { impactTarget.discard(); impactTarget = null; impactTargetId = -1; }
        var origin = actor.position();
        if (scene != 3 && scene != 4) {
            observer.connection.teleport(origin.x + 5, origin.y + 1.5, origin.z - 10,
                    (float) Math.toDegrees(Math.atan2(5, 10)), 10);
            return;
        }
        var center = scene == 3 ? actor.getEyePosition().add(0, 0, 2)
                : WingBladeGeometry.slashPoint(actor.getEyePosition(), actor.getLookAngle(), 0, .1, 30);
        impactTarget = new Husk(EntityTypes.HUSK, actor.level());
        impactTarget.setNoAi(true);
        impactTarget.setNoGravity(true);
        impactTarget.setPersistenceRequired();
        impactTarget.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);
        impactTarget.setHealth(200);
        impactTarget.setPos(center.subtract(0, impactTarget.getBbHeight() * .5, 0));
        actor.level().addFreshEntity(impactTarget);
        impactTargetId = impactTarget.getId();
        var cameraFeet = scene == 3 ? origin.add(.2, .12, .45) : origin.add(29, 1.3, 8);
        var look = center.subtract(cameraFeet.add(0, observer.getEyeHeight(), 0));
        float yaw = (float) -Math.toDegrees(Math.atan2(look.x, look.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(look.y, Math.sqrt(look.x * look.x + look.z * look.z)));
        observer.connection.teleport(cameraFeet.x, cameraFeet.y, cameraFeet.z, yaw, pitch);
    }

    @SubscribeEvent public static void render(RenderFrameEvent.Post event) {
        if (!ENABLED || finished || !started || stage >= SCENES.length || requested || serverStage != stage) return;
        var client = Minecraft.getInstance();
        if (client.level == null || client.gui.overlay() != null || client.gui.screen() != null) return;
        try {
            var subject = client.level.getEntity(actorId);
            if (subject == null || !subject.isAlive() || !WhiteWingVfxClient.hasState(actorId)
                    || WhiteWingVfxClient.phase(actorId) != ACTIONS[stage]) { visibleFrames = 0; phaseTick = -1; return; }
            if (phaseTick < 0) phaseTick = ticks;
            if (stage == 3 && client.getCameraEntity() != subject) {
                client.setCameraEntity(subject);
                phaseTick = ticks;
                visibleFrames = 0;
                return;
            }
            // The first sector is outside a forward first-person FOV; capture the central blade.
            if (ticks - phaseTick < (stage == 0 ? 20 : stage == 1 ? 6 : stage == 3 ? 7 : ACTIONS[stage] == 1 ? 3 : 0)) return;
            if (stage == 1 && !guardImpactDelivered) return;
            if (stage == 3 || stage == 4) {
                var target = client.level.getEntity(impactTargetId);
                if (!(target instanceof net.minecraft.world.entity.LivingEntity living) || living.hurtTime <= 0
                        || living.getHealth() >= living.getMaxHealth()) return;
            }
            var manager = VfxGraphManager.INSTANCE;
            require(manager.budget().curveStripVerticesReserved() <= manager.budget().maxCurveStripVerticesPerFrame(),
                    "The rendered frame exceeded its global curve-strip vertex budget");
            boolean geometry = manager.activeEffects().stream().anyMatch(effect ->
                    effect.assetKey().equals("academy:vfxgraph/" + GRAPHS[stage]) && effect.renderVisible()
                            && effect.effect().stripBuffer() != null && effect.effect().stripBuffer().count() > 0);
            if (!geometry || manager.instancingStatistics().materialTriangles() <= submittedTriangles) return;
            if (++visibleFrames < (stage == 0 ? 24 : 3)) return;
            require(client.options.getCameraType() == CameraType.FIRST_PERSON,
                    "Capture requires the unobstructed living observer's world camera");
            requested = true;
            var name = "white-wing-" + RUN + "-" + SCENES[stage] + ".png";
            var path = client.gameDirectory.toPath().resolve("screenshots").resolve(name);
            Screenshot.grab(client.gameDirectory, name, client.gameRenderer.mainRenderTarget(), 1, message -> {
                try {
                    require(Files.isRegularFile(path) && Files.size(path) > 0, "Screenshot failed " + message.getString());
                    AcademyCraft.LOGGER.info("WHITE_WING_CLIENT_CAPTURE scene={} path={} submitted_triangles={} curve_vertices_reserved={} curve_vertices_rejected={}",
                            SCENES[stage], path.toAbsolutePath(), manager.instancingStatistics().materialTriangles(),
                            manager.budget().curveStripVerticesReserved(), manager.budget().curveStripVerticesRejected());
                    saved = true;
                } catch (Throwable error) { failure = error; }
            });
        } catch (Throwable error) { fail(client, error); }
    }

    private static void isolated(Minecraft client) {
        require(client.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString()
                .startsWith("white-wing-client-smoke"), "Isolated white-wing-client-smoke directory required");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private static void fail(Minecraft client, Throwable error) {
        AcademyCraft.LOGGER.error("WHITE_WING_CLIENT_SMOKE_FAILED", error);
        finished = true;
        client.stop();
    }
}
