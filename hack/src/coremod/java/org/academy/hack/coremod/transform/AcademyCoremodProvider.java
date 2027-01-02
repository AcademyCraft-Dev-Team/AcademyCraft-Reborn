package org.academy.hack.coremod.transform;

import cpw.mods.modlauncher.api.ITransformer;
import cpw.mods.modlauncher.api.ITransformerActivity;
import cpw.mods.modlauncher.api.ITransformerVotingContext;
import cpw.mods.modlauncher.api.TargetType;
import cpw.mods.modlauncher.api.TransformerVoteResult;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.neoforgespi.coremod.ICoreMod;
import org.objectweb.asm.tree.ClassNode;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

public final class AcademyCoremodProvider implements ICoreMod {
    static final Optional<ClassTransformer> TRANSFORMER = createTransformer();

    private static Optional<ClassTransformer> createTransformer() {
        var mods = FMLLoader.getLoadingModList();
        if (mods != null && mods.hasErrors()) return Optional.empty();
        return Optional.of(new ClassTransformer(new StartupClassIndexes().get()));
    }

    @Override
    public Iterable<? extends ITransformer<?>> getTransformers() {
        return TRANSFORMER.stream().toList();
    }

    static final class ClassTransformer implements ITransformer<ClassNode> {
        private static final Set<String> BOUNDARIES = Set.of(
                "org/academy/internal/server/time/TemporalBoundaryProtection",
                "net/minecraft/server/level/ServerLevel",
                "net/minecraft/client/multiplayer/ClientLevel",
                "net/minecraft/client/KeyboardHandler",
                "net/minecraft/client/MouseHandler",
                "org/academy/api/client/input/InputSystem");
        private final InputFieldOwnership inputFields = new InputFieldOwnership(BytecodeProvider::readSource);
        private final SovereigntySettings settings = SovereigntySettings.load(Path.of("config", "academy-server.json"));
        private final boolean hackAllDamageVitalSuppression =
                CustomHealthEntityIndex.loadHackAllDamageVitalSuppression(Path.of("config", "academy-server.json"));
        private final StartupClassIndexes.Indexes indexes;
        private final Set<String> vitalityTargets;
        private final Set<String> inputTargets;
        private final Set<String> attachmentTargets;
        private final Set<Target<ClassNode>> targets;
        private volatile Set<String> mixinTargets = Set.of();

        ClassTransformer(StartupClassIndexes.Indexes indexes) {
            this.indexes = indexes;
            indexes.vitality().finishStartup();
            vitalityTargets = indexes.vitality().targets();
            var inputs = new HashSet<>(indexes.inputMutations());
            for (var site : settings.methods()) inputs.add(site.substring(0, site.indexOf('.')));
            inputTargets = Set.copyOf(inputs);
            attachmentTargets = indexes.attachments().targets();

            var selected = new HashSet<>(BOUNDARIES);
            selected.add("net/minecraft/world/entity/Entity");
            selected.add("net/minecraft/world/entity/Mob");
            selected.add(VectorHealthReadTransformer.LEDGER);
            selected.add(ExternalAttachmentFieldTransformer.GUARD);
            selected.add(DeathCallbackDispatcherTransformer.NOTIFICATIONS);
            selected.addAll(ExternalVitalQueryTransformer.TARGETS);
            selected.addAll(vitalityTargets);
            selected.addAll(indexes.flows().targets());
            selected.addAll(indexes.deathCallbacks());
            selected.addAll(inputTargets);
            selected.addAll(attachmentTargets);
            if (hackAllDamageVitalSuppression) {
                selected.addAll(indexes.customHealth().targets());
            } else {
                selected.addAll(indexes.customHealth().damageCapTargets());
            }
            targets = selected.stream().map(name -> Target.targetClass(name.replace('/', '.')))
                    .collect(Collectors.toUnmodifiableSet());
        }

        void deferToMixin(Set<String> targetNames) {
            mixinTargets = Set.copyOf(targetNames);
        }

        @Override
        public TargetType<ClassNode> getTargetType() {
            return TargetType.CLASS;
        }

        @Override
        public Set<Target<ClassNode>> targets() {
            return targets;
        }

        @Override
        public TransformerVoteResult castVote(ITransformerVotingContext context) {
            if (!ITransformerActivity.CLASSLOADING_REASON.equals(context.getReason())) return TransformerVoteResult.NO;
            return mixinTargets.contains(context.getClassName().replace('/', '.'))
                    ? TransformerVoteResult.NO : TransformerVoteResult.YES;
        }

        @Override
        public ClassNode transform(ClassNode node, ITransformerVotingContext context) {
            apply(node);
            return node;
        }

        void apply(ClassNode node) {
            var name = node.name;
            switch (name) {
                case "net/minecraft/world/entity/LivingEntity" -> {
                    HealthReadInliner.apply(node);
                    VectorHealthReadTransformer.apply(node);
                    MisakaProtectionTransformer.applyLiving(node);
                }
                case VectorHealthReadTransformer.LEDGER -> VectorHealthReadTransformer.apply(node);
                case "net/minecraft/world/entity/Entity" -> MisakaProtectionTransformer.applyEntity(node);
                case "net/minecraft/world/entity/Mob" -> MisakaProtectionTransformer.applyMob(node);
            }
            if (hackAllDamageVitalSuppression && indexes.customHealth().healthReadTargets().contains(name)) {
                VectorHealthReadTransformer.applyOverride(node);
            }
            if (indexes.customHealth().damageCapTargets().contains(name)) {
                ExternalDamageCapBypassTransformer.apply(node);
            }
            if (vitalityTargets.contains(name)) {
                var index = indexes.vitality();
                VectorHealthFieldTransformer.apply(node, index::protects, index::direction);
            }
            if (ExternalVitalQueryTransformer.target(name) || indexes.flows().target(name) || vitalityTargets.contains(name)) {
                ExternalVitalQueryTransformer.apply(node, indexes.flows());
                ExternalVitalRestrictionTransformer.apply(node, indexes.flows());
            }
            if (DeathCallbackDispatcherTransformer.NOTIFICATIONS.equals(name) || indexes.deathCallbacks().contains(name)) {
                DeathCallbackDispatcherTransformer.apply(node);
            }
            if (inputTargets.contains(name)) {
                TemporalInputTransformer.apply(node, field -> inputFields.isInputField(node, field));
                SovereigntyTransformer.apply(node, settings, inputFields);
            }
            if (BOUNDARIES.contains(name)) TemporalBoundaryTransformer.apply(node);
            if (ExternalAttachmentFieldTransformer.GUARD.equals(name) || attachmentTargets.contains(name)) {
                ExternalAttachmentFieldTransformer.apply(node, indexes.attachments());
            }
        }
    }
}
