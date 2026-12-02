package org.academy.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.client.render.vfxgraph.runtime.ActiveEffect;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalChannel;
import org.academy.api.server.time.TemporalField;
import org.academy.api.server.time.TemporalFieldLease;
import org.academy.api.server.time.TemporalPauseSource;
import org.academy.api.server.time.TemporalScope;
import org.academy.internal.common.world.entity.EntityTypes;
import org.academy.internal.common.world.entity.projectile.DarkmatterFeatherProjectile;
import org.academy.internal.common.world.entity.skill.MagneticWeaponBlade;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

final class TemporalProjectileVfxSmoke {
    private static final double[] RATES = {0.25, 2.5, 0, 1};
    private CompletableFuture<Void> transition;
    private TemporalFieldLease field;
    private MagneticWeaponBlade blade;
    private DarkmatterFeatherProjectile feather;
    private int stage;
    private int rendered;
    private int moving;
    private int ageTick;
    private int rateObservedTick = -1;
    private int ticks;
    private Vec3 previous;
    private float initialFeatherAge;
    private float initialEffectAge;

    void tick(Minecraft client, MinecraftServer server) {
        if (transition != null) {
            if (++ticks > 110) throw new IllegalStateException("Projectile VFX stage timed out: " + stage);
            return;
        }
        var playerId = client.player.getUUID();
        transition = server.submit(() -> configure(server.getPlayerList().getPlayer(playerId)));
    }

    private void configure(ServerPlayer player) {
        if (field != null) {
            field.close();
            field = null;
        }
        if (stage == 0) {
            var level = player.level();
            blade = new MagneticWeaponBlade(EntityTypes.MAGNETIC_WEAPON_BLADE.get(), level);
            blade.configure(player, new ItemStack(Items.IRON_SWORD));
            feather = new DarkmatterFeatherProjectile(EntityTypes.DARKMATTER_FEATHER_PROJECTILE.get(), level);
            feather.configure(player, null, new Vec3(1, 0, 0), 0, 0);
            feather.setPos(player.position().add(2, 2, 0));
            feather.setDeltaMovement(.035, 0, 0);
            try {
                var lifetime = DarkmatterFeatherProjectile.class.getDeclaredField("maximumLifetime");
                lifetime.setAccessible(true);
                lifetime.setInt(feather, 240);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
            require(level.addFreshEntity(blade) && level.addFreshEntity(feather), "Could not spawn weapon and feather");
        } else if (stage <= RATES.length) {
            double rate = RATES[stage - 1];
            if (rate != 0) feather.setDeltaMovement(.035, 0, 0);
            if (rate != 1) field = TemporalApi.get(player).acquireField(new TemporalField(
                    TemporalScope.entities(Set.of(blade.getUUID(), feather.getUUID())), Set.of(TemporalChannel.ENTITY),
                    rate, TemporalPauseSource.ACADEMY_PAUSE));
        } else {
            blade.discard();
            feather.discard();
        }
    }

    boolean render(Minecraft client, float frame) {
        if (client.level == null || transition == null || !transition.isDone()) return false;
        transition.join();
        if (stage > RATES.length) return true;
        var clientBlade = client.level.getEntity(blade.getId());
        var clientFeather = client.level.getEntity(feather.getId());
        var bladeArc = effect("magnetic_weapon");
        var featherTrail = effect("darkmatter_feather");
        if (clientBlade == null || clientFeather == null || bladeArc == null || featherTrail == null) return false;
        if (stage == 0) {
            advance();
            return false;
        }
        double rate = RATES[stage - 1];
        var renderer = client.getEntityRenderDispatcher();
        var early = renderer.extractEntity(clientFeather, 0);
        var late = renderer.extractEntity(clientFeather, .8f);
        var measured = (late.ageInTicks - early.ageInTicks) / .8;
        if (Math.abs(measured - rate) > (rate == 2.5 ? .51 : .002)) return false;
        // A rate packet may replace the previous frame's interpolation window.
        if (rateObservedTick < 0) rateObservedTick = ticks;
        if (ticks - rateObservedTick < 3) return false;
        var bladePose = renderer.extractEntity(clientBlade, frame);
        var featherPose = renderer.extractEntity(clientFeather, frame);
        var featherPosition = new Vec3(featherPose.x, featherPose.y, featherPose.z);
        require(new Vec3(bladePose.x, bladePose.y, bladePose.z).distanceToSqr(
                bladeArc.position().x, bladeArc.position().y, bladeArc.position().z) < 1.0E-5, "Magnetic blade arc detached");
        require(featherPosition.distanceToSqr(featherTrail.position().x, featherTrail.position().y,
                featherTrail.position().z) < 1.0E-5, "Darkmatter feather trail detached");
        if (rendered++ == 0) {
            ageTick = ticks;
            initialFeatherAge = featherPose.ageInTicks;
            initialEffectAge = featherTrail.gameAgeSeconds();
        } else {
            if (featherPosition.distanceToSqr(previous) > 1.0E-8) moving++;
            var elapsed = featherTrail.gameAgeSeconds() - initialEffectAge;
            var entityElapsed = (featherPose.ageInTicks - initialFeatherAge) / 20f;
            require(Math.abs(elapsed - entityElapsed) < .025, "Darkmatter feather clock drift at " + rate
                    + ": effect=" + elapsed + ", entity=" + entityElapsed);
        }
        previous = featherPosition;
        if (rendered >= 8 && ticks - ageTick >= 6 && (rate == 0 || moving >= 3)) {
            AcademyCraft.LOGGER.info("TEMPORAL_PROJECTILE_VFX_CHECK rate={} frames={} moving={}", rate, rendered, moving);
            advance();
        }
        return false;
    }

    private void advance() {
        stage++;
        transition = null;
        rendered = moving = ticks = 0;
        rateObservedTick = -1;
    }

    private static ActiveEffect effect(String graph) {
        var key = "academy:vfxgraph/" + graph;
        return VfxGraphManager.INSTANCE.activeEffects().stream()
                .filter(effect -> !effect.isStopped() && key.equals(effect.assetKey())).findFirst().orElse(null);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
