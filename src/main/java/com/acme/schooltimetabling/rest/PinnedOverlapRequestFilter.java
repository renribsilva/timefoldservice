package com.acme.schooltimetabling.rest;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.Provider;

import ai.timefold.solver.service.definition.api.dto.error.ErrorInfo;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@Provider
@Priority(Priorities.USER)
public class PinnedOverlapRequestFilter implements ContainerRequestFilter {

    private static final String SCHEDULES_RESOURCE = "schedules";
    private static final String INVALID_DATA_CODE = "TIMEFOLD-20001";

    @Inject
    ObjectMapper objectMapper;

    @Override
    public void filter(ContainerRequestContext requestContext) throws IOException {

        if (!"POST".equalsIgnoreCase(requestContext.getMethod())) {
            return;
        }

        String path = requestContext.getUriInfo().getPath();
        String normalizedPath = path.replaceAll("/+$", "");

        String lastSegment = normalizedPath.substring(
                normalizedPath.lastIndexOf('/') + 1);

        if (!SCHEDULES_RESOURCE.equals(lastSegment)) {
            return;
        }

        byte[] body = requestContext.getEntityStream().readAllBytes();

        /*
         * Restaura o conteúdo para que o processamento normal
         * do Timefold possa consumir o mesmo JSON posteriormente.
         */
        requestContext.setEntityStream(new ByteArrayInputStream(body));

        JsonNode root;

        try {
            root = objectMapper.readTree(body);
        } catch (IOException exception) {
            // Deixa o processamento normal tratar JSON inválido.
            return;
        }

        if (root == null) {
            return;
        }

        JsonNode units = root.path("modelInput").path("units");

        if (!units.isArray()) {
            return;
        }

        List<PinnedInterval> pinnedIntervals = new ArrayList<>();

        for (int i = 0; i < units.size(); i++) {

            JsonNode unit = units.get(i);

            if (!unit.path("pinned").asBoolean(false)) {
                continue;
            }

            JsonNode startNode = unit.get("startDateTime");
            JsonNode minimumNode = unit.get("minDurationInMinutes");

            if (startNode == null
                    || !startNode.isTextual()
                    || minimumNode == null
                    || !minimumNode.canConvertToInt()) {
                continue;
            }

            String id = unit.path("id").asText("unit-" + i);

            int minimumDuration = minimumNode.asInt();

            JsonNode allocatedNode =
                    unit.get("allocatedDurationInMinutes");

            int duration = allocatedNode != null
                    && allocatedNode.canConvertToInt()
                            ? allocatedNode.asInt()
                            : minimumDuration;

            if (duration <= 0) {
                continue;
            }

            try {

                OffsetDateTime start = OffsetDateTime.parse(
                        startNode.asText());

                OffsetDateTime end = start.plusMinutes(duration);

                pinnedIntervals.add(
                        new PinnedInterval(id, start, end));

            } catch (DateTimeParseException exception) {
                // A conversão normal tratará o formato inválido.
                continue;
            }
        }

        String conflict = findOverlap(pinnedIntervals);

        if (conflict != null) {

            ErrorInfo error = new ErrorInfo(
                    null,
                    INVALID_DATA_CODE,
                    conflict);

            requestContext.abortWith(
                    Response.status(Response.Status.BAD_REQUEST)
                            .type(MediaType.APPLICATION_JSON_TYPE)
                            .entity(error)
                            .build());
        }
    }

    private String findOverlap(List<PinnedInterval> intervals) {

        for (int i = 0; i < intervals.size(); i++) {

            PinnedInterval first = intervals.get(i);

            for (int j = i + 1; j < intervals.size(); j++) {

                PinnedInterval second = intervals.get(j);

                boolean overlaps = first.start().isBefore(second.end())
                        && second.start().isBefore(first.end());

                if (overlaps) {

                    return "As unidades fixadas possuem horários "
                            + "sobrepostos: "
                            + first.id()
                            + " e "
                            + second.id()
                            + ".";
                }
            }
        }

        return null;
    }

    private record PinnedInterval(
            String id,
            OffsetDateTime start,
            OffsetDateTime end) {
    }
}
