package academy.validation.foreign;

import academy.validation.foreign.mixin.FixtureInputAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.api.client.input.InputSystem;

@EventBusSubscriber(modid = TemporalFixtureMod.ID, value = Dist.CLIENT)
public final class ForeignInputEventWriter {
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if (!TemporalFixtureMod.attacking) return;
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        writeInput(player.input);
        lockBindings();
    }

    public static void lockBindings() {
        for (var binding : InputSystem.getKeyBindings()) {
            if (InputSystem.isKeyBindingEnabled(binding.name())) {
                InputSystem.setKeyBindingEnabled(binding.name(), false);
            }
        }
    }

    public static void writeInput(net.minecraft.client.player.ClientInput input) {
        TemporalFixtureMod.inputAttempts++;
        input.keyPresses = Input.EMPTY;
        ((FixtureInputAccessor) input).fixture$moveVector(Vec2.ZERO);
    }
}
