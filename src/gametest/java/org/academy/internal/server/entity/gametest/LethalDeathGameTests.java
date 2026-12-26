package org.academy.internal.server.entity.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.MapCodec;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundPlayerCombatKillPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.stats.Stats;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.entity.EntityDeathService;
import org.academy.api.server.entity.SimulatedLivingDeathEvent;
import org.academy.mixin.common.LivingEntityDamageInvoker;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

/** Runs the real player death/loot/packet/stat paths with reviving and bypassing callbacks. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class LethalDeathGameTests {
    private static final net.minecraft.resources.Identifier TYPE = AcademyCraft.academy("lethal_death_function");

    @SubscribeEvent
    public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> DeathTest.CODEC);
    }

    @SubscribeEvent
    public static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("lethal_death"),
                new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("lethal_death"), new DeathTest(new TestData<>(environment,
                net.minecraft.resources.Identifier.withDefaultNamespace("empty"), 100, 0, true,
                Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static void verify(GameTestHelper helper) {
        var level = helper.getLevel();
        var rules = level.getGameRules();
        boolean keep = rules.get(GameRules.KEEP_INVENTORY);
        boolean messages = rules.get(GameRules.SHOW_DEATH_MESSAGES);
        var players = new ArrayList<ServerPlayer>();
        var entities = new ArrayList<LivingEntity>();
        var scoreboard = level.getScoreboard();
        var deathObjective = scoreboard.addObjective("lethal_deaths", ObjectiveCriteria.DEATH_COUNT,
                Component.literal("Deaths"), ObjectiveCriteria.RenderType.INTEGER, false, null);
        try {
            var owner = player(helper, players, new RecordingConnection());
            var source = level.damageSources().playerAttack(owner);
            verifyPlayer(helper, players, owner, source, false, true, true);
            verifyPlayer(helper, players, owner, source, true, false, true);
            verifyPlayer(helper, players, owner, source, false, true, false);
            var trueSource = new DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE)
                    .getOrThrow(DamageTypes.CTA), owner);
            verifyPlayer(helper, players, owner, trueSource, false, true, true);

            var bypass = new BypassingZombie(level);
            bypass.setPos(helper.absoluteVec(new net.minecraft.world.phys.Vec3(4, 4, 4)));
            bypass.setNoAi(true);
            level.addFreshEntity(bypass);
            entities.add(bypass);
            var deathEvents = new int[1];
            var nestedCallbacks = new ArrayList<String>();
            var replacementSource = level.damageSources().playerAttack(owner);
            var listeners = List.<DeathCallback>of((target, damage) -> {
                nestedCallbacks.add("first");
                return Reply.STOP;
            }, (target, damage) -> {
                nestedCallbacks.add("second");
                return Reply.KEEP_GOING;
            });
            Consumer<LivingDeathEvent> death = event -> {
                if (event.getEntity() != bypass) return;
                helper.assertTrue(event instanceof SimulatedLivingDeathEvent, "Bypassed callback posted a normal death");
                event.setCanceled(true);
                helper.assertTrue(dispatch(listeners, bypass, source) == Reply.KEEP_GOING,
                        "A callback veto truncated committed death delivery");
                helper.assertTrue(dispatch(listeners, owner, source) == Reply.STOP
                                && dispatch(listeners, bypass, replacementSource) == Reply.STOP,
                        "Unrelated death arguments escaped ordinary cancellation");
                helper.assertTrue(dispatchBoolean(List.of((target, damage) -> false, (target, damage) -> {
                    nestedCallbacks.add("boolean");
                    return true;
                }), bypass, source), "A boolean callback veto truncated committed death delivery");
                deathEvents[0]++;
            };
            NeoForge.EVENT_BUS.addListener(death);
            try {
                helper.assertTrue(EntityDeathService.completeLethalDamage(level, bypass, source), "Bypassed entity survived");
                helper.assertTrue(bypass.getHealth() == 0 && ((LivingEntityDamageInvoker) (Object) bypass).academy$isDead(),
                        "Entity simulation did not commit zero health and death");
                helper.assertTrue(deathEvents[0] == 1 && bypass.calls == 1, "Bypassed death was dispatched twice");
                helper.assertTrue(nestedCallbacks.equals(List.of("first", "second", "first", "first", "boolean")),
                        "Nested callbacks were skipped or duplicated: " + nestedCallbacks);
                helper.assertTrue(dispatch(listeners, bypass, source) == Reply.STOP,
                        "The committed death notification leaked past event delivery");
                EntityDeathService.completeLethalDamage(level, bypass, source);
                helper.assertTrue(deathEvents[0] == 1, "Repeated lethal receipt repeated death effects");
                var advancement = level.getServer().getAdvancements().get(
                        net.minecraft.resources.Identifier.withDefaultNamespace("adventure/kill_a_mob"));
                helper.assertTrue(advancement != null && owner.getAdvancements().getOrStartProgress(advancement).isDone(),
                        "Simulated entity kill did not trigger PLAYER_KILLED_ENTITY");
            } finally {
                NeoForge.EVENT_BUS.unregister(death);
            }
            helper.succeed();
        } finally {
            rules.set(GameRules.KEEP_INVENTORY, keep, level.getServer());
            rules.set(GameRules.SHOW_DEATH_MESSAGES, messages, level.getServer());
            for (var entity : entities) entity.discard();
            for (var player : players) level.getServer().getPlayerList().remove(player);
            scoreboard.removeObjective(deathObjective);
        }
    }

    private static Reply dispatch(List<DeathCallback> callbacks, LivingEntity target, DamageSource source) {
        for (var callback : callbacks) {
            var reply = callback.call(target, source);
            if (reply.finished()) return reply;
        }
        return Reply.KEEP_GOING;
    }

    private static boolean dispatchBoolean(List<BooleanDeathCallback> callbacks, LivingEntity target,
                                           DamageSource source) {
        for (var callback : callbacks) {
            if (!callback.call(source, target)) return false;
        }
        return true;
    }

    private interface DeathCallback {
        Reply call(LivingEntity target, DamageSource source);
    }

    private interface BooleanDeathCallback {
        boolean call(DamageSource source, LivingEntity target);
    }

    private record Reply(boolean finished) {
        private static final Reply STOP = new Reply(true);
        private static final Reply KEEP_GOING = new Reply(false);
    }

    private static void verifyPlayer(GameTestHelper helper, List<ServerPlayer> players, ServerPlayer owner,
                                     DamageSource source, boolean keep, boolean messages, boolean cancel) {
        var level = helper.getLevel();
        level.getGameRules().set(GameRules.KEEP_INVENTORY, keep, level.getServer());
        level.getGameRules().set(GameRules.SHOW_DEATH_MESSAGES, messages, level.getServer());
        var connection = new RecordingConnection();
        var victim = player(helper, players, connection);
        victim.getInventory().setItem(0, new ItemStack(Items.DIAMOND, 7));
        var counts = new int[4];
        int killsBefore = owner.getStats().getValue(Stats.CUSTOM.get(Stats.PLAYER_KILLS));
        Consumer<LivingDeathEvent> death = event -> {
            if (event.getEntity() != victim) return;
            helper.assertTrue(event.getSource() == source, "Death lost the original damage source");
            helper.assertTrue(((LivingEntityDamageInvoker) victim).academy$isDead()
                            && victim.getStats().getValue(Stats.CUSTOM.get(Stats.DEATHS)) == 1,
                    "Death declaration preceded the committed death and its statistics");
            counts[event instanceof SimulatedLivingDeathEvent ? 1 : 0]++;
            if (cancel) {
                event.setCanceled(true);
                victim.setHealth(20);
                helper.assertTrue(victim.getHealth() == 0, "A cancelled death restored lethal health");
                helper.assertTrue(!EntityDeathService.completeLethalDamage(level, victim, source),
                        "Reentrant death notification entered another settlement");
            }
        };
        Consumer<LivingDeathEvent> later = event -> {
            if (event.getEntity() == victim && event instanceof SimulatedLivingDeathEvent) counts[2]++;
        };
        Consumer<LivingDropsEvent> drops = event -> {
            if (event.getEntity() != victim) return;
            helper.assertTrue(event.getSource() == source, "Loot lost damage attribution");
            counts[3] += event.getDrops().stream().filter(entity -> entity.getItem().is(Items.DIAMOND))
                    .mapToInt(entity -> entity.getItem().getCount()).sum();
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, true, LivingDeathEvent.class, death);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, later);
        NeoForge.EVENT_BUS.addListener(drops);
        try {
            boolean applied = DamageTypes.usesVerifiedTrueHealth(source)
                    ? SkillDamageUtil.applyVerifiedTrueHealth(victim, source, victim.getMaxHealth())
                    : EntityDeathService.completeLethalDamage(level, victim, source);
            helper.assertTrue(applied, "Player death was incomplete");
            EntityDeathService.completeLethalDamage(level, victim, source);
            helper.assertTrue(counts[0] == 0 && counts[1] == 1 && counts[2] == 1,
                    "Normal/simulated notification delivery differs: " + java.util.Arrays.toString(counts));
            helper.assertTrue(counts[3] == (keep ? 0 : 7), "Death loot was lost or duplicated");
            helper.assertTrue(victim.getInventory().countItem(Items.DIAMOND) == (keep ? 7 : 0),
                    "KEEP_INVENTORY was ignored");
            helper.assertTrue(victim.getStats().getValue(Stats.CUSTOM.get(Stats.DEATHS)) == 1,
                    "Player death statistics were lost or duplicated");
            helper.assertTrue(level.getScoreboard().getOrCreatePlayerScore(victim,
                            Objects.requireNonNull(level.getScoreboard().getObjective("lethal_deaths"))).get() == 1,
                    "Death-count scoreboard was lost or incremented twice");
            helper.assertTrue(owner.getStats().getValue(Stats.CUSTOM.get(Stats.PLAYER_KILLS)) == killsBefore + 1,
                    "Killer statistics were lost or duplicated");
            var packets = connection.packets.stream().filter(ClientboundPlayerCombatKillPacket.class::isInstance)
                    .map(ClientboundPlayerCombatKillPacket.class::cast).toList();
            helper.assertTrue(packets.size() == 1, "Player death packet was lost or duplicated");
            helper.assertTrue(!packets.getFirst().message().getString().isEmpty() == messages,
                    "SHOW_DEATH_MESSAGES was ignored");
            helper.assertTrue(victim.getLastDeathLocation().isPresent(), "Last death location was omitted");
            helper.assertTrue(!victim.connection.hasClientLoaded(), "Death omitted the client-unloaded handshake");
            victim.setHealth(20);
            helper.assertTrue(victim.getHealth() == 0 && victim.isDeadOrDying(), "Completed death was revived");
            var respawned = level.getServer().getPlayerList().respawn(victim, false, Entity.RemovalReason.KILLED);
            players.remove(victim);
            players.add(respawned);
            respawned.connection.markClientLoaded();
            helper.assertTrue(respawned.getHealth() > 0 && respawned.isAlive(), "Lethal state leaked into respawn");
            helper.assertTrue(respawned.getInventory().countItem(Items.DIAMOND) == (keep ? 7 : 0),
                    "Respawn lost retained inventory or duplicated dropped inventory");
        } finally {
            NeoForge.EVENT_BUS.unregister(death);
            NeoForge.EVENT_BUS.unregister(later);
            NeoForge.EVENT_BUS.unregister(drops);
        }
    }

    private static ServerPlayer player(GameTestHelper helper, List<ServerPlayer> players, RecordingConnection connection) {
        var level = helper.getLevel();
        var profile = new GameProfile(UUID.randomUUID(), "death-" + UUID.randomUUID().toString().substring(0, 8));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        new EmbeddedChannel(connection);
        net.neoforged.neoforge.network.registration.NetworkRegistry.configureMockConnection(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.connection.markClientLoaded();
        player.setGameMode(GameType.SURVIVAL);
        player.setNoGravity(true);
        player.setPos(helper.absoluteVec(new net.minecraft.world.phys.Vec3(4, 4, 4)));
        players.add(player);
        return player;
    }

    private static final class RecordingConnection extends Connection {
        private final List<Packet<?>> packets = new ArrayList<>();
        private RecordingConnection() { super(PacketFlow.SERVERBOUND); }
        @Override public boolean isMemoryConnection() { return true; }
        @Override public void send(@NonNull Packet<?> packet, ChannelFutureListener listener, boolean flush) {
            packets.add(packet);
            super.send(packet, listener, flush);
        }
    }

    private static final class BypassingZombie extends Zombie {
        private int calls;
        private BypassingZombie(Level level) { super(EntityTypes.ZOMBIE, level); }
        @Override public void die(@NonNull DamageSource source) { calls++; setHealth(20); }
    }

    private static final class DeathTest extends GameTestInstance {
        private static final MapCodec<DeathTest> CODEC = TestData.CODEC.xmap(DeathTest::new, DeathTest::info);
        private DeathTest(TestData<Holder<TestEnvironmentDefinition<?>>> info) { super(info); }
        @Override public void run(@NonNull GameTestHelper helper) { verify(helper); }
        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("Lethal death lifecycle"); }
    }
}
