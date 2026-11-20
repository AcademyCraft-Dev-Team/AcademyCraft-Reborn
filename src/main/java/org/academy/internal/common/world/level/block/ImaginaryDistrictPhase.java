package org.academy.internal.common.world.level.block;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.jspecify.annotations.Nullable;

import java.util.Set;

public final class ImaginaryDistrictPhase {
    private ImaginaryDistrictPhase() {
    }

    public static boolean canPerceive(@Nullable Entity entity) {
        if (entity instanceof Projectile projectile) entity = projectile.getOwner();
        return entity != null
                && Boolean.TRUE.equals(entity.getExistingDataOrNull(AttachmentTypes.IMAGINARY_DISTRICT_PERCEPTION.get()));
    }

    public static boolean collides(CollisionContext context) {
        return context instanceof EntityCollisionContext entityContext && canPerceive(entityContext.getEntity());
    }

    public static boolean isPhased(BlockState state) {
        return state.is(Blocks.PHASED_IRON.get()) || state.is(Blocks.INERT_AIM_DIFFUSION_FIELD.get());
    }

    public static boolean isPhased(BlockGetter level, BlockPos pos, BlockState state) {
        return isPhased(state) || isTemplateBlock(level, pos);
    }

    public static boolean isTemplateBlock(BlockGetter level, BlockPos pos) {
        if (level instanceof ServerLevel server && server.dimension().equals(Level.OVERWORLD)) {
            var chunk = server.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            return chunk != null && templateBlocks(chunk).contains(pos);
        }
        return level instanceof LevelChunk chunk && templateBlocks(chunk).contains(pos);
    }

    public static boolean isProtected(BlockGetter level, BlockPos pos) {
        if (level instanceof ServerLevel server && server.dimension().equals(Level.OVERWORLD)) {
            var chunk = server.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            return chunk != null && protectedInChunk(chunk, pos);
        }
        return level instanceof LevelChunk chunk && !chunk.getLevel().isClientSide() && protectedInChunk(chunk, pos);
    }

    private static boolean protectedInChunk(LevelChunk chunk, BlockPos pos) {
        if (templateBlocks(chunk).contains(pos)) return true;
        var fragment = chunk.getExistingDataOrNull(AttachmentTypes.IMAGINARY_DISTRICT_FRAGMENT.get());
        if (fragment == null || fragment.isEmpty()) return false;
        var data = fragment.get();
        return data.protectedCells().contains(pos) || data.poolCells().contains(pos);
    }

    public static Set<BlockPos> templateBlocks(ChunkAccess chunk) {
        var blocks = chunk.getExistingDataOrNull(AttachmentTypes.IMAGINARY_DISTRICT_TEMPLATE_BLOCKS.get());
        return blocks == null ? Set.of() : blocks;
    }
}
