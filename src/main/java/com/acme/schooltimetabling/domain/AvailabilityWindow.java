package com.acme.schooltimetabling.domain;

import java.time.OffsetDateTime;

/**
 * Representa um intervalo de disponibilidade do estudante.
 *
 * Uma unidade de estudo precisa começar e terminar dentro de
 * uma mesma janela de disponibilidade.
 */
public record AvailabilityWindow(
        OffsetDateTime startDateTime,
        OffsetDateTime endDateTime) {

    /**
     * Verifica se um intervalo de estudo está completamente
     * contido nesta janela de disponibilidade.
     */
    public boolean contains(OffsetDateTime start, OffsetDateTime end) {
        return !start.isBefore(startDateTime)
                && !end.isAfter(endDateTime);
    }
}
