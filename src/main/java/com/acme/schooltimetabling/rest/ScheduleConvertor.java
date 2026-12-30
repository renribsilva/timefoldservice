package com.acme.schooltimetabling.rest;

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

    @Override
    public Timetable toSolverModel(
            ScheduleRequest input,
            ModelConfig<EmptyModelConfigOverrides> config,
            Optional<ScheduleRequest> previousOutput) {

        validateInput(input);

        Map<Instant, TimeGrain> timeGrainsByInstant = new LinkedHashMap<>();

        List<AvailabilityWindow> availabilityWindows = new ArrayList<>();

        // Converte as janelas de disponibilidade.
        for (ScheduleRequest.AvailabilityDayRequest day : input.timeConfiguration().days()) {

            AvailabilityWindow window = new AvailabilityWindow(
                    day.startDateTime(),
                    day.endDateTime());

            availabilityWindows.add(window);

            // Gera os horários possíveis respeitando a granularidade.
            OffsetDateTime current = day.startDateTime();

            while (current.isBefore(day.endDateTime())) {

                timeGrainsByInstant.putIfAbsent(
                        current.toInstant(),
                        new TimeGrain(current));

                current = current.plusMinutes(
                        input.timeConfiguration().granularityInMinutes());
            }
        }

        List<StudyUnit> studyUnits = new ArrayList<>();

        // Converte as unidades de estudo.
        for (ScheduleRequest.StudyUnitRequest unit : input.units()) {

            if (unit.pinned() && unit.startDateTime() == null) {
                throw new IllegalArgumentException(
                        "A unidade " + unit.id()
                                + " está fixada, mas não possui startDateTime.");
            }

            TimeGrain startTimeGrain = null;

            if (unit.startDateTime() != null) {

                TimeGrain initialGrain = new TimeGrain(unit.startDateTime());

                timeGrainsByInstant.putIfAbsent(
                        unit.startDateTime().toInstant(),
                        initialGrain);

                startTimeGrain = timeGrainsByInstant.get(
                        unit.startDateTime().toInstant());
            }

            StudyUnit studyUnit = new StudyUnit(
                    unit.id(),
                    unit.durationInMinutes(),
                    unit.priority(),
                    unit.prerequisiteIds() == null
                            ? List.of()
                            : unit.prerequisiteIds(),
                    unit.pinned(),
                    startTimeGrain);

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
                            unit.getDurationInMinutes(),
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
                            original.durationInMinutes(),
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
                        "A prioridade da unidade deve ser maior que zero: " + unit.id());
            }

            if (unit.durationInMinutes() <= 0) {
                throw new IllegalArgumentException(
                        "A duração da unidade deve ser maior que zero: " + unit.id());
            }

            if (unit.pinned() && unit.startDateTime() == null) {
                throw new IllegalArgumentException(
                        "Uma unidade fixada precisa possuir startDateTime: " + unit.id());
            }
        }

        for (ScheduleRequest.StudyUnitRequest unit : input.units()) {

            if (unit.prerequisiteIds() != null
                    && !ids.containsAll(unit.prerequisiteIds())) {
                throw new IllegalArgumentException(
                        "Há pré-requisito que não está na lista de unidades: " + unit.id());
            }
        }
    }
}
