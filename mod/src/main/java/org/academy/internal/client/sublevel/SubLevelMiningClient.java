package org.academy.internal.client.sublevel;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.internal.common.network.SubLevelMiningProgressPacket;
import org.academy.internal.common.structure.space.NativeStructureView;
import org.academy.internal.common.sublevel.SubLevelId;
import org.jspecify.annotations.Nullable;
import org.misaka.api.client.network.ClientReceiveContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

@EventBusSubscriber(Dist.CLIENT)
public final class SubLevelMiningClient {
    private static final int MAX_ENTRIES = 512;
    private static final long VISUAL_TTL = 100L;
    private static final Map<Key, Entry> ENTRIES = new HashMap<>();
    private static long ticks;

    private SubLevelMiningClient() {
    }

    @SubscribeEvent
    public static void beginTick(ClientTickEvent.Pre ignored) {
        ticks++;
        if (ticks % 20 == 0) purge();
    }

    static void clear() {
        ENTRIES.clear();
    }

    public static void accept(SubLevelMiningProgressPacket packet, ClientReceiveContext received) {
        var minecraft = Minecraft.getInstance();
        if (minecraft.getConnection() == null || received.listener() != minecraft.getConnection()) return;
        if (packet.id() == null) {
            SubLevelClientInteraction.accept(packet);
            return;
        }
        var key = new Key(packet.actorEntityId(), packet.requestId(), packet.id(), packet.local());
        var entry = ENTRIES.get(key);
        if (entry != null && packet.sequence() <= entry.sequence) return;
        SubLevelClientInteraction.accept(packet);
        if (entry == null) {
            if (ENTRIES.size() >= MAX_ENTRIES) return;
            entry = new Entry();
            ENTRIES.put(key, entry);
        }
        entry.sequence = packet.sequence();
        entry.stage = packet.stage();
        entry.updatedTick = ticks;
    }

    public static Map<BlockPos, Integer> cracks(@Nullable SubLevelId id, @Nullable NativeStructureView view) {
        var result = new HashMap<BlockPos, Integer>();
        if (id == null || view == null) return result;
        for (var entry : ENTRIES.entrySet()) {
            var key = entry.getKey();
            if (!key.id.equals(id)) continue;
            var value = entry.getValue();
            if (value.stage < 0 || value.stage > 9) continue;
            if (ticks - value.updatedTick > VISUAL_TTL) continue;
            if (view.getBlockState(key.local).isAir()) continue;
            var player = Minecraft.getInstance().player;
            int stage = player != null && key.actor == player.getId()
                    ? Math.max(value.stage, SubLevelClientInteraction.predictedStage(id, key.local)) : value.stage;
            result.merge(key.local, stage, Math::max);
        }
        return result;
    }

    private static void purge() {
        var expired = new ArrayList<Key>();
        for (var entry : ENTRIES.entrySet()) {
            if (ticks - entry.getValue().updatedTick > VISUAL_TTL) expired.add(entry.getKey());
        }
        for (var key : expired) ENTRIES.remove(key);
    }

    private record Key(int actor, long requestId, SubLevelId id, BlockPos local) {
    }

    private static final class Entry {
        private long sequence = -1;
        private int stage = -1;
        private long updatedTick;
    }
}
