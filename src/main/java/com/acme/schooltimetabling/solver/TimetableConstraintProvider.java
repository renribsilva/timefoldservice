package com.acme.schooltimetabling.solver;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Objects;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.core.api.score.stream.Constraint;
import ai.timefold.solver.core.api.score.stream.ConstraintFactory;
import ai.timefold.solver.core.api.score.stream.ConstraintProvider;
import ai.timefold.solver.core.api.score.stream.Joiners;

import com.acme.schooltimetabling.domain.AvailabilityWindow;
import com.acme.schooltimetabling.domain.CurriculumPosition;
import com.acme.schooltimetabling.domain.StudyUnit;

public class TimetableConstraintProvider implements ConstraintProvider {

    private static final int UTILITY_SCALE = 1_000;

    private static final int DURATION_INCREMENT_IN_MINUTES = 15;

    private static final int UNSCHEDULED_DURATION_PENALTY = 100;

    @Override
    public Constraint[] defineConstraints(ConstraintFactory constraintFactory) {
        return new Constraint[] {
                noOverlappingStudyUnits(constraintFactory),
                respectStudentAvailability(constraintFactory),
                respectPrerequisites(constraintFactory),
                consistentAssignmentAndDuration(constraintFactory),

                maximizeScheduledPriority(constraintFactory),
                reduceDurationWhileUnitsAreUnscheduled(constraintFactory),
                preferCurricularSequence(constraintFactory),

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
     * Maximiza a soma das prioridades das unidades alocadas.
     *
     * Assim, duas unidades de prioridade 80 (total 160)
     * são preferidas a uma unidade de prioridade 50.
     */
    Constraint maximizeScheduledPriority(ConstraintFactory constraintFactory) {
        return constraintFactory
                .forEach(StudyUnit.class)
                .filter(unit -> unit.getPlacement() != null)
                .reward(
                        HardMediumSoftScore.ONE_MEDIUM,
                        StudyUnit::getPriority)
                .asConstraint("Maximize scheduled priority");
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
     * Prefere que as unidades sejam estudadas na ordem curricular.
     *
     * A preferência é aplicada somente entre elementos irmãos:
     *
     * - Temas do mesmo módulo.
     * - Unidades temáticas do mesmo tema.
     * - Tópicos da mesma unidade temática.
     *
     * A ordem não é obrigatória. Uma inversão gera uma penalidade
     * Medium, permitindo que o solver escolha outra sequência
     * quando necessário para melhorar o planejamento.
     *
     * Áreas e módulos podem avançar em paralelo.
     */
    Constraint preferCurricularSequence(ConstraintFactory constraintFactory) {
        return constraintFactory
                .forEachUniquePair(StudyUnit.class)
                .filter(this::violatesCurricularSequence)
                .penalize(HardMediumSoftScore.ONE_MEDIUM)
                .asConstraint("Prefer curricular sequence");
    }

    /**
     * Identifica inversões na sequência curricular entre duas unidades.
     */
    private boolean violatesCurricularSequence(
            StudyUnit first,
            StudyUnit second) {

        CurriculumPosition firstPosition = first.getCurriculumPosition();
        CurriculumPosition secondPosition = second.getCurriculumPosition();

        /*
         * Temas diferentes dentro do mesmo módulo.
         */
        boolean sameModule = Objects.equals(
                firstPosition.areaId(),
                secondPosition.areaId())
                && Objects.equals(
                        firstPosition.moduleId(),
                        secondPosition.moduleId());

        if (sameModule
                && !Objects.equals(
                        firstPosition.themeId(),
                        secondPosition.themeId())) {

            return startsOutOfOrder(
                    first,
                    firstPosition.themeOrder(),
                    second,
                    secondPosition.themeOrder());
        }

        /*
         * Unidades temáticas diferentes dentro do mesmo tema.
         */
        boolean sameTheme = sameModule
                && Objects.equals(
                        firstPosition.themeId(),
                        secondPosition.themeId());

        if (sameTheme
                && !Objects.equals(
                        firstPosition.thematicUnitId(),
                        secondPosition.thematicUnitId())) {

            return startsOutOfOrder(
                    first,
                    firstPosition.thematicUnitOrder(),
                    second,
                    secondPosition.thematicUnitOrder());
        }

        /*
         * Tópicos diferentes dentro da mesma unidade temática.
         */
        boolean sameThematicUnit = sameTheme
                && Objects.equals(
                        firstPosition.thematicUnitId(),
                        secondPosition.thematicUnitId());

        if (sameThematicUnit
                && !Objects.equals(
                        firstPosition.topicId(),
                        secondPosition.topicId())) {

            return startsOutOfOrder(
                    first,
                    firstPosition.topicOrder(),
                    second,
                    secondPosition.topicOrder());
        }

        return false;
    }

    /**
     * Verifica se o elemento de ordem anterior começa depois
     * do elemento de ordem posterior.
     */
    private boolean startsOutOfOrder(
            StudyUnit first,
            int firstOrder,
            StudyUnit second,
            int secondOrder) {

        if (firstOrder == secondOrder) {
            return false;
        }

        StudyUnit earlier = firstOrder < secondOrder
                ? first
                : second;

        StudyUnit later = firstOrder < secondOrder
                ? second
                : first;

        return start(earlier).isAfter(start(later));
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
