package com.acme.schooltimetabling.domain;

import java.time.OffsetDateTime;

/** Trecho da disponibilidade que ficou sem nada programado. */
public record FreeInterval(
        OffsetDateTime startDateTime,
        OffsetDateTime endDateTime,
        int durationInMinutes) {
}
