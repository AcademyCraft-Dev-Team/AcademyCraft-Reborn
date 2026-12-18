package org.academy.internal.server.entity;

import org.academy.api.server.entity.EntityVitalTransfers;
import org.academy.api.server.entity.EntityVitalTransfers.*;
import org.academy.api.server.entity.*;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import org.academy.internal.server.entity.EntityVitalTransferRuntime;

public final class EntityVitalTransfersBinding implements EntityVitalTransfers.Provider {
    @Override
    public Scope begin(LivingEntity subject, ServerLevel destination) {
        return EntityVitalTransferRuntime.begin(subject, destination);
    }
}
