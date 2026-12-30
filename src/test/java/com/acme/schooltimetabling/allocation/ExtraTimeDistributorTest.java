package com.acme.schooltimetabling.allocation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.acme.schooltimetabling.allocation.ExtraTimeDistributor.Session;
import com.acme.schooltimetabling.domain.AvailabilityWindow;

class ExtraTimeDistributorTest {

    private static final OffsetDateTime SEVEN_PM =
            OffsetDateTime.parse("2027-01-04T19:00:00-03:00");

    @Test
    void sharesLeftoverWithDecreasingValue() {
        var result = ExtraTimeDistributor.distribute(
                List.of(window(105)),
                List.of(session("a", 0, 30, 90, false), session("b", 30, 30, 60, false)));

        // 3 blocos livres: a (90), b (60), a (45)
        assertEquals(60, result.get("a").durationInMinutes());
        assertEquals(45, result.get("b").durationInMinutes());
        assertEquals(SEVEN_PM.plusMinutes(60), result.get("b").start());
    }

    @Test
    void neverExceedsTwiceTheMinimum() {
        var result = ExtraTimeDistributor.distribute(
                List.of(window(180)),
                List.of(session("a", 0, 45, 90, false)));

        assertEquals(90, result.get("a").durationInMinutes());
    }

    @Test
    void pinnedSessionIsABarrier() {
        var result = ExtraTimeDistributor.distribute(
                List.of(window(90)),
                List.of(session("a", 0, 30, 50, false), session("p", 45, 30, 90, true)));

        assertEquals(45, result.get("a").durationInMinutes());
        assertEquals(30, result.get("p").durationInMinutes());
        assertEquals(SEVEN_PM.plusMinutes(45), result.get("p").start());
    }

    @Test
    void overlappingWindowsDoNotCountTwice() {
        var result = ExtraTimeDistributor.distribute(
                List.of(window(60), window(60)),
                List.of(session("a", 0, 30, 90, false), session("b", 30, 30, 60, false)));

        assertEquals(30, result.get("a").durationInMinutes());
        assertEquals(30, result.get("b").durationInMinutes());
    }

    private static AvailabilityWindow window(int minutes) {
        return new AvailabilityWindow(SEVEN_PM, SEVEN_PM.plusMinutes(minutes));
    }

    private static Session session(String id, int offset, int duration, int priority, boolean pinned) {
        return new Session(id, SEVEN_PM.plusMinutes(offset), duration, priority, pinned);
    }
}
