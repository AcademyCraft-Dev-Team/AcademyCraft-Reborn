package org.academy.api.client.render.gpu;

import java.util.HashMap;
import java.util.Map;
import java.util.OptionalDouble;

public final class SamplerCache implements AutoCloseable {
    private record Key(AddressMode u, AddressMode v, FilterMode min, FilterMode mag, boolean mipmap) {}

    private final Map<Key, GpuSampler> samplers = new HashMap<>();

    public GpuSampler getClampToEdge(FilterMode filter) {
        return getClampToEdge(filter, false);
    }

    public GpuSampler getClampToEdge(FilterMode filter, boolean mipmap) {
        return get(AddressMode.CLAMP_TO_EDGE, filter, mipmap);
    }

    public GpuSampler getRepeat(FilterMode filter) {
        return getRepeat(filter, false);
    }

    public GpuSampler getRepeat(FilterMode filter, boolean mipmap) {
        return get(AddressMode.REPEAT, filter, mipmap);
    }

    private GpuSampler get(AddressMode address, FilterMode filter, boolean mipmap) {
        return getSampler(address, address, filter, filter, mipmap);
    }

    public GpuSampler getSampler(AddressMode u, AddressMode v, FilterMode min, FilterMode mag, boolean mipmap) {
        return samplers.computeIfAbsent(new Key(u, v, min, mag, mipmap), key ->
                new GpuSampler(u, v, min, mag, mipmap ? OptionalDouble.of(1000) : OptionalDouble.empty()));
    }

    @Override
    public void close() {
        samplers.values().forEach(GpuSampler::close);
        samplers.clear();
    }
}
