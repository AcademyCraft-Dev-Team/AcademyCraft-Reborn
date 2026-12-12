package org.academy.internal.common.ability.program;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramInputView;
import org.academy.api.common.ability.program.ProgramNodeStep;
import org.academy.api.common.ability.program.ProgramValue;
import org.academy.api.common.ability.program.ProgramVector;
import org.academy.api.common.data.AbilityData;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.electromaster.program.ServerElectromasterProgramRuntime;
import org.academy.internal.common.ability.electromaster.skills.lv3.CurrentRecharge;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.academy.api.common.ability.program.ProgramValueTypes.FACTOR_COLLECTION;
import static org.academy.api.common.ability.program.ProgramValueTypes.FLOAT;
import static org.academy.api.common.ability.program.ProgramValueTypes.VECTOR;

/** Isolated server fixture. Sample the ten-tick pulse at +6 and the settled circuit at +20. */
public final class PrecisionRedstoneSmoke {
    private final ServerLevel level;
    private final BlockPos wire, torch, piston, sticky, source, repeater, reversed, lamp;
    private final List<BlockPos> cells;
    private final ProgramActionTransaction transaction = ProgramActionTransaction.sequential();

    private PrecisionRedstoneSmoke(ServerPlayer player) {
        level = player.level();
        wire = player.blockPosition().offset(2, 1, 2);
        torch = wire.east(3);
        piston = wire.south(3);
        sticky = torch.south(3);
        source = piston.south(3);
        repeater = source.east();
        reversed = source.west();
        lamp = sticky.south(3);
        cells = List.of(wire, torch, piston, sticky, piston.east(), sticky.east(), repeater, reversed, source, lamp,
                wire.below(), torch.below(), repeater.below(), reversed.below());
    }

    public static PrecisionRedstoneSmoke verify(ServerPlayer player) {
        var system = AbilitySystemServer.getSystem(player);
        var id = player.getUUID();
        system.setPlayerAbilityCategory(id, AbilityCategories.ELECTROMASTER.get());
        system.setPlayerLevel(id, 5);
        system.setPlayerStatus(id, AbilityData.Status.NORMAL);
        system.setPlayerBaseMaxCP(id, 10_000);
        system.setPlayerAvailableCP(id, 10_000);
        var skill = Skills.CURRENT_RECHARGE.get();
        system.addPlayerSkill(player, skill.getKeyString());
        if (!skill.isEnabled(player)) system.toggleSkill(id, skill.getKeyString());

        var fixture = new PrecisionRedstoneSmoke(player);
        check(fixture.cells.stream().allMatch(fixture.level::isEmptyBlock), "Redstone fixture needs open air");
        try {
            fixture.place();
            fixture.checkCircuit(false);
            fixture.charge(player);
            return fixture;
        } catch (RuntimeException failure) {
            fixture.clear();
            throw failure;
        }
    }

    private void place() {
        for (var base : List.of(wire.below(), torch.below(), repeater.below(), reversed.below(), source)) {
            level.setBlockAndUpdate(base, Blocks.STONE.defaultBlockState());
        }
        level.setBlockAndUpdate(wire, Blocks.REDSTONE_WIRE.defaultBlockState());
        level.setBlockAndUpdate(torch, Blocks.REDSTONE_TORCH.defaultBlockState());
        level.setBlockAndUpdate(piston, Blocks.PISTON.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST));
        level.setBlockAndUpdate(sticky, Blocks.STICKY_PISTON.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST));
        var diode = Blocks.REPEATER.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST);
        level.setBlockAndUpdate(repeater, diode);
        level.setBlockAndUpdate(reversed, diode);
        level.setBlockAndUpdate(lamp, Blocks.REDSTONE_LAMP.defaultBlockState());
    }

    private void charge(ServerPlayer player) {
        var runtime = new ServerElectromasterProgramRuntime(player);
        var context = new ProgramVmContext(level.getGameTime(), new HashMap<>(), new HashMap<>(),
                new ProgramExecutionFrame(transaction, runtime));
        var dust = lookAt(player, context, wire, 0.03);
        lookAt(player, context, torch, 0.25);

        var candidates = new ProgramFactor.Collection(List.of(point(piston), point(sticky), point(piston.above())));
        var filtered = (ProgramFactor.Collection) run(context, "filter/chargeable_factor", false,
                new ProgramInputView(Map.of("collection", List.of(new ProgramValue<>(FACTOR_COLLECTION, candidates)))))
                .outputs().get("value").value();
        check(filtered.values().equals(List.of(point(piston), point(sticky))), "Piston filter missed a base or included air");
        var nearby = (ProgramFactor.Collection) run(context, "query/factor_chargeable_nearby", false,
                new ProgramInputView(Map.of("position", List.of(new ProgramValue<>(VECTOR, point(piston).value())),
                        "radius", List.of(new ProgramValue<>(FLOAT, 4.0))))).outputs().get("value").value();
        check(nearby.values().containsAll(filtered.values()), "Nearby scan missed a piston base");

        // Charge the sampled wire, the filtered piston bases and fixed input positions, not the diodes.
        var targets = filtered.union(new ProgramFactor.Collection(List.of(dust, point(torch.below()), point(source), point(lamp))));
        run(context, "action/factor_current_recharge", "redstone",
                new ProgramInputView(Map.of("blocks", List.of(new ProgramValue<>(FACTOR_COLLECTION, targets)))));
        check(transaction.commit().successful(), "Redstone action did not commit");
    }

    private static ProgramFactor lookAt(ServerPlayer player, ProgramVmContext context, BlockPos pos, double height) {
        var yaw = player.getYRot();
        var pitch = player.getXRot();
        try {
            var aim = Vec3.atBottomCenterOf(pos).add(0, height, 0).subtract(player.getEyePosition());
            player.setYRot((float) Math.toDegrees(Math.atan2(-aim.x, aim.z)));
            player.setXRot((float) -Math.toDegrees(Math.atan2(aim.y, aim.horizontalDistance())));
            var hit = (ProgramFactor) run(context, "query/factor_look_target", "block", new ProgramInputView(Map.of()))
                    .outputs().get("value").value();
            check(hit.equals(point(pos)), "Crosshair missed " + pos + ": " + hit);
            return hit;
        } finally {
            player.setYRot(yaw);
            player.setXRot(pitch);
        }
    }

    @SuppressWarnings("unchecked")
    private static ProgramNodeStep run(ProgramVmContext context, String path, Object config, ProgramInputView inputs) {
        var id = AcademyCraft.academy("program/core/" + path);
        context.enterNode(1, id);
        return ((ProgramNodeExecutor<Object>) CommonProgramExecutors.INSTANCE.find(id)).execute(context, config, inputs);
    }

    private static ProgramFactor.Vector point(BlockPos pos) {
        return new ProgramFactor.Vector(new ProgramVector(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5));
    }

    public void verifyPowered() {
        try {
            checkCircuit(true);
        } catch (RuntimeException failure) {
            clear();
            throw failure;
        }
    }

    public void verifyExpired() {
        try {
            checkCircuit(false);
            transaction.release();
        } finally {
            clear();
        }
    }

    private void checkCircuit(boolean powered) {
        check(CurrentRecharge.Server.hasArtificialSignal(level, source) == powered, "Unexpected redstone pulse lifetime");
        check(level.getBlockState(wire).getValue(BlockStateProperties.POWER) == (powered ? 15 : 0), "Dust power mismatch");
        for (var base : List.of(piston, sticky)) {
            check(level.getBlockState(base).getValue(BlockStateProperties.EXTENDED) == powered, "Piston mismatch at " + base);
        }
        check(level.getBlockState(repeater).getValue(BlockStateProperties.POWERED) == powered, "Repeater input mismatch");
        check(!level.getBlockState(reversed).getValue(BlockStateProperties.POWERED), "Repeater accepted output-side input");
        check(level.getBlockState(torch).getValue(BlockStateProperties.LIT) != powered, "Torch failed to invert its support");
        check(level.getBlockState(lamp).getValue(BlockStateProperties.LIT) == powered, "Lamp power mismatch");
    }

    private void clear() {
        if (transaction.state() != ProgramActionTransaction.State.RELEASED) transaction.abort();
        cells.forEach(pos -> level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState()));
    }

    private static void check(boolean condition, String detail) {
        if (!condition) throw new IllegalStateException(detail);
    }
}
