package com.acme.schooltimetabling.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import ai.timefold.solver.core.api.score.stream.test.ConstraintVerifier;
import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.config.solver.SolverConfig;

import org.junit.jupiter.api.Test;

import com.acme.schooltimetabling.domain.AvailabilityWindow;
import com.acme.schooltimetabling.domain.CurriculumPosition;
import com.acme.schooltimetabling.domain.StudyPlacement;
import com.acme.schooltimetabling.domain.StudyUnit;
import com.acme.schooltimetabling.domain.TimeGrain;
import com.acme.schooltimetabling.domain.Timetable;

class TimetableConstraintProviderTest {

    private static final OffsetDateTime SEVEN_PM =
            OffsetDateTime.parse("2027-01-04T19:00:00-03:00");

    private static final AvailabilityWindow ONE_HOUR =
            new AvailabilityWindow(SEVEN_PM, SEVEN_PM.plusMinutes(60));

    private static final CurriculumPosition DEFAULT_CURRICULUM_POSITION =
            curriculumPosition(
                    "default-module",
                    "default-theme",
                    1,
                    "default-thematic-unit",
                    1,
                    "default-topic",
                    1);

    private final ConstraintVerifier<TimetableConstraintProvider, Timetable> verifier =
            ConstraintVerifier.build(
                    new TimetableConstraintProvider(),
                    Timetable.class,
                    StudyUnit.class);

    @Test
    void overlap() {
        verifier.verifyThat(TimetableConstraintProvider::noOverlappingStudyUnits)
                .given(unit("a", 30, 1, 0), unit("b", 30, 1, 15))
                .penalizesBy(1);

        verifier.verifyThat(TimetableConstraintProvider::noOverlappingStudyUnits)
                .given(unit("a", 30, 1, 0), unit("b", 30, 1, 30))
                .penalizesBy(0);
    }

    @Test
    void availability() {
        verifier.verifyThat(TimetableConstraintProvider::respectStudentAvailability)
                .given(ONE_HOUR, unit("a", 30, 1, 45))
                .penalizesBy(1);

        verifier.verifyThat(TimetableConstraintProvider::respectStudentAvailability)
                .given(ONE_HOUR, unit("a", 30, 1, 30))
                .penalizesBy(0);
    }

    @Test
    void prerequisiteMustComeFirst() {
        verifier.verifyThat(TimetableConstraintProvider::respectPrerequisites)
                .given(unit("a", 15, 1, 30), unit("b", 30, 1, 0, "a"))
                .penalizesBy(1);

        verifier.verifyThat(TimetableConstraintProvider::respectPrerequisites)
                .given(unit("a", 15, 1, 0), unit("b", 30, 1, 15, "a"))
                .penalizesBy(0);
    }

    @Test
    void unscheduledPrerequisiteBlocksDependent() {
        verifier.verifyThat(TimetableConstraintProvider::respectPrerequisites)
                .given(unit("a", 15, 1, null), unit("b", 30, 1, 0, "a"))
                .penalizesBy(1);
    }

    @Test
    void scheduledUnitReceivesPriorityReward() {
        StudyUnit scheduled = unit("a", 15, 80, 0);
        StudyUnit unscheduled = unit("b", 30, 50, null);

        verifier.verifyThat(TimetableConstraintProvider::maximizeScheduledPriority)
                .given(scheduled, unscheduled)
                .rewardsWith(80L);
    }

    @Test
    void unscheduledUnitDoesNotReceivePriorityReward() {
        StudyUnit unscheduled = unit("a", 15, 80, null);

        verifier.verifyThat(TimetableConstraintProvider::maximizeScheduledPriority)
                .given(unscheduled)
                .rewardsWith(0L);
    }

    @Test
    void unscheduledUnitIsConsistent() {
        StudyUnit unit = unit("a", 30, 50, null);

        verifier.verifyThat(
                TimetableConstraintProvider::consistentAssignmentAndDuration)
                .given(unit)
                .penalizesBy(0);
    }

    @Test
    void scheduledUnitMustRespectMinimumDuration() {
        StudyUnit unit = unitWithRange("a", 30, 60, 50, 0);

        unit.setPlacement(new StudyPlacement(
                unit.getStartTimeGrain(),
                15));

        verifier.verifyThat(
                TimetableConstraintProvider::consistentAssignmentAndDuration)
                .given(unit)
                .penalizesBy(1);
    }

    @Test
    void scheduledUnitWithMinimumDurationIsConsistent() {
        StudyUnit unit = unit("a", 30, 50, 0);

        verifier.verifyThat(
                TimetableConstraintProvider::consistentAssignmentAndDuration)
                .given(unit)
                .penalizesBy(0);
    }

    @Test
    void additionalDurationRewardDecreasesWithEachBlock() {
        StudyUnit unit = unitWithRange("a", 30, 60, 10, 0);

        unit.setPlacement(new StudyPlacement(
                unit.getStartTimeGrain(),
                60));

        verifier.verifyThat(TimetableConstraintProvider::rewardAdditionalDuration)
                .given(unit)
                .rewardsWith(150_000L);
    }

    @Test
    void additionalDurationRewardScalesWithPriority() {
        StudyUnit unit = unitWithRange("a", 30, 60, 20, 0);

        unit.setPlacement(new StudyPlacement(
                unit.getStartTimeGrain(),
                60));

        verifier.verifyThat(TimetableConstraintProvider::rewardAdditionalDuration)
                .given(unit)
                .rewardsWith(300_000L);
    }

    @Test
    void unscheduledUnitDoesNotReceiveAdditionalDurationReward() {
        StudyUnit unit = unitWithRange("a", 30, 60, 10, null);

        verifier.verifyThat(TimetableConstraintProvider::rewardAdditionalDuration)
                .given(unit)
                .rewardsWith(0L);
    }

    @Test
    void unitStartingAtBeginningOfAvailabilityHasNoPenalty() {
        StudyUnit unit = unit("a", 30, 50, 0);

        verifier.verifyThat(
                TimetableConstraintProvider::preferEarlierStart)
                .given(ONE_HOUR, unit)
                .penalizesBy(0);
    }

    @Test
    void unitStartingFifteenMinutesAfterAvailabilityHasPenalty() {
        StudyUnit unit = unit("a", 30, 50, 15);

        verifier.verifyThat(
                TimetableConstraintProvider::preferEarlierStart)
                .given(ONE_HOUR, unit)
                .penalizesBy(15);
    }

    @Test
    void laterDayCostsMoreThanLaterInTheSameDay() {
        AvailabilityWindow nextDay = new AvailabilityWindow(
                SEVEN_PM.plusDays(1), SEVEN_PM.plusDays(1).plusHours(1));

        verifier.verifyThat(TimetableConstraintProvider::preferEarlierStart)
                .given(ONE_HOUR, nextDay, unit("a", 30, 50, 24 * 60))
                .penalizesBy(24 * 60);
    }

    // ---------------------------------------------------------
    // Sequência curricular
    // ---------------------------------------------------------

    @Test
    void curricularSequencePrefersEarlierThemeWithinSameModule() {

        StudyUnit firstTheme = unitWithCurriculum(
                "theme-1",
                15,
                1,
                0,
                curriculumPosition(
                        "portuguese",
                        "theme-1",
                        1,
                        "unit-1",
                        1,
                        "topic-1",
                        1));

        StudyUnit secondTheme = unitWithCurriculum(
                "theme-2",
                15,
                1,
                15,
                curriculumPosition(
                        "portuguese",
                        "theme-2",
                        2,
                        "unit-2",
                        1,
                        "topic-2",
                        1));

        verifier.verifyThat(
                TimetableConstraintProvider::preferCurricularSequence)
                .given(firstTheme, secondTheme)
                .penalizesBy(0);
    }

    @Test
    void curricularSequencePenalizesThemeOutOfOrderWithinSameModule() {

        StudyUnit firstTheme = unitWithCurriculum(
                "theme-1",
                15,
                1,
                15,
                curriculumPosition(
                        "portuguese",
                        "theme-1",
                        1,
                        "unit-1",
                        1,
                        "topic-1",
                        1));

        StudyUnit secondTheme = unitWithCurriculum(
                "theme-2",
                15,
                1,
                0,
                curriculumPosition(
                        "portuguese",
                        "theme-2",
                        2,
                        "unit-2",
                        1,
                        "topic-2",
                        1));

        verifier.verifyThat(
                TimetableConstraintProvider::preferCurricularSequence)
                .given(firstTheme, secondTheme)
                .penalizesBy(1);
    }

    @Test
    void curricularSequencePrefersEarlierThematicUnitWithinSameTheme() {

        StudyUnit firstUnit = unitWithCurriculum(
                "unit-1",
                15,
                1,
                0,
                curriculumPosition(
                        "portuguese",
                        "theme-1",
                        1,
                        "unit-1",
                        1,
                        "topic-1",
                        1));

        StudyUnit secondUnit = unitWithCurriculum(
                "unit-2",
                15,
                1,
                15,
                curriculumPosition(
                        "portuguese",
                        "theme-1",
                        1,
                        "unit-2",
                        2,
                        "topic-2",
                        1));

        verifier.verifyThat(
                TimetableConstraintProvider::preferCurricularSequence)
                .given(firstUnit, secondUnit)
                .penalizesBy(0);
    }

    @Test
    void curricularSequencePenalizesThematicUnitOutOfOrderWithinSameTheme() {

        StudyUnit firstUnit = unitWithCurriculum(
                "unit-1",
                15,
                1,
                15,
                curriculumPosition(
                        "portuguese",
                        "theme-1",
                        1,
                        "unit-1",
                        1,
                        "topic-1",
                        1));

        StudyUnit secondUnit = unitWithCurriculum(
                "unit-2",
                15,
                1,
                0,
                curriculumPosition(
                        "portuguese",
                        "theme-1",
                        1,
                        "unit-2",
                        2,
                        "topic-2",
                        1));

        verifier.verifyThat(
                TimetableConstraintProvider::preferCurricularSequence)
                .given(firstUnit, secondUnit)
                .penalizesBy(1);
    }

    @Test
    void curricularSequencePrefersEarlierTopicWithinSameThematicUnit() {

        StudyUnit firstTopic = unitWithCurriculum(
                "topic-1",
                15,
                1,
                0,
                curriculumPosition(
                        "portuguese",
                        "theme-1",
                        1,
                        "unit-1",
                        1,
                        "topic-1",
                        1));

        StudyUnit secondTopic = unitWithCurriculum(
                "topic-2",
                15,
                1,
                15,
                curriculumPosition(
                        "portuguese",
                        "theme-1",
                        1,
                        "unit-1",
                        1,
                        "topic-2",
                        2));

        verifier.verifyThat(
                TimetableConstraintProvider::preferCurricularSequence)
                .given(firstTopic, secondTopic)
                .penalizesBy(0);
    }

    @Test
    void curricularSequencePenalizesTopicOutOfOrderWithinSameThematicUnit() {

        StudyUnit firstTopic = unitWithCurriculum(
                "topic-1",
                15,
                1,
                15,
                curriculumPosition(
                        "portuguese",
                        "theme-1",
                        1,
                        "unit-1",
                        1,
                        "topic-1",
                        1));

        StudyUnit secondTopic = unitWithCurriculum(
                "topic-2",
                15,
                1,
                0,
                curriculumPosition(
                        "portuguese",
                        "theme-1",
                        1,
                        "unit-1",
                        1,
                        "topic-2",
                        2));

        verifier.verifyThat(
                TimetableConstraintProvider::preferCurricularSequence)
                .given(firstTopic, secondTopic)
                .penalizesBy(1);
    }

    @Test
    void curricularSequenceDoesNotOrderDifferentModules() {

        StudyUnit portuguese = unitWithCurriculum(
                "portuguese-theme-2",
                15,
                1,
                0,
                curriculumPosition(
                        "portuguese",
                        "theme-2",
                        2,
                        "unit-1",
                        1,
                        "topic-1",
                        1));

        StudyUnit art = unitWithCurriculum(
                "art-theme-1",
                15,
                1,
                15,
                curriculumPosition(
                        "art",
                        "theme-1",
                        1,
                        "unit-1",
                        1,
                        "topic-1",
                        1));

        verifier.verifyThat(
                TimetableConstraintProvider::preferCurricularSequence)
                .given(portuguese, art)
                .penalizesBy(0);
    }

    // ---------------------------------------------------------
    // Testes de alocação
    // ---------------------------------------------------------

    @Test
    void solverSchedulesUnitThatExactlyFitsAvailability() {
        Timetable problem = new Timetable(
                List.of(
                        new TimeGrain(SEVEN_PM),
                        new TimeGrain(SEVEN_PM.plusMinutes(15)),
                        new TimeGrain(SEVEN_PM.plusMinutes(30)),
                        new TimeGrain(SEVEN_PM.plusMinutes(45))),
                List.of(ONE_HOUR),
                List.of(unit("a", 60, 100, null)));

        Timetable solution = SolverFactory.<Timetable> create(new SolverConfig()
                .withSolutionClass(Timetable.class)
                .withEntityClasses(StudyUnit.class)
                .withConstraintProviderClass(TimetableConstraintProvider.class)
                .withTerminationSpentLimit(Duration.ofSeconds(2)))
                .buildSolver()
                .solve(problem);

        StudyUnit scheduled = solution.getStudyUnits().get(0);

        assertEquals(0, solution.getScore().hardScore());
        assertNotNull(scheduled.getPlacement());
        assertEquals(SEVEN_PM, scheduled.getStartTimeGrain().dateTime());
        assertEquals(60, scheduled.getAllocatedDurationInMinutes());
    }

    @Test
    void solverAllocatesMaximumDurationWhenItFitsExactly() {
        AvailabilityWindow threeHours =
                new AvailabilityWindow(SEVEN_PM, SEVEN_PM.plusHours(3));

        List<TimeGrain> grains = new ArrayList<>();

        for (int minutes = 0; minutes < 180; minutes += 15) {
            grains.add(new TimeGrain(SEVEN_PM.plusMinutes(minutes)));
        }

        StudyUnit unit = unitWithRange("a", 45, 180, 90, null);

        Timetable problem = new Timetable(
                grains,
                List.of(threeHours),
                List.of(unit));

        Timetable solution = SolverFactory.<Timetable> create(new SolverConfig()
                .withSolutionClass(Timetable.class)
                .withEntityClasses(StudyUnit.class)
                .withConstraintProviderClass(TimetableConstraintProvider.class)
                .withTerminationSpentLimit(Duration.ofSeconds(3)))
                .buildSolver()
                .solve(problem);

        StudyUnit scheduled = solution.getStudyUnits().get(0);

        assertEquals(0, solution.getScore().hardScore());
        assertNotNull(scheduled.getPlacement());

        assertEquals(
                SEVEN_PM,
                scheduled.getStartTimeGrain().dateTime());

        assertEquals(
                180,
                scheduled.getAllocatedDurationInMinutes());
    }

    @Test
    void solverLeavesOutTheLowestPriority() {
        List<TimeGrain> grains = new ArrayList<>();

        for (int minutes = 0; minutes < 60; minutes += 15) {
            grains.add(new TimeGrain(SEVEN_PM.plusMinutes(minutes)));
        }

        Timetable problem = new Timetable(
                grains,
                List.of(ONE_HOUR),
                List.of(
                        unit("c", 60, 50, null),
                        unit("a", 15, 80, null),
                        unit("b", 45, 80, null, "a")));

        Timetable solution = SolverFactory.<Timetable> create(new SolverConfig()
                .withSolutionClass(Timetable.class)
                .withEntityClasses(StudyUnit.class)
                .withConstraintProviderClass(TimetableConstraintProvider.class)
                .withTerminationSpentLimit(Duration.ofSeconds(2)))
                .buildSolver()
                .solve(problem);

        assertEquals(0, solution.getScore().hardScore());

        StudyUnit c = findUnit(solution, "c");
        StudyUnit a = findUnit(solution, "a");
        StudyUnit b = findUnit(solution, "b");

        assertNull(c.getPlacement());
        assertEquals(0, c.getAllocatedDurationInMinutes());

        assertNotNull(a.getPlacement());
        assertNotNull(b.getPlacement());

        assertEquals(15, a.getAllocatedDurationInMinutes());
        assertTrueAtLeastMinimum(b);
    }

    @Test
    void solverFindsFeasibleAllocationForFourUnits() {
        OffsetDateTime dayOne = SEVEN_PM;

        OffsetDateTime dayTwo =
                OffsetDateTime.parse("2027-01-05T07:00:00-03:00");

        OffsetDateTime dayThree =
                OffsetDateTime.parse("2027-01-06T19:00:00-03:00");

        AvailabilityWindow firstWindow =
                new AvailabilityWindow(dayOne, dayOne.plusHours(3));

        AvailabilityWindow secondWindow =
                new AvailabilityWindow(dayTwo, dayTwo.plusHours(2));

        AvailabilityWindow thirdWindow =
                new AvailabilityWindow(dayThree, dayThree.plusHours(2));

        List<AvailabilityWindow> windows =
                List.of(firstWindow, secondWindow, thirdWindow);

        List<TimeGrain> grains = new ArrayList<>();

        addGrains(grains, dayOne, 180);
        addGrains(grains, dayTwo, 120);
        addGrains(grains, dayThree, 120);

        Timetable problem = new Timetable(
                grains,
                windows,
                List.of(
                        unitWithRange("concept-001", 45, 180, 90, null),
                        unitWithRange("concept-002", 30, 120, 80, null, "concept-001"),
                        unitWithRange("concept-003", 60, 120, 70, null),
                        unitWithRange("concept-004", 30, 120, 60, null, "concept-002")));

        Timetable solution = SolverFactory.<Timetable> create(new SolverConfig()
                .withSolutionClass(Timetable.class)
                .withEntityClasses(StudyUnit.class)
                .withConstraintProviderClass(TimetableConstraintProvider.class)
                .withTerminationSpentLimit(Duration.ofSeconds(10)))
                .buildSolver()
                .solve(problem);

        assertEquals(0, solution.getScore().hardScore());

        StudyUnit concept001 = findUnit(solution, "concept-001");
        StudyUnit concept002 = findUnit(solution, "concept-002");
        StudyUnit concept003 = findUnit(solution, "concept-003");
        StudyUnit concept004 = findUnit(solution, "concept-004");

        List<StudyUnit> units =
                List.of(concept001, concept002, concept003, concept004);

        for (StudyUnit unit : units) {
            assertNotNull(
                    unit.getPlacement(),
                    "Unidade não alocada: " + unit.getId());

            assertTrueAtLeastMinimum(unit);

            assertEquals(
                    0,
                    unit.getAllocatedDurationInMinutes() % 15,
                    "A duração deve respeitar a granularidade de 15 minutos: "
                            + unit.getId());

            assertWithinAvailability(unit, windows);
        }

        assertNoOverlaps(units);

        assertPrerequisiteBeforeDependent(concept001, concept002);
        assertPrerequisiteBeforeDependent(concept002, concept004);

        int totalAllocatedMinutes = units.stream()
                .mapToInt(StudyUnit::getAllocatedDurationInMinutes)
                .sum();

        assertTrue(
                totalAllocatedMinutes <= 420,
                "A alocação ultrapassou os 420 minutos disponíveis.");
    }

    @Test
    void solverSchedulesDependentUnitInsteadOfLowerPriorityConflict() {
        List<TimeGrain> grains = new ArrayList<>();

        addGrains(grains, SEVEN_PM, 120);

        AvailabilityWindow twoHours =
                new AvailabilityWindow(SEVEN_PM, SEVEN_PM.plusHours(2));

        Timetable problem = new Timetable(
                grains,
                List.of(twoHours),
                List.of(
                        unitWithRange("concept-001", 45, 120, 90, null),
                        unitWithRange("concept-002", 30, 120, 80, null, "concept-001"),
                        unitWithRange("concept-003", 60, 120, 70, null),
                        unitWithRange("concept-004", 30, 120, 60, null, "concept-002")));

        Timetable solution = SolverFactory.<Timetable> create(new SolverConfig()
                .withSolutionClass(Timetable.class)
                .withEntityClasses(StudyUnit.class)
                .withConstraintProviderClass(TimetableConstraintProvider.class)
                .withTerminationSpentLimit(Duration.ofSeconds(10)))
                .buildSolver()
                .solve(problem);

        assertEquals(0, solution.getScore().hardScore());

        StudyUnit concept001 = findUnit(solution, "concept-001");
        StudyUnit concept002 = findUnit(solution, "concept-002");
        StudyUnit concept003 = findUnit(solution, "concept-003");
        StudyUnit concept004 = findUnit(solution, "concept-004");

        assertNotNull(concept001.getPlacement());
        assertNotNull(concept002.getPlacement());
        assertNull(concept003.getPlacement());
        assertNotNull(concept004.getPlacement());

        assertTrueAtLeastMinimum(concept001);
        assertTrueAtLeastMinimum(concept002);
        assertTrueAtLeastMinimum(concept004);

        assertPrerequisiteBeforeDependent(concept001, concept002);
        assertPrerequisiteBeforeDependent(concept002, concept004);

        assertNoOverlaps(List.of(concept001, concept002, concept004));
    }

    @Test
    void curricularSequenceNeverDropsAUnit() {
        CurriculumPosition first = curriculumPosition("m", "t", 1, "u", 1, "a", 1);
        CurriculumPosition second = curriculumPosition("m", "t", 1, "u", 1, "b", 2);
        CurriculumPosition third = curriculumPosition("m", "t", 1, "u", 1, "c", 3);

        List<TimeGrain> grains = new ArrayList<>();
        addGrains(grains, SEVEN_PM, 45);

        Timetable problem = new Timetable(
                grains,
                List.of(new AvailabilityWindow(SEVEN_PM, SEVEN_PM.plusMinutes(45))),
                List.of(
                        pinned("b", 0, second),
                        pinned("c", 15, third),
                        unitWithCurriculum("a", 15, 1, null, first)));

        Timetable solution = solve(problem);

        assertNotNull(findUnit(solution, "a").getPlacement());
    }

    @Test
    void unitThatNeverFitsDoesNotBlockAdditionalDuration() {
        List<TimeGrain> grains = new ArrayList<>();
        addGrains(grains, SEVEN_PM, 60);

        Timetable problem = new Timetable(
                grains,
                List.of(ONE_HOUR),
                List.of(
                        unitWithRange("a", 15, 30, 50, null),
                        unit("big", 120, 50, null)));

        Timetable solution = solve(problem);

        assertNull(findUnit(solution, "big").getPlacement());
        assertEquals(30, findUnit(solution, "a").getAllocatedDurationInMinutes());
    }

    @Test
    void solverStartsOnTheFirstDay() {
        OffsetDateTime nextDay = SEVEN_PM.plusDays(1);
        List<TimeGrain> grains = new ArrayList<>();
        addGrains(grains, SEVEN_PM, 60);
        addGrains(grains, nextDay, 60);

        Timetable problem = new Timetable(
                grains,
                List.of(ONE_HOUR, new AvailabilityWindow(nextDay, nextDay.plusHours(1))),
                List.of(unit("a", 30, 50, null)));

        Timetable solution = solve(problem);

        assertEquals(SEVEN_PM, findUnit(solution, "a").getStartTimeGrain().dateTime());
    }

    private static Timetable solve(Timetable problem) {
        return SolverFactory.<Timetable> create(new SolverConfig()
                .withSolutionClass(Timetable.class)
                .withEntityClasses(StudyUnit.class)
                .withConstraintProviderClass(TimetableConstraintProvider.class)
                .withTerminationSpentLimit(Duration.ofSeconds(2)))
                .buildSolver()
                .solve(problem);
    }

    private static StudyUnit pinned(String id, int offset, CurriculumPosition position) {
        return new StudyUnit(
                id, 15, 15, 50, List.of(), true,
                new TimeGrain(SEVEN_PM.plusMinutes(offset)), null, position);
    }

    // ---------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------

    private static CurriculumPosition curriculumPosition(
            String moduleId,
            String themeId,
            int themeOrder,
            String thematicUnitId,
            int thematicUnitOrder,
            String topicId,
            int topicOrder) {

        return new CurriculumPosition(
                "LC",
                1,
                moduleId,
                1,
                themeId,
                themeOrder,
                thematicUnitId,
                thematicUnitOrder,
                topicId,
                topicOrder);
    }

    private static StudyUnit unitWithCurriculum(
            String id,
            int duration,
            int priority,
            Integer offset,
            CurriculumPosition curriculumPosition) {

        TimeGrain start = offset == null
                ? null
                : new TimeGrain(SEVEN_PM.plusMinutes(offset));

        return new StudyUnit(
                id,
                duration,
                duration,
                priority,
                List.of(),
                false,
                start,
                null,
                curriculumPosition);
    }

    private static void assertWithinAvailability(
            StudyUnit unit,
            List<AvailabilityWindow> windows) {

        OffsetDateTime start = unit.getStartTimeGrain().dateTime();

        OffsetDateTime end = start.plusMinutes(
                unit.getAllocatedDurationInMinutes());

        boolean fitsInAtLeastOneWindow = windows.stream()
                .anyMatch(window -> !start.isBefore(window.startDateTime())
                        && !end.isAfter(window.endDateTime()));

        assertTrue(
                fitsInAtLeastOneWindow,
                "Unidade fora da disponibilidade: " + unit.getId()
                        + " (" + start + " até " + end + ")");
    }

    private static void assertNoOverlaps(List<StudyUnit> units) {
        for (int i = 0; i < units.size(); i++) {
            StudyUnit first = units.get(i);

            OffsetDateTime firstStart =
                    first.getStartTimeGrain().dateTime();

            OffsetDateTime firstEnd =
                    firstStart.plusMinutes(
                            first.getAllocatedDurationInMinutes());

            for (int j = i + 1; j < units.size(); j++) {
                StudyUnit second = units.get(j);

                OffsetDateTime secondStart =
                        second.getStartTimeGrain().dateTime();

                OffsetDateTime secondEnd =
                        secondStart.plusMinutes(
                                second.getAllocatedDurationInMinutes());

                boolean overlaps =
                        firstStart.isBefore(secondEnd)
                                && secondStart.isBefore(firstEnd);

                assertTrue(
                        !overlaps,
                        "Sobreposição entre " + first.getId()
                                + " e " + second.getId());
            }
        }
    }

    private static void assertPrerequisiteBeforeDependent(
            StudyUnit prerequisite,
            StudyUnit dependent) {

        OffsetDateTime prerequisiteEnd =
                prerequisite.getStartTimeGrain().dateTime()
                        .plusMinutes(
                                prerequisite.getAllocatedDurationInMinutes());

        OffsetDateTime dependentStart =
                dependent.getStartTimeGrain().dateTime();

        assertTrue(
                !prerequisiteEnd.isAfter(dependentStart),
                "A dependência " + prerequisite.getId()
                        + " deve terminar antes do início de "
                        + dependent.getId());
    }

    private static void addGrains(
            List<TimeGrain> grains,
            OffsetDateTime start,
            int durationInMinutes) {

        for (int minutes = 0; minutes < durationInMinutes; minutes += 15) {
            grains.add(new TimeGrain(start.plusMinutes(minutes)));
        }
    }

    private static StudyUnit findUnit(Timetable solution, String id) {
        return solution.getStudyUnits().stream()
                .filter(unit -> unit.getId().equals(id))
                .findFirst()
                .orElseThrow();
    }

    private static void assertTrueAtLeastMinimum(StudyUnit unit) {
        assertNotNull(unit.getPlacement());

        assertTrue(
                unit.getAllocatedDurationInMinutes() >= unit.getMinDurationInMinutes(),
                "Duração abaixo do mínimo para " + unit.getId());
    }

    private static StudyUnit unit(
            String id,
            int duration,
            int priority,
            Integer offset,
            String... prerequisiteIds) {

        TimeGrain start = offset == null
                ? null
                : new TimeGrain(SEVEN_PM.plusMinutes(offset));

        return new StudyUnit(
                id,
                duration,
                duration,
                priority,
                List.of(prerequisiteIds),
                false,
                start,
                null,
                DEFAULT_CURRICULUM_POSITION);
    }

    private static StudyUnit unitWithRange(
            String id,
            int minimum,
            int maximum,
            int priority,
            Integer offset,
            String... prerequisiteIds) {

        TimeGrain start = offset == null
                ? null
                : new TimeGrain(SEVEN_PM.plusMinutes(offset));

        return new StudyUnit(
                id,
                minimum,
                maximum,
                priority,
                List.of(prerequisiteIds),
                false,
                start,
                null,
                DEFAULT_CURRICULUM_POSITION);
    }
}
