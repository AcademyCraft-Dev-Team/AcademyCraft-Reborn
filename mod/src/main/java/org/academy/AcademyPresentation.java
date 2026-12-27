package org.academy;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.academy.api.client.ability.AbilityPresentation;
import org.academy.api.client.ability.program.ProgramEditors;
import org.academy.api.client.animation.WingFlightAnimationTimeline;
import org.academy.api.common.ability.Skill;
import org.academy.internal.client.ability.ProficiencySkillSettingsClient;
import org.academy.internal.client.ability.SkillVfxStates;
import org.academy.internal.client.ability.program.AddonProgramEditors;
import org.academy.internal.client.animation.ArticulatedLimbDeformer;
import org.academy.internal.client.animation.WingFlightAnimationClient;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.academy.internal.client.time.TemporalPresentationClock;
import org.academy.internal.common.ability.accelerator.Accelerator;
import org.joml.Matrix4f;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;

public final class AcademyPresentation {
    public static final ProgramEditors PROGRAM_EDITORS =
            new AddonProgramEditors();

    private AcademyPresentation() {}

    public static final AbilityPresentation PRESENTATION = new AbilityPresentation() {
        @Override
        public void registerToggle(Skill skill, String id, String labelKey, String option) {
            ProficiencySkillSettingsClient.registerToggle(skill, id, labelKey, option);
        }

        @Override
        public WingFlightAnimationTimeline.Playback sample(Player avatar, float partialTick) {
            return WingFlightAnimationClient.sample(avatar, partialTick);
        }

        @Override
        public WingFlightAnimationTimeline.@Nullable Playback playback(int entityId) {
            return WingFlightAnimationClient.playback(entityId);
        }

        @Override
        public float samplePhase(Entity entity, float frame) {
            return TemporalEntityPresentation.samplePhase(entity, frame);
        }

        @Override
        public Vec3 samplePosition(Entity entity, float frame) {
            return TemporalEntityPresentation.samplePosition(entity, frame);
        }

        @Override
        public Vec3 samplePosition(Entity entity, float frame, float phase) {
            return TemporalEntityPresentation.samplePosition(entity, frame, phase);
        }

        @Override
        public double sampleAge(Entity entity, float frame) {
            return TemporalEntityPresentation.sampleAge(entity, frame);
        }

        @Override
        public double sampleEntityTicks(@Nullable Entity entity) {
            return TemporalPresentationClock.sampleEntityTicks(entity);
        }

        @Override
        public void registerSlash(Consumer<Slash> listener) {
            SkillVfxStates.registerSlash(state -> listener.accept(new Slash(state.position(), state.xRot(),
                    state.yRot(), state.scale(), state.direction(), state.lifetimeTicks())));
        }

        @Override
        public @Nullable Matrix4f wingTransform(int id) {
            return Accelerator.Client.WingAvatarRegistry.entries().get(id);
        }

        @Override
        public float[] limbRings() {
            return ArticulatedLimbDeformer.RING_T.clone();
        }
    };
}
