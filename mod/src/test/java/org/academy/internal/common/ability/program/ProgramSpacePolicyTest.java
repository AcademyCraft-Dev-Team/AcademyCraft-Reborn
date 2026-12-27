package org.academy.internal.common.ability.program;

import org.academy.api.common.ability.program.ProgramActionFailure;
import org.academy.api.common.ability.program.ProgramSharedVariables;
import org.academy.api.common.ability.program.ProgramFactorStorage;
import net.minecraft.resources.ResourceLocation;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramNodePurity;
import org.academy.api.common.ability.program.ProgramNodeRole;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.common.ability.program.ProgramValue;
import org.academy.api.common.ability.program.ProgramVector;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ProgramSpacePolicyTest {
    @Test
    void phaseAddressSurvivesPositionPortsOffsetsAndStorageWithoutPersistingAuthority() {
        var nether = ResourceLocation.parse("minecraft:the_nether");
        var origin = new ProgramWorldPosition(nether, 10, 11, 12);
        var phase = new ProgramFactor.Projection(UUID.randomUUID(), origin, Optional.empty());
        var point = (ProgramVector) ProgramValueTypes.bindFactor(new ProgramValue<>(ProgramValueTypes.FACTOR, phase),
                ProgramValueTypes.VECTOR).value();
        var shifted = new ProgramFactor.Vector(point.add(new ProgramVector(1, 0, 0)));
        assertEquals(nether, shifted.value().dimension());
        assertEquals(shifted, ProgramFactorStorage.decode(ProgramFactorStorage.encode(shifted)));
        assertEquals(new ProgramVector(1, 0, 0), shifted.value().subtract(point));
        assertThrows(IllegalArgumentException.class, () -> point.add(new ProgramVector(1, 0, 0,
                ResourceLocation.parse("minecraft:overworld"))));
        assertThrows(IllegalArgumentException.class, () -> ProgramFactorStorage.encode(phase));
    }

    @Test
    void standaloneInstallationDoesNotExposeProjectionNodes() {
        assertFalse(ProgramSpacePolicy.installed());
        assertTrue(ProgramSpacePolicy.crossingSkill().isEmpty());
        assertNull(ProgramDamage.capture());
        assertTrue(ProgramProjectionNodes.entries().isEmpty());
        var paths = ProgramProjectionNodes.Catalog.NODES.stream().map(ProgramProjectionNodes.Node::path).toList();
        assertEquals(List.of("query/phase_coordinate", "query/phase_origin", "query/phase_targets", "query/phase_status"), paths);
    }

    @Test
    void temporaryLoadingRequiresAnExplicitFlowAndDoesNotReplaceExistingQueries() {
        var load = ProgramProjectionNodes.Catalog.LOADING.getFirst();
        assertEquals("action/phase_load_chunk", load.path());
        assertEquals(ProgramNodeRole.ACTION, load.role());
        assertEquals(ProgramNodePurity.ACTION, load.purity());
        assertEquals(ProgramValueTypes.FLOW, load.schema(false).input("flow").orElseThrow().type());
        assertTrue(load.schema(false).input("dimension").orElseThrow().required());
        assertTrue(load.schema(false).input("position").orElseThrow().required());
        assertEquals(ProgramValueTypes.FACTOR_COLLECTION, load.schema(false).output("blocks").orElseThrow().type());
        var query = ProgramProjectionNodes.Catalog.LOADING.getLast();
        assertEquals(ProgramNodeRole.QUERY, query.role());
        assertEquals(ProgramNodePurity.WORLD_QUERY, query.purity());
        assertEquals(ProgramValueTypes.FLOAT, query.schema(false).output("ticks").orElseThrow().type());
    }

    @Test
    void activeAndPendingRequestsShareCapsAndRollingCooldownAcrossTickWraparound() {
        var budget = new ProgramChunkLeases.Budget();
        var player = UUID.randomUUID();
        int start = Integer.MAX_VALUE - 10;
        assertFalse(budget.take(player, start, 2, 2));
        assertFalse(budget.take(player, start, 0, 8));
        assertTrue(budget.take(player, start, 1, 7));
        assertFalse(budget.take(player, start + 19, 0, 0));
        for (int i = 0; i < 3; i++) assertTrue(budget.take(UUID.randomUUID(), start + 19, 0, 0));
        assertFalse(budget.take(UUID.randomUUID(), start + 19, 0, 0));
        assertTrue(budget.take(player, start + 20, 0, 0));
    }

    @Test
    void forgedOrNestedHandlesCannotBecomeStoredCredentials() {
        var position = new ProgramWorldPosition(ResourceLocation.parse("minecraft:the_nether"), 7, 62, -4);
        var factor = new ProgramFactor.Projection(UUID.randomUUID(), position, Optional.of(UUID.randomUUID()));
        var handles = new ProgramProjection.Handles();
        assertThrows(ProgramActionFailure.class, () -> handles.require(factor));
        assertThrows(IllegalArgumentException.class, () -> ProgramFactorStorage.encode(factor));
        assertThrows(IllegalArgumentException.class, () -> ProgramFactorStorage.encode(
                new ProgramFactor.Collection(List.of(factor))));
    }

    @Test
    void sharedVariableStrippingDemotesProjectionsToPureCoordinatesAndEntityIds() {
        var overworld = ResourceLocation.parse("minecraft:overworld");
        var nether = ResourceLocation.parse("minecraft:the_nether");
        var distantBlock = new ProgramWorldPosition(overworld, 128.5, 64.5, -32.5);
        var blockHandle = new ProgramFactor.Projection(UUID.randomUUID(), distantBlock, Optional.empty());
        var entityId = UUID.randomUUID();
        var entityHandle = new ProgramFactor.Projection(UUID.randomUUID(),
                new ProgramWorldPosition(nether, 12, 70, -8), Optional.of(entityId));

        var strippedBlock = ProgramSharedVariables.stripProjectionHandles(new ProgramValue<>(ProgramValueTypes.FACTOR, blockHandle));
        assertEquals(new ProgramFactor.Vector(ProgramVector.addressed(distantBlock)), strippedBlock.value());
        assertEquals(strippedBlock, ProgramSharedVariables.decode(ProgramSharedVariables.encode(strippedBlock)));
        assertEquals(overworld, ((ProgramFactor.Vector) strippedBlock.value()).value().dimension());

        var strippedEntity = ProgramSharedVariables.stripProjectionHandles(new ProgramValue<>(ProgramValueTypes.FACTOR, entityHandle));
        assertEquals(new ProgramFactor.Entity(entityId), strippedEntity.value());
        assertEquals(strippedEntity, ProgramSharedVariables.decode(ProgramSharedVariables.encode(strippedEntity)));

        var nested = new ProgramFactor.Collection(List.of(
                blockHandle,
                new ProgramFactor.Collection(List.of(entityHandle, new ProgramFactor.Text("keep")))
        ));
        var strippedNested = ProgramSharedVariables.stripProjectionHandles(new ProgramValue<>(ProgramValueTypes.FACTOR, nested));
        var expectedNested = new ProgramFactor.Collection(List.of(
                new ProgramFactor.Vector(ProgramVector.addressed(distantBlock)),
                new ProgramFactor.Collection(List.of(new ProgramFactor.Entity(entityId), new ProgramFactor.Text("keep")))
        ));
        assertEquals(expectedNested, strippedNested.value());
        assertEquals(strippedNested, ProgramSharedVariables.decode(ProgramSharedVariables.encode(strippedNested)));

        assertThrows(IllegalArgumentException.class, () -> ProgramSharedVariables.encode(
                new ProgramValue<>(ProgramValueTypes.FACTOR, blockHandle)));
    }

    @Test
    void cursorIsBoundToItsQueryFrameAndConsumedOnlyOnce() {
        var frame = new ProgramProjectionIndex.Cursors();
        var filter = new ProgramProjectionIndex.Filter(ResourceLocation.parse("minecraft:the_nether"), null);
        var cursor = new ProgramProjectionIndex.Cursor(filter, UUID.randomUUID());
        var id = frame.save(cursor);
        assertThrows(ProgramActionFailure.class, () -> new ProgramProjectionIndex.Cursors().resume(filter, id));
        assertEquals(cursor, frame.resume(filter, id));
        assertThrows(ProgramActionFailure.class, () -> frame.resume(filter, id));
        assertThrows(ProgramActionFailure.class, () -> frame.resume(
                new ProgramProjectionIndex.Filter(null, null), frame.save(cursor)));
    }

    @Test
    void candidateBudgetIsSharedBetweenQueriesAndResetEachTick() {
        var budget = new ProgramProjectionIndex.Budget();
        for (int i = 0; i < ProgramProjectionIndex.SERVER_VISITS / ProgramProjectionIndex.PLAYER_VISITS; i++) {
            var player = new UUID(i, 1);
            for (int candidate = 0; candidate < ProgramProjectionIndex.PLAYER_VISITS; candidate++) assertTrue(budget.take(player, 1));
            assertFalse(budget.take(player, 1));
        }
        var next = UUID.randomUUID();
        assertFalse(budget.take(next, 1));
        assertTrue(budget.take(next, 2));
    }

    @Test
    void projectedDistanceBillingStaysCappedBeyondStandardRange() {
        var at64 = org.academy.internal.common.ability.teleport.program.ServerTeleportProgramRuntime
                .entityCostForTest(1.0f, 64.0);
        var at10000 = org.academy.internal.common.ability.teleport.program.ServerTeleportProgramRuntime
                .entityCostForTest(1.0f, 10_000.0);
        assertEquals(at64, at10000, 1.0e-6f);
    }
}
