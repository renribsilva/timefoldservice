package com.acme.schooltimetabling.rest;

import java.time.OffsetDateTime;
import java.util.List;

import ai.timefold.solver.service.definition.api.dto.dataset.ModelInput;
import ai.timefold.solver.service.definition.api.dto.dataset.ModelOutput;

import com.acme.schooltimetabling.domain.CurriculumPosition;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;

public record ScheduleRequest(
        String contentVersion,
        TimeConfigurationRequest timeConfiguration,
        List<StudyUnitRequest> units) implements ModelInput, ModelOutput {

    public record TimeConfigurationRequest(
            int granularityInMinutes,
            List<AvailabilityDayRequest> days) {
    }

    public record AvailabilityDayRequest(
            OffsetDateTime startDateTime,
            OffsetDateTime endDateTime) {
    }

    public record StudyUnitRequest(
            String id,
            int minDurationInMinutes,
            @JsonSetter(nulls = Nulls.SET) Integer allocatedDurationInMinutes,
            int priority,
            List<String> prerequisiteIds,
            @JsonSetter(nulls = Nulls.SET) OffsetDateTime startDateTime,
            boolean pinned,
            CurriculumPosition curriculumPosition) {
    }
}
