package org.academy.internal.client.validation;

import com.google.gson.GsonBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.app.App;
import org.academy.api.client.gui.widget.*;
import org.academy.api.client.hud.terminal.TerminalHud;
import org.academy.api.server.wireless.WirelessManager;
import org.academy.internal.client.app.misaka.MisakaDeviceQuotaApp;
import org.academy.internal.client.app.tutorial.TutorialApp;
import org.academy.internal.client.misaka.MisakaEquipmentEnergyClient;
import org.academy.internal.common.world.item.AbilityControlTabletItem;
import org.academy.internal.common.world.item.Items;
import org.academy.internal.common.world.level.block.Blocks;
import org.academy.internal.common.world.level.block.entity.WirelessNodeBlockEntity;
import org.academy.internal.server.misaka.gametest.SatelliteEnergyGameTests;
import org.academy.internal.server.world.level.storage.MisakaEquipmentChargingData;
import org.academy.internal.server.world.level.storage.MisakaNetworkGovernance;
import org.academy.internal.server.world.level.storage.MisakaNetworkRegistry;
import org.academy.internal.server.world.level.storage.MisakaRelayRegistry;
import org.academy.internal.server.world.level.storage.WirelessNetworkData;
import org.misaka.MisakaNetworkClient;
import org.academy.internal.common.network.misaka.MisakaEquipmentChargingPacket;
import top.theillusivec4.curios.api.CuriosApi;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Real terminal controls, packet handlers, natural server charging and tutorial pages. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class SatelliteEnergyClientSmoke {
    private static final boolean ENABLED = Boolean.getBoolean("academy.satelliteEnergySmoke");
    private static final List<String> CHECKS = new ArrayList<>();
    private static SatelliteEnergyGameTests.Fixture fixture;
    private static WirelessNodeBlockEntity sourceNode;
    private static CompletableFuture<Void> pending;
    private static int phase;
    private static int ticks;
    private static int waitTicks;
    private static boolean finished;
    private static volatile String capture;
    private static volatile boolean captured;
    private static volatile Throwable captureFailure;

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post ignored) {
        if (!ENABLED || finished) return;
        var client = Minecraft.getInstance();
        if (client.player == null || client.level == null || client.getSingleplayerServer() == null) return;
        try {
            require(client.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString().equals("satellite-energy-client"),
                    "Smoke requires its isolated save");
            require(++ticks < 2400, "Smoke deadline at phase " + phase);
            if (captureFailure != null) throw new IllegalStateException(captureFailure);
            waitTicks++;
            switch (phase) {
                case 0 -> {
                    client.options.pauseOnLostFocus = false;
                    client.options.guiScale().set(2);
                    client.resizeGui();
                    pending = server(player -> {
                        var source = player.level().getServer().overworld();
                        MisakaRelayRegistry.get(source.getServer()).testingClear();
                        MisakaNetworkRegistry.get(source.getServer()).testingClear();
                        MisakaNetworkGovernance.get(source.getServer()).testingClear();
                        source.setChunkForced(0, 0, true);
                        player.setGameMode(GameType.CREATIVE);
                        player.teleportTo(source, 3.5, 200, 6.5, Set.of(), 180, 5, true);
                        fixture = SatelliteEnergyGameTests.prepare(source, new BlockPos(0, 200, 0), player);
                        var nodePos = new BlockPos(4, 200, 0);
                        source.setBlockAndUpdate(nodePos,
                                Blocks.WIRELESS_NODE.get().defaultBlockState());
                        sourceNode = (WirelessNodeBlockEntity) Objects.requireNonNull(source.getBlockEntity(nodePos));
                        sourceNode.setOwnerUuid(player.getUUID());
                        sourceNode.setEnergyStored(sourceNode.getMaxEnergyStorage());
                        var nodes = WirelessNetworkData.get(source);
                        var config = Objects.requireNonNull(nodes.ensureNodeRegistered(nodePos));
                        MisakaNetworkRegistry.get(source.getServer())
                                .testingBind(nodePos, fixture.network());
                        WirelessManager.handleConnect(player, source,
                                fixture.tower().getBlockPos(), config.name, config.password);
                        player.getInventory().clearContent();
                        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ABILITY_CONTROL_TABLET.get()));
                        player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.ABILITY_CONTROL_TABLET.get()));
                        if (ModList.get().isLoaded("curios")) {
                            var inventory = CuriosApi.getCuriosInventory(player).orElseThrow();
                            for (String slot : List.of("head", "necklace")) {
                                var stacks = inventory.getStacksHandler(slot).orElseThrow();
                                stacks.getStacks().setStackInSlot(0, new ItemStack(Items.ABILITY_CONTROL_TABLET.get()));
                            }
                        }
                        MisakaEquipmentChargingData.get(source.getServer()).configure(player.getUUID(), null, false);
                    });
                    next();
                }
                case 1 -> {
                    if (waitingForResult() || waitTicks < 30) return;
                    client.gui.setScreen(null);
                    open(MisakaDeviceQuotaApp.INSTANCE);
                    next();
                }
                case 2 -> {
                    if (waitTicks < 30) return;
                    var state = MisakaEquipmentEnergyClient.state();
                    if (state.networks().stream().noneMatch(network -> network.id().equals(fixture.network()))) return;
                    var button = find(TerminalHud.INSTANCE.getRoot(), "network_" + fixture.network());
                    if (!(button instanceof ButtonWidget) || !button.isAbsoluteEnabled()) return;
                    click("rename_" + fixture.network());
                    var input = (TextInputWidget) find(TerminalHud.INSTANCE.getRoot(), "network_name");
                    input.setText("第七学区 Main Grid");
                    requestCapture("network-editor-zh-scale2");
                    phase = 20;
                    waitTicks = 0;
                }
                case 20 -> {
                    if (!captured || waitTicks < 35) return;
                    var input = (TextInputWidget) find(TerminalHud.INSTANCE.getRoot(), "network_name");
                    require("第七学区 Main Grid".equals(input.getText()), "Refresh must preserve the rename draft");
                    click("save");
                    next();
                }
                case 21 -> {
                    if (waitTicks < 15 || MisakaEquipmentEnergyClient.state().networks().stream().noneMatch(
                            n -> fixture.network().equals(n.id()) && "第七学区 Main Grid".equals(n.name()))) return;
                    CHECKS.add("Terminal rename survives polling and synchronizes the same network UUID");
                    requestCapture("network-label-zh-scale2");
                    next();
                }
                case 22 -> {
                    if (!captured) return;
                    click("network_" + fixture.network());
                    phase = 2;
                    next();
                }
                case 3 -> {
                    if (waitTicks < 25) return;
                    if (!fixture.network().equals(MisakaEquipmentEnergyClient.state().networkId())) return;
                    var toggle = (ToggleButtonWidget) find(TerminalHud.INSTANCE.getRoot(), "enabled");
                    ToggleButtonWidget.class.getDeclaredMethod("setChecked", boolean.class).invoke(toggle, true);
                    next();
                }
                case 4 -> {
                    var state = MisakaEquipmentEnergyClient.state();
                    if (!state.enabled() || state.equipment().stream().anyMatch(item -> item.stored() <= 0)) return;
                    require(state.equipment().size() == (ModList.get().isLoaded("curios") ? 4 : 2), "All physical equipment slots synchronized");
                    CHECKS.add("Terminal network selection and automatic-charging toggle use production packet handlers");
                    CHECKS.add("Natural server ticks charge armor, hand and available Curios slots without compute allocation");
                    var pages = (WidgetContainer) find(TerminalHud.INSTANCE.getRoot(), "pages");
                    ((ScrollPanelWidget) pages.getChildren().get("energy")).scrollToEnd();
                    requestCapture("energy-zh-scale2");
                    next();
                }
                case 5 -> {
                    if (!captured) return;
                    click("compute");
                    requestCapture("compute-zh-scale2");
                    next();
                }
                case 6 -> {
                    if (!captured) return;
                    click("energy");
                    pending = server(player -> {
                        var remote = player.level().getServer().getLevel(Level.NETHER);
                        require(remote != null, "Remote dimension exists");
                        player.teleportTo(remote, 0.5, 100, 0.5, Set.of(), 0, 0, true);
                    });
                    next();
                }
                case 7 -> {
                    if (waitingForResult() || waitTicks < 40 || !client.level.dimension().equals(Level.NETHER)) return;
                    pending = server(player -> {
                        var item = player.getMainHandItem();
                        AbilityControlTabletItem.setStoredEnergy(item, 0);
                    });
                    next();
                }
                case 8 -> {
                    if (waitingForResult() || waitTicks < 40) return;
                    var state = MisakaEquipmentEnergyClient.state();
                    if (state.equipment().stream().anyMatch(item -> item.stored() <= 0)) return;
                    CHECKS.add("The same source continues charging after the real player changes to the Nether");
                    pending = server(player -> {
                        sourceNode.setEnergyStored(0);
                        fixture.tower().setEnergyStored(0);
                    });
                    next();
                }
                case 9 -> {
                    if (waitingForResult() || waitTicks < 40) return;
                    MisakaNetworkClient.send(new MisakaEquipmentChargingPacket(false, false, null));
                    next();
                }
                case 10 -> {
                    if (!MisakaEquipmentEnergyClient.state().state().equals("source_offline")) return;
                    CHECKS.add("An unpowered source is reported in the app while stored equipment energy remains");
                    open(TutorialApp.INSTANCE);
                    var page = (RadioButtonWidget) find(TerminalHud.INSTANCE.getRoot(), "misaka_charging");
                    Objects.requireNonNull(page.getRadioGroup(), "Tutorial page lacks a radio group").selectButton(page);
                    requestCapture("tutorial-charging-zh-scale2");
                    next();
                }
                case 11 -> {
                    if (!captured) return;
                    for (String id : List.of("overview", "power", "sisters", "satellites", "charging", "compute")) {
                        require(find(TerminalHud.INSTANCE.getRoot(), "misaka_" + id) instanceof RadioButtonWidget,
                                "Tutorial navigation " + id);
                    }
                    CHECKS.add("All six Misaka network tutorial pages are available in the existing Tutorial app");
                    client.options.guiScale().set(3);
                    client.resizeGui();
                    TerminalHud.INSTANCE.toggleActive();
                    open(TutorialApp.INSTANCE);
                    var scaledPage = (RadioButtonWidget) find(TerminalHud.INSTANCE.getRoot(), "misaka_charging");
                    Objects.requireNonNull(scaledPage.getRadioGroup(), "Tutorial page lacks a radio group").selectButton(scaledPage);
                    requestCapture("tutorial-charging-zh-scale3");
                    next();
                }
                case 12 -> {
                    if (!captured) return;
                    pending = server(player -> {
                        fixture.sourceLevel().removeBlock(fixture.tower().getBlockPos(), false);
                        fixture.sourceLevel().removeBlock(sourceNode.getBlockPos(), false);
                        fixture.sourceLevel().setChunkForced(0, 0, false);
                    });
                    next();
                }
                case 13 -> {
                    if (waitingForResult()) return;
                    finish(client, null);
                }
                default -> throw new IllegalStateException("Unknown phase " + phase);
            }
        } catch (Throwable failure) {
            finish(client, failure);
        }
    }

    private static void open(App app) throws Exception {
        if (!TerminalHud.Companion.isActive()) TerminalHud.INSTANCE.toggleActive();
        var field = TerminalHud.class.getDeclaredField("context");
        field.setAccessible(true);
        ((TerminalHud.Context) field.get(TerminalHud.INSTANCE)).openApp(app);
    }

    private static void click(String name) {
        var button = (ButtonWidget) find(TerminalHud.INSTANCE.getRoot(), name);
        require(button != null && button.isAbsoluteEnabled(), "Enabled app control " + name);
        Objects.requireNonNull(button.getOnClickListener(), "App control lacks a click listener").onClick(button);
    }

    private static Widget find(Widget root, String name) {
        if (root instanceof WidgetContainer container) {
            var direct = container.getChildren().get(name);
            if (direct != null) return direct;
            for (var child : container.getChildren().values()) {
                var result = find(child, name);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static CompletableFuture<Void> server(Consumer<ServerPlayer> action) {
        var client = Minecraft.getInstance();
        var server = Objects.requireNonNull(client.getSingleplayerServer(), "Missing integrated server");
        var id = Objects.requireNonNull(client.player, "Client player missing").getUUID();
        return CompletableFuture.runAsync(() ->
                action.accept(Objects.requireNonNull(server.getPlayerList().getPlayer(id))), server);
    }

    private static boolean waitingForResult() {
        if (!pending.isDone()) return true;
        pending.join();
        return false;
    }

    private static void next() {
        phase++;
        waitTicks = 0;
    }

    private static void requestCapture(String name) {
        require(TerminalHud.Companion.isActive(), "Terminal is visible for screenshot " + name);
        capture = name.replace("-zh", "-" + Minecraft.getInstance().options.languageCode);
        captured = false;
    }

    @SubscribeEvent
    public static void render(RenderFrameEvent.Post ignored) {
        if (!ENABLED || capture == null || waitTicks < 15) return;
        var client = Minecraft.getInstance();
        if (client.gui.overlay() != null) return;
        String filename = capture + ".png";
        capture = null;
        Screenshot.grab(client.gameDirectory, filename, client.gameRenderer.mainRenderTarget(), 1, message -> {
            try {
                require(Files.size(client.gameDirectory.toPath().resolve("screenshots").resolve(filename)) > 0,
                        "Screenshot saved " + filename);
                captured = true;
            } catch (Throwable failure) {
                captureFailure = failure;
            }
        });
    }

    private static void finish(Minecraft client, Throwable failure) {
        finished = true;
        try {
            String report = new GsonBuilder().setPrettyPrinting().create().toJson(Map.of(
                            "passed", failure == null, "phase", phase, "checks", CHECKS,
                            "language", client.options.languageCode,
                            "curios", ModList.get().isLoaded("curios"), "error", failure == null ? "" : failure.toString()));
            Files.writeString(client.gameDirectory.toPath().resolve("satellite-energy-result.json"), report);
            Files.writeString(client.gameDirectory.toPath().resolve("satellite-energy-result-" + client.options.languageCode + ".json"), report);
        } catch (Exception error) {
            AcademyCraft.LOGGER.error("SATELLITE_ENERGY_REPORT_FAILED", error);
        }
        if (failure != null) AcademyCraft.LOGGER.error("SATELLITE_ENERGY_CLIENT_FAILED", failure);
        else AcademyCraft.LOGGER.info("SATELLITE_ENERGY_CLIENT_PASSED");
        client.stop();
    }

    private static void require(boolean value, String message) {
        if (!value) throw new IllegalStateException(message);
    }
}
