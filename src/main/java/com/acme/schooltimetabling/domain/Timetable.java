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

        synchronizePossibleStartTimes();
    }

    public List<TimeGrain> getTimeGrains() {
        return timeGrains;
    }

    public void setTimeGrains(List<TimeGrain> timeGrains) {
        this.timeGrains = timeGrains;
        synchronizePossibleStartTimes();
    }

    public List<AvailabilityWindow> getAvailabilityWindows() {
        return availabilityWindows;
    }

    public void setAvailabilityWindows(List<AvailabilityWindow> availabilityWindows) {
        this.availabilityWindows = availabilityWindows;
        synchronizePossibleStartTimes();
    }

    public List<StudyUnit> getStudyUnits() {
        return studyUnits;
    }

    public void setStudyUnits(List<StudyUnit> studyUnits) {
        this.studyUnits = studyUnits;
        synchronizePossibleStartTimes();
    }

    /**
     * Propaga horários e janelas de disponibilidade para cada entidade.
     */
    private void synchronizePossibleStartTimes() {

        if (studyUnits == null) {
            return;
        }

        List<TimeGrain> availableGrains = timeGrains != null
                ? timeGrains
                : List.of();

        List<AvailabilityWindow> availableWindows = availabilityWindows != null
                ? availabilityWindows
                : List.of();

        for (StudyUnit studyUnit : studyUnits) {
            studyUnit.setPossibleStartTimes(availableGrains);
            studyUnit.setPossibleAvailabilityWindows(availableWindows);

            System.out.println(
                    "StudyUnit: " + studyUnit.getId()
                            + " | Horários: " + studyUnit.getPossibleStartTimes().size()
                            + " | Janelas: " + studyUnit.getPossibleAvailabilityWindows().size()
                            + " | Placements: " + studyUnit.getPlacementRange().size());
        }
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
