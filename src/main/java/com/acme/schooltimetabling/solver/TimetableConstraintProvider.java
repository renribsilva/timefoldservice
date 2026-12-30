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
                respectPrerequisites(constraintFactory)
        };
    }

    /**
     * Impede que duas unidades de estudo ocupem o mesmo intervalo.
     */
    Constraint noOverlappingStudyUnits(ConstraintFactory constraintFactory) {
        return constraintFactory
                .forEachUniquePair(StudyUnit.class)
                .filter((unit1, unit2) -> unit1.getStartTimeGrain() != null
                        && unit2.getStartTimeGrain() != null
                        && overlaps(unit1, unit2))
                .penalize(HardMediumSoftScore.ONE_HARD)
                .asConstraint("No overlapping study units");
    }

    /**
     * Garante que cada unidade esteja inteiramente dentro
     * de pelo menos uma janela de disponibilidade.
     */
    Constraint respectStudentAvailability(ConstraintFactory constraintFactory) {
        return constraintFactory
                .forEach(StudyUnit.class)
                .filter(unit -> unit.getStartTimeGrain() != null)
                .ifNotExists(
                        AvailabilityWindow.class,
                        Joiners.filtering((unit, window) -> window.contains(
                                unit.getStartTimeGrain().dateTime(),
                                unit.getStartTimeGrain().dateTime()
                                        .plusMinutes(unit.getDurationInMinutes()))))
                .penalize(HardMediumSoftScore.ONE_HARD)
                .asConstraint("Respect student availability");
    }

    /**
     * Garante que os pré-requisitos terminem antes
     * do início da unidade que depende deles.
     */
    Constraint respectPrerequisites(ConstraintFactory constraintFactory) {
        return constraintFactory
                .forEachUniquePair(StudyUnit.class)
                .filter((unit1, unit2) -> unit1.getStartTimeGrain() != null
                        && unit2.getStartTimeGrain() != null
                        && prerequisiteOrderViolated(unit1, unit2))
                .penalize(HardMediumSoftScore.ONE_HARD)
                .asConstraint("Respect study prerequisites");
    }

    private boolean prerequisiteOrderViolated(
            StudyUnit unit1,
            StudyUnit unit2) {

        OffsetDateTime start1 = unit1.getStartTimeGrain().dateTime();
        OffsetDateTime end1 = start1.plusMinutes(unit1.getDurationInMinutes());

        OffsetDateTime start2 = unit2.getStartTimeGrain().dateTime();
        OffsetDateTime end2 = start2.plusMinutes(unit2.getDurationInMinutes());

        boolean unit1IsPrerequisite = unit2.getPrerequisiteIds() != null
                && unit2.getPrerequisiteIds().contains(unit1.getId());

        boolean unit2IsPrerequisite = unit1.getPrerequisiteIds() != null
                && unit1.getPrerequisiteIds().contains(unit2.getId());

        return (unit1IsPrerequisite && end1.isAfter(start2))
                || (unit2IsPrerequisite && end2.isAfter(start1));
    }

    /**
     * Verifica se duas unidades possuem intervalos sobrepostos,
     * considerando suas durações reais.
     */
    private boolean overlaps(StudyUnit unit1, StudyUnit unit2) {
        OffsetDateTime start1 = unit1.getStartTimeGrain().dateTime();
        OffsetDateTime end1 = start1.plusMinutes(unit1.getDurationInMinutes());

        OffsetDateTime start2 = unit2.getStartTimeGrain().dateTime();
        OffsetDateTime end2 = start2.plusMinutes(unit2.getDurationInMinutes());

        return start1.isBefore(end2) && start2.isBefore(end1);
    }
}
