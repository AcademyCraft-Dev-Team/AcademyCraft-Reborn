package org.academy.internal.common.ability.program;

import org.academy.api.common.ability.program.ProgramActionFailure;
import org.academy.api.common.ability.program.ProgramVmDiagnostic;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramInputView;
import org.academy.api.common.ability.program.ProgramNodeStep;
import org.academy.api.common.ability.program.ProgramStructureReference;
import org.academy.api.common.ability.program.ProgramTextOperations;
import org.academy.api.common.ability.program.ProgramValue;
import org.academy.api.common.ability.program.ProgramVector;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.common.structure.StructureRef;
import org.academy.internal.common.ability.aeromanip.program.AeromanipProgramNodeIds;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeCatalog;
import org.academy.api.common.ability.program.registry.CommonProgramNodeIds;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.academy.api.common.ability.program.ProgramValueTypes.*;
import static org.junit.jupiter.api.Assertions.*;

class ProgramFactorTargetNodesTest {
    @Test
    @SuppressWarnings("unchecked")
    void groupedOriginsPairInOrderAndBroadcastAcrossTimeSlices() {
        var id = AeromanipProgramNodeIds.LAMINAR_CUT;
        var catalog = AbilityProgramDefinitions.require(ResourceLocation.parse("academy:aeromanip")).editorCatalog();
        var entry = catalog.entry(id);
        assertNotNull(entry);
        assertEquals(VECTOR, entry.defaultSchema().input("origin").orElseThrow().type());
        var config = entry.defaultConfiguration().getAsJsonObject();
        config.addProperty(ProgramGroupAction.MODE, true);
        var group = (ProgramGroupAction<Object>) entry.type();
        var settings = group.configurationCodec().parse(JsonOps.INSTANCE, config).getOrThrow();
        var schema = group.resolvedSchema(settings);
        for (var name : List.of("origin", "direction")) {
            var port = schema.input(name).orElseThrow();
            assertTrue(canConnect(FACTOR_COLLECTION, port.type()));
            assertTrue(canConnect(VECTOR, port.type()));
        }
        var context = new ProgramVmContext(0, new HashMap<>(), new HashMap<>(), null);
        context.enterNode(1, id);
        var origins = new ArrayList<ProgramVector>();
        var directions = new ArrayList<ProgramVector>();
        var action = group.wrap((unused, unused2, inputs) -> {
            origins.add((ProgramVector) inputs.require("origin", VECTOR).value());
            directions.add((ProgramVector) inputs.require("direction", VECTOR).value());
            return ProgramNodeStep.next("flow");
        });
        var positions = new ArrayList<ProgramFactor>();
        for (int index = 0; index < 9; index++) {
            positions.add(new ProgramFactor.Vector(new ProgramVector(index, 5, 0)));
        }
        var forward = new ProgramVector(0, 0, 1);
        var start = new ProgramValue<>(FACTOR, new ProgramFactor.Collection(positions));
        var shared = new ProgramInputView(Map.of("origin", List.of(start),
                "direction", List.of(new ProgramValue<>(FACTOR, new ProgramFactor.Vector(forward)))));
        assertEquals(ProgramNodeStep.Directive.RETRY, action.execute(context, settings, shared).directive());
        assertEquals(ProgramNodeStep.Directive.CONTINUE, action.execute(context, settings, shared).directive());
        assertEquals(positions, origins.stream().map(ProgramFactor.Vector::new).toList());
        assertEquals(java.util.Collections.nCopies(9, forward), directions);
        var pair = new ProgramValue<>(FACTOR_COLLECTION, new ProgramFactor.Collection(positions.subList(0, 2)));
        var mismatch = new ProgramInputView(Map.of("origin", List.of(start), "direction", List.of(pair)));
        assertEquals("origin", assertThrows(ProgramActionFailure.class,
                () -> action.execute(context, settings, mismatch)).port());
        assertEquals(9, origins.size());
        var paired = new ProgramInputView(Map.of("origin", List.of(pair), "direction", List.of(pair)));
        action.execute(context, settings, paired);
        assertEquals(origins.subList(9, 11), directions.subList(9, 11));
    }

    @Test
    void spatialSelectionsKeepLegacyDefaultsAndDecodeTheEntityPicker() {
        var types = new HashMap<ResourceLocation, org.academy.api.common.ability.program.ProgramNodeType<?>>();
        ProgramFactorSpatialNodes.registerTypes(types);
        for (var path : List.of("factor_nearby", "factor_box_targets", "crosshair_region")) {
            var id = ResourceLocation.parse("academy:program/core/query/" + path);
            var codec = types.get(id).configurationCodec();
            var input = new JsonObject();
            input.addProperty("kind", "entity");
            assertEquals(new ProgramFactorSpatialNodes.BoxConfiguration("entity", false),
                    codec.parse(JsonOps.INSTANCE, input).getOrThrow());
            input.addProperty("type", "player");
            assertEquals(new ProgramFactorSpatialNodes.BoxConfiguration("entity", false, CommonProgramNodeCatalog.EntityKind.PLAYER),
                    codec.parse(JsonOps.INSTANCE, input).getOrThrow());
            assertEquals("any", ProgramFactorSpatialNodes.defaultConfiguration(id).get("type").getAsString());
        }
    }

    @Test
    void queryRadiusDefaultsToTheFullCategoryLimitAndCapsLargerInputs() {
        for (var definition : AbilityProgramDefinitions.all()) {
            double limit = definition.spatialLimits().queryRange();
            assertEquals(limit, ProgramFactorSpatialNodes.queryRadius(new ProgramInputView(Map.of()), limit));
            assertEquals(limit, ProgramFactorSpatialNodes.queryRadius(radius(limit), limit));
            assertEquals(limit, ProgramFactorSpatialNodes.queryRadius(radius(limit + 1), limit));
            assertEquals(0, ProgramFactorSpatialNodes.queryRadius(radius(0), limit));
            assertEquals(12.5, ProgramFactorSpatialNodes.queryRadius(radius(12.5), limit));
        }
        for (double invalid : new double[]{-0.1, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> ProgramFactorSpatialNodes.queryRadius(radius(invalid), 64));
        }
    }

    @Test
    void formatsAllFactorsWithoutResolvingWorldReferences() {
        var id = new UUID(0, 1);
        var activation = new UUID(0, 2);
        var structure = new ProgramStructureReference(new StructureRef(id, ResourceLocation.parse("minecraft:overworld"),
                ResourceLocation.parse("academy:native"), 1), activation);
        var factors = new ProgramFactor.Collection(List.of(new ProgramFactor.Text("word"),
                new ProgramFactor.Logical(false), new ProgramFactor.Numeric(-3),
                new ProgramFactor.Vector(new ProgramVector(-1, 2.5, 0)),
                new ProgramFactor.Entity(id), new ProgramFactor.Structure(structure),
                new ProgramFactor.PackageReference("example"), new ProgramFactor.Collection(List.of())));
        assertEquals("[word, false, -3.0, -1.0 2.5 0.0, " + id + ", " + id
                + "|minecraft:overworld|academy:native|1|" + activation + ", example, []]",
                ProgramFactorText.format(factors));
        assertEquals("", ProgramFactorText.format(ProgramFactor.Empty.INSTANCE));
        var blockProjection = new ProgramFactor.Projection(UUID.randomUUID(),
                new ProgramWorldPosition(ResourceLocation.parse("minecraft:overworld"), 128.5, 64.5, -0.0), Optional.empty());
        assertEquals("128.5 64.5 0.0", ProgramFactorText.format(blockProjection));
        var entityProjection = new ProgramFactor.Projection(UUID.randomUUID(),
                new ProgramWorldPosition(ResourceLocation.parse("minecraft:the_nether"), 10, 20, 30), Optional.of(id));
        assertEquals(id.toString(), ProgramFactorText.format(entityProjection));
    }

    @Test
    @SuppressWarnings("unchecked")
    void unaryMinusRequiresOnlyTheLeftOperandAndPreservesSubtraction() {
        var id = ResourceLocation.parse("academy:program/core/logic/factor_arithmetic");
        var executors = new HashMap<ResourceLocation, ProgramNodeExecutor<?>>();
        ProgramFactorAlgebra.registerExecutors(executors);
        var executor = (ProgramNodeExecutor<String>) executors.get(id);
        var context = new ProgramVmContext(0, new HashMap<>(), new HashMap<>(), null);
        var one = new ProgramInputView(Map.of("left", List.of(number(2.5))));
        var two = new ProgramInputView(Map.of("left", List.of(number(2.5)), "right", List.of(number(4))));
        assertEquals(-2.5, executor.execute(context, "negate", one).outputs().get("result").value());
        assertEquals(-1.5, executor.execute(context, "subtract", two).outputs().get("result").value());
    }

    @Test
    @SuppressWarnings("unchecked")
    void registeredTextNodesHandleTypedInputsAndPreserveOrder() {
        var executors = new HashMap<ResourceLocation, ProgramNodeExecutor<?>>();
        ProgramFactorAlgebra.registerExecutors(executors);
        var context = new ProgramVmContext(0, new HashMap<>(), new HashMap<>(), null);
        var toText = (ProgramNodeExecutor<Boolean>) executors.get(ResourceLocation.parse("academy:program/core/query/factor_to_text"));
        assertEquals("true", toText.execute(context, false,
                new ProgramInputView(Map.of("value", List.of(new ProgramValue<>(BOOLEAN, true))))).outputs().get("text").value());
        var concat = (ProgramNodeExecutor<Boolean>) executors.get(ResourceLocation.parse("academy:program/core/query/text_concat"));
        var collection = new ProgramFactor.Collection(List.of(new ProgramFactor.Numeric(4), new ProgramFactor.Text("last")));
        var asText = new ProgramInputView(Map.of(
                "text", List.of(new ProgramValue<>(TEXT, "second"), new ProgramValue<>(TEXT, "first")),
                "collection", List.of(new ProgramValue<>(FACTOR_COLLECTION, collection)),
                "separator", List.of(new ProgramValue<>(TEXT, "|"))));
        assertEquals("second|first|4.0|last", concat.execute(context, false, asText).outputs().get("result").value());
        assertEquals("", concat.execute(context, false, new ProgramInputView(Map.of())).outputs().get("result").value());
        assertThrows(IllegalArgumentException.class, () ->
                ProgramFactorText.format(new ProgramFactor.Text("x".repeat(ProgramTextOperations.MAX_TEXT_LENGTH + 1))));
    }

    @Test
    void boxNormalizesReversedCornersAndIncludesBoundaries() {
        var first = new ProgramVector(4, -2, 3);
        var second = new ProgramVector(-4, 2, -3);
        var bounds = ProgramFactorBoxQuery.bounds(Vec3.ZERO, 24, first, second);
        assertEquals(bounds, ProgramFactorBoxQuery.bounds(Vec3.ZERO, 24, second, first));
        assertTrue(ProgramFactorBoxQuery.contains(bounds, new Vec3(4, 2, -3)));
        assertFalse(ProgramFactorBoxQuery.contains(bounds, new Vec3(4.01, 2, -3)));
        var exact = new ProgramVector(0, 0, 24);
        assertDoesNotThrow(() -> ProgramFactorBoxQuery.bounds(Vec3.ZERO, 24, exact, exact));
        assertThrows(IllegalArgumentException.class, () ->
                ProgramFactorBoxQuery.bounds(Vec3.ZERO, 24, exact, new ProgramVector(24, 1, 0)));
    }

    @Test
    void textSplitAndCutUseCharacterPositionsAndSeparateRemainders() {
        var split = ProgramFactorSpatialNodes.splitText("A\uD83D\uDE00BCDE", List.of(number(5), number(3.9)));
        assertEquals(texts("A\uD83D\uDE00", "BC", "DE"), split.outputs().get("value").value());

        var cut = ProgramFactorSpatialNodes.cutText("A\uD83D\uDE00BCD!xyz?",
                List.of(number(6), number(1)), List.of(number(10), number(4)));
        assertEquals(texts("\uD83D\uDE00B", "xyz"), cut.outputs().get("value").value());
        assertEquals(texts("A", "CD!", "?"), cut.outputs().get("remaining").value());
        assertEquals(ProgramVmDiagnostic.TEXT_CUT_UNPAIRED, assertThrows(ProgramActionFailure.class,
                () -> ProgramFactorSpatialNodes.cutText("abcdef", List.of(number(1)), List.of())).diagnostic());
        assertEquals(ProgramVmDiagnostic.TEXT_CUT_OVERLAP, assertThrows(ProgramActionFailure.class,
                () -> ProgramFactorSpatialNodes.cutText("abcdef", List.of(number(1), number(2)), List.of(number(5), number(6)))).diagnostic());
        assertThrows(IllegalArgumentException.class,
                () -> ProgramFactorSpatialNodes.splitText("abc", List.of(number(0))));
    }

    @Test
    @SuppressWarnings("unchecked")
    void constructVectorUsesWiredComponentsAndFallsBackToInlineValues() {
        var type = (org.academy.api.common.ability.program.ProgramNodeType<CommonProgramNodeCatalog.VectorConfiguration>)
                CommonProgramNodeCatalog.INSTANCE.find(CommonProgramNodeIds.VECTOR_CONSTRUCT);
        var config = new JsonObject();
        config.addProperty("x", -2.5);
        config.addProperty("z", 4.25);
        var decoded = type.configurationCodec().parse(JsonOps.INSTANCE, config).getOrThrow();
        for (var field : List.of("x", "y", "z")) {
            var port = type.resolvedSchema(decoded).input(field).orElseThrow();
            assertEquals(FLOAT, port.type());
            assertFalse(port.required());
        }
        var inputs = new ProgramInputView(Map.of("y", List.of(number(6.5))));
        var executor = (ProgramNodeExecutor<CommonProgramNodeCatalog.VectorConfiguration>)
                CommonProgramExecutors.INSTANCE.find(CommonProgramNodeIds.VECTOR_CONSTRUCT);
        var resolved = type.resolveConfiguration(decoded, inputs);
        var context = new ProgramVmContext(0, new HashMap<>(), new HashMap<>(), null);
        assertEquals(new ProgramVector(-2.5, 6.5, 4.25),
                executor.execute(context, resolved, inputs).outputs().get("vector").value());
        var vectorPort = type.resolvedSchema(decoded).input("vector").orElseThrow();
        assertEquals(VECTOR, vectorPort.type());
        assertFalse(vectorPort.required());
        var withBase = new ProgramInputView(Map.of(
                "vector", List.of(new ProgramValue<>(VECTOR, new ProgramVector(10, -6.5, -1))),
                "y", List.of(number(6.5))));
        assertEquals(new ProgramVector(7.5, 0, 3.25), executor.execute(
                context, type.resolveConfiguration(decoded, withBase), withBase).outputs().get("vector").value());
        assertEquals(new CommonProgramNodeCatalog.VectorConfiguration(0, 0, 0),
                type.configurationCodec().parse(JsonOps.INSTANCE, new JsonObject()).getOrThrow());
    }

    @Test
    void structurePushCancelsOppositeImpulsesBeforeClampingAndCanUndo() throws Exception {
        var accumulator = new ProgramImpulseAccumulator();
        var target = UUID.randomUUID();
        var velocity = new AtomicReference<>(Vec3.ZERO);
        var first = accumulator.addStructure(40L, target, Vec3.ZERO, new Vec3(40, 0, 0), 24,
                (expected, replacement) -> velocity.compareAndSet(expected, replacement) ? Optional.of(replacement) : Optional.empty());
        assertEquals(new Vec3(24, 0, 0), velocity.get());
        var second = accumulator.addStructure(40L, target, velocity.get(), new Vec3(-30, 0, 0), 24,
                (expected, replacement) -> velocity.compareAndSet(expected, replacement) ? Optional.of(replacement) : Optional.empty());
        assertEquals(new Vec3(10, 0, 0), velocity.get());
        second.close();
        assertEquals(new Vec3(24, 0, 0), velocity.get());
        first.close();
        assertEquals(Vec3.ZERO, velocity.get());
    }

    private static ProgramValue<Double> number(double value) {
        return new ProgramValue<>(FLOAT, value);
    }

    private static ProgramInputView radius(double value) {
        return new ProgramInputView(Map.of("radius", List.of(number(value))));
    }

    private static ProgramFactor.Collection texts(String... values) {
        return new ProgramFactor.Collection(java.util.Arrays.stream(values).map(ProgramFactor.Text::new)
                .map(ProgramFactor.class::cast).toList());
    }
}
