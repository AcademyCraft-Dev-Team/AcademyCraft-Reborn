package org.academy.validation;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.AbilityActorProfile;
import org.academy.api.common.ability.LearningHelper;
import org.academy.api.common.ability.ProgressionReward;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.event.SkillExecutionFinishEvent;
import org.academy.api.common.registries.Registries;
import org.academy.api.server.ability.AbilityCastRequest;
import org.academy.api.server.ability.AbilityCastResult;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.EntityAbilityService;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;

import java.util.List;
import java.util.concurrent.CompletableFuture;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class VectorStudyScene {
    private static final String NS = "academy_inverse_reasoning:";
    static final List<String> REWARDS = List.of("displacement_copy", "trajectory_refraction", "spatial_relay",
            "temporal_hold", "rate_shift", "local_stasis", "motion_reversal", "worldline_refraction");
    private static ServerPlayer subject;
    private static Skill inverse, hold;
    private static BlockPos repeater;
    private static int poweredAt = -1, chargedAt = -1;
    private static Snowball shot;
    private static ThrownEnderpearl pearl;
    private static Vec3 origin, sidestep, landing;
    private static float beforePearl;
    private static int updates, heldAt = -1;
    private static Vec3 paused;
    static final CompletableFuture<Void> learned = new CompletableFuture<>();
    static final CompletableFuture<Void> clocked = new CompletableFuture<>();

    static void prepare(ServerPlayer player) {
        subject = player;
        var level = player.level();
        var server = level.getServer();
        var system = AbilitySystemServer.getSystem(player);
        var id = player.getUUID();
        var source = server.createCommandSourceStack().withEntity(player);
        for (var command : List.of("academy set_category academy:accelerator", "academy level 5", "academy debug inverse")) {
            server.getCommands().performPrefixedCommand(source, command);
        }
        var category = AbilityCategories.ACCELERATOR.get();
        require(system.getPlayerAbilityCategory(id) == category && system.getPlayerLevel(id) == 5, "LV5 setup failed");
        inverse = skill("inverse_reasoning");
        hold = skill("temporal_hold");
        system.addPlayerSkill(player, Skills.VECTOR_REFLECTION.get().getKeyString());
        system.addPlayerSkill(player, inverse.getKeyString());
        require(inverse.isEnabled(player), "Inverse reasoning not enabled after operator opt-in and ordinary grant");
        system.setPlayerSkillProficiency(id, inverse, 0);
        system.setPlayerAvailableCP(id, system.getPlayerMaxCP(id));
        require(system.getPlayerAvailableCP(id) >= 40, "Not enough CP for T1");
        var batch = LearningHelper.getAvailableSkillsForCategory(category);
        for (var name : REWARDS) {
            var reward = skill(name);
            require(reward.getCategory() == category && reward instanceof ProgressionReward
                    && !LearningHelper.isDevelopable(reward) && !batch.contains(reward), "Developable reward " + name);
            system.addPlayerSkill(player, reward.getKeyString());
            require(reward.getRuntimeData(player).isEmpty() && !reward.isAccessible(player), "Unproven reward " + name);
            var groups = name.equals("displacement_copy") ? List.of("action", "query", "write", "measure")
                    : List.of("action", "query");
            for (var group : groups) {
                var node = Identifier.parse(NS + "program/accelerator/" + group + "/" + name);
                require(Registries.PROGRAM_NODE_TYPES.get(node).isPresent(), "Missing precision node " + node);
            }
        }
        AcademyCraft.LOGGER.info("VECTOR_STUDY_REGISTRY rewards=8 nodes=16 legacy=2 bulk=excluded unearned=blocked");
        level.getServer().setWeatherParameters(12000, 0, false, false);
        repeater = new BlockPos((player.getBlockX() & -16) + 8, 280, (player.getBlockZ() & -16) + 8);
        for (int i = -4; i <= 4; i++) {
            for (int j = -3; j <= 5; j++) {
                level.setBlockAndUpdate(repeater.offset(i, -1, j), Blocks.POLISHED_ANDESITE.defaultBlockState());
            }
        }
        player.connection.teleport(repeater.getX() + .5, repeater.getY(), repeater.getZ() + 3.5, 180, 28);
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().setSelectedSlot(0);
        player.getInventory().setItem(0, new ItemStack(Blocks.REPEATER));
        player.inventoryMenu.broadcastChanges();
    }

    private static Skill skill(String name) {
        return Registries.SKILLS.get(Identifier.parse(NS + name)).orElseThrow().value();
    }

    static void observe(String study) {
        try {
            var start = inverse.getClass().getMethod("startAnalysis", ServerPlayer.class);
            require(Boolean.TRUE.equals(start.invoke(inverse, subject)), study + " observation was not armed");
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot invoke the analysis entry point", failure);
        }
    }

    static void pulse(int delay) {
        var player = subject;
        var level = player.level();
        if (delay == 1) {
            observe("T1");
            interact(player, repeater.below());
        } else {
            for (int i = 1; i < delay; i++) interact(player, repeater);
        }
        var state = level.getBlockState(repeater);
        require(state.is(Blocks.REPEATER) && state.getValue(RepeaterBlock.DELAY) == delay
                && !state.getValue(RepeaterBlock.POWERED), "Wrong repeater state " + state);
        poweredAt = level.getServer().getTickCount() + 3;
        AcademyCraft.LOGGER.info("VECTOR_STUDY_PULSE delay={} pos={}", delay, repeater);
    }

    private static void interact(ServerPlayer player, BlockPos target) {
        var hit = new BlockHitResult(Vec3.atCenterOf(target).add(0, .5, 0), Direction.UP, target, false);
        require(player.gameMode.useItemOn(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit)
                .consumesAction(), "Cannot use repeater at " + target);
    }

    static void throwSnowball() {
        var player = subject;
        player.setXRot(-85);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.CLOCK));
        observe("T2");
        var system = AbilitySystemServer.getSystem(player);
        float before = system.getPlayerAvailableCP(player.getUUID());
        cast(player, "T1", 10);
        require(before == system.getPlayerAvailableCP(player.getUUID()), "Arming T1 consumed CP before a hold");
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SNOWBALL));
        shot = launch(player);
        require(shot.getDeltaMovement().y > 0, "Expected an upward snowball");
        AcademyCraft.LOGGER.info("VECTOR_STUDY_THROW id={} armed=10", shot.getUUID());
    }

    static void equipPearl() {
        subject.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.ENDER_PEARL));
        beforePearl = AbilitySystemServer.getSystem(subject).getPlayerAvailableCP(subject.getUUID());
    }

    static void throwPearl() {
        sidestep = landing = null;
        origin = subject.position();
        subject.setXRot(15);
        subject.setYRot(150);
        var level = subject.level();
        require(subject.gameMode.useItem(subject, level, subject.getMainHandItem(), InteractionHand.MAIN_HAND)
                .consumesAction(), "Unable to throw an ender pearl");
        var shots = level.getEntitiesOfClass(ThrownEnderpearl.class, subject.getBoundingBox().inflate(4),
                p -> p.getOwner() == subject && p.tickCount == 0);
        require(shots.size() == 1, "Expected one newly thrown pearl");
        pearl = shots.getFirst();
    }

    static Vec3 pearlDelta() {
        require(sidestep != null && landing != null && sidestep.x - origin.x >= 2 && landing.z < origin.z - 1,
                "Expected a sideways step and a successful pearl teleport");
        return landing.subtract(sidestep);
    }

    static void verifyPearl(Object sample) throws ReflectiveOperationException {
        pearlDelta();
        require(VectorStudySmoke.read(sample, "first").equals(List.of(origin, landing))
                && VectorStudySmoke.read(sample, "second").equals(List.of(sidestep, landing))
                && AbilitySystemServer.getSystem(subject).getPlayerAvailableCP(subject.getUUID()) >= beforePearl
                && skill("displacement_copy").getRuntimeData(subject).isEmpty(), "Incorrect S1 observation " + sample);
        AcademyCraft.LOGGER.info("VECTOR_STUDY_S1 origin={} before={} landing={} armed=network", origin, sidestep, landing);
        subject.connection.teleport(origin.x, origin.y, origin.z, 180, 0);
    }

    static void cast(ServerPlayer player, String name, int setting) {
        try {
            var topic = Class.forName("org.academy.inverse.neoforge.VectorTopic");
            var casts = Class.forName("org.academy.inverse.neoforge.VectorCasts");
            var input = casts.getDeclaredMethod("input", ServerPlayer.class, topic, boolean.class, int.class);
            input.setAccessible(true);
            input.invoke(null, player, topic.getField(name).get(null), false, setting);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot cast " + name, failure);
        }
    }

    static Snowball launch(ServerPlayer player) {
        var level = player.level();
        require(player.gameMode.useItem(player, level, player.getMainHandItem(), InteractionHand.MAIN_HAND)
                .consumesAction(), "Unable to throw a snowball");
        var shots = level.getEntitiesOfClass(Snowball.class, player.getBoundingBox().inflate(4),
                s -> s.getOwner() == player && s.tickCount == 0);
        require(shots.size() == 1, "Expected one newly thrown snowball");
        return shots.getFirst();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void completedUpdate(EntityTickEvent.Post event) {
        if (event.getEntity() == shot) updates++;
    }

    @SubscribeEvent
    public static void payment(SkillExecutionFinishEvent event) {
        var execution = event.context();
        if (clocked.isDone() || subject == null || execution.player() != subject
                || execution.skill() != inverse && execution.skill() != hold) return;
        try {
            var ctx = execution.skillContext();
            float occupied = ctx.availableCP() - ctx.system().getPlayerAvailableCP(subject.getUUID());
            if (execution.skill() == hold) {
                require(heldAt < 0 && updates == 4 && event.successful() && execution.actualCost() == 12
                                && Math.abs(occupied - 12) < .01,
                        "T1 hold did not charge 12 CP on flight tick 4: updates=" + updates + " occupied=" + occupied);
                heldAt = subject.level().getServer().getTickCount();
                paused = shot.position();
                AcademyCraft.LOGGER.info("VECTOR_STUDY_HOLD updates={} occupied={} tick={}", updates, occupied, heldAt);
                return;
            }
            require(chargedAt < 0 && event.successful() && execution.actualCost() == 40 && Math.abs(occupied - 40) < .01,
                    "Incorrect or duplicate charge: actual=" + execution.actualCost() + " occupied=" + occupied);
            chargedAt = subject.level().getServer().getTickCount();
            AcademyCraft.LOGGER.info("VECTOR_STUDY_PAYMENT occupied={} tick={}", occupied, chargedAt);
        } catch (Throwable failure) {
            if (!learned.completeExceptionally(failure)) clocked.completeExceptionally(failure);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void physicalTick(ServerTickEvent.Post event) {
        if (subject == null || subject.level().getServer() != event.getServer()) return;
        if (pearl != null) {
            if (pearl.isRemoved()) {
                landing = subject.position();
                pearl = null;
            } else if (pearl.tickCount == 1) {
                subject.move(MoverType.SELF, new Vec3(2.5, 0, 0));
                sidestep = subject.position();
                subject.connection.teleport(sidestep.x, sidestep.y, sidestep.z, 150, 15);
            }
        }
        if (clocked.isDone()) return;
        try {
            int now = event.getServer().getTickCount();
            if (learned.isDone()) {
                if (shot != null) verifyClock(now);
                return;
            }
            var level = subject.level();
            if (poweredAt >= 0 && (now == poweredAt || now == poweredAt + 12)) {
                var input = repeater.relative(level.getBlockState(repeater).getValue(RepeaterBlock.FACING));
                boolean high = now == poweredAt;
                require(level.setBlockAndUpdate(input, (high ? Blocks.REDSTONE_BLOCK : Blocks.AIR).defaultBlockState()),
                        "Cannot drive input at " + input);
                if (!high) poweredAt = -1;
            }
            boolean due = chargedAt >= 0 && now - chargedAt == 100;
            require(hold.getRuntimeData(subject).isPresent() == due,
                    "Incorrect T1 grant tick: paid=" + chargedAt + " now=" + now);
            if (!due) return;
            require(hold.isEnabled(subject), "Earned T1 disabled");
            verifyActor(subject);
            AcademyCraft.LOGGER.info("VECTOR_STUDY_GRANT tick={} elapsed={} enabled=true", now, now - chargedAt);
            learned.complete(null);
        } catch (Throwable failure) {
            if (!learned.completeExceptionally(failure)) clocked.completeExceptionally(failure);
        }
    }

    private static void verifyClock(int now) {
        require(shot.isAlive(), "T2 snowball was lost");
        if (heldAt < 0) {
            require(updates < 4, "No Temporal Hold after four snowball updates");
            return;
        }
        int elapsed = now - heldAt;
        require(updates == 4 + Math.max(0, elapsed - 10) && shot.position().equals(paused) == (elapsed <= 10),
                "Incorrect snowball flight: elapsed=" + elapsed + " updates=" + updates);
        if (elapsed == 20) {
            require(skill("rate_shift").getRuntimeData(subject).isEmpty(), "T2 was granted before submission");
            AcademyCraft.LOGGER.info("VECTOR_STUDY_T2 elapsed={} updates={} stationary=10", elapsed, updates - 4);
            clocked.complete(null);
        }
    }

    private static void verifyActor(ServerPlayer player) {
        var level = player.level();
        var actor = new ArmorStand(level, player.getX() + 2, player.getY(), player.getZ());
        require(level.addFreshEntity(actor), "Cannot create independent actor");
        try {
            var request = AbilityCastRequest.autonomous(hold.getKey(), null);
            require(EntityAbilityService.tryCast(actor, request) == AbilityCastResult.NO_ABILITY, "Unassigned actor could cast");
            EntityAbilityService.assign(actor, new AbilityActorProfile(Identifier.parse("academy:study_probe"),
                    hold.getCategory().getKey(), 5, 50, 1, 1, List.of(hold.getKey())));
            var result = EntityAbilityService.tryCast(actor, request);
            require(result == AbilityCastResult.ACCEPTED && EntityAbilityService.isRunning(actor, hold.getKey()),
                    "Assigned actor failed to arm: " + result);
            var release = EntityAbilityService.tryAction(actor, Identifier.parse(NS + "vector_continue"), request);
            require(release == AbilityCastResult.ACCEPTED && EntityAbilityService.snapshot(actor).availableCp() == 50,
                    "Actor release charged or rejected: " + release);
            AcademyCraft.LOGGER.info("VECTOR_STUDY_ACTOR unassigned=blocked assigned=armed released=free");
        } finally {
            EntityAbilityService.stopAll(actor);
            actor.discard();
        }
    }

    static void require(boolean value, String message) {
        if (!value) throw new IllegalStateException(message);
    }
}
