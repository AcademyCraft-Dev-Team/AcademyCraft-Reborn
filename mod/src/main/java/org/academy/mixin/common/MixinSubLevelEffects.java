package org.academy.mixin.common;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.sublevel.SubLevelEdit;
import org.academy.internal.common.sublevel.SubLevelInteractionSpace;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
abstract class MixinSubLevelEffects {
    @Inject(method = "playSeededSound(Lnet/minecraft/world/entity/player/Player;DDDLnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V",
            at = @At("HEAD"), cancellable = true)
    private void academy$playAtStructure(@Nullable Player except, double x, double y, double z, Holder<SoundEvent> sound,
                                         SoundSource source, float volume, float pitch, long seed, CallbackInfo ci) {
        if (!(SubLevelInteractionSpace.current() instanceof SubLevelEdit edit) || !edit.owns(ServerLevel.class.cast(this)))
            return;
        var point = edit.world(new Vec3(x, y, z));
        edit.defer(() -> edit.host().playSeededSound(except, point.x, point.y, point.z, sound, source, volume, pitch, seed));
        ci.cancel();
    }

    @Inject(method = "levelEvent", at = @At("HEAD"), cancellable = true)
    private void academy$eventAtStructure(@Nullable Player except, int type, BlockPos pos, int data, CallbackInfo ci) {
        if (!(SubLevelInteractionSpace.current() instanceof SubLevelEdit edit) || !edit.owns(ServerLevel.class.cast(this)))
            return;
        var world = BlockPos.containing(edit.world(Vec3.atCenterOf(pos)));
        edit.defer(() -> edit.host().levelEvent(type == 2001 ? null : except, type, world, data));
        ci.cancel();
    }
}
