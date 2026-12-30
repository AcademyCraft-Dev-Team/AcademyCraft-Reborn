package org.academy.internal.common.ability.program;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.data.AbilityData;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import org.academy.internal.common.ability.teleport.program.ServerTeleportProgramRuntime;
import org.academy.internal.common.ability.teleport.program.TeleportProgramNodeCatalog;
import org.academy.internal.common.ability.teleport.targeting.TeleportEntityLookup;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.jspecify.annotations.NonNull;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static org.academy.api.common.ability.program.ProgramValueTypes.*;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class RelativeTeleportGameTest extends GameTestInstance {
    private static final Identifier ID = AcademyCraft.academy("precision_relative_teleport");
    private static final MapCodec<RelativeTeleportGameTest> CODEC =
            TestData.CODEC.xmap(RelativeTeleportGameTest::new, RelativeTeleportGameTest::info);

    private RelativeTeleportGameTest(TestData<Holder<TestEnvironmentDefinition<?>>> info) {
        super(info);
    }

    @SubscribeEvent
    public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, ID, () -> CODEC);
    }

    @SubscribeEvent
    public static void registerTest(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(ID, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(ID, new RelativeTeleportGameTest(new TestData<>(environment,
                Identifier.withDefaultNamespace("empty"), 200, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
    @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("Relative teleport targets"); }

    @Override
    public void run(GameTestHelper helper) {
        var level = helper.getLevel();
        var start = helper.absoluteVec(new Vec3(2.5, 4, 2.5));
        try (var first = CapturedProgramPlayer.create(level, UUID.randomUUID(), "relative-caster", start);
             var second = CapturedProgramPlayer.create(level, UUID.randomUUID(), "relative-target", start.add(4, 0, 1))) {
            var caster = first.player();
            var target = second.player();
            caster.setGameMode(GameType.SURVIVAL);
            target.setGameMode(GameType.SURVIVAL);
            PvpSetting.trySetPvpEnabled(caster, true);
            PvpSetting.trySetPvpEnabled(target, true);
            var system = AbilitySystemServer.getSystem(caster);
            var id = caster.getUUID();
            system.setPlayerAbilityCategory(id, AbilityCategories.TELEPORT.get());
            system.setPlayerLevel(id, 5);
            system.setPlayerStatus(id, AbilityData.Status.NORMAL);
            system.setPlayerBaseMaxCP(id, 10_000);
            system.setPlayerAvailableCP(id, 10_000);
            var skill = Skills.QUICK_LOCATION_TELEPORT.get();
            system.addPlayerSkill(caster, skill.getKeyString());
            if (!skill.isEnabled(caster)) system.toggleSkill(id, skill.getKeyString());
            caster.setYRot(90);
            var defaults = Objects.requireNonNull(AbilityProgramDefinitions.require(TeleportProgramNodeCatalog.TELEPORT).editorCatalog()
                    .entry(CommonProgramNodeIds.RELATIVE_TELEPORT)).defaultConfiguration().getAsJsonObject();
            verifyLocal(helper, caster, target, defaults);
            verifyRemote(helper, caster, defaults);
            helper.assertTrue(caster.position().distanceToSqr(start) < 1e-6, "Caster moved instead of the target");
        }
        helper.succeed();
    }

    private static void verifyLocal(GameTestHelper helper, ServerPlayer caster, ServerPlayer target, JsonObject defaults) {
        var original = target.position();
        var player = new ProgramFactor.Entity(target.getUUID());
        var offset = new ProgramVector(0, 0, 2);
        var move = execute(caster, defaults, player, offset, 0);
        helper.assertTrue(target.position().distanceToSqr(original.add(0, 0, 2)) < 1e-6, "Lost target-relative offset");
        move.rollback();
        var legacy = execute(caster, new JsonObject(), player, offset, 0);
        helper.assertTrue(target.position().distanceToSqr(caster.position().add(-2, 0, 0)) < 1e-6, "Legacy origin changed");
        legacy.rollback();
        caster.setYRot(-90);
        var pos = helper.absolutePos(new BlockPos(3, 3, 6));
        caster.level().setBlockAndUpdate(pos, Blocks.BRICKS.defaultBlockState());
        var block = new ProgramFactor.Vector(new ProgramVector(pos.getX(), pos.getY(), pos.getZ()));
        var group = defaults.deepCopy();
        group.addProperty("group_mode", true);
        var grouped = execute(caster, group, new ProgramFactor.Collection(List.of(player, block)), offset, 0);
        helper.assertTrue(target.position().distanceToSqr(original.add(0, 0, 2)) < 1e-6
                && caster.level().getBlockState(pos.south(2)).is(Blocks.BRICKS)
                && caster.level().isEmptyBlock(pos), "Group members did not keep their spacing");
        helper.assertTrue(grouped.rollback().successful() && caster.level().getBlockState(pos).is(Blocks.BRICKS)
                && target.position().distanceToSqr(original) < 1e-6, "Target rollback failed");
    }

    private static void verifyRemote(GameTestHelper helper, ServerPlayer caster, JsonObject defaults) {
        var level = helper.getLevel();
        var server = level.getServer();
        var remote = server.getLevel(Level.NETHER);
        if (remote == null) throw helper.assertionException(Component.literal("Missing Nether dimension"));
        var keys = server.levelKeys().stream().map(key -> key.identifier().toString()).sorted().toList();
        var dimensions = keys.indexOf(Level.NETHER.identifier().toString()) - keys.indexOf(level.dimension().identifier().toString());
        var mob = helper.spawn(EntityTypes.COW, 5, 4, 5);
        var origin = mob.position();
        var destination = new Vec3(origin.x + 3, remote.getMaxY() - 8, origin.z);
        var point = BlockPos.containing(destination);
        remote.getChunkAt(point);
        helper.assertTrue(remote.isEmptyBlock(point) && remote.isEmptyBlock(point.above()), "Remote fixture obstructed");
        var action = execute(caster, defaults, new ProgramFactor.Entity(mob.getUUID()),
                new ProgramVector(3, destination.y - origin.y, 0), dimensions);
        var arrived = TeleportEntityLookup.near(remote, mob.getUUID(), destination);
        helper.assertTrue(arrived != null && arrived.position().distanceToSqr(destination) < 1e-6, "Wrong remote origin");
        helper.assertTrue(action.rollback().successful() && TeleportEntityLookup.near(level, mob.getUUID(), origin) != null,
                "Cross-dimension rollback lost target");
    }

    @SuppressWarnings("unchecked")
    private static ProgramActionTransaction execute(ServerPlayer caster, JsonObject config, ProgramFactor target,
                                                    ProgramVector offset, int dimensions) {
        var id = CommonProgramNodeIds.RELATIVE_TELEPORT;
        var definition = AbilityProgramDefinitions.require(TeleportProgramNodeCatalog.TELEPORT);
        var decoded = Objects.requireNonNull(definition.nodeLookup().find(id)).configurationCodec().parse(JsonOps.INSTANCE, config).getOrThrow();
        var executor = (ProgramNodeExecutor<Object>)
                Objects.requireNonNull(definition.executors().find(id));
        var transaction = new ProgramActionTransaction();
        var context = new ProgramVmContext(caster.level().getGameTime(), new HashMap<>(), new HashMap<>(),
                new ProgramExecutionFrame(transaction, new ServerTeleportProgramRuntime(caster)));
        context.enterNode(1, id);
        executor.execute(context, decoded, new ProgramInputView(Map.of(
                "target", List.of(new ProgramValue<>(target instanceof ProgramFactor.Collection ? FACTOR_COLLECTION : FACTOR, target)),
                "offset", List.of(new ProgramValue<>(VECTOR, offset)),
                "dimension_offset", List.of(new ProgramValue<>(FLOAT, (double) dimensions)))));
        var result = transaction.commit();
        if (!result.successful()) {
            var failure = result.cause() instanceof ProgramActionFailure action ? action.diagnostic() : result.cause();
            var subject = target instanceof ProgramFactor.Entity(var entityId) ? caster.level().getEntity(entityId) : null;
            throw new IllegalStateException("Relative teleport failed: " + failure + " " + config
                    + " subject=" + subject + " caster=" + caster.position()
                    + " CP=" + AbilitySystemServer.getSystem(caster).getPlayerAvailableCP(caster.getUUID()), result.cause());
        }
        return transaction;
    }
}
