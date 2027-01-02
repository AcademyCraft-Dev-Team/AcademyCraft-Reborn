package org.academy.internal.server.ability.gametest;

import com.google.gson.JsonObject;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.api.common.data.AbilityData;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramValue;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.academy.internal.common.ability.program.ProgramSharedVariables;
import org.academy.internal.common.ability.mentalout.precision.PrecisionOperationRuntime;
import org.academy.internal.common.ability.program.ProgramActionTransaction;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.PrecisionProgramNodeIds;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.academy.internal.common.ability.mentalout.control.MentaloutEmpowermentRuntime.*;
import static org.academy.internal.server.ability.gametest.HostileTargetGameTests.check;

final class EmpowermentScenarios {
    private EmpowermentScenarios() {}

    static void run(GameTestHelper helper, ServerPlayer owner, ServerPlayer other, String scenario) {
        var target = helper.spawn(EntityTypes.ZOMBIE, 3, 3, 5);
        var second = helper.spawn(EntityTypes.ZOMBIE, 5, 3, 5);
        target.setNoAi(true);
        second.setNoAi(true);
        try {
            for (var player : List.of(owner, other)) {
                var system = AbilitySystemServer.getSystem(player);
                var id = player.getUUID();
                system.setPlayerAbilityCategory(id, AbilityCategories.MENTALOUT.get());
                system.setPlayerLevel(id, 5);
                system.setPlayerStatus(id, AbilityData.Status.NORMAL);
                system.setPlayerBaseMaxCP(id, 10_000);
                system.setPlayerAvailableCP(id, 10_000);
            }
            switch (scenario) {
                case "empower_graph" -> graph(helper, owner, target);
                case "empower_sponsorship" -> sponsorship(helper, owner, other);
                case "empower_invalid" -> invalid(helper, owner, target, second);
                case "empower_rollback" -> rollback(helper, owner, other, target, second);
                default -> throw new IllegalArgumentException(scenario);
            }
        } finally {
            ProgramSharedVariables.clear(owner, AbilityProgramDefinitions.mentalout().category());
            stop(owner);
            stop(other);
            target.discard();
            second.discard();
        }
    }

    private static void sponsorship(GameTestHelper helper, ServerPlayer owner, ServerPlayer target) {
        var system = AbilitySystemServer.getSystem(owner);
        var skill = Skills.WIDE_AREA_INTERFERENCE.get();
        var marker = AttachmentTypes.COORDINATED_TARGET.get();
        var targetId = target.getUUID();
        var before = system.getPlayerAvailableCP(owner.getUUID());
        system.setPlayerAvailableCP(targetId, 5);
        check(helper, startCoordinated(owner, target)
                        && owner.getExistingData(marker).orElse(-1) == target.getId(),
                "Coordinated player must have a visible marker");
        check(helper, !system.castCpIfActionSucceeds(target, skill, 28, () -> false)
                        && system.getPlayerAvailableCP(owner.getUUID()) == before
                        && system.getPlayerAvailableCP(targetId) == 5,
                "A cancelled cast must not consume either player's CP");
        check(helper, system.tryTimedOccupation(targetId, 28, skill, 20)
                        && system.getPlayerAvailableCP(owner.getUUID()) == before - 23
                        && system.getPlayerAvailableCP(targetId) == 0,
                "Only the missing CP must be occupied on the coordinator");
        stop(owner);
        check(helper, !owner.hasData(marker), "Stopping coordination must remove the marker");
    }

    private static ProgramGraph.Node node(int index, Identifier id) {
        var entry = Objects.requireNonNull(AbilityProgramDefinitions.mentalout().editorCatalog().entry(id), id::toString);
        return new ProgramGraph.Node(index, id, entry.type().schemaVersion(), entry.defaultConfiguration());
    }

    private static ProgramGraph.Edge wire(int source, String output, int target, String input) {
        return new ProgramGraph.Edge(new ProgramGraph.Endpoint(source, output), new ProgramGraph.Endpoint(target, input));
    }

    private static PrecisionOperationRuntime.ExecutionResult execute(GameTestHelper helper, ServerPlayer owner,
                                                                     boolean wide, LivingEntity target) {
        var nodes = new ArrayList<ProgramGraph.Node>();
        var edges = new ArrayList<ProgramGraph.Edge>();
        var category = AbilityProgramDefinitions.mentalout().category();
        ProgramSharedVariables.write(owner, category, "empower_target",
                new ProgramValue<>(ProgramValueTypes.FACTOR, new ProgramFactor.Entity(target.getUUID())));
        var config = new JsonObject();
        config.addProperty("name", "empower_target");
        nodes.add(node(0, PrecisionProgramNodeIds.ON_CAST));
        nodes.add(new ProgramGraph.Node(1, AcademyCraft.academy("program/core/query/factor_shared_variable"), 1, config));
        nodes.add(node(2, wide ? PrecisionProgramNodeIds.WIDE_AREA_EMPOWER : PrecisionProgramNodeIds.COORDINATED_EMPOWER));
        edges.add(wire(0, "flow", 2, "flow"));
        if (wide) {
            nodes.add(node(3, AcademyCraft.academy("program/core/collection/factor_single")));
            edges.add(wire(1, "value", 3, "value"));
            edges.add(wire(3, "result", 2, "subjects"));
        } else {
            edges.add(wire(1, "value", 2, "target"));
        }
        var compiled = AbilityProgramDefinitions.mentalout().compile(new ProgramGraph(nodes, edges), Set.of());
        check(helper, compiled.valid(), "Empowerment graph rejected: " + compiled.diagnostics());
        return PrecisionOperationRuntime.execute(owner, 0, Objects.requireNonNull(compiled.program()), false);
    }

    private static void graph(GameTestHelper helper, ServerPlayer owner, LivingEntity target) {
        var base = attack(target);
        var single = execute(helper, owner, false, target);
        check(helper, single.state() == PrecisionOperationRuntime.ExecutionState.COMPLETED
                && target.getUUID().equals(coordinatedTargetOf(owner)) && attack(target) > base, "Single: " + single);
        var rejected = execute(helper, owner, false, owner);
        check(helper, rejected.state() == PrecisionOperationRuntime.ExecutionState.FAILED && rejected.nodeId() == 2
                && target.getUUID().equals(coordinatedTargetOf(owner)), "Self target: " + rejected);
        var wide = execute(helper, owner, true, target);
        check(helper, wide.state() == PrecisionOperationRuntime.ExecutionState.COMPLETED
                && modeOf(owner) == Mode.WIDE_AREA && attack(target) > base, "Wide: " + wide);
        stop(owner);
        check(helper, attack(target) == base, "Modifier leaked after stop");
    }

    private static double attack(LivingEntity target) {
        return target.getAttributeValue(Attributes.ATTACK_DAMAGE);
    }

    private static void invalid(GameTestHelper helper, ServerPlayer owner, LivingEntity target, LivingEntity stale) {
        check(helper, startCoordinated(owner, target), "Initial link failed");
        var bonus = attack(target);
        var original = stale.position();
        stale.setPos(owner.position().add(0, 160, 0));
        check(helper, !startCoordinated(owner, stale) && !startWideArea(owner, List.of(stale)),
                "Out-of-range target accepted");
        stale.setPos(original);
        var pending = new ProgramActionTransaction();
        pending.stage(4, coordinatedAction(owner, stale));
        stale.discard();
        var failure = pending.commit();
        check(helper, !failure.successful() && failure.nodeId() == 4, "Removed target accepted");
        check(helper, !startWideArea(owner, List.of()) && !startWideArea(owner, List.of(stale, owner)),
                "Invalid wide selection accepted");
        var wide = new ProgramActionTransaction();
        wide.stage(5, wideAreaAction(owner, List.of(stale)));
        check(helper, !wide.commit().successful(), "Invalid wide action committed");
        check(helper, target.getUUID().equals(coordinatedTargetOf(owner)) && attack(target) == bonus,
                "Invalid target cancelled current link");
        check(helper, startWideArea(owner, List.of(stale, target, target)) && modeOf(owner) == Mode.WIDE_AREA,
                "Valid subset rejected");
    }

    private static void rollback(GameTestHelper helper, ServerPlayer owner, ServerPlayer other,
                                 LivingEntity target, LivingEntity second) {
        check(helper, startWideArea(owner, List.of(target)) && startCoordinated(other, second), "Fixture setup failed");
        var firstBonus = attack(target);
        var secondBonus = attack(second);
        owner.addEffect(new MobEffectInstance(MobEffects.SPEED, 200));
        var change = new ProgramActionTransaction();
        change.stage(1, coordinatedAction(owner, second));
        check(helper, change.commit().successful() && modeOf(other) == Mode.NONE
                && second.getUUID().equals(coordinatedTargetOf(owner)), "Takeover failed");
        check(helper, change.rollback().successful() && modeOf(owner) == Mode.WIDE_AREA
                && second.getUUID().equals(coordinatedTargetOf(other)) && attack(target) == firstBonus
                && attack(second) == secondBonus && !second.hasEffect(MobEffects.SPEED), "Takeover rollback failed");
        var chained = new ProgramActionTransaction();
        chained.stage(1, coordinatedAction(owner, target));
        chained.stage(2, wideAreaAction(owner, List.of(second)));
        chained.stage(3, coordinatedAction(owner, owner));
        var failure = chained.commit();
        check(helper, !failure.successful() && failure.nodeId() == 3 && failure.rollbackFailures() == 0
                && modeOf(owner) == Mode.WIDE_AREA && attack(target) == firstBonus
                && attack(second) == secondBonus && !target.hasEffect(MobEffects.SPEED), "Ordered rollback failed");
        var expired = new ProgramActionTransaction();
        expired.stage(1, coordinatedAction(owner, second));
        check(helper, expired.commit().successful(), "Expiration fixture failed");
        second.setPos(owner.position().add(0, 160, 0));
        check(helper, expired.rollback().successful() && modeOf(other) == Mode.NONE
                && attack(second) < secondBonus, "Expired link restored a modifier");
        second.setPos(target.position());
        var released = new ProgramActionTransaction();
        released.stage(1, coordinatedAction(owner, second));
        check(helper, released.commit().successful(), "Valid action rejected");
        released.release();
        check(helper, second.hasEffect(MobEffects.SPEED), "Committed effect not published");
    }
}
