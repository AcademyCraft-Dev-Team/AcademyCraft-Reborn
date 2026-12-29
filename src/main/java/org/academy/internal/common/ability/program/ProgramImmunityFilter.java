package org.academy.internal.common.ability.program;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.*;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Category-specific protection queries share the same collection and presence outputs. */
public record ProgramImmunityFilter(Identifier category) implements ProgramNodeType<ProgramImmunityFilter.Configuration> {
    @Override
    public Codec<Configuration> configurationCodec() {
        return MapCodec.unit(Configuration.INSTANCE).codec();
    }

    @Override
    public int schemaVersion() {
        return 1;
    }

    @Override
    public ProgramNodeSchema schema(Configuration configuration) {
        return new ProgramNodeSchema(
                List.of(ProgramPortDefinition.requiredInput("entities", ProgramValueTypes.ENTITY_SET)),
                List.of(
                        ProgramPortDefinition.output("entities", ProgramValueTypes.ENTITY_SET),
                        ProgramPortDefinition.output("immune_entities", ProgramValueTypes.ENTITY_SET),
                        ProgramPortDefinition.output("result", ProgramValueTypes.BOOLEAN)
                )
        );
    }

    @Override
    public ProgramNodeRole role() {
        return ProgramNodeRole.QUERY;
    }

    @Override
    public ProgramNodePurity purity() {
        return ProgramNodePurity.WORLD_QUERY;
    }

    @Override
    public ProgramNodeScope scope() {
        return ProgramNodeScope.category(category);
    }

    public static ProgramNodeStep execute(ProgramInputView inputs, Predicate<Object> protectedTarget) {
        return execute(inputs, target -> true, protectedTarget);
    }

    public static ProgramNodeStep execute(ProgramInputView inputs, Predicate<Object> eligible,
                                          Predicate<Object> protectedTarget) {
        var values = (List<?>) inputs.requireCompatible("entities", ProgramValueTypes.ENTITY_SET).value();
        var admitted = new ArrayList<>();
        var immune = new ArrayList<>();
        for (var entity : new LinkedHashSet<>(values)) {
            if (!eligible.test(entity)) continue;
            if (protectedTarget.test(entity)) immune.add(entity);
            else admitted.add(entity);
        }
        return ProgramNodeStep.data(Map.of(
                "entities", new ProgramValue<>(ProgramValueTypes.ENTITY_SET, List.copyOf(admitted)),
                "immune_entities", new ProgramValue<>(ProgramValueTypes.ENTITY_SET, List.copyOf(immune)),
                "result", new ProgramValue<>(ProgramValueTypes.BOOLEAN, !immune.isEmpty())
        ));
    }

    public enum Configuration {
        INSTANCE
    }
}
