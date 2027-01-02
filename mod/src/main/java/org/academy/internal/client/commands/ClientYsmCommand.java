package org.academy.internal.client.commands;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.resources.ResourceProvider;
import net.neoforged.fml.loading.FMLPaths;
import org.academy.AcademyCraft;
import org.academy.internal.client.animation.YsmAnimations;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class ClientYsmCommand {
    private static final String CONTROLLER = "controller/academy.animation_controllers.json";

    private ClientYsmCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("academy")
                .then(Commands.literal("ysm").then(Commands.literal("adapt")
                        .then(Commands.argument("model", StringArgumentType.greedyString())
                                .executes(context -> adapt(context.getSource(),
                                        StringArgumentType.getString(context, "model")))))));
    }

    private static int adapt(CommandSourceStack source, String model) {
        var client = Minecraft.getInstance();
        var resources = client.getResourceManager();
        Util.ioPool().execute(() -> {
            try {
                var custom = FMLPaths.CONFIGDIR.get().resolve("yes_steve_model/custom").toRealPath();
                var output = export(custom, model, resources);
                client.execute(() -> source.sendSuccess(() ->
                        Component.translatable("command.academy.ysm.created", output.getFileName().toString()), false));
            } catch (IOException | RuntimeException failure) {
                AcademyCraft.LOGGER.warn("YSM model export failed", failure);
                client.execute(() -> source.sendFailure(Component.translatable("command.academy.ysm.failed",
                        model, failure.getMessage())));
            }
        });
        return 1;
    }

    private static Path export(Path custom, String model, ResourceProvider resources) throws IOException {
        var input = custom.resolve(model).toRealPath();
        if (!input.startsWith(custom) || input.equals(custom)) throw new IOException("Invalid model path");
        var name = input.getFileName().toString();
        boolean folder = Files.isDirectory(input);
        if (!folder && !name.toLowerCase(Locale.ROOT).endsWith(".zip")) {
            throw new IOException("Expected a YSM folder or ZIP");
        }
        var id = folder ? name : name.substring(0, name.length() - 4);
        var output = input.resolveSibling(id + "_academy.zip");
        if (Files.exists(output)) throw new IOException("File exists: " + output.getFileName());
        var temp = Files.createTempFile(input.getParent(), "academy-model-", ".tmp");
        try {
            if (folder) {
                writeModel(input, temp, id, resources);
            } else {
                try (var zip = FileSystems.newFileSystem(input)) {
                    writeModel(zip.getPath("/"), temp, id, resources);
                }
            }
            return Files.move(temp, output);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void writeModel(Path root, Path output, String id, ResourceProvider resources) throws IOException {
        var manifest = read(root, "ysm.json");
        var player = manifest.getAsJsonObject("files").getAsJsonObject("player");
        var geometry = read(root, player.getAsJsonObject("model").get("main").getAsString());
        var path = player.getAsJsonObject("animation").get("main").getAsString();
        var main = read(root, path);
        var controller = YsmAnimations.append(resources, geometry, main);
        if (!player.has("animation_controllers")) player.add("animation_controllers", new JsonArray());
        player.getAsJsonArray("animation_controllers").add(CONTROLLER);
        if (!manifest.has("metadata")) manifest.add("metadata", new JsonObject());
        var metadata = manifest.getAsJsonObject("metadata");
        var name = metadata.has("name") ? metadata.get("name").getAsString() : id;
        metadata.addProperty("name", name + " · ACR");
        var replacements = Map.of(root.resolve("ysm.json"), manifest, root.resolve(path).normalize(), main);
        try (var files = Files.walk(root);
             var zip = new ZipOutputStream(Files.newOutputStream(output))) {
            for (var file : files.filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)).toList()) {
                var entry = root.relativize(file).toString().replace('\\', '/');
                zip.putNextEntry(new ZipEntry(entry));
                var replacement = replacements.get(file);
                if (replacement == null) Files.copy(file, zip);
                else zip.write(replacement.toString().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            zip.putNextEntry(new ZipEntry(CONTROLLER));
            zip.write(controller.toString().getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
    }

    private static JsonObject read(Path root, String name) throws IOException {
        var file = root.resolve(name).toRealPath();
        if (!file.startsWith(root)) throw new IOException("Invalid YSM resource " + name);
        try (var reader = Files.newBufferedReader(file)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
