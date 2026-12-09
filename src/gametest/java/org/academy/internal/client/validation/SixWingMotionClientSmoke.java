package org.academy.internal.client.validation;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.render.vfxgraph.shape.HumanoidSurfacePose;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.darkmatter.skills.lv5.DarkmatterSixWings;
import org.academy.internal.common.ability.darkmatter.skills.lv5.SixWingFlightState;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.EnumSet;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class SixWingMotionClientSmoke {
    private static final boolean ENABLED = Boolean.getBoolean("academy.sixWingReview");
    private static final boolean COLD_SECTION = Boolean.getBoolean("academy.sixWingColdSection");
    private static final EnumSet<SixWingFlightState> seen = EnumSet.noneOf(SixWingFlightState.class);
    private static final long RUN = ProcessHandle.current().pid();
    private static boolean setup, done, opened;
    private static volatile boolean ready;
    private static volatile Throwable failure;
    private static int tick, lastShot = -1, startup;
    private static final CameraProbe firstPerson = new CameraProbe(), chaseCamera = new CameraProbe();
    private static int accelerationFrames, missingPlayerFrames, uncompiledFrames;
    private static boolean submitted;
    private static SectionRenderDispatcher.RenderSection heldSection;
    private static SectionMesh heldMesh;

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!ENABLED || done) return;
        var mc = Minecraft.getInstance();
        try {
            if (!mc.gameDirectory.toPath().toAbsolutePath().normalize().endsWith("six-wing-motion-review"))
                throw new IllegalStateException("Expected dedicated six-wing review world");
            if (failure != null) throw new IllegalStateException(failure);
            if (++startup > 2400) throw new IllegalStateException("Timed out loading the review world");
            if (mc.level == null && startup % 100 == 0)
                AcademyCraft.LOGGER.info("Six-wing review loading screen: {}", mc.gui.screen());
            if (!opened && mc.isGameLoadFinished() && mc.gui.overlay() == null
                    && mc.gui.screen() instanceof net.minecraft.client.gui.screens.TitleScreen) {
                opened = true;
                mc.createWorldOpenFlows().openWorld("Six Wing Review", mc::stop);
                return;
            }
            if (mc.gui.screen() instanceof net.minecraft.client.gui.screens.BackupConfirmScreen screen) {
                String proceed = net.minecraft.network.chat.Component.translatable("selectWorld.backupJoinConfirmButton").getString();
                for (var child : screen.children()) if (child instanceof net.minecraft.client.gui.components.Button button
                        && button.getMessage().getString().equals(proceed)) {
                    button.onPress(new net.minecraft.client.input.InputWithModifiers() {
                        public int input() { return 257; }
                        public int modifiers() { return 0; }
                    });
                    return;
                }
            }
            if (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null || mc.gui.overlay() != null) return;
            if (!setup) {
                setup = true;
                mc.options.pauseOnLostFocus = false;
                mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                mc.options.fov().set(80);
                mc.options.bobView().set(true);
                mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
                if (!mc.gui.hud.isHidden()) mc.gui.hud.toggle();
                mc.gui.setScreen(null);
                mc.mouseHandler.releaseMouse();
                var id = mc.player.getUUID();
                var server = mc.getSingleplayerServer();
                server.execute(() -> {
                    try {
                        var player = server.getPlayerList().getPlayer(id);
                        var system = AbilitySystemServer.getSystem(player);
                        system.setPlayerAbilityCategory(id, AbilityCategories.DARKMATTER.get());
                        system.setPlayerLevel(id, 5);
                        system.addPlayerSkill(player, Skills.DARKMATTER_SIX_WINGS.get().getKeyString());
                        var data = system.getPlayerData(id);
                        data.setAcademyMaxCp(1_000_000);
                        data.getCpData().setMaxCP(1_000_000);
                        data.getCpData().setAvailableCP(1_000_000);
                        player.setGameMode(GameType.SURVIVAL);
                        player.setInvulnerable(true);
                        for (var slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET})
                            player.setItemSlot(slot, ItemStack.EMPTY);
                        for (int x = -5; x <= 5; x++) for (int z = -6; z <= 6; z++)
                            player.level().setBlockAndUpdate(new BlockPos(x, 139, z), Blocks.SMOOTH_STONE.defaultBlockState());
                        for (int x = -4; x <= 4; x++)
                            player.level().setBlockAndUpdate(new BlockPos(x, 143, 0), Blocks.AIR.defaultBlockState());
                        player.level().setBlockAndUpdate(new BlockPos(0, 143, 0), Blocks.SMOOTH_STONE.defaultBlockState());
                        player.connection.teleport(.5,144,.5,0,0);
                        player.level().getServer().setWeatherParameters(6000,0,false,false);
                        player.level().dimensionType().defaultClock().ifPresent(clock -> server.clockManager().setTotalTicks(clock,6000));
                        if (!DarkmatterSixWings.Server.debugSetActive(player,true)) throw new IllegalStateException("Activation failed");
                        player.getAbilities().flying = false;
                        player.onUpdateAbilities();
                        player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
                        ready = true;
                    } catch (Throwable e) { failure = e; }
                });
            }
            if (!ready) return;
            tick++;
            if (tick < 10 && mc.player.getAbilities().flying) {
                mc.player.getAbilities().flying = false;
                mc.player.onUpdateAbilities();
            }
            if (tick == 30) mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            if (tick == 36) {
                var server = mc.getSingleplayerServer();
                server.execute(() -> {
                    for (int x = -4; x <= 4; x++)
                        server.overworld().setBlockAndUpdate(new BlockPos(x, 143, 0), Blocks.SMOOTH_STONE.defaultBlockState());
                });
            }
            if (tick == 45) {
                mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                mc.player.getAbilities().flying = true;
                mc.player.onUpdateAbilities();
            }
            mc.options.keyJump.setDown(tick >= 45 && tick < 58);
            mc.options.keyUp.setDown(tick >= 98 && tick < 147 || tick >= 205 && tick < 300);
            mc.options.keySprint.setDown(tick >= 205 && tick < 300);
            if (tick >= 205 && tick < 300) mc.player.setSprinting(true);
            if (tick == 278) mc.options.setCameraType(CameraType.FIRST_PERSON);
            if (tick == 300) mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            if (tick == 300) mc.player.setSprinting(false);
            if (tick == 312) {
                var id = mc.player.getUUID();
                var server = mc.getSingleplayerServer();
                server.execute(() -> DarkmatterSixWings.Server.debugSetActive(server.getPlayerList().getPlayer(id),false));
            }
            if (tick > 335) {
                firstPerson.report("first");
                chaseCamera.report("chase");
                AcademyCraft.LOGGER.info("SIX_WING_ACCEL frames={} missing={} uncompiled={}", accelerationFrames, missingPlayerFrames, uncompiledFrames);
                if (accelerationFrames < 30 || missingPlayerFrames != 0) throw new IllegalStateException("Dropped camera actor during acceleration");
                if (COLD_SECTION && uncompiledFrames == 0) throw new IllegalStateException("Section rebuild was not exercised");
                if (seen.size()!=4) throw new IllegalStateException("Missing rendered states: " + seen);
                AcademyCraft.LOGGER.info("SIX_WING_REVIEW_PASSED {}",seen);
                done = true;
                mc.stop();
            }
        } catch (Throwable e) {
            done = true;
            AcademyCraft.LOGGER.error("SIX_WING_REVIEW_FAILED",e);
            throw new IllegalStateException("Six-wing review failed", e);
        }
    }

    private static final class CameraProbe {
        double initial = Double.NaN;
        double range, angles, bob;
        int count;
        void sample(Minecraft mc) {
            var camera = mc.gameRenderer.mainCamera();
            var player = mc.player;
            float t = camera.getCameraEntityPartialTicks(mc.getDeltaTracker());
            var feet = new net.minecraft.world.phys.Vec3(player.xOld, player.yOld, player.zOld).lerp(player.position(), t);
            double distance = camera.position().distanceTo(feet.add(0, player.getEyeHeight(), 0));
            if (Double.isNaN(initial)) initial = distance;
            range = Math.max(range, Math.abs(distance - initial));
            angles = Math.max(angles, Math.max(Math.abs(camera.xRot()-player.getViewXRot(t)),
                    Math.abs(net.minecraft.util.Mth.wrapDegrees(camera.yRot()-player.getViewYRot(t)))));
            bob = Math.max(bob, Math.abs(mc.gameRenderer.gameRenderState().levelRenderState.cameraRenderState.entityRenderState.bob));
            count++;
        }
        void report(String view) {
            AcademyCraft.LOGGER.info("SIX_WING_CAMERA view={} frames={} maxOffset={} maxAngle={} maxBob={}", view, count, range, angles, bob);
            if (count < 5 || range > .015 || angles > .05 || bob > .001)
                throw new IllegalStateException("Unstable straight-flight camera in " + view);
        }
    }

    @SubscribeEvent
    public static void beginFrame(RenderFrameEvent.Pre event) {
        if (ENABLED) submitted = false;
        if (!ENABLED || !COLD_SECTION || tick < 219 || tick > 225) return;
        var mc = Minecraft.getInstance();
        var view = mc.levelRenderer.viewArea();
        if (mc.player == null || view == null) return;
        heldSection = view.getRenderSectionAt(mc.player.blockPosition());
        if (heldSection != null) heldMesh = heldSection.sectionMesh.getAndSet(CompiledSectionMesh.UNCOMPILED);
    }

    @SubscribeEvent
    public static void playerSubmitted(net.neoforged.neoforge.client.event.RenderPlayerEvent.Post<?> event) {
        if (!ENABLED || !ready) return;
        var player = Minecraft.getInstance().player;
        if (player != null && event.getRenderState().id == player.getId() && !event.getRenderState().isInvisible)
            submitted = true;
    }

    @SubscribeEvent
    public static void frame(RenderFrameEvent.Post event) {
        if (!ENABLED || !ready || done) return;
        var mc = Minecraft.getInstance();
        boolean forcedCold = heldSection != null && mc.player != null
                && !mc.levelRenderer.isSectionCompiledAndVisible(mc.player.blockPosition());
        if (heldSection != null) {
            heldSection.sectionMesh.compareAndSet(CompiledSectionMesh.UNCOMPILED, heldMesh);
            heldSection = null;
            heldMesh = null;
        }
        if (mc.player == null || mc.gui.screen()!=null) return;
        if (tick >= 283 && tick <= 297) firstPerson.sample(mc);
        if (tick >= 238 && tick <= 270) chaseCamera.sample(mc);
        if (tick >= 202 && tick <= 257) {
            accelerationFrames++;
            if (forcedCold || !mc.levelRenderer.isSectionCompiledAndVisible(mc.player.blockPosition())) uncompiledFrames++;
            if (!submitted) missingPlayerFrames++;
        }
        if (tick < 2 || tick > 326 || tick % 2 != 0 || tick == lastShot) return;
        var chest = HumanoidSurfacePose.get(mc.player.getId());
        if (chest == null) return;
        lastShot = tick;
        var state = mc.player.getData(AttachmentTypes.SIX_WING_FLIGHT.get());
        float angle = chest[HumanoidSurfacePose.BODY].getUnnormalizedRotation(new Quaternionf())
                .getEulerAnglesZYX(new Vector3f()).x;
        if (mc.player.getData(AttachmentTypes.DARKMATTER_SIX_WINGS.get()) && switch (state) {
            case FAST -> Math.abs(angle-Math.toRadians(72.5)) < .02;
            case SLOW -> Math.abs(angle-Math.toRadians(20)) < .02;
            default -> true;
        }) seen.add(state);
        String name = "sixwing-%d-%04d-%s.png".formatted(RUN,tick,state.name().toLowerCase(java.util.Locale.ROOT));
        Screenshot.grab(mc.gameDirectory,name,mc.gameRenderer.mainRenderTarget(),1,ignored -> {});
        if (tick%15 == 0) AcademyCraft.LOGGER.info("SIX_WING_CAPTURE tick={} state={} root={} actual={}",
                tick,state,Math.toDegrees(angle),mc.player.getDeltaMovement().horizontalDistance());
    }
}
