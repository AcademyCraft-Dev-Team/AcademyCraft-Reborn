package org.academy.internal.common.ability.program;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.ProgramActionFailure;
import org.academy.api.common.ability.program.ProgramActionTransaction;
import org.academy.api.common.ability.program.ProgramVmDiagnostic;
import org.academy.api.server.ability.spatial.SpatialTransferOperations;
import org.academy.internal.common.ability.meltdowner.program.MeltdownerProgramCapabilities;
import org.academy.internal.common.ability.meltdowner.program.MeltdownerProgramNodeCatalog;
import org.academy.internal.common.ability.meltdowner.program.MeltdownerProgramNodeIds;
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferData;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import static org.academy.internal.common.ability.program.editor.DeclaredProgramCatalogFixture.assertSchema;
import static org.junit.jupiter.api.Assertions.*;

class ProgramSpatialTransferExecutorsTest {
    private static ProgramVmContext context(ProgramActionTransaction transaction) {
        var context = new ProgramVmContext(10, new HashMap<>(), new HashMap<>(), new ProgramExecutionFrame(transaction, null));
        context.enterNode(1, Identifier.parse("academy:program/meltdowner/action/entity_transfer"));
        return context;
    }

    @Test
    void nodesHaveExplicitCapabilityAndStablePorts() {
        var definition = AbilityProgramDefinitions.require(MeltdownerProgramNodeCatalog.MELTDOWNER);
        for (var id : List.of(MeltdownerProgramNodeIds.ENTITY_TRANSFER, MeltdownerProgramNodeIds.BLOCK_TRANSFER)) {
            var entry = definition.editorCatalog().entry(id);
            assertNotNull(entry);
            assertEquals(Set.of(MeltdownerProgramCapabilities.SPATIAL_TRANSFER), entry.type().scope().requiredCapabilities());
            assertNotNull(definition.executors().find(id));
            var schema = entry.defaultSchema();
            assertTrue(schema.input("source_position").orElseThrow().required());
            assertTrue(schema.input("target_position").orElseThrow().required());
            assertEquals(id.equals(MeltdownerProgramNodeIds.ENTITY_TRANSFER), schema.input("entity").isPresent());
            if (id.equals(MeltdownerProgramNodeIds.BLOCK_TRANSFER)) {
                assertFalse(schema.input("second_corner").orElseThrow().required());
                assertTrue(assertSchema(definition.editorCatalog(), id, new JsonObject()).input("second_corner").isPresent());
            } else assertTrue(schema.input("second_corner").isEmpty());
            assertTrue(entry.visible());
        }
    }

    @Test
    void selectionIncludesBothCornersInEitherOrderAndChecksExtentBeforeEnumeration() {
        var first = new BlockPos(10, 2, -3);
        var last = first.offset(-2, 1, -1);
        var cells = ZeroDimensionTransferData.selection(first, last, 3);
        assertEquals(12, Set.copyOf(cells).size());
        assertTrue(cells.contains(first) && cells.contains(last));
        assertEquals(cells, ZeroDimensionTransferData.selection(last, first, 3));
        assertThrows(IllegalArgumentException.class, () -> ZeroDimensionTransferData.selection(first, last, 2));
        assertThrows(IllegalArgumentException.class, () -> ZeroDimensionTransferData.selection(
                new BlockPos(Integer.MIN_VALUE, 0, 0), new BlockPos(Integer.MAX_VALUE, 0, 0), 4));
    }

    @Test
    void retryPreparesOnlyOnceAndAbortCancelsThePendingHandle() {
        var transaction = ProgramActionTransaction.sequential();
        var context = context(transaction);
        var handle = new Handle();
        var prepares = new AtomicInteger();
        Function<BooleanSupplier, SpatialTransferOperations.Handle> prepare = active -> {
            assertTrue(active.getAsBoolean());
            prepares.incrementAndGet();
            return handle;
        };
        ProgramSpatialTransferExecutors.run(context, prepare);
        ProgramSpatialTransferExecutors.run(context, prepare);
        assertEquals(1, prepares.get());
        assertEquals(0, handle.commits);
        assertTrue(transaction.abort().successful());
        assertEquals(1, handle.cancels);
    }

    @Test
    void readyCommitsOnceAndAmbiguityCancels() {
        var transaction = ProgramActionTransaction.sequential();
        var context = context(transaction);
        var handle = new Handle();
        ProgramSpatialTransferExecutors.run(context, _ -> handle);
        handle.status = SpatialTransferOperations.Status.READY;
        ProgramSpatialTransferExecutors.run(context, _ -> fail("Prepared a second handle"));
        assertEquals(1, handle.commits);
        assertTrue(transaction.commit().successful());
        transaction.release();
        var ambiguous = new Handle();
        ambiguous.status = SpatialTransferOperations.Status.SELECTING;
        var conflict = assertThrows(ProgramActionFailure.class, () ->
                ProgramSpatialTransferExecutors.run(context(ProgramActionTransaction.sequential()), _ -> ambiguous));
        assertEquals(ProgramVmDiagnostic.ACTION_INPUT_CONFLICT, conflict.diagnostic());
        assertEquals("entity", conflict.port());
        assertEquals(1, ambiguous.cancels);

        var blocked = new Handle();
        blocked.status = SpatialTransferOperations.Status.FAILED;
        blocked.detail = "blocked";
        var obstacle = assertThrows(ProgramActionFailure.class, () ->
                ProgramSpatialTransferExecutors.run(context(ProgramActionTransaction.sequential()), _ -> blocked));
        assertEquals(ProgramVmDiagnostic.DESTINATION_BLOCKED, obstacle.diagnostic());
        assertEquals("target_position", obstacle.port());
    }

    private static final class Handle implements SpatialTransferOperations.Handle {
        final UUID id = UUID.randomUUID();
        SpatialTransferOperations.Status status = SpatialTransferOperations.Status.CHARGING;
        String detail = "test";
        int commits, cancels;

        public UUID id() {
            return id;
        }

        public SpatialTransferOperations.Status status() {
            return status;
        }

        public String detail() {
            return detail;
        }

        public SpatialTransferOperations.@Nullable Preview preview() {
            return null;
        }

        public int remainingTicks() {
            return 1;
        }

        public boolean select(UUID target) {
            return false;
        }

        public boolean commit() {
            commits++;
            status = SpatialTransferOperations.Status.TRANSFERRED;
            return true;
        }

        public void cancel() {
            cancels++;
        }
    }
}
