package org.academy.internal.common.ability.teleport.chunk;

public final class ChunkLeapCost {
    public static final int BASE = 100;
    public static final int PER_CHUNK = 4;
    public static final int PER_ENTITY = 30;
    public static final int ENTITY_TELEPORT = 30;

    private ChunkLeapCost() {
    }

    public static int forSwap(long chunkCount, long entityCount) {
        var chunks = Math.max(0L, chunkCount);
        var entities = Math.max(0L, entityCount);
        var chunkCost = saturatingMultiply(chunks, PER_CHUNK);
        var entityCost = saturatingMultiply(entities, PER_ENTITY);
        var total = (long) chunkCost + entityCost;
        return (int) Math.min(Integer.MAX_VALUE, BASE + total);
    }

    public static int forEntityTeleport() {
        return ENTITY_TELEPORT;
    }

    private static long saturatingMultiply(long value, long factor) {
        if (value != 0 && Long.MAX_VALUE / value < factor) return Integer.MAX_VALUE;
        var product = value * factor;
        return Math.min(Integer.MAX_VALUE, product == 0L ? 0L : product);
    }
}
