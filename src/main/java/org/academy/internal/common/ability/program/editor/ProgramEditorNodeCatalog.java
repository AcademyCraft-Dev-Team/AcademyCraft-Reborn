package org.academy.internal.common.ability.program.editor;

import org.academy.internal.common.ability.program.ProgramFactorAbilityNodes;
import org.academy.internal.common.ability.program.ProgramFactorAlgebra;
import org.academy.internal.common.ability.program.ProgramFactorNodes;
import org.academy.internal.common.ability.program.ProgramFactorSpatialNodes;
import org.academy.internal.common.ability.program.ProgramPackageNodes;
import org.academy.internal.common.ability.program.ProgramSamplingNodes;
import org.academy.internal.common.ability.program.ProgramTriggers;
import org.academy.internal.common.ability.program.ProgramFactorCatalog;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeCatalog;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.internal.common.ability.program.ProgramNodeExtensionIndex;
import org.academy.internal.common.ability.program.registry.ProgramNodeLookup;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeIds;
import org.academy.internal.common.ability.aeromanip.program.AeromanipProgramNodeIds;
import org.academy.internal.common.ability.electromaster.program.ElectromasterProgramNodeIds;


import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.ProgramNodeExtension;
import org.academy.api.common.ability.program.ProgramNodeRole;
import org.academy.api.common.ability.program.ProgramNodeSchema;
import org.academy.api.common.ability.program.ProgramNodeType;
import org.academy.internal.common.ability.program.ProgramGroupAction;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.academy.api.server.ability.program.ProgramSkillCasting;
import org.jspecify.annotations.Nullable;

import java.util.*;

/**
 * Editor-facing metadata for the shared algebra and one ability category.
 *
 * <p>Execution types remain the source of truth for schemas. This catalog only adds deterministic
 * defaults and presentation groups, then verifies every default through the node's real codec.</p>
 */
public final class ProgramEditorNodeCatalog implements ProgramNodeLookup {
    private static final Comparator<Entry> PRESENTATION_ORDER = Comparator.comparing(Entry::group)
            .thenComparing(entry -> entry.group() == Group.ACTION && entry.categoryRestricted())
            .thenComparingInt(entry -> ProgramNodeWorksheetOrder.index(entry.id()))
            .thenComparing(entry -> entry.id().toString());
    private final Identifier category;
    private final Map<Identifier, Entry> entries;
    private final List<Entry> orderedEntries;

    ProgramEditorNodeCatalog(Identifier category, Map<Identifier, Entry> entries) {
        this.category = category;
        this.entries = Map.copyOf(entries);
        orderedEntries = entries.values().stream()
                .sorted(PRESENTATION_ORDER)
                .toList();
    }

    public Identifier category() {
        return category;
    }

    public List<Entry> entries() {
        var resolved = resolvedEntries();
        if (resolved == entries) return orderedEntries;
        return resolved.values().stream()
                .sorted(PRESENTATION_ORDER)
                .toList();
    }

    public @Nullable Entry entry(Identifier id) {
        return resolvedEntries().get(id);
    }

    @Override
    public @Nullable ProgramNodeType<?> find(Identifier id) {
        var entry = resolvedEntries().get(id);
        return entry == null ? null : entry.type();
    }

    public @Nullable ProgramNodeSchema schema(Identifier id, JsonElement configuration) {
        var entry = resolvedEntries().get(id);
        return entry == null ? null : decodeSchema(entry.type(), configuration);
    }

    /**
     * Decodes and re-encodes configuration so codecs can migrate and discard legacy fields.
     */
    public @Nullable JsonElement normalizeConfiguration(
            Identifier id,
            JsonElement configuration
    ) {
        var entry = resolvedEntries().get(id);
        return entry == null ? null : normalize(entry.type(), configuration);
    }

    private Map<Identifier, Entry> resolvedEntries() {
        var extensions = ProgramNodeExtensionIndex.snapshot(category).registrations();
        if (extensions.isEmpty()) return entries;
        var resolved = new HashMap<>(entries);
        for (var registration : extensions) {
            if (resolved.containsKey(registration.id())) continue;
            var metadata = registration.editorMetadata();
            put(
                    resolved,
                    registration.id(),
                    registration.extension(),
                    metadata.defaultConfiguration(),
                    Group.valueOf(metadata.group().name()),
                    metadata.translationKey(),
                    metadata.portTranslationPrefix(),
                    metadata.visible(),
                    metadata
            );
        }
        return Map.copyOf(resolved);
    }

    public static Builder builder(Identifier category) {
        return new Builder(category);
    }

    private static void put(
            Map<Identifier, Entry> entries,
            Identifier id,
            ProgramNodeType<?> type,
            JsonElement defaultConfiguration,
            Group group,
            String translationKey,
            String portTranslationPrefix,
            boolean visible,
            @Nullable Object metadata
    ) {
        visible = visible && !replacedByCommonTarget(id) && !replacedByCommonFilter(id)
                && !(type instanceof ProgramNodeExtension<?> extension && extension.requiresMigration());
        var schema = decodeSchema(type, defaultConfiguration);
        if (schema == null) {
            throw new IllegalStateException("Invalid editor default for program node " + id);
        }
        var entry = new Entry(
                id,
                type,
                defaultConfiguration,
                schema,
                ProgramNodeWorksheetOrder.group(id, group),
                displayName(id),
                translationKey,
                portTranslationPrefix,
                visible,
                metadata
        );
        if (entries.putIfAbsent(id, entry) != null) {
            throw new IllegalStateException("Duplicate editor node " + id);
        }
    }

    private static JsonElement commonDefault(Identifier id) {
        if (ProgramPackageNodes.isCall(id)
                || ProgramPackageNodes.isBoundary(id)) {
            return ProgramPackageNodes.defaultConfig(id);
        }
        var configuration = ProgramFactorAbilityNodes.defaultConfiguration(id);
        if (configuration.isEmpty()) {
            configuration = ProgramFactorNodes.defaultConfiguration(id);
        }
        if (configuration.isEmpty()) {
            configuration = ProgramFactorSpatialNodes.defaultConfiguration(id);
        }
        if (configuration.isEmpty()) {
            configuration = ProgramFactorAlgebra.defaultConfiguration(id);
        }
        if (id.equals(CommonProgramNodeIds.SCALAR_CONSTANT)) {
            configuration.addProperty("type", "integer");
            configuration.addProperty("value", "0");
        } else if (id.equals(CommonProgramNodeIds.NUMERIC_ARITHMETIC)) {
            configuration.addProperty("type", "integer");
            configuration.addProperty("operator", "add");
        } else if (id.equals(CommonProgramNodeIds.NUMERIC_CONVERT)) {
            configuration.addProperty("source_type", "float");
            configuration.addProperty("target_type", "integer");
        } else if (id.equals(CommonProgramNodeIds.NUMERIC_COMPARE)) {
            configuration.addProperty("type", "integer");
            configuration.addProperty("operator", "equal");
        } else if (id.equals(CommonProgramNodeIds.RANDOM_NUMBER)) {
            configuration.addProperty("type", "integer");
            configuration.addProperty("lower", "0");
            configuration.addProperty("upper", "100");
        } else if (id.equals(CommonProgramNodeIds.VEC3_OPERATION)) {
            configuration.addProperty("type", "direction");
            configuration.addProperty("operator", "add");
        } else if (id.equals(CommonProgramNodeIds.ENTITY_DATA)) {
            configuration.addProperty("data", "health");
        } else if (id.equals(CommonProgramNodeIds.DEBUG_OUTPUT)) {
            configuration.addProperty("value_type", "entity");
            configuration.addProperty("text", "{value}");
            configuration.addProperty("audience", "self");
        } else if (id.equals(CommonProgramNodeIds.SORT_POINTS_BY_DISTANCE)) {
            configuration.addProperty("type", "entity");
            configuration.addProperty("order", "ascending");
        } else if (id.equals(CommonProgramNodeIds.BOOLEAN_CONSTANT)) {
            configuration.addProperty("value", false);
        } else if (id.equals(CommonProgramNodeIds.INTEGER_CONSTANT)
                || id.equals(CommonProgramNodeIds.FLOAT_CONSTANT)) {
            configuration.addProperty("value", 0);
        } else if (id.equals(CommonProgramNodeIds.BIG_INTEGER_CONSTANT)) {
            configuration.addProperty("value", "0");
        } else if (id.equals(CommonProgramNodeIds.TEXT_CONSTANT)) {
            configuration.addProperty("value", "");
        } else if (id.equals(CommonProgramNodeIds.TAG_CONSTANT)) {
            configuration.addProperty("value", "minecraft:mineable/pickaxe");
        } else if (id.equals(CommonProgramNodeIds.SAMPLE_VALUE)) {
            return ProgramSamplingNodes.defaults();
        } else if (id.equals(CommonProgramNodeIds.VARIABLE_GET)
                || id.equals(CommonProgramNodeIds.VARIABLE_SET)) {
            configuration.addProperty("name", "value");
            configuration.addProperty("type", ProgramValueTypes.BOOLEAN.id().toString());
        } else if (id.equals(CommonProgramNodeIds.SHARED_VARIABLE_GET)
                || id.equals(CommonProgramNodeIds.SHARED_VARIABLE_SET)) {
            configuration.addProperty("name", "value");
            configuration.addProperty("type", ProgramValueTypes.TEXT.id().toString());
        } else if (id.equals(CommonProgramNodeIds.SHARED_VARIABLE_CLEAR)) {
            configuration.addProperty("name", "value");
        } else if (id.equals(CommonProgramNodeIds.CHAT_READ)) {
            configuration.addProperty("distance", 0);
            configuration.addProperty("start", 0);
            configuration.addProperty("length", 256);
        } else if (id.equals(CommonProgramNodeIds.TRIGGER_CHAT)) {
            configuration.addProperty("mode", "any");
            configuration.addProperty("keyword", "");
            configuration.addProperty("ignore_case", false);
            configuration.addProperty("sender", "all");
        } else if (id.equals(CommonProgramNodeIds.TEXT_COMPARE)) {
            configuration.addProperty("mode", "equals");
            configuration.addProperty("ignore_case", false);
        } else if (id.equals(CommonProgramNodeIds.TEXT_SPLIT)) {
            configuration.addProperty("mode", "sentence");
            configuration.addProperty("delimiter", ",");
            configuration.addProperty("fragment_index", 0);
            configuration.addProperty("trim", true);
            configuration.addProperty("skip_empty", true);
        } else if (id.equals(CommonProgramNodeIds.TEXT_TO_VEC3)) {
            configuration.addProperty("type", "world_position");
            configuration.addProperty("mode", "extract");
            configuration.addProperty("match_index", 0);
        } else if (id.equals(CommonProgramNodeIds.SELECT_VALUE)) {
            configuration.addProperty("type", ProgramValueTypes.BOOLEAN.id().toString());
        } else if (id.equals(CommonProgramNodeIds.FILTER_ENTITY_TYPE)) {
            configuration.addProperty("type", "living");
        } else if (id.equals(CommonProgramNodeIds.FILTER_ENTITY_EXACT)) {
            configuration.addProperty("selectors", "minecraft:player");
        } else if (id.equals(CommonProgramNodeIds.FILTER_BLOCK_EXACT)) {
            configuration.addProperty("selectors", "minecraft:stone");
        } else if (id.equals(CommonProgramNodeIds.FILTER_STRUCTURE_BLOCKS)) {
            configuration.addProperty("selectors", "minecraft:iron_block");
            configuration.addProperty("match", "any");
        } else if (id.equals(CommonProgramNodeIds.FILTER_STRUCTURE_SOURCE)) {
            configuration.addProperty("source_mode", "owned_by_caster");
            configuration.addProperty("skill", "academy:kinetic_throw");
        } else if (id.equals(CommonProgramNodeIds.LOOK_TARGET)) {
            configuration.addProperty("target_type", "entity");
        } else if (id.equals(CommonProgramNodeIds.ENTITY_POSITION)) {
            configuration.addProperty("anchor", "feet");
        } else if (id.equals(CommonProgramNodeIds.BLOCK_NORMAL)) {
            configuration.addProperty("mode", "view");
        } else if (id.equals(CommonProgramNodeIds.TRIGGER_LOOP)) {
            configuration.addProperty("enabled", true);
            configuration.addProperty("interval", ProgramTriggers.DEFAULT_LOOP_INTERVAL);
        } else if (id.equals(CommonProgramNodeIds.TRIGGER_MOVEMENT)) {
            configuration.addProperty("condition", "jump");
        } else if (id.equals(CommonProgramNodeIds.TRIGGER_HEALTH_THRESHOLD)) {
            configuration.addProperty("mode", "below");
            configuration.addProperty("threshold", 10.0f);
        } else if (id.equals(CommonProgramNodeIds.WORLD_POSITION_CONSTANT)) {
            configuration.addProperty("dimension", "minecraft:overworld");
            configuration.addProperty("x", 0.0);
            configuration.addProperty("y", 0.0);
            configuration.addProperty("z", 0.0);
        } else if (id.equals(CommonProgramNodeIds.BLOCK_POSITION_CONSTANT)) {
            configuration.addProperty("dimension", "minecraft:overworld");
            configuration.addProperty("x", 0);
            configuration.addProperty("y", 0);
            configuration.addProperty("z", 0);
        } else if (id.equals(CommonProgramNodeIds.WORLD_POSITION_CONSTRUCT)
                || id.equals(CommonProgramNodeIds.BLOCK_POSITION_CONSTRUCT)) {
            configuration.addProperty("dimension", "minecraft:overworld");
        } else if (id.equals(CommonProgramNodeIds.DIRECTION_CONSTANT) || id.equals(CommonProgramNodeIds.VECTOR_CONSTRUCT)) {
            configuration.addProperty("x", 0.0);
            configuration.addProperty("y", 0.0);
            configuration.addProperty("z", id.equals(CommonProgramNodeIds.DIRECTION_CONSTANT) ? 1.0 : 0.0);
        } else if (id.getPath().contains("/collection/")
                && id.getPath().endsWith("/empty")) {
            configuration.addProperty("inputs", 0);
        }
        return configuration;
    }

    private static Group commonGroup(Identifier id, ProgramNodeRole role) {
        var path = id.getPath();
        if (path.equals("program/core/collection/factor_foreach")) return Group.FLOW;
        if (id.equals(CommonProgramNodeIds.CASTER)
                || id.equals(CommonProgramNodeIds.DAMAGE_ATTACKER)
                || id.equals(CommonProgramNodeIds.LOOK_TARGET)
                || path.contains("/spatial/")
                || path.contains("/query/")) return Group.TARGET;
        if (role == ProgramNodeRole.CONTROL || role == ProgramNodeRole.ENTRY
                || path.contains("/flow/")) return Group.FLOW;
        if (role == ProgramNodeRole.ACTION || path.contains("/action/")) return Group.ACTION;
        if (path.contains("/collection/")) return Group.COLLECTION;
        if (path.contains("/filter/")) return Group.FILTER;
        if (path.contains("/logic/") || path.contains("/state/")) return Group.LOGIC;
        return Group.VALUE;
    }

    private static boolean commonVisible(Identifier id) {
        if (retiredAction(id)) return false;
        if (ProgramPackageNodes.isBoundary(id)
                || ProgramPackageNodes.isCall(id)) return false;
        return !List.of(
                CommonProgramNodeIds.INTEGER_CONSTANT,
                CommonProgramNodeIds.BIG_INTEGER_CONSTANT,
                CommonProgramNodeIds.INTEGER_ADD,
                CommonProgramNodeIds.INTEGER_SUBTRACT,
                CommonProgramNodeIds.INTEGER_MULTIPLY,
                CommonProgramNodeIds.INTEGER_DIVIDE,
                CommonProgramNodeIds.INTEGER_MODULO,
                CommonProgramNodeIds.INTEGER_EQUAL,
                CommonProgramNodeIds.INTEGER_LESS,
                CommonProgramNodeIds.INTEGER_LESS_EQUAL,
                CommonProgramNodeIds.INTEGER_GREATER,
                CommonProgramNodeIds.INTEGER_GREATER_EQUAL,
                CommonProgramNodeIds.BIG_INTEGER_ADD,
                CommonProgramNodeIds.BIG_INTEGER_SUBTRACT,
                CommonProgramNodeIds.BIG_INTEGER_MULTIPLY,
                CommonProgramNodeIds.BIG_INTEGER_DIVIDE,
                CommonProgramNodeIds.BIG_INTEGER_MODULO,
                CommonProgramNodeIds.BIG_INTEGER_EQUAL,
                CommonProgramNodeIds.BIG_INTEGER_LESS,
                CommonProgramNodeIds.BIG_INTEGER_LESS_EQUAL,
                CommonProgramNodeIds.BIG_INTEGER_GREATER,
                CommonProgramNodeIds.BIG_INTEGER_GREATER_EQUAL,
                CommonProgramNodeIds.FLOAT_ADD,
                CommonProgramNodeIds.FLOAT_SUBTRACT,
                CommonProgramNodeIds.FLOAT_MULTIPLY,
                CommonProgramNodeIds.FLOAT_DIVIDE,
                CommonProgramNodeIds.FLOAT_MODULO,
                CommonProgramNodeIds.FLOAT_EQUAL,
                CommonProgramNodeIds.FLOAT_LESS,
                CommonProgramNodeIds.FLOAT_LESS_EQUAL,
                CommonProgramNodeIds.FLOAT_GREATER,
                CommonProgramNodeIds.FLOAT_GREATER_EQUAL
        ).contains(id);
    }

    private static boolean retiredAction(Identifier id) {
        return switch (id.getPath()) {
            case "program/core/action/factor_airflow_push", "program/core/action/vector_kinetic_strike" -> true;
            default -> false;
        };
    }

    private static boolean replacedByCommonTarget(Identifier id) {
        var path = id.getPath();
        return path.endsWith("/target/caster")
                || path.endsWith("/target/look_target")
                || path.endsWith("/target/look_living");
    }

    private static boolean replacedByCommonFilter(Identifier id) {
        return switch (id.getPath()) {
            case "program/filter/alive",
                 "program/filter/distance",
                 "program/filter/allies",
                 "program/filter/enemies",
                 "program/filter/targeted_by",
                 "program/filter/hostile_to",
                 "program/filter/last_damaged_by",
                 "program/filter/entity_type",
                 "program/filter/health",
                 "program/filter/health_below",
                 "program/filter/has_target",
                 "program/filter/visible_from" -> true;
            default -> false;
        };
    }

    private static String displayName(Identifier id) {
        var path = id.getPath()
                .replaceFirst("^program/core/", "")
                .replaceFirst("^program/", "");
        var pieces = path.split("/");
        var shown = pieces[pieces.length - 1].replace('_', ' ');
        if (pieces.length > 1 && (shown.equals("equal") || shown.equals("contains")
                || shown.equals("size") || shown.equals("get") || shown.equals("foreach"))) {
            shown = pieces[pieces.length - 2].replace('_', ' ') + " " + shown;
        }
        return shown;
    }

    private static <C> @Nullable ProgramNodeSchema decodeSchema(
            ProgramNodeType<C> type,
            JsonElement configuration
    ) {
        try {
            var decoded = type.configurationCodec()
                    .parse(JsonOps.INSTANCE, configuration)
                    .result()
                    .orElse(null);
            return decoded == null ? null : type.resolvedSchema(decoded);
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private static <C> @Nullable JsonElement normalize(
            ProgramNodeType<C> type,
            JsonElement configuration
    ) {
        try {
            var decoded = type.configurationCodec()
                    .parse(JsonOps.INSTANCE, configuration)
                    .result()
                    .orElse(null);
            return decoded == null ? null : type.configurationCodec()
                    .encodeStart(JsonOps.INSTANCE, decoded)
                    .result()
                    .orElse(null);
        } catch (RuntimeException exception) {
            return null;
        }
    }

    public enum Group {
        TARGET,
        COLLECTION,
        FILTER,
        LOGIC,
        FLOW,
        ACTION,
        VALUE
    }

    /** Presentation only; it never changes lookup, graph validation or execution availability. */
    public enum PresentationStatus {
        AVAILABLE(null, null),
        INTERNAL(null, null),
        RETIRED("screen.academy.program.presentation.retired",
                "screen.academy.program.presentation.retired.description"),
        COMPATIBILITY("screen.academy.program.presentation.compatibility",
                "screen.academy.program.presentation.compatibility.description"),
        UNRELEASED("screen.academy.program.presentation.unreleased",
                "screen.academy.program.presentation.unreleased.description");

        private final @Nullable String titleTranslationKey;
        private final @Nullable String descriptionTranslationKey;

        PresentationStatus(@Nullable String titleTranslationKey, @Nullable String descriptionTranslationKey) {
            this.titleTranslationKey = titleTranslationKey;
            this.descriptionTranslationKey = descriptionTranslationKey;
        }

        public @Nullable String titleTranslationKey() { return titleTranslationKey; }
        public @Nullable String descriptionTranslationKey() { return descriptionTranslationKey; }
    }

    private record CastSelection(Identifier category) {
    }

    public record Entry(
            Identifier id,
            ProgramNodeType<?> type,
            JsonElement defaultConfiguration,
            ProgramNodeSchema defaultSchema,
            Group group,
            String displayName,
            String translationKey,
            String portTranslationPrefix,
            boolean visible,
            @Nullable Object metadata
    ) {
        public Entry {
            defaultConfiguration = defaultConfiguration.deepCopy();
            if (translationKey == null || translationKey.isBlank()) {
                throw new IllegalArgumentException("Editor node translation key cannot be blank");
            }
            if (portTranslationPrefix == null || portTranslationPrefix.isBlank()) {
                throw new IllegalArgumentException("Editor port translation prefix cannot be blank");
            }
        }

        @Override
        public JsonElement defaultConfiguration() {
            var result = defaultConfiguration.deepCopy();
            if (metadata instanceof CastSelection && result.isJsonObject()) {
                var skills = castSkills();
                if (!skills.isEmpty()) result.getAsJsonObject().addProperty("skill", skills.getFirst().toString());
            }
            return result;
        }

        public List<Identifier> castSkills() {
            return metadata instanceof CastSelection(var castCategory)
                    ? ProgramSkillCasting.skillsForCategory(castCategory) : ProgramSkillCasting.skills();
        }

        /**
         * Identifies the three built-in experimental restoration entries exactly. Similar
         * extension paths retain their own behavior and must not inherit this status.
         * Hidden entries remain loadable and editable; compatibility describes their palette
         * presentation rather than asserting that every extension is deprecated.
         */
        public PresentationStatus presentationStatus() {
            if (ProgramPackageNodes.isCall(id)
                    || ProgramPackageNodes.isBoundary(id)) {
                return PresentationStatus.INTERNAL;
            }
            if (id.equals(AcceleratorProgramNodeIds.STRUCTURE_STATICIZE)
                    || id.equals(ElectromasterProgramNodeIds.STRUCTURE_STATICIZE)
                    || id.equals(AeromanipProgramNodeIds.STRUCTURE_STATICIZE)) {
                return PresentationStatus.UNRELEASED;
            }
            if (retiredAction(id) || ProgramFactorCatalog.retired(id, type)
                    || type instanceof ProgramNodeExtension<?> extension && extension.requiresMigration()) {
                return PresentationStatus.RETIRED;
            }
            return visible ? PresentationStatus.AVAILABLE : PresentationStatus.COMPATIBILITY;
        }

        public String descriptionTranslationKey() {
            return translationKey() + ".description";
        }

        public String portTranslationKey(String port) {
            if ("type".equals(port) && id.getPath().equals("program/core/query/factor_nearby"))
                return "screen.academy.program.port.entity_kind";
            if ("group_destinations".equals(port)) return "screen.academy.program.port.group_destinations";
            if (id.equals(AcceleratorProgramNodeIds.DISPLACE_TARGET) && "target".equals(port)) {
                return "screen.academy.program.accelerator.node.displace_target.port.target";
            }
            if (id.equals(CommonProgramNodeIds.FACTOR_ENTITY_TYPE)) {
                if ("type".equals(port)) return "screen.academy.program.port.entity_kind";
                if ("value".equals(port)) return "screen.academy.program.port.collection";
            }
            if ("target".equals(port)) {
                var input = defaultSchema.input(port).orElse(null);
                if (input != null && input.type().equals(ProgramValueTypes.WORLD_POSITION)) {
                    return "screen.academy.program.port.target_position";
                }
                if (input != null && input.type().equals(ProgramValueTypes.BLOCK_POSITION)) {
                    return "screen.academy.program.port.target_block_position";
                }
            }
            return portTranslationPrefix + port;
        }

        /**
         * Returns whether this node is limited to one or more ability categories.
         * Common algebra nodes deliberately leave the allowed-category set empty.
         */
        public boolean categoryRestricted() {
            return !type.scope().allowedCategories().isEmpty();
        }

        public boolean showsCategoryBadge() {
            return categoryRestricted() && !id.getPath().endsWith("/entry/on_cast");
        }

        /**
         * Returns the single owning category when the node is category-exclusive.
         */
        public Optional<Identifier> exclusiveCategory() {
            var categories = type.scope().allowedCategories();
            return categories.size() == 1
                    ? Optional.of(categories.iterator().next())
                    : Optional.empty();
        }

        public <T> Optional<T> metadata(Class<T> type) {
            Objects.requireNonNull(type, "type");
            return type.isInstance(metadata) ? Optional.of(type.cast(metadata)) : Optional.empty();
        }
    }

    public static final class Builder {
        private final Identifier category;
        private final Map<Identifier, Entry> entries = new HashMap<>();

        private Builder(Identifier category) {
            this.category = Objects.requireNonNull(category, "category");
        }

        public Builder includeCommonNodes() {
            CommonProgramNodeCatalog.INSTANCE.types().forEach((id, type) -> add(
                    id,
                    type,
                    commonDefault(id),
                    commonGroup(id, type.role()),
                    "screen.academy.program.node." + id.getPath()
                            .replaceFirst("^program/core/", "")
                            .replace('/', '.'),
                    "screen.academy.program.port.",
                    commonVisible(id) && type.scope().allowsCategory(category),
                    null
            ));
            return this;
        }

        public Builder add(
                Identifier id,
                ProgramNodeType<?> type,
                JsonElement defaultConfiguration,
                Group group,
                String translationKey,
                String portTranslationPrefix,
                @Nullable Object metadata
        ) {
            return add(
                    id,
                    type,
                    defaultConfiguration,
                    group,
                    translationKey,
                    portTranslationPrefix,
                    true,
                    metadata
            );
        }

        public Builder add(
                Identifier id,
                ProgramNodeType<?> type,
                JsonElement defaultConfiguration,
                Group group,
                String translationKey,
                String portTranslationPrefix,
                boolean visible,
                @Nullable Object metadata
        ) {
            if (metadata == null && id.getPath().equals("program/core/action/cast_skill")) {
                metadata = new CastSelection(category);
            }
            put(
                    entries,
                    Objects.requireNonNull(id, "id"),
                    Objects.requireNonNull(type, "type"),
                    Objects.requireNonNull(defaultConfiguration, "defaultConfiguration"),
                    Objects.requireNonNull(group, "group"),
                    translationKey,
                    portTranslationPrefix,
                    visible,
                    metadata
            );
            return this;
        }

        public ProgramEditorNodeCatalog build() {
            if (entries.isEmpty()) {
                throw new IllegalStateException("Editor catalog must contain at least one node");
            }
            for (var entry : List.copyOf(entries.values())) {
                var variant = ProgramFactorCatalog.variant(entry.id());
                boolean visible = entry.type().scope().allowsCategory(category);
                if (variant != null) {
                    // Factor variants of retired structure nodes exist only for migrating saved graphs.
                    var defaults = entry.defaultConfiguration();
                    if (entry.id().equals(CommonProgramNodeIds.CHAT_READ)) {
                        defaults.getAsJsonObject().addProperty("coordinates_only", false);
                    }
                    add(variant, new ProgramFactorCatalog.Adapter<>(entry.id(), entry.type()), defaults,
                            entry.group(), entry.translationKey(), entry.portTranslationPrefix(),
                            visible && (entry.type().role() != ProgramNodeRole.ACTION || entry.visible()
                                    && entry.presentationStatus() == PresentationStatus.AVAILABLE), entry.metadata());
                } else if (entry.visible() && visible && entry.presentationStatus() == PresentationStatus.AVAILABLE
                        && ProgramFactorCatalog.usesLegacyActionPorts(entry.id(), entry.type(), entry.defaultSchema())) {
                    entries.remove(entry.id());
                    add(entry.id(), new ProgramFactorCatalog.Adapter<>(entry.id(), entry.type()), entry.defaultConfiguration(),
                            entry.group(), entry.translationKey(), entry.portTranslationPrefix(), true, entry.metadata());
                }
            }
            for (var entry : List.copyOf(entries.values())) {
                if ((!entry.visible() && !retiredAction(entry.id())) || !entry.type().scope().allowsCategory(category)) continue;
                var type = ProgramGroupAction.forNode(entry.id(), entry.type());
                if (type == entry.type()) continue;
                var defaults = entry.defaultConfiguration();
                defaults.getAsJsonObject().addProperty(ProgramGroupAction.MODE,
                        ((ProgramGroupAction<?>) type).nativeCollection());
                entries.remove(entry.id());
                add(entry.id(), type, defaults, entry.group(), entry.translationKey(),
                        entry.portTranslationPrefix(), entry.visible(), entry.metadata());
            }
            return new ProgramEditorNodeCatalog(category, entries);
        }
    }
}
