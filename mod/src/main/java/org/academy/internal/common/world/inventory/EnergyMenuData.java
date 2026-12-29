package org.academy.internal.common.world.inventory;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.academy.api.common.wireless.WirelessUser;
import org.academy.internal.common.world.level.block.entity.EnergyRate;
import org.academy.internal.common.world.level.block.entity.SolarGenBlockEntity;
import org.academy.internal.common.world.level.block.entity.WindGenBaseBlockEntity;
import org.academy.internal.common.world.level.block.entity.WirelessNodeBlockEntity;

public final class EnergyMenuData extends SimpleContainerData {
    private static final int INPUT = 0;
    private static final int OUTPUT = 2;
    private static final int FULL = 4;
    private static final int STORED = 5;
    private static final int EDITABLE = 7;
    private final Container source;
    private long nextSample;

    EnergyMenuData(Container source) {
        super(8);
        this.source = source;
        sample();
    }

    void sample() {
        if (!(source instanceof BlockEntity entity) || !(entity.getLevel() instanceof ServerLevel level)) return;
        long tick = level.getGameTime();
        if (tick < nextSample) return;
        nextSample = tick + 5;
        if (source instanceof WirelessUser device) setTotal(STORED, device.getEnergyStored());
        if (source instanceof WirelessNodeBlockEntity node) {
            setTotal(INPUT, node.inputRate.total(tick));
            setTotal(OUTPUT, node.outputRate.total(tick));
        } else if (source instanceof SolarGenBlockEntity solar) {
            sampleGeneration(solar.generation, tick);
        } else if (source instanceof WindGenBaseBlockEntity wind) {
            sampleGeneration(wind.generation, tick);
        }
    }

    private void sampleGeneration(EnergyRate rate, long tick) {
        setTotal(INPUT, rate.total(tick));
        set(FULL, rate.storageFull() ? 1 : 0);
    }

    // Vanilla menu data may travel as signed shorts.
    private void setTotal(int index, int total) {
        set(index, total & 0xFFFF);
        set(index + 1, total >>> 16);
    }

    private int total(int index) {
        return (get(index) & 0xFFFF) | (get(index + 1) << 16);
    }

    void setEditable(boolean editable) {
        set(EDITABLE, editable ? 1 : 0);
    }

    boolean canEditFaces() {
        return get(EDITABLE) != 0;
    }

    public int stored() {
        return total(STORED);
    }

    public int inputTotal() {
        return total(INPUT);
    }

    public int outputTotal() {
        return total(OUTPUT);
    }

    public boolean storageFull() {
        return get(FULL) != 0;
    }
}
