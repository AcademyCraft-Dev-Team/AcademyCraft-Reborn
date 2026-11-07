package org.academy.internal.common.ability.development;

import org.academy.internal.common.ability.AbilityCategories;


import org.academy.AcademyCraft;
import org.academy.api.common.ability.*;
import org.academy.api.common.registries.Registries;
import org.slf4j.Logger;

import java.util.*;
import java.util.function.Function;

/**
 * Verifies the ability registry after deferred skill dependencies have been resolved.
 */
public final class AbilityRegistrationValidator {
    private static final Logger LOGGER = AcademyCraft.getLogger();
    private AbilityRegistrationValidator() {
    }

    public static void validate() {
        Set<AbilityCategory> registeredCategories = identitySet();
        Registries.ABILITY_CATEGORIES.forEach(registeredCategories::add);

        Set<Skill> registeredSkills = identitySet();
        Registries.SKILLS.forEach(registeredSkills::add);

        for (var category : registeredCategories) {
            var categoryKey = Registries.ABILITY_CATEGORIES.getKey(category);
            if (categoryKey == null) {
                throw new IllegalStateException("Unregistered ability category instance: " + category);
            }
            if (AcademyCraft.MOD_ID.equals(categoryKey.getNamespace())
                    && category != AbilityCategories.LEVEL0.get()
                    && category.getDevelopmentProfile().isEmpty()) {
                throw new IllegalStateException("Core ability category " + categoryKey
                        + " has no P.R.O.P.S development profile");
            }

            for (var skill : category.getSkills()) {
                if (skill.getScope() != SkillScope.CATEGORY) {
                    throw new IllegalStateException("Ability category " + categoryKey
                            + " contains non-category skill " + skill.getKeyString());
                }
                if (!registeredSkills.contains(skill)) {
                    throw new IllegalStateException("Ability category " + categoryKey
                            + " contains an unregistered skill instance: " + skill);
                }
                if (skill.getCategory() != category) {
                    throw new IllegalStateException("Skill " + skill.getKeyString()
                            + " is attached to the wrong ability category");
                }
            }
        }

        for (var skill : registeredSkills) {
            var skillKey = Registries.SKILLS.getKey(skill);
            if (skillKey == null) {
                throw new IllegalStateException("Unregistered skill instance: " + skill);
            }
            if (!registeredCategories.contains(skill.getCategory())) {
                throw new IllegalStateException("Skill " + skillKey + " references an unregistered category");
            }
            var attachedToOwner = skill.getCategory().getSkills().contains(skill);
            if (skill.getScope() == SkillScope.CATEGORY && !attachedToOwner) {
                throw new IllegalStateException("Category skill " + skillKey + " is missing from its category");
            }
            if (skill.getScope() == SkillScope.COMMON && attachedToOwner) {
                throw new IllegalStateException("Common skill " + skillKey + " must not be attached to one category");
            }
            if (skill.getScope() == SkillScope.CATEGORY) {
                var isCoreSkill = AcademyCraft.MOD_ID.equals(skillKey.getNamespace());
                var declared = isCoreSkill
                        ? SkillProficiencyProfiles.isDeclared(skill.getKeyString())
                        : skill.hasExplicitProficiencyProfile();
                if (!declared) {
                    throw new IllegalStateException("Category skill " + skillKey
                            + " has no explicit proficiency declaration");
                }
            }
            for (var dependency : skill.getDependencies()) {
                if (!registeredSkills.contains(dependency)) {
                    throw new IllegalStateException("Skill " + skillKey
                            + " references an unregistered dependency: " + dependency);
                }
                if (skill.getScope() == SkillScope.COMMON && dependency.getScope() != SkillScope.COMMON) {
                    throw new IllegalStateException("Common skill cannot depend on a category skill: "
                            + skillKey + " -> " + dependency.getKeyString());
                }
                if (!acceptsCategoryDependency(skill, dependency)) {
                    throw new IllegalStateException("Skill dependency is unavailable to its category: "
                            + skillKey + " -> " + dependency.getKeyString());
                }
            }
        }

        var coreCategorySkillCount = registeredSkills.stream()
                .filter(skill -> skill.getScope() == SkillScope.CATEGORY)
                .filter(skill -> {
                    var key = Registries.SKILLS.getKey(skill);
                    return key != null && AcademyCraft.MOD_ID.equals(key.getNamespace());
                })
                .count();
        if (coreCategorySkillCount != SkillProficiencyProfiles.declaredSkillPaths().size()) {
            throw new IllegalStateException("Proficiency declaration count "
                    + SkillProficiencyProfiles.declaredSkillPaths().size()
                    + " does not match registered core category skill count " + coreCategorySkillCount);
        }

        validateAcyclic(
                registeredSkills,
                Skill::getDependencies,
                Skill::getKeyString
        );

        LOGGER.info("Validated {} ability categories and {} skills.",
                registeredCategories.size(), registeredSkills.size());
    }

    /**
     * Category skills may only depend on skills their own category can learn. Unfinished (hidden)
     * skills sit outside the learning path, so they may reference one another freely. A visible
     * skill requires available dependencies unless it explicitly retains unfinished prerequisites
     * for command/API grants. That exception still requires a compatible category.
     */
    static boolean acceptsCategoryDependency(Skill skill, Skill dependency) {
        if (skill.getScope() != SkillScope.CATEGORY) return true;
        if (skill.isHidden()) return true;
        if (skill.allowsHiddenDependencies() && dependency.isHidden()) {
            return dependency.getScope() == SkillScope.CATEGORY
                    && dependency.getCategory() == skill.getCategory();
        }
        return LearningHelper.isSkillAvailableForCategory(skill.getCategory(), dependency);
    }

    static <T> void validateAcyclic(
            Collection<T> nodes,
            Function<T, ? extends Collection<T>> dependencyProvider,
            Function<T, String> nameProvider
    ) {
        Set<T> visited = identitySet();
        Set<T> visiting = identitySet();
        var path = new ArrayDeque<T>();

        for (var node : nodes) {
            visit(node, dependencyProvider, nameProvider, visited, visiting, path);
        }
    }

    private static <T> void visit(
            T node,
            Function<T, ? extends Collection<T>> dependencyProvider,
            Function<T, String> nameProvider,
            Set<T> visited,
            Set<T> visiting,
            ArrayDeque<T> path
    ) {
        if (visited.contains(node)) return;
        if (!visiting.add(node)) {
            var cycle = new StringBuilder();
            for (var entry : path) {
                if (!cycle.isEmpty()) cycle.append(" -> ");
                cycle.append(nameProvider.apply(entry));
            }
            if (!cycle.isEmpty()) cycle.append(" -> ");
            cycle.append(nameProvider.apply(node));
            throw new IllegalStateException("Ability skill dependency cycle: " + cycle);
        }

        path.addLast(node);
        for (var dependency : dependencyProvider.apply(node)) {
            visit(dependency, dependencyProvider, nameProvider, visited, visiting, path);
        }
        path.removeLast();
        visiting.remove(node);
        visited.add(node);
    }

    private static <T> Set<T> identitySet() {
        return Collections.newSetFromMap(new IdentityHashMap<>());
    }
}
