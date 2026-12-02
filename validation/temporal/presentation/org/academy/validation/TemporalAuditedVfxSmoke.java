package org.academy.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.api.client.render.vfxgraph.runtime.ActiveEffect;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.api.client.renderer.TargetSelectionRenderer;
import org.academy.internal.client.render.vfx.DarkmatterVfxClient;
import org.academy.internal.client.render.vfx.MagneticLevitationVfxClient;
import org.academy.internal.client.render.vfx.RailgunChargeVfxClient;
import org.academy.internal.client.render.vfx.TargetSelectionOverlay;
import org.academy.internal.common.ability.accelerator.skills.lv1.VectorAccel;
import org.academy.internal.common.ability.electromaster.skills.lv4.Railgun;
import org.academy.internal.common.ability.teleport.skills.lv2.SelfTeleport;
import org.academy.internal.common.ability.teleport.targeting.TeleportTargeting;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.network.DarkmatterVisualPacket;
import org.academy.internal.common.network.MagneticSupportPacket;

import java.util.List;
import java.util.Map;

final class TemporalAuditedVfxSmoke {
    private static final int CHARGE_TICKS = 12;
    private static final List<DarkmatterVisualPacket.Kind> MAINTAINED = List.of(
            DarkmatterVisualPacket.Kind.GENERATION,
            DarkmatterVisualPacket.Kind.ELIMINATION,
            DarkmatterVisualPacket.Kind.PHASE_TUNING);
    private final Object markerKey = new Object();
    private final float[] formationStart = new float[MAINTAINED.size()];
    private Vec3 support;
    private Vec3 previousPosition;
    private VectorAccel.Client.Context dash;
    private SelfTeleport.Client.TeleportRenderContext teleport;
    private float avatarStart;
    private float arcStart;
    private int effectFrames;
    private int previewFrames;
    private int movingFrames;

    void prepare(LocalPlayer player, float scale) {
        boolean fresh = support == null;
        if (fresh) support = player.position().add(-1, -1, 0);
        MagneticLevitationVfxClient.accept(new MagneticSupportPacket(player.level().dimension().identifier(),
                player.getId(), true, support, Direction.UP));
        if (fresh || scale != 0) {
            for (var kind : MAINTAINED) publish(player, kind, true);
        }
        player.setData(AttachmentTypes.RAILGUN_DATA, new Railgun.Data(true, true, CHARGE_TICKS, false, false));
        RailgunChargeVfxClient.register();
        RailgunChargeVfxClient.tick(null);
    }

    void renderPreview(Minecraft client, LevelRenderEvent event) {
        var player = client.player;
        var avatar = client.getEntityRenderDispatcher().extractEntity(player, event.getPartialTick());
        var position = new Vec3(avatar.x, avatar.y, avatar.z);
        var eye = position.add(0, player.getEyeHeight(), 0);
        var look = player.getViewVector(avatar.partialTick);
        if (dash == null || avatar.ageInTicks - (double) read(dash, "chargeStartTick") > 25) {
            dash = new VectorAccel.Client.Context(player);
        }
        if (teleport == null) teleport = new SelfTeleport.Client.TeleportRenderContext(player);
        dash.onLevelRender(event);
        teleport.onLevelRender(event);
        var path = (List<?>) read(dash, "trajectoryPath");
        require(!path.isEmpty() && ((Vec3) path.getFirst()).distanceToSqr(position) < 1.0E-8,
                "Vector Accel preview detached from the avatar");
        var chargeStart = (double) read(dash, "chargeStartTick");
        require(Math.abs((float) read(dash, "chargeRatio")
                - VectorAccel.Server.getChargeRatio(chargeStart, avatar.ageInTicks)) < 1.0E-4, "Vector Accel charge phase");
        var destination = TeleportTargeting.findSelfTeleportCenter(player, eye, look, 40);
        require(((Vec3) read(teleport, "currentRenderPos")).distanceToSqr(destination == null ? eye : destination) < 1.0E-8,
                "Teleport preview ray detached from the avatar");
        TargetSelectionRenderer.renderEntity(event, markerKey, player,
                TargetSelectionRenderer.Palette.TELEPORT, TargetSelectionRenderer.State.LOCKED);
        var markers = (Map<?, ?>) read(TargetSelectionOverlay.class, "MARKERS");
        var bounds = (AABB) read(markers.get(markerKey), "bounds");
        var expected = player.getBoundingBox().move(position.subtract(player.position()));
        require(bounds.getCenter().distanceToSqr(expected.getCenter()) < 1.0E-8, "Lock marker detached from the avatar");
        previewFrames++;
    }

    void sample(Minecraft client, float frame) {
        var avatar = client.getEntityRenderDispatcher().extractEntity(client.player, frame);
        var effects = VfxGraphManager.INSTANCE.activeEffects();
        var arc = find(effects, "magnetic_levitation_support");
        var railgun = find(effects, "railgun_charge");
        var formations = MAINTAINED.stream().map(kind -> find(effects, kind.graph)).toList();
        if (arc == null || railgun == null || formations.contains(null) || !railgun.frameVisible()) return;

        var position = new Vec3(avatar.x, avatar.y, avatar.z);
        checkPosition(arc, position);
        for (var formation : formations) checkPosition(formation, position);
        float railgunAge = railgun.effect().floatParameter("time", -1);
        float strength = railgun.effect().floatParameter("strength", -1);
        require(Math.abs(railgunAge - avatar.ageInTicks / 20f) < .003,
                "Railgun animation did not use the avatar clock");
        require(Math.abs(strength - (CHARGE_TICKS + avatar.partialTick) / Railgun.CHARGE_TIME) < .003,
                "Railgun strength did not use the avatar phase");

        if (effectFrames++ == 0) {
            avatarStart = avatar.ageInTicks;
            arcStart = arc.gameAgeSeconds();
            for (int i = 0; i < formations.size(); i++) {
                formationStart[i] = formations.get(i).effect().floatParameter("time", -1);
            }
        } else {
            if (position.distanceToSqr(previousPosition) > 1.0E-8) movingFrames++;
            var elapsed = (avatar.ageInTicks - avatarStart) / 20f;
            require(Math.abs(arc.gameAgeSeconds() - arcStart - elapsed) < .02, "Magnetic support clock drift");
            for (int i = 0; i < formations.size(); i++) {
                var age = formations.get(i).effect().floatParameter("time", -1);
                require(Math.abs(age - formationStart[i] - elapsed) < .015, "Darkmatter formation clock drift");
            }
        }
        previousPosition = position;
    }

    void finish(LocalPlayer player, float rate, boolean immune, boolean thirdPerson, boolean expectMovement) {
        require(effectFrames >= 5 && previewFrames >= 5, "Too few audited VFX frames at rate " + rate
                + ": effects=" + effectFrames + ", previews=" + previewFrames);
        require(!expectMovement || movingFrames >= 3, "Audited VFX were not verified during movement");
        AcademyCraft.LOGGER.info("TEMPORAL_AUDITED_VFX_CHECK rate={} immune={} thirdPerson={} effects={} previews={} moving={}",
                rate, immune, thirdPerson, effectFrames, previewFrames, movingFrames);
        for (var kind : MAINTAINED) publish(player, kind, false);
        MagneticLevitationVfxClient.accept(new MagneticSupportPacket(player.level().dimension().identifier(),
                player.getId(), false, Vec3.ZERO, Direction.UP));
        player.setData(AttachmentTypes.RAILGUN_DATA, Railgun.Data.getDefault());
        player.removeData(AttachmentTypes.RAILGUN_DATA);
        RailgunChargeVfxClient.tick(null);
        support = null;
        dash = null;
        teleport = null;
        effectFrames = previewFrames = movingFrames = 0;
    }

    private static void publish(LocalPlayer player, DarkmatterVisualPacket.Kind kind, boolean active) {
        DarkmatterVfxClient.accept(new DarkmatterVisualPacket(player.level().dimension().identifier(),
                kind, player.getId(), active, player.position(), .6f, 1.8f, 1, 0, false, 1));
    }

    private static ActiveEffect find(List<ActiveEffect> effects, String name) {
        return effects.stream().filter(effect -> !effect.isStopped() && ("academy:vfxgraph/" + name).equals(effect.assetKey()))
                .findFirst().orElse(null);
    }

    private static void checkPosition(ActiveEffect effect, Vec3 position) {
        var actual = effect.position();
        require(position.distanceToSqr(actual.x, actual.y, actual.z) < 1.0E-5, effect.assetKey() + " detached from the avatar");
    }

    private static Object read(Object owner, String name) {
        try {
            var type = owner instanceof Class<?> staticOwner ? staticOwner : owner.getClass();
            var field = type.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(owner instanceof Class<?> ? null : owner);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Cannot inspect " + name, exception);
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
