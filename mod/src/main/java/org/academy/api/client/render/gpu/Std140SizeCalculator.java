package org.academy.api.client.render.gpu;

public final class Std140SizeCalculator {
    private int size;

    private Std140SizeCalculator add(int alignment, int bytes) {
        size = align(size, alignment) + bytes;
        return this;
    }

    static int align(int value, int alignment) {
        return (value + alignment - 1) & -alignment;
    }

    public Std140SizeCalculator putInt() { return add(4, 4); }
    public Std140SizeCalculator putFloat() { return add(4, 4); }
    public Std140SizeCalculator putVec2() { return add(8, 8); }
    public Std140SizeCalculator putVec3() { return add(16, 12); }
    public Std140SizeCalculator putVec4() { return add(16, 16); }
    public Std140SizeCalculator putMat4f() { return add(16, 64); }

    public int get() {
        return align(size, 16);
    }
}
