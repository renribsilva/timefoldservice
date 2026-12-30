package com.acme.schooltimetabling.rest;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import jakarta.enterprise.context.ApplicationScoped;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.service.definition.api.conversion.ModelConvertor;
import ai.timefold.solver.service.definition.api.dto.dataset.ModelConfig;
import ai.timefold.solver.service.quarkus.deployment.defaults.EmptyModelConfigOverrides;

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

        List<AvailabilityWindow> availabilityWindows = new ArrayList<>();

        int longestAvailabilityInMinutes = 0;

        int granularity = input.timeConfiguration().granularityInMinutes();

        // Gera os horários possíveis exclusivamente a partir da disponibilidade.
        for (ScheduleRequest.AvailabilityDayRequest day : input.timeConfiguration().days()) {

            AvailabilityWindow window = new AvailabilityWindow(
                    day.startDateTime(),
                    day.endDateTime());

            availabilityWindows.add(window);

            int windowDuration = Math.toIntExact(
                    Duration.between(
                            day.startDateTime(),
                            day.endDateTime()).toMinutes());

            longestAvailabilityInMinutes = Math.max(
                    longestAvailabilityInMinutes,
                    windowDuration);

            OffsetDateTime current = day.startDateTime();

            while (current.isBefore(day.endDateTime())) {

                timeGrainsByInstant.putIfAbsent(
                        current.toInstant(),
                        new TimeGrain(current));

                current = current.plusMinutes(granularity);
            }
        }

        List<StudyUnit> studyUnits = new ArrayList<>();

        for (ScheduleRequest.StudyUnitRequest unit : input.units()) {

            /*
             * O horário inicial não é adicionado à grade global.
             *
             * Para unidades não fixadas, ele será utilizado como
             * placement inicial somente se coincidir com um horário
             * já existente na grade.
             */
            TimeGrain startTimeGrain = null;

            if (unit.startDateTime() != null) {

                startTimeGrain = timeGrainsByInstant.get(
                        unit.startDateTime().toInstant());
            }

            /*
             * Unidades fixadas precisam preservar exatamente
             * o horário informado, mesmo fora da grade global.
             */
            if (unit.pinned() && startTimeGrain == null) {

                startTimeGrain = new TimeGrain(
                        unit.startDateTime());
            }

            int maxDurationInMinutes = Math.max(
                    unit.minDurationInMinutes(),
                    longestAvailabilityInMinutes);

            if (unit.pinned() && unit.allocatedDurationInMinutes() != null) {

                maxDurationInMinutes = Math.max(
                        maxDurationInMinutes,
                        unit.allocatedDurationInMinutes());
            }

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
                    initialDuration);

            studyUnits.add(studyUnit);
        }

        return new Timetable(
                new ArrayList<>(timeGrainsByInstant.values()),
                availabilityWindows,
                studyUnits);
    }

    @Override
    public ScheduleRequest toModelOutput(Timetable solution) {

        List<ScheduleRequest.StudyUnitRequest> outputUnits = new ArrayList<>();

        for (StudyUnit unit : solution.getStudyUnits()) {

            OffsetDateTime startDateTime = unit.getStartTimeGrain() == null
                    ? null
                    : unit.getStartTimeGrain().dateTime();

            outputUnits.add(
                    new ScheduleRequest.StudyUnitRequest(
                            unit.getId(),
                            unit.getMinDurationInMinutes(),
                            unit.getAllocatedDurationInMinutes(),
                            unit.getPriority(),
                            unit.getPrerequisiteIds(),
                            startDateTime,
                            unit.isPinned()));
        }

        return new ScheduleRequest(
                null,
                null,
                outputUnits);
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
                            original.pinned()));
        }

        return new ScheduleRequest(
                input.contentVersion(),
                input.timeConfiguration(),
                updatedUnits);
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

        // Valida as janelas de disponibilidade.
        for (ScheduleRequest.AvailabilityDayRequest day : input.timeConfiguration().days()) {

            if (day.startDateTime() == null || day.endDateTime() == null) {
                throw new IllegalArgumentException(
                        "Os horários de início e término da disponibilidade são obrigatórios.");
            }

            if (!day.startDateTime().isBefore(day.endDateTime())) {
                throw new IllegalArgumentException(
                        "O início da disponibilidade deve ser anterior ao término.");
            }
        }

        Set<String> ids = new HashSet<>();

        // Valida as unidades.
        for (ScheduleRequest.StudyUnitRequest unit : input.units()) {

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

            validatePinnedDuration(unit);

            validatePinnedAvailability(input, unit);
        }

        // Valida os pré-requisitos.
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
