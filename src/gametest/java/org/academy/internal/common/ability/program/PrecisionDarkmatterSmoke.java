package org.academy.internal.common.ability.program;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.darkmatter.DarkmatterLiquid;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.data.AbilityData;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.darkmatter.program.ServerDarkmatterProgramRuntime;
import org.academy.internal.common.ability.darkmatter.skills.lv1.DarkmatterShaping;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.world.level.block.DarkmatterConfigurableBlock;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;

import static org.academy.api.common.ability.program.ProgramValueTypes.*;

public final class PrecisionDarkmatterSmoke {
    private PrecisionDarkmatterSmoke() {}

    public static BooleanSupplier start(ServerPlayer player) throws Exception {
        var level = player.level();
        var system = AbilitySystemServer.getSystem(player);
        var owner = player.getUUID();
        system.setPlayerAbilityCategory(owner, AbilityCategories.DARKMATTER.get());
        system.setPlayerLevel(owner, 5);
        system.setPlayerStatus(owner, AbilityData.Status.NORMAL);
        system.setPlayerBaseMaxCP(owner, 10_000);
        system.setPlayerAvailableCP(owner, 9_000);
        var generation = Skills.DARKMATTER_GENERATION.get();
        system.addPlayerSkill(player, generation.getKeyString());
        if (!generation.isEnabled(player)) system.toggleSkill(owner, generation.getKeyString());
        var shaping = Skills.DARKMATTER_SHAPING.get();
        system.addPlayerSkill(player, shaping.getKeyString());
        if (!shaping.isEnabled(player)) system.toggleSkill(owner, shaping.getKeyString());
        var resources = system.getDarkmatterResourceManager();
        check(resources.debugSetPools(player, 35, 0, 0, 0), "Unable to initialize darkmatter resources");
        var runtime = new ServerDarkmatterProgramRuntime(player);
        var liquidCheck = startLiquids(player, runtime);
        check(resources.debugSetPools(player, 35, 0, 0, 0), "Unable to reset darkmatter resources");
        var pos = player.blockPosition().offset(4, 3, 0);
        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        var coordinates = new ProgramFactor.Vector(new ProgramVector(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5));
        var target = new ProgramValue<>(FACTOR, coordinates);
        var config = new JsonObject();
        config.addProperty("hardness", 8);
        config.addProperty("explosion_resistance", 75);
        try {
            run(runtime, "action/darkmatter_construct", config, new ProgramInputView(Map.of(
                    "position", List.of(target), "template", List.of(new ProgramValue<>(TEXT, "minecraft:water")))));
            throw new IllegalStateException("Liquid template was accepted");
        } catch (ProgramActionFailure rejected) {
            check(rejected.diagnostic() == ProgramVmDiagnostic.DARKMATTER_TEMPLATE_INVALID && level.getBlockState(pos).isAir(),
                    "Rejected liquid template changed the world");
        }
        run(runtime, "action/darkmatter_construct", config, new ProgramInputView(Map.of(
                "position", List.of(target), "template", List.of(new ProgramValue<>(TEXT, "minecraft:oak_fence")),
                "effect", List.of(new ProgramValue<>(TEXT, "fractal")),
                "hardness", List.of(new ProgramValue<>(FLOAT, 17.0)))));
        var profile = DarkmatterConfigurableBlock.profile(level, pos);
        var state = level.getBlockState(pos);
        check(state.getBlock() instanceof DarkmatterConfigurableBlock && profile.hardness() == 17
                        && state.getExplosionResistance(level, pos, null) == 75,
                "Construct node did not apply its wired hardness and configured blast resistance");
        var frequency = new ProgramValue<>(FLOAT, 23.0);
        run(runtime, "action/darkmatter_tune", new ProgramInputView(Map.of("frequency", List.of(frequency))));
        run(runtime, "action/darkmatter_tune", new ProgramInputView(Map.of(
                "target", List.of(target), "frequency", List.of(frequency))));
        var aim = Vec3.atCenterOf(pos).subtract(player.getEyePosition());
        player.connection.teleport(player.getX(), player.getY(), player.getZ(),
                (float) Math.toDegrees(Math.atan2(-aim.x, aim.z)),
                (float) -Math.toDegrees(Math.atan2(aim.y, aim.horizontalDistance())));
        player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 600, 0, false, false));
        return () -> {
            if (!liquidCheck.getAsBoolean()) return false;
            var output = run(runtime, "query/darkmatter_entanglement", new ProgramInputView(Map.of())).outputs();
            var cp = ((Number) output.get("cp").value()).doubleValue();
            var mp = ((Number) output.get("mp").value()).doubleValue();
            if (cp <= 0 || mp <= 0) return false;
            run(runtime, "action/darkmatter_settle", new ProgramInputView(Map.of("cp", List.of(new ProgramValue<>(FLOAT, cp)))));
            var afterSettle = run(runtime, "query/darkmatter_entanglement", new ProgramInputView(Map.of())).outputs();
            check(((Number) afterSettle.get("cp").value()).doubleValue() == 0, "Network settlement did not debit the selected frequency");
            var before = resources.getView(player).totalMatter();
            run(runtime, "action/darkmatter_collect", new ProgramInputView(Map.of("target", List.of(target))));
            check(resources.getView(player).totalMatter() > before, "Collect node did not credit the owner");
            return true;
        };
    }

    private static BooleanSupplier startLiquids(ServerPlayer player, ServerDarkmatterProgramRuntime runtime) {
        var level = player.level();
        var resources = AbilitySystemServer.getSystem(player).getDarkmatterResourceManager();
        var water = player.blockPosition().offset(-4, 4, 0);
        var lava = water.offset(-3, 0, 0);
        var drained = water.offset(0, 0, 3);
        for (var source : List.of(water, lava, drained)) {
            for (var cell : List.of(source, source.below())) {
                level.setBlockAndUpdate(cell, Blocks.AIR.defaultBlockState());
                for (var neighbor : List.of(cell.north(), cell.south(), cell.east(), cell.west())) {
                    level.setBlockAndUpdate(neighbor, Blocks.STONE.defaultBlockState());
                }
            }
            level.setBlockAndUpdate(source.below(2), Blocks.STONE.defaultBlockState());
        }
        var initial = resources.getView(player).totalMatter();
        constructLiquid(runtime, water, DarkmatterLiquid.WATER);
        constructLiquid(runtime, lava, DarkmatterLiquid.LAVA);
        var after = resources.getView(player).totalMatter();
        check(after < initial, "Constructing native fluids did not charge matter");
        check(level.getFluidState(water).isSourceOfType(DarkmatterLiquid.WATER.fluid())
                        && level.getFluidState(lava).isSourceOfType(DarkmatterLiquid.LAVA.fluid()),
                "Construction did not create native sources");
        expectLiquidFailure(runtime, water, ProgramVmDiagnostic.DARKMATTER_LIQUID_OCCUPIED);
        check(resources.getView(player).totalMatter() == after, "Occupied cell charged matter");
        check(resources.debugSetPools(player, 0, 0, 0, 0), "Unable to drain darkmatter resources");
        expectLiquidFailure(runtime, drained, ProgramVmDiagnostic.DARKMATTER_LIQUID_INSUFFICIENT_MP);
        check(level.getBlockState(drained).isAir(), "Unaffordable construction left a liquid behind");

        check(resources.debugSetPools(player, 35, 0, 0, 0), "Unable to fund bucket shaping");
        var inventory = player.getInventory();
        var originalBuckets = inventory.countItem(Items.BUCKET);
        var originalWater = inventory.countItem(Items.WATER_BUCKET);
        inventory.placeItemBackInInventory(new ItemStack(Items.BUCKET));
        check(DarkmatterShaping.Server.fillBucket(player, DarkmatterLiquid.WATER) == DarkmatterShaping.Result.SHAPED
                        && inventory.countItem(Items.BUCKET) == originalBuckets
                        && inventory.countItem(Items.WATER_BUCKET) == originalWater + 1
                        && resources.getView(player).totalMatter() < 35,
                "Shaping did not exchange an empty bucket and matter for a water bucket");

        return new BooleanSupplier() {
            private boolean checked;

            @Override
            public boolean getAsBoolean() {
                if (checked) return true;
                if (level.getFluidState(water.below()).isEmpty() || level.getFluidState(lava.below()).isEmpty()) return false;
                for (var source : List.of(water, lava)) {
                    var state = level.getBlockState(source);
                    check(state.getBlock() instanceof BucketPickup pickup
                                    && !pickup.pickupBlock(player, level, source, state).isEmpty(),
                            "Native source could not be picked up at " + source);
                }
                checked = true;
                return true;
            }
        };
    }

    private static void expectLiquidFailure(ServerDarkmatterProgramRuntime runtime, BlockPos position,
                                            ProgramVmDiagnostic diagnostic) {
        try {
            constructLiquid(runtime, position, DarkmatterLiquid.WATER);
            throw new IllegalStateException("Liquid construction unexpectedly succeeded");
        } catch (ProgramActionTransaction.SettlementException failure) {
            check(failure.getCause() instanceof ProgramActionFailure actionFailure
                    && actionFailure.diagnostic() == diagnostic, "Unexpected liquid construction failure: " + failure.getCause());
        }
    }

    private static void constructLiquid(ServerDarkmatterProgramRuntime runtime, BlockPos position, DarkmatterLiquid liquid) {
        var configuration = new JsonObject();
        configuration.addProperty("mode", "liquid");
        configuration.addProperty("liquid", liquid.getSerializedName());
        var factor = new ProgramFactor.Vector(new ProgramVector(position.getX() + .5, position.getY() + .5, position.getZ() + .5));
        run(runtime, "action/darkmatter_construct", configuration,
                new ProgramInputView(Map.of("position", List.of(new ProgramValue<>(FACTOR, factor)))));
    }

    private static ProgramNodeStep run(ServerDarkmatterProgramRuntime runtime, String path, ProgramInputView inputs) {
        return run(runtime, path, ProgramFactorAbilityNodes.defaultConfiguration(AcademyCraft.academy("program/core/" + path)), inputs);
    }

    @SuppressWarnings("unchecked")
    private static ProgramNodeStep run(ServerDarkmatterProgramRuntime runtime, String path, JsonObject configuration,
                                       ProgramInputView inputs) {
        var transaction = ProgramActionTransaction.sequential();
        var id = AcademyCraft.academy("program/core/" + path);
        var context = new ProgramVmContext(0, new HashMap<>(), new HashMap<>(), new ProgramExecutionFrame(transaction, runtime));
        context.enterNode(1, id);
        var catalog = AbilityProgramDefinitions.require(AcademyCraft.academy("darkmatter")).editorCatalog();
        var type = Objects.requireNonNull(catalog.entry(id)).type();
        var config = type.configurationCodec().parse(JsonOps.INSTANCE, configuration).getOrThrow();
        var executor = (ProgramNodeExecutor<Object>)
                Objects.requireNonNull(CommonProgramExecutors.INSTANCE.find(id));
        var step = executor.execute(context, config, inputs);
        check(transaction.commit().successful(), "Darkmatter node could not commit: " + path);
        transaction.release();
        return step;
    }

    private static void check(boolean valid, String detail) {
        if (!valid) throw new IllegalStateException(detail);
    }
}
