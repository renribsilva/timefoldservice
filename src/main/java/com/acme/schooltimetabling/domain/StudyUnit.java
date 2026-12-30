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

    private static final int DURATION_INCREMENT_IN_MINUTES = 15;

    @PlanningId
    private String id;

    private int minDurationInMinutes;

    private int maxDurationInMinutes;

    private int priority;

    private List<String> prerequisiteIds;

    private boolean pinned;

    // Falso quando a unidade, ou um pré-requisito, não cabe em nenhuma janela.
    private boolean schedulable = true;

    private CurriculumPosition curriculumPosition;

    private List<TimeGrain> possibleStartTimes = new ArrayList<>();

    private List<AvailabilityWindow> possibleAvailabilityWindows = new ArrayList<>();

    @PlanningVariable(
            valueRangeProviderRefs = "placementRange",
            allowsUnassigned = true)
    private StudyPlacement placement;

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
            int maxDurationInMinutes,
            int priority,
            List<String> prerequisiteIds,
            boolean pinned,
            TimeGrain startTimeGrain,
            CurriculumPosition curriculumPosition) {

        this(
                id,
                minDurationInMinutes,
                maxDurationInMinutes,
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
            int maxDurationInMinutes,
            int priority,
            List<String> prerequisiteIds,
            boolean pinned,
            TimeGrain startTimeGrain,
            Integer allocatedDurationInMinutes,
            CurriculumPosition curriculumPosition) {

        this.id = id;
        this.minDurationInMinutes = minDurationInMinutes;
        this.maxDurationInMinutes = maxDurationInMinutes;
        this.priority = priority;

        this.prerequisiteIds = prerequisiteIds != null
                ? new ArrayList<>(prerequisiteIds)
                : new ArrayList<>();

        this.pinned = pinned;

        this.curriculumPosition = Objects.requireNonNull(
                curriculumPosition,
                "curriculumPosition não pode ser nulo.");

        if (startTimeGrain != null) {
            int duration = allocatedDurationInMinutes != null
                    ? allocatedDurationInMinutes
                    : minDurationInMinutes;

            this.placement = new StudyPlacement(
                    startTimeGrain,
                    duration);
        }
    }

    @ValueRangeProvider(id = "placementRange")
    public List<StudyPlacement> getPlacementRange() {

        List<StudyPlacement> placements = new ArrayList<>();

        if (possibleStartTimes == null
                || minDurationInMinutes <= 0
                || maxDurationInMinutes < minDurationInMinutes) {
            return placements;
        }

        for (TimeGrain grain : possibleStartTimes) {

            for (int duration = minDurationInMinutes; duration <= maxDurationInMinutes; duration +=
                    DURATION_INCREMENT_IN_MINUTES) {

                var endDateTime = grain.dateTime().plusMinutes(duration);

                boolean fitsAvailability = possibleAvailabilityWindows.stream()
                        .anyMatch(window -> window.contains(
                                grain.dateTime(),
                                endDateTime));

                if (fitsAvailability) {
                    placements.add(new StudyPlacement(grain, duration));
                }
            }
        }

        /*
         * Uma unidade fixada precisa manter seu placement original.
         *
         * Esse placement pode estar fora da grade global, mas precisa
         * fazer parte do value range para ser uma solução válida.
         */
        if (pinned && placement != null && !placements.contains(placement)) {
            placements.add(placement);
        }

        return placements;
    }

    public StudyPlacement getPlacement() {
        return placement;
    }

    public void setPlacement(StudyPlacement placement) {
        this.placement = placement;
    }

    public TimeGrain getStartTimeGrain() {
        return placement == null
                ? null
                : placement.startTimeGrain();
    }

    public Integer getAllocatedDurationInMinutes() {
        return placement == null
                ? 0
                : placement.durationInMinutes();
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

    public int getMaxDurationInMinutes() {
        return maxDurationInMinutes;
    }

    public void setMaxDurationInMinutes(int maxDurationInMinutes) {
        this.maxDurationInMinutes = maxDurationInMinutes;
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

    public boolean isSchedulable() {
        return schedulable;
    }

    public void setSchedulable(boolean schedulable) {
        this.schedulable = schedulable;
    }

    @PlanningPin
    public boolean isPinned() {
        return pinned;
    }

    public void setPinned(boolean pinned) {
        this.pinned = pinned;
    }
}
