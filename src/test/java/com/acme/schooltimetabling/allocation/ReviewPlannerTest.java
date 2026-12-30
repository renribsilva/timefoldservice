package com.acme.schooltimetabling.allocation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.acme.schooltimetabling.allocation.ReviewPlanner.Interval;
import com.acme.schooltimetabling.domain.AvailabilityWindow;

class ReviewPlannerTest {

    private static final OffsetDateTime SEVEN_PM =
            OffsetDateTime.parse("2027-01-04T19:00:00-03:00");

    @Test
    void reservesTheStartOfEachDay() {
        var plan = ReviewPlanner.plan(
                List.of(window(0, 60), window(1, 60)), List.of(), List.of(), 1, 30);

        assertEquals(SEVEN_PM, plan.reviews().get(0).startDateTime());
        assertEquals(SEVEN_PM.plusDays(1), plan.reviews().get(1).startDateTime());
        assertEquals(SEVEN_PM.plusMinutes(30), plan.remainingWindows().get(0).startDateTime());
    }

    @Test
    void everyOtherDayFollowsTheCalendar() {
        var plan = ReviewPlanner.plan(
                List.of(window(0, 60), window(1, 60), window(3, 60)), List.of(), List.of(), 2, 30);

        // dias 0 e 2; o dia 2 não tem disponibilidade
        assertEquals(2, plan.reviews().size());
        assertNull(plan.reviews().get(1).startDateTime());
        assertEquals(ReviewPlanner.NO_AVAILABILITY, plan.reviews().get(1).reason());
    }

    @Test
    void shortDayHasNoReview() {
        var plan = ReviewPlanner.plan(List.of(window(0, 15)), List.of(), List.of(), 1, 30);

        assertNull(plan.reviews().get(0).startDateTime());
        assertEquals(1, plan.remainingWindows().size());
    }

    @Test
    void chosenTimeSplitsTheWindow() {
        var plan = ReviewPlanner.plan(
                List.of(window(0, 120)), List.of(),
                List.of(SEVEN_PM.plusMinutes(45)), 1, 30);

        assertEquals(SEVEN_PM.plusMinutes(45), plan.reviews().get(0).startDateTime());
        assertEquals(2, plan.remainingWindows().size());
    }

    @Test
    void defaultTimeSkipsPinnedUnits() {
        var plan = ReviewPlanner.plan(
                List.of(window(0, 120)),
                List.of(new Interval(SEVEN_PM, SEVEN_PM.plusMinutes(45))),
                List.of(), 1, 30);

        assertEquals(SEVEN_PM.plusMinutes(45), plan.reviews().get(0).startDateTime());
    }

    private static AvailabilityWindow window(int day, int minutes) {
        return new AvailabilityWindow(
                SEVEN_PM.plusDays(day), SEVEN_PM.plusDays(day).plusMinutes(minutes));
    }
}
