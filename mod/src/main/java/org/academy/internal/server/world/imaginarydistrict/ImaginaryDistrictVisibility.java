package org.academy.internal.server.world.imaginarydistrict;

import org.academy.internal.common.world.ChunkSections;
import it.unimi.dsi.fastutil.shorts.ShortOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.academy.internal.common.world.level.block.ImaginaryDistrictPhase;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

public final class ImaginaryDistrictVisibility {
    private static final ThreadLocal<@Nullable ChunkView> CHUNK_VIEW = new ThreadLocal<>();

    private ImaginaryDistrictVisibility() {
    }

    public static void sendChunk(ServerPlayer player, LevelChunk chunk, Runnable send) {
        var phased = ImaginaryDistrictPhase.templateBlocks(chunk);
        if (phased.isEmpty() || ImaginaryDistrictPhase.canPerceive(player)) {
            send.run();
            return;
        }
        var previous = CHUNK_VIEW.get();
        var sections = chunk.getSections().clone();
        for (var pos : phased) {
            int index = chunk.getSectionIndex(pos.getY());
            if (sections[index] == chunk.getSection(index)) sections[index] = ChunkSections.copy(sections[index]);
            sections[index].setBlockState(SectionPos.sectionRelative(pos.getX()), SectionPos.sectionRelative(pos.getY()),
                    SectionPos.sectionRelative(pos.getZ()), Blocks.AIR.defaultBlockState());
        }
        CHUNK_VIEW.set(new ChunkView(chunk, sections));
        try {
            send.run();
        } finally {
            if (previous == null) CHUNK_VIEW.remove();
            else CHUNK_VIEW.set(previous);
        }
    }

    public static LevelChunkSection[] sections(LevelChunk chunk, LevelChunkSection[] original) {
        var view = CHUNK_VIEW.get();
        return view != null && view.chunk == chunk ? view.sections : original;
    }

    public static Map<BlockPos, BlockEntity> blockEntities(LevelChunk chunk, Map<BlockPos, BlockEntity> original) {
        var view = CHUNK_VIEW.get();
        if (view == null || view.chunk != chunk || original.isEmpty()) return original;
        var visible = new HashMap<>(original);
        visible.keySet().removeAll(ImaginaryDistrictPhase.templateBlocks(chunk));
        return visible;
    }

    public static @Nullable Packet<?> filter(ServerPlayer player, Packet<?> packet) {
        if (!(packet instanceof ClientboundBlockUpdatePacket
                || packet instanceof ClientboundSectionBlocksUpdatePacket
                || packet instanceof ClientboundBlockEntityDataPacket)
                || ImaginaryDistrictPhase.canPerceive(player)) return packet;

        var level = player.serverLevel();
        if (packet instanceof ClientboundBlockUpdatePacket update) {
            return ImaginaryDistrictPhase.isTemplateBlock(level, update.getPos())
                    ? new ClientboundBlockUpdatePacket(update.getPos(), Blocks.AIR.defaultBlockState()) : packet;
        }
        if (packet instanceof ClientboundBlockEntityDataPacket update) {
            return ImaginaryDistrictPhase.isTemplateBlock(level, update.getPos()) ? null : packet;
        }
        var update = (ClientboundSectionBlocksUpdatePacket) packet;
        var mask = new SectionMask();
        update.runUpdates((pos, state) -> {
            if (mask.section == null) {
                mask.section = SectionPos.of(pos);
                mask.chunk = level.getChunkSource().getChunkNow(mask.section.x(), mask.section.z());
            }
            if (mask.chunk != null && ImaginaryDistrictPhase.templateBlocks(mask.chunk).contains(pos)) {
                mask.hidden.add(SectionPos.sectionRelativePos(pos));
            }
        });
        if (mask.hidden.isEmpty() || mask.section == null || mask.chunk == null) return packet;

        var section = ChunkSections.copy(mask.chunk.getSection(mask.chunk.getSectionIndexFromSectionY(mask.section.y())));
        var changes = new ShortOpenHashSet();
        update.runUpdates((pos, state) -> {
            short relative = SectionPos.sectionRelativePos(pos);
            changes.add(relative);
            section.setBlockState(SectionPos.sectionRelativeX(relative), SectionPos.sectionRelativeY(relative),
                    SectionPos.sectionRelativeZ(relative), mask.hidden.contains(relative) ? Blocks.AIR.defaultBlockState() : state);
        });
        return new ClientboundSectionBlocksUpdatePacket(mask.section, changes, section);
    }

    static void reveal(ServerPlayer player) {
        player.getChunkTrackingView().forEach(pos -> {
            if (player.connection.chunkSender.isPending(pos.toLong())) return;
            var chunk = player.serverLevel().getChunkSource().getChunkNow(pos.x, pos.z);
            if (chunk == null) return;
            var phased = ImaginaryDistrictPhase.templateBlocks(chunk);
            if (phased.isEmpty()) return;

            var changes = new HashMap<SectionPos, ShortOpenHashSet>();
            for (var block : phased) {
                changes.computeIfAbsent(SectionPos.of(block), ignored -> new ShortOpenHashSet())
                        .add(SectionPos.sectionRelativePos(block));
            }
            changes.forEach((section, blocks) -> player.connection.send(new ClientboundSectionBlocksUpdatePacket(
                    section, blocks, chunk.getSection(chunk.getSectionIndexFromSectionY(section.y())))));
            for (var block : phased) {
                var blockEntity = chunk.getBlockEntity(block);
                if (blockEntity != null) player.connection.send(ClientboundBlockEntityDataPacket.create(blockEntity));
            }
        });
    }

    private record ChunkView(LevelChunk chunk, LevelChunkSection[] sections) {
    }

    private static final class SectionMask {
        private @Nullable SectionPos section;
        private @Nullable LevelChunk chunk;
        private final ShortOpenHashSet hidden = new ShortOpenHashSet();
    }
}
