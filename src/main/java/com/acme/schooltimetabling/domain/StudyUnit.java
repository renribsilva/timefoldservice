package com.acme.schooltimetabling.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import ai.timefold.solver.core.api.domain.common.PlanningId;
import ai.timefold.solver.core.api.domain.entity.PlanningEntity;
import ai.timefold.solver.core.api.domain.entity.PlanningPin;
import ai.timefold.solver.core.api.domain.valuerange.ValueRangeProvider;
import ai.timefold.solver.core.api.domain.variable.PlanningVariable;

@PlanningEntity
public class StudyUnit {

    @PlanningId
    private String id;

    private int minDurationInMinutes;

    // Duração usada pelo solver: o mínimo, ou a duração da unidade fixada.
    private int durationInMinutes;

    private int priority;

    private List<String> prerequisiteIds;

    private boolean pinned;

    private CurriculumPosition curriculumPosition;

    private List<TimeGrain> possibleStartTimes = new ArrayList<>();

    private List<AvailabilityWindow> possibleAvailabilityWindows = new ArrayList<>();

    @PlanningVariable(
            valueRangeProviderRefs = "startRange",
            allowsUnassigned = true)
    private TimeGrain startTimeGrain;

    public StudyUnit() {
    }

    public StudyUnit(
            String id,
            int minDurationInMinutes,
            int priority,
            List<String> prerequisiteIds,
            boolean pinned,
            TimeGrain startTimeGrain,
            CurriculumPosition curriculumPosition) {

        this(
                id,
                minDurationInMinutes,
                priority,
                prerequisiteIds,
                pinned,
                startTimeGrain,
                null,
                curriculumPosition);
    }

    public StudyUnit(
            String id,
            int minDurationInMinutes,
            int priority,
            List<String> prerequisiteIds,
            boolean pinned,
            TimeGrain startTimeGrain,
            Integer pinnedDurationInMinutes,
            CurriculumPosition curriculumPosition) {

        this.id = id;
        this.minDurationInMinutes = minDurationInMinutes;
        this.durationInMinutes = pinnedDurationInMinutes != null
                ? pinnedDurationInMinutes
                : minDurationInMinutes;
        this.priority = priority;

        this.prerequisiteIds = prerequisiteIds != null
                ? new ArrayList<>(prerequisiteIds)
                : new ArrayList<>();

        this.pinned = pinned;
        this.startTimeGrain = startTimeGrain;

        this.curriculumPosition = Objects.requireNonNull(
                curriculumPosition,
                "curriculumPosition não pode ser nulo.");
    }

    /**
     * Horários em que a unidade cabe inteira em uma janela.
     */
    @ValueRangeProvider(id = "startRange")
    public List<TimeGrain> getStartRange() {

        List<TimeGrain> starts = new ArrayList<>();

        for (TimeGrain grain : possibleStartTimes) {

            var end = grain.dateTime().plusMinutes(durationInMinutes);

            if (possibleAvailabilityWindows.stream()
                    .anyMatch(window -> window.contains(grain.dateTime(), end))) {
                starts.add(grain);
            }
        }

        // Uma unidade fixada mantém o horário original, mesmo fora da grade.
        if (pinned && startTimeGrain != null && !starts.contains(startTimeGrain)) {
            starts.add(startTimeGrain);
        }

        return starts;
    }

    public TimeGrain getStartTimeGrain() {
        return startTimeGrain;
    }

    public void setStartTimeGrain(TimeGrain startTimeGrain) {
        this.startTimeGrain = startTimeGrain;
    }

    /** Zero quando a unidade não foi programada. */
    public Integer getAllocatedDurationInMinutes() {
        return startTimeGrain == null
                ? 0
                : durationInMinutes;
    }

    public List<TimeGrain> getPossibleStartTimes() {
        return possibleStartTimes;
    }

    public void setPossibleStartTimes(List<TimeGrain> possibleStartTimes) {
        this.possibleStartTimes = possibleStartTimes != null
                ? new ArrayList<>(possibleStartTimes)
                : new ArrayList<>();
    }

    public List<AvailabilityWindow> getPossibleAvailabilityWindows() {
        return possibleAvailabilityWindows;
    }

    public void setPossibleAvailabilityWindows(
            List<AvailabilityWindow> possibleAvailabilityWindows) {

        this.possibleAvailabilityWindows = possibleAvailabilityWindows != null
                ? new ArrayList<>(possibleAvailabilityWindows)
                : new ArrayList<>();
    }

    public CurriculumPosition getCurriculumPosition() {
        return curriculumPosition;
    }

    public void setCurriculumPosition(CurriculumPosition curriculumPosition) {
        this.curriculumPosition = Objects.requireNonNull(
                curriculumPosition,
                "curriculumPosition não pode ser nulo.");
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public int getMinDurationInMinutes() {
        return minDurationInMinutes;
    }

    public void setMinDurationInMinutes(int minDurationInMinutes) {
        this.minDurationInMinutes = minDurationInMinutes;
    }

    public int getPriority() {
        return priority;
    }

    public void setPriority(int priority) {
        this.priority = priority;
    }

    public List<String> getPrerequisiteIds() {
        return prerequisiteIds;
    }

    public void setPrerequisiteIds(List<String> prerequisiteIds) {
        this.prerequisiteIds = prerequisiteIds;
    }

    @PlanningPin
    public boolean isPinned() {
        return pinned;
    }

    public void setPinned(boolean pinned) {
        this.pinned = pinned;
    }
}
