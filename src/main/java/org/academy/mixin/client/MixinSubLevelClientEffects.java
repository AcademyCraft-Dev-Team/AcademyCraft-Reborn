package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.client.sublevel.SubLevelPrediction;
import org.academy.internal.common.sublevel.SubLevelInteractionSpace;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientLevel.class)
abstract class MixinSubLevelClientEffects {
    @Inject(method = "setBlock", at = @At("HEAD"), cancellable = true)
    private void academy$predictWrite(BlockPos pos, BlockState state, int flags, int depth, CallbackInfoReturnable<Boolean> result) {
        if (SubLevelInteractionSpace.current() instanceof SubLevelPrediction prediction && prediction.owns(ClientLevel.class.cast(this)))
            result.setReturnValue(prediction.write(pos, state));
    }

    @WrapMethod(method = "playSeededSound(Lnet/minecraft/world/entity/Entity;DDDLnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V")
    private void academy$sound(@Nullable Entity except, double x, double y, double z, Holder<SoundEvent> sound,
                               SoundSource source, float volume, float pitch, long seed, Operation<Void> original) {
        if (SubLevelInteractionSpace.current() instanceof SubLevelPrediction prediction && prediction.owns(ClientLevel.class.cast(this))) {
            var point = prediction.world(new Vec3(x, y, z));
            original.call(except, point.x, point.y, point.z, sound, source, volume, pitch, seed);
        } else original.call(except, x, y, z, sound, source, volume, pitch, seed);
    }

    @WrapMethod(method = "doAddParticle")
    private void academy$particle(ParticleOptions particle, boolean override, boolean always, double x, double y, double z,
                                  double dx, double dy, double dz, Operation<Void> original) {
        if (SubLevelInteractionSpace.current() instanceof SubLevelPrediction prediction && prediction.owns(ClientLevel.class.cast(this))) {
            var point = prediction.world(new Vec3(x, y, z));
            var speed = prediction.direction(new Vec3(dx, dy, dz));
            original.call(particle, override, always, point.x, point.y, point.z, speed.x, speed.y, speed.z);
        } else original.call(particle, override, always, x, y, z, dx, dy, dz);
    }
}
