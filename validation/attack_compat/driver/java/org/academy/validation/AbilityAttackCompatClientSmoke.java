package org.academy.validation;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.Husk;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.hud.terminal.TerminalHud;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.damage.LivingHealthCommitEvent;
import org.academy.internal.client.structure.StructureMiningFeedback;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.BlackWing;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.PlatinumWing;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.WhiteWing;
import org.misaka.MisakaNetworkClient;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Opt-in input/network/damage regression in a copied world, with a separate foreign artifact. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class AbilityAttackCompatClientSmoke {
    private static final boolean ENABLED = Boolean.getBoolean("academy.attackCompatSmoke");
    private static final boolean ACTUAL = Boolean.getBoolean("academy.attackCompatActual");
    private static final Map<String, Integer> HITS = new ConcurrentHashMap<>();
    private static boolean prepared, finished;
    private static volatile boolean ready;
    private static volatile Throwable failure;
    private static int stage, ticks, totalTicks, wing, before;
    private static Vec3 cameraOffset;
    private static InputConstants.Key originalAttackKey;

    private AbilityAttackCompatClientSmoke() {}

    @SubscribeEvent
    public static void healthCommitted(LivingHealthCommitEvent event) {
        if (ENABLED && event.source() instanceof SkillDamageSource source && event.health() < event.before()) {
            HITS.merge(source.getSkill().getKeyString(), 1, Integer::sum);
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!ENABLED || finished) return;
        var client = Minecraft.getInstance();
        try {
            require(++totalTicks < 2400, "Timed out at stage " + stage + " wing " + wing);
            if (failure != null) throw new IllegalStateException("Server setup failed", failure);
            if (client.level == null || client.player == null || client.gui.overlay() != null) return;
            if (ACTUAL) prepareDragonCharacter(client.player);
            require(client.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString()
                    .startsWith("attack-compat-"), "Isolated directory required");
            if (!prepared) {
                prepared = true;
                originalAttackKey = client.options.keyAttack.getKey();
                client.options.pauseOnLostFocus = false;
                client.gui.setScreen(null);
                client.mouseHandler.grabMouse();
                client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                if (!ACTUAL) fixture("offsetCamera", true);
                prepare(client);
                return;
            }
            if (!ready || client.gameMode == null || client.gameMode.getPlayerMode() != GameType.SURVIVAL
                    || !AbilitySystemClient.isSkillLearned(Skills.WHITE_WING.get())) return;
            if (++ticks < 25) return;
            switch (stage) {
                case 0 -> {
                    require(!TemporalClientRuntime.isLocalExternallyImmune(), "Initial reflection state was retained");
                    cameraOffset = client.gameRenderer.mainCamera().position().subtract(client.player.getEyePosition());
                    MisakaNetworkClient.send(VectorReflection.TogglePacket.INSTANCE);
                    next(1);
                }
                case 1 -> {
                    if (!TemporalClientRuntime.isLocalExternallyImmune()) return;
                    var offset = client.gameRenderer.mainCamera().position().subtract(client.player.getEyePosition());
                    require(offset.distanceTo(cameraOffset) < .15, "Reflection suppressed the normal perspective offset");
                    AcademyCraft.LOGGER.info("ATTACK_COMPAT_CAMERA_PASSED actual={} offset={}", ACTUAL, offset);
                    client.options.setCameraType(CameraType.FIRST_PERSON);
                    activateWing();
                    next(2);
                }
                case 2 -> {
                    if (!AbilitySystemClient.getSkillData(skill()).orElseThrow().isEnabled()) return;
                    before = hits();
                    client.player.swing(InteractionHand.MAIN_HAND);
                    next(3);
                }
                case 3 -> {
                    require(hits() == before, "A cosmetic swing triggered an ability attack");
                    if (!ACTUAL) fixture("replaceAttack", true);
                    require(client.gui.screen() == null && client.mouseHandler.isMouseGrabbed(),
                            "Attack test requires a captured gameplay view, screen=" + client.gui.screen());
                    KeyMapping.click(client.options.keyAttack.getKey());
                    client.gui.setScreen(new InventoryScreen(client.player));
                    next(9);
                }
                case 9 -> {
                    require(hits() == before, "A queued attack escaped into an open inventory");
                    client.gui.setScreen(null);
                    client.mouseHandler.grabMouse();
                    TerminalHud.INSTANCE.toggleActive();
                    require(TerminalHud.Companion.isActive() && client.mouseHandler.isMouseGrabbed(),
                            "Expected terminal over a captured gameplay view: active=" + TerminalHud.Companion.isActive()
                                    + ", grabbed=" + client.mouseHandler.isMouseGrabbed() + ", focused=" + client.isWindowActive()
                                    + ", screen=" + client.gui.screen());
                    rawAttackClick(client);
                    require(!StructureMiningFeedback.click(client, Blocks.STONE.defaultBlockState(),
                            client.player.position(), false), "Terminal accepted a structure attack");
                    next(10);
                }
                case 10 -> {
                    if (ticks < 60) return;
                    require(hits() == before, "A terminal click triggered " + skill().getKeyString());
                    TerminalHud.INSTANCE.toggleActive();
                    next(11);
                }
                case 11 -> {
                    require(hits() == before, "A terminal attack remained queued after closing");
                    KeyMapping.click(client.options.keyAttack.getKey());
                    next(4);
                }
                case 4 -> {
                    if (ticks < 60) return;
                    require(hits() > before, "A logical click did not cause " + skill().getKeyString() + " damage");
                    before = hits();
                    client.gui.setScreen(new InventoryScreen(client.player));
                    KeyMapping.click(client.options.keyAttack.getKey());
                    next(5);
                }
                case 5 -> {
                    require(hits() == before, "An inventory click triggered an ability attack");
                    client.gui.setScreen(null);
                    client.mouseHandler.grabMouse();
                    client.options.keyAttack.setKey(InputConstants.Type.KEYSYM.getOrCreate(298));
                    KeyMapping.resetMapping();
                    if (!ACTUAL) {
                        fixture("cancelKeybinds", true);
                        fixture("consumeRawInput", true);
                    }
                    rawKey(client, InputConstants.PRESS);
                    next(6);
                }
                case 6 -> {
                    if (ticks < 65) return;
                    rawKey(client, InputConstants.RELEASE);
                    require(hits() >= before + 2, "Held rebound input did not repeat ability attacks");
                    AcademyCraft.LOGGER.info("ATTACK_COMPAT_WING_PASSED skill={} hits={} actual={}",
                            skill().getKeyString(), hits(), ACTUAL);
                    next(7);
                }
                case 7 -> {
                    if (ticks < 60) return;
                    before = hits();
                    next(8);
                }
                case 8 -> {
                    require(hits() == before, "Attacks continued after input release");
                    if (!ACTUAL) {
                        fixture("cancelKeybinds", false);
                        fixture("consumeRawInput", false);
                    }
                    client.options.keyAttack.setKey(originalAttackKey);
                    KeyMapping.resetMapping();
                    if (++wing < 2) {
                        MisakaNetworkClient.send(VectorReflection.TogglePacket.INSTANCE);
                        activateWing();
                        next(2);
                    } else {
                        if (!ACTUAL) require(fixtureCounter("replacementAttempts") > 0, "Foreign attack replacement never ran");
                        else {
                            var duration = client.getClass().getDeclaredField("lastSwingDuration");
                            duration.setAccessible(true);
                            require(duration.getInt(client) > 0, "DragonMineZ's custom melee animation never started");
                        }
                        finished = true;
                        AcademyCraft.LOGGER.info("ABILITY_ATTACK_COMPAT_SMOKE_PASSED actual={} hits={}", ACTUAL, HITS);
                        client.stop();
                    }
                }
                default -> throw new IllegalStateException("Unexpected stage " + stage);
            }
        } catch (Throwable error) {
            finished = true;
            AcademyCraft.LOGGER.error("ABILITY_ATTACK_COMPAT_SMOKE_FAILED stage=" + stage + " wing=" + wing, error);
            client.stop();
        }
    }

    private static void prepare(Minecraft client) {
        var id = client.player.getUUID();
        var server = client.getSingleplayerServer();
        server.execute(() -> {
            try {
                var player = server.getPlayerList().getPlayer(id);
                if (ACTUAL) prepareDragonCharacter(player);
                VectorReflection.Server.forceDeactivate(player);
                BlackWing.Server.forceDeactivate(player);
                WhiteWing.Server.forceDeactivate(player);
                PlatinumWing.Server.forceDeactivate(player);
                var system = AbilitySystemServer.getSystem(player);
                system.setPlayerAbilityCategory(id, AbilityCategories.ACCELERATOR.get());
                system.setPlayerLevel(id, 5);
                system.setPlayerBaseMaxCP(id, 1_000_000);
                system.setPlayerAvailableCP(id, 1_000_000);
                for (var skill : new Skill[]{Skills.VECTOR_REFLECTION.get(), Skills.BLACK_WING.get(),
                        Skills.WHITE_WING.get()}) {
                    system.addPlayerSkill(player, skill.getKeyString());
                }
                player.setGameMode(GameType.SURVIVAL);
                player.getAbilities().mayfly = true;
                player.getAbilities().flying = true;
                player.onUpdateAbilities();
                player.connection.teleport(0, 150, 0, 0, 0);
                for (int distance : new int[]{3, 8, 16}) {
                    var target = new Husk(EntityTypes.HUSK, player.level());
                    target.setNoAi(true);
                    target.setNoGravity(true);
                    target.setPersistenceRequired();
                    target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100_000);
                    target.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
                    target.getAttribute(Attributes.SCALE).setBaseValue(2);
                    target.setHealth(100_000);
                    target.setPos(0, 150, distance);
                    player.level().addFreshEntity(target);
                }
                ready = true;
            } catch (Throwable error) { failure = error; }
        });
    }

    private static Skill skill() {
        return wing == 0 ? Skills.BLACK_WING.get() : Skills.WHITE_WING.get();
    }

    private static int hits() { return HITS.getOrDefault(skill().getKeyString(), 0); }

    private static void activateWing() {
        switch (wing) {
            case 0 -> MisakaNetworkClient.send(BlackWing.TogglePacket.INSTANCE);
            default -> MisakaNetworkClient.send(WhiteWing.TogglePacket.INSTANCE);
        }
    }

    private static void rawKey(Minecraft client, int action) throws ReflectiveOperationException {
        var method = client.keyboardHandler.getClass().getDeclaredMethod("keyPress", long.class, int.class, KeyEvent.class);
        method.setAccessible(true);
        method.invoke(client.keyboardHandler, client.getWindow().handle(), action, new KeyEvent(298, 0, 0));
    }

    private static void rawAttackClick(Minecraft client) throws ReflectiveOperationException {
        var key = client.options.keyAttack.getKey();
        require(key.getType() == InputConstants.Type.MOUSE, "Expected a mouse attack in the test profile");
        var method = client.mouseHandler.getClass().getDeclaredMethod("onButton", long.class, MouseButtonInfo.class, int.class);
        method.setAccessible(true);
        var button = new MouseButtonInfo(key.getValue(), 0);
        method.invoke(client.mouseHandler, client.getWindow().handle(), button, InputConstants.PRESS);
        method.invoke(client.mouseHandler, client.getWindow().handle(), button, InputConstants.RELEASE);
    }

    private static void prepareDragonCharacter(net.minecraft.world.entity.player.Player player)
            throws ReflectiveOperationException {
        var capability = Class.forName("com.dragonminez.common.stats.StatsCapability").getField("INSTANCE").get(null);
        var optional = Class.forName("com.dragonminez.common.stats.StatsProvider")
                .getMethod("get", Class.forName("com.dragonminez.compat.capabilities.Capability"),
                        net.minecraft.world.entity.Entity.class).invoke(null, capability, player);
        var data = ((java.util.Optional<?>) optional.getClass().getMethod("resolve").invoke(optional)).orElseThrow();
        var status = data.getClass().getMethod("getStatus").invoke(data);
        status.getClass().getMethod("setHasCreatedCharacter", boolean.class).invoke(status, true);
    }

    private static void fixture(String field, boolean value) throws ReflectiveOperationException {
        Class.forName("academy.validation.foreign.TemporalFixtureMod").getField(field).setBoolean(null, value);
    }

    private static int fixtureCounter(String field) throws ReflectiveOperationException {
        return Class.forName("academy.validation.foreign.TemporalFixtureMod").getField(field).getInt(null);
    }

    private static void next(int value) { stage = value; ticks = 0; }
    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
