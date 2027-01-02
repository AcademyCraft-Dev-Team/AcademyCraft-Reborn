package org.academy.sablecompat.mixins;

import org.academy.sablecompat.access.PhysicsStaffDragAccess;
import org.academy.internal.common.structure.sable.reflect.SableReflection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.content.physics_staff.PhysicsStaffServerHandler$DragSession", remap = false)
public abstract class MixinSablePhysicsStaffDragSession implements PhysicsStaffDragAccess {

    @Override public Object academy$staffSubLevel() { return SableReflection.readField(this, "subLevel"); }
}
