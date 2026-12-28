package org.academy.internal.client.ability;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.input.InputSystem;
import org.academy.api.common.ability.WhiteWingAction;
import org.academy.api.common.ability.WingPose;
import org.academy.internal.client.render.vfx.WhiteWingVfxClient;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.flight.WingControlIntent;
import org.academy.internal.common.ability.accelerator.flight.WingFlightMotion;
import org.academy.internal.common.ability.accelerator.flight.WingFlightPose;
import org.academy.internal.common.ability.accelerator.skills.lv4.StormWing;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.BlackWing;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.PlatinumWing;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.WhiteWing;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.jspecify.annotations.Nullable;

/**
 * Local movement uses vanilla position reporting and collisions; server ticks never drive the pilot.
 */
@EventBusSubscriber(Dist.CLIENT)
public final class WingFlightClient {
    private static @Nullable LocalPlayer previousPlayer;
    private static int previousButtons;

    private WingFlightClient() {
    }

    public static WingControlIntent readControl() {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null) return new WingControlIntent(0, 0, 0);
        var buttons = 0;
        if (mc.gui.screen() == null) {
            if (down(InputConstants.KEY_W)) buttons |= WingControlIntent.FRONT;
            if (down(InputConstants.KEY_S)) buttons |= WingControlIntent.BACK;
            if (down(InputConstants.KEY_A)) buttons |= WingControlIntent.LEFT;
            if (down(InputConstants.KEY_D)) buttons |= WingControlIntent.RIGHT;
            if (down(InputConstants.KEY_SPACE)) buttons |= WingControlIntent.BOOST;
        }
        return new WingControlIntent(buttons, player.getYRot(), player.getXRot());
    }

    private static boolean down(int key) {
        return InputSystem.rawDown(InputSystem.InputType.KEYBOARD, key);
    }

    public static boolean travel(LocalPlayer player) {
        if (!WingFlightPose.hasActiveWing(player) || !player.isAlive() || player.isPassenger() || player.isSpectator()) {
            previousPlayer = null;
            previousButtons = 0;
            return false;
        }
        if (previousPlayer != player) previousButtons = 0;
        previousPlayer = player;
        var input = readControl();
        var phase = player.getData(AttachmentTypes.ACTIVATED_WHITE_WING.get())
                ? WhiteWingVfxClient.phase(player.getId()) : -1;
        if (phase == WhiteWingAction.DASH.ordinal()) {
            previousButtons = input.buttons();
            player.setDeltaMovement(Vec3.ZERO);
            player.resetFallDistance();
            player.setData(AttachmentTypes.WING_FLIGHT_POSE.get(), WingPose.FAST);
            return true;
        }
        var guarding = phase == WhiteWingAction.GUARD.ordinal();
        var config = player.getData(AttachmentTypes.ACTIVATED_STORM_WING.get()) ? StormWing.Client.CONFIG
                : player.getData(AttachmentTypes.ACTIVATED_BLACK_WING.get()) ? BlackWing.Client.CONFIG
                : player.getData(AttachmentTypes.ACTIVATED_WHITE_WING.get()) ? WhiteWing.Client.CONFIG
                : PlatinumWing.Client.CONFIG;
        var scale = player.getData(AttachmentTypes.ACTIVATED_STORM_WING.get())
                && AbilitySystemClient.getSkillProficiencyMilestone(Skills.STORM_WING.get()) >= 2 ? 1.15 : 1;
        var motion = WingFlightMotion.step(player.getDeltaMovement(), input,
                previousButtons, config.getRemainingMomentum(), scale);
        player.setDeltaMovement(guarding ? WingFlightMotion.limitGuardSpeed(motion) : motion);
        previousButtons = input.buttons();
        player.resetFallDistance();
        player.move(MoverType.SELF, player.getDeltaMovement());
        // Retain the original air drag, with no gravity during hover. No server velocity echo is needed.
        var retained = WingFlightMotion.afterMove(player.getDeltaMovement(), input.buttons());
        player.setDeltaMovement(guarding ? WingFlightMotion.limitGuardSpeed(retained) : retained);
        player.setData(AttachmentTypes.WING_FLIGHT_POSE.get(), input.has(WingControlIntent.BOOST)
                ? WingPose.FAST : input.buttons() != 0 ? WingPose.SLOW
                : WingFlightPose.coastingPose(player));
        return true;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Pre ignored) {
        var player = Minecraft.getInstance().player;
        if (player != previousPlayer || player == null || !WingFlightPose.hasActiveWing(player)) {
            previousPlayer = null;
            previousButtons = 0;
        }
    }
}
