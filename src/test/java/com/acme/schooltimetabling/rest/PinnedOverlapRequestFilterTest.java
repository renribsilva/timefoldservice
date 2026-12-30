package com.acme.schooltimetabling.rest;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import io.restassured.response.Response;

@QuarkusTest
@TestProfile(PinnedOverlapRequestFilterTest.FilterTestProfile.class)
class PinnedOverlapRequestFilterTest {

    private static final String API_KEY = "test-api-key";

    private static final String SCHEDULES_ENDPOINT = "/v1/schedules";

    @Test
    void rejectsOverlappingPinnedUnits() {

        Response response = postSchedule(
                request(
                        unit(
                                "concept-001",
                                1,
                                45,
                                45,
                                "2027-01-04T19:00:00-03:00",
                                true),
                        unit(
                                "concept-002",
                                2,
                                30,
                                30,
                                "2027-01-04T19:30:00-03:00",
                                true)));

        assertEquals(400, response.statusCode());

        assertTrue(
                response.asString().contains("TIMEFOLD-20001"),
                response.asString());

        assertTrue(
                response.asString().contains("concept-001"),
                response.asString());

        assertTrue(
                response.asString().contains("concept-002"),
                response.asString());
    }

    @Test
    void acceptsAdjacentPinnedUnits() {

        Response response = postSchedule(
                request(
                        unit(
                                "concept-001",
                                1,
                                45,
                                45,
                                "2027-01-04T19:00:00-03:00",
                                true),
                        unit(
                                "concept-002",
                                2,
                                30,
                                30,
                                "2027-01-04T19:45:00-03:00",
                                true)));

        assertEquals(202, response.statusCode(), response.asString());
    }

    @Test
    void detectsOverlapBetweenDifferentOffsetsRepresentingSameInstant() {

        Response response = postSchedule(
                request(
                        unit(
                                "concept-001",
                                1,
                                45,
                                45,
                                "2027-01-04T19:00:00-03:00",
                                true),
                        unit(
                                "concept-002",
                                2,
                                30,
                                30,
                                "2027-01-04T20:00:00-02:00",
                                true)));

        assertEquals(400, response.statusCode());

        assertTrue(
                response.asString().contains("TIMEFOLD-20001"),
                response.asString());
    }

    @Test
    void usesMinimumDurationWhenAllocatedDurationIsNull() {

        Response response = postSchedule(
                request(
                        unit(
                                "concept-001",
                                1,
                                45,
                                null,
                                "2027-01-04T19:00:00-03:00",
                                true),
                        unit(
                                "concept-002",
                                2,
                                30,
                                null,
                                "2027-01-04T19:30:00-03:00",
                                true)));

        assertEquals(400, response.statusCode());

        assertTrue(
                response.asString().contains("TIMEFOLD-20001"),
                response.asString());
    }

    @Test
    void doesNotRejectUnpinnedUnits() {

        Response response = postSchedule(
                request(
                        unit(
                                "concept-001",
                                1,
                                30,
                                null,
                                null,
                                false),
                        unit(
                                "concept-002",
                                2,
                                30,
                                null,
                                null,
                                false)));

        assertEquals(
                202,
                response.statusCode(),
                response.asString());
    }

    @Test
    void authenticationRunsBeforePinnedOverlapFilter() {

        String payload = request(
                unit(
                        "concept-001",
                        1,
                        45,
                        45,
                        "2027-01-04T19:00:00-03:00",
                        true),
                unit(
                        "concept-002",
                        2,
                        30,
                        30,
                        "2027-01-04T19:30:00-03:00",
                        true));

        Response response = given()
                .contentType(ContentType.JSON)
                .body(payload)
                .when()
                .post(SCHEDULES_ENDPOINT);

        assertEquals(401, response.statusCode());
    }

    private static Response postSchedule(String payload) {

        return given()
                .header("Authorization", "Bearer " + API_KEY)
                .contentType(ContentType.JSON)
                .body(payload)
                .when()
                .post(SCHEDULES_ENDPOINT);
    }

    private static String request(String... units) {

        return """
                {
                  "config": {},
                  "modelInput": {
                    "contentVersion": "1.0.0",
                    "timeConfiguration": {
                      "granularityInMinutes": 15,
                      "days": [
                        {
                          "startDateTime": "2027-01-04T19:00:00-03:00",
                          "endDateTime": "2027-01-04T22:00:00-03:00"
                        }
                      ]
                    },
                    "units": [
                      %s
                    ]
                  }
                }
                """.formatted(String.join(",", units));
    }

    private static String unit(
            String id,
            int order,
            int minimumDuration,
            Integer allocatedDuration,
            String startDateTime,
            boolean pinned) {

        String allocatedDurationField = allocatedDuration == null
                ? ""
                : "\"allocatedDurationInMinutes\": " + allocatedDuration + ",";

        String startDateTimeField = startDateTime == null
                ? ""
                : "\"startDateTime\": \"" + startDateTime + "\",";

        return """
                {
                  "id": "%s",
                  "minDurationInMinutes": %d,
                  %s
                  "priority": 90,
                  "prerequisiteIds": [],
                  %s
                  "pinned": %s,
                  "curriculumPosition": {
                    "areaId": "LC",
                    "areaOrder": 1,
                    "moduleId": "module-%d",
                    "moduleOrder": %d,
                    "themeId": "theme-%d",
                    "themeOrder": 1,
                    "thematicUnitId": "unit-%d",
                    "thematicUnitOrder": 1,
                    "topicId": "topic-%d",
                    "topicOrder": 1
                  }
                }
                """.formatted(
                id,
                minimumDuration,
                allocatedDurationField,
                startDateTimeField,
                pinned,
                order,
                order,
                order,
                order,
                order);
    }

    public static class FilterTestProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "timefold.api-key",
                    API_KEY);
        }
    }
}
