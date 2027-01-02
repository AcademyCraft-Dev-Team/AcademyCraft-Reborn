package org.academy.hack.coremod.transform;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import java.io.IOException;
import java.lang.invoke.MethodHandles;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BiConsumer;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ExternalVitalRestrictionTest {
    private static byte[] bytes(Class<?> type) throws IOException {
        try (var resource = Objects.requireNonNull(type.getResourceAsStream("/" + Type.getInternalName(type) + ".class"))) {
            return resource.readAllBytes();
        }
    }

    private static ClassNode node(Class<?> type) throws IOException {
        var owner = new ClassNode();
        new ClassReader(bytes(type)).accept(owner, 0);
        return owner;
    }

    private static ExternalVitalFlowIndex index(Class<?>... types) throws IOException {
        var index = new ExternalVitalFlowIndex();
        for (var type : types) {
            var bytes = bytes(type);
            index.inspect(bytes, new String(bytes, StandardCharsets.ISO_8859_1));
        }
        index.finish();
        return index;
    }

    @Test
    void independentLimitsOnlyGuardSameKeySameValueAndLeaveSyncAlone() throws Exception {
        var index = index(Updates.class, State.class);
        var owner = node(Updates.class);
        assertEquals(2, ExternalVitalRestrictionTransformer.apply(owner, index));
        assertEquals(0, ExternalVitalRestrictionTransformer.apply(owner, index));
        var protectedMethods = new HashSet<String>();
        for (var method : owner.methods) {
            for (var instruction : method.instructions) {
                if (instruction instanceof MethodInsnNode call && call.name.equals("blockExternalIncrease")) {
                    protectedMethods.add(method.name);
                    call.owner = Type.getInternalName(Probe.class);
                } else if (instruction instanceof MethodInsnNode call && call.owner.equals(Type.getInternalName(State.class))) {
                    call.owner = Type.getInternalName(Probe.class);
                }
            }
        }
        assertEquals(Set.of("periodic", "reversed"), protectedMethods);
        var writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        owner.accept(writer);
        var type = MethodHandles.lookup().defineHiddenClass(writer.toByteArray(), true, MethodHandles.Lookup.ClassOption.NESTMATE).lookupClass();
        for (String name : protectedMethods) {
            var method = type.getDeclaredMethod(name, ServerPlayer.class, int.class);
            Probe.value = 2;
            Probe.calls.clear();
            method.invoke(null, null, 1);
            assertEquals(List.of("read", "check:2:1:3"), Probe.calls, name);
            Probe.calls.clear();
            method.invoke(null, null, -1);
            assertEquals(List.of("read", "check:2:-1:1", "write:1", "limit:1"), Probe.calls, name);
            Probe.calls.clear();
            method.invoke(null, null, 0);
            assertEquals(List.of("read", "check:1:0:1", "write:1", "limit:1"), Probe.calls, name);
        }
        assertFalse(index(State.class, Updates.class, State.class).target(owner.name));
    }

    @Test
    void sharedPacketOnlyFiltersProvenHeartCalculationWithoutChangingReceivedState() throws Exception {
        var index = index(Registry.class, Updates.class, State.class, Overlay.class, Other.class, Payload.class);
        var owner = node(Overlay.class);
        assertEquals(1, index.hud().size());
        assertFalse(index.target(Type.getInternalName(Other.class)));
        assertEquals(1, ExternalVitalRestrictionTransformer.apply(owner, index));
        assertEquals(0, ExternalVitalRestrictionTransformer.apply(owner, index));
        int sites = 0;
        for (var method : owner.methods)
            for (var instruction : method.instructions) {
                if (instruction instanceof MethodInsnNode call && call.name.equals("visibleExternalRestriction")) {
                    assertEquals("part", method.name);
                    call.owner = Type.getInternalName(Probe.class);
                    sites++;
                }
            }
        assertEquals(2, sites);
        var writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        owner.accept(writer);
        var type = MethodHandles.lookup().defineHiddenClass(writer.toByteArray(), true, MethodHandles.Lookup.ClassOption.NESTMATE).lookupClass();
        var stored = type.getDeclaredField("amount");
        var part = type.getDeclaredMethod("part", int.class, int.class, int.class);
        stored.setInt(null, 23);
        Probe.active = true;
        assertEquals(0, part.invoke(null, 4, 12, 24));
        assertEquals(23, stored.getInt(null));
        stored.setInt(null, 22);
        Probe.active = false;
        assertEquals(1, part.invoke(null, 4, 12, 24));
        assertEquals(22, stored.getInt(null));
        assertFalse(index(Payload.class, Overlay.class, State.class, Registry.class).target(owner.name));
        assertFalse(index(Payload.class, Updates.class, State.class, Registry.class, Registry.class).target(owner.name));
    }

    @Test
    void ambiguousChannelsOrUnrelatedPayloadComponentsAreNotOverlays() throws Exception {
        var name = Type.getInternalName(Overlay.class);
        assertFalse(index(Payload.class, State.class, Updates.class, SharedHandler.class, Overlay.class).target(name));
        assertFalse(index(State.class, Updates.class, Registry.class, Overlay.class).target(name));
        assertFalse(index(Payload.class, State.class, Updates.class, Registry.class, Overlay.class, Overlay.class).target(name));
        var index = index(Payload.class, State.class, Updates.class, Registry.class, Overlay.class);
        for (boolean wrongAxis : new boolean[]{true, false}) {
            var owner = node(Overlay.class);
            for (var method : owner.methods)
                for (var instruction : method.instructions) {
                    if (wrongAxis && instruction instanceof FieldInsnNode field && field.name.equals("x"))
                        field.name = "y";
                    if (!wrongAxis && instruction instanceof MethodInsnNode call && call.name.equals("vector"))
                        call.name = "position";
                }
            assertEquals(0, ExternalVitalRestrictionTransformer.apply(owner, index));
        }
    }

    static final class Probe {
        static final List<String> calls = new ArrayList<>();
        static int value;
        static boolean active;

        static int read(ServerPlayer player) {
            calls.add("read");
            return value;
        }

        static void write(ServerPlayer player, int next) {
            calls.add("write:" + next);
            value = next;
        }

        static void clamp(ServerPlayer player, int next) {
            calls.add("limit:" + next);
        }

        static boolean blockExternalIncrease(ServerPlayer player, int previous, int increment, int next) {
            calls.add("check:" + previous + ":" + increment + ":" + next);
            return increment > 0;
        }

        static int visibleExternalRestriction(int value) {
            return active ? 0 : value;
        }
    }

    record Payload(ResourceLocation channel, int id, Vec3 position, Vec3 vector) implements CustomPacketPayload {
        @Override
        public CustomPacketPayload.Type<Payload> type() {
            throw new UnsupportedOperationException();
        }
    }

    static final class State {
        static final ResourceLocation channel = ResourceLocation.fromNamespaceAndPath("test", "channel");
        static final ResourceLocation other = ResourceLocation.fromNamespaceAndPath("test", "other");

        static void send(ServerPlayer player, CustomPacketPayload payload) {
        }

        static int read(ServerPlayer player) {
            for (var tag : player.getTags()) if (tag.startsWith("x:")) return Integer.parseInt(tag.substring(2));
            return 0;
        }

        static void write(ServerPlayer player, int next) {
            for (var tag : new ArrayList<>(player.getTags())) if (tag.startsWith("x:")) player.removeTag(tag);
            if (next > 0) player.addTag("x:" + next);
            send(player, new Payload(channel, player.getId(), player.position(), new Vec3(next, 0, 0)));
        }

        static void clamp(ServerPlayer player, int next) {
            float limit = Math.max(1, player.getMaxHealth() - next);
            if (player.getHealth() > limit) player.setHealth(limit);
        }
    }

    static final class Updates {
        static Iterator<Integer> queue = Collections.emptyIterator();

        static void periodic(ServerPlayer player, int delta) {
            var next = Math.min(23, State.read(player) + delta);
            State.write(player, next);
            State.clamp(player, next);
        }

        static void reversed(ServerPlayer player, int delta) {
            var next = delta + State.read(player);
            State.write(player, next);
            State.clamp(player, next);
        }

        static void sync(ServerPlayer player) {
            var next = State.read(player);
            State.write(player, next);
            State.clamp(player, next);
        }

        static void reconcile(ServerPlayer player, int authoritative) {
            var old = State.read(player);
            var next = old + (authoritative - old);
            State.write(player, next);
            State.clamp(player, next);
        }

        static void repay(ServerPlayer player) {
            var next = State.read(player) - 1;
            State.write(player, next);
            State.clamp(player, next);
        }

        static void mixed(ServerPlayer player) {
            var next = State.read(player) + 1;
            State.write(player, next);
            State.clamp(player, next);
            sync(player);
        }

        static void mismatch(ServerPlayer player) {
            var next = State.read(player) + 1;
            State.write(player, next);
            State.clamp(player, next + 1);
        }

        static void narrowed(ServerPlayer player) {
            var next = (byte) (State.read(player) + 1);
            State.write(player, next);
            State.clamp(player, next);
        }

        static void unrelatedWork(ServerPlayer player) {
            var next = State.read(player) + 1;
            State.write(player, next);
            queue.next();
            State.clamp(player, next);
        }
    }

    static final class Registry {
        static void bind(Map<ResourceLocation, BiConsumer<ClientLevel, Payload>> map) {
            map.put(State.channel, Overlay::receive);
            map.put(State.other, Other::receive);
        }
    }

    static final class SharedHandler {
        static void bind(Map<ResourceLocation, BiConsumer<ClientLevel, Payload>> map) {
            map.put(State.channel, Overlay::receive);
            map.put(State.other, Overlay::receive);
        }
    }

    static final class Other {
        static void receive(ClientLevel level, Payload payload) {
        }
    }

    static final class Overlay {
        static int amount;
        static int paid;
        static @Nullable LocalPlayer player;

        static void receive(ClientLevel level, Payload payload) {
            int next = (int) payload.vector().x;
            if (next < amount && player != null) paid = (int) Math.floor(player.getMaxHealth()) - amount;
            amount = next;
        }

        static int part(int heart, int count, int max) {
            if (amount <= 0 || heart >= count) return 0;
            return heart * 2 >= max - amount ? 1 : 0;
        }

        static boolean render(GuiGraphics graphics, int count, int max) {
            return part(0, count, max) > 0;
        }
    }
}
