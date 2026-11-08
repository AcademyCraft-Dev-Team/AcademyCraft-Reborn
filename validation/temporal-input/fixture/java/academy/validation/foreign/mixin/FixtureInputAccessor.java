package academy.validation.foreign.mixin;

import net.minecraft.client.player.ClientInput;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ClientInput.class)
public interface FixtureInputAccessor {
    @Accessor("moveVector") void fixture$moveVector(Vec2 vector);
}
