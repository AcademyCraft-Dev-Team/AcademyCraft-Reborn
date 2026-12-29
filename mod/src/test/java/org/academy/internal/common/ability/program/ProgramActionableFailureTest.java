package org.academy.internal.common.ability.program;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import org.academy.api.common.ability.program.ProgramActionFailure;
import org.academy.api.common.ability.program.ProgramActionTransaction;
import org.academy.api.common.ability.program.ProgramVmDiagnostic;
import org.academy.api.common.ability.program.ProgramVmResult;
import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.ForwardingProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramTargetResolver;
import org.academy.api.common.ability.program.ProgramVector;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.common.ability.program.ProgramInputView;
import org.academy.api.common.ability.program.ProgramNodeStep;
import org.academy.api.common.ability.program.ProgramValue;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.academy.api.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeCatalog;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.academy.internal.common.ability.program.editor.DeclaredProgramCatalogFixture.assertNode;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ProgramActionableFailureTest {
    @Test
    void factorArithmeticDistinguishesZeroDivisorRootAndInvalidOperator() {
        var node = AcademyCraft.academy("program/core/logic/factor_arithmetic");
        var inputs = new ProgramInputView(Map.of("left", List.of(number(6)), "right", List.of(number(0))));
        assertFailure(ProgramVmDiagnostic.DIVISION_BY_ZERO, "right", () -> run(node, "divide", inputs));
        assertFailure(ProgramVmDiagnostic.DIVISION_BY_ZERO, "right", () -> run(node, "modulo", inputs));
        assertFailure(ProgramVmDiagnostic.ROOT_DEGREE_ZERO, "right", () -> run(node, "root", inputs));
        var wrongOperator = new ProgramInputView(Map.of("left", List.of(number(6)), "right", List.of(number(2)),
                "operator", List.of(new ProgramValue<>(ProgramValueTypes.TEXT, "not-an-operator"))));
        assertFailure(ProgramVmDiagnostic.NUMERIC_OPERATOR_UNKNOWN, "operator", () -> run(node, "divide", wrongOperator));
        assertEquals(3.0, run(node, "divide", new ProgramInputView(Map.of(
                "left", List.of(number(6)), "right", List.of(number(2))))).outputs().get("result").value());
    }

    @Test
    void dynamicWaitAndRandomBoundsNameTheActualPort() {
        var node = AcademyCraft.academy("program/core/value/random_factor_number");
        var config = new ProgramFactorAlgebra.RandomConfiguration(0, 100, false);
        assertFailure(ProgramVmDiagnostic.RANDOM_BOUNDS_REVERSED, "upper", () -> run(node, config,
                new ProgramInputView(Map.of("lower", List.of(number(9)), "upper", List.of(number(2))))));
        assertEquals(9.0, run(node, config,
                new ProgramInputView(Map.of("lower", List.of(number(9)), "upper", List.of(number(9)))))
                .outputs().get("value").value());
        var wait = assertNode(CommonProgramNodeCatalog.INSTANCE, CommonProgramNodeIds.WAIT);
        var waitConfig = wait.configurationCodec().parse(JsonOps.INSTANCE, new JsonObject()).getOrThrow();
        for (int invalid : List.of(0, 72001)) {
            assertFailure(ProgramVmDiagnostic.WAIT_DURATION_RANGE, "ticks",
                    () -> run(CommonProgramNodeIds.WAIT, waitConfig, new ProgramInputView(Map.of(
                            "ticks", List.of(new ProgramValue<>(ProgramValueTypes.INTEGER, invalid))))));
        }
    }

    @Test
    void textCutSeparatesUnpairedReversedAndOverlappingIntervals() {
        assertFailure(ProgramVmDiagnostic.TEXT_CUT_UNPAIRED, "end",
                () -> ProgramFactorSpatialNodes.cutText("abcdef", List.of(number(1)), List.of()));
        assertFailure(ProgramVmDiagnostic.TEXT_CUT_ORDER, "end",
                () -> ProgramFactorSpatialNodes.cutText("abcdef", List.of(number(4)), List.of(number(2))));
        assertFailure(ProgramVmDiagnostic.TEXT_CUT_OVERLAP, null,
                () -> ProgramFactorSpatialNodes.cutText("abcdef",
                        List.of(number(1), number(2)), List.of(number(5), number(6))));
    }

    @Test
    void entityDistanceSortRequiresAPositionEvenWithOneMember() {
        var origin = new ProgramWorldPosition(
                ResourceLocation.withDefaultNamespace("overworld"), 0, 64, 0);
        var resolver = new ForwardingProgramTargetResolver() {
            @Override public ProgramTargetResolver targetResolver() {
                throw new AssertionError("distance sorting should only query position");
            }

            @Override public Optional<ProgramWorldPosition> positionOf(@Nullable Object entity) {
                return "near".equals(entity) ? Optional.of(origin) : Optional.empty();
            }
        };
        var context = new ProgramVmContext(0, Map.of(), Map.of(), resolver);
        var configuration = new CommonProgramNodeCatalog.DistanceSortConfiguration(
                CommonProgramNodeCatalog.PointCollectionKind.ENTITY,
                CommonProgramNodeCatalog.SortOrder.ASCENDING);
        @SuppressWarnings("unchecked")
        var executor = (ProgramNodeExecutor<Object>) CommonProgramExecutors.INSTANCE.executors()
                .get(CommonProgramNodeIds.SORT_POINTS_BY_DISTANCE);
        for (var members : List.of(List.of("missing"), List.of("near", "missing"))) {
            var inputs = new ProgramInputView(Map.of(
                    "origin", List.of(new ProgramValue<>(ProgramValueTypes.WORLD_POSITION, origin)),
                    "values", List.of(new ProgramValue<>(ProgramValueTypes.ENTITY_SET, members))));
            assertFailure(ProgramVmDiagnostic.DISTANCE_SORT_TARGET_UNAVAILABLE, "values",
                    () -> executor.execute(context, configuration, inputs));
        }
    }

    @Test
    void zeroRayDirectionGetsRepairBeforeWorldQueries() {
        var zero = new ProgramVector(0, 0, 0);
        var value = new ProgramValue<>(ProgramValueTypes.VECTOR, zero);
        var inputs = new ProgramInputView(Map.of("position", List.of(value), "direction", List.of(value)));
        for (var path : List.of("factor_sort_ray", "factor_nearest_ray")) {
            assertFailure(ProgramVmDiagnostic.RAY_DIRECTION_ZERO, "direction",
                    () -> run(AcademyCraft.academy("program/core/collection/" + path), "any", inputs));
        }
    }

    @Test
    void atomicSettlementRetainsOriginPortAndTypedReason() {
        var transaction = new ProgramActionTransaction();
        transaction.stage(11, () -> {
            throw new ProgramActionFailure(ProgramVmDiagnostic.MOTION_AXIS_MISMATCH, "angular_velocity", "");
        });
        var result = AbilityProgramManager.settlementFailure(transaction.commit());
        assertEquals(new ProgramVmResult(ProgramVmResult.Status.FAILED, 11,
                ProgramVmDiagnostic.MOTION_AXIS_MISMATCH, "angular_velocity", null), result);
    }

    private static ProgramValue<?> number(double value) {
        return new ProgramValue<>(ProgramValueTypes.FLOAT, value);
    }

    @SuppressWarnings("unchecked")
    private static ProgramNodeStep run(ResourceLocation node, Object configuration, ProgramInputView inputs) {
        var executor = (ProgramNodeExecutor<Object>) CommonProgramExecutors.INSTANCE.executors().get(node);
        return executor.execute(new ProgramVmContext(0, Map.of(), Map.of(), null), configuration, inputs);
    }

    private static void assertFailure(ProgramVmDiagnostic diagnostic, @Nullable String port, Runnable action) {
        var failure = assertThrows(ProgramActionFailure.class, action::run);
        assertEquals(diagnostic, failure.diagnostic());
        assertEquals(port, failure.port());
    }
}
