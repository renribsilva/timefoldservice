package com.acme.schooltimetabling.allocation;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.acme.schooltimetabling.domain.AvailabilityWindow;

/**
 * Distribui o tempo que sobrou depois que o solver posicionou as unidades
 * com o tempo mínimo.
 *
 * O extra nunca muda o dia nem a ordem das unidades: ele só usa o que
 * resta na mesma janela, em blocos de 15 minutos, até o dobro do mínimo.
 * Cada novo bloco na mesma unidade vale menos (prioridade / número do
 * bloco). Unidades fixadas não mudam e funcionam como barreiras.
 */
public final class ExtraTimeDistributor {

    private static final int BLOCK_IN_MINUTES = 15;

    public record Session(
            String id,
            OffsetDateTime start,
            int durationInMinutes,
            int priority,
            boolean pinned) {

        OffsetDateTime end() {
            return start.plusMinutes(durationInMinutes);
        }
    }

    private ExtraTimeDistributor() {
    }

    /**
     * Devolve, por id, o início e a duração finais de cada sessão.
     */
    public static Map<String, Session> distribute(
            List<AvailabilityWindow> windows,
            List<Session> sessions) {

        Map<String, Session> result = new HashMap<>();
        sessions.forEach(session -> result.put(session.id(), session));

        for (AvailabilityWindow window : merge(windows)) {

            List<Session> inWindow = sessions.stream()
                    .filter(s -> window.contains(s.start(), s.end()))
                    .sorted(Comparator.comparing(Session::start))
                    .toList();

            OffsetDateTime segmentStart = window.startDateTime();
            List<Session> free = new ArrayList<>();

            for (Session session : inWindow) {
                if (session.pinned()) {
                    fill(segmentStart, session.start(), free, result);
                    free = new ArrayList<>();
                    segmentStart = session.end();
                } else {
                    free.add(session);
                }
            }

            fill(segmentStart, window.endDateTime(), free, result);
        }

        return result;
    }

    /** Estende as sessões livres de um trecho sem passar do fim dele. */
    private static void fill(
            OffsetDateTime segmentStart,
            OffsetDateTime segmentEnd,
            List<Session> free,
            Map<String, Session> result) {

        int[] blocks = new int[free.size()];

        while (true) {
            int best = -1;
            double bestValue = 0;

            for (int i = 0; i < free.size(); i++) {
                Session session = free.get(i);
                int next = blocks[i] + 1;

                if (next * BLOCK_IN_MINUTES > session.durationInMinutes()) {
                    continue; // teto: o dobro do mínimo
                }

                double value = (double) session.priority() / next;

                if (value > bestValue) {
                    blocks[i]++;
                    if (fits(segmentStart, segmentEnd, free, blocks)) {
                        best = i;
                        bestValue = value;
                    }
                    blocks[i]--;
                }
            }

            if (best < 0) {
                break;
            }

            blocks[best]++;
        }

        // Reposiciona: uma sessão só é empurrada se a anterior cresceu sobre ela.
        OffsetDateTime cursor = segmentStart;

        for (int i = 0; i < free.size(); i++) {
            Session session = free.get(i);
            OffsetDateTime start = later(cursor, session.start());
            int duration = session.durationInMinutes() + blocks[i] * BLOCK_IN_MINUTES;

            Session placed = new Session(
                    session.id(), start, duration, session.priority(), false);

            result.put(session.id(), placed);
            cursor = placed.end();
        }
    }

    private static boolean fits(
            OffsetDateTime segmentStart,
            OffsetDateTime segmentEnd,
            List<Session> free,
            int[] blocks) {

        OffsetDateTime cursor = segmentStart;

        for (int i = 0; i < free.size(); i++) {
            Session session = free.get(i);
            cursor = later(cursor, session.start()).plusMinutes(
                    session.durationInMinutes() + blocks[i] * BLOCK_IN_MINUTES);
        }

        return !cursor.isAfter(segmentEnd);
    }

    private static OffsetDateTime later(OffsetDateTime a, OffsetDateTime b) {
        return a.isAfter(b) ? a : b;
    }

    /** Une janelas que se sobrepõem, para o mesmo tempo não ser usado duas vezes. */
    private static List<AvailabilityWindow> merge(List<AvailabilityWindow> windows) {

        List<AvailabilityWindow> merged = new ArrayList<>();

        for (AvailabilityWindow window : windows.stream()
                .sorted(Comparator.comparing((AvailabilityWindow w) -> w.startDateTime().toInstant()))
                .toList()) {

            AvailabilityWindow last = merged.isEmpty() ? null : merged.get(merged.size() - 1);

            if (last != null && window.startDateTime().isBefore(last.endDateTime())) {
                merged.set(merged.size() - 1, new AvailabilityWindow(
                        last.startDateTime(),
                        later(last.endDateTime(), window.endDateTime())));
            } else {
                merged.add(window);
            }
        }

        return merged;
    }
}
