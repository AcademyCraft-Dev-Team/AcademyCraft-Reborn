package org.academy.internal.server.world.imaginarydistrict;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.world.level.levelgen.feature.ImaginaryDistrictSpacing;
import org.academy.internal.server.config.GenericConfig;
import org.jspecify.annotations.Nullable;

import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;

import static org.academy.AcademyCraft.academy;

@EventBusSubscriber
public final class ImaginaryDistrictLocate {
    private static final String ID = academy("imaginary_district").toString();
    private static final int REGION_RADIUS = 4;
    private static final int MAX_CHUNK_LOADS = 12;
    private static final DynamicCommandExceptionType NOT_FOUND = new DynamicCommandExceptionType(
            id -> Component.translatableEscape("commands.locate.structure.not_found", id)
    );

    private ImaginaryDistrictLocate() {
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("locate")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("structure").then(Commands.literal(ID).executes(context -> locate(context.getSource())))));
    }

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        var chunk = event.getChunk();
        var anchor = anchorIn(chunk);
        if (anchor == null || !(event.getLevel() instanceof ServerLevel level) || !level.dimension().equals(Level.OVERWORLD)) {
            return;
        }
        level.getServer().execute(() -> ImaginaryDistrictAnchorIndex.get(level).remember(anchor));
    }

    private static int locate(CommandSourceStack source) throws CommandSyntaxException {
        BlockPos origin = BlockPos.containing(source.getPosition());
        BlockPos target = find(source.getLevel(), origin);
        if (target == null) throw NOT_FOUND.create(ID);
        int distance = Mth.floor(Math.sqrt(origin.distSqr(target)));
        String teleport = "/tp @s " + target.getX() + " " + target.getY() + " " + target.getZ();
        Component coordinates = ComponentUtils.wrapInSquareBrackets(
                Component.translatable("chat.coordinates", target.getX(), target.getY(), target.getZ())
        ).withStyle(style -> style.withColor(ChatFormatting.GREEN).withClickEvent(new ClickEvent.SuggestCommand(teleport))
                .withHoverEvent(new HoverEvent.ShowText(Component.translatable("chat.coordinates.tooltip"))));
        source.sendSuccess(() -> Component.translatable("commands.locate.structure.success", ID, coordinates, distance), false);
        return distance;
    }

    static @Nullable BlockPos find(ServerLevel level, BlockPos origin) {
        if (!level.dimension().equals(Level.OVERWORLD)) return null;

        var index = ImaginaryDistrictAnchorIndex.get(level);
        var ruins = ImaginaryDistrictData.get(level.getServer());
        var candidates = new HashSet<ChunkPos>();
        Stream.concat(index.walls(), ruins.knownWalls()).map(ImaginaryDistrictLocate::chunkAt).forEach(candidates::add);
        if (!level.isFlat()) addNaturalCandidates(level, origin, candidates);
        var ordered = candidates.stream().filter(level.getWorldBorder()::isWithinBounds)
                .sorted(Comparator.<ChunkPos>comparingLong(chunk -> minimumHorizontalDistance(origin, chunk))
                        .thenComparingInt(ChunkPos::x).thenComparingInt(ChunkPos::z)).toList();

        BlockPos nearest = null;
        double best = Double.POSITIVE_INFINITY;
        int loads = 0;
        for (ChunkPos candidate : ordered) {
            if (minimumHorizontalDistance(origin, candidate) > best) break;
            var chunk = level.getChunkSource().getChunkNow(candidate.x(), candidate.z());
            if (chunk == null) {
                if (loads >= MAX_CHUNK_LOADS) continue;
                chunk = level.getChunk(candidate.x(), candidate.z());
                loads++;
            }
            var anchor = anchorIn(chunk);
            if (anchor == null || !ImaginaryDistrictAnchor.acceptsWall(level, anchor.wall(), anchor.outward())) continue;
            var target = anchor.landing();
            if (!level.getWorldBorder().isWithinBounds(target)) continue;
            index.remember(anchor);
            double distance = origin.distSqr(target);
            if (distance < best) {
                best = distance;
                nearest = target;
            }
        }
        return nearest;
    }

    private static void addNaturalCandidates(ServerLevel level, BlockPos origin, Set<ChunkPos> candidates) {
        var config = level.getServer().getAcademyCraftServerConfig().<GenericConfig>getConfig(GenericConfig.KEY).worldgen;
        int size = ImaginaryDistrictSpacing.regionSize(config.imaginaryDistrictRegionChunks);
        var originChunk = chunkAt(origin);
        int centerX = Math.floorDiv(originChunk.x(), size);
        int centerZ = Math.floorDiv(originChunk.z(), size);
        for (int x = centerX - REGION_RADIUS; x <= centerX + REGION_RADIUS; x++) {
            for (int z = centerZ - REGION_RADIUS; z <= centerZ + REGION_RADIUS; z++) {
                ChunkPos candidate = ImaginaryDistrictSpacing.candidateChunk(level.getSeed(), x, z, size, config.imaginaryDistrictCandidateChance);
                if (candidate != null) candidates.add(candidate);
            }
        }
    }

    private static @Nullable ImaginaryDistrictAnchor anchorIn(ChunkAccess chunk) {
        var found = chunk.getExistingDataOrNull(AttachmentTypes.IMAGINARY_DISTRICT_ANCHOR.get());
        return found == null ? null : found.orElse(null);
    }

    private static ChunkPos chunkAt(BlockPos pos) {
        return new ChunkPos(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
    }

    private static long minimumHorizontalDistance(BlockPos origin, ChunkPos chunk) {
        // A legacy debug anchor on the edge of a chunk can have its landing one block outside it.
        long dx = Math.max(0L, Math.max((long) chunk.getMinBlockX() - origin.getX(), (long) origin.getX() - chunk.getMaxBlockX()) - 1);
        long dz = Math.max(0L, Math.max((long) chunk.getMinBlockZ() - origin.getZ(), (long) origin.getZ() - chunk.getMaxBlockZ()) - 1);
        return dx * dx + dz * dz;
    }
}
