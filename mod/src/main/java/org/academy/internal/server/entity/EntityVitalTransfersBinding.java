package org.academy.internal.server.entity;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.server.entity.EntityVitalTransfers;
import org.academy.api.server.entity.EntityVitalTransfers.Scope;

public final class EntityVitalTransfersBinding implements EntityVitalTransfers.Provider {
    @Override
    public Scope begin(LivingEntity subject, ServerLevel destination) {
        return EntityVitalTransferRuntime.begin(subject, destination);
    }
}
