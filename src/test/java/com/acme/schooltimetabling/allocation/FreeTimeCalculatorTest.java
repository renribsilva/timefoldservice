package com.acme.schooltimetabling.allocation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.acme.schooltimetabling.allocation.ExtraTimeDistributor.Session;
import com.acme.schooltimetabling.domain.AvailabilityWindow;

class FreeTimeCalculatorTest {

    private static final OffsetDateTime SEVEN_PM =
            OffsetDateTime.parse("2027-01-04T19:00:00-03:00");

    @Test
    void listsTheGapsAroundSessions() {
        var free = FreeTimeCalculator.freeIntervals(
                List.of(window(0, 90)),
                List.of(new Session("a", SEVEN_PM.plusMinutes(15), 30, 50, false)));

        assertEquals(2, free.size());
        assertEquals(15, free.get(0).durationInMinutes());
        assertEquals(45, free.get(1).durationInMinutes());
    }

    @Test
    void fullWindowHasNoFreeTime() {
        var free = FreeTimeCalculator.freeIntervals(
                List.of(window(0, 30)),
                List.of(new Session("a", SEVEN_PM, 30, 50, false)));

        assertEquals(0, free.size());
    }

    @Test
    void overlappingWindowsAreCountedOnce() {
        var free = FreeTimeCalculator.freeIntervals(
                List.of(window(0, 60), window(30, 60)), List.of());

        assertEquals(90, free.stream().mapToInt(i -> i.durationInMinutes()).sum());
    }

    private static AvailabilityWindow window(int offset, int minutes) {
        return new AvailabilityWindow(
                SEVEN_PM.plusMinutes(offset), SEVEN_PM.plusMinutes(offset + minutes));
    }
}
