package org.academy.internal.server.ability;

import java.util.Comparator;
import java.util.HashSet;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.UUID;

public final class AbilitySoundCooldowns {
    private final int capacity;
    private final Set<Channel> activeChannels = new HashSet<>();
    private final PriorityQueue<Expiration> expirations =
            new PriorityQueue<>(Comparator.comparingLong(Expiration::tick));
    private long lastTick = Long.MIN_VALUE;

    public AbilitySoundCooldowns(int capacity) {
        this.capacity = capacity;
    }

    public synchronized boolean tryAcquire(UUID actorId, String channelKey, int cooldownTicks, long now) {
        if (cooldownTicks <= 0) return true;
        if (now < lastTick) {
            activeChannels.clear();
            expirations.clear();
        }
        lastTick = now;
        while (!expirations.isEmpty() && expirations.peek().tick() <= now) {
            activeChannels.remove(expirations.remove().channel());
        }

        var key = new Channel(actorId, channelKey);
        if (activeChannels.size() >= capacity || !activeChannels.add(key)) return false;
        expirations.add(new Expiration(key, now + cooldownTicks));
        return true;
    }

    private record Channel(UUID actorId, String key) {
    }

    private record Expiration(Channel channel, long tick) {
    }
}
