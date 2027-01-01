package org.academy.internal.client.validation;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.lifecycle.ClientStartedEvent;
import net.neoforged.neoforge.common.NeoForge;

@EventBusSubscriber(Dist.CLIENT)
public final class ClientSmokeLauncher {
    private ClientSmokeLauncher() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void start(ClientStartedEvent ignored) {
        var scenario = System.getProperty("academy.uiSmoke", "");
        switch (scenario) {
            case "choices" -> NeoForge.EVENT_BUS.register(new ChoicesClientSmoke());
            case "cover" -> NeoForge.EVENT_BUS.register(new CoverClientSmoke());
            case "wheel" -> NeoForge.EVENT_BUS.register(new WheelClientSmoke());
            case "sample", "strikes", "scroll" -> NeoForge.EVENT_BUS.register(new UiSampleClientSmoke(scenario));
            case "inventory" -> NeoForge.EVENT_BUS.register(new InventoryClientSmoke());
            case "avatar" -> NeoForge.EVENT_BUS.register(new AvatarClientSmoke());
            case "reload" -> NeoForge.EVENT_BUS.register(new ReloadClientSmoke());
            case "upload" -> NeoForge.EVENT_BUS.register(new UploadClientSmoke());
            case "vfx" -> NeoForge.EVENT_BUS.register(new VfxClientSmoke());
            case "vfx-world" -> NeoForge.EVENT_BUS.register(new VfxWorldClientSmoke());
            case "structure-lighting" -> NeoForge.EVENT_BUS.register(new StructureLightingClientSmoke());
            case "network" -> NeoForge.EVENT_BUS.register(new NetworkClientSmoke());
            case "text" -> NeoForge.EVENT_BUS.register(new TextClientSmoke());
            case "glyphs" -> NeoForge.EVENT_BUS.register(new GlyphClientSmoke());
            case "screen" -> NeoForge.EVENT_BUS.register(new ScreenLayerClientSmoke());
            case "pixels" -> NeoForge.EVENT_BUS.register(new SkillRecipeClientSmoke());
            case "terminal" -> NeoForge.EVENT_BUS.register(new TerminalOpeningClientSmoke());
            case "hud" -> NeoForge.EVENT_BUS.register(new HudClientSmoke());
        }
    }
}
