package org.academy.api.client.render.gpu;

public record GpuBufferSlice(GpuBuffer buffer, long offset, long length) {
    public GpuBufferSlice {
        if (offset < 0 || length < 0 || offset > buffer.size() - length) {
            throw new IndexOutOfBoundsException("Buffer slice " + offset + " + " + length + " exceeds " + buffer.size());
        }
    }

    public GpuBufferSlice slice(long start, long size) {
        if (start < 0 || size < 0 || start > length - size) throw new IndexOutOfBoundsException();
        return new GpuBufferSlice(buffer, offset + start, size);
    }

    public GpuBuffer.MappedView map(boolean read, boolean write) {
        return buffer.map(offset, length, read, write);
    }
}
