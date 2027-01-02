package org.academy.addon.common.mentalout.control;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.common.entitycontrol.*;
import org.junit.jupiter.api.Test;
import java.util.EnumMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class MentalControlRuntimeTest {
    private static final ResourceLocation SOURCE_A = ResourceLocation.fromNamespaceAndPath("academy", "test_a");
    private static final ResourceLocation SOURCE_B = ResourceLocation.fromNamespaceAndPath("academy", "test_b");
    private static final ResourceLocation DIMENSION = ResourceLocation.withDefaultNamespace("overworld");

    private static MentalControlRuntime.LeaseInput input(
            UUID controller,
            UUID subject,
            ResourceLocation source,
            int priority,
            long expiresAt,
            EnumMap<ControlDomain, ControlDirective> directives
    ) {
        return new MentalControlRuntime.LeaseInput(
                controller,
                subject,
                source,
                priority,
                expiresAt,
                DIMENSION,
                DIMENSION,
                directives
        );
    }

    private static EnumMap<ControlDomain, ControlDirective> target(UUID target) {
        var directives = new EnumMap<ControlDomain, ControlDirective>(ControlDomain.class);
        directives.put(ControlDomain.TARGET, new ControlDirective.ForceTarget(target));
        return directives;
    }

    private static MentalControlRuntime.LeaseInput guardianInput(
            UUID controller,
            UUID subject,
            UUID target,
            UUID relationLeaseId
    ) {
        return new MentalControlRuntime.LeaseInput(
                controller,
                subject,
                MentalControlRuntime.IMPRESSION_GUARD_SOURCE,
                ControlRequest.DEFAULT_SCOPE,
                MentalControlRuntime.IMPRESSION_GUARD_PRIORITY,
                100,
                DIMENSION,
                DIMENSION,
                target(target),
                relationLeaseId
        );
    }

    private static EnumMap<ControlDomain, ControlDirective> freeze() {
        var directives = new EnumMap<ControlDomain, ControlDirective>(ControlDomain.class);
        var freeze = new ControlDirective.FreezeAi();
        directives.put(ControlDomain.MOVEMENT, freeze);
        directives.put(ControlDomain.ACTION, freeze);
        return directives;
    }

    private static EnumMap<ControlDomain, ControlDirective> path(UUID target) {
        var directives = new EnumMap<ControlDomain, ControlDirective>(ControlDomain.class);
        var moveTo = new ControlDirective.MoveTo(target);
        directives.put(ControlDomain.MOVEMENT, moveTo);
        directives.put(ControlDomain.ACTION, moveTo);
        return directives;
    }

    private static EnumMap<ControlDomain, ControlDirective> impression() {
        var directives = new EnumMap<ControlDomain, ControlDirective>(ControlDomain.class);
        directives.put(ControlDomain.RELATION, new ControlDirective.ImpressionAlliance());
        return directives;
    }

    private static EnumMap<ControlDomain, ControlDirective> aiTakeover() {
        var directives = new EnumMap<ControlDomain, ControlDirective>(ControlDomain.class);
        directives.put(ControlDomain.AI_EXECUTION, new ControlDirective.TakeoverAi());
        return directives;
    }

    private static MentalControlRuntime.AdapterRegistration registration(String path, int priority) {
        return new MentalControlRuntime.AdapterRegistration(
                ResourceLocation.fromNamespaceAndPath("academy", path),
                priority,
                new MentalControlAdapter() {
                    @Override
                    public boolean matches(LivingEntity subject) {
                        return true;
                    }

                    @Override
                    public ControlSupport support(
                            LivingEntity subject,
                            ControlCapability capability
                    ) {
                        return ControlSupport.UNSUPPORTED;
                    }

                    @Override
                    public ControlBinding activate(ControlContext context, ControlDirective directive) {
                        return ControlBinding.noop();
                    }
                }
        );
    }

    private static MentalControlRuntime.CapabilityCandidate candidate(
            MentalControlRuntime.AdapterRegistration registration,
            ControlSupport support
    ) {
        return new MentalControlRuntime.CapabilityCandidate(
                registration,
                support,
                support.isSupported()
                        ? ControlRejectionReason.SUPPORTED
                        : ControlRejectionReason.UNSUPPORTED_CAPABILITY
        );
    }

    @Test
    void higherPriorityAndNewestTieWin() {
        var table = new MentalControlRuntime.LeaseTable();
        var controller = UUID.randomUUID();
        var subject = UUID.randomUUID();
        var firstTarget = UUID.randomUUID();
        var highTarget = UUID.randomUUID();
        var newestTarget = UUID.randomUUID();

        table.add(input(controller, subject, SOURCE_A, 1, 100, target(firstTarget)));
        table.add(input(UUID.randomUUID(), subject, SOURCE_B, 2, 100, target(highTarget)));
        assertEquals(highTarget, table.forcedTarget(subject, 0));

        table.add(input(UUID.randomUUID(), subject, ResourceLocation.withDefaultNamespace("test_c"), 2, 100, target(newestTarget)));
        assertEquals(newestTarget, table.forcedTarget(subject, 0));
    }

    @Test
    void sameControllerSourceAndDomainReplacePreviousLease() {
        var table = new MentalControlRuntime.LeaseTable();
        var controller = UUID.randomUUID();
        var subject = UUID.randomUUID();
        var first = table.add(input(controller, subject, SOURCE_A, 1, 100, target(UUID.randomUUID())));
        var replacementTarget = UUID.randomUUID();
        var replacement = table.add(input(controller, subject, SOURCE_A, 1, 100, target(replacementTarget)));

        assertFalse(table.isActive(first));
        assertTrue(table.isActive(replacement));
        assertEquals(replacementTarget, table.forcedTarget(subject, 0));
    }

    @Test
    void freezeRequiresBothEffectiveDomainsAndCloseIsIdempotent() {
        var table = new MentalControlRuntime.LeaseTable();
        var subject = UUID.randomUUID();
        var freeze = table.add(input(UUID.randomUUID(), subject, SOURCE_A, 1, 100, freeze()));

        assertTrue(table.isFrozen(subject, 0));
        table.remove(freeze);
        table.remove(freeze);
        assertFalse(table.isFrozen(subject, 0));
    }

    @Test
    void expiredLeaseNoLongerWinsAndIsRemovedByTickCleanup() {
        var table = new MentalControlRuntime.LeaseTable();
        var subject = UUID.randomUUID();
        var lease = table.add(input(UUID.randomUUID(), subject, SOURCE_A, 1, 20, target(UUID.randomUUID())));

        assertNull(table.forcedTarget(subject, 20));
        table.expire(20);
        assertFalse(table.isActive(lease));
    }

    @Test
    void cachedWinnerFallsBackAfterExpiryCleanup() {
        var table = new MentalControlRuntime.LeaseTable();
        var subject = UUID.randomUUID();
        var fallbackTarget = UUID.randomUUID();
        var expiringTarget = UUID.randomUUID();
        table.add(input(UUID.randomUUID(), subject, SOURCE_A, 1, 100, target(fallbackTarget)));
        table.add(input(UUID.randomUUID(), subject, SOURCE_B, 2, 20, target(expiringTarget)));

        assertEquals(expiringTarget, table.forcedTarget(subject, 0));
        table.expire(20);
        assertEquals(fallbackTarget, table.forcedTarget(subject, 20));
    }

    @Test
    void controllerAndSubjectCleanupRemoveOnlyMatchingLeases() {
        var table = new MentalControlRuntime.LeaseTable();
        var controller = UUID.randomUUID();
        var otherController = UUID.randomUUID();
        var subject = UUID.randomUUID();
        var otherSubject = UUID.randomUUID();
        var controllerLease = table.add(input(controller, subject, SOURCE_A, 1, 100, target(UUID.randomUUID())));
        var otherSubjectLease = table.add(input(controller, otherSubject, SOURCE_A, 1, 100, freeze()));
        var survivingLease = table.add(input(otherController, subject, SOURCE_B, 1, 100, freeze()));

        table.removeByController(controller);
        assertFalse(table.isActive(controllerLease));
        assertFalse(table.isActive(otherSubjectLease));
        assertTrue(table.isActive(survivingLease));

        table.removeBySubject(subject);
        assertFalse(table.isActive(survivingLease));
    }

    @Test
    void restoringSnapshotRecoversLeaseReplacedDuringFailedActivation() {
        var table = new MentalControlRuntime.LeaseTable();
        var controller = UUID.randomUUID();
        var subject = UUID.randomUUID();
        var originalTarget = UUID.randomUUID();
        var original = table.add(input(controller, subject, SOURCE_A, 1, 100, target(originalTarget)));
        var snapshot = table.snapshotState();

        var replacement = table.add(input(
                controller,
                subject,
                SOURCE_A,
                1,
                100,
                target(UUID.randomUUID())
        ));
        assertFalse(table.isActive(original));
        assertTrue(table.isActive(replacement));

        table.restore(snapshot);

        assertTrue(table.isActive(original));
        assertFalse(table.isActive(replacement));
        assertEquals(originalTarget, table.forcedTarget(subject, 0));
    }

    @Test
    void refreshingOneDomainReplacesThePriorScopedRequestAsOneUnit() {
        var table = new MentalControlRuntime.LeaseTable();
        var controller = UUID.randomUUID();
        var subject = UUID.randomUUID();
        var directives = freeze();
        directives.put(ControlDomain.TARGET, new ControlDirective.ForceTarget(UUID.randomUUID()));
        var original = table.add(input(controller, subject, SOURCE_A, 1, 100, directives));
        var replacementTarget = UUID.randomUUID();

        var targetReplacement = table.add(input(
                controller,
                subject,
                SOURCE_A,
                1,
                100,
                target(replacementTarget)
        ));

        assertFalse(table.isActive(original));
        assertTrue(table.isActive(targetReplacement));
        assertFalse(table.isFrozen(subject, 0));
        assertTrue(table.effectiveDomains(original, 0).isEmpty());
        assertEquals(replacementTarget, table.forcedTarget(subject, 0));

        table.remove(original);

        assertFalse(table.isActive(original));
        assertTrue(table.isActive(targetReplacement));
        assertFalse(table.isFrozen(subject, 0));
        assertEquals(replacementTarget, table.forcedTarget(subject, 0));
    }

    @Test
    void independentScopesFromTheSameSourceCanPreemptAndResume() {
        var table = new MentalControlRuntime.LeaseTable();
        var controller = UUID.randomUUID();
        var subject = UUID.randomUUID();
        var firstScope = UUID.randomUUID();
        var secondScope = UUID.randomUUID();
        var firstTarget = UUID.randomUUID();
        var secondTarget = UUID.randomUUID();
        var first = table.add(new MentalControlRuntime.LeaseInput(
                controller,
                subject,
                SOURCE_A,
                firstScope,
                10,
                100,
                DIMENSION,
                DIMENSION,
                target(firstTarget),
                null
        ));
        var second = table.add(new MentalControlRuntime.LeaseInput(
                controller,
                subject,
                SOURCE_A,
                secondScope,
                20,
                100,
                DIMENSION,
                DIMENSION,
                target(secondTarget),
                null
        ));

        assertTrue(table.isActive(first));
        assertTrue(table.isActive(second));
        assertTrue(table.effectiveDomains(first, 0).isEmpty());
        assertEquals(Set.of(ControlDomain.TARGET), table.effectiveDomains(second, 0));
        assertEquals(secondTarget, table.forcedTarget(subject, 0));

        table.remove(second);

        assertEquals(Set.of(ControlDomain.TARGET), table.effectiveDomains(first, 0));
        assertEquals(firstTarget, table.forcedTarget(subject, 0));
    }

    @Test
    void disjointAiAndNavigationDomainsCanBeOwnedByOneScopedJob() {
        var table = new MentalControlRuntime.LeaseTable();
        var controller = UUID.randomUUID();
        var subject = UUID.randomUUID();
        var scope = UUID.randomUUID();
        var ai = table.add(new MentalControlRuntime.LeaseInput(
                controller, subject, SOURCE_A, scope, 100, 100,
                DIMENSION, DIMENSION, aiTakeover(), null));
        var movement = table.add(new MentalControlRuntime.LeaseInput(
                controller, subject, SOURCE_A, scope, 100, 100,
                DIMENSION, DIMENSION, path(UUID.randomUUID()), null));

        assertEquals(Set.of(ControlDomain.AI_EXECUTION), table.effectiveDomains(ai, 0));
        assertEquals(
                Set.of(ControlDomain.MOVEMENT, ControlDomain.ACTION),
                table.effectiveDomains(movement, 0)
        );
        assertEquals(
                AttackDecision.DENY,
                MentalControlRuntime.controlledAttackDecision(
                        table,
                        new MentalControlRuntime.TargetWhitelist(),
                        subject,
                        UUID.randomUUID(),
                        0
                )
        );
    }

    @Test
    void multiDomainLoserOwnsNothingAndResumesAfterWinnerCloses() {
        var table = new MentalControlRuntime.LeaseTable();
        var subject = UUID.randomUUID();
        var freeze = table.add(input(
                UUID.randomUUID(), subject, SOURCE_A, 10, 100, freeze()));
        var path = table.add(input(
                UUID.randomUUID(), subject, SOURCE_B, 20, 100, path(UUID.randomUUID())));

        assertTrue(table.effectiveDomains(freeze, 0).isEmpty());
        assertEquals(
                Set.of(ControlDomain.MOVEMENT, ControlDomain.ACTION),
                table.effectiveDomains(path, 0)
        );

        table.remove(path);

        assertEquals(
                Set.of(ControlDomain.MOVEMENT, ControlDomain.ACTION),
                table.effectiveDomains(freeze, 0)
        );
    }

    @Test
    void capabilitySelectionFallsBackFromAnUnsupportedSpecializedAdapter() {
        var specialized = registration("specialized", 100);
        var generic = registration("generic", Integer.MIN_VALUE);

        var resolution = MentalControlRuntime.selectAdapter(
                ControlCapability.FREEZE_AI,
                List.of(
                        candidate(specialized, ControlSupport.UNSUPPORTED),
                        candidate(generic, ControlSupport.BEST_EFFORT)
                ),
                List.of()
        );

        assertTrue(resolution.evaluation().supported());
        assertEquals(generic.id(), resolution.evaluation().adapterId().orElseThrow());
    }

    @Test
    void equallyPreferredCapabilityAdaptersAreRejectedAsAmbiguous() {
        var first = registration("first", 10);
        var second = registration("second", 10);

        var resolution = MentalControlRuntime.selectAdapter(
                ControlCapability.RELATION_CONTROL,
                List.of(
                        candidate(first, ControlSupport.FULL),
                        candidate(second, ControlSupport.BEST_EFFORT)
                ),
                List.of()
        );

        assertFalse(resolution.evaluation().supported());
        assertEquals(ControlRejectionReason.AMBIGUOUS_ADAPTER, resolution.evaluation().reason());
    }

    @Test
    void adapterFailureAtTheWinningPriorityPreventsUntrustedFallback() {
        var broken = registration("broken", 100);
        var generic = registration("generic", 0);

        var resolution = MentalControlRuntime.selectAdapter(
                ControlCapability.FORCE_TARGET,
                List.of(candidate(generic, ControlSupport.BEST_EFFORT)),
                List.of(broken)
        );

        assertFalse(resolution.evaluation().supported());
        assertEquals(ControlRejectionReason.ADAPTER_ERROR, resolution.evaluation().reason());
    }

    @Test
    void impressionGuardUsesOnlyTheEffectiveAllianceController() {
        var table = new MentalControlRuntime.LeaseTable();
        var subject = UUID.randomUUID();
        var firstController = UUID.randomUUID();
        var winningController = UUID.randomUUID();
        table.add(input(firstController, subject, SOURCE_A, 10, 100, impression()));
        table.add(input(winningController, subject, SOURCE_B, 20, 100, impression()));

        assertFalse(MentalControlRuntime.canAssignGuardianTarget(
                table,
                firstController,
                subject,
                0
        ));
        assertTrue(MentalControlRuntime.canAssignGuardianTarget(
                table,
                winningController,
                subject,
                0
        ));
    }

    @Test
    void explicitForceTargetAlwaysBlocksImpressionGuardRedirection() {
        var table = new MentalControlRuntime.LeaseTable();
        var controller = UUID.randomUUID();
        var subject = UUID.randomUUID();
        table.add(input(controller, subject, SOURCE_A, 100, 100, impression()));
        table.add(input(controller, subject, SOURCE_B, -100, 100, target(UUID.randomUUID())));

        assertFalse(MentalControlRuntime.canAssignGuardianTarget(
                table,
                controller,
                subject,
                0
        ));
    }

    @Test
    void explicitTargetOutranksDerivedImpressionGuardLease() {
        var table = new MentalControlRuntime.LeaseTable();
        var controller = UUID.randomUUID();
        var subject = UUID.randomUUID();
        var guardTarget = UUID.randomUUID();
        var explicitTarget = UUID.randomUUID();
        table.add(input(
                controller,
                subject,
                MentalControlRuntime.IMPRESSION_GUARD_SOURCE,
                MentalControlRuntime.IMPRESSION_GUARD_PRIORITY,
                100,
                target(guardTarget)
        ));
        table.add(input(controller, subject, SOURCE_A, -100, 100, target(explicitTarget)));

        assertEquals(explicitTarget, table.forcedTarget(subject, 0));
    }

    @Test
    void impressionPacificationDoesNotTurnOutsidersIntoAllies() {
        var table = new MentalControlRuntime.LeaseTable();
        var whitelist = new MentalControlRuntime.TargetWhitelist();
        var controller = UUID.randomUUID();
        var subject = UUID.randomUUID();
        var outsider = UUID.randomUUID();
        table.add(input(controller, subject, SOURCE_A, 100, 200, impression()));

        assertEquals(
                AttackDecision.DENY,
                MentalControlRuntime.controlledAttackDecision(table, whitelist, subject, outsider, 0)
        );
        assertEquals(
                AttackDecision.PASS,
                MentalControlRuntime.relationDecision(table, whitelist, subject, outsider, 0)
        );
        assertEquals(
                AttackDecision.PASS,
                MentalControlRuntime.relationDecision(table, whitelist, outsider, subject, 0)
        );
    }

    @Test
    void retaliationAuthorizationIsExactAndExpires() {
        var table = new MentalControlRuntime.LeaseTable();
        var whitelist = new MentalControlRuntime.TargetWhitelist();
        var controller = UUID.randomUUID();
        var subject = UUID.randomUUID();
        var aggressor = UUID.randomUUID();
        var unrelated = UUID.randomUUID();
        var relationLease = table.add(input(controller, subject, SOURCE_A, 100, 200, impression()));
        whitelist.authorize(subject, aggressor, relationLease, 100);

        assertEquals(
                AttackDecision.ALLOW,
                MentalControlRuntime.controlledAttackDecision(table, whitelist, subject, aggressor, 0)
        );
        assertEquals(
                AttackDecision.DENY,
                MentalControlRuntime.controlledAttackDecision(table, whitelist, subject, unrelated, 0)
        );
        assertEquals(
                AttackDecision.DENY,
                MentalControlRuntime.controlledAttackDecision(table, whitelist, subject, aggressor, 100)
        );
    }

    @Test
    void forceTargetPreemptsAuthorizedRetaliation() {
        var table = new MentalControlRuntime.LeaseTable();
        var whitelist = new MentalControlRuntime.TargetWhitelist();
        var controller = UUID.randomUUID();
        var subject = UUID.randomUUID();
        var aggressor = UUID.randomUUID();
        var forcedTarget = UUID.randomUUID();
        var relationLease = table.add(input(controller, subject, SOURCE_A, 100, 200, impression()));
        whitelist.authorize(subject, aggressor, relationLease, 100);
        table.add(input(controller, subject, SOURCE_B, 10, 200, target(forcedTarget)));

        assertEquals(
                AttackDecision.ALLOW,
                MentalControlRuntime.controlledAttackDecision(table, whitelist, subject, forcedTarget, 0)
        );
        assertEquals(
                AttackDecision.DENY,
                MentalControlRuntime.controlledAttackDecision(table, whitelist, subject, aggressor, 0)
        );
    }

    @Test
    void pathControlDeniesAutonomousTargetsButExplicitTargetStillWins() {
        var table = new MentalControlRuntime.LeaseTable();
        var whitelist = new MentalControlRuntime.TargetWhitelist();
        var controller = UUID.randomUUID();
        var subject = UUID.randomUUID();
        var outsider = UUID.randomUUID();
        var explicitTarget = UUID.randomUUID();
        table.add(input(controller, subject, SOURCE_A, 100, 200, path(UUID.randomUUID())));

        assertEquals(
                AttackDecision.DENY,
                MentalControlRuntime.controlledAttackDecision(table, whitelist, subject, outsider, 0)
        );

        table.add(input(controller, subject, SOURCE_B, 100, 200, target(explicitTarget)));
        assertEquals(
                AttackDecision.ALLOW,
                MentalControlRuntime.controlledAttackDecision(
                        table, whitelist, subject, explicitTarget, 0)
        );
        assertEquals(
                AttackDecision.DENY,
                MentalControlRuntime.controlledAttackDecision(table, whitelist, subject, outsider, 0)
        );
    }

    @Test
    void replacingAllianceInvalidatesOldRetaliationAuthorization() {
        var table = new MentalControlRuntime.LeaseTable();
        var whitelist = new MentalControlRuntime.TargetWhitelist();
        var controller = UUID.randomUUID();
        var subject = UUID.randomUUID();
        var aggressor = UUID.randomUUID();
        var original = table.add(input(controller, subject, SOURCE_A, 100, 200, impression()));
        whitelist.authorize(subject, aggressor, original, 100);
        table.add(input(controller, subject, SOURCE_A, 100, 200, impression()));

        assertEquals(
                AttackDecision.DENY,
                MentalControlRuntime.controlledAttackDecision(table, whitelist, subject, aggressor, 0)
        );
    }

    @Test
    void replacingOrClosingAllianceRemovesItsDerivedGuardianTarget() {
        var table = new MentalControlRuntime.LeaseTable();
        var controller = UUID.randomUUID();
        var subject = UUID.randomUUID();
        var aggressor = UUID.randomUUID();
        var originalRelation = table.add(input(
                controller,
                subject,
                SOURCE_A,
                100,
                200,
                impression()
        ));
        var originalGuard = table.add(guardianInput(
                controller,
                subject,
                aggressor,
                originalRelation
        ));

        var replacementRelation = table.add(input(
                controller,
                subject,
                SOURCE_A,
                100,
                200,
                impression()
        ));
        table.removeInvalidImpressionGuards(Set.of(subject), 0);

        assertFalse(table.isActive(originalGuard));
        assertNull(table.forcedTarget(subject, 0));

        var replacementGuard = table.add(guardianInput(
                controller,
                subject,
                aggressor,
                replacementRelation
        ));
        table.remove(replacementRelation);
        table.removeInvalidImpressionGuards(Set.of(subject), 0);

        assertFalse(table.isActive(replacementGuard));
        assertNull(table.forcedTarget(subject, 0));
    }

    @Test
    void expiryOfOneScopeDoesNotReleaseTheOtherScopeOrItsReplacement() {
        var table = new MentalControlRuntime.LeaseTable();
        var controller = UUID.randomUUID();
        var subject = UUID.randomUUID();
        var scope = UUID.randomUUID();
        var early = table.add(new MentalControlRuntime.LeaseInput(
                controller, subject, SOURCE_A, scope, 2, 5, DIMENSION, DIMENSION, freeze(), null));
        var replacement = table.add(new MentalControlRuntime.LeaseInput(
                controller, subject, SOURCE_A, scope, 2, 10, DIMENSION, DIMENSION, freeze(), null));
        var other = table.add(new MentalControlRuntime.LeaseInput(
                controller, subject, SOURCE_A, UUID.randomUUID(), 1, 20, DIMENSION, DIMENSION, freeze(), null));

        assertFalse(table.isActive(early));
        table.expire(5);
        assertEquals(Set.of(ControlDomain.MOVEMENT, ControlDomain.ACTION), table.effectiveDomains(replacement, 5));
        assertTrue(table.effectiveDomains(other, 5).isEmpty());
        table.expire(10);
        assertFalse(table.isActive(replacement));
        assertEquals(Set.of(ControlDomain.MOVEMENT, ControlDomain.ACTION), table.effectiveDomains(other, 10));
        table.expire(20);
        assertTrue(table.isEmpty());
    }

    @Test
    void explicitRosterMisidentificationCanTriggerOtherGuardians() {
        var table = new MentalControlRuntime.LeaseTable();
        var whitelist = new MentalControlRuntime.TargetWhitelist();
        var controller = UUID.randomUUID();
        var aggressor = UUID.randomUUID();
        var guardian = UUID.randomUUID();
        table.add(input(controller, aggressor, SOURCE_A, 100, 200, impression()));
        table.add(input(controller, guardian, SOURCE_A, 100, 200, impression()));

        assertEquals(
                AttackDecision.DENY,
                MentalControlRuntime.controlledAttackDecision(
                        table,
                        whitelist,
                        aggressor,
                        controller,
                        0
                )
        );

        table.add(input(controller, aggressor, SOURCE_B, 100, 200, target(controller)));

        assertEquals(
                AttackDecision.ALLOW,
                MentalControlRuntime.controlledAttackDecision(
                        table,
                        whitelist,
                        aggressor,
                        controller,
                        0
                )
        );
        assertTrue(MentalControlRuntime.canAssignGuardianTarget(
                table,
                controller,
                guardian,
                0
        ));
    }
}
