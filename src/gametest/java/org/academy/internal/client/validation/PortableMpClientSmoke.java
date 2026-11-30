package org.academy.internal.client.validation;

import com.google.gson.GsonBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.gui.widget.RadioButtonWidget;
import org.academy.api.client.gui.widget.Widget;
import org.academy.api.client.gui.widget.WidgetContainer;
import org.academy.api.client.hud.terminal.TerminalHud;
import org.academy.api.common.ability.AbilityResourceItem;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.data.AbilityData;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.client.app.tutorial.TutorialApp;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.world.item.Items;
import org.academy.internal.common.world.item.ResourceContainerItem;
import org.academy.internal.server.ability.AeromanipResourceManager;
import top.theillusivec4.curios.api.CuriosApi;

import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Real client right-use charging, Curios ordering, MP HUD synchronization and handbook pages. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class PortableMpClientSmoke {
    private static final boolean ENABLED = Boolean.getBoolean("academy.portableMpSmoke");
    private static final List<String> CHECKS = new ArrayList<>();
    private static CompletableFuture<Void> pending = CompletableFuture.completedFuture(null);
    private static AeromanipResourceManager.UsageLease airLease;
    private static int phase;
    private static int ticks;
    private static int waited;
    private static boolean finished;
    private static volatile String capture;
    private static volatile boolean captured;
    private static volatile Throwable captureError;

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!ENABLED || finished) return;
        var client = Minecraft.getInstance();
        if (client.player == null || client.level == null || client.getSingleplayerServer() == null) return;
        try {
            require(client.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString()
                    .equals("portable-mp-client"), "An isolated portable-MP world is required");
            require(++ticks < 1800, "Portable MP client deadline, phase " + phase);
            if (captureError != null) throw new IllegalStateException(captureError);
            waited++;
            switch (phase) {
                case 0 -> {
                    client.options.pauseOnLostFocus = false;
                    client.options.guiScale().set(2);
                    client.resizeGui();
                    pending = server(player -> {
                        var level = player.level().getServer().overworld();
                        player.setGameMode(GameType.SURVIVAL);
                        player.setNoGravity(false);
                        player.teleportTo(level, 8.5, 200, 8.5, Set.of(), 0, 0, true);
                        player.setHealth(player.getMaxHealth());
                        for (int x = 5; x <= 12; x++) for (int z = 5; z <= 12; z++) {
                            level.setBlockAndUpdate(new BlockPos(x, 199, z), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                            for (int y = 200; y <= 203; y++) level.setBlockAndUpdate(new BlockPos(x, y, z),
                                    net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                        }
                        clearEquipment(player);
                        var system = AbilitySystemServer.getSystem(player);
                        system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.AEROMANIP.get());
                        system.setPlayerLevel(player.getUUID(), 5);
                        system.setPlayerMaxCP(player.getUUID(), 1000);
                        learnAndEnable(player, Skills.LAMINAR_CUTTER.get());
                        system.getAeromanipResourceManager().onPlayerLogin(player);
                        system.setPlayerCurrMP(player.getUUID(), 0);
                        resetCp(player);
                        airLease = system.getAeromanipResourceManager().beginUse(player);
                        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COMPRESSED_AIR_CANISTER.get()));
                        player.getInventory().setItem(2, filled(Items.COMPRESSED_AIR_CANISTER.get(), 30));
                        player.getInventory().setItem(5, filled(Items.IRON_SAND_UNIT.get(), 200));
                        charm(player, filled(Items.COMPRESSED_AIR_CANISTER.get(), 50));
                        system.schedulePlayerSync(player.getUUID(), org.academy.api.common.ability.SyncTypes.CP_DATA);
                    });
                    next();
                }
                case 1 -> {
                    if (!ready() || waited < 30 || AbilitySystemClient.getCategory() != AbilityCategories.AEROMANIP.get()) return;
                    close(80, AbilitySystemClient.getCurrMP(), "Air MP HUD includes backpack and charm reserves");
                    close(128 + 3 * ResourceContainerItem.CAPACITY, AbilitySystemClient.getMaxMP(),
                            "The HUD includes three separate canister capacities");
                    beginUse(client);
                    next();
                }
                case 2 -> {
                    if (waited < 330) return;
                    endUse(client);
                    pending = server(player -> close(ResourceContainerItem.CAPACITY, stored(player.getMainHandItem()),
                            "Holding normal use for about 16 seconds fills the canister"));
                    requestCapture("portable-air-filled-scale2");
                    next();
                }
                case 3 -> {
                    if (!ready() || !captured) return;
                    pending = server(player -> {
                        var system = AbilitySystemServer.getSystem(player);
                        double cost = stored(player.getMainHandItem()) + 30 + 10;
                        require(system.castContinuousCpAndMpIfPossible(player, Skills.LAMINAR_CUTTER.get(),
                                _ -> 0, _ -> (float) cost, (_, _) -> {}, true), "Normal air cast can span three reservoirs");
                        close(0, stored(player.getMainHandItem()), "First backpack canister is exhausted");
                        close(0, stored(player.getInventory().getItem(2)), "Next backpack canister is exhausted");
                        close(40, stored(charm(player)), "Charm pays only after backpack reserves");
                        close(200, stored(player.getInventory().getItem(5)), "Iron-sand contents are preserved by air casts");
                    });
                    CHECKS.add("Normal right-use and hold charge compressed air on natural server ticks");
                    CHECKS.add("A real air cast drains backpack containers before Curios charm storage");
                    next();
                }
                case 4 -> {
                    if (!ready() || waited < 25) return;
                    close(40, AbilitySystemClient.getCurrMP(), "The MP HUD synchronizes item consumption");
                    pending = server(player -> charm(player, ItemStack.EMPTY));
                    next();
                }
                case 5 -> {
                    if (!ready() || waited < 25) return;
                    close(128 + 2 * ResourceContainerItem.CAPACITY, AbilitySystemClient.getMaxMP(),
                            "Removing a charm withdraws its capacity from the HUD");
                    close(0, AbilitySystemClient.getCurrMP(), "Removing stored resources withdraws their MP from the HUD");
                    pending = server(player -> {
                        airLease.close();
                        clearEquipment(player);
                        var system = AbilitySystemServer.getSystem(player);
                        system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.ELECTROMASTER.get());
                        system.setPlayerLevel(player.getUUID(), 5);
                        system.setPlayerMaxCP(player.getUUID(), 1000);
                        learnAndEnable(player, Skills.IRON_SAND_ARSENAL.get());
                        system.getIronSandResourceManager().reconcileCapacity(player);
                        resetCp(player);
                        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SAND_UNIT.get()));
                        player.getInventory().setItem(2, filled(Items.IRON_SAND_UNIT.get(), 7));
                        player.getInventory().setItem(5, filled(Items.COMPRESSED_AIR_CANISTER.get(), 100));
                        charm(player, filled(Items.IRON_SAND_UNIT.get(), 13));
                    });
                    CHECKS.add("HUD totals update when a charged charm is removed");
                    next();
                }
                case 6 -> {
                    if (!ready() || waited < 30 || AbilitySystemClient.getCategory() != AbilityCategories.ELECTROMASTER.get()) return;
                    beginUse(client);
                    next();
                }
                case 7 -> {
                    if (waited < 330) return;
                    endUse(client);
                    pending = server(player -> close(ResourceContainerItem.CAPACITY, stored(player.getMainHandItem()),
                            "Holding normal use for about 16 seconds fills the iron-sand unit"));
                    requestCapture("portable-iron-sand-filled-scale2");
                    next();
                }
                case 8 -> {
                    if (!ready() || !captured) return;
                    pending = server(player -> {
                        var system = AbilitySystemServer.getSystem(player);
                        system.setPlayerCurrMP(player.getUUID(), 0);
                        double cost = stored(player.getMainHandItem()) + 7 + 5;
                        require(system.castContinuousCpAndMpIfPossible(player, Skills.IRON_SAND_ARSENAL.get(),
                                _ -> 0, _ -> (float) cost, (_, _) -> {}, true), "Normal iron-sand cast uses carried units");
                        close(0, stored(player.getMainHandItem()), "First iron-sand unit drains");
                        close(0, stored(player.getInventory().getItem(2)), "Second iron-sand unit drains next");
                        close(8, stored(charm(player)), "Iron-sand charm covers the remainder");
                        close(100, stored(player.getInventory().getItem(5)), "Iron-sand casting preserves stored air");
                    });
                    CHECKS.add("Normal iron-sand use charges and casts through the same ordered item ledger");
                    next();
                }
                case 9 -> {
                    if (!ready() || waited < 20) return;
                    client.options.guiScale().set(3);
                    client.resizeGui();
                    if (TerminalHud.Companion.isActive()) TerminalHud.INSTANCE.toggleActive();
                    TerminalHud.INSTANCE.toggleActive();
                    var field = TerminalHud.class.getDeclaredField("context");
                    field.setAccessible(true);
                    ((TerminalHud.Context) field.get(TerminalHud.INSTANCE)).openApp(TutorialApp.INSTANCE);
                    next();
                }
                case 10, 11 -> {
                    if (waited < 25 || phase == 11 && !captured) return;
                    String page = phase == 10 ? "air_canister" : "iron_sand_unit";
                    var button = (RadioButtonWidget) find(TerminalHud.INSTANCE.getRoot(), "misaka_" + page);
                    require(button != null, "Tutorial page " + page);
                    button.getRadioGroup().selectButton(button);
                    requestCapture("portable-tutorial-" + page + "-scale3");
                    next();
                }
                case 12 -> {
                    if (!captured) return;
                    CHECKS.add("Both equipment handbook pages render at GUI scale 3");
                    finish(client, null);
                }
            }
        } catch (Throwable failure) { finish(client, failure); }
    }

    private static void beginUse(Minecraft client) {
        AbilitySystemClient.setActiveHUD(true);
        client.options.keyUse.setDown(true);
        client.gameMode.useItem(client.player, InteractionHand.MAIN_HAND);
    }

    private static void endUse(Minecraft client) {
        client.options.keyUse.setDown(false);
        client.gameMode.releaseUsingItem(client.player);
    }

    private static void clearEquipment(net.minecraft.server.level.ServerPlayer player) {
        player.getInventory().clearContent();
        var inventory = CuriosApi.getCuriosInventory(player).orElseThrow();
        for (var handler : inventory.getCurios().values()) {
            for (int index = 0; index < handler.getStacks().getSlots(); index++) handler.getStacks().setStackInSlot(index, ItemStack.EMPTY);
        }
        require(inventory.getStacksHandler("charm").isPresent(), "Production resources assign the charm slot");
    }

    private static ItemStack charm(net.minecraft.server.level.ServerPlayer player) {
        return CuriosApi.getCuriosInventory(player).orElseThrow().getStacksHandler("charm").orElseThrow().getStacks().getStackInSlot(0);
    }

    private static void charm(net.minecraft.server.level.ServerPlayer player, ItemStack stack) {
        CuriosApi.getCuriosInventory(player).orElseThrow().getStacksHandler("charm").orElseThrow().getStacks().setStackInSlot(0, stack);
    }

    private static ItemStack filled(ResourceContainerItem item, float amount) {
        var stack = new ItemStack(item);
        item.receiveResource(stack, amount, false);
        return stack;
    }

    private static float stored(ItemStack stack) { return ((AbilityResourceItem) stack.getItem()).getResourceStored(stack); }
    private static void resetCp(net.minecraft.server.level.ServerPlayer player) {
        var system = AbilitySystemServer.getSystem(player);
        var data = system.getPlayerData(player.getUUID());
        data.getMutableCpOccupations().clear();
        data.getCpData().setCurrSP(data.getCpData().getMaxSP());
        data.getCpData().setStatus(AbilityData.Status.NORMAL);
        data.getCpData().setAvailableCP(system.getPlayerMaxCP(player.getUUID()), system.getPlayerMaxCP(player.getUUID()));
    }

    private static void learnAndEnable(net.minecraft.server.level.ServerPlayer player, Skill skill) {
        var system = AbilitySystemServer.getSystem(player);
        system.addPlayerSkill(player, skill.getKeyString());
        var runtime = system.getPlayerData(player.getUUID()).getSkillDataMap().get(skill.getKeyString());
        runtime.setEnabled(true);
        require(runtime.isEnabled(), "Fixture enables " + skill.getKeyString());
        system.schedulePlayerSync(player.getUUID(), org.academy.api.common.ability.SyncTypes.SKILL_DATA);
    }

    private static Widget find(Widget root, String name) {
        if (root instanceof WidgetContainer container) {
            var direct = container.getChildren().get(name);
            if (direct != null) return direct;
            for (var child : container.getChildren().values()) {
                var found = find(child, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static CompletableFuture<Void> server(Consumer<net.minecraft.server.level.ServerPlayer> action) {
        var client = Minecraft.getInstance();
        var server = client.getSingleplayerServer();
        var id = client.player.getUUID();
        return CompletableFuture.runAsync(() -> action.accept(server.getPlayerList().getPlayer(id)), server);
    }

    private static boolean ready() {
        if (!pending.isDone()) return false;
        pending.join();
        return true;
    }

    private static void next() { phase++; waited = 0; }
    private static void require(boolean value, String message) { if (!value) throw new IllegalStateException(message); }
    private static void close(double expected, double actual, String message) { require(Math.abs(expected - actual) < 0.01, message + " expected=" + expected + " actual=" + actual); }
    private static void requestCapture(String name) { capture = name + "-" + Minecraft.getInstance().options.languageCode; captured = false; }

    @SubscribeEvent
    public static void render(RenderFrameEvent.Post event) {
        if (!ENABLED || capture == null || waited < 15) return;
        var client = Minecraft.getInstance();
        if (client.gui.overlay() != null) return;
        String filename = capture + ".png";
        capture = null;
        Screenshot.grab(client.gameDirectory, filename, client.gameRenderer.mainRenderTarget(), 1, message -> {
            try {
                require(Files.size(client.gameDirectory.toPath().resolve("screenshots").resolve(filename)) > 0, "Screenshot saved");
                captured = true;
            } catch (Throwable failure) { captureError = failure; }
        });
    }

    private static void finish(Minecraft client, Throwable failure) {
        finished = true;
        client.options.keyUse.setDown(false);
        try {
            var report = new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("passed", failure == null,
                    "phase", phase, "checks", CHECKS, "language", client.options.languageCode,
                    "error", failure == null ? "" : failure.toString()));
            Files.writeString(client.gameDirectory.toPath().resolve("portable-mp-result-" + client.options.languageCode + ".json"), report);
        } catch (Exception error) { AcademyCraft.LOGGER.error("PORTABLE_MP_REPORT_FAILED", error); }
        if (failure == null) AcademyCraft.LOGGER.info("PORTABLE_MP_CLIENT_PASSED");
        else AcademyCraft.LOGGER.error("PORTABLE_MP_CLIENT_FAILED", failure);
        client.stop();
    }
}
