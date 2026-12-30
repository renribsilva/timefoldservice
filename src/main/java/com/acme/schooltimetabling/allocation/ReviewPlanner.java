package com.acme.schooltimetabling.allocation;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;

import com.acme.schooltimetabling.domain.AvailabilityWindow;
import com.acme.schooltimetabling.domain.ReviewSession;

/**
 * Reserva os blocos de revisão antes de o solver rodar. O tempo reservado
 * sai das janelas de disponibilidade, então o conteúdo novo (e o tempo
 * extra) só usa o que resta.
 */
public final class ReviewPlanner {

    public static final String NO_AVAILABILITY = "SEM_DISPONIBILIDADE";

    public static final String TIME_TAKEN = "HORARIO_OCUPADO";

    /** Intervalo semiaberto [start, end). */
    public record Interval(OffsetDateTime start, OffsetDateTime end) {

        boolean overlaps(OffsetDateTime otherStart, OffsetDateTime otherEnd) {
            return start.isBefore(otherEnd) && otherStart.isBefore(end);
        }
    }

    public record Plan(List<ReviewSession> reviews, List<AvailabilityWindow> remainingWindows) {
    }

    private ReviewPlanner() {
    }

    /**
     * @param windows janelas de disponibilidade
     * @param pinned horários já ocupados por unidades fixadas
     * @param chosenStarts horários de revisão fixados pelo estudante
     * @param everyDays 1 = todo dia, 2 = dia sim, dia não
     * @param durationInMinutes duração de cada revisão
     */
    public static Plan plan(
            List<AvailabilityWindow> windows,
            List<Interval> pinned,
            List<OffsetDateTime> chosenStarts,
            int everyDays,
            int durationInMinutes) {

        TreeMap<LocalDate, List<AvailabilityWindow>> days = new TreeMap<>();

        windows.stream()
                .sorted(Comparator.comparing((AvailabilityWindow w) -> w.startDateTime().toInstant()))
                .forEach(window -> days
                        .computeIfAbsent(window.startDateTime().toLocalDate(), date -> new ArrayList<>())
                        .add(window));

        List<ReviewSession> reviews = new ArrayList<>();
        List<AvailabilityWindow> remaining = new ArrayList<>(windows);

        // Os dias são contados no calendário, a partir do primeiro dia enviado.
        for (LocalDate date = days.firstKey(); !date.isAfter(days.lastKey()); date = date.plusDays(1)) {

            if (ChronoUnit.DAYS.between(days.firstKey(), date) % everyDays != 0) {
                continue;
            }

            ReviewSession review = place(
                    date,
                    days.getOrDefault(date, List.of()),
                    pinned,
                    chosenStarts,
                    durationInMinutes);

            reviews.add(review);

            if (review.startDateTime() != null) {
                remaining = subtract(
                        remaining,
                        review.startDateTime(),
                        review.startDateTime().plusMinutes(durationInMinutes));
            }
        }

        return new Plan(reviews, remaining);
    }

    private static ReviewSession place(
            LocalDate date,
            List<AvailabilityWindow> windows,
            List<Interval> pinned,
            List<OffsetDateTime> chosenStarts,
            int duration) {

        OffsetDateTime chosen = chosenStarts.stream()
                .filter(start -> start.toLocalDate().equals(date))
                .findFirst()
                .orElse(null);

        if (chosen != null) {
            return isFree(chosen, duration, windows, pinned)
                    ? new ReviewSession(date, chosen, duration, null)
                    : new ReviewSession(date, null, 0, TIME_TAKEN);
        }

        // Padrão: o primeiro horário livre do dia.
        List<OffsetDateTime> candidates = new ArrayList<>();
        windows.forEach(window -> candidates.add(window.startDateTime()));
        pinned.forEach(interval -> candidates.add(interval.end()));

        return candidates.stream()
                .filter(start -> start.toLocalDate().equals(date))
                .filter(start -> isFree(start, duration, windows, pinned))
                .min(Comparator.comparing(OffsetDateTime::toInstant))
                .map(start -> new ReviewSession(date, start, duration, null))
                .orElse(new ReviewSession(date, null, 0, NO_AVAILABILITY));
    }

    private static boolean isFree(
            OffsetDateTime start,
            int duration,
            List<AvailabilityWindow> windows,
            List<Interval> pinned) {

        OffsetDateTime end = start.plusMinutes(duration);

        return windows.stream().anyMatch(window -> window.contains(start, end))
                && pinned.stream().noneMatch(interval -> interval.overlaps(start, end));
    }

    private static List<AvailabilityWindow> subtract(
            List<AvailabilityWindow> windows,
            OffsetDateTime start,
            OffsetDateTime end) {

        List<AvailabilityWindow> result = new ArrayList<>();

        for (AvailabilityWindow window : windows) {

            if (!new Interval(start, end).overlaps(window.startDateTime(), window.endDateTime())) {
                result.add(window);
                continue;
            }

            if (window.startDateTime().isBefore(start)) {
                result.add(new AvailabilityWindow(window.startDateTime(), start));
            }

            if (end.isBefore(window.endDateTime())) {
                result.add(new AvailabilityWindow(end, window.endDateTime()));
            }
        }

        return result;
    }
}
