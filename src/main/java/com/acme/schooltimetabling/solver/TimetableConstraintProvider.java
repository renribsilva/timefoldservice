package com.acme.schooltimetabling.solver;

import java.time.Duration;
import java.time.OffsetDateTime;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.core.api.score.stream.Constraint;
import ai.timefold.solver.core.api.score.stream.ConstraintFactory;
import ai.timefold.solver.core.api.score.stream.ConstraintProvider;
import ai.timefold.solver.core.api.score.stream.Joiners;

import com.acme.schooltimetabling.domain.AvailabilityWindow;
import com.acme.schooltimetabling.domain.StudyUnit;

public class TimetableConstraintProvider implements ConstraintProvider {

    private static final int UTILITY_SCALE = 1_000;

    private static final int DURATION_INCREMENT_IN_MINUTES = 15;

    private static final int BLOCKING_PRIORITY_SCALE = 2;

    private static final int UNSCHEDULED_DURATION_PENALTY = 100;

    @Override
    public Constraint[] defineConstraints(ConstraintFactory constraintFactory) {
        return new Constraint[] {
                noOverlappingStudyUnits(constraintFactory),
                respectStudentAvailability(constraintFactory),
                respectPrerequisites(constraintFactory),
                consistentAssignmentAndDuration(constraintFactory),

                scheduleHighestPriority(constraintFactory),
                prioritizeHigherPriorityUnits(constraintFactory),
                reduceDurationWhileUnitsAreUnscheduled(constraintFactory),

                rewardAdditionalDuration(constraintFactory),
                preferEarlierStartWithinAvailability(constraintFactory)
        };
    }

    /**
     * Impede que duas unidades programadas ocupem o mesmo intervalo.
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
     * de uma janela de disponibilidade.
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
     * Uma unidade só pode ser programada se cada pré-requisito
     * também estiver programado e terminar antes dela.
     */
    Constraint respectPrerequisites(ConstraintFactory constraintFactory) {
        return constraintFactory
                .forEach(StudyUnit.class)
                .join(
                        constraintFactory.forEachIncludingUnassigned(StudyUnit.class),
                        Joiners.filtering((unit, other) -> unit.getPrerequisiteIds() != null
                                && unit.getPrerequisiteIds().contains(other.getId())))
                .filter((unit, prerequisite) -> prerequisite.getPlacement() == null
                        || end(prerequisite).isAfter(start(unit)))
                .penalize(HardMediumSoftScore.ONE_HARD)
                .asConstraint("Respect study prerequisites");
    }

    /**
     * Garante que a duração respeite os limites e o incremento.
     */
    Constraint consistentAssignmentAndDuration(ConstraintFactory constraintFactory) {
        return constraintFactory
                .forEachIncludingUnassigned(StudyUnit.class)
                .filter(unit -> {
                    if (unit.getPlacement() == null) {
                        return false;
                    }

                    int allocated = unit.getAllocatedDurationInMinutes();

                    if (allocated < unit.getMinDurationInMinutes()) {
                        return true;
                    }

                    if (allocated > unit.getMaxDurationInMinutes()) {
                        return true;
                    }

                    return (allocated - unit.getMinDurationInMinutes())
                            % DURATION_INCREMENT_IN_MINUTES != 0;
                })
                .penalize(HardMediumSoftScore.ONE_HARD)
                .asConstraint("Consistent assignment and duration");
    }

    /**
     * Penaliza unidades que permanecem sem alocação,
     * considerando sua prioridade original.
     */
    Constraint scheduleHighestPriority(ConstraintFactory constraintFactory) {
        return constraintFactory
                .forEachIncludingUnassigned(StudyUnit.class)
                .filter(unit -> unit.getPlacement() == null)
                .penalize(
                        HardMediumSoftScore.ONE_MEDIUM,
                        StudyUnit::getPriority)
                .asConstraint("Schedule highest priority units");
    }

    /**
     * Evita que uma unidade de prioridade inferior ocupe espaço
     * enquanto uma unidade de prioridade superior está sem alocação.
     *
     * Essa regra ajuda o solver a abandonar soluções intermediárias
     * que bloqueiam unidades mais importantes.
     */
    Constraint prioritizeHigherPriorityUnits(ConstraintFactory constraintFactory) {
        return constraintFactory
                .forEachIncludingUnassigned(StudyUnit.class)
                .join(
                        constraintFactory.forEachIncludingUnassigned(StudyUnit.class),
                        Joiners.lessThan(StudyUnit::getId))
                .filter((first, second) -> {
                    boolean firstBlocksSecond =
                            first.getPlacement() != null
                                    && second.getPlacement() == null
                                    && first.getPriority() < second.getPriority();

                    boolean secondBlocksFirst =
                            second.getPlacement() != null
                                    && first.getPlacement() == null
                                    && second.getPriority() < first.getPriority();

                    return firstBlocksSecond || secondBlocksFirst;
                })
                .penalize(
                        HardMediumSoftScore.ONE_MEDIUM,
                        (first, second) -> Math.multiplyExact(
                                first.getPlacement() == null
                                        ? first.getPriority()
                                        : second.getPriority(),
                                BLOCKING_PRIORITY_SCALE))
                .asConstraint("Prioritize higher priority units");
    }

    /**
     * Enquanto houver unidades sem alocação, penaliza a duração
     * adicional das unidades já programadas.
     *
     * Isso incentiva o solver a liberar espaço para as unidades
     * pendentes. Quando todas estiverem alocadas, essa penalidade
     * desaparece e a duração adicional volta a ser recompensada.
     */
    Constraint reduceDurationWhileUnitsAreUnscheduled(
            ConstraintFactory constraintFactory) {

        return constraintFactory
                .forEach(StudyUnit.class)
                .join(
                        constraintFactory.forEachIncludingUnassigned(StudyUnit.class),
                        Joiners.filtering((scheduled, unscheduled) -> unscheduled.getPlacement() == null))
                .filter((scheduled,
                        unscheduled) -> scheduled.getAllocatedDurationInMinutes() > scheduled.getMinDurationInMinutes())
                .penalize(
                        HardMediumSoftScore.ONE_MEDIUM,
                        (scheduled, unscheduled) -> Math.multiplyExact(
                                scheduled.getAllocatedDurationInMinutes()
                                        - scheduled.getMinDurationInMinutes(),
                                UNSCHEDULED_DURATION_PENALTY))
                .asConstraint("Reduce duration while units are unscheduled");
    }

    /**
     * Recompensa cada minuto adicional, ponderado pela prioridade.
     */
    Constraint rewardAdditionalDuration(ConstraintFactory constraintFactory) {
        return constraintFactory
                .forEach(StudyUnit.class)
                .filter(unit -> unit.getPlacement() != null
                        && unit.getAllocatedDurationInMinutes() > unit.getMinDurationInMinutes())
                .reward(
                        HardMediumSoftScore.ONE_SOFT,
                        TimetableConstraintProvider::additionalDurationUtility)
                .asConstraint("Reward additional study duration");
    }

    /**
     * Prefere iniciar as unidades o mais cedo possível
     * dentro das janelas de disponibilidade.
     */
    Constraint preferEarlierStartWithinAvailability(
            ConstraintFactory constraintFactory) {

        return constraintFactory
                .forEach(StudyUnit.class)
                .filter(unit -> unit.getPlacement() != null)
                .join(
                        AvailabilityWindow.class,
                        Joiners.filtering((unit, window) -> window.contains(
                                start(unit),
                                end(unit))))
                .penalize(
                        HardMediumSoftScore.ONE_SOFT,
                        (unit, window) -> Math.toIntExact(
                                Duration.between(
                                        window.startDateTime(),
                                        start(unit))
                                        .toMinutes()))
                .asConstraint("Prefer earlier study unit start");
    }

    private boolean overlaps(StudyUnit unit1, StudyUnit unit2) {
        return start(unit1).isBefore(end(unit2))
                && start(unit2).isBefore(end(unit1));
    }

    private static int additionalDurationUtility(StudyUnit unit) {
        int additionalMinutes = unit.getAllocatedDurationInMinutes()
                - unit.getMinDurationInMinutes();

        long utility = (long) additionalMinutes
                * unit.getPriority()
                * UTILITY_SCALE;

        return (int) Math.min(utility, Integer.MAX_VALUE);
    }

    private static OffsetDateTime start(StudyUnit unit) {
        return unit.getStartTimeGrain().dateTime();
    }

    private static OffsetDateTime end(StudyUnit unit) {
        return start(unit).plusMinutes(
                unit.getAllocatedDurationInMinutes());
    }
}
