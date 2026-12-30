package com.acme.schooltimetabling.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import ai.timefold.solver.core.api.score.stream.test.ConstraintVerifier;
import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.config.solver.SolverConfig;

import org.junit.jupiter.api.Test;

import com.acme.schooltimetabling.domain.AvailabilityWindow;
import com.acme.schooltimetabling.domain.StudyUnit;
import com.acme.schooltimetabling.domain.TimeGrain;
import com.acme.schooltimetabling.domain.Timetable;

class TimetableConstraintProviderTest {

    private static final OffsetDateTime SEVEN_PM =
            OffsetDateTime.parse("2027-01-04T19:00:00-03:00");

    private static final AvailabilityWindow ONE_HOUR =
            new AvailabilityWindow(SEVEN_PM, SEVEN_PM.plusMinutes(60));

    private final ConstraintVerifier<TimetableConstraintProvider, Timetable> verifier =
            ConstraintVerifier.build(
                    new TimetableConstraintProvider(), Timetable.class, StudyUnit.class);

    @Test
    void overlap() {
        verifier.verifyThat(TimetableConstraintProvider::noOverlappingStudyUnits)
                .given(unit("a", 30, 1, 0), unit("b", 30, 1, 15))
                .penalizesBy(1);
        verifier.verifyThat(TimetableConstraintProvider::noOverlappingStudyUnits)
                .given(unit("a", 30, 1, 0), unit("b", 30, 1, 30))
                .penalizesBy(0);
    }

    @Test
    void availability() {
        verifier.verifyThat(TimetableConstraintProvider::respectStudentAvailability)
                .given(ONE_HOUR, unit("a", 30, 1, 45))
                .penalizesBy(1);
        verifier.verifyThat(TimetableConstraintProvider::respectStudentAvailability)
                .given(ONE_HOUR, unit("a", 30, 1, 30))
                .penalizesBy(0);
    }

    @Test
    void prerequisiteMustComeFirst() {
        verifier.verifyThat(TimetableConstraintProvider::respectPrerequisites)
                .given(unit("a", 15, 1, 30), unit("b", 30, 1, 0, "a"))
                .penalizesBy(1);
        verifier.verifyThat(TimetableConstraintProvider::respectPrerequisites)
                .given(unit("a", 15, 1, 0), unit("b", 30, 1, 15, "a"))
                .penalizesBy(0);
    }

    @Test
    void unscheduledPrerequisiteBlocksDependent() {
        verifier.verifyThat(TimetableConstraintProvider::respectPrerequisites)
                .given(unit("a", 15, 1, null), unit("b", 30, 1, 0, "a"))
                .penalizesBy(1);
    }

    @Test
    void unscheduledUnitCostsItsPriority() {
        verifier.verifyThat(TimetableConstraintProvider::scheduleHighestPriority)
                .given(unit("a", 15, 80, null), unit("b", 30, 50, 0))
                .penalizesBy(80);
    }

    @Test
    void solverLeavesOutTheLowestPriority() {
        List<TimeGrain> grains = new ArrayList<>();
        for (int minutes = 0; minutes < 60; minutes += 15) {
            grains.add(new TimeGrain(SEVEN_PM.plusMinutes(minutes)));
        }
        Timetable problem = new Timetable(grains, List.of(ONE_HOUR), List.of(
                unit("c", 60, 50, null),
                unit("a", 15, 80, null),
                unit("b", 45, 80, null, "a")));

        Timetable solution = SolverFactory.<Timetable> create(new SolverConfig()
                .withSolutionClass(Timetable.class)
                .withEntityClasses(StudyUnit.class)
                .withConstraintProviderClass(TimetableConstraintProvider.class)
                .withTerminationSpentLimit(Duration.ofSeconds(2)))
                .buildSolver()
                .solve(problem);

        assertEquals(0, solution.getScore().hardScore());
        assertNull(solution.getStudyUnits().get(0).getStartTimeGrain());
        assertNotNull(solution.getStudyUnits().get(1).getStartTimeGrain());
        assertNotNull(solution.getStudyUnits().get(2).getStartTimeGrain());
    }

    private static StudyUnit unit(
            String id, int duration, int priority, Integer offset, String... prerequisiteIds) {
        TimeGrain start = offset == null
                ? null
                : new TimeGrain(SEVEN_PM.plusMinutes(offset));
        return new StudyUnit(id, duration, priority, List.of(prerequisiteIds), false, start);
    }
}
