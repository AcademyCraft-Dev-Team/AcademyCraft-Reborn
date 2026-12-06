package org.academy.api.common.ability.darkmatter;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.ProgramFactor;

import java.util.Optional;
import java.util.Locale;
import java.util.List;
import java.util.UUID;

/** Settings that travel with a shaped block item and are identical for program placement. */
public record DarkmatterBlockBehavior(Optional<Identifier> template, int range, Optional<String> packageName,
                                      int triggers, int delayTicks, Effect effect, AccessRule passage,
                                      AccessRule visibility, Funding funding, boolean glint, boolean jadeDisguise,
                                      boolean realShaping) {
    public static final int MAX_RANGE = 16;
    public static final int MAX_DELAY = 1_200;
    public static final DarkmatterBlockBehavior NONE =
            new DarkmatterBlockBehavior(Optional.empty(), 1, Optional.empty(), 0, 20);

    public static final Codec<DarkmatterBlockBehavior> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Identifier.CODEC.optionalFieldOf("template").forGetter(DarkmatterBlockBehavior::template),
            Codec.intRange(1, MAX_RANGE).optionalFieldOf("range", 1).forGetter(DarkmatterBlockBehavior::range),
            Codec.STRING.validate(DarkmatterBlockBehavior::validPackage)
                    .optionalFieldOf("package").forGetter(DarkmatterBlockBehavior::packageName),
            Codec.intRange(0, (1 << Trigger.values().length) - 1).optionalFieldOf("triggers", 0)
                    .forGetter(DarkmatterBlockBehavior::triggers),
            Codec.intRange(1, MAX_DELAY).optionalFieldOf("delay", 20).forGetter(DarkmatterBlockBehavior::delayTicks),
            Codec.STRING.comapFlatMap(Effect::decode, Effect::id).optionalFieldOf("effect", Effect.NONE)
                    .forGetter(DarkmatterBlockBehavior::effect),
            AccessRule.CODEC.optionalFieldOf("passage", AccessRule.NONE).forGetter(DarkmatterBlockBehavior::passage),
            AccessRule.CODEC.optionalFieldOf("visibility", AccessRule.ALL).forGetter(DarkmatterBlockBehavior::visibility),
            Codec.STRING.comapFlatMap(Funding::decode, Funding::id).optionalFieldOf("funding", Funding.CASTER)
                    .forGetter(DarkmatterBlockBehavior::funding),
            Codec.BOOL.optionalFieldOf("glint").forGetter(value -> Optional.of(value.glint())),
            Codec.BOOL.optionalFieldOf("jade_disguise", true).forGetter(DarkmatterBlockBehavior::jadeDisguise),
            Codec.BOOL.optionalFieldOf("real_shaping", false).forGetter(DarkmatterBlockBehavior::realShaping)
    ).apply(instance, (template, range, name, triggers, delay, effect, passage, visibility, funding, glint, jade, real) ->
            new DarkmatterBlockBehavior(template, range, name, triggers, delay, effect, passage, visibility, funding,
                    glint.orElse(template.isPresent()), jade, real)));

    public DarkmatterBlockBehavior(Optional<Identifier> template, int range, Optional<String> packageName,
                                   int triggers, int delayTicks, Effect effect, AccessRule passage, AccessRule visibility,
                                   Funding funding, boolean glint, boolean jadeDisguise) {
        this(template, range, packageName, triggers, delayTicks, effect, passage, visibility, funding, glint, jadeDisguise, false);
    }

    public DarkmatterBlockBehavior(Optional<Identifier> template, int range, Optional<String> packageName,
                                   int triggers, int delayTicks, Effect effect, AccessRule passage,
                                   AccessRule visibility, Funding funding) {
        this(template, range, packageName, triggers, delayTicks, effect, passage, visibility, funding,
                template.isPresent(), true);
    }

    public DarkmatterBlockBehavior(Optional<Identifier> template, int range, Optional<String> packageName,
                                   int triggers, int delayTicks) {
        this(template, range, packageName, triggers, delayTicks, Effect.NONE);
    }

    public DarkmatterBlockBehavior(Optional<Identifier> template, int range, Optional<String> packageName,
                                   int triggers, int delayTicks, Effect effect) {
        this(template, range, packageName, triggers, delayTicks, effect, AccessRule.NONE, AccessRule.ALL);
    }

    public DarkmatterBlockBehavior(Optional<Identifier> template, int range, Optional<String> packageName,
                                   int triggers, int delayTicks, Effect effect, AccessRule passage, AccessRule visibility) {
        this(template, range, packageName, triggers, delayTicks, effect, passage, visibility, Funding.CASTER);
    }

    public DarkmatterBlockBehavior {
        packageName.ifPresent(ProgramFactor.PackageReference::new);
        if (range < 1 || range > MAX_RANGE || delayTicks < 1 || delayTicks > MAX_DELAY
                || triggers < 0 || triggers >= (1 << Trigger.values().length)) {
            throw new IllegalArgumentException("Invalid darkmatter block settings");
        }
    }

    private static DataResult<String> validPackage(String value) {
        try {
            return DataResult.success(new ProgramFactor.PackageReference(value).name());
        } catch (IllegalArgumentException invalid) {
            return DataResult.error(invalid::getMessage);
        }
    }

    public boolean listensTo(Trigger trigger) {
        return (packageName.isPresent() || effect != Effect.NONE) && (triggers & trigger.mask()) != 0;
    }

    public boolean customAppearance() {
        return glint || template.isPresent() || !visibility.equals(AccessRule.ALL);
    }

    /** A deny list allows all identities except its members. An allow list allows only its members. */
    public record AccessRule(boolean denyList, List<UUID> members) {
        public static final int MAX_MEMBERS = 64;
        public static final AccessRule NONE = new AccessRule(false, List.of());
        public static final AccessRule ALL = new AccessRule(true, List.of());
        public static final Codec<AccessRule> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.BOOL.fieldOf("deny_list").forGetter(AccessRule::denyList),
                UUIDUtil.STRING_CODEC.listOf(0, MAX_MEMBERS).fieldOf("members").forGetter(AccessRule::members)
        ).apply(instance, AccessRule::new));

        public AccessRule {
            if (members.size() > MAX_MEMBERS) throw new IllegalArgumentException("Too many darkmatter list members");
            members = members.stream().distinct().toList();
        }

        public boolean permits(UUID subject) {
            return denyList != members.contains(subject);
        }
    }

    public enum Trigger {
        PLACE, BREAK, MINE, INTERACT, STEP, IMPACT, DELAY, REDSTONE;

        public int mask() {
            return 1 << ordinal();
        }
    }

    public enum Effect {
        NONE, DRIPSTONE, ANVIL, TNT, REDSTONE_BLOCK, FRACTAL;

        public static Effect parse(String value) {
            return valueOf(value.toUpperCase(Locale.ROOT));
        }

        private static DataResult<Effect> decode(String value) {
            try {
                return DataResult.success(parse(value));
            } catch (IllegalArgumentException invalid) {
                return DataResult.error(() -> "Unknown darkmatter block effect");
            }
        }

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public enum Funding {
        CASTER, ENDPOINT, ENDPOINT_THEN_CASTER;

        public static Funding parse(String value) {
            return valueOf(value.toUpperCase(Locale.ROOT));
        }

        private static DataResult<Funding> decode(String value) {
            try {
                return DataResult.success(parse(value));
            } catch (IllegalArgumentException invalid) {
                return DataResult.error(() -> "Unknown darkmatter funding mode");
            }
        }

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }
    }
}
