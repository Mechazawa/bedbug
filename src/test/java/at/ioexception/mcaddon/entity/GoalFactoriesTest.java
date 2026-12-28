package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.registry.AddonEntities;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GoalFactoriesTest {
    @Test
    void everyBehaviourAGoalTableBuildsIsListedAsImplemented() {
        Set<String> unlisted = Stream.concat(GoalFactories.GOALS.keySet().stream(),
                GoalFactories.TARGETS.keySet().stream())
            .filter(behaviour -> !AddonEntities.implemented(behaviour))
            .collect(Collectors.toCollection(TreeSet::new));
        assertEquals(Set.of(), unlisted);
    }

    @Test
    void noBehaviourIsBothAGoalAndATarget() {
        Set<String> both = new TreeSet<>(GoalFactories.GOALS.keySet());
        both.retainAll(GoalFactories.TARGETS.keySet());
        assertEquals(Set.of(), both);
    }
}
