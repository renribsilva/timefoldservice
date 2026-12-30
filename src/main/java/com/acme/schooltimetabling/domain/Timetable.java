package com.acme.schooltimetabling.domain;

import java.util.List;
import java.util.Optional;

import ai.timefold.solver.core.api.domain.solution.ConstraintWeightOverrides;
import ai.timefold.solver.core.api.domain.solution.PlanningEntityCollectionProperty;
import ai.timefold.solver.core.api.domain.solution.PlanningScore;
import ai.timefold.solver.core.api.domain.solution.PlanningSolution;
import ai.timefold.solver.core.api.domain.solution.ProblemFactCollectionProperty;
import ai.timefold.solver.core.api.domain.valuerange.ValueRangeProvider;
import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.service.definition.api.SolverModel;

/**
 * Representa a solução do problema de planejamento de estudos do WikiStudy.
 *
 * Esta classe é exclusivamente o modelo interno do Timefold.
 * A comunicação REST é feita pelo ScheduleRequest.
 */
@PlanningSolution
public class Timetable implements SolverModel<HardMediumSoftScore> {

    @ValueRangeProvider
    @ProblemFactCollectionProperty
    private List<TimeGrain> timeGrains;

    @ProblemFactCollectionProperty
    private List<AvailabilityWindow> availabilityWindows;

    @PlanningEntityCollectionProperty
    private List<StudyUnit> studyUnits;

    @PlanningScore
    private HardMediumSoftScore score;

    private ConstraintWeightOverrides<HardMediumSoftScore> constraintWeightOverrides;

    public Timetable() {
    }

    public Timetable(
            List<TimeGrain> timeGrains,
            List<AvailabilityWindow> availabilityWindows,
            List<StudyUnit> studyUnits) {

        this.timeGrains = timeGrains;
        this.availabilityWindows = availabilityWindows;
        this.studyUnits = studyUnits;
    }

    public List<TimeGrain> getTimeGrains() {
        return timeGrains;
    }

    public void setTimeGrains(List<TimeGrain> timeGrains) {
        this.timeGrains = timeGrains;
    }

    public List<AvailabilityWindow> getAvailabilityWindows() {
        return availabilityWindows;
    }

    public void setAvailabilityWindows(List<AvailabilityWindow> availabilityWindows) {
        this.availabilityWindows = availabilityWindows;
    }

    public List<StudyUnit> getStudyUnits() {
        return studyUnits;
    }

    public void setStudyUnits(List<StudyUnit> studyUnits) {
        this.studyUnits = studyUnits;
    }

    @Override
    public HardMediumSoftScore getScore() {
        return score;
    }

    public void setScore(HardMediumSoftScore score) {
        this.score = score;
    }

    @Override
    public ConstraintWeightOverrides<HardMediumSoftScore> getConstraintWeightOverrides() {
        return Optional.ofNullable(constraintWeightOverrides)
                .orElse(ConstraintWeightOverrides.none());
    }

    public void setConstraintWeightOverrides(
            ConstraintWeightOverrides<HardMediumSoftScore> constraintWeightOverrides) {

        this.constraintWeightOverrides = constraintWeightOverrides;
    }
}
