package org.academy.internal.common.ability.program;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.structure.StructureRef;
import org.academy.api.common.structure.StructureSpaces;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeCatalog;
import org.academy.internal.common.ability.program.registry.*;
import org.academy.internal.common.structure.sable.SableStructureAccess;
import org.academy.internal.common.structure.sable.reflect.api.api.SubLevelAssemblyHelper;
import org.academy.internal.common.structure.sable.reflect.api.api.sublevel.SubLevelContainer;
import org.academy.internal.common.structure.sable.reflect.api.companion.math.BoundingBox3i;
import org.academy.internal.common.structure.sable.reflect.api.sublevel.ServerSubLevel;
import org.academy.internal.common.structure.sable.reflect.api.sublevel.storage.SubLevelRemovalReason;

import java.util.*;

import static org.academy.api.common.ability.program.ProgramValueTypes.VECTOR;

public final class PrecisionIdentityPagesSmoke {
    private PrecisionIdentityPagesSmoke() {}

    public static String entities(ServerPlayer player) {
        var low = player.blockPosition().offset(-8, 5, -8);
        var expected = new HashSet<ProgramFactor>();
        var fixtures = new ArrayList<ArmorStand>();
        try {
            for (var pos : BlockPos.betweenClosed(low, low.offset(15, 7, 15))) {
                var stand = new ArmorStand(player.level(), pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5);
                if (!player.level().addFreshEntity(stand)) throw new IllegalStateException("Entity fixture rejected");
                fixtures.add(stand);
                expected.add(new ProgramFactor.Entity(stand.getUUID()));
            }
            return verify(player, "entity", low, expected);
        } finally {
            fixtures.forEach(ArmorStand::discard);
        }
    }

    public static String structures(ServerPlayer player) {
        var level = player.level();
        var low = player.blockPosition().offset(-8, 5, -8);
        var expected = new HashSet<ProgramFactor>();
        var fixtures = new ArrayList<ServerSubLevel>();
        var container = SubLevelContainer.getContainer(level);
        try {
            for (var pos : BlockPos.betweenClosed(low, low.offset(15, 7, 15))) {
                var cell = pos.immutable();
                var previous = level.getBlockState(cell);
                try {
                    level.setBlock(cell, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                    var body = SubLevelAssemblyHelper.assembleBlocks(level, cell, List.of(cell),
                            BoundingBox3i.create(cell, cell).expand(1, 1, 1));
                    if (body == null) throw new IllegalStateException("Structure fixture rejected at " + cell);
                    fixtures.add(body);
                    body.updateBoundingBox();
                    var ref = new StructureRef(body.getUniqueId(), level.dimension().identifier(), SableStructureAccess.ID, 0);
                    var handle = StructureSpaces.resolve(level.getServer(), ref).orElseThrow();
                    expected.add(new ProgramFactor.Structure(new ProgramStructureReference(ref, handle.runtimeId())));
                } finally {
                    level.setBlock(cell, previous, Block.UPDATE_CLIENTS);
                }
            }
            return verify(player, "structure", low, expected);
        } finally {
            for (var body : fixtures) container.removeSubLevel(body, SubLevelRemovalReason.REMOVED);
        }
    }

    @SuppressWarnings("unchecked")
    private static String verify(ServerPlayer player, String kind, BlockPos low, Set<ProgramFactor> expected) {
        var program = UUID.randomUUID();
        var box = (ProgramNodeExecutor<ProgramFactorSpatialNodes.BoxConfiguration>) AbilityProgramDefinitions
                .require(AcceleratorProgramNodeCatalog.ACCELERATOR).executors().find(CommonProgramNodeIds.FACTOR_BOX_TARGETS);
        var config = new ProgramFactorSpatialNodes.BoxConfiguration(kind, false);
        var from = new ProgramVector(low.getX() + .25, low.getY() + .25, low.getZ() + .25);
        var to = from.add(new ProgramVector(15.5, 7.5, 15.5));
        var corners = new ProgramInputView(Map.of("from", List.of(new ProgramValue<>(VECTOR, from)),
                "to", List.of(new ProgramValue<>(VECTOR, to))));
        var pages = new ArrayList<List<ProgramFactor>>();
        for (int cast = 0; cast < 3; cast++) {
            var invocation = new ProgramInvocationContext(program, 0, null, null, 0, null, null, null);
            var frame = new ProgramExecutionFrame(ProgramActionTransaction.sequential(),
                    new ServerProgramTargetResolver(player, 24, 1024), invocation, null);
            var context = new ProgramVmContext(player.level().getGameTime(), new HashMap<>(), new HashMap<>(), frame);
            context.enterNode(1, CommonProgramNodeIds.FACTOR_BOX_TARGETS);
            var page = box.execute(context, config, corners).outputs().get("value");
            if (!page.equals(box.execute(context, config, corners).outputs().get("value"))) {
                throw new IllegalStateException(kind + " advanced within a cast");
            }
            pages.add(((ProgramFactor.Collection) page.value()).values());
        }
        var all = new HashSet<>(pages.getFirst());
        all.addAll(pages.get(1));
        var overlap = new HashSet<>(pages.getFirst());
        overlap.retainAll(pages.get(1));
        var report = kind + ": first=" + pages.getFirst().size() + ", second=" + pages.get(1).size()
                + ", overlap=" + overlap.size() + ", distinct=" + all.size();
        if (expected.size() != 2048 || pages.getFirst().size() != 1024 || pages.get(1).size() != 1024
                || !overlap.isEmpty() || !all.equals(expected) || !pages.get(2).equals(pages.getFirst())) {
            throw new IllegalStateException(report + ", expected=" + expected.size());
        }
        return report;
    }
}
