package org.academy.hack.coremod.transform;

import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.neoforgespi.transformation.*;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

public final class AcademyCoremodProvider implements ClassProcessorProvider {
    private static final Logger LOGGER = LoggerFactory.getLogger(AcademyCoremodProvider.class);
    private static final ProcessorName EXTERNAL_FIELDS = new ProcessorName("academy_hack", "external_attachment_fields");

    @Override
    public void createProcessors(Context context, Collector collector) {
        var loader = FMLLoader.getCurrentOrNull();
        if (loader != null && loader.getLoadingModList().hasErrors()) return;

        var startupIndexes = new StartupClassIndexes();
        var integrity = new VectorMixinIntegrity();
        collector.add(integrity.captureProcessor());
        collector.add(integrity.restoreProcessor());
        collector.add(new HealthReadProcessor());
        collector.add(new MisakaEntityProcessor());
        collector.add(new AuxiliaryHealthProcessor(startupIndexes));
        collector.add(new DeathCallbackProcessor(startupIndexes));
        collector.add(new InputMutationProcessor(startupIndexes));
        collector.add(new TemporalBoundaryProcessor());
        collector.add(new ExternalAttachmentProcessor(startupIndexes));
    }

    private static final class DeathCallbackProcessor implements ClassProcessor {
        private final StartupClassIndexes startupIndexes;
        private Set<String> targets = Set.of();

        private DeathCallbackProcessor(StartupClassIndexes startupIndexes) {
            this.startupIndexes = startupIndexes;
        }

        @Override
        public void link(LinkContext context) {
            targets = startupIndexes.get().deathCallbacks();
        }

        @Override
        public ProcessorName name() {
            return new ProcessorName("academy_hack", "committed_death_callbacks");
        }

        @Override
        public Set<ProcessorName> runsAfter() {
            return Set.of(ClassProcessorIds.MIXIN, ClassProcessorIds.COMPUTING_FRAMES, VectorMixinIntegrity.RESTORE);
        }

        @Override
        public boolean handlesClass(SelectionContext context) {
            return !context.empty() && (DeathCallbackDispatcherTransformer.NOTIFICATIONS.equals(context.type().getInternalName())
                    || targets.contains(context.type().getInternalName()));
        }

        @Override
        public ComputeFlags processClass(TransformationContext context) {
            int changed = DeathCallbackDispatcherTransformer.apply(context.node());
            if (changed == 0) return ComputeFlags.NO_REWRITE;
            context.audit("committed-death-callbacks", Integer.toString(changed));
            return ComputeFlags.COMPUTE_MAXS;
        }
    }

    private static final class AuxiliaryHealthProcessor implements ClassProcessor {
        private final StartupClassIndexes startupIndexes;
        private final boolean hackAllDamageVitalSuppression =
                CustomHealthEntityIndex.loadHackAllDamageVitalSuppression(Path.of("config", "academy-server.json"));
        private @Nullable VectorHealthFieldIndex index;
        private ExternalVitalFlowIndex flows = new ExternalVitalFlowIndex();
        private CustomHealthEntityIndex customHealth = new CustomHealthEntityIndex();
        private Set<String> targets = Set.of();

        private AuxiliaryHealthProcessor(StartupClassIndexes startupIndexes) {
            this.startupIndexes = startupIndexes;
        }

        @Override
        public void link(LinkContext context) {
            var indexes = startupIndexes.get();
            index = indexes.vitality();
            flows = indexes.flows();
            customHealth = indexes.customHealth();
            index.finishStartup();
            targets = index.targets();
        }

        @Override
        public ProcessorName name() {
            return new ProcessorName("academy_hack", "auxiliary_health_fields");
        }

        @Override
        public Set<ProcessorName> runsBefore() {
            return Set.of(EXTERNAL_FIELDS);
        }

        @Override
        public Set<ProcessorName> runsAfter() {
            return Set.of(ClassProcessorIds.MIXIN, ClassProcessorIds.SIMPLE_PROCESSORS_GROUP,
                    ClassProcessorIds.COMPUTING_FRAMES, VectorMixinIntegrity.RESTORE);
        }

        @Override
        public boolean handlesClass(SelectionContext context) {
            String internal = context.type().getInternalName();
            return !context.empty() && (targets.contains(internal)
                    || flows.target(internal)
                    || customHealth.damageCapTargets().contains(internal)
                    || (hackAllDamageVitalSuppression && customHealth.healthReadTargets().contains(internal))
                    || ExternalVitalQueryTransformer.target(internal));
        }

        @Override
        public ComputeFlags processClass(TransformationContext context) {
            if (index == null) throw new IllegalStateException("Auxiliary health processor has not linked");
            int changed = targets.contains(context.node().name)
                    ? VectorHealthFieldTransformer.apply(context.node(), index::protects, index::direction) : 0;
            if (changed > 0) context.audit("auxiliary-health-fields", Integer.toString(changed));
            int guarded = ExternalVitalQueryTransformer.apply(context.node(), flows);
            if (guarded > 0) context.audit("external-vital-queries", Integer.toString(guarded));
            int restrictions = ExternalVitalRestrictionTransformer.apply(context.node(), flows);
            if (restrictions > 0) context.audit("external-vital-restrictions", Integer.toString(restrictions));
            int customReads = hackAllDamageVitalSuppression && customHealth.healthReadTargets().contains(context.node().name)
                    ? VectorHealthReadTransformer.applyOverride(context.node()) : 0;
            if (customReads > 0) context.audit("custom-health-reads", Integer.toString(customReads));
            int capBypasses = customHealth.damageCapTargets().contains(context.node().name)
                    ? ExternalDamageCapBypassTransformer.apply(context.node()) : 0;
            if (capBypasses > 0) context.audit("external-damage-cap-bypass", Integer.toString(capBypasses));
            return changed + guarded + restrictions + customReads + capBypasses == 0
                    ? ComputeFlags.NO_REWRITE : ComputeFlags.COMPUTE_FRAMES;
        }
    }

    private static final class ExternalAttachmentProcessor implements ClassProcessor {
        private final StartupClassIndexes startupIndexes;
        private @Nullable ExternalAttachmentFieldIndex index;
        private Set<String> targets = Set.of();

        private ExternalAttachmentProcessor(StartupClassIndexes startupIndexes) {
            this.startupIndexes = startupIndexes;
        }

        @Override
        public void link(LinkContext context) {
            index = startupIndexes.get().attachments();
            targets = index.targets();
        }

        @Override
        public ProcessorName name() {
            return EXTERNAL_FIELDS;
        }

        @Override
        public Set<ProcessorName> runsAfter() {
            return Set.of(ClassProcessorIds.MIXIN, ClassProcessorIds.COMPUTING_FRAMES, ClassProcessorIds.SIMPLE_PROCESSORS_GROUP);
        }

        @Override
        public boolean handlesClass(SelectionContext context) {
            return !context.empty() && (ExternalAttachmentFieldTransformer.GUARD.equals(context.type().getInternalName())
                    || targets.contains(context.type().getInternalName()));
        }

        @Override
        public ComputeFlags processClass(TransformationContext context) {
            if (index == null) throw new IllegalStateException("Attachment processor has not linked");
            int changed = ExternalAttachmentFieldTransformer.apply(context.node(), index);
            if (changed == 0) return ComputeFlags.NO_REWRITE;
            context.audit("external-attachment-fields", Integer.toString(changed));
            return ComputeFlags.COMPUTE_FRAMES;
        }
    }

    private static final class InputMutationProcessor implements ClassProcessor {
        private final StartupClassIndexes startupIndexes;
        private final SovereigntySettings settings = SovereigntySettings.load(Path.of("config", "academy-server.json"));
        private @Nullable InputFieldOwnership inputFields;
        private Set<String> targets = Set.of();

        private InputMutationProcessor(StartupClassIndexes startupIndexes) {
            this.startupIndexes = startupIndexes;
        }

        @Override
        public void link(LinkContext context) {
            inputFields = new InputFieldOwnership(context.bytecodeProvider());
            var selected = new HashSet<>(startupIndexes.get().inputMutations());
            for (var site : settings.methods()) selected.add(site.substring(0, site.indexOf('.')));
            targets = Set.copyOf(selected);
        }

        @Override
        public ProcessorName name() {
            return new ProcessorName("academy_hack", "input_mutation_boundary");
        }

        @Override
        public Set<ProcessorName> runsAfter() {
            return Set.of(ClassProcessorIds.MIXIN, ClassProcessorIds.SIMPLE_PROCESSORS_GROUP,
                    ClassProcessorIds.COMPUTING_FRAMES, VectorMixinIntegrity.RESTORE);
        }

        @Override
        public boolean handlesClass(SelectionContext context) {
            return !context.empty() && targets.contains(context.type().getInternalName());
        }

        @Override
        public ComputeFlags processClass(TransformationContext context) {
            var fields = inputFields;
            if (fields == null) throw new IllegalStateException("Input processor has not linked");
            int changed = TemporalInputTransformer.apply(context.node(), field -> fields.isInputField(context.node(), field));
            int guarded = SovereigntyTransformer.apply(context.node(), settings, fields);
            if (guarded != 0) context.audit("control-sovereignty", Integer.toString(guarded));
            changed += guarded;
            if (changed == 0) return ComputeFlags.NO_REWRITE;
            context.audit("temporal-input-writes", Integer.toString(changed));
            return ComputeFlags.COMPUTE_FRAMES;
        }
    }

    private abstract static class AfterMixinProcessor extends SimpleClassProcessor {
        @Override
        public Set<ProcessorName> runsAfter() {
            return Set.of(ClassProcessorIds.SIMPLE_PROCESSORS_GROUP,
                    ClassProcessorIds.COMPUTING_FRAMES, ClassProcessorIds.MIXIN);
        }
    }

    private static final class TemporalBoundaryProcessor extends AfterMixinProcessor {
        private static final Set<Target> TARGETS = Set.of(
                new Target("org.academy.internal.server.time.TemporalBoundaryProtection"),
                new Target("net.minecraft.server.level.ServerLevel"),
                new Target("net.minecraft.client.multiplayer.ClientLevel"),
                new Target("net.minecraft.client.KeyboardHandler"),
                new Target("net.minecraft.client.MouseHandler"),
                new Target("org.academy.api.client.input.InputSystem"));

        @Override
        public ProcessorName name() {
            return new ProcessorName("academy_hack", "temporal_boundary");
        }

        @Override
        public Set<Target> targets() {
            return TARGETS;
        }

        @Override
        public void transform(ClassNode input, SimpleTransformationContext context) {
            TemporalBoundaryTransformer.apply(input);
        }
    }

    private static final class HealthReadProcessor extends AfterMixinProcessor {
        private static final Set<Target> TARGETS = Set.of(
                new Target("net.minecraft.world.entity.LivingEntity"),
                new Target("org.academy.internal.common.ability.accelerator.reflection.VectorHealthLedger"));

        @Override
        public ProcessorName name() {
            return new ProcessorName("academy_hack", "health_read_inliner");
        }

        @Override
        public Set<Target> targets() {
            return TARGETS;
        }

        @Override
        public void transform(ClassNode input, SimpleTransformationContext context) {
            if (input.name.equals(VectorHealthReadTransformer.LEDGER)) {
                VectorHealthReadTransformer.apply(input);
                return;
            }
            HealthReadInliner.apply(input);
            VectorHealthReadTransformer.apply(input);
            MisakaProtectionTransformer.applyLiving(input);
            LOGGER.debug("Applied health read processor to {}", input.name);
        }
    }

    private static final class MisakaEntityProcessor extends AfterMixinProcessor {
        @Override
        public ProcessorName name() {
            return new ProcessorName("academy_hack", "misaka_entity_protection");
        }

        @Override
        public Set<Target> targets() {
            return Set.of(new Target("net.minecraft.world.entity.Entity"), new Target("net.minecraft.world.entity.Mob"));
        }

        @Override
        public void transform(ClassNode input, SimpleTransformationContext context) {
            if (input.name.equals("net/minecraft/world/entity/Mob")) MisakaProtectionTransformer.applyMob(input);
            else MisakaProtectionTransformer.applyEntity(input);
        }
    }
}
