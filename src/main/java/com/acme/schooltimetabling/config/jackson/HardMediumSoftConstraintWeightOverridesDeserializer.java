package com.acme.schooltimetabling.config.jackson;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.quarkus.jackson.domain.solution.AbstractConstraintWeightOverridesDeserializer;

public class HardMediumSoftConstraintWeightOverridesDeserializer
        extends AbstractConstraintWeightOverridesDeserializer<HardMediumSoftScore> {

    @Override
    protected HardMediumSoftScore parseScore(String scoreString) {
        return HardMediumSoftScore.parseScore(scoreString);
    }
}
