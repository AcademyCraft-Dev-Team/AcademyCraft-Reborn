package org.academy.internal.client.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.PlayLevelSoundEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.academy.AcademyCraft;
import org.academy.internal.client.structure.StructureInput;
import org.academy.internal.client.sublevel.SubLevelClientInteraction;
import org.academy.internal.client.sublevel.SubLevelClientState;
import org.academy.internal.common.network.SubLevelStatePacket;
import org.academy.internal.common.network.SubLevelViewVersion;
import org.academy.internal.common.structure.space.NativeStructureView;
import org.academy.internal.common.sublevel.PlotGeometry;
import org.academy.internal.common.sublevel.SubLevelId;
import org.academy.internal.common.sublevel.SubLevelInteractionSpace;
import org.academy.internal.common.sublevel.SubLevelServer;
import org.academy.nativebridge.physics.PhysicsPose;
import org.academy.nativebridge.physics.PhysicsQuaternion;
import org.academy.nativebridge.physics.PhysicsVector;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

public final class StructureUseRoundTrip {
    private final SubLevelId id = SubLevelId.random();
    private final AtomicInteger clientClicks = new AtomicInteger();
    private final AtomicInteger serverClicks = new AtomicInteger();
    private final AtomicInteger clientSounds = new AtomicInteger();
    private final AtomicInteger serverSounds = new AtomicInteger();
    private final Consumer<PlayerInteractEvent.RightClickBlock> click = event -> {
        if (SubLevelInteractionSpace.current() == null) return;
        var counter = event.getLevel().isClientSide() ? clientClicks : serverClicks;
        int index = counter.getAndIncrement();
        require(index < 2 && event.getHand() == InteractionHand.values()[index], "Unexpected hand " + event.getHand());
    };
    private final Consumer<PlayLevelSoundEvent.AtPosition> sound = event -> {
        if (event.getSound() != null && event.getSound().value() == SoundEvents.STONE.placeSound().orElseThrow().value())
            (event.getLevel().isClientSide() ? clientSounds : serverSounds).incrementAndGet();
    };
    private @Nullable SubLevelStatePacket snapshot;
    private ItemStack main = ItemStack.EMPTY;
    private ItemStack off = ItemStack.EMPTY;
    private boolean infinite;
    private Direction face = Direction.DOWN;
    private int ticks;
    private boolean done;

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    public boolean advance(Minecraft mc) {
        if (done) return true;
        var input = Objects.requireNonNull(StructureInput.capture(mc));
        var player = input.player();
        var server = Objects.requireNonNull(mc.getSingleplayerServer());
        var uuid = player.getUUID();
        if (snapshot == null) {
            var partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
            var center = player.getEyePosition(partial).add(player.getViewVector(partial).scale(3.25));
            var packet = server.submit(() -> create(Objects.requireNonNull(server.getPlayerList().getPlayer(uuid)), center)).join();
            snapshot = packet;
            SubLevelClientState.accept(packet);
            var hit = Objects.requireNonNull(SubLevelClientInteraction.hit(input), "Missing crosshair hit");
            require(hit.id().equals(id), "Wrong physical target");
            face = hit.face();
            long start = System.nanoTime();
            for (int i = 0; i < 1024; i++)
                require(SubLevelClientInteraction.hit(input) == hit, "Repeated input recast");
            long cached = System.nanoTime() - start;
            var from = player.getEyePosition(partial);
            var to = from.add(player.getViewVector(partial).scale(player.blockInteractionRange()));
            start = System.nanoTime();
            for (int i = 0; i < 1024; i++)
                require(SubLevelClientState.raycast(input.level(), from, to, partial) != null, "Repeated ray missed");
            long rays = System.nanoTime() - start;
            AcademyCraft.LOGGER.info("STRUCTURE_PICK_SAMPLE iterations=1024 cached_ns={} ray_ns={}", cached, rays);
            NeoForge.EVENT_BUS.addListener(click);
            NeoForge.EVENT_BUS.addListener(sound);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.STONE, 3));
            player.getAbilities().instabuild = false;
            mc.startUseItem();
            require(mc.rightClickDelay == 4 && player.getCurrentSwing() != null
                    && player.getCurrentSwing().hand() == InteractionHand.OFF_HAND
                    && player.getOffhandItem().getCount() == 2, "Offhand prediction or animation failed");
            return false;
        }
        var packet = snapshot;
        if (++ticks < 2 || ticks < 60 && serverClicks.get() < 2) return false;
        try {
            var remaining = server.submit(() -> finish(Objects.requireNonNull(server.getPlayerList().getPlayer(uuid)))).join();
            require(clientClicks.get() == 2 && serverClicks.get() == 2 && remaining == 2,
                    "Round trip clicks=" + clientClicks + "/" + serverClicks + " remaining=" + remaining);
            require(clientSounds.get() == 1 && serverSounds.get() == 1, "Place sounds=" + clientSounds + "/" + serverSounds);
            AcademyCraft.LOGGER.info("STRUCTURE_ROUND_TRIP_PASSED clicks={}/{} sounds={}/{} hand={} remaining={} ticks={}",
                    clientClicks, serverClicks, clientSounds, serverSounds, InteractionHand.OFF_HAND, remaining, ticks);
        } finally {
            NeoForge.EVENT_BUS.unregister(click);
            NeoForge.EVENT_BUS.unregister(sound);
            player.setItemInHand(InteractionHand.MAIN_HAND, main.copy());
            player.setItemInHand(InteractionHand.OFF_HAND, off.copy());
            player.getAbilities().instabuild = infinite;
            SubLevelClientState.accept(new SubLevelStatePacket(packet.dimension(), id, packet.plot(), packet.pose(),
                    List.of(), NativeStructureView.EMPTY, true, false));
            done = true;
        }
        return true;
    }

    private SubLevelStatePacket create(ServerPlayer player, Vec3 center) {
        var runtime = SubLevelServer.runtime(player.level()).orElseThrow();
        var storage = runtime.storage();
        var lease = storage.allocate().orElseThrow();
        var bounds = new AABB(BlockPos.ZERO);
        storage.setBlock(lease.plot(), BlockPos.ZERO, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        var origin = center.add(-.5, -.5, .5);
        var pose = new PhysicsPose(new PhysicsVector(origin.x, origin.y, origin.z),
                new PhysicsQuaternion(0, Math.sqrt(.5), 0, Math.sqrt(.5)));
        var body = runtime.createInLease(id, lease, bounds, pose, PlotGeometry.capture(storage, lease.plot(), bounds).boxes());
        main = player.getMainHandItem();
        off = player.getOffhandItem();
        infinite = player.getAbilities().instabuild;
        player.getAbilities().instabuild = false;
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.STONE, 3));
        return new SubLevelStatePacket(player.level().dimension().identifier(), id, body.plot(), body.pose(),
                runtime.localCollisionBoxes(id), runtime.view(id), false, true, SubLevelViewVersion.of(body));
    }

    private int finish(ServerPlayer player) {
        var runtime = SubLevelServer.runtime(player.level()).orElseThrow();
        var body = runtime.get(id).orElseThrow();
        var storage = runtime.storage();
        var target = BlockPos.ZERO.relative(face);
        try {
            require(storage.blockState(body.plot(), target).is(Blocks.STONE), "Server missed face " + face + " clicks=" + serverClicks);
            return player.getOffhandItem().getCount();
        } finally {
            player.setItemInHand(InteractionHand.MAIN_HAND, main);
            player.setItemInHand(InteractionHand.OFF_HAND, off);
            player.getAbilities().instabuild = infinite;
            if (storage.resident(body.plot(), target))
                storage.setBlock(body.plot(), target, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            storage.setBlock(body.plot(), BlockPos.ZERO, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            runtime.remove(id);
        }
    }
}
