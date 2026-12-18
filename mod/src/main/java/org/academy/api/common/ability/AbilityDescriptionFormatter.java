package org.academy.api.common.ability;

import net.minecraft.resources.Identifier;
import org.academy.AcademyCraft;
import org.academy.api.server.ability.SkillTuning;
import org.academy.api.server.ability.program.PrecisionOperationAreas;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.function.Function;

public final class AbilityDescriptionFormatter {
    private AbilityDescriptionFormatter() {
    }

    public interface SkillLookup {
        SkillLookup DEFAULT = _ -> SkillTuning.Entry.DEFAULT;

        SkillTuning.Entry entry(String skillPath);

        default float globalDamageMultiplier() {
            return 1.0f;
        }
    }

    public record Context(
            @Nullable String skillPath,
            float damageMultiplier,
            float rangeMultiplier,
            float costMultiplier,
            float maxHealthDamageMultiplier,
            boolean allowsMaxHealthDamage,
            int iterationTicks,
            Map<String, Float> floatParams,
            SkillTuning.CategoryTuningSnapshot categoryTuning,
            Policy proficiencyPolicy,
            double precisionRangeMultiplier,
            @Nullable Identifier programCategory,
            SkillLookup skillLookup
    ) {
        public static final Context DEFAULT = new Context(
                null,
                1.0f,
                1.0f,
                1.0f,
                1.0f,
                true,
                SkillTuning.USE_DEFAULT,
                Map.of(),
                SkillTuning.CategoryTuningSnapshot.DEFAULT,
                Policy.DEFAULT,
                1.0,
                null,
                SkillLookup.DEFAULT
        );

        public Context {
            floatParams = floatParams == null ? Map.of() : Map.copyOf(floatParams);
            categoryTuning = categoryTuning == null ? SkillTuning.CategoryTuningSnapshot.DEFAULT : categoryTuning;
            proficiencyPolicy = proficiencyPolicy == null ? Policy.DEFAULT : proficiencyPolicy;
            if (!Double.isFinite(precisionRangeMultiplier) || precisionRangeMultiplier <= 0.0) {
                precisionRangeMultiplier = 1.0;
            }
            skillLookup = skillLookup == null ? SkillLookup.DEFAULT : skillLookup;
        }

        public float floatParam(String key, float fallback) {
            if (key == null) return fallback;
            var value = floatParams.get(key);
            return value != null && Float.isFinite(value) ? value : fallback;
        }
    }

    public static String format(@Nullable String template, Context context) {
        if (template == null || template.isEmpty() || template.indexOf('{') < 0) {
            return template == null ? "" : template;
        }
        var effective = context == null ? Context.DEFAULT : context;
        return format(template, token -> resolveToken(token, effective));
    }

    public static String format(@Nullable String template, Function<String, @Nullable String> resolver) {
        if (template == null || template.isEmpty() || template.indexOf('{') < 0 || resolver == null) {
            return template == null ? "" : template;
        }
        var sb = new StringBuilder(template.length() + 16);
        int i = 0;
        int len = template.length();
        while (i < len) {
            char c = template.charAt(i);
            if (c == '{') {
                int close = template.indexOf('}', i + 1);
                if (close > i + 1) {
                    int nestedOpen = template.indexOf('{', i + 1);
                    if (nestedOpen > i && nestedOpen < close) {
                        sb.append(template, i, nestedOpen);
                        i = nestedOpen;
                        continue;
                    }
                    String token = template.substring(i + 1, close);
                    String resolved = resolver.apply(token);
                    if (resolved != null) {
                        sb.append(resolved);
                    } else {
                        sb.append('{').append(token).append('}');
                    }
                    i = close + 1;
                    continue;
                }
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    public static String formatNumber(double value) {
        if (!Double.isFinite(value)) return "0";
        if (Math.abs(value) < 1.0e-9) return "0";
        BigDecimal bd = BigDecimal.valueOf(value)
                .setScale(2, RoundingMode.HALF_UP)
                .stripTrailingZeros();
        if (bd.signum() == 0) return "0";
        return bd.toPlainString();
    }

    private static @Nullable String resolveToken(String token, Context ctx) {
        if (token.isEmpty()) return null;

        switch (token) {
            case "op_range" -> {
                return resolveOperationRange(ctx.programCategory(), false, ctx.precisionRangeMultiplier());
            }
            case "op_query_range" -> {
                return resolveOperationRange(ctx.programCategory(), true, ctx.precisionRangeMultiplier());
            }
            case "area_axis_base" -> {
                return formatNumber(Math.min(32, ctx.proficiencyPolicy().maxAreaTeleportAxis()));
            }
            case "area_axis_p2" -> {
                return formatNumber(Math.min(36, ctx.proficiencyPolicy().maxAreaTeleportAxis()));
            }
            case "area_axis_p3" -> {
                return formatNumber(Math.min(40, ctx.proficiencyPolicy().maxAreaTeleportAxis()));
            }
            case "vortex_max_proj" -> {
                return formatNumber(Math.min(16, ctx.proficiencyPolicy().maxCapturedProjectiles()));
            }
            case "flow_sense_cap_base" -> {
                return formatNumber(Math.min(64, ctx.proficiencyPolicy().maxBonusEntitiesPerTick()));
            }
            case "flow_sense_cap_p2" -> {
                return formatNumber(Math.min(96, ctx.proficiencyPolicy().maxBonusEntitiesPerTick()));
            }
            case "jet_nozzles_base" -> {
                int base = Math.clamp(Math.round(ctx.floatParam("maximumNozzles", 8.0f)), 1, 32);
                return formatNumber(base);
            }
            case "jet_nozzles_p1" -> {
                int base = Math.round(ctx.floatParam("maximumNozzles", 8.0f));
                return formatNumber(Math.clamp(base + 4, 1, 32));
            }
            case "atmo_air_effect" -> {
                return formatNumber(Math.max(0.0f, ctx.floatParam("compressedAirPerEffect", 8.0f)));
            }
            case "pneumatic_air_interval" -> {
                return formatNumber(Math.max(0.0f, ctx.floatParam("compressedAirPerInterval", 2.0f)));
            }
            case "mental_stupor_cost" -> {
                return formatNumber(ctx.categoryTuning().mentalStuporCostPerTarget() * ctx.costMultiplier());
            }
            case "mental_stupor_cost_p1" -> {
                return formatNumber(ctx.categoryTuning().mentalStuporCostPerTarget() * 0.9 * ctx.costMultiplier());
            }
            case "mental_stupor_cost_p2" -> {
                return formatNumber(ctx.categoryTuning().mentalStuporCostPerTarget() * 0.8 * ctx.costMultiplier());
            }
            case "impression_cost" -> {
                return formatNumber(ctx.categoryTuning().impressionManipulationCostPerTarget() * ctx.costMultiplier());
            }
            case "impression_cost_p1" -> {
                return formatNumber(ctx.categoryTuning().impressionManipulationCostPerTarget() * 0.9 * ctx.costMultiplier());
            }
            case "impression_cost_p2" -> {
                return formatNumber(ctx.categoryTuning().impressionManipulationCostPerTarget() * 0.8 * ctx.costMultiplier());
            }
            case "command_pos_cost" -> {
                return formatNumber(ctx.categoryTuning().commandPositioningCostPerTarget() * ctx.costMultiplier());
            }
            case "command_pos_cost_p1" -> {
                return formatNumber(ctx.categoryTuning().commandPositioningCostPerTarget() * 0.9 * ctx.costMultiplier());
            }
            case "takeover_cost" -> {
                return formatNumber(ctx.categoryTuning().mentalTakeoverOccupation() * ctx.costMultiplier());
            }
            case "takeover_cost_p1" -> {
                return formatNumber(ctx.categoryTuning().mentalTakeoverOccupation() * 0.9 * ctx.costMultiplier());
            }
            case "intrusion_dist_base" -> {
                return formatNumber(ctx.categoryTuning().mentalIntrusionMaxDistance());
            }
            case "intrusion_dist_p2" -> {
                return formatNumber(Math.max(128.0, ctx.categoryTuning().mentalIntrusionMaxDistance()));
            }
            case "paralysis_min_damage" -> {
                var ct = ctx.categoryTuning();
                return formatNumber(ct.paralysisDamageEnabled() ? ct.paralysisMinimumDamage() : 0.0);
            }
            case "paralysis_max_hp_pct" -> {
                var ct = ctx.categoryTuning();
                return formatNumber(ct.paralysisDamageEnabled() ? ct.paralysisMaxHealthFraction() * 100.0 : 0.0);
            }
            case "air_capacity" -> {
                return formatNumber(ctx.categoryTuning().compressedAirCapacity());
            }
            case "air_recovery" -> {
                return formatNumber(ctx.categoryTuning().compressedAirRecoveryPerTick());
            }
            default -> {

            }
        }

        int colon = token.indexOf(':');
        if (colon <= 0 || colon >= token.length() - 1) return null;
        String kind = token.substring(0, colon);
        String arg = token.substring(colon + 1);

        return switch (kind) {
            case "range" -> {
                Double base = parseFiniteDouble(arg);
                yield base == null ? null : formatNumber(base * ctx.rangeMultiplier());
            }
            case "cost" -> {
                Double base = parseFiniteDouble(arg);
                yield base == null ? null : formatNumber(base * ctx.costMultiplier());
            }
            case "damage" -> {
                Double base = parseFiniteDouble(arg);
                yield base == null ? null : formatNumber(base * ctx.damageMultiplier());
            }
            case "max_hp_pct" -> {
                Double base = parseFiniteDouble(arg);
                if (base == null) yield null;
                yield ctx.allowsMaxHealthDamage()
                        ? formatNumber(base * ctx.maxHealthDamageMultiplier())
                        : "0";
            }
            case "iter" -> {
                Double fallback = parseFiniteDouble(arg);
                if (fallback == null) yield null;
                yield formatNumber(ctx.iterationTicks() != SkillTuning.USE_DEFAULT
                        ? ctx.iterationTicks() : fallback);
            }
            case "dur" -> {
                Double base = parseFiniteDouble(arg);
                if (base == null) yield null;
                float mult = Math.clamp(ctx.floatParam("durationMultiplier", 1.0f), 0.1f, 4.0f);
                yield formatNumber(base * mult);
            }
            case "op_range" -> resolveOperationRange(parseCategory(arg), false, ctx.precisionRangeMultiplier());
            case "op_query_range" -> resolveOperationRange(parseCategory(arg), true, ctx.precisionRangeMultiplier());
            case "skill_range", "skill_cost", "skill_damage", "skill_iter" ->
                    resolveCrossSkillToken(kind, arg, ctx);
            default -> null;
        };
    }

    private static @Nullable String resolveCrossSkillToken(String kind, String arg, Context ctx) {
        int sep = arg.indexOf(':');
        if (sep <= 0 || sep >= arg.length() - 1) return null;
        String targetSkillPath = arg.substring(0, sep);
        Double base = parseFiniteDouble(arg.substring(sep + 1));
        if (base == null) return null;
        var entry = ctx.skillLookup().entry(targetSkillPath);
        if (entry == null) entry = SkillTuning.Entry.DEFAULT;
        return switch (kind) {
            case "skill_range" -> formatNumber(base * entry.rangeMultiplier());
            case "skill_cost" -> formatNumber(base * entry.costMultiplier());
            case "skill_damage" -> formatNumber(base * entry.damageMultiplier() * ctx.skillLookup().globalDamageMultiplier());
            case "skill_iter" -> formatNumber(entry.iterationTicks() != SkillTuning.USE_DEFAULT
                    ? entry.iterationTicks() : base);
            default -> null;
        };
    }

    private static @Nullable String resolveOperationRange(
            @Nullable Identifier category,
            boolean query,
            double precisionRangeMultiplier
    ) {
        if (category == null) return null;
        var limits = ranges.apply(category);
        double base = query ? limits.queryRange() : limits.actionRange();
        double mult = Double.isFinite(precisionRangeMultiplier) && precisionRangeMultiplier > 0.0
                ? precisionRangeMultiplier : 1.0;
        return formatNumber(Math.min(PrecisionOperationAreas.MAX_RADIUS, base * mult));
    }

    private static @Nullable Identifier parseCategory(String arg) {
        if (arg == null || arg.isBlank()) return null;
        return arg.indexOf(':') >= 0 ? Identifier.tryParse(arg) : AcademyCraft.academy(arg);
    }

    private static @Nullable Double parseFiniteDouble(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            double v = Double.parseDouble(raw);
            return Double.isFinite(v) ? v : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    public interface Policy {
        Policy DEFAULT = new Limits(40, 64, 96);
        int maxAreaTeleportAxis();
        int maxCapturedProjectiles();
        int maxBonusEntitiesPerTick();
    }

    private record Limits(int maxAreaTeleportAxis, int maxCapturedProjectiles, int maxBonusEntitiesPerTick) implements Policy {}

    private static volatile java.util.function.Supplier<Policy> policy = () -> Policy.DEFAULT;
    private static volatile java.util.function.Function<Identifier, org.academy.api.common.ability.program.ProgramSpatialLimits> ranges =
            category -> org.academy.api.common.ability.program.ProgramSpatialLimits.uniform(switch (category.getPath()) {
                case "teleport" -> 64;
                case "accelerator" -> 24;
                case "electromaster" -> 48;
                default -> 32;
            });

    public static Policy clientPolicy() { return policy.get(); }

    public static void install(java.util.function.Supplier<Policy> client,
                               java.util.function.Function<Identifier, org.academy.api.common.ability.program.ProgramSpatialLimits> limits) {
        policy = client;
        ranges = limits;
    }
}
