package org.academy.internal.server.ability.gametest;

import io.netty.buffer.Unpooled;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.common.data.AbilityData;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv3.VectorDeviation;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.ability.aeromanip.Aeromanip;
import org.academy.internal.common.ability.aeromanip.charge.AeromanipChargeTier;
import org.academy.internal.common.ability.aeromanip.program.AeromanipProgramNodeCatalog;
import org.academy.internal.common.ability.aeromanip.program.ServerAeromanipProgramRuntime;
import org.academy.internal.common.ability.aeromanip.skills.lv3.LaminarCutter;
import org.academy.internal.common.ability.level0.skills.OutputControl;
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.jspecify.annotations.Nullable;
import org.misaka.api.server.network.ServerReceiveContext;
import java.util.List;
import java.util.Objects;
import static org.academy.internal.server.ability.gametest.HostileTargetGameTests.check;

final class LaminarCombatScenarios {
    private LaminarCombatScenarios() {
    }

    private static void prepare(ServerPlayer player) {
        var system = AbilitySystemServer.getSystem(player);
        var id = player.getUUID();
        system.setPlayerAbilityCategory(id, AbilityCategories.AEROMANIP.get());
        system.setPlayerLevel(id, 5);
        system.setPlayerStatus(id, AbilityData.Status.NORMAL);
        system.setPlayerBaseMaxCP(id, 10_000);
        system.setPlayerAvailableCP(id, 10_000);
        var skill = Skills.LAMINAR_CUTTER.get();
        system.addPlayerSkill(player, skill.getKeyString());
        if (!skill.isEnabled(player)) system.toggleSkill(id, skill.getKeyString());
        var air = Aeromanip.resourceService();
        air.reconcile(player);
        system.setPlayerCurrMP(id, air.getCapacity(player));
        player.setYRot(-90);
        DestroyBlocksSetting.setDestroyBlocksEnabled(player, true);
    }

    private static void program(ServerPlayer caster, @Nullable ProgramWorldPosition origin, float power) {
        var action = new ServerAeromanipProgramRuntime(caster).laminarCut(origin,
                new ProgramDirection(1, 0, 0), power, AeromanipChargeTier.FULL, 1,
                null, AeromanipProgramNodeCatalog.BladePlaneMode.DISABLED);
        OutputControl.runWithoutOutputAdjustment(() -> {
            try {
                action.validate();
                action.apply();
            } catch (Exception failure) {
                throw new IllegalStateException("Precision cut failed: " + failure, failure);
            }
        });
    }

    static void attack(GameTestHelper helper, ServerPlayer caster, ServerPlayer victim, String scenario, Runnable finish) {
        prepare(caster);
        for (var player : List.of(caster, victim)) {
            Objects.requireNonNull(player.getAttribute(Attributes.MAX_HEALTH)).setBaseValue(80);
            player.setHealth(80);
            player.spawnInvulnerableTime = 0;
        }
        var precision = scenario.startsWith("cut_program");
        var reflection = scenario.endsWith("reflection");
        var deviation = scenario.endsWith("deviation");
        var system = AbilitySystemServer.getSystem(victim);
        var id = victim.getUUID();
        if (!precision) {
            var bytes = Unpooled.buffer();
            try {
                var start = LaminarCutter.StartPacket.CODEC.decode(bytes.writeBoolean(false));
                LaminarCutter.Server.handleStart(start, new ServerReceiveContext(caster.connection));
            } finally {
                bytes.release();
            }
        }
        helper.startSequence().thenExecuteFor(AeromanipChargeTier.FULL.minimumTicks(true) + 1, caster::doTick).thenExecute(() -> {
            try {
                if (reflection || deviation) {
                    var skill = reflection ? Skills.VECTOR_REFLECTION.get() : Skills.VECTOR_DEVIATION.get();
                    system.setPlayerAbilityCategory(id, AbilityCategories.ACCELERATOR.get());
                    system.setPlayerLevel(id, 5);
                    system.setPlayerStatus(id, AbilityData.Status.NORMAL);
                    system.setPlayerBaseMaxCP(id, 1000);
                    system.setPlayerAvailableCP(id, 1000);
                    system.addPlayerSkill(victim, skill.getKeyString());
                    system.setPlayerSkillProficiency(id, skill, 3000);
                    if (!skill.isEnabled(victim)) skill.toggle(victim);
                    check(helper, reflection ? VectorReflection.Server.usesFullInstanceProtection(victim)
                            : VectorDeviation.Server.usesFullHealthProtection(victim), "Defense did not activate");
                }
                var before = system.getPlayerAvailableCP(id);
                if (precision) {
                    program(caster, null, 1);
                } else {
                    var stop = LaminarCutter.StopPacket.INSTANCE;
                    LaminarCutter.Server.handleStop(stop, new ServerReceiveContext(caster.connection));
                }
                var cost = before - system.getPlayerAvailableCP(id);
                var damage = 80 - victim.getHealth();
                var returned = 80 - caster.getHealth();
                var detail = scenario + " damage=" + damage + ", reflected=" + returned + ", defense CP=" + cost;
                check(helper, reflection || deviation ? damage == 0 && cost > 0 : damage >= 20, detail);
                check(helper, reflection ? returned > 0 : returned == 0, detail);
            } finally {
                finish.run();
            }
        }).thenSucceed();
    }

    static void terrain(GameTestHelper helper, ServerPlayer caster, boolean staggered, Runnable finish) {
        prepare(caster);
        var base = caster.blockPosition().above(5);
        var sequence = helper.startSequence();
        for (int i = 0; i < 8; i++) {
            var lane = base.above(i * 2);
            for (int x = 2; x <= 9; x++) {
                caster.serverLevel().setBlockAndUpdate(lane.east(x), Blocks.DIRT.defaultBlockState());
            }
            sequence.thenExecuteAfter(staggered ? 2 : 0, () -> {
                var pos = Vec3.atCenterOf(lane);
                var origin = new ProgramWorldPosition(caster.serverLevel().dimension().location(), pos.x, pos.y, pos.z);
                program(caster, origin, 0.5f);
                for (int x = 2; x <= 9; x++) {
                    check(helper, caster.serverLevel().isEmptyBlock(lane.east(x)), "Missed cut at " + lane.east(x));
                }
            });
        }
        sequence.thenExecute(finish).thenSucceed();
    }
}
