package com.acme.schooltimetabling.allocation;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

import com.acme.schooltimetabling.domain.AvailabilityWindow;
import com.acme.schooltimetabling.domain.FreeInterval;

/**
 * Calcula o que sobrou das janelas depois de todas as alocações.
 * As janelas recebidas já não incluem os blocos de revisão.
 */
public final class FreeTimeCalculator {

    private FreeTimeCalculator() {
    }

    public static List<FreeInterval> freeIntervals(
            List<AvailabilityWindow> windows,
            Collection<ExtraTimeDistributor.Session> sessions) {

        List<ExtraTimeDistributor.Session> ordered = sessions.stream()
                .sorted(Comparator.comparing((ExtraTimeDistributor.Session s) -> s.start().toInstant()))
                .toList();

        List<FreeInterval> free = new ArrayList<>();

        // Impede que janelas sobrepostas contem o mesmo tempo duas vezes.
        OffsetDateTime counted = null;

        for (AvailabilityWindow window : windows.stream()
                .sorted(Comparator.comparing((AvailabilityWindow w) -> w.startDateTime().toInstant()))
                .toList()) {

            OffsetDateTime cursor = counted != null && counted.isAfter(window.startDateTime())
                    ? counted
                    : window.startDateTime();

            for (ExtraTimeDistributor.Session session : ordered) {
                if (!session.end().isAfter(cursor) || !session.start().isBefore(window.endDateTime())) {
                    continue;
                }
                add(free, cursor, session.start());
                cursor = session.end();
            }

            add(free, cursor, window.endDateTime());

            if (counted == null || window.endDateTime().isAfter(counted)) {
                counted = window.endDateTime();
            }
        }

        return free;
    }

    private static void add(List<FreeInterval> free, OffsetDateTime start, OffsetDateTime end) {
        if (start.isBefore(end)) {
            free.add(new FreeInterval(
                    start, end, Math.toIntExact(Duration.between(start, end).toMinutes())));
        }
    }
}
