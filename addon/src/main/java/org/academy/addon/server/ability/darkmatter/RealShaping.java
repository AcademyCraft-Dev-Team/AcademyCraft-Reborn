package org.academy.addon.server.ability.darkmatter;

import com.google.gson.annotations.SerializedName;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;
import org.academy.addon.common.darkmatter.DarkmatterBlockProfile;
import org.academy.addon.common.world.level.block.entity.RealShapingOrigins;
import org.academy.api.server.vanilla.MinecraftServerContext;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;
import static org.academy.AcademyServices.ABILITIES;
import static org.academy.AcademyServices.COMBAT;
import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;

public final class RealShaping {

    private static final Set<String> UNOBTAINABLE = Set.of("air", "barrier", "bedrock", "budding_amethyst",
            "chain_command_block", "chorus_plant", "command_block", "dirt_path", "end_portal_frame", "farmland",
            "frogspawn", "jigsaw", "light", "petrified_oak_slab", "player_head", "reinforced_deepslate",
            "repeating_command_block", "spawner", "structure_block", "structure_void", "suspicious_gravel",
            "suspicious_sand", "test_block", "test_instance_block", "trial_spawner", "vault");

    @SuppressWarnings("unused")
    private RealShaping() {
    }

    public static boolean allowed(ServerPlayer player, DarkmatterBlockProfile profile) {
        if (!profile.behavior().realShaping() || !DarkmatterBlocks.validProfile(profile)) return false;
        var id = profile.behavior().template().orElseThrow();
        var block = BuiltInRegistries.BLOCK.getOptional(id).orElse(null);
        if (block == null || !(block.asItem() instanceof BlockItem item) || item.getBlock() != block
                || !block.isEnabled(player.serverLevel().enabledFeatures())) return false;
        var config = ABILITIES.settings((MinecraftServerContext) player.serverLevel().getServer())
                .extension("darkmatter", Settings.class, Settings::new).realShaping;
        return id.getNamespace().equals("minecraft")
                ? config.allowVanillaSurvivalBlocks && !UNOBTAINABLE.contains(id.getPath()) && !id.getPath().startsWith("infested_")
                : config.modBlockAllowlist.contains(id.toString());
    }

    public static boolean placeAt(ServerPlayer player, BlockPos pos, Direction face, DarkmatterBlockProfile profile, BooleanSupplier settle) {
        return placeAt(player.serverLevel(), player, pos, face, profile, settle);
    }

    public static boolean placeAt(ServerLevel level, ServerPlayer player, BlockPos pos,
                                  Direction face, DarkmatterBlockProfile profile, BooleanSupplier settle) {
        if (!hasChunkAt(level, pos) || !level.getBlockState(pos).isAir()) return false;
        return place(level, player, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(pos)
                .relative(face.getOpposite(), .5), face, pos, false), profile, settle);
    }

    public static boolean place(ServerPlayer player, InteractionHand hand, BlockHitResult hit,
                                DarkmatterBlockProfile profile, BooleanSupplier settle) {
        return place(player.serverLevel(), player, hand, hit, profile, settle);
    }

    private static boolean place(ServerLevel level, ServerPlayer player, InteractionHand hand,
                                 BlockHitResult hit, DarkmatterBlockProfile profile, BooleanSupplier settle) {
        boolean canPlace = allowed(player, profile) && player.mayBuild() && !player.isSpectator() && player.isAlive()
                && !COMBAT.deniesBlockDestruction(level);
        if (!canPlace) return false;
        var block = BuiltInRegistries.BLOCK.getOptional(profile.behavior().template().orElseThrow()).orElseThrow();
        var prototype = new ItemStack(block);
        var context = new UseOnContext(level, player, hand, prototype, hit);
        var pos = new BlockPlaceContext(context).getClickedPos();
        if (isPlacementBlocked(level, player, pos)) return false;
        boolean outer = level.captureBlockSnapshots;
        int first = level.capturedBlockSnapshots.size();
        level.captureBlockSnapshots = true;
        boolean success = false;
        try {
            if (!prototype.getItem().useOn(context).consumesAction() || level.getBlockState(pos).getBlock().asItem() != block.asItem())
                return false;
            var snapshots = List.copyOf(level.capturedBlockSnapshots.subList(first, level.capturedBlockSnapshots.size()));
            var parts = new LinkedHashSet<BlockPos>();
            for (var snapshot : snapshots) {
                if (isPlacementBlocked(level, player, snapshot.getPos())) return false;
                var before = snapshot.getState();
                var after = snapshot.getCurrentState();
                if (before.getBlock() != after.getBlock() && !after.isAir() && before.canBeReplaced())
                    parts.add(snapshot.getPos());
            }
            if (!parts.contains(pos)) return false;
            if (!outer) {
                level.captureBlockSnapshots = false;
                if (snapshots.size() == 1 ? EventHooks.onBlockPlace(player, snapshots.getFirst(), hit.getDirection())
                        : EventHooks.onMultiBlockPlace(player, snapshots, hit.getDirection())) return false;
            }
            if (!settle.getAsBoolean()) return false;
            RealShapingOrigins.record(level, parts, profile, player.getUUID());
            success = true;
            if (!outer) for (var snapshot : snapshots) {
                var current = snapshot.getCurrentState();
                current.onPlace(level, snapshot.getPos(), snapshot.getState(), false);
                level.markAndNotifyBlock(snapshot.getPos(), level.getChunkAt(snapshot.getPos()), snapshot.getState(),
                        current, snapshot.getFlags(), 512);
            }
            return true;
        } finally {
            level.captureBlockSnapshots = outer;
            if (!success || !outer) {
                var captured = level.capturedBlockSnapshots.subList(first, level.capturedBlockSnapshots.size());
                var snapshots = List.copyOf(captured);
                captured.clear();
                if (!success) {
                    level.captureBlockSnapshots = false;
                    level.restoringBlockSnapshots = true;
                    try {
                        for (BlockSnapshot snapshot : snapshots.reversed())
                            snapshot.restore(snapshot.getFlags() | Block.UPDATE_CLIENTS);
                    } finally {
                        level.restoringBlockSnapshots = false;
                        level.captureBlockSnapshots = outer;
                    }
                }
            }
        }
    }

    private static boolean isPlacementBlocked(ServerLevel level, ServerPlayer player, BlockPos pos) {
        return !hasChunkAt(level, pos) || level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos)
                || !player.mayInteract(level, pos) || !level.mayInteract(player, pos);
    }

    public static final class Settings {
        public final RealShapingSettings realShaping = new RealShapingSettings();
    }

    public static final class RealShapingSettings {
        public final Set<String> modBlockAllowlist = new TreeSet<>();
        @SerializedName("allowVanillaSurvivalBlocks")
        public boolean allowVanillaSurvivalBlocks = true;
    }
}
