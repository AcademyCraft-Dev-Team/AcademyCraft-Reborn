package org.academy.internal.client.validation;

import com.google.gson.GsonBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.input.KeyEvent;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.app.App;
import org.academy.api.client.gui.widget.*;
import org.academy.api.client.hud.terminal.TerminalHud;
import org.academy.api.client.input.InputSystem;
import org.academy.api.common.misaka.EquipmentTargeting;
import org.academy.api.common.misaka.MisakaEquipmentSlots;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.wireless.EquipmentEnergy;
import org.academy.api.server.wireless.WirelessManager;
import org.academy.internal.client.app.misaka.MisakaDeviceQuotaApp;
import org.academy.internal.client.app.tutorial.TutorialApp;
import org.academy.internal.client.misaka.MisakaEquipmentClient;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.world.item.Items;
import org.academy.internal.common.world.item.MisakaEquipmentItem;
import org.academy.internal.common.world.level.block.entity.WirelessNodeBlockEntity;
import org.academy.internal.server.misaka.*;
import org.academy.internal.server.misaka.gametest.SatelliteEnergyGameTests;
import org.academy.internal.server.world.level.storage.*;
import top.theillusivec4.curios.api.CuriosApi;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Isolated real-client coverage for equipment, app switches, Curios, aiming and tutorial pages. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class MisakaEquipmentClientSmoke {
    private static final boolean ENABLED = Boolean.getBoolean("academy.misakaEquipmentSmoke");
    private static final List<String> CHECKS = new ArrayList<>();
    private static int phase;
    private static int ticks;
    private static int waited;
    private static boolean finished;
    private static CompletableFuture<Void> pending = CompletableFuture.completedFuture(null);
    private static SatelliteEnergyGameTests.Fixture fixture;
    private static UUID firstTarget;
    private static UUID secondTarget;
    private static float baselineCp;
    private static double baselineSpeed;
    private static volatile String capture;
    private static volatile boolean captured;
    private static volatile Throwable captureError;

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post ignored) {
        if (!ENABLED || finished) return;
        var client = Minecraft.getInstance();
        if (client.player == null || client.level == null || client.getSingleplayerServer() == null) return;
        try {
            require(client.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString()
                    .equals("misaka-equipment-client"), "Isolated equipment world required");
            require(++ticks < 2400, "Equipment smoke deadline, phase " + phase);
            if (captureError != null) throw new IllegalStateException(captureError);
            waited++;
            switch (phase) {
                case 0 -> {
                    client.options.pauseOnLostFocus = false;
                    client.options.guiScale().set(2);
                    client.resizeGui();
                    pending = server(player -> {
                        var level = player.level().getServer().overworld();
                        level.getServer().setDifficulty(Difficulty.NORMAL, true);
                        level.setChunkForced(0, 0, true);
                        MisakaNetworkRegistry.get(level.getServer()).testingClear();
                        MisakaNetworkGovernance.get(level.getServer()).testingClear();
                        player.getInventory().clearContent();
                        player.setGameMode(GameType.SURVIVAL);
                        player.setHealth(player.getMaxHealth());
                        player.teleportTo(level, 6.5, 200, 6.5, Set.of(), 0, 0, true);
                        for (int x = -6; x <= 20; x++) for (int z = -4; z <= 20; z++) {
                            level.setBlockAndUpdate(new BlockPos(x, 199, z), Blocks.STONE.defaultBlockState());
                            for (int y = 200; y <= 204; y++) level.setBlockAndUpdate(new BlockPos(x, y, z),
                                    Blocks.AIR.defaultBlockState());
                        }
                        fixture = SatelliteEnergyGameTests.prepare(level, new BlockPos(0, 200, 0), player);
                        var nodePos = new BlockPos(4, 200, 0);
                        level.setBlockAndUpdate(nodePos, org.academy.internal.common.world.level.block.Blocks.WIRELESS_NODE.get().defaultBlockState());
                        var node = (WirelessNodeBlockEntity) Objects.requireNonNull(level.getBlockEntity(nodePos));
                        node.setOwnerUuid(player.getUUID());
                        node.setEnergyStored(node.getMaxEnergyStorage());
                        var network = Objects.requireNonNull(WirelessNetworkData.get(level).ensureNodeRegistered(nodePos));
                        MisakaNetworkRegistry.get(level.getServer()).testingBind(nodePos, fixture.network());
                        WirelessManager.handleConnect(player, level,
                                fixture.tower().getBlockPos(), network.name, network.password);
                        var roster = MisakaSisterRoster.get(level.getServer());
                        for (var record : List.copyOf(roster.all())) roster.release(record.misakaUuid);
                        for (var target : level.getEntitiesOfClass(Zombie.class,
                                player.getBoundingBox().inflate(50))) target.discard();
                        for (int index = 0; index < 12; index++) {
                            var record = roster.registerRescued(level.getRandom(), 0);
                            roster.modify(record.misakaUuid, value -> {
                                value.awakened = true;
                                value.perception = 100;
                                value.networkNodePos = nodePos;
                                value.lastKnownBlockPos = nodePos;
                                value.lastKnownChunk = new ChunkPos(nodePos.getX() >> 4, nodePos.getZ() >> 4);
                                value.lastKnownDimension = Level.OVERWORLD;
                                value.favorByPlayerName.put(player.getGameProfile().name(), 100);
                                value.lastInteractedBenevolentPlayerName = player.getGameProfile().name();
                            });
                        }
                        MisakaActiveNetworkData.get(level.getServer()).forceSetActive(player.getUUID(), fixture.network(), level.getGameTime());
                        player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.CALCULATION_ASSIST_ELECTRODE.get()));
                        player.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.CLOCKWORK_BANDAGE.get()));
                        player.getInventory().setItem(1, new ItemStack(Items.CALCULATION_ASSIST_ELECTRODE.get()));
                        player.getInventory().setItem(2, new ItemStack(Items.ELECTROMAGNETIC_LOCKING_GOGGLES.get()));
                        player.getInventory().setItem(3, new ItemStack(Items.CLOCKWORK_BANDAGE.get()));
                        var curios = CuriosApi.getCuriosInventory(player).orElseThrow();
                        curios.setEquippedCurio("head", 0, new ItemStack(Items.ELECTROMAGNETIC_LOCKING_GOGGLES.get()));
                        require(curios.getStacksHandler("necklace").isPresent() && curios.getStacksHandler("body").isPresent(),
                                "Production resources expose all supported player Curios slots");
                        MisakaEquipmentCharging.configure(player, fixture.network(), true);
                        ServerMisakaComputeAccess.INSTANCE.setDeviceAllocations(player, Map.of(
                                MisakaEquipmentItem.Kind.ELECTRODE.id, 100, MisakaEquipmentItem.Kind.BANDAGE.id, 0,
                                MisakaEquipmentItem.Kind.GOGGLES.id, 0));
                        var ability = level.getServer().getAcademyCraftServer().getAbilitySystemServer();
                        baselineCp = ability.getPlayerMaxCP(player.getUUID());
                        baselineSpeed = player.getAttributeValue(Attributes.MOVEMENT_SPEED);
                        player.getFoodData().setFoodLevel(20);
                        player.getFoodData().setSaturation(0);
                        for (int index = 0; index < 2; index++) {
                            var target = new Zombie(EntityTypes.ZOMBIE, level);
                            target.setNoAi(true);
                            target.setNoGravity(true);
                            target.setItemSlot(EquipmentSlot.HEAD, new ItemStack(net.minecraft.world.item.Items.IRON_HELMET));
                            target.snapTo(5.5 + index * 3, 200, 14.5, 180, 0);
                            level.addFreshEntity(target);
                        }
                    });
                    next();
                }
                case 1 -> {
                    if (waitingForResult() || waited < 50) return;
                    client.gui.setScreen(null);
                    open(MisakaDeviceQuotaApp.INSTANCE);
                    next();
                }
                case 2 -> {
                    if (waited < 25) return;
                    click(TerminalHud.INSTANCE.getRoot(), "compute");
                    next();
                }
                case 3, 4, 5 -> {
                    if (waited < 12) return;
                    if (phase == 4) {
                        require(MisakaEquipmentClient.state().rows().get(MisakaEquipmentItem.Kind.ELECTRODE.ordinal())
                                .mskPerSecond() >= 999, "Full-allocation continuous operation survives window renewal");
                        if (waited < 80) return;
                        pending = server(player -> ServerMisakaComputeAccess.INSTANCE.setDeviceAllocations(player, Map.of(
                                MisakaEquipmentItem.Kind.ELECTRODE.id, 45, MisakaEquipmentItem.Kind.BANDAGE.id, 45,
                                MisakaEquipmentItem.Kind.GOGGLES.id, 10)));
                        CHECKS.add("100% allocation operates continuously across four compute-settlement windows");
                    }
                    var kind = MisakaEquipmentItem.Kind.values()[phase - 3];
                    var row = find(TerminalHud.INSTANCE.getRoot(), kind.id.toString());
                    require(row != null, "Registered equipment compute row " + kind);
                    click(row, "enabled");
                    next();
                }
                case 6 -> {
                    if (waited < 120 || MisakaEquipmentClient.state().rows().stream().anyMatch(row -> row.mskPerSecond() <= 0)) return;
                    pending = server(player -> {
                        var ability = player.level().getServer().getAcademyCraftServer().getAbilitySystemServer();
                        require(ability.getPlayerMaxCP(player.getUUID()) > baselineCp + 100, "Compute raises maximum CP");
                        require(player.getAttributeValue(Attributes.MOVEMENT_SPEED) > baselineSpeed, "Bandage raises movement speed");
                        require(player.getFoodData().getFoodLevel() < 20, "Untrained physical boost consumes food over natural ticks");
                        for (var kind : MisakaEquipmentItem.Kind.values()) {
                            var stack = MisakaEquipmentSlots.equipped(player, kind);
                            require(((MisakaEquipmentItem) stack.getItem()).getEnergyStored(stack) > 0,
                                    "Satellite replenishes each real equipped battery");
                        }
                        require(EquipmentEnergy.snapshot(player).stream()
                                        .anyMatch(slot -> slot.slot().equals("curios.head.0") && slot.stored() > 0),
                                "Satellite charge updates the live Curios head slot");
                    });
                    CHECKS.add("Real sister compute supply, satellite energy and all three app switches operate together");
                    CHECKS.add("Maximum CP, physical speed and hunger follow final grants during natural ticks");
                    requestCapture("equipment-compute-scale2");
                    next();
                }
                case 7 -> {
                    if (waitingForResult() || !captured || !client.isWindowActive()) return;
                    var goggles = MisakaEquipmentSlots.equipped(client.player, MisakaEquipmentItem.Kind.GOGGLES);
                    if (goggles.isEmpty() || Items.ELECTROMAGNETIC_LOCKING_GOGGLES.get().getEnergyStored(goggles) <= 0) return;
                    if (TerminalHud.Companion.isActive()) {
                        TerminalHud.INSTANCE.toggleActive();
                        client.player.setYRot(180);
                        client.player.setXRot(0);
                        waited = 0;
                        return;
                    }
                    if (waited < 6) return;
                    client.player.setYRot(0);
                    client.player.setXRot(0);
                    pressMark();
                    next();
                }
                case 8 -> {
                    if (waited < 25 || MisakaEquipmentClient.state().targetUuid() == null) return;
                    firstTarget = MisakaEquipmentClient.state().targetUuid();
                    var target = Objects.requireNonNull((LivingEntity) client.level.getEntity(MisakaEquipmentClient.state().targetId()));
                    double alignment = EquipmentTargeting.headPosition(target).subtract(client.player.getEyePosition()).normalize()
                            .dot(client.player.getLookAngle());
                    require(alignment > 0.999, "Client aim snaps to target head");
                    requestCapture("equipment-head-lock");
                    next();
                }
                case 9 -> {
                    if (!captured) return;
                    pressMark();
                    next();
                }
                case 10 -> {
                    if (waited < 20 || MisakaEquipmentClient.state().targetUuid() == null) return;
                    secondTarget = MisakaEquipmentClient.state().targetUuid();
                    require(!firstTarget.equals(secondTarget), "Repeated mark action cycles targets");
                    pending = server(player -> {
                        var target = player.level().getEntity(secondTarget);
                        require(target != null, "Marked target exists on server");
                        var midpoint = player.getEyePosition().lerp(target.getEyePosition(), 0.5);
                        var block = BlockPos.containing(midpoint);
                        for (int x = -1; x <= 1; x++) for (int y = -1; y <= 1; y++) {
                            player.level().setBlockAndUpdate(block.offset(x, y, 0), Blocks.STONE.defaultBlockState());
                        }
                    });
                    next();
                }
                case 11 -> {
                    if (waitingForResult() || waited < 20) return;
                    require(MisakaEquipmentClient.state().targetUuid() == null, "Obstructed targets clear automatically");
                    CHECKS.add("Server validates mark and cycle actions, client tracks the head, walls remove the mark");
                    pending = server(player -> {
                        var curios = CuriosApi.getCuriosInventory(player).orElseThrow();
                        var electrode = player.getItemBySlot(EquipmentSlot.HEAD);
                        var goggles = curios.getStacksHandler("head").orElseThrow().getStacks().getStackInSlot(0);
                        player.setItemSlot(EquipmentSlot.HEAD, goggles);
                        curios.getStacksHandler("head").orElseThrow().getStacks().setStackInSlot(0, ItemStack.EMPTY);
                        curios.getStacksHandler("necklace").orElseThrow().getStacks().setStackInSlot(0, electrode);
                        var bandage = player.getItemBySlot(EquipmentSlot.LEGS);
                        player.setItemSlot(EquipmentSlot.LEGS, ItemStack.EMPTY);
                        curios.getStacksHandler("body").orElseThrow().getStacks().setStackInSlot(0, bandage);
                        player.teleportTo(Objects.requireNonNull(player.level().getServer().getLevel(Level.NETHER)), 0.5, 100, 0.5, Set.of(), 0, 0, true);
                        player.setNoGravity(true);
                    });
                    next();
                }
                case 12 -> {
                    if (waitingForResult() || waited < 40) return;
                    require(MisakaEquipmentClient.state().rows().stream().allMatch(row -> row.worn() && row.mskPerSecond() > 0),
                            "Alternate Curios/armor placements still compute across dimensions");
                    CHECKS.add("Both vanilla and Curios placements work, including remote energy and compute in the Nether");
                    pending = server(player -> {
                        MisakaEquipmentCharging.configure(player, fixture.network(), false);
                        for (var kind : MisakaEquipmentItem.Kind.values()) {
                            var stack = MisakaEquipmentSlots.equipped(player, kind);
                            ((MisakaEquipmentItem) stack.getItem()).extractEnergy(stack, 120_000, false);
                        }
                    });
                    next();
                }
                case 13 -> {
                    if (waitingForResult() || waited < 20) return;
                    require(MisakaEquipmentClient.state().rows().stream().allMatch(row -> row.mskPerSecond() == 0),
                            "Empty batteries stop all three compute consumers");
                    pending = server(player -> {
                        var ability = player.level().getServer().getAcademyCraftServer().getAbilitySystemServer();
                        require(ability.getPlayerMaxCP(player.getUUID()) == baselineCp, "Capacity returns to developed baseline");
                        require(player.getAttributeValue(Attributes.MOVEMENT_SPEED) == baselineSpeed, "Speed modifier is withdrawn");
                    });
                    CHECKS.add("Power loss clears transient CP and physical bonuses without altering developed stats");
                    client.options.guiScale().set(3);
                    client.resizeGui();
                    if (TerminalHud.Companion.isActive()) TerminalHud.INSTANCE.toggleActive();
                    open(TutorialApp.INSTANCE);
                    next();
                }
                case 14, 15, 16 -> {
                    if (waitingForResult() || waited < 20 || phase > 14 && !captured) return;
                    if (phase == 14) click(TerminalHud.INSTANCE.getRoot(), "tab_misaka");
                    var page = new String[]{"electrode", "goggles", "bandage"}[phase - 14];
                    var button = (RadioButtonWidget) find(TerminalHud.INSTANCE.getRoot(), "misaka_" + page);
                    require(button != null, "Tutorial navigation for " + page);
                    Objects.requireNonNull(button.getRadioGroup(), "Tutorial page lacks a radio group").selectButton(button);
                    requestCapture("equipment-tutorial-" + page + "-scale3");
                    next();
                }
                case 17 -> {
                    if (!captured) return;
                    CHECKS.add("All equipment tutorial pages render at GUI scale 3");
                    pending = server(player -> {
                        var goggles = player.getItemBySlot(EquipmentSlot.HEAD);
                        require(goggles.is(Items.ELECTROMAGNETIC_LOCKING_GOGGLES.get()), "Expected goggles in the head armor slot");
                        MisakaEquipmentItem.setEnabled(goggles, false);
                        player.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
                        var curios = CuriosApi.getCuriosInventory(player).orElseThrow();
                        curios.setEquippedCurio("head", 0, goggles);
                        curios.getStacksHandler("head").orElseThrow().getCosmeticStacks().setStackInSlot(0,
                                new ItemStack(Items.ELECTROMAGNETIC_LOCKING_GOGGLES.get()));

                        var ability = AbilitySystemServer.getSystem(player);
                        var skill = Skills.CURRENT_SYMBIOSIS.get();
                        var owner = player.getUUID();
                        ability.setPlayerAbilityCategory(owner, AbilityCategories.ELECTROMASTER.get());
                        ability.setPlayerLevel(owner, 5);
                        ability.setPlayerAvailableCP(owner, ability.getPlayerMaxCP(owner));
                        ability.addPlayerSkill(player, skill.getKeyString());
                        ability.getPlayerData(owner).getSkillDataMap().get(skill.getKeyString()).setEnabled(true);
                    });
                    next();
                }
                case 18 -> {
                    if (waitingForResult() || waited < 20) return;
                    pending = server(player -> {
                        var curios = CuriosApi.getCuriosInventory(player).orElseThrow();
                        var head = curios.getStacksHandler("head").orElseThrow();
                        var item = Items.ELECTROMAGNETIC_LOCKING_GOGGLES.get();
                        var goggles = head.getStacks().getStackInSlot(0);
                        require(item.getEnergyStored(goggles) == MisakaEquipmentItem.ENERGY_CAPACITY,
                                "Current Symbiosis charges the equipped Curios item with satellite charging disabled");
                        require(item.getEnergyStored(head.getCosmeticStacks().getStackInSlot(0)) == 0,
                                "Charging does not move energy into a cosmetic Curios item");
                    });
                    next();
                }
                case 19 -> {
                    if (waitingForResult()) return;
                    var goggles = MisakaEquipmentSlots.equipped(client.player, MisakaEquipmentItem.Kind.GOGGLES);
                    if (Items.ELECTROMAGNETIC_LOCKING_GOGGLES.get().getEnergyStored(goggles)
                            != MisakaEquipmentItem.ENERGY_CAPACITY) return;
                    CHECKS.add("Current Symbiosis charges the functional Curios slot and skips cosmetic items");
                    finish(client, null);
                }
            }
        } catch (Throwable failure) {
            finish(client, failure);
        }
    }

    private static void open(App app) throws ReflectiveOperationException {
        if (!TerminalHud.Companion.isActive()) TerminalHud.INSTANCE.toggleActive();
        var field = TerminalHud.class.getDeclaredField("context");
        field.setAccessible(true);
        ((TerminalHud.Context) field.get(TerminalHud.INSTANCE)).openApp(app);
    }

    private static void click(Widget root, String name) {
        var button = (ButtonWidget) find(root, name);
        require(button != null && button.isAbsoluteEnabled(), "Enabled equipment app control " + name);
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

    private static void next() { phase++; waited = 0; }
    private static void pressMark() {
        var key = new KeyEvent(GLFW.GLFW_KEY_GRAVE_ACCENT, 0, 0);
        InputSystem.handleKey(InputConstants.PRESS, key, new CallbackInfo("equipmentSmoke", true));
        InputSystem.handleKey(InputConstants.RELEASE, key, new CallbackInfo("equipmentSmoke", true));
    }
    private static void require(boolean value, String message) { if (!value) throw new IllegalStateException(message); }
    private static void requestCapture(String name) { capture = name + "-" + Minecraft.getInstance().options.languageCode; captured = false; }

    @SubscribeEvent
    public static void render(RenderFrameEvent.Post ignored) {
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
        try {
            var report = new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("passed", failure == null,
                    "phase", phase, "checks", CHECKS, "language", client.options.languageCode,
                    "error", failure == null ? "" : failure.toString()));
            Files.writeString(client.gameDirectory.toPath().resolve("equipment-result-" + client.options.languageCode + ".json"), report);
        } catch (Exception error) { AcademyCraft.LOGGER.error("EQUIPMENT_SMOKE_REPORT_FAILED", error); }
        if (failure == null) AcademyCraft.LOGGER.info("MISAKA_EQUIPMENT_CLIENT_PASSED");
        else AcademyCraft.LOGGER.error("MISAKA_EQUIPMENT_CLIENT_FAILED", failure);
        client.stop();
    }
}
