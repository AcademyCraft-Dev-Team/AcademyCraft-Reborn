package org.academy.internal.server.world.imaginarydistrict;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.level.PistonEvent;
import net.neoforged.neoforge.event.level.BlockEvent.BreakEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.util.ServerPlayerUtil;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.world.level.block.ImaginaryDistrictPhase;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;

@EventBusSubscriber
public final class ImaginaryDistrictPerception {
    private static final TagKey<Fluid> REVEALS_FRAGMENT =
            TagKey.create(Registries.FLUID, AcademyCraft.academy("reveals_imaginary_district"));
    private static final Set<ServerPlayer> PENDING = Collections.newSetFromMap(new WeakHashMap<>());

    private ImaginaryDistrictPerception() {
    }

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !ServerPlayerUtil.isOnline(player)
                || player.isSpectator()
                || ImaginaryDistrictPhase.canPerceive(player)) return;
        AABB bounds = player.getBoundingBox().deflate(1.0E-6);
        if (!PENDING.contains(player) && !touchesPool(player, bounds)) return;
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ),
                BlockPos.containing(bounds.maxX, bounds.maxY, bounds.maxZ))) {
            if (ImaginaryDistrictPhase.isPhased(player.serverLevel(), pos, player.level().getBlockState(pos))) {
                PENDING.add(player);
                return;
            }
        }
        PENDING.remove(player);
        player.setData(AttachmentTypes.IMAGINARY_DISTRICT_PERCEPTION.get(), true);
        ImaginaryDistrictVisibility.reveal(player);
        player.displayClientMessage(Component.translatable("message.academy.imaginary_district.perception"), true);
    }

    private static boolean touchesPool(ServerPlayer player, AABB bounds) {
        var level = player.serverLevel();
        if (!level.dimension().equals(Level.OVERWORLD)) return false;
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ),
                BlockPos.containing(bounds.maxX, Math.min(bounds.minY + 0.75, bounds.maxY), bounds.maxZ))) {
            var fragment = ImaginaryDistrictFragments.at(level, pos);
            if (fragment == null || !fragment.poolCells().contains(pos)) continue;
            var fluid = level.getFluidState(pos);
            if (fluid.is(REVEALS_FRAGMENT) && bounds.minY < pos.getY() + fluid.getHeight(level, pos)) return true;
        }
        return false;
    }

    @SubscribeEvent
    public static void leftClick(PlayerInteractEvent.LeftClickBlock event) {
        var level = event.getLevel();
        var pos = event.getPos();
        if (ImaginaryDistrictPhase.isProtected(level, pos)
                || (ImaginaryDistrictPhase.isPhased(level, pos, level.getBlockState(pos))
                && !ImaginaryDistrictPhase.canPerceive(event.getEntity()))) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void rightClick(PlayerInteractEvent.RightClickBlock event) {
        if (ImaginaryDistrictPhase.isPhased(event.getLevel(), event.getPos(), event.getLevel().getBlockState(event.getPos()))
                && !ImaginaryDistrictPhase.canPerceive(event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void breakBlock(BreakEvent event) {
        if (ImaginaryDistrictPhase.blocksChange(event.getLevel(), event.getPos())
                || (ImaginaryDistrictPhase.isPhased(event.getLevel(), event.getPos(), event.getState())
                && !ImaginaryDistrictPhase.canPerceive(event.getPlayer()))) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void explosion(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()) return;
        var blocks = event.getAffectedBlocks();
        if (blocks.isEmpty()) return;
        var excluded = new HashSet<BlockPos>();
        for (var pos : blocks) {
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk != null && ImaginaryDistrictPhase.blocksExplosion(chunk, pos, chunk.getBlockState(pos))) {
                excluded.add(pos.immutable());
            }
        }
        if (excluded.isEmpty()) return;
        if (event.getExplosion().getBlockInteraction() != Explosion.BlockInteraction.KEEP) {
            ImaginaryDistrictPhase.protectExplosionSnapshot(level, excluded);
        }
        try {
            blocks.removeIf(excluded::contains);
        } catch (UnsupportedOperationException ignored) { }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void startTick(ServerTickEvent.Pre ignored) {
        ImaginaryDistrictPhase.clearExplosionSnapshots();
    }

    @SubscribeEvent
    public static void piston(PistonEvent.Pre event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (ImaginaryDistrictPhase.blocksChange(level, event.getFaceOffsetPos())) {
            event.setCanceled(true);
            return;
        }
        var movement = event.getStructureHelper();
        if (movement == null || !movement.resolve()) return;
        var direction = movement.getPushDirection();
        if (movement.getToDestroy().stream().anyMatch(pos -> ImaginaryDistrictPhase.blocksChange(level, pos))
                || movement.getToPush().stream().anyMatch(pos -> ImaginaryDistrictPhase.blocksChange(level, pos)
                || ImaginaryDistrictPhase.blocksChange(level, pos.relative(direction)))) event.setCanceled(true);
    }
}
