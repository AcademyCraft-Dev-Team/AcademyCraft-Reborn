package org.academy.internal.common.ability.program.compile;

import com.google.gson.JsonParser;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.*;
import org.jspecify.annotations.Nullable;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Stable bounded binary representation used by skill data and the program editor protocol.
 */
public final class ProgramBookCodec {
    public static final int MAX_PROGRAM_ENCODED_BYTES = 65_536;
    public static final int MAX_BOOK_ENCODED_BYTES = 1_048_576;
    private static final int VERSION = 1;
    private static final int PACKAGE_VERSION = 3;
    private static final int MAX_SLOTS = 16;
    private static final int MAX_NAME_BYTES = 256;
    private static final int MAX_IDENTIFIER_BYTES = 256;
    private static final int MAX_PORT_BYTES = 128;
    private static final int MAX_CONFIGURATION_BYTES = 8_192;

    private ProgramBookCodec() {
    }

    public static byte[] encode(ProgramBook book) {
        return encode(book, false);
    }

    public static byte[] encodePackageEdit(@Nullable AbilityProgram program, Map<String, ProgramPackage> packages) {
        encodeProgram(program);
        return encode(new ProgramBook(ProgramBook.CURRENT_SCHEMA_VERSION, 0, 0,
                List.of(new ProgramBook.Slot(program)), packages), true);
    }

    public static boolean isPackageEdit(byte @Nullable [] payload) {
        return payload != null && payload.length > 0 && payload[0] == PACKAGE_VERSION;
    }

    public static DecodeResult decodePackageLibrary(byte @Nullable [] encoded) {
        if (!isPackageEdit(encoded)) return malformed();
        var decoded = decode(encoded);
        var book = decoded.bookIfValid();
        if (book == null) return decoded;
        return book.schemaVersion() == ProgramBook.CURRENT_SCHEMA_VERSION && book.slots().size() == 1
                && book.slot(0).empty() ? decoded : malformed();
    }

    private static byte[] encode(ProgramBook book, boolean forcePackageVersion) {
        if (book == null) throw new IllegalArgumentException("Program book cannot be null");
        var packageVersion = forcePackageVersion || !book.packages().isEmpty();
        try {
            var output = new ByteArrayOutputStream();
            try (var data = new DataOutputStream(output)) {
                data.writeByte(packageVersion ? PACKAGE_VERSION : VERSION);
                data.writeInt(book.schemaVersion());
                data.writeLong(book.revision());
                data.writeByte(book.selectedSlot());
                requireCount(book.slots().size(), 1, MAX_SLOTS, "slot");
                data.writeByte(book.slots().size());
                for (var slot : book.slots()) {
                    var program = slot.program();
                    data.writeBoolean(program != null);
                    if (program != null) writeProgram(data, program);
                }
                if (packageVersion) {
                    data.writeByte(book.packages().size());
                    for (var item : new TreeMap<>(book.packages()).values()) {
                        writeString(data, item.name(), MAX_NAME_BYTES);
                        writeProgram(data, item.program());
                        writePorts(data, item.inputs());
                        writePorts(data, item.outputs());
                        if (output.size() > MAX_BOOK_ENCODED_BYTES) {
                            throw new IllegalArgumentException("Program book exceeds 1 MiB");
                        }
                    }
                }
            }
            var encoded = output.toByteArray();
            if (encoded.length > MAX_BOOK_ENCODED_BYTES) {
                throw new IllegalArgumentException("Program book exceeds 1 MiB");
            }
            return encoded;
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static byte[] encodeProgram(@Nullable AbilityProgram program) {
        var encoded = encode(new ProgramBook(
                ProgramBook.CURRENT_SCHEMA_VERSION,
                0,
                0,
                List.of(new ProgramBook.Slot(program))
        ));
        if (encoded.length > MAX_PROGRAM_ENCODED_BYTES) {
            throw new IllegalArgumentException("Ability program exceeds 64 KiB");
        }
        return encoded;
    }

    public static DecodeResult decode(byte @Nullable [] encoded) {
        if (encoded == null || encoded.length == 0) return malformed();
        if (encoded.length > MAX_BOOK_ENCODED_BYTES) {
            return new DecodeResult(null, Diagnostic.TOO_LARGE);
        }
        try (var data = new DataInputStream(new ByteArrayInputStream(encoded))) {
            var version = data.readUnsignedByte();
            if (version != VERSION && version != PACKAGE_VERSION) {
                return new DecodeResult(null, Diagnostic.UNSUPPORTED_VERSION);
            }
            var schemaVersion = data.readInt();
            var revision = data.readLong();
            var selectedSlot = data.readUnsignedByte();
            var slotCount = data.readUnsignedByte();
            requireCount(slotCount, 1, MAX_SLOTS, "slot");
            var slots = new ArrayList<ProgramBook.Slot>(slotCount);
            for (var slot = 0; slot < slotCount; slot++) {
                slots.add(new ProgramBook.Slot(data.readBoolean() ? readProgram(data) : null));
            }
            var packages = new HashMap<String, ProgramPackage>();
            if (version == PACKAGE_VERSION) {
                var count = data.readUnsignedByte();
                requireCount(count, 0, ProgramPackage.MAX_PACKAGES, "package");
                for (var index = 0; index < count; index++) {
                    var name = readString(data, MAX_NAME_BYTES);
                    var item = new ProgramPackage(name, readProgram(data), readPorts(data), readPorts(data));
                    if (packages.putIfAbsent(name, item) != null) return malformed();
                }
            }
            if (data.available() != 0) return malformed();
            return new DecodeResult(
                    new ProgramBook(schemaVersion, revision, selectedSlot, slots, packages),
                    Diagnostic.OK
            );
        } catch (IOException | RuntimeException exception) {
            return malformed();
        }
    }

    public static ProgramDecodeResult decodeProgram(byte @Nullable [] encoded) {
        if (encoded != null && encoded.length > MAX_PROGRAM_ENCODED_BYTES) {
            return new ProgramDecodeResult(null, Diagnostic.TOO_LARGE);
        }
        var decoded = decode(encoded);
        var book = decoded.bookIfValid();
        if (book == null) {
            return new ProgramDecodeResult(null, decoded.diagnostic);
        }
        if (book.slots().size() != 1 || !book.packages().isEmpty()) {
            return new ProgramDecodeResult(null, Diagnostic.MALFORMED);
        }
        return new ProgramDecodeResult(book.slot(0).program(), Diagnostic.OK);
    }

    private static void writePorts(DataOutputStream data, List<ProgramPackage.Port> ports) throws IOException {
        data.writeByte(ports.size());
        for (var port : ports) {
            writeString(data, port.name(), MAX_PORT_BYTES);
            writeString(data, port.type().id().toString(), MAX_IDENTIFIER_BYTES);
            data.writeBoolean(port.required());
        }
    }

    private static List<ProgramPackage.Port> readPorts(DataInputStream data) throws IOException {
        var count = data.readUnsignedByte();
        requireCount(count, 0, ProgramPackage.MAX_PORTS, "package port");
        var ports = new ArrayList<ProgramPackage.Port>(count);
        for (var index = 0; index < count; index++) {
            ports.add(new ProgramPackage.Port(readString(data, MAX_PORT_BYTES),
                    new ProgramValueType(parseIdentifier(readString(data, MAX_IDENTIFIER_BYTES))), data.readBoolean()));
        }
        return ports;
    }

    private static void writeProgram(DataOutputStream data, AbilityProgram program) throws IOException {
        data.writeInt(program.schemaVersion());
        data.writeLong(program.id().getMostSignificantBits());
        data.writeLong(program.id().getLeastSignificantBits());
        writeString(data, program.name(), MAX_NAME_BYTES);
        writeString(data, program.category().toString(), MAX_IDENTIFIER_BYTES);
        writeGraph(data, program.graph());
        writeLayout(data, program.editorLayout());
    }

    private static AbilityProgram readProgram(DataInputStream data) throws IOException {
        var schemaVersion = data.readInt();
        var id = new UUID(data.readLong(), data.readLong());
        var name = readString(data, MAX_NAME_BYTES);
        var category = parseIdentifier(readString(data, MAX_IDENTIFIER_BYTES));
        return new AbilityProgram(
                schemaVersion,
                id,
                name,
                category,
                readGraph(data),
                readLayout(data)
        );
    }

    private static void writeGraph(DataOutputStream data, ProgramGraph graph) throws IOException {
        requireCount(graph.nodes().size(), 0, ProgramLimits.DEFAULT.maxNodes(), "node");
        requireCount(graph.edges().size(), 0, ProgramLimits.DEFAULT.maxEdges(), "edge");
        data.writeShort(graph.nodes().size());
        for (var node : graph.nodes()) {
            data.writeInt(node.id());
            writeString(data, node.type().toString(), MAX_IDENTIFIER_BYTES);
            data.writeInt(node.schemaVersion());
            writeString(data, node.configuration().toString(), MAX_CONFIGURATION_BYTES);
        }
        data.writeShort(graph.edges().size());
        for (var edge : graph.edges()) {
            writeEndpoint(data, edge.from());
            writeEndpoint(data, edge.to());
        }
    }

    private static ProgramGraph readGraph(DataInputStream data) throws IOException {
        var nodeCount = data.readUnsignedShort();
        requireCount(nodeCount, 0, ProgramLimits.DEFAULT.maxNodes(), "node");
        var nodes = new ArrayList<ProgramGraph.Node>(nodeCount);
        for (var index = 0; index < nodeCount; index++) {
            nodes.add(new ProgramGraph.Node(
                    data.readInt(),
                    parseIdentifier(readString(data, MAX_IDENTIFIER_BYTES)),
                    data.readInt(),
                    JsonParser.parseString(readString(data, MAX_CONFIGURATION_BYTES))
            ));
        }
        var edgeCount = data.readUnsignedShort();
        requireCount(edgeCount, 0, ProgramLimits.DEFAULT.maxEdges(), "edge");
        var edges = new ArrayList<ProgramGraph.Edge>(edgeCount);
        for (var index = 0; index < edgeCount; index++) {
            edges.add(new ProgramGraph.Edge(readEndpoint(data), readEndpoint(data)));
        }
        return new ProgramGraph(nodes, edges);
    }

    private static void writeLayout(
            DataOutputStream data,
            ProgramEditorLayout layout
    ) throws IOException {
        requireCount(layout.nodePositions().size(), 0, ProgramLimits.DEFAULT.maxNodes(), "layout");
        var positions = layout.nodePositions().entrySet().stream()
                .sorted(Comparator.comparingInt(Map.Entry::getKey))
                .toList();
        data.writeShort(positions.size());
        for (var entry : positions) {
            data.writeInt(entry.getKey());
            data.writeDouble(entry.getValue().x());
            data.writeDouble(entry.getValue().y());
        }
    }

    private static ProgramEditorLayout readLayout(DataInputStream data) throws IOException {
        var count = data.readUnsignedShort();
        requireCount(count, 0, ProgramLimits.DEFAULT.maxNodes(), "layout");
        var positions = new HashMap<Integer, ProgramEditorLayout.NodePosition>();
        for (var index = 0; index < count; index++) {
            if (positions.putIfAbsent(
                    data.readInt(),
                    new ProgramEditorLayout.NodePosition(data.readDouble(), data.readDouble())
            ) != null) throw new IllegalArgumentException("Duplicate layout node");
        }
        return new ProgramEditorLayout(positions);
    }

    private static void writeEndpoint(
            DataOutputStream data,
            ProgramGraph.Endpoint endpoint
    ) throws IOException {
        data.writeInt(endpoint.nodeId());
        writeString(data, endpoint.port(), MAX_PORT_BYTES);
    }

    private static ProgramGraph.Endpoint readEndpoint(DataInputStream data) throws IOException {
        return new ProgramGraph.Endpoint(data.readInt(), readString(data, MAX_PORT_BYTES));
    }

    private static void writeString(DataOutputStream data, String value, int maximum) throws IOException {
        var encoded = value.getBytes(StandardCharsets.UTF_8);
        if (encoded.length > maximum) throw new IllegalArgumentException("Program string is too long");
        data.writeInt(encoded.length);
        data.write(encoded);
    }

    private static String readString(DataInputStream data, int maximum) throws IOException {
        var length = data.readInt();
        if (length < 0 || length > maximum || length > data.available()) {
            throw new IllegalArgumentException("Invalid program string length");
        }
        return new String(data.readNBytes(length), StandardCharsets.UTF_8);
    }

    private static Identifier parseIdentifier(String value) {
        var identifier = Identifier.tryParse(value);
        if (identifier == null) throw new IllegalArgumentException("Invalid program identifier");
        return identifier;
    }

    private static void requireCount(int count, int minimum, int maximum, String type) {
        if (count < minimum || count > maximum) {
            throw new IllegalArgumentException("Invalid program " + type + " count");
        }
    }

    private static DecodeResult malformed() {
        return new DecodeResult(null, Diagnostic.MALFORMED);
    }

    public enum Diagnostic {
        OK,
        TOO_LARGE,
        MALFORMED,
        UNSUPPORTED_VERSION
    }

    public record DecodeResult(@Nullable ProgramBook book, Diagnostic diagnostic) {
        public @Nullable ProgramBook bookIfValid() {
            return diagnostic == Diagnostic.OK ? book : null;
        }

        public boolean valid() {
            return bookIfValid() != null;
        }
    }

    public record ProgramDecodeResult(
            @Nullable AbilityProgram program,
            Diagnostic diagnostic
    ) {
        public boolean valid() {
            return diagnostic == Diagnostic.OK;
        }
    }
}
