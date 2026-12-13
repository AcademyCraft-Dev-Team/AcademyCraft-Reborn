package org.academy.api.common.ability;

import net.minecraft.resources.Identifier;
import org.academy.AcademyCraft;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LearningHelperTest {
    @Test
    void categoryScopedSkillIsAvailableOnlyToItsOwnCategory() {
        var owner = new TestCategory("owner");
        var other = new TestCategory("other");
        var skill = new TestSkill(owner);

        assertTrue(LearningHelper.isSkillAvailableForCategory(owner, skill));
        assertFalse(LearningHelper.isSkillAvailableForCategory(other, skill));
    }

    @Test
    void commonSkillIsAvailableOnlyToCategoriesThatSupportCommonSkills() {
        var anchor = new TestCategory("anchor");
        var developed = new TestCategory("developed");
        var level0 = new NoCommonSkillCategory();
        var skill = new CommonTestSkill(anchor);

        assertTrue(LearningHelper.isSkillAvailableForCategory(anchor, skill));
        assertTrue(LearningHelper.isSkillAvailableForCategory(developed, skill));
        assertFalse(LearningHelper.isSkillAvailableForCategory(level0, skill));
    }

    @Test
    void progressionRewardsRemainVisibleButAreNeverDevelopable() {
        var category = new NoCommonSkillCategory();
        var reward = new TestReward(category);
        assertTrue(LearningHelper.isSkillVisible(reward));
        assertFalse(LearningHelper.isDevelopable(reward));
        assertTrue(LearningHelper.isSkillAvailableForCategory(category, reward));
        assertFalse(LearningHelper.isSkillAvailableForCategory(category, new CommonTestSkill(category)));
        assertTrue(LearningHelper.isDevelopable(new TestSkill(category)));
        assertFalse(LearningHelper.isDevelopable(new HiddenTestSkill(category)));
    }

    @Test
    void hiddenSkillIsUnavailableEvenInItsOwnCategory() {
        var category = new TestCategory("hidden");
        var skill = new HiddenTestSkill(category);

        assertTrue(skill.isHidden());
        assertFalse(LearningHelper.isSkillVisible(skill));
        assertFalse(LearningHelper.isSkillAvailableForCategory(category, skill));
    }

    @Test
    void abilityExperienceRequirementKeepsTheOneThousandBaseAndLevelFourFactor() {
        var category = new TestCategory("requirements");
        new LeveledTestSkill(category, AbilityLevel.LEVEL4);

        assertEquals(1333.0f, LearningHelper.getAbilityExpRequirement(category, 4));
        assertEquals(666.0f, LearningHelper.getAbilityExpRequirement(category, 3));
    }

    private static final class TestSkill extends Skill {
        private TestSkill(AbilityCategory category) {
            super(Builder.of(category));
        }
    }

    private static final class CommonTestSkill extends Skill {
        private CommonTestSkill(AbilityCategory category) {
            super(Builder.of(category).common());
        }
    }

    private static final class TestReward extends Skill implements ProgressionReward {
        private TestReward(AbilityCategory category) {
            super(Builder.of(category).common());
        }

        @Override
        public boolean supportsCategory(AbilityCategory category) {
            return true;
        }
    }

    private static final class LeveledTestSkill extends Skill {
        private LeveledTestSkill(AbilityCategory category, AbilityLevel level) {
            super(Builder.of(category).level(level));
        }
    }

    private static final class HiddenTestSkill extends Skill {
        private HiddenTestSkill(AbilityCategory category) {
            super(Builder.of(category).hidden());
        }
    }

    private static final class TestCategory extends AbilityCategory {
        private final Identifier icon;

        private TestCategory(String name) {
            super(1.0f);
            icon = AcademyCraft.academy("test/" + name);
        }

        @Override
        public Identifier getDeveloperIcon() {
            return icon;
        }

        @Override
        public String getDisplayName() {
            return "Test";
        }
    }

    private static final class NoCommonSkillCategory extends AbilityCategory {
        private NoCommonSkillCategory() {
            super(1.0f);
        }

        @Override
        public boolean supportsCommonSkills() {
            return false;
        }

        @Override
        public Identifier getDeveloperIcon() {
            return AcademyCraft.academy("test/no_common");
        }

        @Override
        public String getDisplayName() {
            return "No common skills";
        }
    }
}
