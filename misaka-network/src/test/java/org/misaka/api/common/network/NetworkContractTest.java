package org.misaka.api.common.network;

import io.netty.buffer.ByteBuf;
import io.netty.util.ReferenceCounted;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.PacketFlow;
import net.neoforged.bus.api.IEventBus;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.misaka.api.common.network.future.packet.FutureRequestPacket;
import org.misaka.api.common.network.packet.*;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.ToolProvider;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class NetworkContractTest {
    record Signal() implements Serverbound {}
    record Both() implements Serverbound, Clientbound {}
    record Conflict() implements Serverbound, ServerboundRequest<Answer> {}
    record Query() implements ServerboundRequest<Answer> {}
    record Answer() {}
    interface Inherited<R> extends ClientboundRequest<R> {}
    record ReverseQuery() implements Inherited<Answer> {}

    @Test
    @SuppressWarnings("unchecked")
    void rpcValidationHandlesInheritedTypesAndNeverLeavesHalfARegistration() {
        var registry = new PacketRegistry("test");
        registry.serverbound("taken", Signal.class, () -> StreamCodec.unit(new Signal()));
        assertThrows(IllegalArgumentException.class, () -> registry.serverboundRpc("q", Query.class,
                () -> StreamCodec.unit(new Query()), "taken", Answer.class, () -> StreamCodec.unit(new Answer())));
        assertThrows(IllegalArgumentException.class, () -> registry.serverboundRpc("q", Query.class,
                () -> StreamCodec.unit(new Query()), "q", Answer.class, () -> StreamCodec.unit(new Answer())));
        var forged = (Class<Answer>) (Class<?>) String.class;
        var mismatch = assertThrows(IllegalArgumentException.class, () -> registry.serverboundRpc("q", Query.class,
                () -> StreamCodec.unit(new Query()), "a", forged, () -> StreamCodec.unit(new Answer())));
        assertTrue(mismatch.getMessage().contains(Answer.class.getName()), mismatch::getMessage);
        var rpc = registry.serverboundRpc("q", Query.class, () -> StreamCodec.unit(new Query()),
                "a", Answer.class, () -> StreamCodec.unit(new Answer()));
        assertSame(Answer.class, rpc.response().packetClass());
        assertThrows(IllegalArgumentException.class, () -> registry.clientboundRpc("reverse", ReverseQuery.class,
                () -> StreamCodec.unit(new ReverseQuery()), "a", Answer.class, () -> StreamCodec.unit(new Answer())));
        var reverse = registry.clientboundRpc("reverse", ReverseQuery.class, () -> StreamCodec.unit(new ReverseQuery()),
                "reply", Answer.class, () -> StreamCodec.unit(new Answer()));
        assertSame(Answer.class, reverse.response().packetClass());
    }

    @Test
    void registrationChecksDirectionPurposeUniquenessAndLazyCodecs() {
        var registry = new PacketRegistry("test");
        var calls = new AtomicInteger();
        var signal = registry.serverbound("signal", Signal.class, () -> {
            calls.incrementAndGet();
            return StreamCodec.unit(new Signal());
        });
        assertFalse(signal.acceptsOuter(PacketFlow.CLIENTBOUND));
        assertTrue(signal.acceptsOuter(PacketFlow.SERVERBOUND));
        assertEquals(0, calls.get());
        assertSame(signal.codec(), signal.codec());
        assertEquals(1, calls.get());
        assertThrows(IllegalArgumentException.class, () -> registry.clientbound("both", Both.class, () -> StreamCodec.unit(new Both())));
        assertThrows(IllegalArgumentException.class, () -> registry.serverbound("conflict", Conflict.class, () -> StreamCodec.unit(new Conflict())));
        var duplicate = registry.serverbound("duplicate", Signal.class, () -> StreamCodec.unit(new Signal()));
        assertThrows(IllegalStateException.class, () -> NetworkSystem.index(List.of(signal, duplicate)));
        var rpc = registry.serverboundRpc("q", Query.class, () -> StreamCodec.unit(new Query()),
                "a", Answer.class, () -> StreamCodec.unit(new Answer()));
        assertThrows(IllegalStateException.class, () -> NetworkSystem.index(List.of(rpc)));
        assertEquals(3, NetworkSystem.index(List.of(signal, rpc, rpc.response())).size());
        var envelope = PacketType.envelope(FutureRequestPacket.class, () -> FutureRequestPacket.CODEC);
        for (var flow : PacketFlow.values()) {
            assertTrue(envelope.acceptsOuter(flow));
            assertFalse(rpc.acceptsOuter(flow));
            assertFalse(rpc.response().acceptsOuter(flow));
        }
    }

    @Test
    void onlyMatchingDirectionsAndRpcSignaturesCompile(@TempDir Path output) throws Exception {
        var compiler = ToolProvider.getSystemJavaCompiler();
        var classpath = Stream.of(PacketRegistry.class, StreamCodec.class, ByteBuf.class, ReferenceCounted.class,
                        Nullable.class, IEventBus.class)
                .map(type -> type.getProtectionDomain().getCodeSource().getLocation())
                .map(url -> new File(url.getFile()).getAbsolutePath())
                .distinct().collect(Collectors.joining(File.pathSeparator));
        var header = """
                import org.misaka.api.common.network.packet.*;
                import org.misaka.api.common.network.NetworkSystem;
                import org.misaka.MisakaNetworkClient;
                import org.misaka.MisakaNetworkServer;
                import net.minecraft.network.codec.StreamCodec;
                class Example {
                    record Query() implements ServerboundRequest<Answer> {}
                    record Answer() {}
                    record Other() {}
                    record Up() implements Serverbound {}
                    record Down() implements Clientbound {}
                    void bind(PacketRegistry types) {
                        var rpc = types.serverboundRpc("q", Query.class, () -> StreamCodec.unit(new Query()),
                                "a", Answer.class, () -> StreamCodec.unit(new Answer()));
                        MisakaNetworkServer.FUTURE_MANAGER.register(rpc, (q, context) -> new Answer());
                        MisakaNetworkClient.FUTURE_MANAGER.send(new Query(), answer -> { Answer value = answer; });
                        MisakaNetworkClient.send(new Up());
                        new S2CPacket(new Down());
                """;
        var invalid = List.of(
                "MisakaNetworkClient.send(new Down());",
                "new S2CPacket(new Up());",
                "MisakaNetworkClient.send(new Query());",
                "new S2CPacket(new Answer());",
                "types.clientbound(\"up\", Up.class, () -> StreamCodec.unit(new Up()));",
                "types.serverbound(\"up\", Up.class, () -> StreamCodec.unit(new Down()));",
                "types.serverboundRpc(\"q\", Query.class, () -> StreamCodec.unit(new Query()), \"a\", Other.class, () -> StreamCodec.unit(new Other()));",
                "MisakaNetworkServer.FUTURE_MANAGER.register(rpc, (q, context) -> new Other());",
                "MisakaNetworkClient.FUTURE_MANAGER.register(rpc, (q, context) -> new Answer());",
                "PacketType<Other> byId = NetworkSystem.getPacketTypeById(1);",
                "PacketType<Other> byClass = NetworkSystem.getPacketType(Up.class);");
        var source = output.resolve("Example.java");
        var expected = new HashSet<Long>();
        for (int i = 0; i < invalid.size(); i++) expected.add(header.lines().count() + 1 + i);
        for (var errors : List.of(Set.<Long>of(), expected)) {
            Files.writeString(source, header + (errors.isEmpty() ? "" : String.join("\n", invalid)) + "\n}}");
            var diagnostics = new DiagnosticCollector<JavaFileObject>();
            try (var files = compiler.getStandardFileManager(diagnostics, null, null)) {
                var result = compiler.getTask(null, files, diagnostics, List.of("-proc:none", "-cp", classpath, "-d", output.toString()),
                        null, files.getJavaFileObjects(source)).call();
                var lines = diagnostics.getDiagnostics().stream().filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
                        .map(Diagnostic::getLineNumber).collect(Collectors.toSet());
                assertEquals(errors, lines, () -> diagnostics.getDiagnostics().toString());
                assertEquals(errors.isEmpty(), result);
            }
        }
    }
}
