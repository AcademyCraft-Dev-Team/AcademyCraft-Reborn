package org.academy.internal.common.ability.program;

import org.academy.internal.common.ability.program.compile.CompiledProgram;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeCatalog;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;


import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import org.academy.AcademyCraft;
import org.academy.api.server.ability.AbilitySystemServer;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import org.academy.api.common.ability.program.AbilityProgram;
import org.academy.api.common.ability.program.ProgramGraph;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Classifies program entry nodes and matches them against server-side trigger events.
 */
public final class ProgramTriggers {
    public static final int DEFAULT_LOOP_INTERVAL = 40;
    private static final Map<HealthLatchKey, Boolean> HEALTH_LATCHES = new HashMap<>();
    private static final Map<HealthLatchKey, ThresholdSample> THRESHOLD_SAMPLES = new HashMap<>();
    public static final Identifier RESOURCE_THRESHOLD = AcademyCraft.academy("program/core/flow/resource_threshold");
    public static final Identifier SKILL_TRIGGER = AcademyCraft.academy("program/core/flow/skill_trigger");

    private ProgramTriggers() {
    }

    public static boolean acceptsManualExecution(CompiledProgram program) {
        var entry = program.nodes().get(program.entryNodeId());
        if (entry == null) return false;
        var type = type(entry.typeId());
        return type == null || type == Type.MOVEMENT;
    }

    /**
     * Toggles the saved enabled flag of a periodic-trigger program.
     */
    public static Optional<LoopToggle> toggleLoop(AbilityProgram program) {
        return changeLoop(program, null);
    }

    public static Optional<LoopToggle> disableActiveLoop(AbilityProgram program) {
        return changeLoop(program, false);
    }

    private static Optional<LoopToggle> changeLoop(AbilityProgram program, @Nullable Boolean requested) {
        var entry = triggerEntry(program);
        if (entry == null || type(entry.type()) != Type.LOOP) return Optional.empty();
        var decoded = CommonProgramNodeCatalog.LoopTriggerConfiguration.CODEC
                .parse(JsonOps.INSTANCE, entry.configuration())
                .result()
                .orElse(null);
        if (decoded == null) return Optional.empty();
        var enabled = requested == null ? !decoded.enabled() : requested;
        if (enabled == decoded.enabled()) return Optional.empty();
        var configuration = entry.configuration().getAsJsonObject().deepCopy();
        configuration.addProperty("enabled", enabled);
        var nodes = program.graph().nodes().stream()
                .map(node -> node.id() == entry.id()
                        ? new ProgramGraph.Node(
                        node.id(), node.type(), node.schemaVersion(), configuration)
                        : node)
                .toList();
        return Optional.of(new LoopToggle(
                new AbilityProgram(
                        program.schemaVersion(),
                        program.id(),
                        program.name(),
                        program.category(),
                        new ProgramGraph(nodes, program.graph().edges()),
                        program.editorLayout()
                ),
                enabled
        ));
    }

    public static boolean matches(
            AbilityProgram program,
            Type expected,
            CommonProgramNodeCatalog.@Nullable MovementCondition movement,
            long gameTime
    ) {
        var entry = triggerEntry(program);
        if (entry == null || type(entry.type()) != expected) return false;
        var configuration = entry.configuration();
        return switch (expected) {
            case LOOP -> {
                var decoded = CommonProgramNodeCatalog.LoopTriggerConfiguration.CODEC
                        .parse(JsonOps.INSTANCE, configuration)
                        .result()
                        .orElse(null);
                yield decoded != null && decoded.enabled()
                        && Math.floorMod(gameTime, Math.max(1, decoded.interval())) == 0;
            }
            case MOVEMENT -> {
                if (movement == null || !configuration.isJsonObject()
                        || !configuration.getAsJsonObject().has("condition")) yield false;
                try {
                    yield CommonProgramNodeCatalog.MovementCondition.byName(
                            configuration.getAsJsonObject().get("condition").getAsString()
                    ) == movement;
                } catch (RuntimeException exception) {
                    yield false;
                }
            }
            case MELEE, HURT, CHAT, OWNED_PROJECTILE -> true;
            case SKILL -> false;
            case HEALTH -> false;
        };
    }

    public static float costMultiplier(AbilityProgram program) {
        var entry = triggerEntry(program);
        if (entry == null || type(entry.type()) != Type.LOOP) return 1.0f;
        var decoded = CommonProgramNodeCatalog.LoopTriggerConfiguration.CODEC
                .parse(JsonOps.INSTANCE, entry.configuration())
                .result()
                .orElse(null);
        return decoded == null ? 1.0f : loopCostMultiplier(decoded.interval());
    }

    public static boolean matchesChat(AbilityProgram program, @Nullable String message, boolean ownMessage) {
        var entry = triggerEntry(program);
        if (entry == null || type(entry.type()) != Type.CHAT) return false;
        return CommonProgramNodeCatalog.ChatTriggerConfiguration.CODEC
                .parse(JsonOps.INSTANCE, entry.configuration())
                .result()
                .map(configuration -> configuration.matches(message, ownMessage))
                .orElse(false);
    }

    public static float loopCostMultiplier(int interval) {
        return 1.0f;
    }

    public static boolean matchesHealth(
            AbilityProgram program,
            ServerPlayer player,
            Identifier category,
            int slot
    ) {
        var entry = triggerEntry(program);
        if (entry == null || type(entry.type()) != Type.HEALTH) return false;
        if (entry.type().equals(RESOURCE_THRESHOLD)) {
            var key = new HealthLatchKey(player.getUUID(), category, slot);
            var threshold = ThresholdConfiguration.CODEC.parse(JsonOps.INSTANCE, entry.configuration())
                    .result().orElse(null);
            if (threshold == null) return false;
            var current = new ThresholdSample(program.id(), threshold, threshold.matches(player));
            var previous = THRESHOLD_SAMPLES.put(key, current);
            return previous != null && previous.program().equals(current.program())
                    && previous.configuration().equals(threshold) && !previous.matches() && current.matches();
        }
        var decoded = CommonProgramNodeCatalog.HealthThresholdTriggerConfiguration.CODEC
                .parse(JsonOps.INSTANCE, entry.configuration())
                .result()
                .orElse(null);
        if (decoded == null) return false;
        var key = new HealthLatchKey(player.getUUID(), category, slot);
        var matches = switch (decoded.mode()) {
            case ABOVE -> player.getHealth() > decoded.threshold();
            case BELOW -> player.getHealth() < decoded.threshold();
        };
        var latched = HEALTH_LATCHES.getOrDefault(key, false);
        if (!matches) {
            HEALTH_LATCHES.remove(key);
            return false;
        }
        if (latched) return false;
        HEALTH_LATCHES.put(key, true);
        return true;
    }

    public static void clear(UUID playerId) {
        HEALTH_LATCHES.keySet().removeIf(key -> key.playerId.equals(playerId));
        THRESHOLD_SAMPLES.keySet().removeIf(key -> key.playerId.equals(playerId));
    }

    public static void clear() {
        HEALTH_LATCHES.clear();
        THRESHOLD_SAMPLES.clear();
    }

    public static boolean matchesSkill(AbilityProgram program, Identifier skill) {
        var entry = triggerEntry(program);
        return entry != null && entry.type().equals(SKILL_TRIGGER)
                && entry.configuration().isJsonObject()
                && entry.configuration().getAsJsonObject().has("skill")
                && entry.configuration().getAsJsonObject().get("skill").isJsonPrimitive()
                && skill.toString().equals(entry.configuration().getAsJsonObject().get("skill").getAsString());
    }

    private static ProgramGraph.@Nullable Node triggerEntry(AbilityProgram program) {
        for (var node : program.graph().nodes()) {
            if (type(node.type()) != null) return node;
        }
        return null;
    }

    private static @Nullable Type type(Identifier id) {
        if (id.equals(CommonProgramNodeIds.TRIGGER_HURT)) return Type.HURT;
        if (id.equals(CommonProgramNodeIds.TRIGGER_LOOP)) return Type.LOOP;
        if (id.equals(CommonProgramNodeIds.TRIGGER_MELEE)) return Type.MELEE;
        if (id.equals(CommonProgramNodeIds.TRIGGER_OWNED_PROJECTILE)) return Type.OWNED_PROJECTILE;
        if (id.equals(CommonProgramNodeIds.TRIGGER_MOVEMENT)) return Type.MOVEMENT;
        if (id.equals(CommonProgramNodeIds.TRIGGER_HEALTH_THRESHOLD)) return Type.HEALTH;
        if (id.equals(CommonProgramNodeIds.TRIGGER_CHAT)) return Type.CHAT;
        if (id.equals(RESOURCE_THRESHOLD)) return Type.HEALTH;
        if (id.equals(SKILL_TRIGGER)) return Type.SKILL;
        return null;
    }

    public enum Type {
        MELEE,
        LOOP,
        MOVEMENT,
        HURT,
        HEALTH,
        CHAT,
        SKILL,
        OWNED_PROJECTILE
    }

    public record LoopToggle(AbilityProgram program, boolean enabled) {
    }

    private record HealthLatchKey(UUID playerId, Identifier category, int slot) {
    }

    private record ThresholdSample(UUID program, ThresholdConfiguration configuration, boolean matches) {
    }

    public record ThresholdConfiguration(String resource, boolean above, double threshold) {
        private static final Codec<String> RESOURCE_CODEC = Codec.STRING.validate(value -> switch (value) {
            case "hp", "cp", "sp", "mp" -> DataResult.success(value);
            default -> DataResult.error(() -> "Unknown threshold resource " + value);
        });
        public static final Codec<ThresholdConfiguration> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                RESOURCE_CODEC.fieldOf("resource").forGetter(ThresholdConfiguration::resource),
                Codec.BOOL.fieldOf("above").forGetter(ThresholdConfiguration::above),
                Codec.doubleRange(0, Double.MAX_VALUE).fieldOf("threshold").forGetter(ThresholdConfiguration::threshold)
        ).apply(instance, ThresholdConfiguration::new));

        boolean matches(ServerPlayer player) {
            var system = AbilitySystemServer.getSystem(player);
            var id = player.getUUID();
            var value = switch (resource) {
                case "hp" -> player.getHealth();
                case "cp" -> system.getPlayerAvailableCP(id);
                case "sp" -> system.getPlayerCurrSP(id);
                case "mp" -> system.getPlayerCurrMP(id);
                default -> throw new IllegalStateException("Unsupported threshold resource");
            };
            return above ? value > threshold : value < threshold;
        }
    }
}
