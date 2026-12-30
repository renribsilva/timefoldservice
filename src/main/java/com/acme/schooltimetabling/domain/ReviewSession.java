package com.acme.schooltimetabling.domain;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * Bloco reservado para revisão espaçada em um dia. Quando não há horário,
 * startDateTime é nulo, a duração é zero e reason explica o motivo.
 */
public record ReviewSession(
        LocalDate date,
        OffsetDateTime startDateTime,
        int durationInMinutes,
        String reason) {
}
