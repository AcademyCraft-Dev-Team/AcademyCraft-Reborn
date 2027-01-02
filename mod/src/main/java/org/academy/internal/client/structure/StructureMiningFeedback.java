package org.academy.internal.client.structure;

import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.extensions.common.IClientBlockExtensions;
import org.academy.api.client.hud.terminal.TerminalHud;
import org.academy.internal.common.network.PlayerLeftClickSwingPacket;
import org.misaka.MisakaNetworkClient;

public final class StructureMiningFeedback {
    private StructureMiningFeedback() {
    }

    public static void swing(Minecraft minecraft) {
        var player = minecraft.player;
        if (player == null) return;
        player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), false);
        player.connection.send(ServerboundPunchPacket.INSTANCE);
        MisakaNetworkClient.send(PlayerLeftClickSwingPacket.INSTANCE);
    }

    public static void effects(Minecraft minecraft, BlockState state, BlockPos pos, Direction face, Vec3 point, boolean sound) {
        var level = minecraft.level;
        if (level == null || state.isAir()) return;
        var extension = IClientBlockExtensions.of(state);
        if (sound && !extension.playHitSound(state, level, pos, face, minecraft.getSoundManager())) {
            var type = state.getSounds(level, pos, minecraft.player);
            type.hitSound().ifPresent(hit -> level.playLocalSound(point.x, point.y, point.z, hit.value(), SoundSource.BLOCKS,
                    (type.volume() + 1.0F) / 8.0F, type.pitch() * 0.5F, false));
        }
        if (!extension.addHitEffects(state, level, pos, face, minecraft.particleEngine)) {
            minecraft.particleEngine.add(new TerrainParticle(level, point.x, point.y, point.z, 0, 0, 0, state, pos)
                    .updateSprite(state, pos).setPower(0.2F).scale(0.6F));
        }
    }

    public static boolean click(Minecraft minecraft, BlockState state, Vec3 point, boolean sound) {
        if (TerminalHud.Companion.isActive()) return false;
        var event = ClientHooks.onClickInput(0, minecraft.options.keyAttack, InteractionHand.MAIN_HAND);
        if (minecraft.player == null || minecraft.level == null) return false;
        if (event.shouldSwingHand()) {
            swing(minecraft);
            if (!state.isAir()) {
                minecraft.particleEngine.createParticle(new BlockParticleOption(ParticleTypes.BLOCK, state),
                        point.x, point.y, point.z, 0.0, 0.02, 0.0);
            }
        }
        if (!event.isCanceled() && sound && !state.isAir()) {
            var type = state.getSounds(minecraft.level, BlockPos.containing(point), minecraft.player);
            type.hitSound().ifPresent(soundEvent -> minecraft.level.playLocalSound(point.x, point.y, point.z, soundEvent.value(), SoundSource.BLOCKS,
                    (type.volume() + 1.0F) / 8.0F, type.pitch() * 0.5F, false));
        }
        return !event.isCanceled();
    }
}
