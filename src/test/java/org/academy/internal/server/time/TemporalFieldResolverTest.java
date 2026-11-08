package org.academy.internal.server.time;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.time.TemporalChannel;
import org.academy.api.server.time.TemporalField;
import org.academy.api.server.time.TemporalPauseSource;
import org.academy.api.server.time.TemporalScope;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TemporalFieldResolverTest {
    private static final ResourceKey<Level> DIMENSION = ResourceKey.create(
            Registries.DIMENSION,
            Identifier.fromNamespaceAndPath("test", "temporal_resolver")
    );
    private static final Set<TemporalChannel> ENTITY =
            Set.of(TemporalChannel.ENTITY);

    @Test
    void applicableScopesMultiplyAndSpatialFieldsNeedPosition() {
        var fields = List.of(
                TemporalField.scale(
                        TemporalScope.dimension(DIMENSION),
                        ENTITY,
                        0.5D
                ),
                TemporalField.scale(
                        TemporalScope.sphere(DIMENSION, Vec3.ZERO, 8.0D),
                        ENTITY,
                        2.0D
                )
        );

        assertEquals(1.0D, TemporalFieldResolver.resolve(
                fields,
                DIMENSION,
                Vec3.ZERO,
                TemporalChannel.ENTITY,
                ignored -> false
        ), 1.0E-12D);
        assertEquals(0.5D, TemporalFieldResolver.resolve(
                fields,
                DIMENSION,
                null,
                TemporalChannel.ENTITY,
                ignored -> false
        ), 1.0E-12D);
    }

    @Test
    void immunitySkipsOnlyMatchingHardPauseSources() {
        var fields = List.of(
                TemporalField.scale(TemporalScope.save(), ENTITY, 0.5D),
                TemporalField.pause(
                        TemporalScope.save(),
                        ENTITY,
                        TemporalPauseSource.EXTERNAL_COMPATIBILITY
                ),
                TemporalField.pause(
                        TemporalScope.save(),
                        ENTITY,
                        TemporalPauseSource.ACADEMY_PAUSE
                )
        );

        assertEquals(0.0D, TemporalFieldResolver.resolve(
                fields,
                DIMENSION,
                Vec3.ZERO,
                TemporalChannel.ENTITY,
                source -> source == TemporalPauseSource.EXTERNAL_COMPATIBILITY
        ));
        assertEquals(0.5D, TemporalFieldResolver.resolve(
                fields,
                DIMENSION,
                Vec3.ZERO,
                TemporalChannel.ENTITY,
                source -> true
        ), 1.0E-12D);
    }

    @Test
    void entityScopeAppliesToEverySelectedSubjectAndNothingElse() {
        var first = UUID.randomUUID();
        var second = UUID.randomUUID();
        var field = TemporalField.scale(
                TemporalScope.entities(List.of(first, second)),
                ENTITY,
                0.25D
        );

        assertEquals(0.25D, TemporalFieldResolver.resolve(
                List.of(field),
                DIMENSION,
                Vec3.ZERO,
                first,
                TemporalChannel.ENTITY,
                ignored -> false
        ), 1.0E-12D);
        assertEquals(0.25D, TemporalFieldResolver.resolve(
                List.of(field),
                DIMENSION,
                Vec3.ZERO,
                second,
                TemporalChannel.ENTITY,
                ignored -> false
        ), 1.0E-12D);
        assertEquals(1.0D, TemporalFieldResolver.resolve(
                List.of(field),
                DIMENSION,
                Vec3.ZERO,
                UUID.randomUUID(),
                TemporalChannel.ENTITY,
                ignored -> false
        ), 1.0E-12D);
        assertEquals(1.0D, TemporalFieldResolver.resolve(
                List.of(field),
                DIMENSION,
                Vec3.ZERO,
                TemporalChannel.ENTITY,
                ignored -> false
        ), 1.0E-12D);
    }

    @Test
    void serverGlobalResolutionAcceptsOnlySaveScopes() {
        var channel = Set.of(TemporalChannel.SERVER_CLOCK);
        var fields = List.of(
                TemporalField.scale(TemporalScope.save(), channel, 0.5D),
                TemporalField.pause(
                        TemporalScope.dimension(DIMENSION),
                        channel,
                        TemporalPauseSource.ACADEMY_PAUSE
                ),
                TemporalField.scale(
                        TemporalScope.sphere(DIMENSION, Vec3.ZERO, 8.0D),
                        channel,
                        2.0D
                )
        );

        assertEquals(
                0.5D,
                TemporalFieldResolver.resolveSave(
                        fields,
                        TemporalChannel.SERVER_CLOCK
                ),
                1.0E-12D
        );
    }

    @Test
    void allRatesPolicyRejectsExtremePositiveRatesAndPauseBeforeComposition() {
        var subject = UUID.randomUUID();
        for (double scale : new double[]{0.0, Double.MIN_NORMAL, 1.0 / 24.0, .5, 1.0, 8.0}) {
            var field = new TemporalField(TemporalScope.entities(Set.of(subject)), ENTITY, scale,
                    TemporalPauseSource.EXTERNAL_COMPATIBILITY);
            assertEquals(1.0, TemporalFieldResolver.resolve(List.of(field), DIMENSION, Vec3.ZERO,
                    subject, TemporalChannel.ENTITY, source -> true, source -> true));
            // No numerical threshold turns a positive contribution into an immune hard pause.
            double expected = scale == 0.0 ? 1.0 : scale;
            assertEquals(expected, TemporalFieldResolver.resolve(List.of(field), DIMENSION, Vec3.ZERO,
                    subject, TemporalChannel.ENTITY, source -> true), Math.max(1e-320, expected * 1e-12));
        }
    }

    @Test
    void rateImmunityIsSourceScopedAndDoesNotAffectLevelClockOrOtherSubjects() {
        var subject = UUID.randomUUID();
        var fields = List.of(
                new TemporalField(TemporalScope.save(), ENTITY, .25, TemporalPauseSource.ACADEMY_PAUSE),
                new TemporalField(TemporalScope.save(), ENTITY, 8, TemporalPauseSource.EXTERNAL_COMPATIBILITY));
        assertEquals(.25, TemporalFieldResolver.resolve(fields, DIMENSION, Vec3.ZERO, subject,
                TemporalChannel.ENTITY, source -> false, source -> source == TemporalPauseSource.EXTERNAL_COMPATIBILITY));
        assertEquals(2.0, TemporalFieldResolver.resolve(fields, DIMENSION, Vec3.ZERO,
                TemporalChannel.ENTITY, source -> false), 1e-12);
        assertEquals(1.0, TemporalFieldResolver.resolve(fields, DIMENSION, Vec3.ZERO, subject,
                TemporalChannel.LEVEL_CLOCK, source -> false, source -> true));
    }
}
