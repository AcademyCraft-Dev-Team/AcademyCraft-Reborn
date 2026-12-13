package org.academy.validation;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.event.SkillExecutionFinishEvent;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalChannel;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.academy.validation.VectorStudyScene.require;
import static org.academy.validation.VectorStudySmoke.read;

/** Optional continuation of the live T1/T2 smoke. Only the prerequisite grants are synthetic. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class VectorStudyJoint {
    private static final String ADDON = "org.academy.inverse.neoforge.";
    static final boolean ENABLED = Boolean.getBoolean("academy.vectorStudyJoint") || VectorStudyPrecision.ENABLED;
    static final CompletableFuture<Void> resumed = new CompletableFuture<>();
    private static ServerPlayer player;
    private static Snowball shot;
    private static Skill relay, stasis, joint;
    private static Vec3 previous;
    private static int fees, frozen, launched;

    static void prepare(ServerPlayer subject, String run, Object pearlSample) {
        var server = subject.level().getServer();
        require(ENABLED && run != null && run.equals(System.getenv("ACADEMY_VECTOR_STUDY_RUN"))
                && VectorStudyScene.clocked.isDone() && !VectorStudyScene.clocked.isCompletedExceptionally(),
                "Joint test requires this run's successful T1/T2 observations");
        try {
            var world = server.getWorldPath(LevelResource.ROOT).toRealPath();
            require(world.endsWith("run/vector-study-smoke/saves/vector-study-" + run),
                    "Refusing to seed another world: " + world);
            var topic = Class.forName(ADDON + "VectorTopic");
            var data = Class.forName(ADDON + "VectorJournal");
            var entry = Class.forName(ADDON + "VectorJournal$Entry");
            var get = data.getDeclaredMethod("get", ServerPlayer.class);
            var lookup = data.getDeclaredMethod("read", UUID.class, topic);
            var put = data.getDeclaredMethod("put", UUID.class, topic, entry);
            get.setAccessible(true);
            lookup.setAccessible(true);
            put.setAccessible(true);
            var journal = get.invoke(null, subject);
            var id = subject.getUUID();
            var s1 = lookup.invoke(journal, id, topic.getField("S1").get(null));
            require(pearlSample.equals(read(s1, "evidence")) && read(s1, "remaining").equals(-1), "S1 journal mismatch");
            VectorStudyScene.verifyPearl(pearlSample);
            var t1 = lookup.invoke(journal, id, topic.getField("T1").get(null));
            var t2 = lookup.invoke(journal, id, topic.getField("T2").get(null));
            var untouched = lookup.invoke(journal, id, topic.getField("JOINT").get(null));
            require((boolean) read(t1, "earned") && (boolean) read(read(t2, "evidence"), "ready")
                    && read(untouched, "revision").equals(0L), "Unexpected study history before JOINT");
            var evidence = read(t2, "evidence");
            var create = entry.getDeclaredConstructor(int.class, evidence.getClass(), long.class, int.class, boolean.class);
            create.setAccessible(true);
            var prerequisite = create.newInstance(read(t2, "version"), evidence, 2L, 0, true);
            var system = AbilitySystemServer.getSystem(subject);
            var skill = topic.getMethod("skill");
            // Explicit allow-list. Neither T1's real receipt nor JOINT's empty record may be overwritten.
            for (var name : List.of("S1", "S2", "S3", "T2", "T3", "T4")) {
                var key = topic.getField(name).get(null);
                put.invoke(journal, id, key, name.equals("S1")
                        ? create.newInstance(read(s1, "version"), pearlSample, 2L, 0, true) : prerequisite);
                var reward = (Skill) skill.invoke(key);
                system.addPlayerSkill(subject, reward.getKeyString());
                require(reward.isEnabled(subject), "Missing prerequisite " + name);
            }
            relay = (Skill) skill.invoke(topic.getField("S3").get(null));
            stasis = (Skill) skill.invoke(topic.getField("T3").get(null));
            joint = (Skill) skill.invoke(topic.getField("JOINT").get(null));
            require(!joint.isAccessible(subject), "JOINT granted without a sample");
            system.setPlayerEquipmentMaxCpBonus(id, Identifier.parse("academy:joint_study_probe"), 500);
            require(system.getPlayerAvailableCP(id) >= 96, "Insufficient test CP for S3 + T3");
            player = subject;
            AcademyCraft.LOGGER.info("VECTOR_STUDY_JOINT_SETUP seeded=S1,S2,S3,T2,T3,T4 joint=empty");
        } catch (ReflectiveOperationException | IOException failure) {
            throw new IllegalStateException("Cannot prepare isolated JOINT study", failure);
        }
    }

    static void fire() {
        // Enter 4 blocks north, emerge heading east 6 blocks from the caster. Auto stasis is set in the UI.
        player.setXRot(0);
        player.setYRot(180);
        VectorStudyScene.cast(player, "S3", 4);
        player.setYRot(-90);
        VectorStudyScene.cast(player, "S3", 6);
        VectorStudyScene.cast(player, "S3", 6);
        require(fees == 36, "S3 did not open for 36 CP");
        player.setYRot(180);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SNOWBALL));
        VectorStudyScene.observe("JOINT");
        shot = VectorStudyScene.launch(player);
        launched = player.level().getServer().getTickCount();
        previous = shot.position();
        AcademyCraft.LOGGER.info("VECTOR_STUDY_JOINT_SHOT id={} velocity={}", shot.getUUID(), shot.getDeltaMovement());
    }

    @SubscribeEvent
    public static void payment(SkillExecutionFinishEvent event) {
        var ctx = event.context();
        if (player == null || ctx.player() != player || resumed.isDone()) return;
        try {
            int expected = fees == 0 ? 36 : 60;
            float occupied = ctx.skillContext().availableCP() - ctx.skillContext().system().getPlayerAvailableCP(player.getUUID());
            require((fees == 0 && ctx.skill() == relay || fees == 36 && ctx.skill() == stasis)
                    && event.successful() && ctx.actualCost() == expected && Math.abs(occupied - expected) < .01,
                    "Unexpected JOINT charge " + ctx.skill().getKey() + " / " + occupied);
            fees += expected;
        } catch (Throwable failure) {
            resumed.completeExceptionally(failure);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void monitor(ServerTickEvent.Post event) {
        if (shot == null || resumed.isDone() || event.getServer() != player.level().getServer()) return;
        try {
            require(shot.isAlive() && shot.getOwner() == player && player.level().getEntity(shot.getUUID()) == shot,
                    "Joint sample lost or replaced its snowball");
            require(event.getServer().getTickCount() - launched < 50, "Snowball never resumed from exit stasis");
            var pos = shot.position();
            double rate = TemporalApi.get(shot).effectiveScale(shot, TemporalChannel.ENTITY);
            if (pos.distanceToSqr(previous) > 25) {
                require(fees == 96 && rate == 0 && shot.getDeltaMovement().x > 1, "Relay or exit stasis missing");
            } else if (rate == 0) {
                require(pos.equals(previous), "Snowball moved during exit stasis");
                frozen++;
            } else if (frozen > 0) {
                require(frozen >= 5 && rate == 1 && pos.x > previous.x && joint.getRuntimeData(player).isEmpty(),
                        "Invalid exit recovery after " + frozen + " ticks");
                AcademyCraft.LOGGER.info("VECTOR_STUDY_JOINT_RESUME id={} frozen={} charged={}", shot.getUUID(), frozen, fees);
                resumed.complete(null);
            }
            previous = pos;
        } catch (Throwable failure) {
            resumed.completeExceptionally(failure);
        }
    }

    static void verify(Object sample) throws ReflectiveOperationException {
        int jump = (int) read(sample, "a"), turn = (int) read(sample, "b"), pause = (int) read(sample, "c");
        var path = (List<?>) read(sample, "first");
        require(jump >= 2 && turn == jump && pause > turn && path.size() == pause + frozen + 1,
                "Invalid JOINT marker sequence " + sample);
        var before = (Vec3) path.get(jump - 1);
        var after = (Vec3) path.get(jump);
        var incoming = before.subtract((Vec3) path.get(jump - 2)).normalize();
        var last = (Vec3) path.getLast();
        var outgoing = last.subtract((Vec3) path.get(pause - 1)).normalize();
        require(before.distanceToSqr(after) > 25 && incoming.z < -.9 && outgoing.x > .9
                        && Math.abs(incoming.dot(outgoing)) < .15,
                "Expected a north-to-east relay and resumed flight");
        for (int i = 1; i < path.size(); i++) {
            require(path.get(i).equals(path.get(i - 1)) == (i >= pause && i < path.size() - 1),
                    "Incorrect repeated position at frame " + i);
        }
        AcademyCraft.LOGGER.info("VECTOR_STUDY_JOINT_QUIZ jump={} turn={} pause={} frames={}", jump, turn, pause, path.size());
    }
}
