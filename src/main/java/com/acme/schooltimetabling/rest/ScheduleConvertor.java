package com.acme.schooltimetabling.rest;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import jakarta.enterprise.context.ApplicationScoped;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.service.definition.api.conversion.ModelConvertor;
import ai.timefold.solver.service.definition.api.dto.dataset.ModelConfig;
import ai.timefold.solver.service.quarkus.deployment.defaults.EmptyModelConfigOverrides;

import com.acme.schooltimetabling.allocation.ExtraTimeDistributor;
import com.acme.schooltimetabling.allocation.ReviewPlanner;
import com.acme.schooltimetabling.domain.AvailabilityWindow;
import com.acme.schooltimetabling.domain.StudyUnit;
import com.acme.schooltimetabling.domain.TimeGrain;
import com.acme.schooltimetabling.domain.Timetable;

@ApplicationScoped
public class ScheduleConvertor implements
        ModelConvertor<HardMediumSoftScore, ScheduleRequest, EmptyModelConfigOverrides, Timetable, ScheduleRequest> {

    private static final int DURATION_INCREMENT_IN_MINUTES = 15;

    @Override
    public Timetable toSolverModel(
            ScheduleRequest input,
            ModelConfig<EmptyModelConfigOverrides> config,
            Optional<ScheduleRequest> previousOutput) {

        validateInput(input);

        Map<Instant, TimeGrain> timeGrainsByInstant = new LinkedHashMap<>();

        ReviewPlanner.Plan plan = planReviews(input);

        List<AvailabilityWindow> availabilityWindows = plan.remainingWindows();

        int granularity = input.timeConfiguration().granularityInMinutes();

        /*
         * Gera a grade de horários exclusivamente a partir
         * das janelas que restam depois das revisões.
         */
        for (AvailabilityWindow window : availabilityWindows) {

            OffsetDateTime current = window.startDateTime();

            while (current.isBefore(window.endDateTime())) {

                timeGrainsByInstant.putIfAbsent(
                        current.toInstant(),
                        new TimeGrain(current));

                current = current.plusMinutes(granularity);
            }
        }

        List<StudyUnit> studyUnits = new ArrayList<>();

        for (ScheduleRequest.StudyUnitRequest unit : input.units()) {

            TimeGrain startTimeGrain = null;

            if (unit.startDateTime() != null) {

                if (unit.pinned()) {

                    /*
                     * Uma unidade fixada preserva exatamente
                     * o horário informado na entrada.
                     *
                     * Não depende de o horário pertencer
                     * à grade global.
                     */
                    startTimeGrain = new TimeGrain(
                            unit.startDateTime());

                } else {

                    /*
                     * Para unidades livres, utiliza somente
                     * horários existentes na grade global.
                     */
                    TimeGrain candidate = timeGrainsByInstant.get(
                            unit.startDateTime().toInstant());

                    /*
                     * O placement inicial só é aceito quando
                     * a duração mínima cabe na disponibilidade.
                     */
                    if (candidate != null
                            && fitsAnyAvailability(
                                    availabilityWindows,
                                    candidate.dateTime(),
                                    unit.minDurationInMinutes())) {

                        startTimeGrain = candidate;
                    }
                }
            }

            // O solver usa só o mínimo; o tempo extra é distribuído depois.
            int maxDurationInMinutes = unit.minDurationInMinutes();

            /*
             * Uma unidade fixada precisa comportar sua duração
             * original, mesmo quando ela supera o mínimo.
             */
            if (unit.pinned()
                    && unit.allocatedDurationInMinutes() != null) {

                maxDurationInMinutes = Math.max(
                        maxDurationInMinutes,
                        unit.allocatedDurationInMinutes());
            }

            /*
             * Unidades livres começam com a duração mínima.
             * Unidades fixadas preservam a duração informada.
             */
            Integer initialDuration = unit.pinned()
                    ? unit.allocatedDurationInMinutes()
                    : null;

            StudyUnit studyUnit = new StudyUnit(
                    unit.id(),
                    unit.minDurationInMinutes(),
                    maxDurationInMinutes,
                    unit.priority(),
                    unit.prerequisiteIds() == null
                            ? List.of()
                            : unit.prerequisiteIds(),
                    unit.pinned(),
                    startTimeGrain,
                    initialDuration,
                    unit.curriculumPosition());

            studyUnits.add(studyUnit);
        }

        Timetable timetable = new Timetable(
                new ArrayList<>(timeGrainsByInstant.values()),
                availabilityWindows,
                studyUnits);

        timetable.setReviews(plan.reviews());

        return timetable;
    }

    /** Reserva os blocos de revisão, se o estudante pediu revisões. */
    private ReviewPlanner.Plan planReviews(ScheduleRequest input) {

        List<AvailabilityWindow> windows = input.timeConfiguration().days()
                .stream()
                .map(day -> new AvailabilityWindow(day.startDateTime(), day.endDateTime()))
                .toList();

        if (input.review() == null) {
            return new ReviewPlanner.Plan(List.of(), windows);
        }

        List<ReviewPlanner.Interval> pinned = input.units()
                .stream()
                .filter(ScheduleRequest.StudyUnitRequest::pinned)
                .map(unit -> new ReviewPlanner.Interval(
                        unit.startDateTime(),
                        unit.startDateTime().plusMinutes(getPinnedDuration(unit))))
                .toList();

        List<OffsetDateTime> chosenStarts = input.timeConfiguration().days()
                .stream()
                .map(ScheduleRequest.AvailabilityDayRequest::reviewStartDateTime)
                .filter(Objects::nonNull)
                .toList();

        return ReviewPlanner.plan(
                windows,
                pinned,
                chosenStarts,
                input.review().everyDays(),
                input.review().minDurationInMinutes());
    }

    /**
     * Verifica se um intervalo cabe integralmente
     * em pelo menos uma janela de disponibilidade.
     */
    private boolean fitsAnyAvailability(
            List<AvailabilityWindow> windows,
            OffsetDateTime start,
            int durationInMinutes) {

        OffsetDateTime end = start.plusMinutes(durationInMinutes);

        return windows.stream()
                .anyMatch(window -> window.contains(start, end));
    }

    @Override
    public ScheduleRequest toModelOutput(Timetable solution) {

        List<ScheduleRequest.StudyUnitRequest> outputUnits = new ArrayList<>();

        Map<String, ExtraTimeDistributor.Session> sessions = ExtraTimeDistributor.distribute(
                solution.getAvailabilityWindows(),
                solution.getStudyUnits().stream()
                        .filter(unit -> unit.getPlacement() != null)
                        .map(unit -> new ExtraTimeDistributor.Session(
                                unit.getId(),
                                unit.getStartTimeGrain().dateTime(),
                                unit.getAllocatedDurationInMinutes(),
                                unit.getPriority(),
                                unit.isPinned()))
                        .toList());

        for (StudyUnit unit : solution.getStudyUnits()) {

            ExtraTimeDistributor.Session session = sessions.get(unit.getId());

            OffsetDateTime startDateTime = session == null
                    ? null
                    : session.start();

            outputUnits.add(
                    new ScheduleRequest.StudyUnitRequest(
                            unit.getId(),
                            unit.getMinDurationInMinutes(),
                            session == null ? 0 : session.durationInMinutes(),
                            unit.getPriority(),
                            unit.getPrerequisiteIds(),
                            startDateTime,
                            unit.isPinned(),
                            unit.getCurriculumPosition()));
        }

        return new ScheduleRequest(
                null,
                null,
                outputUnits,
                null,
                solution.getReviews());
    }

    @Override
    public ScheduleRequest applyOutputToInput(
            ScheduleRequest input,
            ScheduleRequest output) {

        Map<String, ScheduleRequest.StudyUnitRequest> outputById =
                new LinkedHashMap<>();

        for (ScheduleRequest.StudyUnitRequest unit : output.units()) {
            outputById.put(unit.id(), unit);
        }

        List<ScheduleRequest.StudyUnitRequest> updatedUnits = new ArrayList<>();

        for (ScheduleRequest.StudyUnitRequest original : input.units()) {

            ScheduleRequest.StudyUnitRequest optimized =
                    outputById.get(original.id());

            if (optimized == null) {
                updatedUnits.add(original);
                continue;
            }

            updatedUnits.add(
                    new ScheduleRequest.StudyUnitRequest(
                            original.id(),
                            original.minDurationInMinutes(),
                            optimized.allocatedDurationInMinutes(),
                            original.priority(),
                            original.prerequisiteIds(),
                            optimized.startDateTime(),
                            original.pinned(),
                            original.curriculumPosition()));
        }

        return new ScheduleRequest(
                input.contentVersion(),
                input.timeConfiguration(),
                updatedUnits,
                input.review(),
                output.reviews());
    }

    private void validateInput(ScheduleRequest input) {

        if (input == null) {
            throw new IllegalArgumentException(
                    "O planejamento não pode ser nulo.");
        }

        if (input.timeConfiguration() == null) {
            throw new IllegalArgumentException(
                    "timeConfiguration é obrigatório.");
        }

        if (input.timeConfiguration().granularityInMinutes() <= 0) {
            throw new IllegalArgumentException(
                    "granularityInMinutes deve ser maior que zero.");
        }

        if (input.timeConfiguration().days() == null
                || input.timeConfiguration().days().isEmpty()) {
            throw new IllegalArgumentException(
                    "É necessário informar pelo menos uma janela de disponibilidade.");
        }

        if (input.units() == null || input.units().isEmpty()) {
            throw new IllegalArgumentException(
                    "É necessário informar pelo menos uma unidade de estudo.");
        }

        /*
         * Valida as janelas de disponibilidade.
         */
        for (ScheduleRequest.AvailabilityDayRequest day : input.timeConfiguration().days()) {

            if (day == null
                    || day.startDateTime() == null
                    || day.endDateTime() == null) {

                throw new IllegalArgumentException(
                        "Os horários de início e término da disponibilidade são obrigatórios.");
            }

            if (!day.startDateTime().isBefore(day.endDateTime())) {
                throw new IllegalArgumentException(
                        "O início da disponibilidade deve ser anterior ao término.");
            }
        }

        if (input.review() != null) {

            if (input.review().everyDays() < 1) {
                throw new IllegalArgumentException(
                        "review.everyDays deve ser pelo menos 1.");
            }

            if (input.review().minDurationInMinutes() < 30) {
                throw new IllegalArgumentException(
                        "A revisão deve ter pelo menos 30 minutos.");
            }

            for (ScheduleRequest.AvailabilityDayRequest day : input.timeConfiguration().days()) {

                OffsetDateTime start = day.reviewStartDateTime();

                if (start != null
                        && (start.isBefore(day.startDateTime())
                                || start.plusMinutes(input.review().minDurationInMinutes())
                                        .isAfter(day.endDateTime()))) {

                    throw new IllegalArgumentException(
                            "reviewStartDateTime não cabe na janela em que foi informado: " + start);
                }
            }
        }

        Set<String> ids = new HashSet<>();

        /*
         * Valida as unidades.
         */
        for (ScheduleRequest.StudyUnitRequest unit : input.units()) {

            if (unit == null) {
                throw new IllegalArgumentException(
                        "A lista de unidades não pode conter elementos nulos.");
            }

            if (unit.id() == null || unit.id().isBlank()) {
                throw new IllegalArgumentException(
                        "Toda unidade precisa possuir um id.");
            }

            if (!ids.add(unit.id())) {
                throw new IllegalArgumentException(
                        "Id de unidade repetido: " + unit.id());
            }

            if (unit.priority() <= 0) {
                throw new IllegalArgumentException(
                        "A prioridade da unidade deve ser maior que zero: "
                                + unit.id());
            }

            if (unit.minDurationInMinutes() <= 0) {
                throw new IllegalArgumentException(
                        "A duração mínima deve ser maior que zero: "
                                + unit.id());
            }

            if (unit.pinned() && unit.startDateTime() == null) {
                throw new IllegalArgumentException(
                        "Uma unidade fixada precisa possuir startDateTime: "
                                + unit.id());
            }

            validateCurriculumPosition(unit);

            validatePinnedDuration(unit);

            validatePinnedAvailability(input, unit);
        }

        /*
         * Valida sobreposição entre unidades fixadas.
         *
         * Essa validação acontece antes da criação do modelo
         * e, consequentemente, antes da execução do Solver.
         */
        validatePinnedOverlaps(input);

        /*
         * Valida os pré-requisitos.
         */
        for (ScheduleRequest.StudyUnitRequest unit : input.units()) {

            if (unit.prerequisiteIds() != null
                    && !ids.containsAll(unit.prerequisiteIds())) {

                throw new IllegalArgumentException(
                        "Há pré-requisito que não está na lista de unidades: "
                                + unit.id());
            }

            if (unit.prerequisiteIds() != null
                    && unit.prerequisiteIds().contains(unit.id())) {

                throw new IllegalArgumentException(
                        "Uma unidade não pode ser pré-requisito dela mesma: "
                                + unit.id());
            }
        }
    }

    /**
     * Valida a posição curricular obrigatória da unidade.
     */
    private void validateCurriculumPosition(
            ScheduleRequest.StudyUnitRequest unit) {

        var position = unit.curriculumPosition();

        if (position == null) {
            throw new IllegalArgumentException(
                    "curriculumPosition é obrigatório para a unidade: "
                            + unit.id());
        }

        validateCurriculumLevel(
                position.areaId(),
                position.areaOrder(),
                "área",
                unit.id());

        validateCurriculumLevel(
                position.moduleId(),
                position.moduleOrder(),
                "módulo",
                unit.id());

        validateCurriculumLevel(
                position.themeId(),
                position.themeOrder(),
                "tema",
                unit.id());

        validateCurriculumLevel(
                position.thematicUnitId(),
                position.thematicUnitOrder(),
                "unidade temática",
                unit.id());

        // Pré-requisitos (conceitos) são unidades temáticas sem tópicos.
        if (position.topicId() != null) {
            validateCurriculumLevel(
                    position.topicId(),
                    position.topicOrder(),
                    "tópico",
                    unit.id());
        }
    }

    /**
     * Valida identificador e ordem de um nível curricular.
     */
    private void validateCurriculumLevel(
            String id,
            int order,
            String level,
            String unitId) {

        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException(
                    "O identificador do nível curricular "
                            + level + " é obrigatório na unidade: "
                            + unitId);
        }

        if (order <= 0) {
            throw new IllegalArgumentException(
                    "A ordem do nível curricular "
                            + level + " deve ser maior que zero na unidade: "
                            + unitId);
        }
    }

    /**
     * Impede que duas unidades fixadas ocupem intervalos
     * de tempo sobrepostos.
     *
     * Intervalos consecutivos são permitidos.
     */
    private void validatePinnedOverlaps(ScheduleRequest input) {

        List<ScheduleRequest.StudyUnitRequest> pinnedUnits = input.units()
                .stream()
                .filter(ScheduleRequest.StudyUnitRequest::pinned)
                .toList();

        for (int i = 0; i < pinnedUnits.size(); i++) {

            ScheduleRequest.StudyUnitRequest first = pinnedUnits.get(i);

            OffsetDateTime firstStart = first.startDateTime();

            int firstDuration = getPinnedDuration(first);

            OffsetDateTime firstEnd = firstStart.plusMinutes(firstDuration);

            for (int j = i + 1; j < pinnedUnits.size(); j++) {

                ScheduleRequest.StudyUnitRequest second = pinnedUnits.get(j);

                OffsetDateTime secondStart = second.startDateTime();

                int secondDuration = getPinnedDuration(second);

                OffsetDateTime secondEnd = secondStart.plusMinutes(secondDuration);

                boolean overlaps = firstStart.isBefore(secondEnd)
                        && secondStart.isBefore(firstEnd);

                if (overlaps) {
                    throw new IllegalArgumentException(
                            "As unidades fixadas possuem horários "
                                    + "sobrepostos: "
                                    + first.id()
                                    + " e "
                                    + second.id()
                                    + ".");
                }
            }
        }
    }

    /**
     * Retorna a duração efetiva de uma unidade fixada.
     *
     * Quando allocatedDurationInMinutes não foi informado,
     * utiliza a duração mínima.
     */
    private int getPinnedDuration(
            ScheduleRequest.StudyUnitRequest unit) {

        return unit.allocatedDurationInMinutes() != null
                ? unit.allocatedDurationInMinutes()
                : unit.minDurationInMinutes();
    }

    private void validatePinnedDuration(
            ScheduleRequest.StudyUnitRequest unit) {

        if (!unit.pinned()
                || unit.allocatedDurationInMinutes() == null) {
            return;
        }

        int allocated = unit.allocatedDurationInMinutes();
        int minimum = unit.minDurationInMinutes();

        if (allocated < minimum) {
            throw new IllegalArgumentException(
                    "A duração alocada de uma unidade fixada não pode ser inferior "
                            + "à duração mínima: " + unit.id());
        }

        if ((allocated - minimum) % DURATION_INCREMENT_IN_MINUTES != 0) {
            throw new IllegalArgumentException(
                    "A duração alocada de uma unidade fixada deve respeitar "
                            + "incrementos de 15 minutos acima do mínimo: "
                            + unit.id());
        }
    }

    private void validatePinnedAvailability(
            ScheduleRequest input,
            ScheduleRequest.StudyUnitRequest unit) {

        if (!unit.pinned()) {
            return;
        }

        int duration = unit.allocatedDurationInMinutes() != null
                ? unit.allocatedDurationInMinutes()
                : unit.minDurationInMinutes();

        OffsetDateTime endDateTime = unit.startDateTime()
                .plusMinutes(duration);

        boolean fitsAvailability = input.timeConfiguration()
                .days()
                .stream()
                .anyMatch(day -> !unit.startDateTime().isBefore(day.startDateTime())
                        && !endDateTime.isAfter(day.endDateTime()));

        if (!fitsAvailability) {
            throw new IllegalArgumentException(
                    "A unidade fixada não cabe em nenhuma janela "
                            + "de disponibilidade: " + unit.id());
        }
    }
}
