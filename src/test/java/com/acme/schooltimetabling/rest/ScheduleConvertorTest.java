package com.acme.schooltimetabling.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.acme.schooltimetabling.domain.CurriculumPosition;
import com.acme.schooltimetabling.domain.StudyUnit;

class ScheduleConvertorTest {

    @Test
    void acceptsPrerequisiteWithoutTopicAndCapsDurationAtTwiceTheMinimum() {
        OffsetDateTime start = OffsetDateTime.parse("2027-01-04T19:00:00-03:00");
        CurriculumPosition concept = new CurriculumPosition(
                "LC", 1, "conceitos", 1, "linguagem", 1, "signos", 1, null, 0);

        ScheduleRequest request = new ScheduleRequest(
                "1.0.0",
                new ScheduleRequest.TimeConfigurationRequest(
                        15,
                        List.of(new ScheduleRequest.AvailabilityDayRequest(start, start.plusHours(3)))),
                List.of(new ScheduleRequest.StudyUnitRequest(
                        "c", 15, null, 50, List.of(), null, false, concept)));

        StudyUnit unit = new ScheduleConvertor()
                .toSolverModel(request, null, Optional.empty())
                .getStudyUnits()
                .get(0);

        assertEquals(30, unit.getMaxDurationInMinutes());
    }
}
