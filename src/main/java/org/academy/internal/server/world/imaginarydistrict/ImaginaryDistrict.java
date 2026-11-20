package org.academy.internal.server.world.imaginarydistrict;

import com.mojang.brigadier.arguments.LongArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.teleport.targeting.TeleportSync;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.item.ImagPhaseDowsingRodItem;
import org.jspecify.annotations.Nullable;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.WeakHashMap;

import static org.academy.AcademyCraft.academy;

@EventBusSubscriber
public final class ImaginaryDistrict {
    public static final ResourceKey<Level> DIMENSION = ResourceKey.create(Registries.DIMENSION, academy("imaginary_district"));
    private static final double SCAN_RANGE = 128;
    private static final double REVEAL_RANGE = 6;
    private static final long REVEAL_TICKS = 400;
    private static final DustParticleOptions RIFT_DUST = new DustParticleOptions(0x8DD8DD, 0.65F);
    private static final DustParticleOptions FIELD_DUST = new DustParticleOptions(0x57BEBE, 0.55F);
    private static final String RESCUE_CELL = "academy_imaginary_district_rescue";
    private static final Map<ServerPlayer, Integer> LAST_SCAN = new WeakHashMap<>();
    private static final Map<ServerPlayer, Reveal> REVEALED = new WeakHashMap<>();
    private static final Map<MisakaSisterEntity, UUID> ESCORTING = new WeakHashMap<>();

    private ImaginaryDistrict() {
    }

    public static void scan(ServerPlayer player) {
        var lastScan = LAST_SCAN.get(player);
        if (lastScan != null && player.tickCount - lastScan < 20) return;
        LAST_SCAN.put(player, player.tickCount);

        ImaginaryDistrictAnchor anchor = nearestAnchor(player);
        if (anchor == null) {
            notify(player, "no_signal");
            return;
        }
        HitResult target = player.pick(REVEAL_RANGE, 1, false);
        if (target instanceof BlockHitResult hit && hitsEntrance(anchor, hit)
                && ImaginaryDistrictAnchor.acceptsWall(player.level(), anchor.wall(), anchor.outward())) {
            REVEALED.put(player, new Reveal(anchor, player.level().getGameTime() + REVEAL_TICKS));
            outline(player, anchor);
            notify(player, "revealed");
            return;
        }
        Vec3 offset = Vec3.atCenterOf(anchor.wall()).subtract(player.position());
        String strength = offset.lengthSqr() <= 256 ? "strong" : offset.lengthSqr() <= 4096 ? "medium" : "weak";
        Direction heading = Direction.getApproximateNearest(offset.x, 0, offset.z);
        notify(player, "signal", Component.translatable("message.academy.imaginary_district." + strength),
                Component.translatable("message.academy.imaginary_district." + heading.getSerializedName()));
    }

    private static @Nullable ImaginaryDistrictAnchor nearestAnchor(ServerPlayer player) {
        ServerLevel level = player.level();
        if (!level.dimension().equals(Level.OVERWORLD)) return null;
        var current = player.chunkPosition();
        ImaginaryDistrictAnchor closest = null;
        double best = SCAN_RANGE * SCAN_RANGE;
        int radius = (int) (SCAN_RANGE / 16) + 1;
        for (int z = current.z() - radius; z <= current.z() + radius; z++) {
            for (int x = current.x() - radius; x <= current.x() + radius; x++) {
                var chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) continue;
                var anchor = chunk.getExistingDataOrNull(AttachmentTypes.IMAGINARY_DISTRICT_ANCHOR.get());
                if (anchor == null || anchor.isEmpty()) continue;
                var candidate = anchor.get();
                double distance = player.distanceToSqr(Vec3.atCenterOf(candidate.wall()));
                if (distance >= best || !ImaginaryDistrictAnchor.acceptsWall(level, candidate.wall(), candidate.outward())) {
                    continue;
                }
                closest = candidate;
                best = distance;
            }
        }
        return closest;
    }

    public static InteractionResult useEntrance(ServerPlayer player, BlockHitResult hit) {
        Reveal reveal = REVEALED.get(player);
        ServerLevel level = player.level();
        if (reveal == null || !level.dimension().equals(Level.OVERWORLD)
                || reveal.until < level.getGameTime() || !hitsEntrance(reveal.anchor, hit)) return InteractionResult.PASS;
        HitResult visible = player.pick(Math.min(REVEAL_RANGE, player.blockInteractionRange()), 1, false);
        if (!(visible instanceof BlockHitResult lookedAt) || !hitsEntrance(reveal.anchor, lookedAt)
                || !ImaginaryDistrictAnchor.acceptsWall(level, reveal.anchor.wall(), reveal.anchor.outward())) {
            return InteractionResult.FAIL;
        }
        if (enter(player, reveal.anchor)) REVEALED.remove(player);
        return InteractionResult.SUCCESS_SERVER;
    }

    private static boolean hitsEntrance(ImaginaryDistrictAnchor anchor, BlockHitResult hit) {
        if (hit.getType() != HitResult.Type.BLOCK || hit.getDirection() != anchor.outward()) return false;
        Direction side = anchor.outward().getClockWise();
        for (int x = -1; x <= 1; x++) {
            for (int y = 0; y <= 2; y++) {
                if (hit.getBlockPos().equals(anchor.wall().relative(side, x).above(y))) return true;
            }
        }
        return false;
    }

    private static boolean enter(ServerPlayer player, ImaginaryDistrictAnchor anchor) {
        var server = player.level().getServer();
        var pocket = server.getLevel(DIMENSION);
        if (pocket == null) {
            notify(player, "unavailable");
            return false;
        }
        var data = ImaginaryDistrictData.get(server);
        int index = data.index(anchor);
        var entry = data.get(index);
        var plan = entry.plan(index);
        if (plan == null) {
            notify(player, "unavailable");
            return false;
        }
        if (!entry.ready()) {
            // Save the claim first. Retrying a failed placement uses the same cell and plan.
            var storage = server.overworld().getDataStorage();
            storage.saveAndJoin();
            if (!ImaginaryDistrictPlacement.place(pocket, plan)) {
                notify(player, "unavailable");
                return false;
            }
            pocket.getChunkSource().save(true);
            data.markReady(index);
            storage.saveAndJoin();
        }

        var entrance = plan.pieces().getFirst();
        BlockPos arrival = entrance.at(0, 1, 3);
        if (!ImaginaryDistrictAnchor.safeLanding(pocket, arrival)) {
            notify(player, "unavailable");
            return false;
        }
        var inward = entrance.rotation().rotate(Direction.SOUTH);
        if (!TeleportSync.teleportInstantly(player, pocket, Vec3.atBottomCenterOf(arrival), inward.toYRot(), 0)) {
            return false;
        }
        notify(player, "arrived");
        return true;
    }

    @SubscribeEvent
    public static void returnFromDistrict(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.level().dimension().equals(DIMENSION)) return;
        var pocket = player.level();
        var data = ImaginaryDistrictData.get(pocket.getServer());
        int index = data.indexAt(event.getPos());
        if (index < 0) return;
        var entry = data.get(index);
        var plan = entry.plan(index);
        if (!entry.ready() || plan == null) return;
        var exit = plan.pieces().getFirst().at(0, 1, 0);
        if (!event.getPos().equals(exit) || !player.isWithinBlockInteractionRange(exit, 0)) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS_SERVER);

        AABB buffer = new AABB(Vec3.atCenterOf(exit),
                Vec3.atCenterOf(plan.pieces().getFirst().at(0, 3, 10))).inflate(4, 1, 4);
        var rescued = pocket.getEntitiesOfClass(MisakaSisterEntity.class, buffer,
                sister -> sister.isAlive() && sister.getPersistentData().getIntOr(RESCUE_CELL, -1) == index);
        var overworld = pocket.getServer().overworld();
        var landings = returnLandings(overworld, entry.anchor().landing(), rescued.size() + 1);
        if (landings.isEmpty()) {
            notify(player, "exit_blocked");
            return;
        }
        Vec3 destination = Vec3.atBottomCenterOf(landings.getFirst());
        if (!TeleportSync.teleportInstantly(player, overworld, destination, entry.anchor().outward().toYRot(), 0)) return;

        int evacuated = 0;
        for (int i = 0; i < rescued.size() && i + 1 < landings.size(); i++) {
            var sister = rescued.get(i);
            var arrived = TeleportSync.teleportInstantlyAndResolve(sister, overworld, Vec3.atBottomCenterOf(landings.get(i + 1)));
            if (arrived != null) {
                arrived.getPersistentData().remove(RESCUE_CELL);
                ESCORTING.remove(sister);
                evacuated++;
            }
        }
        if (evacuated < rescued.size()) notify(player, "evacuation_incomplete");
    }

    @SubscribeEvent
    public static void escort(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.level().dimension().equals(DIMENSION)
                || !(event.getTarget() instanceof MisakaSisterEntity sister)
                || !player.isShiftKeyDown() || !(event.getItemStack().getItem() instanceof ImagPhaseDowsingRodItem)
                || !sister.isAlive() || sister.isIncapacitated() || !player.isWithinEntityInteractionRange(sister, 0)
                || !player.hasLineOfSight(sister)) return;
        var data = ImaginaryDistrictData.get(player.level().getServer());
        int index = data.indexAt(player.blockPosition());
        if (index < 0 || sister.getPersistentData().getIntOr(RESCUE_CELL, -1) != index) return;
        ESCORTING.put(sister, player.getUUID());
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS_SERVER);
        notify(player, "escort");
    }

    public static void trackReleasedSister(ServerLevel level, MisakaSisterEntity sister, BlockPos pod) {
        if (!level.dimension().equals(DIMENSION)) return;
        var data = ImaginaryDistrictData.get(level.getServer());
        int index = data.indexAt(pod);
        if (index < 0) return;
        var plan = data.get(index).plan(index);
        if (plan != null && plan.pods().contains(pod)) sister.getPersistentData().putInt(RESCUE_CELL, index);
    }

    public static void promptEscort(ServerPlayer player) {
        if (player.level().dimension().equals(DIMENSION)) notify(player, "escort_hint");
    }

    private static List<BlockPos> returnLandings(ServerLevel level, BlockPos origin, int requested) {
        var cave = new LinkedHashSet<BlockPos>();
        for (BlockPos pos : BlockPos.withinManhattan(origin, 5, 4, 5)) {
            if (ImaginaryDistrictAnchor.safeLanding(level, pos)) cave.add(pos.immutable());
            if (cave.size() == requested) return List.copyOf(cave);
        }
        var spawn = level.getRespawnData().pos();
        var surfaceLandings = new LinkedHashSet<BlockPos>();
        for (BlockPos column : BlockPos.withinManhattan(spawn, 4, 0, 4)) {
            var surface = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column);
            if (ImaginaryDistrictAnchor.safeLanding(level, surface)) surfaceLandings.add(surface);
            if (surfaceLandings.size() == requested) return List.copyOf(surfaceLandings);
        }
        return List.copyOf(cave.size() >= surfaceLandings.size() ? cave : surfaceLandings);
    }

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount % 5 != 0) return;
        var level = player.level();
        Reveal reveal = REVEALED.get(player);
        if (reveal != null) {
            if (!level.dimension().equals(Level.OVERWORLD) || level.getGameTime() > reveal.until
                    || player.distanceToSqr(Vec3.atCenterOf(reveal.anchor.wall())) > 144) {
                REVEALED.remove(player);
            } else {
                outline(player, reveal.anchor);
            }
        }
        if (!level.dimension().equals(DIMENSION)) return;
        visitDistrict(player, level);
    }

    private static void outline(ServerPlayer player, ImaginaryDistrictAnchor anchor) {
        Direction outward = anchor.outward();
        Direction side = outward.getClockWise();
        Vec3 origin = Vec3.atBottomCenterOf(anchor.wall()).add(outward.getStepX() * 0.52, 0, outward.getStepZ() * 0.52);
        double phase = player.level().getGameTime() * 0.18;
        for (int step = 0; step <= 12; step++) {
            double fraction = step / 12.0;
            double width = 0.98 + 0.24 * Math.sin(fraction * Math.PI) + 0.07 * Math.sin(step * 2 + phase);
            double height = 0.12 + fraction * 2.76;
            particle(player, RIFT_DUST, origin.add(-side.getStepX() * width, height, -side.getStepZ() * width));
            particle(player, RIFT_DUST, origin.add(side.getStepX() * width, height, side.getStepZ() * width));
            if (step % 2 == 0) {
                double offset = fraction * 2 - 1;
                particle(player, RIFT_DUST, origin.add(side.getStepX() * offset, 0.12, side.getStepZ() * offset));
                particle(player, RIFT_DUST, origin.add(side.getStepX() * offset, 2.88, side.getStepZ() * offset));
            }
        }
    }

    private static void visitDistrict(ServerPlayer player, ServerLevel level) {
        var data = ImaginaryDistrictData.get(level.getServer());
        int index = data.indexAt(player.blockPosition());
        if (index < 0) return;
        var plan = data.get(index).plan(index);
        if (plan == null) return;
        var exit = plan.pieces().getFirst().at(0, 1, 0);
        if (player.distanceToSqr(Vec3.atCenterOf(exit)) <= 100
                && level.getBlockState(exit).isAir()) {
            level.setBlockAndUpdate(exit, net.minecraft.world.level.block.Blocks.LODESTONE.defaultBlockState());
        }
        if (level.getGameTime() % 4 == 0 && !ESCORTING.isEmpty()) {
            for (var sister : level.getEntitiesOfClass(MisakaSisterEntity.class, player.getBoundingBox().inflate(16),
                    candidate -> player.getUUID().equals(ESCORTING.get(candidate)) && candidate.isAlive()
                            && !candidate.isIncapacitated() && candidate.getPersistentData().getIntOr(RESCUE_CELL, -1) == index)) {
                if (sister.distanceToSqr(player) > 6.25) sister.getNavigation().moveTo(player, 0.85);
                else sister.getNavigation().stop();
            }
        }
        for (var piece : plan.pieces()) {
            if (piece.module() != ImaginaryDistrictLayout.Module.FIELD) continue;
            Vec3 center = Vec3.atBottomCenterOf(piece.at(0, 1, 9));
            if (player.distanceToSqr(center) > 400) return;
            double radius = 1 + level.getGameTime() % 100 * 0.065;
            for (int i = 0; i < 20; i++) {
                double angle = i * Math.TAU / 20;
                particle(player, FIELD_DUST, center.add(radius * Math.cos(angle), 0.3, radius * Math.sin(angle)));
            }
        }
    }

    private static void particle(ServerPlayer player, DustParticleOptions effect, Vec3 pos) {
        player.level().sendParticles(player, effect, false, false,
                pos.x, pos.y, pos.z, 1, 0, 0, 0, 0);
    }

    @SubscribeEvent
    public static void registerCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("academy_imaginary_district")
                .requires(source -> AbilitySystemServer.isDevMode() && Commands.hasPermission(Commands.LEVEL_GAMEMASTERS).test(source))
                .then(Commands.literal("anchor").then(Commands.argument("seed", LongArgumentType.longArg()).executes(context -> {
                    var player = context.getSource().getPlayerOrException();
                    if (!player.level().dimension().equals(Level.OVERWORLD)
                            || !(player.pick(6, 1, false) instanceof BlockHitResult hit)
                            || hit.getType() != HitResult.Type.BLOCK) return 0;
                    BlockPos wall = hit.getBlockPos().below();
                    if (!ImaginaryDistrictAnchor.acceptsWall(player.level(), wall, hit.getDirection())) {
                        notify(player, "invalid_wall");
                        return 0;
                    }
                    var chunk = player.level().getChunkAt(wall);
                    if (chunk.hasData(AttachmentTypes.IMAGINARY_DISTRICT_ANCHOR)) return 0;
                    var anchor = new ImaginaryDistrictAnchor(wall, hit.getDirection(), LongArgumentType.getLong(context, "seed"));
                    chunk.setData(AttachmentTypes.IMAGINARY_DISTRICT_ANCHOR, Optional.of(anchor));
                    ImaginaryDistrictAnchorIndex.get(player.level()).remember(anchor);
                    notify(player, "placed");
                    return 1;
                }))));
    }

    private static void notify(ServerPlayer player, String key, Object... args) {
        player.sendOverlayMessage(Component.translatable("message.academy.imaginary_district." + key, args));
    }

    private record Reveal(ImaginaryDistrictAnchor anchor, long until) {
    }
}
