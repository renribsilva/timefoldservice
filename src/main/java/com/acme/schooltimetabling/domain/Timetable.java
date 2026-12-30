package com.acme.schooltimetabling.domain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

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
        this.studyUnits = orderStudyUnits(studyUnits);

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
        this.studyUnits = orderStudyUnits(studyUnits);
        synchronizePossibleStartTimes();
    }

    /**
     * Ordena as entidades por prioridade decrescente.
     *
     * O objetivo é fazer com que unidades mais prioritárias
     * sejam consideradas primeiro pela heurística construtiva.
     *
     * A ordenação é estável: unidades com a mesma prioridade
     * preservam sua ordem original.
     */
    private List<StudyUnit> orderStudyUnits(List<StudyUnit> units) {

        if (units == null) {
            return null;
        }

        List<StudyUnit> orderedUnits = new ArrayList<>(units);

        orderedUnits.sort(
                Comparator.comparingInt(StudyUnit::getPriority)
                        .reversed());

        return orderedUnits;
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
        }

        markSchedulableUnits(availableWindows);
    }

    /**
     * Marca as unidades que podem caber: a duração mínima precisa caber
     * em alguma janela, e o mesmo vale para todos os pré-requisitos.
     */
    private void markSchedulableUnits(List<AvailabilityWindow> windows) {

        Set<String> blocked = new HashSet<>();

        for (StudyUnit unit : studyUnits) {
            boolean fits = windows.stream()
                    .anyMatch(window -> window.contains(
                            window.startDateTime(),
                            window.startDateTime()
                                    .plusMinutes(unit.getMinDurationInMinutes())));

            if (!fits) {
                blocked.add(unit.getId());
            }
        }

        boolean changed = true;

        while (changed) {
            changed = false;

            for (StudyUnit unit : studyUnits) {
                if (unit.getPrerequisiteIds().stream().anyMatch(blocked::contains)
                        && blocked.add(unit.getId())) {
                    changed = true;
                }
            }
        }

        studyUnits.forEach(unit -> unit.setSchedulable(!blocked.contains(unit.getId())));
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
