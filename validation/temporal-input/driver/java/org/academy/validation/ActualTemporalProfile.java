package org.academy.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;

/** Test-only calls into the original installed JARs. No production class depends on these names. */
final class ActualTemporalProfile {
    private static volatile Throwable failure;
    private static volatile Vec3 serverStart;
    private static volatile double serverMovement;
    private static volatile int ownerId;
    private static volatile boolean finished;
    private static boolean cinemaStarted, movementRequested, sawLockedCamera, finishRequested;
    private static Vec3 clientStart;

    private ActualTemporalProfile() {}

    static void start(Minecraft client) {
        require(ModList.get().isLoaded("shadowmaster"), "Original ShadowMaster JAR is absent");
        // The actual-addons init also loads Alice, whose merged Academy lifecycle handlers must be neutralized.
        AcademyCraft.LOGGER.info("TEMPORAL_INPUT_ACTUAL_MODS {}", ModList.get().getMods().stream()
                .map(mod -> mod.getModId() + ":" + mod.getVersion()).toList());
        var id = client.player.getUUID();
        client.getSingleplayerServer().execute(() -> {
            try {
                var player = client.getSingleplayerServer().getPlayerList().getPlayer(id);
                require(player != null, "Missing actual-profile server player");
                player.connection.teleport(player.getX(), player.getY() + 10, player.getZ(), -90, 0);
                player.getAbilities().flying = true;
                player.onUpdateAbilities();
                var owner = new Cow(EntityTypes.COW, player.level());
                owner.setPos(player.getX() + 3, player.getY(), player.getZ());
                owner.setNoAi(true);
                owner.setNoGravity(true);
                owner.setInvulnerable(true);
                player.level().addFreshEntity(owner);
                ownerId = owner.getId();
                invoke("cn.shadowmaster.a.O", "a", new Class<?>[]{Entity.class, int.class, boolean.class}, owner, 1200, false);
                require((boolean) invoke("cn.shadowmaster.a.O", "a", new Class<?>[0]), "Actual server time stop was not started");
            } catch (Throwable error) { failure = error; }
        });
    }

    static boolean active() throws ReflectiveOperationException {
        if (failure != null) throw new IllegalStateException("Actual server profile failed", failure);
        if (!(boolean) invoke("cn.shadowmaster.d.d.as", "d", new Class<?>[0])) return false;
        var client = Minecraft.getInstance();
        if (!cinemaStarted) {
            var owner = client.level.getEntity(ownerId);
            if (owner == null) return false;
            invoke("cn.shadowmaster.d.d.E", "a",
                    new Class<?>[]{double.class, double.class, double.class, int.class, int.class},
                    owner.getX(), owner.getY(), owner.getZ(), ownerId, 1200);
            cinemaStarted = true;
            AcademyCraft.LOGGER.info("TEMPORAL_INPUT_ACTUAL_ACTIVE owner={} time_stop=true cinema=true", ownerId);
        }
        return (boolean) invoke("cn.shadowmaster.d.d.E", "c", new Class<?>[0]);
    }

    static void writeInput() throws ReflectiveOperationException {
        invoke("cn.shadowmaster.d.d.E", "a", new Class<?>[]{ClientTickEvent.Post.class}, new ClientTickEvent.Post());
    }

    static void beginMovement(Minecraft client) {
        clientStart = client.player.position();
        client.options.keyUp.setDown(true);
        var id = client.player.getUUID();
        client.getSingleplayerServer().execute(() -> {
            var player = client.getSingleplayerServer().getPlayerList().getPlayer(id);
            serverStart = player.position();
        });
    }

    static boolean movementAccepted(Minecraft client, int phaseTicks) throws ReflectiveOperationException {
        require(active(), "Actual controls expired during movement verification");
        if (phaseTicks < 20 || serverStart == null) return false;
        if (!movementRequested) {
            require(client.player.position().distanceToSqr(clientStart) > 0.25,
                    "Actual animation or time stop prevented local movement under reflection");
            movementRequested = true;
            var id = client.player.getUUID();
            client.getSingleplayerServer().execute(() -> {
                var player = client.getSingleplayerServer().getPlayerList().getPlayer(id);
                serverMovement = player.position().distanceToSqr(serverStart);
            });
            return false;
        }
        if (serverMovement <= 0.25 && phaseTicks < 30) return false;
        require(serverMovement > 0.25, "Actual time stop wrote the reflected server player back to its frozen position");
        AcademyCraft.LOGGER.info("TEMPORAL_INPUT_ACTUAL_MOVEMENT client_distance={} server_distance={}",
                Math.sqrt(client.player.position().distanceToSqr(clientStart)), Math.sqrt(serverMovement));
        return true;
    }

    static void observeLockedCamera(Minecraft client) {
        if (client.player != null && client.gameRenderer.mainCamera().isDetached()) sawLockedCamera = true;
    }

    static boolean finish(Minecraft client) throws ReflectiveOperationException {
        if (failure != null) throw new IllegalStateException("Actual profile cleanup failed", failure);
        if (finishRequested) return finished;
        require(active(), "Actual source must remain active throughout off/on verification");
        require(sawLockedCamera, "Actual cinema camera was not observed after reflection was disabled");
        invoke("cn.shadowmaster.d.d.E", "b", new Class<?>[0]);
        finishRequested = true;
        var server = client.getSingleplayerServer();
        server.execute(() -> {
            try {
                invoke("cn.shadowmaster.a.O", "b", new Class<?>[0]);
                var owner = server.overworld().getEntity(ownerId);
                if (owner != null) owner.discard();
                finished = true;
            } catch (Throwable error) { failure = error; }
        });
        return false;
    }

    private static Object invoke(String type, String method, Class<?>[] signature, Object... values)
            throws ReflectiveOperationException {
        return Class.forName(type).getMethod(method, signature).invoke(null, values);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
