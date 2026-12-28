package org.academy.internal.client.ability.program;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.ProgramPortDefinition;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.academy.api.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.internal.common.ability.program.ProgramFactorCatalog;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;

import static org.academy.internal.common.ability.program.editor.DeclaredProgramCatalogFixture.assertEntry;
import static org.junit.jupiter.api.Assertions.*;

class ProgramPortTextTest {
    private static final String PREFIX = "screen.academy.program.";

    @Test
    void everyBuiltinDataPortHasALocalizedPurposeAndTypeInBothLanguages() throws IOException {
        var languages = Map.of("zh_cn", language("zh_cn"), "en_us", language("en_us"));
        var seen = new HashSet<ResourceLocation>();
        for (var definition : AbilityProgramDefinitions.all()) {
            for (var entry : definition.editorCatalog().entries()) {
                if (!seen.add(entry.id())) continue;
                var labels = new ProgramPortText(entry, entry.defaultConfiguration());
                for (var port : entry.defaultSchema().inputs()) checkPort(entry, labels, port, true, languages);
                for (var port : entry.defaultSchema().outputs()) checkPort(entry, labels, port, false, languages);
            }
        }
    }

    @Test
    void selectionUsesTheConfiguredMemberKindAndRetainsBothCornerPurposes() throws IOException {
        var catalog = AbilityProgramDefinitions.require(AcademyCraft.academy("accelerator")).editorCatalog();
        var entry = assertEntry(catalog, CommonProgramNodeIds.FACTOR_BOX_TARGETS);
        var configuration = entry.defaultConfiguration().getAsJsonObject();
        var zh = language("zh_cn");
        for (var kind : Map.of("block", "向量集合", "entity", "实体集合", "structure", "结构集合").entrySet()) {
            configuration.addProperty("kind", kind.getKey());
            var ports = new ProgramPortText(entry, configuration);
            assertEquals("【选中目标】" + kind.getValue(), render(ports.label("value", ProgramValueTypes.FACTOR_COLLECTION, false), zh));
            assertEquals("【起点】向量", render(ports.label("from", ProgramValueTypes.VECTOR, true), zh));
            assertEquals("【终点】向量", render(ports.label("to", ProgramValueTypes.VECTOR, true), zh));
        }
    }

    @Test
    void chatAndStringOperationsNameOneTypeWhileFlowKeepsItsOwnLabel() throws IOException {
        var catalog = AbilityProgramDefinitions.require(AcademyCraft.academy("accelerator")).editorCatalog();
        var zh = language("zh_cn");
        var en = language("en_us");
        var chatRead = ProgramFactorCatalog.variant(CommonProgramNodeIds.CHAT_READ);
        assertNotNull(chatRead);
        for (var id : new ResourceLocation[]{CommonProgramNodeIds.CHAT_TEXT, CommonProgramNodeIds.CHAT_TRIGGER_MESSAGE,
                chatRead}) {
            var entry = assertEntry(catalog, id);
            var labels = new ProgramPortText(entry, entry.defaultConfiguration());
            var label = labels.label("text", ProgramValueTypes.TEXT, id.equals(CommonProgramNodeIds.CHAT_TEXT));
            assertEquals("【消息内容】字符串", render(label, zh));
            assertEquals("[Message] String", render(label, en));
        }
        var constant = assertEntry(catalog, CommonProgramNodeIds.TEXT_CONSTANT);
        assertEquals("【值】字符串", render(new ProgramPortText(constant, constant.defaultConfiguration())
                .label("value", ProgramValueTypes.TEXT, false), zh));
        var action = assertEntry(catalog, CommonProgramNodeIds.CHAT_TEXT);
        assertEquals("流程", render(new ProgramPortText(action, action.defaultConfiguration())
                .label("flow", ProgramValueTypes.FLOW, false), zh));
    }

    private static void checkPort(ProgramEditorNodeCatalog.Entry entry, ProgramPortText labels,
                                  ProgramPortDefinition port, boolean input, Map<String, JsonObject> languages) {
        var label = labels.label(port.name(), port.type(), input);
        var context = entry.id() + "/" + port.name();
        var contents = assertInstanceOf(TranslatableContents.class, label.getContents(), context);
        if (!port.type().equals(ProgramValueTypes.FLOW)) assertEquals(PREFIX + "port.typed", contents.getKey(), context);
        languages.forEach((locale, translations) -> assertFalse(render(label, translations).isBlank(), context + "/" + locale));
    }

    private static String render(Component label, JsonObject translations) {
        var contents = assertInstanceOf(TranslatableContents.class, label.getContents());
        var translation = translations.get(contents.getKey());
        assertNotNull(translation, contents.getKey());
        var arguments = contents.getArgs().clone();
        for (int i = 0; i < arguments.length; i++) {
            if (arguments[i] instanceof Component nested) arguments[i] = render(nested, translations);
        }
        return String.format(Locale.ROOT, translation.getAsString(), arguments);
    }

    private static JsonObject language(String locale) throws IOException {
        try (var reader = Files.newBufferedReader(Path.of("src/main/resources/assets/academy/lang/" + locale + ".json"))) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
