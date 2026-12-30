package com.acme.schooltimetabling.solver;

import java.time.OffsetDateTime;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.core.api.score.stream.Constraint;
import ai.timefold.solver.core.api.score.stream.ConstraintFactory;
import ai.timefold.solver.core.api.score.stream.ConstraintProvider;
import ai.timefold.solver.core.api.score.stream.Joiners;

import com.acme.schooltimetabling.domain.AvailabilityWindow;
import com.acme.schooltimetabling.domain.StudyUnit;

public class TimetableConstraintProvider implements ConstraintProvider {

    @Override
    public Constraint[] defineConstraints(ConstraintFactory constraintFactory) {
        return new Constraint[] {
                noOverlappingStudyUnits(constraintFactory),
                respectStudentAvailability(constraintFactory),
                respectPrerequisites(constraintFactory),
                scheduleHighestPriority(constraintFactory)
        };
    }

    /**
     * Impede que duas unidades de estudo ocupem o mesmo intervalo.
     */
    Constraint noOverlappingStudyUnits(ConstraintFactory constraintFactory) {
        return constraintFactory
                .forEachUniquePair(StudyUnit.class)
                .filter(this::overlaps)
                .penalize(HardMediumSoftScore.ONE_HARD)
                .asConstraint("No overlapping study units");
    }

    /**
     * Garante que cada unidade esteja inteiramente dentro
     * de pelo menos uma janela de disponibilidade.
     * Unidades fixadas são preservadas como foram enviadas.
     */
    Constraint respectStudentAvailability(ConstraintFactory constraintFactory) {
        return constraintFactory
                .forEach(StudyUnit.class)
                .filter(unit -> !unit.isPinned())
                .ifNotExists(
                        AvailabilityWindow.class,
                        Joiners.filtering((unit, window) -> window.contains(
                                start(unit),
                                end(unit))))
                .penalize(HardMediumSoftScore.ONE_HARD)
                .asConstraint("Respect student availability");
    }

    /**
     * Uma unidade só pode ser programada se cada pré-requisito também
     * for programado e terminar antes do início dela.
     */
    Constraint respectPrerequisites(ConstraintFactory constraintFactory) {
        return constraintFactory
                .forEach(StudyUnit.class)
                .join(
                        constraintFactory.forEachIncludingUnassigned(StudyUnit.class),
                        Joiners.filtering((unit, other) -> unit.getPrerequisiteIds()
                                .contains(other.getId())))
                .filter((unit, prerequisite) -> prerequisite.getStartTimeGrain() == null
                        || end(prerequisite).isAfter(start(unit)))
                .penalize(HardMediumSoftScore.ONE_HARD)
                .asConstraint("Respect study prerequisites");
    }

    /**
     * Quando nem tudo cabe, deixa de fora a menor soma de prioridades.
     */
    Constraint scheduleHighestPriority(ConstraintFactory constraintFactory) {
        return constraintFactory
                .forEachIncludingUnassigned(StudyUnit.class)
                .filter(unit -> unit.getStartTimeGrain() == null)
                .penalize(HardMediumSoftScore.ONE_MEDIUM, StudyUnit::getPriority)
                .asConstraint("Schedule highest priority units");
    }

    private boolean overlaps(StudyUnit unit1, StudyUnit unit2) {
        return start(unit1).isBefore(end(unit2))
                && start(unit2).isBefore(end(unit1));
    }

    private static OffsetDateTime start(StudyUnit unit) {
        return unit.getStartTimeGrain().dateTime();
    }

    private static OffsetDateTime end(StudyUnit unit) {
        return start(unit).plusMinutes(unit.getDurationInMinutes());
    }
}
