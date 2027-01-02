package org.academy.internal.client.ability.program;

import com.google.gson.JsonElement;
import net.minecraft.resources.Identifier;
import org.academy.api.client.ability.program.ModularProgramEditorSession;
import org.academy.api.client.ability.program.ProgramEditors;
import org.academy.api.client.ability.program.ProgramWindow;
import org.academy.api.common.ability.program.AbilityProgram;
import org.academy.api.common.ability.program.ProgramCatalogs.Definition;
import org.academy.api.common.ability.program.ProgramCatalogs.Entry;
import org.academy.api.common.ability.program.ProgramValueType;
import org.academy.internal.common.ability.program.AddonProgramCatalogs;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;

import java.util.List;
import java.util.Set;
import java.util.function.Function;

public final class AddonProgramEditors implements ProgramEditors {
    @Override
    public ProgramWindow open(ModularProgramEditorSession<ProgramWindow> session) {
        return new ModularProgramScreen(session);
    }

    @Override
    public boolean isSupportedCategoryId(Identifier category) {
        return AbilityProgramEditorClient.isSupportedCategoryId(category);
    }

    @Override
    public boolean isDeleteKey(int key) {
        return ModularProgramScreen.isDeleteKey(key);
    }

    @Override
    public boolean configurationOptionNeedsTooltip(float labelWidth, int availableWidth) {
        return ModularProgramScreen.configurationOptionNeedsTooltip(labelWidth, availableWidth);
    }

    @Override
    public int expandedConfigurationRowHeight(int detailLineCount) {
        return ModularProgramScreen.expandedConfigurationRowHeight(detailLineCount);
    }

    @Override
    public int categoryAccent(Identifier category) {
        return ModularProgramScreen.categoryAccent(category);
    }

    @Override
    public int portColor(ProgramValueType type) {
        return ModularProgramScreen.portColor(type);
    }

    @Override
    public List<Option> options(Entry entry, String field, JsonElement currentValue) {
        return ProgramConfigurationOptions.options((ProgramEditorNodeCatalog.Entry) entry, field, currentValue)
                .stream().map(option -> new Option(option.value(), option.label())).toList();
    }

    @Override
    public List<Card> cards(List<? extends Entry> entries, Set<Identifier> capabilities, boolean hasEntry, Layer layer, String query, Function<String, String> translate) {
        return ProgramPaletteCatalog.cards(entries.stream().map(ProgramEditorNodeCatalog.Entry.class::cast).toList(), capabilities, hasEntry, layer, query, translate)
                .stream().map(card -> new Card(card.id(), card.titleTranslationKey(), card.descriptionTranslationKey(),
                        card.group(), List.copyOf(card.members()), card.family())).toList();
    }

    @Override
    public List<Card> cards(List<? extends Entry> entries, Set<Identifier> capabilities, boolean hasEntry, Layer layer, String query, Function<String, String> translate, Function<Entry, String> entrySearchText) {
        return ProgramPaletteCatalog.cards(entries.stream().map(ProgramEditorNodeCatalog.Entry.class::cast).toList(), capabilities, hasEntry, layer, query, translate, entrySearchText::apply)
                .stream().map(card -> new Card(card.id(), card.titleTranslationKey(), card.descriptionTranslationKey(),
                        card.group(), List.copyOf(card.members()), card.family())).toList();
    }

    @Override
    public List<Kind> forCategory(Definition definition) {
        return ProgramTaskTemplates.forCategory(AddonProgramCatalogs.unwrap(definition));
    }

    @Override
    public List<Kind> available(Definition definition, Set<Identifier> capabilities) {
        return ProgramTaskTemplates.available(AddonProgramCatalogs.unwrap(definition), capabilities);
    }

    @Override
    public Set<Identifier> requiredCapabilities(Definition definition, Kind kind) {
        return ProgramTaskTemplates.requiredCapabilities(AddonProgramCatalogs.unwrap(definition), kind);
    }

    @Override
    public AbilityProgram create(AbilityProgram empty, Definition definition, Set<Identifier> capabilities, Kind kind) {
        return ProgramTaskTemplates.create(empty, AddonProgramCatalogs.unwrap(definition), capabilities, kind);
    }
}
