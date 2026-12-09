package org.academy.internal.coremod.transform;

import net.neoforged.neoforgespi.transformation.ClassProcessorIds;
import net.neoforged.neoforgespi.transformation.ClassProcessorProvider;
import net.neoforged.neoforgespi.transformation.ProcessorName;
import net.neoforged.neoforgespi.transformation.SimpleClassProcessor;
import net.neoforged.neoforgespi.transformation.SimpleTransformationContext;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Set;

/** Bytecode-only processors loaded before the game module layer is created. */
public final class AcademyCoremodProvider implements ClassProcessorProvider {
    private static final Logger LOGGER = LoggerFactory.getLogger(AcademyCoremodProvider.class);

    @Override
    public void createProcessors(Context context, Collector collector) {
        var startupIndexes = new StartupClassIndexes();
        var integrity = new VectorMixinIntegrity();
        collector.add(integrity.captureProcessor());
        collector.add(integrity.restoreProcessor());
        collector.add(new InputMutationProcessor(startupIndexes));
        collector.add(new TemporalBoundaryProcessor());
        collector.add(new WorldWeaverConfigProcessor());
        collector.add(new HealthReadProcessor());
        collector.add(new MisakaEntityProcessor());
        collector.add(new AuxiliaryHealthProcessor(startupIndexes));
        collector.add(new DeathCallbackProcessor(startupIndexes));
        collector.add(new ExternalAttachmentProcessor());
    }

    private static final class ExternalAttachmentProcessor implements net.neoforged.neoforgespi.transformation.ClassProcessor {
        private ExternalAttachmentFieldIndex index;
        private Set<String> targets = Set.of();

        @Override public void link(LinkContext context) {
            index = ExternalAttachmentFieldIndex.load();
            targets = index.targets();
        }
        @Override public ProcessorName name() { return new ProcessorName("academy", "external_attachment_fields"); }
        @Override public Set<ProcessorName> runsAfter() {
            return Set.of(ClassProcessorIds.MIXIN, ClassProcessorIds.COMPUTING_FRAMES, VectorMixinIntegrity.RESTORE,
                    new ProcessorName("academy", "auxiliary_health_fields"));
        }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && targets.contains(context.type().getInternalName());
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            int changed = ExternalAttachmentFieldTransformer.apply(context.node(), index);
            if (changed == 0) return ComputeFlags.NO_REWRITE;
            context.audit("external-attachment-fields", Integer.toString(changed));
            return ComputeFlags.COMPUTE_FRAMES;
        }
    }

    private static final class DeathCallbackProcessor implements net.neoforged.neoforgespi.transformation.ClassProcessor {
        private final StartupClassIndexes startupIndexes;
        private Set<String> targets = Set.of();

        private DeathCallbackProcessor(StartupClassIndexes startupIndexes) {
            this.startupIndexes = startupIndexes;
        }

        @Override public void link(LinkContext context) { targets = startupIndexes.get().deathCallbacks(); }
        @Override public ProcessorName name() { return new ProcessorName("academy", "committed_death_callbacks"); }
        @Override public Set<ProcessorName> runsAfter() {
            return Set.of(ClassProcessorIds.MIXIN, ClassProcessorIds.COMPUTING_FRAMES, VectorMixinIntegrity.RESTORE);
        }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && targets.contains(context.type().getInternalName());
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            int changed = DeathCallbackDispatcherTransformer.apply(context.node());
            if (changed == 0) return ComputeFlags.NO_REWRITE;
            context.audit("committed-death-callbacks", Integer.toString(changed));
            return ComputeFlags.COMPUTE_MAXS;
        }
    }

    private static final class AuxiliaryHealthProcessor implements net.neoforged.neoforgespi.transformation.ClassProcessor {
        private final StartupClassIndexes startupIndexes;
        private VectorHealthFieldIndex index;
        private Set<String> targets = Set.of();

        private AuxiliaryHealthProcessor(StartupClassIndexes startupIndexes) {
            this.startupIndexes = startupIndexes;
        }

        @Override public void link(LinkContext context) {
            index = startupIndexes.get().vitality();
            index.finishStartup();
            targets = index.targets();
        }
        @Override public ProcessorName name() { return new ProcessorName("academy", "auxiliary_health_fields"); }
        @Override public Set<ProcessorName> runsAfter() {
            return Set.of(ClassProcessorIds.MIXIN, ClassProcessorIds.SIMPLE_PROCESSORS_GROUP,
                    ClassProcessorIds.COMPUTING_FRAMES, VectorMixinIntegrity.RESTORE);
        }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && targets.contains(context.type().getInternalName());
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            int changed = VectorHealthFieldTransformer.apply(context.node(), index::protects, index::direction);
            if (changed > 0) context.audit("auxiliary-health-fields", Integer.toString(changed));
            return changed == 0 ? ComputeFlags.NO_REWRITE : ComputeFlags.COMPUTE_FRAMES;
        }
    }

    private abstract static class AfterMixinProcessor extends SimpleClassProcessor {
        @Override
        public Set<ProcessorName> runsAfter() {
            return Set.of(ClassProcessorIds.SIMPLE_PROCESSORS_GROUP,
                    ClassProcessorIds.COMPUTING_FRAMES, ClassProcessorIds.MIXIN);
        }
    }

    private static final class InputMutationProcessor implements net.neoforged.neoforgespi.transformation.ClassProcessor {
        private final StartupClassIndexes startupIndexes;
        private InputFieldOwnership inputFields;
        private Set<String> targets = Set.of();

        private InputMutationProcessor(StartupClassIndexes startupIndexes) {
            this.startupIndexes = startupIndexes;
        }

        @Override public void link(LinkContext context) {
            inputFields = new InputFieldOwnership(context.bytecodeProvider());
            targets = startupIndexes.get().inputMutations();
        }
        @Override public ProcessorName name() { return new ProcessorName("academy", "input_mutation_boundary"); }
        @Override public Set<ProcessorName> runsAfter() {
            return Set.of(ClassProcessorIds.MIXIN, ClassProcessorIds.SIMPLE_PROCESSORS_GROUP,
                    ClassProcessorIds.COMPUTING_FRAMES, VectorMixinIntegrity.RESTORE);
        }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && targets.contains(context.type().getInternalName());
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            int changed = TemporalInputTransformer.apply(context.node(), field -> inputFields.isInputField(context.node(), field));
            if (changed > 0) context.audit("temporal-input-writes", Integer.toString(changed));
            return changed == 0 ? ComputeFlags.NO_REWRITE : ComputeFlags.COMPUTE_FRAMES;
        }
    }

    private static final class TemporalBoundaryProcessor extends AfterMixinProcessor {
        private static final Set<Target> TARGETS = Set.of(
                new Target("net.minecraft.server.level.ServerLevel"),
                new Target("net.minecraft.client.multiplayer.ClientLevel"),
                new Target("net.minecraft.client.KeyboardHandler"),
                new Target("net.minecraft.client.MouseHandler"),
                new Target("org.academy.api.client.input.InputSystem"));

        @Override
        public ProcessorName name() {
            return new ProcessorName("academy", "temporal_boundary");
        }

        @Override
        public Set<Target> targets() {
            return TARGETS;
        }

        @Override
        public void transform(ClassNode input, SimpleTransformationContext context) {
            TemporalBoundaryTransformer.apply(input);
            LOGGER.debug("Applied temporal boundary processor to {}", input.name);
        }
    }

    private static final class WorldWeaverConfigProcessor extends AfterMixinProcessor {
        private static final Set<Target> TARGETS = Set.of(
                new Target("net.minecraft.world.level.levelgen.feature.EndSpikeFeature"),
                new Target("net.minecraft.world.level.levelgen.feature.EndSpikeFeature$EndSpike"),
                new Target("net.minecraft.world.level.levelgen.feature.EndPodiumFeature"));

        @Override
        public ProcessorName name() {
            return new ProcessorName("academy", "world_weaver_config");
        }

        @Override
        public Set<Target> targets() {
            return TARGETS;
        }

        @Override
        public void transform(ClassNode input, SimpleTransformationContext context) {
            var changed = WorldWeaverConfigTransformer.apply(input);
            LOGGER.debug("Applied WorldWeaver config processor to {} ({} calls)", input.name, changed);
        }
    }

    private static final class HealthReadProcessor extends AfterMixinProcessor {
        private static final Set<Target> TARGETS = Set.of(
                new Target("net.minecraft.world.entity.LivingEntity"));

        @Override
        public ProcessorName name() {
            return new ProcessorName("academy", "health_read_inliner");
        }

        @Override
        public Set<Target> targets() {
            return TARGETS;
        }

        @Override
        public void transform(ClassNode input, SimpleTransformationContext context) {
            HealthReadInliner.apply(input);
            VectorHealthReadTransformer.apply(input);
            MisakaProtectionTransformer.applyLiving(input);
            LOGGER.debug("Applied health read processor to {}", input.name);
        }
    }

    private static final class MisakaEntityProcessor extends AfterMixinProcessor {
        @Override
        public ProcessorName name() {
            return new ProcessorName("academy", "misaka_entity_protection");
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
